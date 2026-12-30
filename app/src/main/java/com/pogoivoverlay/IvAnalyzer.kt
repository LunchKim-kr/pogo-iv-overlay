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
        val ocrOk: Boolean,
        /** ✨ 이로치(OCR 문구 '이로치'/'Shiny' 또는 대표색 비교). */
        val isShiny: Boolean = false,
        /** 이로치 판단에 OCR 문구가 쓰였는지. */
        val shinyFromOcr: Boolean = false,
        /** 이로치 판단에 대표색 비교가 쓰였는지(OCR 문구 없이 색으로만 추정). */
        val shinyFromColor: Boolean = false,
        val shinyConfidence: Double = 0.0,
        /** 🖼️ 특별배경(OCR 문구 '스페셜 배경'이 있을 때만). 픽셀 추정 없음. */
        val hasBackground: Boolean = false,
        val backgroundConfidence: Double = 0.0,
        /** 👤 그림자(짙은 보라 하늘 + 분홍 정화 버튼 또는 OCR '정화'/'그림자'/'화풀이'). */
        val isShadow: Boolean = false,
        val shadowFromOcr: Boolean = false,
        val shadowConfidence: Double = 0.0,
        /** 💫 정화됨(OCR '정화된'/'은혜갚기'/'Purified'). */
        val isPurified: Boolean = false,
        /** ⚡ 다이맥스 / 🔥 거다이맥스. */
        val isDynamax: Boolean = false,
        val isGigantamax: Boolean = false,
        val maxFromVisual: Boolean = false,
        /** 🌟 반짝반짝 포켓몬. */
        val isLucky: Boolean = false,
        val luckyFromVisual: Boolean = false,
        /** 📅 포획 연도 및 20년 이전(기준 연도 이하) 오래된 포획 여부. */
        val catchYear: Int? = null,
        val isOldCatch: Boolean = false,
        /** 🎀 의상(코스튬) 포켓몬. */
        val isCostume: Boolean = false,
        /** 🧬 이미 메가진화한 포켓몬(메가 레벨/메가 폼). */
        val isMegaEvolved: Boolean = false,
        /** 분할 화면에서 인식된 패널 좌표(전체 화면이면 null). */
        val detectedPaneRect: ScreenRegionDetector.PaneRect? = null,
        /** 화면에서 읽은 한국어 타입 id(예: ["grass", "poison"]). */
        val typeIds: List<String> = emptyList(),
        /** 화면에서 읽은 개체 키(m) / 몸무게(kg) / 사이즈 배지(XXL·XL·XS·XXS). */
        val heightM: Double? = null,
        val weightKg: Double? = null,
        val sizeTag: String? = null,
        /** 화면에 보인 지역폼 단서(예: "알로라"). */
        val formHint: String? = null,
        /** 🏆 쇼케이스 예상 점수(종 기준값이 있을 때). */
        val showcase: ShowcaseCalculator.Breakdown? = null,
        /** 화면에 보인 특이사항(디버깅/안내용). */
        val visualNote: String? = null
    )

    /** 자동 화면 감지 배너용 초경량 식별 결과. */
    data class QuickIdentity(
        val cp: Int,
        val meta: PokemonMeta?,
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
        val topCpBand = recognizeTopCpBand(bitmap)
        val full = recognizeText(bitmap)
        val band = recognizeMiddleUpperBand(bitmap)
        val allLines = ArrayList<OcrLine>(topCpBand.lines.size + band.lines.size + full.lines.size)
        allLines.addAll(topCpBand.lines)
        allLines.addAll(band.lines)
        allLines.addAll(full.lines)
        val allText = buildString {
            if (topCpBand.text.isNotBlank()) append(topCpBand.text).append('\n')
            if (band.text.isNotBlank()) append(band.text).append('\n')
            if (full.text.isNotBlank()) append(full.text)
        }.trim()

        val bars = detectBars(bitmap)
        val cp = parseCp(topCpBand.text, topCpBand.lines, bitmap.height)
            ?: parseCp(allText, allLines, bitmap.height)
        val formHint = VisualFeatureDetector.regionFormIn(allText)
        val typeIds = parseTypes(allLines, bitmap.height)
        val shinyFromOcr = VisualFeatureDetector.shinyKeywordIn(allText)
        val luckyFromOcr = VisualFeatureDetector.luckyKeywordIn(allText)
        val backgroundFromOcr = VisualFeatureDetector.specialBackgroundKeywordIn(allText)
        val purifiedFromOcr = VisualFeatureDetector.purifiedKeywordIn(allText)
        val shadowFromOcr = VisualFeatureDetector.shadowKeywordIn(allText)
        val dynamaxFromOcr = VisualFeatureDetector.dynamaxKeywordIn(allText)
        val gigantamaxFromOcr = VisualFeatureDetector.gigantamaxKeywordIn(allText)
        val costumeFromOcr = VisualFeatureDetector.costumeKeywordIn(allText)
        val megaFromOcr = VisualFeatureDetector.megaEvolvedKeywordIn(allText)

        // 시각 판정용 480px 축소 픽셀 버퍼를 한 번만 만들어 재사용한다(속도·메모리 절약).
        val smallFrame = extractSmallFrame(bitmap, 480)
        val shadowVisual = if (smallFrame != null) {
            VisualFeatureDetector.detectShadow(smallFrame.pixels, smallFrame.width, smallFrame.height, shadowFromOcr)
        } else {
            VisualFeatureDetector.ShadowResult(shadowFromOcr, if (shadowFromOcr) 1.0 else 0.0, 0.0, 0.0, 0.0, shadowFromOcr)
        }
        val maxVisual = if (smallFrame != null) {
            VisualFeatureDetector.detectMaxForm(
                pixels = smallFrame.pixels,
                width = smallFrame.width,
                height = smallFrame.height,
                ocrDynamax = dynamaxFromOcr,
                ocrGigantamax = gigantamaxFromOcr,
                isShadowHint = shadowFromOcr || shadowVisual.salmonButtonFraction >= 0.08
            )
        } else {
            VisualFeatureDetector.MaxFormResult(dynamaxFromOcr || gigantamaxFromOcr, gigantamaxFromOcr, false, 0.0)
        }
        // 그림자와 다이맥스/거다이맥스는 포켓몬 GO에서 100% 상호 배타이므로 최종 상태를 하나로 확정한다.
        val resolvedShadowMax = VisualFeatureDetector.resolveShadowAndMax(
            shadowVisual = shadowVisual,
            maxVisual = maxVisual,
            shadowFromOcr = shadowFromOcr,
            purifiedFromOcr = purifiedFromOcr,
            dynamaxFromOcr = dynamaxFromOcr,
            gigantamaxFromOcr = gigantamaxFromOcr
        )
        val isShadow = resolvedShadowMax.isShadow
        val isDynamax = resolvedShadowMax.isDynamax
        val isGigantamax = resolvedShadowMax.isGigantamax
        val purifiedResult = VisualFeatureDetector.detectPurified(purifiedFromOcr, isShadow)
        val isPurified = purifiedResult.detected

        val luckyVisual = if (smallFrame != null) {
            VisualFeatureDetector.detectLucky(smallFrame.pixels, smallFrame.width, smallFrame.height, luckyFromOcr, isShadow)
        } else {
            VisualFeatureDetector.LuckyResult(luckyFromOcr, if (luckyFromOcr) 1.0 else 0.0, 0.0, luckyFromOcr)
        }
        val isLucky = luckyFromOcr || luckyVisual.detected
        val luckyFromVisual = !luckyFromOcr && luckyVisual.detected

        val lineNames = allLines.map { it.text }
        val nameTop = (bitmap.height * 0.25f).toInt()
        val nameBottom = (bitmap.height * 0.58f).toInt()
        val nameBandLines = allLines.filter { line ->
            val t = line.top ?: return@filter false
            t in nameTop..nameBottom
        }.map { it.text }
        val catchYear = VisualFeatureDetector.parseCatchYear(allText, lineNames)
        val isOldCatch = EvaluatorSettings.current().isOldCatchYear(catchYear)
        val meta = PokemonDatabase.findByNameRanked(
            allLines = lineNames,
            nameBandLines = nameBandLines,
            fullText = allText,
            formHint = formHint,
            typeIds = typeIds,
            shadow = isShadow,
            cp = cp,
            atk = if (bars.detected) bars.atk else null,
            def = if (bars.detected) bars.def else null,
            sta = if (bars.detected) bars.sta else null
        ) ?: PokemonDatabase.findByName(allText)?.let { m ->
            var picked = if (formHint != null) PokemonDatabase.formByLabel(m, formHint) ?: m else m
            if (typeIds.isNotEmpty()) picked = PokemonDatabase.matchFormByTypes(picked, typeIds) ?: picked
            if (isShadow) picked = PokemonDatabase.shadowFormOf(picked) ?: picked
            picked
        }
        val isMegaEvolved = (meta?.isMegaOrPrimal == true) || megaFromOcr
        // 이로치: OCR 문구 우선, 없으면 설정 ON 시 대표색 차이가 큰 종에 한해 색 추정
        val colorEnabled = EvaluatorSettings.current().enableColorShinyDetection
        val shinyColor = if (colorEnabled && smallFrame != null && !isShadow && meta != null && meta.shinyDistinct) {
            VisualFeatureDetector.detectShinyByColor(smallFrame.pixels, smallFrame.width, smallFrame.height, meta, isShadow)
        } else {
            VisualFeatureDetector.ShinyColorResult.NONE
        }
        val isShiny = shinyFromOcr || shinyColor.detected
        val shinyFromColor = !shinyFromOcr && shinyColor.detected
        val hasBackground = backgroundFromOcr
        val heightM = ShowcaseCalculator.parseHeight(allText)
        val weightKg = ShowcaseCalculator.parseWeight(allText)
        val sizeTag = ShowcaseCalculator.parseSizeTag(allText)
        val showcase = meta?.let {
            ShowcaseCalculator.calculate(heightM, weightKg, sizeTag, bars.atk, bars.def, bars.sta, it)
        }
        val note = buildString {
            if (shinyFromColor) append("색상 이로치 추정(").append((shinyColor.shinyCloserFraction * 100).toInt()).append("%)")
            if (resolvedShadowMax.maxFromVisual) {
                if (isNotEmpty()) append(" · ")
                append("맥스 배경 감지")
            }
            if (isPurified) {
                if (isNotEmpty()) append(" · ")
                append("정화됨 인식")
            }
            if (costumeFromOcr) {
                if (isNotEmpty()) append(" · ")
                append("의상 감지")
            }
            if (isMegaEvolved) {
                if (isNotEmpty()) append(" · ")
                append("메가진화 보유")
            }
        }.takeIf { it.isNotEmpty() }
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
            ocrOk = allText.isNotBlank(),
            isShiny = isShiny,
            shinyFromOcr = shinyFromOcr,
            shinyFromColor = shinyFromColor,
            shinyConfidence = when {
                shinyFromOcr -> 1.0
                shinyFromColor -> 0.65
                else -> 0.0
            },
            hasBackground = hasBackground,
            backgroundConfidence = if (backgroundFromOcr) 1.0 else 0.0,
            isShadow = isShadow,
            shadowFromOcr = shadowFromOcr,
            shadowConfidence = if (shadowFromOcr) 1.0 else shadowVisual.confidence,
            isPurified = isPurified,
            isDynamax = isDynamax,
            isGigantamax = isGigantamax,
            maxFromVisual = resolvedShadowMax.maxFromVisual,
            isLucky = isLucky,
            luckyFromVisual = luckyFromVisual,
            catchYear = catchYear,
            isOldCatch = isOldCatch,
            isCostume = costumeFromOcr,
            isMegaEvolved = isMegaEvolved,
            typeIds = typeIds,
            heightM = heightM,
            weightKg = weightKg,
            sizeTag = sizeTag,
            formHint = formHint,
            showcase = showcase,
            visualNote = note
        )
    }

    /**
     * 갤럭시 폴드 등 2·3분할 화면 대응 분석:
     * 1) 사용자 지정 영역([customRect])이 있으면 해당 영역만 크롭해 분석.
     * 2) 없으면 화면 픽셀에서 분할선을 자동 탐지하고, IV 버튼 위치 우선 순으로 각 창을 분석.
     * 3) 자기 앱 UI 창은 배제하고 막대+이름/CP가 잡힌 포켓몬 GO 창 결과를 돌려준다.
     */
    fun analyzeWithSplitSupport(
        fullBitmap: Bitmap,
        customRect: ScreenRegionDetector.NormalizedRect?,
        fabCenterX: Int?,
        fabCenterY: Int?
    ): Analysis {
        val w = fullBitmap.width
        val h = fullBitmap.height
        if (customRect != null && !customRect.isFullScreen()) {
            val pane = customRect.toPaneRect(w, h)
            val cropped = cropPane(fullBitmap, pane) ?: return analyze(fullBitmap)
            return try {
                analyze(cropped).copy(detectedPaneRect = pane)
            } finally {
                if (cropped !== fullBitmap && !cropped.isRecycled) cropped.recycle()
            }
        }

        val panes = detectPanesOnBitmap(fullBitmap)
        val candidates = if (panes.size >= 2) {
            ScreenRegionDetector.orderCandidatesForTap(panes, fabCenterX, fabCenterY)
        } else {
            val unfolded = ScreenRegionDetector.fallbackPanesIfUnfolded(w, h)
            if (unfolded.isNotEmpty()) {
                val base = analyze(fullBitmap)
                if (base.barsDetected && (base.meta != null || base.cp != null) && !ScreenRegionDetector.isOwnAppText(base.fullText)) {
                    return base
                }
                ScreenRegionDetector.orderCandidatesForTap(unfolded, fabCenterX, fabCenterY)
            } else {
                return analyze(fullBitmap)
            }
        }

        var best: Analysis? = null
        var bestScore = -1
        for (pane in candidates) {
            val cropped = cropPane(fullBitmap, pane) ?: continue
            val res = try {
                analyze(cropped).copy(detectedPaneRect = pane)
            } finally {
                if (cropped !== fullBitmap && !cropped.isRecycled) cropped.recycle()
            }
            if (ScreenRegionDetector.isOwnAppText(res.fullText)) continue
            if (res.barsDetected && (res.meta != null || res.cp != null)) {
                return res
            }
            val score = (if (res.barsDetected) 4 else 0) +
                (if (res.meta != null) 3 else 0) +
                (if (res.cp != null) 2 else 0) +
                (if (res.ocrOk) 1 else 0)
            if (score > bestScore) {
                bestScore = score
                best = res
            }
        }
        return best ?: analyze(fullBitmap)
    }

    /** 자동 인식 배너용 분할 화면 대응 경량 OCR. */
    fun quickScanIdentityWithSplitSupport(
        fullBitmap: Bitmap,
        candidateCps: Set<Int>,
        customRect: ScreenRegionDetector.NormalizedRect?,
        lastPaneRect: ScreenRegionDetector.PaneRect?
    ): Pair<QuickIdentity, ScreenRegionDetector.PaneRect?>? {
        if (candidateCps.isEmpty()) return null
        val w = fullBitmap.width
        val h = fullBitmap.height
        if (customRect != null && !customRect.isFullScreen()) {
            val pane = customRect.toPaneRect(w, h)
            val cropped = cropPane(fullBitmap, pane) ?: return null
            return try {
                quickScanIdentity(cropped, candidateCps)?.let { it to pane }
            } finally {
                if (cropped !== fullBitmap && !cropped.isRecycled) cropped.recycle()
            }
        }

        if (lastPaneRect != null && lastPaneRect.width >= 80 && lastPaneRect.height >= 80 &&
            lastPaneRect.right <= w && lastPaneRect.bottom <= h
        ) {
            val cropped = cropPane(fullBitmap, lastPaneRect)
            if (cropped != null) {
                val quick = try {
                    quickScanIdentity(cropped, candidateCps)
                } finally {
                    if (cropped !== fullBitmap && !cropped.isRecycled) cropped.recycle()
                }
                if (quick != null) return quick to lastPaneRect
            }
        }

        val panes = detectPanesOnBitmap(fullBitmap)
        if (panes.size <= 1) {
            return quickScanIdentity(fullBitmap, candidateCps)?.let { it to null }
        }
        for (pane in panes) {
            val cropped = cropPane(fullBitmap, pane) ?: continue
            val quick = try {
                quickScanIdentity(cropped, candidateCps)
            } finally {
                if (cropped !== fullBitmap && !cropped.isRecycled) cropped.recycle()
            }
            if (quick != null) return quick to pane
        }
        return null
    }

    private fun detectPanesOnBitmap(bitmap: Bitmap): List<ScreenRegionDetector.PaneRect> {
        val w = bitmap.width
        val h = bitmap.height
        val frame = extractSmallFrame(bitmap, 360) ?: return listOf(ScreenRegionDetector.PaneRect(0, 0, w, h))
        val smallPanes = ScreenRegionDetector.detectSplitPanes(frame.pixels, frame.width, frame.height)
        if (smallPanes.size <= 1) return listOf(ScreenRegionDetector.PaneRect(0, 0, w, h))
        val sx = w.toFloat() / frame.width
        val sy = h.toFloat() / frame.height
        return smallPanes.map { p ->
            ScreenRegionDetector.PaneRect(
                left = (p.left * sx).toInt().coerceIn(0, w - 1),
                top = (p.top * sy).toInt().coerceIn(0, h - 1),
                right = (p.right * sx).toInt().coerceIn(1, w),
                bottom = (p.bottom * sy).toInt().coerceIn(1, h)
            )
        }
    }

    private fun cropPane(bitmap: Bitmap, pane: ScreenRegionDetector.PaneRect): Bitmap? {
        val l = pane.left.coerceIn(0, (bitmap.width - 1).coerceAtLeast(0))
        val t = pane.top.coerceIn(0, (bitmap.height - 1).coerceAtLeast(0))
        val cw = (pane.right - l).coerceIn(1, bitmap.width - l)
        val ch = (pane.bottom - t).coerceIn(1, bitmap.height - t)
        if (cw < 40 || ch < 40) return null
        return try {
            Bitmap.createBitmap(bitmap, l, t, cw, ch)
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 자동 화면 감지 배너용 초경량 OCR:
     * 1) 상단 CP 영역(y=2%~19%)만 먼저 읽어 저장된 [candidateCps]에 있는지 확인.
     * 2) CP가 일치할 때만 중앙 이름 영역(y=32%~56%)을 읽어 종을 확정한다.
     * 일치하는 CP가 없으면 즉시 null 반환해 배터리/CPU 사용을 최소화한다.
     */
    fun quickScanIdentity(bitmap: Bitmap, candidateCps: Set<Int>): QuickIdentity? {
        if (candidateCps.isEmpty()) return null
        val w = bitmap.width
        val h = bitmap.height
        if (w < 40 || h < 80) return null

        val cpRes = recognizeTopCpBand(bitmap, bottomRatio = 0.22f, includeHighContrastRetry = false)
        val cp = parseCp(cpRes.text, cpRes.lines, h) ?: return null
        if (cp !in candidateCps) return null

        val nameRes = recognizeCropBand(bitmap, 0.30f, 0.58f, latinFirstOnly = false)
        val meta = PokemonDatabase.findByNameRanked(
            allLines = nameRes.lines.map { it.text },
            nameBandLines = nameRes.lines.map { it.text },
            fullText = nameRes.text,
            cp = cp
        ) ?: PokemonDatabase.findByName(nameRes.text)
        return QuickIdentity(cp = cp, meta = meta, ocrOk = cpRes.text.isNotBlank())
    }

    private fun recognizeCropBand(
        bitmap: Bitmap,
        topRatio: Float,
        bottomRatio: Float,
        latinFirstOnly: Boolean
    ): OcrResult {
        val w = bitmap.width
        val h = bitmap.height
        val top = (h * topRatio).toInt().coerceIn(0, h - 1)
        val bottom = (h * bottomRatio).toInt().coerceIn(top + 1, h)
        val cropH = bottom - top
        if (cropH < 12) return OcrResult("", emptyList())
        var crop: Bitmap? = null
        return try {
            crop = Bitmap.createBitmap(bitmap, 0, top, w, cropH)
            val recognizers = if (latinFirstOnly) {
                listOfNotNull(latinRecognizer ?: koreanRecognizer)
            } else {
                listOfNotNull(koreanRecognizer, latinRecognizer)
            }
            val sb = StringBuilder()
            val lines = ArrayList<OcrLine>()
            for (rec in recognizers) {
                try {
                    val img = InputImage.fromBitmap(crop, 0)
                    val res: Text = Tasks.await(rec.process(img), 3, TimeUnit.SECONDS)
                    if (res.text.isNotBlank()) {
                        sb.append(res.text).append('\n')
                        for (block in res.textBlocks) {
                            for (line in block.lines) {
                                val t = line.text.trim()
                                if (t.isNotEmpty()) {
                                    lines.add(OcrLine(t, line.boundingBox?.top?.let { top + it } ?: top))
                                }
                            }
                        }
                    }
                    // 한국어 OCR로 이미 포켓몬 이름이 잡혔으면 라틴 OCR 생략해 속도 최적화
                    if (!latinFirstOnly && PokemonDatabase.findByNameLines(lines.map { it.text }) != null) {
                        break
                    }
                } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                } catch (_: Throwable) {
                }
            }
            OcrResult(sb.toString(), lines)
        } catch (_: Throwable) {
            OcrResult("", emptyList())
        } finally {
            try {
                if (crop != null && crop !== bitmap && !crop.isRecycled) crop.recycle()
            } catch (_: Throwable) {
            }
        }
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

    /**
     * 상단 CP 영역(x = 8%..92%, y = 0%..24%)을 잘라 업스케일(분할화면 대응) 후 Latin OCR로 읽는다.
     * 1차에서 CP 숫자가 잡히지 않으면 밝은 흰색 글자만 추출한 고대비 이진화 이미지로 1회 재시도한다.
     */
    private fun recognizeTopCpBand(
        bitmap: Bitmap,
        bottomRatio: Float = 0.24f,
        includeHighContrastRetry: Boolean = true
    ): OcrResult {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 40 || h < 60) return OcrResult("", emptyList())
        val left = (w * 0.08f).toInt().coerceIn(0, w - 1)
        val right = (w * 0.92f).toInt().coerceIn(left + 1, w)
        val top = 0
        val bottom = (h * bottomRatio).toInt().coerceIn(1, h)
        val cropW = right - left
        val cropH = bottom - top
        if (cropW < 24 || cropH < 16) return OcrResult("", emptyList())

        val recognizer = latinRecognizer ?: koreanRecognizer ?: return OcrResult("", emptyList())
        var crop: Bitmap? = null
        var scaled: Bitmap? = null
        var contrast: Bitmap? = null
        return try {
            crop = Bitmap.createBitmap(bitmap, left, top, cropW, cropH)
            val desiredScale = if (w < 700) 2.2f else 1.8f
            val maxW = 1400f
            val scale = minOf(desiredScale, maxW / cropW.toFloat()).coerceAtLeast(1.0f)
            val work = if (scale > 1.05f) {
                Bitmap.createScaledBitmap(
                    crop,
                    maxOf(1, Math.round(cropW * scale)),
                    maxOf(1, Math.round(cropH * scale)),
                    true
                ).also { scaled = it }
            } else {
                crop
            }

            fun runLatin(target: Bitmap): OcrResult {
                val sb = StringBuilder()
                val outLines = ArrayList<OcrLine>()
                try {
                    val img = InputImage.fromBitmap(target, 0)
                    val res: Text = Tasks.await(recognizer.process(img), 4, TimeUnit.SECONDS)
                    if (res.text.isNotBlank()) {
                        sb.append(res.text).append('\n')
                        for (block in res.textBlocks) {
                            for (line in block.lines) {
                                val t = line.text.trim()
                                if (t.isNotEmpty()) {
                                    val mappedTop = line.boundingBox?.top?.let { bTop ->
                                        top + Math.round(bTop / scale)
                                    } ?: top
                                    outLines.add(OcrLine(t, mappedTop))
                                }
                            }
                        }
                    }
                } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt()
                } catch (_: Throwable) {
                }
                return OcrResult(sb.toString(), outLines)
            }

            val first = runLatin(work)
            if (parseCp(first.text, first.lines, h) != null || !includeHighContrastRetry) {
                return first
            }

            // 1차 실패 시 밝은 흰색 CP 글자만 남긴 고대비 이진화 패스 재시도
            val hc = createHighContrastWhiteTextBitmap(work).also { contrast = it } ?: return first
            val second = runLatin(hc)
            val mergedText = buildString {
                if (second.text.isNotBlank()) append(second.text).append('\n')
                if (first.text.isNotBlank()) append(first.text)
            }
            val mergedLines = ArrayList<OcrLine>(second.lines.size + first.lines.size).apply {
                addAll(second.lines)
                addAll(first.lines)
            }
            OcrResult(mergedText, mergedLines)
        } catch (_: Throwable) {
            OcrResult("", emptyList())
        } finally {
            try {
                if (contrast != null && !contrast!!.isRecycled) contrast!!.recycle()
            } catch (_: Throwable) {
            }
            try {
                if (scaled != null && scaled !== crop && !scaled!!.isRecycled) scaled!!.recycle()
            } catch (_: Throwable) {
            }
            try {
                if (crop != null && crop !== bitmap && !crop!!.isRecycled) crop!!.recycle()
            } catch (_: Throwable) {
            }
        }
    }

    /** 밝은 흰색 글자(CP)를 검은색으로, 배경 하늘을 흰색으로 이진화해 OCR 대비를 높인다. */
    private fun createHighContrastWhiteTextBitmap(src: Bitmap): Bitmap? {
        return try {
            val w = src.width
            val h = src.height
            if (w <= 0 || h <= 0) return null
            val px = IntArray(w * h)
            src.getPixels(px, 0, w, 0, 0, w, h)
            for (i in px.indices) {
                val p = px[i]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val mn = minOf(r, g, b)
                val mx = maxOf(r, g, b)
                val isBrightWhite = mn >= 190 && (mx - mn) <= 55
                px[i] = if (isBrightWhite) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
            Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseCp(text: String, lines: List<OcrLine>, bitmapHeight: Int): Int? =
        VisualFeatureDetector.parseCpFromOcr(
            text = text,
            positionedLines = lines.map { it.text to it.top },
            bitmapHeight = bitmapHeight
        )

    // ---------------------------------------------------------------- Types

    /**
     * 평가 화면의 타입 표시(HP 바 아래, 보통 화면 세로 38%~62%)를 읽는다.
     * 예: "풀 / 독", "얼음 / 강철", "악". 밴드에서 못 찾으면 '/'가 든 두 타입 줄만 보조로 본다.
     */
    private fun parseTypes(lines: List<OcrLine>, bitmapHeight: Int): List<String> {
        if (lines.isEmpty()) return emptyList()
        val top = (bitmapHeight * 0.38f).toInt()
        val bottom = (bitmapHeight * 0.62f).toInt()
        val bandLines = lines.filter { line ->
            val t = line.top ?: return@filter false
            t in top..bottom
        }.map { it.text }
        val fromBand = VisualFeatureDetector.typesInLines(bandLines)
        if (fromBand.isNotEmpty()) return fromBand
        val pairLines = lines.map { it.text }.filter { it.contains('/') || it.contains('|') || it.contains('·') }
        return VisualFeatureDetector.typesInLines(pairLines)
    }

    // ---------------------------------------------------------------- Bars

    private class SmallFrame(val pixels: IntArray, val width: Int, val height: Int)

    /** 그림자/정화/맥스배경/이로치 판정이 공통으로 쓰는 480px 축소 픽셀 버퍼. */
    private fun extractSmallFrame(bitmap: Bitmap, maxWidth: Int): SmallFrame? {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 40 || h < 40) return null
        val targetW = minOf(maxWidth, w)
        var scaled: Bitmap? = null
        return try {
            val work = if (targetW == w) {
                bitmap
            } else {
                val targetH = maxOf(1, Math.round(h * (targetW.toFloat() / w)))
                Bitmap.createScaledBitmap(bitmap, targetW, targetH, true).also { scaled = it }
            }
            val bw = work.width
            val bh = work.height
            val pixels = IntArray(bw * bh)
            work.getPixels(pixels, 0, bw, 0, 0, bw, bh)
            SmallFrame(pixels, bw, bh)
        } catch (_: Throwable) {
            null
        } finally {
            try {
                val toRecycle = scaled
                if (toRecycle != null && toRecycle !== bitmap && !toRecycle.isRecycled) toRecycle.recycle()
            } catch (_: Throwable) {
            }
        }
    }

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
