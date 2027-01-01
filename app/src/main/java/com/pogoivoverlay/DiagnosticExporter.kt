package com.pogoivoverlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 오인식을 재현하기 위한 진단 파일(가린 화면 조각 + 측정값).
 *
 *  - 마지막 스캔 한 건만 메모리에 두고, 사용자가 내보내기를 누를 때만 파일로 만든다.
 *  - 화면 전체를 글자를 읽을 수 없는 크기의 색 타일로 뭉갠 뒤, 내용이 확인된
 *    'CP 숫자' 줄과 확실히 찾은 막대만 그대로 옮긴다. 분할화면의 다른 앱, 이름·별명,
 *    포획 날짜·장소가 읽히지 않게 하기 위해서다.
 *  - 측정값은 정해진 항목만 쓴다. OCR로 읽은 문장은 넣지 않는다.
 */
object DiagnosticExporter {

    data class Snapshot(
        val measurements: IvAnalyzer.Measurements,
        val speciesId: String?,
        val cp: Int?,
        val maxHp: Int?,
        val isShadow: Boolean,
        val isDynamax: Boolean,
        val isGigantamax: Boolean,
        val formUncertain: Boolean,
        val splitPane: Boolean,
        /** 이 스캔으로 저장된 기록(사용자가 고친 정답을 함께 내보내는 데 쓴다). */
        val historyId: Long? = null
    )

    @Volatile
    var last: Snapshot? = null

    private const val OUT_WIDTH = 540
    private const val TILE_COLUMNS = 48
    private const val KEEP_FILES_MS = 24 * 3_600_000L

    /**
     * 가린 화면. [bars]는 확실히 찾은 막대 영역, [cp]는 줄 전체가 'CP 숫자'뿐인 글자 영역이며
     * 둘 다 확인되지 않았으면 null로 넘긴다.
     */
    fun maskedPng(src: Bitmap, bars: BarDetector.Bounds?, cp: BarDetector.Bounds?): ByteArray? {
        var out: Bitmap? = null
        var tiny: Bitmap? = null
        return try {
            val outW = minOf(OUT_WIDTH, src.width)
            val outH = maxOf(1, Math.round(src.height * (outW.toFloat() / src.width)))
            val target = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888).also { out = it }

            val canvas = Canvas(target)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)

            fun region(l: Float, t: Float, r: Float, b: Float, w: Int, h: Int) = Rect(
                (w * l.coerceIn(0f, 1f)).toInt(),
                (h * t.coerceIn(0f, 1f)).toInt(),
                (w * r.coerceIn(0f, 1f)).toInt(),
                (h * b.coerceIn(0f, 1f)).toInt()
            )

            fun copy(l: Float, t: Float, r: Float, b: Float) {
                canvas.drawBitmap(
                    src,
                    region(l, t, r, b, src.width, src.height),
                    region(l, t, r, b, outW, outH),
                    paint
                )
            }

