package io.github.madebymaybe.homestaydiary.domain

import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.ExternalBlockEntity

/**
 * Pure overlap / conflict logic.
 *
 * A booking with unitId == null is a Whole Villa booking and clashes with every room.
 * Bookings use half-open intervals [checkIn, checkOut). Cancelled bookings never conflict.
 */
object ConflictChecker {

    fun unitsClash(a: Long?, b: Long?): Boolean = a == null || b == null || a == b

    /**
     * @param excludeBookingId when editing, the booking being edited is excluded from the check.
     */
    fun findConflicts(
        candidate: BookingEntity,
        excludeBookingId: Long?,
        bookings: List<BookingEntity>,
        blocks: List<ExternalBlockEntity>,
        unitNames: Map<Long, String>
    ): List<Conflict> {
        if (candidate.status == BookingStatus.CANCELLED) return emptyList()
        if (candidate.checkOutEpochDay <= candidate.checkInEpochDay) return emptyList()

        val conflicts = mutableListOf<Conflict>()

        for (other in bookings) {
            if (excludeBookingId != null && other.id == excludeBookingId) continue
            if (other.status == BookingStatus.CANCELLED) continue
            if (!StayMath.overlaps(
                    candidate.checkInEpochDay, candidate.checkOutEpochDay,
                    other.checkInEpochDay, other.checkOutEpochDay
                )
            ) continue
            if (!unitsClash(candidate.unitId, other.unitId)) continue

            val guest = other.guestName.trim().ifBlank {
                if (other.status == BookingStatus.TENTATIVE) "A hold" else "A guest"
            }
            conflicts.add(
                Conflict(
                    kind = Conflict.Kind.BOOKING,
                    label = guest,
                    unitLabel = other.unitId?.let { unitNames[it] ?: "a room" } ?: "Whole Villa",
                    startEpochDay = other.checkInEpochDay,
                    endEpochDay = other.checkOutEpochDay
                )
            )
        }

        for (block in blocks) {
            if (!StayMath.overlaps(
                    candidate.checkInEpochDay, candidate.checkOutEpochDay,
                    block.startEpochDay, block.endEpochDay
                )
            ) continue
            if (!unitsClash(candidate.unitId, block.unitId)) continue

            conflicts.add(
                Conflict(
                    kind = Conflict.Kind.EXTERNAL_BLOCK,
                    label = block.sourceLabel.ifBlank { "an external source" },
                    unitLabel = block.unitId?.let { unitNames[it] ?: "a room" } ?: "Whole Villa",
                    startEpochDay = block.startEpochDay,
                    endEpochDay = block.endEpochDay
                )
            )
        }

        return conflicts.sortedWith(compareBy({ it.startEpochDay }, { it.kind.ordinal }, { it.label.lowercase() }))
    }
}
