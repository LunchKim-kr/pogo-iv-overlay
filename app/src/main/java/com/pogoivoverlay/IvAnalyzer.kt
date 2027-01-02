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
        /** CP를 그대로 믿어도 되는지(종·IV·HP와 맞거나, 비교할 수 없을 때 'CP'까지 또렷이 읽음). */
        val cpConfirmed: Boolean = false,
        /** CP가 가려져 종·IV·최대 HP로 계산한 값인지. */
        val cpComputed: Boolean = false,
        /** 계산한 CP가 여러 개라 사용자가 골라야 할 때의 후보. */
        val cpOptions: List<Int> = emptyList(),
        /** 종·CP 판단에 쓴 근거. 가려진 CP를 다음 장면에서 다시 읽을 때 쓴다. */
        val evidence: SpeciesInferer.Evidence? = null,
        /** 종을 확정하지 못해 '예상'으로 보여 줘야 하는지. */
        val nameEstimated: Boolean = false,
        /** 예상이 틀렸을 때 고를 만한 다른 종. */
        val nameAlternatives: List<PokemonMeta> = emptyList(),
        val atk: Int,
        val def: Int,
        val sta: Int,
        val barsDetected: Boolean,
        val barsFound: Int,
        val ocrOk: Boolean,
        /** 막대 값을 믿어도 되는지. false면 사용자가 확인하기 전에는 저장하지 않는다. */
        val barsConfident: Boolean = false,
        /** 화면에서 읽은 최대 HP(CP·IV 일치 확인용). */
        val maxHp: Int? = null,
        /** 그림자/맥스 여부를 화면만으로 정하지 못했는지. */
        val formUncertain: Boolean = false,
        /** 진단 내보내기용 측정값(OCR 원문은 담지 않는다). */
        val measurements: Measurements? = null,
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
        /** 키 앞자리가 팀 리더에 가려져 종 기준값으로 채웠는지. */
        val heightEstimated: Boolean = false,
        /** CP·HP·말풍선이 화면 가운데를 가로지르는지(창 하나가 이 그림 전체를 쓴다는 증거). */
        val singleWindow: Boolean = false,
        /** 화면에 보인 지역폼 단서(예: "알로라"). */
        val formHint: String? = null,
        /** 🏆 쇼케이스 예상 점수(종 기준값이 있을 때). */
        val showcase: ShowcaseCalculator.Breakdown? = null,
        /** 화면에 보인 특이사항(디버깅/안내용). */
        val visualNote: String? = null
    )

    /** 판정에 쓴 측정값. 좌표는 모두 분석한 창 기준 0~1. */
    data class Measurements(
        val width: Int,
        val height: Int,
        val bars: BarDetector.Result,
        val cpCandidates: List<CpReader.Candidate>,
        val cpLeft: Float?,
        val cpRight: Float?,
        val shadow: VisualFeatureDetector.ShadowResult,
        val magentaSkyFraction: Double,
        val shadowFromOcr: Boolean,
        val maxFromOcr: Boolean,
        /** 가린 화면 조각(PNG). 메모리에만 두며 사용자가 내보낼 때만 파일로 쓴다. */
        val maskedPng: ByteArray?
    )

    /** 자동 화면 감지 배너용 초경량 식별 결과. */
    data class QuickIdentity(
        val cp: Int,
        val meta: PokemonMeta?,
        val ocrOk: Boolean
    )

    private data class OcrLine(
        val text: String,
        val top: Int?,
        val left: Int? = null,
        val right: Int? = null,
        val bottom: Int? = null,
        val source: String = ""
    )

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
        allLines.addAll(band.lines.map { it.copy(source = "band") })
        allLines.addAll(full.lines.map { it.copy(source = "full") })
        val allText = buildString {
            if (topCpBand.text.isNotBlank()) append(topCpBand.text).append('\n')
            if (band.text.isNotBlank()) append(band.text).append('\n')
            if (full.text.isNotBlank()) append(full.text)
        }.trim()

        val bars = detectBars(bitmap)
        val cpCandidates = CpReader.candidates(
            allLines.map { line ->
                val center = if (line.left != null && line.right != null) (line.left + line.right) / 2f / bitmap.width else null
                CpReader.Line(line.text, line.top, line.source, center)
            },
            bitmap.height
        )
        val maxHp = CpReader.parseMaxHp(allLines.map { it.text })
        // 종을 찾을 때 쓸 1차 CP. 종과 IV를 알게 된 뒤 아래에서 후보를 다시 비교한다.
        val firstCp = cpCandidates.firstOrNull()?.value ?: parseCp(allText, allLines, bitmap.height)
        val formHint = VisualFeatureDetector.regionFormIn(allText)
        val typeIds = parseTypes(allLines, bitmap.height)
        val shinyFromOcr = VisualFeatureDetector.shinyKeywordIn(allText)
        val luckyFromOcr = VisualFeatureDetector.luckyKeywordIn(allText)
        val backgroundFromOcr = VisualFeatureDetector.specialBackgroundKeywordIn(allText)
        val purifiedFromOcr = VisualFeatureDetector.purifiedKeywordIn(allText)
        val shadowFromOcr = VisualFeatureDetector.shadowKeywordIn(allText)
        // 시각 판정용 480px 축소 픽셀 버퍼를 한 번만 만들어 재사용한다(속도·메모리 절약).
        val smallFrame = extractSmallFrame(bitmap, 480)
        val maxIcon = smallFrame != null &&
            VisualFeatureDetector.detectMaxIcon(smallFrame.pixels, smallFrame.width, smallFrame.height)
        val dynamaxFromOcr = maxIcon || VisualFeatureDetector.dynamaxKeywordIn(allText)
        val gigantamaxFromOcr = VisualFeatureDetector.gigantamaxKeywordIn(allText)
        val costumeFromOcr = VisualFeatureDetector.costumeKeywordIn(allText)
        val megaFromOcr = VisualFeatureDetector.megaEvolvedKeywordIn(allText)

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
                // 그림자 쪽 추정으로 맥스 신호를 미리 지우지 않는다. 충돌은 resolveShadowAndMax가 정한다.
                isShadowHint = false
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
        val nameMatch = PokemonDatabase.findByNameRanked(
            allLines = lineNames,
            nameBandLines = nameBandLines,
            fullText = allText,
            formHint = formHint,
            typeIds = typeIds,
            shadow = isShadow,
            cp = firstCp,
            atk = if (bars.confident) bars.atk else null,
            def = if (bars.confident) bars.def else null,
            sta = if (bars.confident) bars.sta else null
        ) ?: PokemonDatabase.findByName(allText)?.let { m ->
            var picked = if (formHint != null) PokemonDatabase.formByLabel(m, formHint) ?: m else m
            if (typeIds.isNotEmpty()) picked = PokemonDatabase.matchFormByTypes(picked, typeIds) ?: picked
            if (isShadow) picked = PokemonDatabase.shadowFormOf(picked) ?: picked
            picked
        }
        // 이름 칸은 별명일 수 있으므로 말풍선·사탕·수치까지 합쳐 종을 정한다.
        val sizeReadings = ShowcaseCalculator.readSizes(allText)
        val evidence = SpeciesInferer.Evidence(
            lines = lineNames,
            cps = cpCandidates,
            maxHp = maxHp,
            atk = if (bars.confident) bars.atk else null,
            def = if (bars.confident) bars.def else null,
            sta = if (bars.confident) bars.sta else null,
            typeIds = typeIds,
            sizes = sizeReadings,
            formHint = formHint,
            shadow = isShadow,
            nameMatch = nameMatch
        )
        val inferred = SpeciesInferer.infer(evidence)
        val meta = inferred?.meta
        val cpCandidate = CpReader.choose(
            candidates = cpCandidates,
            meta = meta,
            atk = if (bars.confident) bars.atk else null,
            def = if (bars.confident) bars.def else null,
            sta = if (bars.confident) bars.sta else null,
            maxHp = maxHp
        )
        val cp = inferred?.cp ?: cpCandidate?.value ?: firstCp
        val cpLine = cpCandidates.firstOrNull { it.value == cp }?.let { c ->
            allLines.firstOrNull { it.text in c.lineTexts && it.left != null && it.right != null }
        }
        val singleWindow = allLines.any { line ->
            val l = line.left
            val r = line.right
            l != null && r != null && l < bitmap.width * 0.49f && r > bitmap.width * 0.51f &&
                (line === cpLine || CpReader.isHpLine(line.text) || SpeciesInferer.isBubbleLine(line.text))
        }
        // 진단 그림에는 줄 전체가 'CP 숫자'뿐인 곳만 그대로 남긴다.
        val cpBox = allLines.firstNotNullOfOrNull { line ->
            val left = line.left ?: return@firstNotNullOfOrNull null
            val top = line.top ?: return@firstNotNullOfOrNull null
            val right = line.right ?: return@firstNotNullOfOrNull null
            val bottom = line.bottom ?: return@firstNotNullOfOrNull null
            if (!CpReader.isCpOnly(line.text) || top > bitmap.height * 0.24f) return@firstNotNullOfOrNull null
            BarDetector.Bounds(
                left = left.toFloat() / bitmap.width,
                top = top.toFloat() / bitmap.height,
                right = right.toFloat() / bitmap.width,
                bottom = bottom.toFloat() / bitmap.height
            )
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
        // 크기 배지는 키 바로 위에 있다. 아래쪽 "사탕XL"의 일부를 배지로 읽지 않도록 위치를 제한한다.
        val readTag = ShowcaseCalculator.parseSizeTag(
            allLines.filter { it.top != null && it.top < bitmap.height * 0.54f }.joinToString("\n") { it.text }
        )
        val size = ShowcaseCalculator.resolve(sizeReadings, meta, readTag)
        val sizeTag = ShowcaseCalculator.sizeTagFor(readTag, size.heightM, size.heightEstimated, meta)
        val heightM = size.heightM
        val weightKg = size.weightKg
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
            cpConfirmed = cp != null && when (
                if (bars.confident && maxHp != null) CpReader.check(meta, bars.atk, bars.def, bars.sta, cp, maxHp)
                else CpReader.Consistency.UNKNOWN
            ) {
                CpReader.Consistency.MATCH -> true
                CpReader.Consistency.MISMATCH -> false
                CpReader.Consistency.UNKNOWN -> cpCandidates.any { it.value == cp && it.strictPrefix }
            },
            evidence = evidence,
            nameEstimated = inferred != null && !inferred.certain,
            nameAlternatives = inferred?.alternatives.orEmpty(),
            atk = bars.atk,
            def = bars.def,
            sta = bars.sta,
            barsDetected = bars.detected,
            barsFound = bars.barsFound,
            ocrOk = allText.isNotBlank(),
            barsConfident = bars.confident,
            maxHp = maxHp,
            formUncertain = resolvedShadowMax.uncertain,
            measurements = Measurements(
                width = bitmap.width,
                height = bitmap.height,
                bars = bars,
                cpCandidates = cpCandidates.take(8),
                cpLeft = cpLine?.left?.let { it.toFloat() / bitmap.width },
                cpRight = cpLine?.right?.let { it.toFloat() / bitmap.width },
                shadow = shadowVisual,
                magentaSkyFraction = maxVisual.magentaSkyFraction,
                shadowFromOcr = shadowFromOcr,
                maxFromOcr = dynamaxFromOcr || gigantamaxFromOcr,
                maskedPng = DiagnosticExporter.maskedPng(bitmap, bars.bounds.takeIf { bars.confident }, cpBox)
            ),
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
            heightEstimated = size.heightEstimated,
            singleWindow = singleWindow,
            formHint = formHint,
            showcase = showcase,
            visualNote = note
        )
    }

    /**
     * [prior]에서 CP가 날개 등에 가려졌을 때 새 장면의 맨 위만 다시 읽는다.
     * 그 사이 다른 포켓몬으로 넘겼을 수 있으므로, 종·IV·HP와 맞거나(막대를 읽은 경우)
     * 최대 HP가 그대로일 때만 받아들인다.
     */
    fun rereadCp(fullBitmap: Bitmap, prior: Analysis): Analysis {
        val evidence = prior.evidence ?: return prior
        val pane = prior.detectedPaneRect
        val bitmap = if (pane != null) cropPane(fullBitmap, pane) ?: return prior else fullBitmap
        return try {
            val seen = CpReader.candidates(
                recognizeTopCpBand(bitmap).lines.map { line ->
                    val center = if (line.left != null && line.right != null) (line.left + line.right) / 2f / bitmap.width else null
                    CpReader.Line(line.text, line.top, line.source, center)
                },
                bitmap.height
            )
            if (seen.isEmpty()) return prior
            if (evidence.atk != null && evidence.maxHp != null) {
                val again = SpeciesInferer.infer(evidence.copy(cps = seen))
                if (again?.cp != null && (prior.nameEstimated || prior.meta == null || again.meta.speciesId == prior.meta.speciesId)) {
                    return if (again.meta.speciesId == prior.meta?.speciesId) {
                        prior.copy(
                            cp = again.cp, cpConfirmed = true,
                            nameEstimated = !again.certain, nameAlternatives = again.alternatives
                        )
                    } else {
                        // CP를 알고 나니 다른 종이 더 잘 맞으면 키·점수 등도 달라지므로 처음부터 다시 판정한다.
                        analyze(bitmap).copy(detectedPaneRect = pane).takeIf { it.cpConfirmed && it.maxHp == prior.maxHp } ?: prior
                    }
                }
                // 부분만 보인 숫자도 모아 두면 계산한 CP 중에서 고를 때 도움이 된다.
                return prior.copy(evidence = evidence.copy(cps = (evidence.cps + seen).distinctBy { it.value to it.strictPrefix }))
            }
            val clear = seen.firstOrNull { it.strictPrefix } ?: return prior
            val hp = CpReader.parseMaxHp(recognizeMiddleUpperBand(bitmap).lines.map { it.text })
            if (hp != null && hp == prior.maxHp) prior.copy(cp = clear.value, cpConfirmed = true) else prior
        } catch (_: Throwable) {
            prior
        } finally {
            if (bitmap !== fullBitmap && !bitmap.isRecycled) bitmap.recycle()
        }
    }

    /** 여러 장면에서도 CP를 못 읽었으면 종·IV·최대 HP로 계산한다. */
    fun completeCp(result: Analysis): Analysis {
        val e = result.evidence
        if (result.cpConfirmed || result.nameEstimated || e?.atk == null || e.def == null || e.sta == null) return result
        val possible = CpReader.possibleCps(result.meta, e.atk, e.def, e.sta, e.maxHp)
        if (possible.isEmpty()) return result
        val value = CpReader.complete(e.cps, possible)
        if (value != null) return result.copy(cp = value, cpConfirmed = true, cpComputed = true)
        // 또렷하게 읽은 숫자가 있으면 그대로 두고, 조각만 읽었으면 틀린 CP를 보여 주지 않는다.
        val clear = e.cps.any { it.strictPrefix }
        return result.copy(cp = if (clear) result.cp else null, cpOptions = possible.takeIf { it.size <= 4 }.orEmpty())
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

        // 확실히 읽은 막대가 다른 모든 근거보다 우선한다(추정 막대가 먼저 잡힌 창에서 멈추지 않게).
        // CP·HP·개체값·종이 서로 맞으면 창을 제대로 고른 것이다.
        fun isConsistent(res: Analysis): Boolean = res.barsConfident && res.maxHp != null &&
            CpReader.check(res.meta, res.atk, res.def, res.sta, res.cp, res.maxHp) == CpReader.Consistency.MATCH

        fun scoreOf(res: Analysis): Int = (if (res.barsConfident) 8 else 0) +
            (if (isConsistent(res)) 6 else 0) +
            (if (res.barsDetected) 4 else 0) +
            (if (res.meta != null) 3 else 0) +
            (if (res.cp != null) 2 else 0) +
            (if (res.ocrOk) 1 else 0)

        var best: Analysis? = null
        var bestScore = -1
        val panes = detectPanesOnBitmap(fullBitmap)
        val candidates = if (panes.size >= 2) {
            ScreenRegionDetector.orderCandidatesForTap(panes, fabCenterX, fabCenterY)
        } else {
            val halves = ScreenRegionDetector.fallbackPanesIfUnfolded(w, h)
            if (halves.isEmpty()) return analyze(fullBitmap)
            val base = analyze(fullBitmap)
            if (!ScreenRegionDetector.isOwnAppText(base.fullText)) {
                val bars = base.measurements?.bars?.bounds
                if (base.barsConfident && (base.meta != null || base.cp != null) &&
                    (bars == null || base.singleWindow || ScreenRegionDetector.spansWholeScreen(
                        bars.left, bars.right, base.measurements.cpLeft, base.measurements.cpRight
                    ))
                ) {
                    return base
                }
                // 막대가 한쪽 반에만 있으면 옆 창의 글자·색이 섞였을 수 있다. 창을 나눠 다시 읽고,
                // 나눈 쪽이 더 나쁘면 전체 결과로 돌아온다.
                best = base
                bestScore = scoreOf(base)
            }
            // OCR은 느리므로 막대가 실제로 보이는 창만 읽는다.
            val withBars = (halves + ScreenRegionDetector.quadrantPanes(w, h)).filter { paneHasBars(fullBitmap, it) }
            ScreenRegionDetector.orderCandidatesForTap(withBars.ifEmpty { halves }, fabCenterX, fabCenterY)
        }

        for (pane in candidates) {
            val cropped = cropPane(fullBitmap, pane) ?: continue
            val res = try {
                analyze(cropped).copy(detectedPaneRect = pane)
            } finally {
                if (cropped !== fullBitmap && !cropped.isRecycled) cropped.recycle()
            }
            if (ScreenRegionDetector.isOwnAppText(res.fullText)) continue
            val score = scoreOf(res)
            if (res.barsConfident && res.meta != null && res.cp != null && score >= bestScore) {
                return res
            }
            // 점수가 같으면 다른 창이 섞이지 않은 분할 결과를 전체 화면 결과보다 믿는다.
            if (score > bestScore || (score == bestScore && best?.detectedPaneRect == null)) {
                bestScore = score
                best = res
            }
        }
        // 나눈 창에서 CP나 종을 못 읽었으면 전체 화면을 창으로 잘못 자른 것일 수 있다. 통째로 읽은 결과와 비교한다.
        val split = best
        if (panes.size >= 2 && (split == null || split.meta == null || split.cp == null || !split.barsConfident)) {
            val whole = analyze(fullBitmap)
            if (!ScreenRegionDetector.isOwnAppText(whole.fullText) &&
                (split == null || (scoreOf(whole) > bestScore && (whole.singleWindow || isConsistent(whole))))
            ) {
                return whole
            }
        }
        return best ?: analyze(fullBitmap)
    }

    private fun paneHasBars(bitmap: Bitmap, pane: ScreenRegionDetector.PaneRect): Boolean {
        val cropped = cropPane(bitmap, pane) ?: return false
        return try {
            detectBars(cropped).detected
        } catch (_: Throwable) {
            false
        } finally {
            if (cropped !== bitmap && !cropped.isRecycled) cropped.recycle()
        }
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
        val lines = nameRes.lines.map { it.text }
        val nameMatch = PokemonDatabase.findByNameRanked(
            allLines = lines,
            nameBandLines = lines,
            fullText = nameRes.text,
            cp = cp
        ) ?: PokemonDatabase.findByName(nameRes.text)
        // 별명을 다른 포켓몬으로 오해하면 저장된 개체를 못 찾는다. 이름이 그대로 보일 때만 종을 쓰고,
        // 아니면 CP가 유일한 기록만 찾게 둔다.
        val meta = nameMatch?.takeIf { m ->
            val want = PokemonDatabase.normalizeName(m.baseKo)
            lines.any { PokemonDatabase.normalizeName(it).startsWith(want) && !it.contains("의 ") }
        }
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
                            val box = line.boundingBox
                            if (t.isNotEmpty()) lines.add(OcrLine(t, box?.top, box?.left, box?.right, box?.bottom))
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
                OcrLine(
                    text = line.text,
                    top = mappedTop,
                    left = line.left?.let { Math.round(it / scale) },
                    right = line.right?.let { Math.round(it / scale) },
                    bottom = line.bottom?.let { top + Math.round(it / scale) }
                )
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
     * 정식 스캔에서는 밝은 흰색 글자만 추출한 고대비 이미지로 한 번 더 읽어, 그럴듯한 오독을 걸러 낼 후보를 더한다.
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
        var local: Bitmap? = null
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

            fun runOcr(engine: TextRecognizer, target: Bitmap, source: String): OcrResult {
                val sb = StringBuilder()
                val outLines = ArrayList<OcrLine>()
                try {
                    val img = InputImage.fromBitmap(target, 0)
                    val res: Text = Tasks.await(engine.process(img), 4, TimeUnit.SECONDS)
                    if (res.text.isNotBlank()) {
                        sb.append(res.text).append('\n')
                        for (block in res.textBlocks) {
                            for (line in block.lines) {
                                val t = line.text.trim()
                                if (t.isNotEmpty()) {
                                    val mappedTop = line.boundingBox?.top?.let { bTop ->
                                        top + Math.round(bTop / scale)
                                    } ?: top
                                    val box = line.boundingBox
                                    outLines.add(
                                        OcrLine(
                                            text = t,
                                            top = mappedTop,
                                            left = box?.left?.let { left + Math.round(it / scale) },
                                            right = box?.right?.let { left + Math.round(it / scale) },
                                            bottom = box?.bottom?.let { top + Math.round(it / scale) },
                                            source = source
                                        )
                                    )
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

            val first = runOcr(recognizer, work, "top")
            if (!includeHighContrastRetry) return first

            val results = arrayListOf(first)
            createHighContrastWhiteTextBitmap(work)?.let { hc ->
                contrast = hc
                results.add(runOcr(recognizer, hc, "contrast"))
            }
            // 두 번의 읽기가 같은 CP로 모이지 않으면 다른 방법으로 더 읽어 본다.
            fun agreed(): Boolean = CpReader.candidates(
                results.flatMap { it.lines }.map { CpReader.Line(it.text, it.top, it.source) }, h
            ).any { it.strictPrefix && it.sources.size >= 2 }
            if (!agreed()) {
                koreanRecognizer?.takeIf { it !== recognizer }?.let { results.add(runOcr(it, work, "korean")) }
            }
            if (!agreed()) {
                createLocalContrastBitmap(work)?.let { lc ->
                    local = lc
                    results.add(runOcr(recognizer, lc, "local"))
                }
            }
            OcrResult(
                results.map { it.text }.filter { it.isNotBlank() }.joinToString("\n"),
                results.flatMap { it.lines }
            )
        } catch (_: Throwable) {
            OcrResult("", emptyList())
        } finally {
            try {
                if (contrast != null && !contrast!!.isRecycled) contrast!!.recycle()
            } catch (_: Throwable) {
            }
            try {
                if (local != null && !local!!.isRecycled) local!!.recycle()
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

    private fun createLocalContrastBitmap(src: Bitmap): Bitmap? = try {
        val px = IntArray(src.width * src.height)
        src.getPixels(px, 0, src.width, 0, 0, src.width, src.height)
        Bitmap.createBitmap(
            CpReader.localContrastText(px, src.width, src.height), src.width, src.height, Bitmap.Config.ARGB_8888
        )
    } catch (_: Throwable) {
        null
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
