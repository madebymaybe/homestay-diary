package io.github.madebymaybe.homestaydiary.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class StayMathAndMoneyTest {

    private fun day(year: Int, month: Int, date: Int): Long = LocalDate.of(year, month, date).toEpochDay()

    // ------------------------------------------------------------ stay math

    @Test
    fun nightsIsCheckOutMinusCheckIn() {
        assertEquals(2L, StayMath.nights(day(2026, 12, 26), day(2026, 12, 28)))
        assertEquals(1L, StayMath.nights(day(2026, 12, 31), day(2027, 1, 1)))
    }

    @Test
    fun nightsNeverNegative() {
        assertEquals(0L, StayMath.nights(100, 100))
        assertEquals(0L, StayMath.nights(105, 100))
    }

    @Test
    fun balanceIsTotalMinusAdvanceAndNeverNegative() {
        assertEquals(3000L, StayMath.balance(5000, 2000))
        assertEquals(0L, StayMath.balance(5000, 5000))
        assertEquals(0L, StayMath.balance(5000, 9000))
        assertEquals(0L, StayMath.balance(0, 1000))
        assertEquals(5000L, StayMath.balance(5000, 0))
    }

    @Test
    fun clampAdvanceKeepsAdvanceBetweenZeroAndTotal() {
        assertEquals(2000L, StayMath.clampAdvance(2000, 5000))
        assertEquals(5000L, StayMath.clampAdvance(9000, 5000))
        assertEquals(0L, StayMath.clampAdvance(-10, 5000))
        assertEquals(0L, StayMath.clampAdvance(100, 0))
    }

    @Test
    fun overlapUsesHalfOpenIntervals() {
        assertTrue(StayMath.overlaps(100, 102, 101, 103))
        assertTrue(StayMath.overlaps(101, 103, 100, 102))
        assertFalse(StayMath.overlaps(100, 102, 102, 104))
        assertFalse(StayMath.overlaps(102, 104, 100, 102))
        assertTrue(StayMath.overlaps(100, 110, 104, 105))
    }

    // ------------------------------------------------------ monthly summary

    @Test
    fun monthlySummaryCountsOnlyNonCancelledBookingsCheckedInThatMonth() {
        val bookings = listOf(
            // December, confirmed, partly paid
            StayMath.MoneyLine(day(2026, 12, 2), BookingStatus.CONFIRMED, 5000, 2000),
            // December, hold, fully paid
            StayMath.MoneyLine(day(2026, 12, 20), BookingStatus.TENTATIVE, 3000, 3000),
            // December, confirmed, unpaid, advance bigger than total gets clamped
            StayMath.MoneyLine(day(2026, 12, 31), BookingStatus.CONFIRMED, 2500, 4000),
            // December, cancelled - ignored
            StayMath.MoneyLine(day(2026, 12, 10), BookingStatus.CANCELLED, 9000, 9000),
            // November check-in, stay runs into December - not counted in December
            StayMath.MoneyLine(day(2026, 11, 30), BookingStatus.CONFIRMED, 4000, 1000),
            // January check-in - not counted
            StayMath.MoneyLine(day(2027, 1, 1), BookingStatus.CONFIRMED, 6000, 1000)
        )
        val summary = StayMath.monthlySummary(bookings, 2026, 12)
        assertEquals(10500L, summary.total)      // 5000 + 3000 + 2500
        assertEquals(7500L, summary.collected)   // 2000 + 3000 + 2500 (clamped)
        assertEquals(3000L, summary.pending)     // only the first booking has a balance
    }

    @Test
    fun monthlySummaryWithNoBookingsIsZero() {
        val summary = StayMath.monthlySummary(emptyList(), YearMonth.of(2026, 12))
        assertEquals(0L, summary.total)
        assertEquals(0L, summary.collected)
        assertEquals(0L, summary.pending)
    }

    @Test
    fun totalZeroBookingsAddNothing() {
        val summary = StayMath.monthlySummary(
            listOf(StayMath.MoneyLine(day(2026, 12, 5), BookingStatus.CONFIRMED, 0, 0)),
            YearMonth.of(2026, 12)
        )
        assertEquals(0L, summary.total)
        assertEquals(0L, summary.collected)
        assertEquals(0L, summary.pending)
    }

    @Test
    fun epochDayInMonthHandlesBoundaries() {
        assertTrue(StayMath.epochDayInMonth(day(2026, 12, 1), 2026, 12))
        assertTrue(StayMath.epochDayInMonth(day(2026, 12, 31), 2026, 12))
        assertFalse(StayMath.epochDayInMonth(day(2026, 11, 30), 2026, 12))
        assertFalse(StayMath.epochDayInMonth(day(2027, 1, 1), 2026, 12))
    }

    // -------------------------------------------------------- money format

    @Test
    fun indianGroupingForRupees() {
        val rupee = "\u20B9"
        assertEquals("${rupee}0", MoneyFormat.formatRupees(0))
        assertEquals("${rupee}500", MoneyFormat.formatRupees(500))
        assertEquals("${rupee}999", MoneyFormat.formatRupees(999))
        assertEquals("${rupee}1,000", MoneyFormat.formatRupees(1000))
        assertEquals("${rupee}12,345", MoneyFormat.formatRupees(12345))
        assertEquals("${rupee}1,25,000", MoneyFormat.formatRupees(125000))
        assertEquals("${rupee}1,00,00,000", MoneyFormat.formatRupees(10000000))
        assertEquals("${rupee}12,34,56,789", MoneyFormat.formatRupees(123456789))
        assertEquals("-${rupee}1,500", MoneyFormat.formatRupees(-1500))
    }

    @Test
    fun plainRsFormatForCalendarDescriptionsHasNoGrouping() {
        assertEquals("Rs 0", MoneyFormat.formatRsPlain(0))
        assertEquals("Rs 125000", MoneyFormat.formatRsPlain(125000))
        assertEquals("Rs 0", MoneyFormat.formatRsPlain(-5))
    }

    // ------------------------------------------------------- phone numbers

    @Test
    fun dialNormalisationKeepsPlusAndDigits() {
        assertEquals("+919876543210", PhoneUtils.normalizeForDial("+91 98765 43210"))
        assertEquals("9876543210", PhoneUtils.normalizeForDial("98765-43210"))
        assertEquals("", PhoneUtils.normalizeForDial("   "))
        assertEquals("tel:+919876543210", PhoneUtils.dialUri("+91 98765 43210"))
        assertNull(PhoneUtils.dialUri("not a phone"))
    }

    @Test
    fun whatsAppNormalisationAddsIndianCountryCodeToTenDigitNumbers() {
        assertEquals("919876543210", PhoneUtils.normalizeForWhatsApp("98765 43210"))
        assertEquals("919876543210", PhoneUtils.normalizeForWhatsApp("98765-43210"))
        assertEquals("919876543210", PhoneUtils.normalizeForWhatsApp("098765 43210"))
        assertEquals("919876543210", PhoneUtils.normalizeForWhatsApp("+91 98765 43210"))
        assertEquals("919876543210", PhoneUtils.normalizeForWhatsApp("091-98765-43210"))
        assertEquals("919876543210", PhoneUtils.normalizeForWhatsApp("91 98765 43210"))
    }

    @Test
    fun whatsAppNormalisationKeepsOtherCountryCodesAndHandlesEmpty() {
        assertEquals("14155552671", PhoneUtils.normalizeForWhatsApp("+1 (415) 555-2671"))
        assertEquals("", PhoneUtils.normalizeForWhatsApp(""))
        assertNull(PhoneUtils.whatsAppUrl("   "))
        assertEquals("https://wa.me/919876543210", PhoneUtils.whatsAppUrl("98765 43210"))
    }
}
