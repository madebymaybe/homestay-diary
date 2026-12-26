package io.github.madebymaybe.homestaydiary.ui

import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.ExternalBlockEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import java.util.IdentityHashMap

/** Visual family of a precomputed grid cell. Colours are resolved once from the theme in the UI. */
enum class GridTone { FREE, CONFIRMED, HOLD, BLOCKED }

/**
 * Everything the row composable needs for one cell. All labels are computed while the row model is
 * built, so scrolling never calls date formatting or string helpers.
 */
data class GridCellModel(
    val tone: GridTone,
    val label: String,
    val booking: BookingEntity? = null,
    val block: ExternalBlockEntity? = null
) {
    val isFree: Boolean get() = tone == GridTone.FREE
}

data class GridRowModel(
    val epochDay: Long,
    val isToday: Boolean,
    /** Preformatted date label such as "Sat 26 Dec". */
    val dateLabel: String,
    /** Non-null for a Whole Villa band; in that case [cells] is always empty. */
    val wholeVilla: GridCellModel?,
    /** One cell per visible unit (same order as the unit columns), or empty for a Whole Villa row. */
    val cells: List<GridCellModel>
)

object GridRowBuilderDefaults {
    const val VISIBLE_DAYS = 120
    const val DAYS_BEFORE_TODAY = 7
    val FREE_CELL = GridCellModel(GridTone.FREE, "Free")
    const val WHOLE_VILLA_PREFIX = "Whole Villa \u00B7 "
}

/**
 * Builds the visible tape-chart rows in one pass over the bookings and blocks.
 *
 * Every active item writes itself only into the day slots it actually covers inside
 * `[startEpochDay, startEpochDay + dayCount)`, keeping the winning item per slot with the same
 * tie-break rules as before: earliest check-in (or block start), then lowest id. A Whole Villa
 * booking beats blocks, unit items are only considered on days without a Whole Villa item, and a
 * Whole Villa day gets `cells = emptyList()`.
 *
 * Complexity: O(items + covered item-days + dayCount x units), no per-day scanning of all items.
 */
