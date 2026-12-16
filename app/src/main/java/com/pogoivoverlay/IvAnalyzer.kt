package com.pogoivoverlay

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit

/**
 * Combines ML Kit Korean + Latin text recognition with the pixel-based bar detector.
 *
 * To catch small/light Pokémon names and CP text, OCR runs on BOTH:
 *  - the full screenshot, and
 *  - a cropped middle-upper band (y = 25%..65%, upscaled) where the name / HP / CP appear
 *    above the appraisal card.
 * Name lines are normalized (symbols, 그림자/정화/Shadow/Purified, spaces) and matched against
 * the full 1,700+ entry Korean/English database with exact + fuzzy Levenshtein matching.
 * All work happens on-device; the captured bitmap is never stored or uploaded.
 */
class IvAnalyzer : AutoCloseable {

    data class Analysis(
        val fullText: String,
        val pokemonName: String?,
        val meta: PokemonMeta?,
        val cp: Int?,
        val atk: Int,
        val def: Int,
        val sta: Int,
        val barsDetected: Boolean,
        val barsFound: Int,
        val ocrOk: Boolean
    )

    private data class OcrLine(val text: String, val top: Int?)

    private val koreanRecognizer: TextRecognizer? = try {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    } catch (t: Throwable) {
        null
    }

    private val latinRecognizer: TextRecognizer? = try {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    } catch (t: Throwable) {
        null
    }

    /**
     * Analyzes one screenshot. Must be called from a background thread (uses Tasks.await).
     */
    fun analyze(bitmap: Bitmap): Analysis {
        val full = recognizeText(bitmap)
        val band = recognizeMiddleUpperBand(bitmap)
        val allLines = ArrayList<OcrLine>(band.lines.size + full.lines.size)
        allLines.addAll(band.lines)
        allLines.addAll(full.lines)
        val allText = buildString {
            if (band.text.isNotBlank()) append(band.text).append('\n')
            if (full.text.isNotBlank()) append(full.text)
        }.trim()

        val bars = detectBars(bitmap)
        val cp = parseCp(allText, allLines, bitmap.height)
        val meta = PokemonDatabase.findByNameLines(allLines.map { it.text })
            ?: PokemonDatabase.findByName(allText)
        return Analysis(
            fullText = allText,
            pokemonName = meta?.displayName,
            meta = meta,
            cp = cp,
            atk = bars.atk,
            def = bars.def,
            sta = bars.sta,
            barsDetected = bars.detected,
            barsFound = bars.barsFound,
            ocrOk = allText.isNotBlank()
        )
    }

    override fun close() {
        try {
            koreanRecognizer?.close()
        } catch (_: Throwable) {
        }
        try {
            latinRecognizer?.close()
        } catch (_: Throwable) {
        }
    }

    // ---------------------------------------------------------------- OCR

    private data class OcrResult(val text: String, val lines: List<OcrLine>)

    private fun recognizeText(bitmap: Bitmap): OcrResult {
        val sb = StringBuilder()
        val lines = ArrayList<OcrLine>()
        val recognizers = listOfNotNull(koreanRecognizer, latinRecognizer)
        for (recognizer in recognizers) {
            try {
                val image = InputImage.fromBitmap(bitmap, 0)
                val result: Text = Tasks.await(recognizer.process(image), 15, TimeUnit.SECONDS)
                if (result.text.isNotBlank()) {
                    sb.append(result.text).append('\n')
                    for (block in result.textBlocks) {
                        for (line in block.lines) {
                            val t = line.text.trim()
                            if (t.isNotEmpty()) lines.add(OcrLine(t, line.boundingBox?.top))
                        }
                    }
                }
            } catch (ie: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            } catch (_: Throwable) {
                // Model missing / offline / timeout: keep whatever the other recognizer returned.
            }
        }
        return OcrResult(sb.toString(), lines)
    }

