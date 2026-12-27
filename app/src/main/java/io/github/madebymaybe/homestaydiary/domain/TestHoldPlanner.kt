package io.github.madebymaybe.homestaydiary.domain

import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.ExternalBlockEntity

/** Outcome of "Send a test hold" / "Remove test hold". */
data class TestHoldResult(
    val ok: Boolean,
    val created: Boolean = false,
    val existing: Boolean = false,
    val unitId: Long = 0L,
    val unitName: String = "",
    val startEpochDay: Long? = null,
    val bookingId: Long? = null,
    val message: String = ""
)

/**
 * Pure planning for the "Send a test hold" action: chooses the first free night in
 * [tomorrow, tomorrow + 13] for one room (no overlap with any active booking or external block,
 * including Whole Villa ones) and builds the hold booking entity.
 */
object TestHoldPlanner {
    const val GUEST_NAME = "Test hold"
    const val NOTES_MARKER = "Test hold created by Homestay Diary"
    const val NOTES = "$NOTES_MARKER to check go-mmt sync. Safe to delete."

    /** Number of nights searched: tomorrow through tomorrow + 13 inclusive (14 nights). */
    const val WINDOW_NIGHTS = 14

    /**
     * Stable marker: matches on the notes marker alone, so a guest-name edit or a changed note
     * suffix in a calendar still lets "Remove test hold" and duplicate detection find the hold.
     */
    fun isTestHold(booking: BookingEntity): Boolean =
        booking.notes.contains(NOTES_MARKER)

    fun newHold(unitId: Long, startEpochDay: Long): BookingEntity = BookingEntity(
        unitId = unitId,
        guestName = GUEST_NAME,
        phone = "",
        checkInEpochDay = startEpochDay,
        checkOutEpochDay = startEpochDay + 1,
        adults = 1,
        children = 0,
        totalAmount = 0,
        advanceAmount = 0,
        source = BookingSource.OTHER,
        status = BookingStatus.TENTATIVE,
        notes = NOTES,
        dirty = true
    )

    /**
     * An existing, not-cancelled, not-yet-finished test hold for this room (checkout after
     * [todayEpochDay]), if any. Past holds are ignored so a fresh test hold can be sent.
     */
    fun activeTestHoldForRoom(unitId: Long, bookings: List<BookingEntity>, todayEpochDay: Long): BookingEntity? =
        bookings.firstOrNull { booking ->
            booking.unitId == unitId &&
                booking.status != BookingStatus.CANCELLED &&
                booking.checkOutEpochDay > todayEpochDay &&
                isTestHold(booking)
        }

    /**
     * First night in [tomorrow, tomorrow + 13] that has no conflict for [unitId], or null when the
     * whole window is blocked.
     */
    fun findFreeNight(
        unitId: Long,
        todayEpochDay: Long,
        bookings: List<BookingEntity>,
        blocks: List<ExternalBlockEntity>
    ): Long? {
        val first = todayEpochDay + 1
        val last = todayEpochDay + WINDOW_NIGHTS
        for (day in first..last) {
            val candidate = newHold(unitId, day)
            val conflicts = ConflictChecker.findConflicts(
                candidate = candidate,
                excludeBookingId = null,
                bookings = bookings,
                blocks = blocks,
                unitNames = emptyMap()
            )
            if (conflicts.isEmpty()) return day
        }
        return null
    }
}