fun buildGridRows(
    startEpochDay: Long,
    dayCount: Int,
    todayEpochDay: Long,
    units: List<UnitEntity>,
    bookings: List<BookingEntity>,
    blocks: List<ExternalBlockEntity>
): List<GridRowModel> {
    if (dayCount <= 0) return emptyList()

    val unitCount = units.size
    val unitIndex = HashMap<Long, Int>(unitCount * 2)
    for (index in 0 until unitCount) {
        unitIndex[units[index].id] = index
    }

    val wholeBookingWinners = arrayOfNulls<BookingEntity>(dayCount)
    val wholeBlockWinners = arrayOfNulls<ExternalBlockEntity>(dayCount)
    val unitBookingWinners = Array(dayCount) { arrayOfNulls<BookingEntity>(unitCount) }
    val unitBlockWinners = Array(dayCount) { arrayOfNulls<ExternalBlockEntity>(unitCount) }

    val rangeStart = startEpochDay
    val rangeEndExclusive = startEpochDay + dayCount

    for (booking in bookings) {
        if (booking.status == BookingStatus.CANCELLED) continue
        if (booking.checkOutEpochDay <= booking.checkInEpochDay) continue
        val isWholeVilla = booking.unitId == null
        val column = if (isWholeVilla) -1 else (unitIndex[booking.unitId] ?: continue)
        val firstIndex = maxOf(booking.checkInEpochDay, rangeStart) - rangeStart
        val endIndexExclusive = minOf(booking.checkOutEpochDay, rangeEndExclusive) - rangeStart
        if (firstIndex >= endIndexExclusive) continue
        for (offset in firstIndex until endIndexExclusive) {
            val dayIndex = offset.toInt()
            if (isWholeVilla) {
                if (winsBooking(booking, wholeBookingWinners[dayIndex])) {
                    wholeBookingWinners[dayIndex] = booking
                }
            } else {
                val winnersForDay = unitBookingWinners[dayIndex]
                if (winsBooking(booking, winnersForDay[column])) {
                    winnersForDay[column] = booking
                }
            }
        }
    }

    for (block in blocks) {
        if (block.endEpochDay <= block.startEpochDay) continue
        val isWholeVilla = block.unitId == null
        val column = if (isWholeVilla) -1 else (unitIndex[block.unitId] ?: continue)
        val firstIndex = maxOf(block.startEpochDay, rangeStart) - rangeStart
        val endIndexExclusive = minOf(block.endEpochDay, rangeEndExclusive) - rangeStart
        if (firstIndex >= endIndexExclusive) continue
        for (offset in firstIndex until endIndexExclusive) {
            val dayIndex = offset.toInt()
            if (isWholeVilla) {
                if (winsBlock(block, wholeBlockWinners[dayIndex])) {
                    wholeBlockWinners[dayIndex] = block
                }
            } else {
                val winnersForDay = unitBlockWinners[dayIndex]
                if (winsBlock(block, winnersForDay[column])) {
                    winnersForDay[column] = block
                }
            }
        }
    }

    // The same booking/block appears on several days; build its immutable cell once and reuse it.
    val unitBookingCells = IdentityHashMap<BookingEntity, GridCellModel>()
    val wholeBookingCells = IdentityHashMap<BookingEntity, GridCellModel>()
    val unitBlockCells = IdentityHashMap<ExternalBlockEntity, GridCellModel>()
    val wholeBlockCells = IdentityHashMap<ExternalBlockEntity, GridCellModel>()

    fun unitBookingCell(booking: BookingEntity): GridCellModel = unitBookingCells.getOrPut(booking) {
        GridCellModel(
            tone = if (booking.status == BookingStatus.TENTATIVE) GridTone.HOLD else GridTone.CONFIRMED,
            label = UiFormat.guestName(booking),
            booking = booking
        )
    }

    fun wholeBookingCell(booking: BookingEntity): GridCellModel = wholeBookingCells.getOrPut(booking) {
        GridCellModel(
            tone = if (booking.status == BookingStatus.TENTATIVE) GridTone.HOLD else GridTone.CONFIRMED,
            label = GridRowBuilderDefaults.WHOLE_VILLA_PREFIX + UiFormat.guestName(booking),
            booking = booking
        )
    }

    fun unitBlockCell(block: ExternalBlockEntity): GridCellModel = unitBlockCells.getOrPut(block) {
        GridCellModel(tone = GridTone.BLOCKED, label = block.sourceLabel, block = block)
    }

    fun wholeBlockCell(block: ExternalBlockEntity): GridCellModel = wholeBlockCells.getOrPut(block) {
        GridCellModel(
            tone = GridTone.BLOCKED,
            label = GridRowBuilderDefaults.WHOLE_VILLA_PREFIX + block.sourceLabel,
            block = block
        )
    }

    val rows = ArrayList<GridRowModel>(dayCount)
    for (dayIndex in 0 until dayCount) {
        val epochDay = rangeStart + dayIndex
        val wholeCell: GridCellModel? = when {
            wholeBookingWinners[dayIndex] != null -> wholeBookingCell(wholeBookingWinners[dayIndex]!!)
            wholeBlockWinners[dayIndex] != null -> wholeBlockCell(wholeBlockWinners[dayIndex]!!)
            else -> null
        }
        val cells: List<GridCellModel> = if (wholeCell != null) {
            emptyList()
        } else {
            val dayBookings = unitBookingWinners[dayIndex]
            val dayBlocks = unitBlockWinners[dayIndex]
            List(unitCount) { column ->
                val booking = dayBookings[column]
                if (booking != null) {
                    unitBookingCell(booking)
                } else {
                    val block = dayBlocks[column]
                    if (block != null) unitBlockCell(block) else GridRowBuilderDefaults.FREE_CELL
                }
            }
        }
        rows.add(
            GridRowModel(
                epochDay = epochDay,
                isToday = epochDay == todayEpochDay,
                dateLabel = UiFormat.dayMonth(epochDay),
                wholeVilla = wholeCell,
                cells = cells
            )
        )
    }
    return rows
}

private fun winsBooking(candidate: BookingEntity, current: BookingEntity?): Boolean {
    if (current == null) return true
    if (candidate.checkInEpochDay != current.checkInEpochDay) {
        return candidate.checkInEpochDay < current.checkInEpochDay
    }
    return candidate.id < current.id
}

private fun winsBlock(candidate: ExternalBlockEntity, current: ExternalBlockEntity?): Boolean {
    if (current == null) return true
    if (candidate.startEpochDay != current.startEpochDay) {
        return candidate.startEpochDay < current.startEpochDay
    }
    return candidate.id < current.id
}
