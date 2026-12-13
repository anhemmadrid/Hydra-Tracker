package com.anhemmadrid.hydratracker

import com.anhemmadrid.hydratracker.data.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LogicTest {
    private val day = "2026-12-12"
    private var n = 0
    private fun e(kind: Kind, cups: Int, cup: Int = 200) = Entry("id${n++}", kind, cups, cup, 0L, day)

    @Test fun goalConversionFromSpec() {
        assertEquals("7,5", formatCups(1500, 200))
        assertEquals("9", formatCups(1800, 200))
        assertEquals(1700, cupsToMl("8,5", 200))
        assertEquals(1700, cupsToMl("8.5", 200))
        assertEquals("6", formatCups(1500, 250))
        assertEquals("3,333", formatCups(1000, 300))
        assertEquals("0", formatCups(0, 200))
        assertNull(cupsToMl("abc", 200))
        assertNull(cupsToMl("0,1", 200))
        assertNull(cupsToMl("1,2345", 200))
        assertNull(cupsToMl("51", 200)) // 10.200 ml > max
        assertEquals("1.500", formatInt(1500))
        assertEquals("10.000", formatInt(10000))
        assertEquals("200", formatInt(200))
    }

    @Test fun totalsUseCupAtEntryAndOnlyWaterFills() {
        val list = listOf(e(Kind.WATER, 3), e(Kind.WATER, 3), e(Kind.WATER, 2, 250), e(Kind.MILK, 1), e(Kind.SUPPLEMENT, 1))
        val t = totalsFor(list, day)
        assertEquals(Amount(8, 1700), t.water)
        assertEquals(1, t.milk.cups)
        assertEquals(1, t.supplement)
        assertEquals(1f, levelFraction(t.water.ml, 1500))
        assertEquals(0, totalsFor(list, "2026-12-13").water.ml)
        assertTrue(hasMixedCups(list, 200, day))
    }

    @Test fun celebrationOnlyWhenCrossingOncePerDay() {
        assertTrue(justReachedGoal(1400, 1600, 1500, "", day))
        assertFalse(justReachedGoal(1400, 1600, 1500, day, day))
        assertFalse(justReachedGoal(1500, 1700, 1500, "", day))
        assertFalse(justReachedGoal(1000, 1400, 1500, "", day))
    }

    @Test fun vietnameseSpeech() {
        assertEquals("hai", words(2))
        assertEquals("mười lăm", words(15))
        assertEquals("hai mươi mốt", words(21))
        assertEquals("một trăm lẻ năm", words(105))
        assertEquals("một nghìn năm trăm", words(1500))
        assertEquals("hai nghìn không trăm lẻ năm", words(2005))
        assertEquals("bảy ly rưỡi nước", spokenGoal(7.5))
        assertEquals("", spokenGoal(7.333))
        assertEquals("Hôm nay chưa có mục nào được ghi.", spokenToday(emptyList(), day))
        assertEquals("Hôm nay đã ghi hai ly nước. Một ly sữa.", spokenToday(listOf(e(Kind.WATER, 2), e(Kind.MILK, 1)), day))
    }

    @Test fun datesAndTimes() {
        assertEquals("Thứ Bảy, 12 tháng 12", formatDate(LocalDate.of(2026, 12, 12)))
        assertEquals("Chủ Nhật, 13 tháng 12", formatDate(LocalDate.of(2026, 12, 13)))
        assertTrue(validTime("09:30"))
        assertFalse(validTime("24:00"))
        assertFalse(validTime("9:30"))
    }
}