    /**
     * Crops the middle-upper band (y = 25%..65%), upscales it 1.6x and runs both recognizers so
     * small/light Pokémon names are not drowned out by the rest of the screen.
     */
    private fun recognizeMiddleUpperBand(bitmap: Bitmap): OcrResult {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 20 || h < 20) return OcrResult("", emptyList())
        val top = (h * 0.25f).toInt().coerceIn(0, h - 1)
        val bottom = (h * 0.65f).toInt().coerceIn(top + 1, h)
        val cropH = bottom - top
        if (cropH < 16) return OcrResult("", emptyList())
        var crop: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            crop = Bitmap.createBitmap(bitmap, 0, top, w, cropH)
            val scale = 1.6f
            val sw = maxOf(1, Math.round(w * scale))
            val sh = maxOf(1, Math.round(cropH * scale))
            scaled = Bitmap.createScaledBitmap(crop, sw, sh, true)
            val res = recognizeText(scaled)
            val mapped = res.lines.map { line ->
                val mappedTop = line.top?.let { t -> top + Math.round(t / scale) } ?: top
                OcrLine(line.text, mappedTop)
            }
            OcrResult(res.text, mapped)
        } catch (_: Throwable) {
            OcrResult("", emptyList())
        } finally {
            try {
                if (scaled != null && scaled !== crop && !scaled.isRecycled) scaled.recycle()
            } catch (_: Throwable) {
            }
            try {
                if (crop != null && crop !== bitmap && !crop.isRecycled) crop.recycle()
            } catch (_: Throwable) {
            }
        }
    }

    // ---------------------------------------------------------------- CP

    private val cpRegex = Regex("(?i)\\bCP\\s*[:.]?\\s*([0-9OolI]{2,5})\\b")
    private val cpLooseRegex = Regex("(?i)CP[^0-9]{0,3}([0-9]{2,5})")
    private val dateRegex = Regex("\\d{4}\\s*[-./]\\s*\\d{1,2}|\\d{1,2}\\s*:\\s*\\d{2}")
    private val numberRegex = Regex("\\d{2,5}")

    private fun parseCp(text: String, lines: List<OcrLine>, bitmapHeight: Int): Int? {
        cpRegex.find(text)?.let { m ->
            normalizeNumber(m.groupValues[1])?.let { v ->
                if (v in 10..6500) return v
            }
        }
        cpLooseRegex.find(text)?.let { m ->
            normalizeNumber(m.groupValues[1])?.let { v ->
                if (v in 10..6500) return v
            }
        }
        // Fallback: CP is shown at the very top of the appraisal screen.
        val topLimit = bitmapHeight * 0.24f
        for (line in lines) {
            val top = line.top ?: continue
            if (top > topLimit) continue
            if (dateRegex.containsMatchIn(line.text)) continue
            if (line.text.contains("CP", ignoreCase = true)) {
                normalizeNumber(cpLooseRegex.find(line.text)?.groupValues?.getOrNull(1) ?: continue)?.let { v ->
                    if (v in 10..6500) return v
                }
            }
            val match = numberRegex.find(line.text) ?: continue
            val v = match.value.toIntOrNull() ?: continue
            if (v in 10..6500) return v
        }
        return null
    }

    private fun normalizeNumber(raw: String): Int? {
        val fixed = raw
            .replace('O', '0')
            .replace('o', '0')
            .replace('l', '1')
            .replace('I', '1')
        return fixed.toIntOrNull()
    }

    // ---------------------------------------------------------------- Bars

    private fun detectBars(bitmap: Bitmap): BarDetector.Result {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return BarDetector.Result(0, 0, 0, false, 0, "none")
        val targetW = minOf(600, w)
        if (targetW == w) {
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            return BarDetector.detect(pixels, w, h)
        }
        val scale = targetW.toFloat() / w
        val targetH = maxOf(1, Math.round(h * scale))
        val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        return try {
            val pixels = IntArray(targetW * targetH)
            scaled.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
            BarDetector.detect(pixels, targetW, targetH)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }
}
