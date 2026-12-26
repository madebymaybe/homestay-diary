package io.github.madebymaybe.homestaydiary.ui

import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import io.github.madebymaybe.homestaydiary.domain.Conflict
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Date, guest and conflict text helpers shared by all screens. */
object UiFormat {
    private val locale = Locale.ENGLISH
    private val fullDate = DateTimeFormatter.ofPattern("EEE d MMM yyyy", locale)
    private val dayMonth = DateTimeFormatter.ofPattern("EEE d MMM", locale)
    private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
    private val longDate = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", locale)
    private val dateTime = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", locale)
    private val monthTitle = DateTimeFormatter.ofPattern("MMMM yyyy", locale)

    fun date(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(fullDate)
    fun dayMonth(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(dayMonth)
    fun dayMonthYear(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(dayMonthYear)
    fun longDate(date: LocalDate): String = date.format(longDate)
    fun monthTitle(yearMonth: java.time.YearMonth): String = yearMonth.atDay(1).format(monthTitle)
    fun dateTime(millis: Long): String = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(dateTime)

    fun range(startEpochDay: Long, endEpochDay: Long): String =
        "${dayMonth(startEpochDay)} to ${dayMonthYear(endEpochDay)}"

    fun rangeLong(startEpochDay: Long, endEpochDay: Long): String =
        "${dayMonthYear(startEpochDay)} to ${dayMonthYear(endEpochDay)}"

    fun nightsText(nights: Long): String = if (nights == 1L) "1 night" else "$nights nights"

    fun adultsText(adults: Int): String = if (adults == 1) "1 adult" else "$adults adults"
    fun childrenText(children: Int): String = if (children == 1) "1 child" else "$children children"
    fun paxText(adults: Int, children: Int): String =
        if (children == 0) adultsText(adults) else "${adultsText(adults)}, ${childrenText(children)}"

    fun guestName(booking: BookingEntity): String = booking.guestName.trim().ifBlank {
        if (booking.status == BookingStatus.TENTATIVE) "Hold" else "Guest"
    }

    fun shortGuest(displayName: String): String {
        val first = displayName.trim().substringBefore(' ')
        return if (first.length > 10) first.take(9) + "\u2026" else first
    }

    fun unitName(unitId: Long?, unitsById: Map<Long, UnitEntity>): String =
        unitId?.let { unitsById[it]?.name } ?: "Whole Villa"

    fun conflictSentence(conflict: Conflict): String = when (conflict.kind) {
        Conflict.Kind.BOOKING ->
            "${conflict.label} is already booked in ${conflict.unitLabel} from ${range(conflict.startEpochDay, conflict.endEpochDay)}."
        Conflict.Kind.EXTERNAL_BLOCK ->
            "An external booking from ${conflict.label} blocks ${conflict.unitLabel} from ${range(conflict.startEpochDay, conflict.endEpochDay)}."
    }
}