            // 타일 하나가 글자 한 자만 하도록, 작은 창에서도 반드시 16배 이상 줄인다.
            val tw = minOf(TILE_COLUMNS, src.width / 16).coerceAtLeast(1)
            val th = (src.height * tw / src.width).coerceAtLeast(1)
            val small = Bitmap.createScaledBitmap(src, tw, th, true).also { tiny = it }
            canvas.drawBitmap(small, null, Rect(0, 0, outW, outH), null)
            cp?.let { copy(it.left, it.top, it.right, it.bottom) }
            bars?.let { copy(it.left, it.top, it.right, it.bottom) }
            ByteArrayOutputStream().use { bos ->
                target.compress(Bitmap.CompressFormat.PNG, 100, bos)
                bos.toByteArray()
            }
        } catch (_: Throwable) {
            null
        } finally {
            out?.recycle()
            if (tiny !== src) tiny?.recycle()
        }
    }

    fun buildJson(s: Snapshot, appVersion: String, corrected: HistoryEntry?): JSONObject {
        val m = s.measurements
        fun ratio(v: Double) = Math.round(v * 1000) / 1000.0
        return JSONObject().apply {
            put("format", 1)
            put("appVersion", appVersion)
            put("width", m.width)
            put("height", m.height)
            put("splitPane", s.splitPane)
            put("bars", JSONObject().apply {
                put("method", m.bars.method)
                put("detected", m.bars.detected)
                put("confident", m.bars.confident)
                put("iv", JSONArray(listOf(m.bars.atk, m.bars.def, m.bars.sta)))
                m.bars.bounds?.let { b ->
                    put("bounds", JSONArray(listOf(b.left, b.top, b.right, b.bottom).map { ratio(it.toDouble()) }))
                }
                put("cells", JSONArray(m.bars.cellColors.map { row ->
                    JSONArray(row.map { String.format("%06X", it) })
                }))
            })
            put("cp", s.cp ?: JSONObject.NULL)
            put("maxHp", s.maxHp ?: JSONObject.NULL)
            put("cpCandidates", JSONArray(m.cpCandidates.map { c ->
                JSONObject().put("value", c.value).put("score", c.score)
                    .put("strictPrefix", c.strictPrefix).put("sources", JSONArray(c.sources.toList()))
            }))
            put("form", JSONObject().apply {
                put("isShadow", s.isShadow)
                put("isDynamax", s.isDynamax)
                put("isGigantamax", s.isGigantamax)
                put("uncertain", s.formUncertain)
                put("shadowFromOcr", m.shadowFromOcr)
                put("maxFromOcr", m.maxFromOcr)
                put("purpleSky", ratio(m.shadow.purpleSkyFraction))
                put("flame", ratio(m.shadow.flameFraction))
                put("salmonButton", ratio(m.shadow.salmonButtonFraction))
                put("greenButton", ratio(m.shadow.greenButtonFraction))
                put("magentaSky", ratio(m.magentaSkyFraction))
            })
            put("speciesId", s.speciesId ?: JSONObject.NULL)
            // 사용자가 저장·수정한 값 = 회귀 테스트의 정답.
            put("corrected", corrected?.let { e ->
                JSONObject().put("speciesId", e.speciesId ?: JSONObject.NULL).put("cp", e.cp ?: JSONObject.NULL)
                    .put("iv", JSONArray(listOf(e.atk, e.def, e.sta)))
                    .put("isDynamax", e.isDynamax).put("isGigantamax", e.isGigantamax)
                    .put("isPurified", e.isPurified).put("edited", e.manuallyEdited)
                    .put("confirmed", !e.needsCheck)
            } ?: JSONObject.NULL)
        }
    }

    /**
     * 공유할 zip을 캐시 폴더에 만든다. 이미 공유한 주소로 다른 스캔이 읽히지 않도록 매번 새 이름을 쓰고,
     * 받는 앱이 다 읽었을 하루 지난 파일만 지운다.
     */
    fun writeZip(context: Context, snapshot: Snapshot): File? = try {
        val dir = File(context.cacheDir, "diagnostics")
        dir.mkdirs()
        val now = System.currentTimeMillis()
        dir.listFiles()?.filter { now - it.lastModified() > KEEP_FILES_MS }?.forEach { it.delete() }
        val corrected = snapshot.historyId?.let { id -> HistoryRepository.all().firstOrNull { it.id == id } }
        val file = File(dir, "pogo-iv-diagnostic-$now.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("scan.json"))
            zip.write(
                buildJson(snapshot, AppUpdater.installedVersionName(context), corrected)
                    .toString(2).toByteArray(Charsets.UTF_8)
            )
            zip.closeEntry()
            snapshot.measurements.maskedPng?.let { png ->
                zip.putNextEntry(ZipEntry("scan.png"))
                zip.write(png)
                zip.closeEntry()
            }
        }
        file
    } catch (_: Throwable) {
        null
    }
}
