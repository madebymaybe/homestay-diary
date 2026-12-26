package io.github.madebymaybe.homestaydiary.data

import io.github.madebymaybe.homestaydiary.sync.CalendarSyncReport
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** N3: only a clean sync may advance lastSyncRunAt and suppress the next startup retry. */
class SyncFreshnessGateTest {

    @Test
    fun cleanSyncsAdvanceTheStartupGate() {
        assertTrue(HomestayRepository.shouldRecordFreshRun(CalendarSyncReport(connected = true), feedFailed = 0))
        // No calendar connected is a normal state, not a failure: feeds/device mirrors still ran cleanly.
        assertTrue(HomestayRepository.shouldRecordFreshRun(CalendarSyncReport(connected = false), feedFailed = 0))
    }

    @Test
    fun warningFromOutOfSyncGuardDoesNotAdvanceTheGate() {
        val report = CalendarSyncReport(
            connected = true,
            warning = "Calendar looks out of sync — no bookings were cancelled. Sync again to check, or accept these deletions only if you really deleted them in your calendar.",
            missingLinkedEvents = 2,
            message = "warning"
        )
        assertFalse(HomestayRepository.shouldRecordFreshRun(report, feedFailed = 0))
    }

    @Test
    fun needsReconnectDoesNotAdvanceTheGate() {
        assertFalse(
            HomestayRepository.shouldRecordFreshRun(
                CalendarSyncReport(connected = false, needsReconnect = true, message = "Reconnect"),
                feedFailed = 0
            )
        )
    }

    @Test
    fun unreadableCalendarDoesNotAdvanceTheGate() {
        assertFalse(
            HomestayRepository.shouldRecordFreshRun(
                CalendarSyncReport(connected = true, readFailed = true, message = "Could not read"),
                feedFailed = 0
            )
        )
    }

    @Test
    fun failedPushesDoNotAdvanceTheGate() {
        assertFalse(
            HomestayRepository.shouldRecordFreshRun(
                CalendarSyncReport(connected = true, failedPushes = 1, message = "1 failed to push"),
                feedFailed = 0
            )
        )
    }

    @Test
    fun failedFeedsDoNotAdvanceTheGate() {
        assertFalse(HomestayRepository.shouldRecordFreshRun(CalendarSyncReport(connected = true), feedFailed = 1))
    }
}
