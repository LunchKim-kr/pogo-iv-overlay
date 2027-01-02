package com.pogoivoverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenRegionDetectorTest {

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    @Test
    fun detectsGalaxyFoldThreeSplitPanes() {
        val w = 360
        val h = 360
        val px = IntArray(w * h)
        // 좌반: 밝은 하늘(120, 180, 240) / 우상: 따뜻한 주황(235, 190, 120) / 우하: 밝은 초록(140, 220, 160)
        // 중앙 수직 검은 분할선(x=178..182) + 우측 수평 검은 분할선(y=178..182)
        for (y in 0 until h) {
            for (x in 0 until w) {
                px[y * w + x] = when {
                    x in 178..182 -> argb(12, 12, 14)
                    x > 182 && y in 178..182 -> argb(12, 12, 14)
                    x < 178 -> argb(120, 180, 240)
                    y < 178 -> argb(235, 190, 120)
                    else -> argb(140, 220, 160)
                }
            }
        }
        val panes = ScreenRegionDetector.detectSplitPanes(px, w, h)
        assertEquals(3, panes.size)
        // IV 버튼을 우하단에 탭했을 때 우하 패널이 최우선이어야 함
        val ordered = ScreenRegionDetector.orderCandidatesForTap(panes, 280, 280)
        assertTrue(ordered.first().contains(280, 280))
        assertTrue(ordered.first().left >= 180)
        assertTrue(ordered.first().top >= 180)
    }

    /**
     * 조사 화면의 흰 카드 안 빈 줄(이름과 HP 막대 사이 등)을 분할선으로 보면 CP·이름·막대가
     * 서로 다른 창으로 흩어진다(v3.4.0까지의 실제 오류).
     */
    @Test
    fun blankRowsInsideTheWhiteCardAreNotDividers() {
        val w = 360
        val h = 771
        val px = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val inCard = y >= 180 && x in 7..(w - 8)
            px[y * w + x] = when {
                !inCard -> argb(205, 160, 75)
                // 이름, 반짝반짝 문구, HP 막대, HP 숫자
                y in 235..262 && x in 120..250 && (x / 6) % 2 == 0 -> argb(70, 100, 105)
                y in 285..292 && x in 88..268 -> argb(105, 225, 170)
                y in 300..312 && x in 145..210 && (x / 4) % 2 == 0 -> argb(90, 110, 110)
                y in 355..375 && x in 40..320 && (x / 5) % 2 == 0 -> argb(90, 90, 100)
                else -> argb(252, 252, 252)
            }
        }
        assertEquals(1, ScreenRegionDetector.detectSplitPanes(px, w, h).size)
    }

    @Test
    fun uniformFullScreenReturnsSinglePane() {
        val w = 240
        val h = 480
        val px = IntArray(w * h) { argb(120, 180, 240) }
        val panes = ScreenRegionDetector.detectSplitPanes(px, w, h)
        assertEquals(1, panes.size)
        assertTrue(panes.first().isFull(w, h))
    }

    @Test
    fun normalizedRectRoundTripAndOwnAppDetection() {
        val norm = ScreenRegionDetector.NormalizedRect.BOTTOM_RIGHT
        val parsed = ScreenRegionDetector.NormalizedRect.parse(norm.serialize())
        assertNotNull(parsed)
        assertEquals(0.5f, parsed!!.left, 0.01f)
        assertEquals(0.5f, parsed.top, 0.01f)
        assertFalse(parsed.isFullScreen())

        assertTrue(ScreenRegionDetector.isOwnAppText("포고 개체값 도우미\n보관함 · 비교"))
        assertTrue(ScreenRegionDetector.isOwnAppText("진화계열 묶기\n박사행 복사"))
        assertFalse(ScreenRegionDetector.isOwnAppText("CP 2345\n망나뇽\n드래곤 / 비행"))
    }
}
