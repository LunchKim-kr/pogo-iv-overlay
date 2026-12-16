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
        val ocr = recognizeText(bitmap)
        val bars = detectBars(bitmap)
        val cp = parseCp(ocr.text, ocr.lines, bitmap.height)
        val meta = PokemonDatabase.findByName(ocr.text)
        return Analysis(
            fullText = ocr.text,
            pokemonName = meta?.displayName,
            meta = meta,
            cp = cp,
            atk = bars.atk,
            def = bars.def,
            sta = bars.sta,
            barsDetected = bars.detected,
            barsFound = bars.barsFound,
            ocrOk = ocr.text.isNotBlank()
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
                            lines.add(OcrLine(line.text, line.boundingBox?.top))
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
