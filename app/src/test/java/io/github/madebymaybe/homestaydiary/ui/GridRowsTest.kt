package io.github.madebymaybe.homestaydiary.ui

import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.ExternalBlockEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import io.github.madebymaybe.homestaydiary.domain.RoomPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GridRowsTest {
    private val unit1 = UnitEntity(id = 1, name = "Room 1", colorArgb = RoomPalette.colors[0], sortOrder = 0)
    private val unit2 = UnitEntity(id = 2, name = "Room 2", colorArgb = RoomPalette.colors[1], sortOrder = 1)
    private val units = listOf(unit1, unit2)
    private val start = 20_000L
    private val dayCount = 10
    private val today = start + 3

    private fun booking(
        id: Long,
        unitId: Long? = 1L,
        from: Int = 0,
        to: Int = 1,
        status: BookingStatus = BookingStatus.CONFIRMED,
        guest: String = "Ramesh"
    ) = BookingEntity(
        id = id,
        unitId = unitId,
        guestName = guest,
        checkInEpochDay = start + from,
        checkOutEpochDay = start + to,
        status = status
    )

    private fun block(
        id: Long,
        unitId: Long? = 1L,
        from: Int = 0,
        to: Int = 1,
        source: String = "go-mmt"
    ) = ExternalBlockEntity(
        id = id,
        feedId = 1L,
        sourceLabel = source,
        unitId = unitId,
        startEpochDay = start + from,
        endEpochDay = start + to,
        uid = "uid-$id"
    )

    private fun rows(
        bookings: List<BookingEntity> = emptyList(),
        blocks: List<ExternalBlockEntity> = emptyList(),
        units: List<UnitEntity> = this.units,
        days: Int = dayCount
    ): List<GridRowModel> = buildGridRows(start, days, today, units, bookings, blocks)

    @Test
    fun noItemsAllCellsAreFree() {
        val grid = rows()
        assertEquals(dayCount, grid.size)
        grid.forEachIndexed { index, row ->
            assertEquals(start + index, row.epochDay)
            assertEquals(index == 3, row.isToday)
            assertNull(row.wholeVilla)
            assertEquals(2, row.cells.size)
            assertEquals(GridTone.FREE, row.cells[0].tone)
            assertEquals(GridTone.FREE, row.cells[1].tone)
            assertEquals("Free", row.cells[0].label)
            assertNull(row.cells[0].booking)
            assertNull(row.cells[0].block)
            assertSame(GridRowBuilderDefaults.FREE_CELL, row.cells[0])
        }
    }

    @Test
    fun unitBookingFillsExactlyItsNightsAndCheckoutDayIsFree() {
        val b = booking(id = 1, unitId = 1L, from = 2, to = 5, guest = "Ramesh Patil")
        val grid = rows(bookings = listOf(b))
        for (index in 0 until dayCount) {
            val cell = grid[index].cells[0]
            if (index in 2..4) {
                assertEquals(GridTone.CONFIRMED, cell.tone)
                assertEquals("Ramesh Patil", cell.label)
                assertEquals(1L, cell.booking?.id)
            } else {
                assertEquals("Index $index should be free", GridTone.FREE, cell.tone)
                assertNull(cell.booking)
            }
            assertEquals(GridTone.FREE, grid[index].cells[1].tone) // other room untouched
            assertNull(grid[index].wholeVilla)
        }
        // The same immutable cell instance is reused across the nights of one stay.
        assertSame(grid[2].cells[0], grid[3].cells[0])
        assertSame(grid[3].cells[0], grid[4].cells[0])
    }

    @Test
    fun holdBookingUsesHoldToneAndPlaceholderLabel() {
        val hold = booking(id = 2, unitId = 2L, from = 1, to = 2, status = BookingStatus.TENTATIVE, guest = "")
        val grid = rows(bookings = listOf(hold))
        assertEquals(GridTone.HOLD, grid[1].cells[1].tone)
        assertEquals("Hold", grid[1].cells[1].label)
        assertEquals(GridTone.FREE, grid[1].cells[0].tone)
        assertEquals(GridTone.FREE, grid[2].cells[1].tone)
    }

    @Test
    fun wholeVillaBookingFillsBandAndCellsAreEmpty() {
        val whole = booking(id = 3, unitId = null, from = 2, to = 5, guest = "Patel Family")
        val grid = rows(bookings = listOf(whole))
        for (index in 0 until dayCount) {
            val row = grid[index]
            if (index in 2..4) {
                val band = row.wholeVilla
                assertEquals(GridTone.CONFIRMED, band?.tone)
                assertEquals("Whole Villa \u00B7 Patel Family", band?.label)
                assertEquals(3L, band?.booking?.id)
                assertTrue("Whole Villa rows must have no unit cells", row.cells.isEmpty())
            } else {
                assertNull(row.wholeVilla)
                assertEquals(2, row.cells.size)
                assertTrue(row.cells.all { it.tone == GridTone.FREE })
            }
        }
        assertSame(grid[2].wholeVilla, grid[4].wholeVilla)
    }

    @Test
    fun wholeVillaBlockFillsBand() {
        val wholeBlock = block(id = 4, unitId = null, from = 1, to = 3, source = "Airbnb")
        val grid = rows(blocks = listOf(wholeBlock))
        assertEquals(GridTone.BLOCKED, grid[1].wholeVilla?.tone)
        assertEquals("Whole Villa \u00B7 Airbnb", grid[1].wholeVilla?.label)
        assertEquals(4L, grid[1].wholeVilla?.block?.id)
        assertTrue(grid[1].cells.isEmpty())
        assertTrue(grid[2].cells.isEmpty())
        assertNull(grid[3].wholeVilla)
        assertEquals(2, grid[3].cells.size)
    }

    @Test
    fun externalBlockOnOneUnitOnlyFillsThatUnitColumn() {
        val unitBlock = block(id = 5, unitId = 2L, from = 1, to = 4, source = "go-mmt")
        val grid = rows(blocks = listOf(unitBlock))
        for (index in 1..3) {
            val row = grid[index]
            assertNull(row.wholeVilla)
            assertEquals(GridTone.FREE, row.cells[0].tone)
            assertEquals(GridTone.BLOCKED, row.cells[1].tone)
            assertEquals("go-mmt", row.cells[1].label)
            assertEquals(5L, row.cells[1].block?.id)
            assertNull(row.cells[1].booking)
        }
        assertEquals(GridTone.FREE, grid[0].cells[1].tone)
        assertEquals(GridTone.FREE, grid[4].cells[1].tone)
    }

    @Test
    fun wholeVillaBookingBeatsUnitItemsAndWholeBlockOnSameDay() {
        val wholeBooking = booking(id = 10, unitId = null, from = 3, to = 5, guest = "Wedding Group")
        val wholeBlock = block(id = 11, unitId = null, from = 0, to = 7, source = "go-mmt")
        val unitBooking = booking(id = 12, unitId = 1L, from = 2, to = 6, guest = "Ramesh")
        val unitBlock = block(id = 13, unitId = 2L, from = 1, to = 8, source = "Airbnb")
        val grid = rows(
            bookings = listOf(wholeBooking, unitBooking),
            blocks = listOf(wholeBlock, unitBlock)
        )

        // Day 3 and 4: Whole Villa booking wins even though the Whole Villa block started earlier.
        for (index in 3..4) {
            assertEquals(GridTone.CONFIRMED, grid[index].wholeVilla?.tone)
            assertEquals(10L, grid[index].wholeVilla?.booking?.id)
            assertTrue(grid[index].cells.isEmpty())
        }
        // Days 2 and 5: no whole-villa booking, so the whole-villa block still hides the unit items.
        for (index in listOf(2, 5)) {
            assertEquals(GridTone.BLOCKED, grid[index].wholeVilla?.tone)
            assertEquals(11L, grid[index].wholeVilla?.block?.id)
            assertTrue(grid[index].cells.isEmpty())
        }
        // Days 1, 6: whole-villa block hides unit block/booking; unit columns only show when no whole item.
        assertEquals(11L, grid[1].wholeVilla?.block?.id)
        assertEquals(11L, grid[6].wholeVilla?.block?.id)
        // Day 7: whole-villa block ended; Room 1 booking ended at 6, Room 2 block is still active.
        assertNull(grid[7].wholeVilla)
        assertEquals(GridTone.FREE, grid[7].cells[0].tone)
        assertEquals(GridTone.BLOCKED, grid[7].cells[1].tone)
        assertEquals(13L, grid[7].cells[1].block?.id)
    }

    @Test
    fun unitBookingBeatsUnitBlockEvenWhenBlockStartedEarlier() {
        val unitBooking = booking(id = 20, unitId = 1L, from = 2, to = 5, guest = "Ramesh")
        val unitBlock = block(id = 21, unitId = 1L, from = 0, to = 7, source = "go-mmt")
        val grid = rows(bookings = listOf(unitBooking), blocks = listOf(unitBlock))

        for (index in 0..1) assertEquals(GridTone.BLOCKED, grid[index].cells[0].tone)
        for (index in 2..4) {
            assertEquals(GridTone.CONFIRMED, grid[index].cells[0].tone)
            assertEquals(20L, grid[index].cells[0].booking?.id)
        }
        for (index in 5..6) assertEquals(GridTone.BLOCKED, grid[index].cells[0].tone)
        assertEquals(GridTone.FREE, grid[7].cells[0].tone)
    }

    @Test
    fun earliestCheckInWinsOverLowerId() {
        val earlier = booking(id = 10, unitId = 1L, from = 1, to = 4, guest = "Earlier")
        val laterLowerId = booking(id = 2, unitId = 1L, from = 2, to = 5, guest = "Later")
        val grid = rows(bookings = listOf(laterLowerId, earlier))

        // Day 2 and 3 are overlapped: earliest check-in (id 10) wins despite the higher id.
        assertEquals(10L, grid[2].cells[0].booking?.id)
        assertEquals(10L, grid[3].cells[0].booking?.id)
        // Day 4: only the later booking remains.
        assertEquals(2L, grid[4].cells[0].booking?.id)
        assertEquals("Later", grid[4].cells[0].label)
    }

    @Test
    fun sameStartLowestIdWinsForBookingsAndBlocks() {
        val bookingHighId = booking(id = 9, unitId = 1L, from = 1, to = 3, guest = "High id")
        val bookingLowId = booking(id = 3, unitId = 1L, from = 1, to = 3, guest = "Low id")
        val blockHighId = block(id = 8, unitId = 2L, from = 1, to = 3, source = "high-block")
        val blockLowId = block(id = 4, unitId = 2L, from = 1, to = 3, source = "low-block")
        val wholeBlockHighId = block(id = 7, unitId = null, from = 5, to = 7, source = "whole-high")
        val wholeBlockLowId = block(id = 2, unitId = null, from = 5, to = 7, source = "whole-low")
        val grid = rows(
            bookings = listOf(bookingHighId, bookingLowId),
            blocks = listOf(blockHighId, blockLowId, wholeBlockHighId, wholeBlockLowId)
        )

        for (index in 1..2) {
            assertEquals(3L, grid[index].cells[0].booking?.id)
            assertEquals("Low id", grid[index].cells[0].label)
            // Room 2 blocks on the same days have the same start; the lower id wins there too.
            assertEquals(4L, grid[index].cells[1].block?.id)
            assertEquals("low-block", grid[index].cells[1].label)
        }
        // The whole-villa block tie-break on days 5-6 picks the lower id as well.
        for (index in 5..6) {
            assertEquals(2L, grid[index].wholeVilla?.block?.id)
            assertEquals("Whole Villa \u00B7 whole-low", grid[index].wholeVilla?.label)
        }
    }

    @Test
    fun wholeVillaBookingSameStartUsesLowestId() {
        val high = booking(id = 9, unitId = null, from = 1, to = 3, guest = "High")
        val low = booking(id = 5, unitId = null, from = 1, to = 3, guest = "Low")
        val grid = rows(bookings = listOf(high, low))
        assertEquals(5L, grid[1].wholeVilla?.booking?.id)
        assertEquals(5L, grid[2].wholeVilla?.booking?.id)
    }

    @Test
    fun roomBlocksOnSameUnitUseEarliestStartThenLowestId() {
        // Different starts: higher id but earlier start wins.
        val earlierHighId = block(id = 9, unitId = 1L, from = 1, to = 6, source = "early-high")
        val laterLowId = block(id = 3, unitId = 1L, from = 2, to = 6, source = "late-low")
        // Same start on room 2: lower id wins.
        val sameStartHigh = block(id = 8, unitId = 2L, from = 1, to = 4, source = "same-high")
        val sameStartLow = block(id = 4, unitId = 2L, from = 1, to = 4, source = "same-low")

        val grid = rows(blocks = listOf(laterLowId, sameStartHigh, earlierHighId, sameStartLow))

        for (index in 1..5) assertEquals(9L, grid[index].cells[0].block?.id)
        for (index in 1..3) assertEquals(4L, grid[index].cells[1].block?.id)
    }

    @Test
    fun cancelledBookingsAreIgnored() {
        val cancelledRoom = booking(id = 30, unitId = 1L, from = 1, to = 4, status = BookingStatus.CANCELLED, guest = "Cancelled")
        val cancelledWhole = booking(id = 31, unitId = null, from = 1, to = 2, status = BookingStatus.CANCELLED, guest = "Cancelled whole")
        val live = booking(id = 32, unitId = 2L, from = 1, to = 4, guest = "Live")
        val grid = rows(bookings = listOf(cancelledRoom, cancelledWhole, live))

        for (index in 0 until dayCount) {
            assertNull(grid[index].wholeVilla)
            assertEquals(GridTone.FREE, grid[index].cells[0].tone)
            if (index in 1..3) {
                assertEquals(GridTone.CONFIRMED, grid[index].cells[1].tone)
                assertEquals(32L, grid[index].cells[1].booking?.id)
            } else {
                assertEquals(GridTone.FREE, grid[index].cells[1].tone)
            }
        }
    }

    @Test
    fun itemsOutsideWindowAreIgnoredAndOverlappingItemsAreClippedToBounds() {
        val endedBefore = booking(id = 40, unitId = 1L, from = -3, to = 0, guest = "Too early")
        val startsAfter = booking(id = 41, unitId = 1L, from = 10, to = 12, guest = "Too late")
        val clippedStart = booking(id = 42, unitId = 1L, from = -4, to = 3, guest = "Started earlier")
        val clippedEnd = booking(id = 43, unitId = 2L, from = 7, to = 15, guest = "Ends later")
        val grid = rows(bookings = listOf(endedBefore, startsAfter, clippedStart, clippedEnd))

        for (index in 0..2) assertEquals(42L, grid[index].cells[0].booking?.id)
        for (index in 3..9) assertEquals(GridTone.FREE, grid[index].cells[0].tone)
        for (index in 0..6) assertEquals(GridTone.FREE, grid[index].cells[1].tone)
        for (index in 7..9) assertEquals(43L, grid[index].cells[1].booking?.id)
        // The out-of-window bookings never appear anywhere.
        grid.forEach { row ->
            assertFalse(row.cells.any { it.booking?.id == 40L || it.booking?.id == 41L })
        }
    }

    @Test
    fun itemCoveringWholeWindowFillsAllRowsWithoutIndexErrors() {
        val wholeBlock = block(id = 50, unitId = null, from = -5, to = 15, source = "Long block")
        val grid = rows(blocks = listOf(wholeBlock), days = 10)
        assertEquals(10, grid.size)
        grid.forEach { row ->
            assertEquals(GridTone.BLOCKED, row.wholeVilla?.tone)
            assertEquals(50L, row.wholeVilla?.block?.id)
            assertTrue(row.cells.isEmpty())
        }
    }

    @Test
    fun zeroDayCountReturnsEmptyList() {
        assertTrue(rows(bookings = listOf(booking(1, 1L, 0, 2)), days = 0).isEmpty())
        assertTrue(buildGridRows(start, -5, today, units, emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun bookingsForUnitsNotInTheVisibleColumnsAreIgnored() {
        val unknownUnit = booking(id = 60, unitId = 99L, from = 1, to = 3, guest = "Hidden room")
        val grid = rows(bookings = listOf(unknownUnit))
        grid.forEach { row ->
            assertNull(row.wholeVilla)
            assertTrue(row.cells.all { it.tone == GridTone.FREE })
        }
    }

    @Test
    fun dateLabelsAndTodayFlagArePrecomputedPerRow() {
        val grid = rows()
        val expectedToday = UiFormat.dayMonth(today)
        assertEquals(expectedToday, grid[3].dateLabel)
        assertTrue(grid[3].isToday)
        for (index in 0 until dayCount) {
            if (index != 3) assertFalse(grid[index].isToday)
            assertEquals(UiFormat.dayMonth(start + index), grid[index].dateLabel)
        }
    }
}
