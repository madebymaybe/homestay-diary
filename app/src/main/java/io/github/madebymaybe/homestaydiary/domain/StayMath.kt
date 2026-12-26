package io.github.madebymaybe.homestaydiary.domain

import java.time.YearMonth

/** Small pure calculations about stays and money. */
object StayMath {
    /** Half-open interval overlap: [aStart, aEnd) and [bStart, bEnd). */
    fun overlaps(aStart: Long, aEnd: Long, bStart: Long, bEnd: Long): Boolean =
        aStart < bEnd && bStart < aEnd

    fun nights(checkInEpochDay: Long, checkOutEpochDay: Long): Long =
        (checkOutEpochDay - checkInEpochDay).coerceAtLeast(0)

    /** Balance is never negative. */
    fun balance(totalAmount: Long, advanceAmount: Long): Long =
        (totalAmount.coerceAtLeast(0) - advanceAmount.coerceIn(0, totalAmount.coerceAtLeast(0))).coerceAtLeast(0)

    /** Advance can never be more than the total. */
    fun clampAdvance(advanceAmount: Long, totalAmount: Long): Long =
        advanceAmount.coerceIn(0, totalAmount.coerceAtLeast(0))

    fun epochDayInMonth(epochDay: Long, year: Int, month: Int): Boolean {
        val date = java.time.LocalDate.ofEpochDay(epochDay)
        return date.year == year && date.monthValue == month
    }

    fun epochDayInMonth(epochDay: Long, yearMonth: YearMonth): Boolean =
        epochDayInMonth(epochDay, yearMonth.year, yearMonth.monthValue)

    data class MoneyLine(
        val checkInEpochDay: Long,
        val status: BookingStatus,
        val totalAmount: Long,
        val advanceAmount: Long
    )

    data class MonthlySummary(val total: Long, val collected: Long, val pending: Long)

    /** Total / collected / pending for bookings checking in during the given month, excluding cancelled. */
    fun monthlySummary(bookings: List<MoneyLine>, year: Int, month: Int): MonthlySummary {
        var total = 0L
        var collected = 0L
        var pending = 0L
        for (b in bookings) {
            if (b.status == BookingStatus.CANCELLED) continue
            if (!epochDayInMonth(b.checkInEpochDay, year, month)) continue
            val t = b.totalAmount.coerceAtLeast(0)
            val a = clampAdvance(b.advanceAmount, t)
            total += t
            collected += a
            pending += (t - a).coerceAtLeast(0)
        }
        return MonthlySummary(total = total, collected = collected, pending = pending)
    }

    fun monthlySummary(bookings: List<MoneyLine>, yearMonth: YearMonth): MonthlySummary =
        monthlySummary(bookings, yearMonth.year, yearMonth.monthValue)
}
