package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.ExternalBlockEntity
import io.github.madebymaybe.homestaydiary.data.IcalFeedEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking
import java.time.LocalDate

class ExternalSourceManagerTest {
    private val today = LocalDate.of(2026, 12, 27)
    private val now = 1_700_000_000_000L

    private fun day(month: Int, date: Int): Long = LocalDate.of(2026, month, date).toEpochDay()

    private val htmlLoginPage = "<!DOCTYPE html><html><head><title>Login</title></head><body>Please sign in to see your calendar</body></html>"

    private val emptyValidCalendar = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Test//EN\r\nEND:VCALENDAR\r\n"

    private val oneEventCalendar = """
        BEGIN:VCALENDAR
        VERSION:2.0
        BEGIN:VEVENT
        UID:evt-1@example.com
        SUMMARY:Booked guest
        DTSTART;VALUE=DATE:20261228
        DTEND;VALUE=DATE:20261230
        END:VEVENT
        END:VCALENDAR
    """.trimIndent()

    private fun feed(
        id: Long = 1,
        label: String = "go-mmt",
        url: String = "https://example.com/feed.ics",
        unitId: Long? = 1L,
        enabled: Boolean = true,
        lastFetchedAt: Long? = 100L,
        lastError: String? = null,
        emptyStreak: Int = 0
    ) = IcalFeedEntity(id, label, url, unitId, enabled, lastFetchedAt, lastError, emptyStreak)

    private fun block(uid: String, start: Long = day(12, 28), end: Long = day(12, 30)) = ExternalBlockEntity(
        feedId = 1L,
        sourceLabel = "go-mmt",
        unitId = 1L,
        startEpochDay = start,
        endEpochDay = end,
        uid = uid,
        summary = "Blocked"
    )

    private fun manager(
        store: InMemorySourceStore,
        fetcher: FakeIcalFetcher,
        settings: FakeSyncSettings = FakeSyncSettings(),
        reader: FakeDeviceCalendarReader = FakeDeviceCalendarReader(),
        clock: Long = now
    ) = ExternalSourceManager(store, settings, reader, fetcher, today = { today }, clock = { clock })

    // ------------------------------------------------------------------ H1

    @Test
    fun htmlLoginPageKeepsExistingBlocksAndSetsError() = runBlocking {
        val store = InMemorySourceStore().seedFeed(feed())
        store.seedBlocks(1, listOf(block("u1"), block("u2")))
        val fetcher = FakeIcalFetcher().apply { body = htmlLoginPage }

        val result = manager(store, fetcher).fetchFeed(1)

        assertFalse(result.success)
        val updatedFeed = store.feeds.getValue(1)
        assertEquals(listOf("u1", "u2"), store.feedBlocks.getValue(1).map { it.uid })
        assertEquals(2, store.feedBlocks.getValue(1).size)
        assertEquals(100L, updatedFeed.lastFetchedAt) // last successful fetch time stays
        assertTrue(updatedFeed.lastError!!.contains("did not return a valid calendar"))
        assertEquals(0, updatedFeed.emptyStreak)
    }

    @Test
    fun truncatedCalendarFileKeepsExistingBlocksAndSetsError() = runBlocking {
        val store = InMemorySourceStore().seedFeed(feed())
        store.seedBlocks(1, listOf(block("u1")))
        val truncated = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nUID:x\r\nDTSTART;VALUE=DATE:20261228\r\n"
        val fetcher = FakeIcalFetcher().apply { body = truncated }

        val result = manager(store, fetcher).fetchFeed(1)

        assertFalse(result.success)
        assertEquals(1, store.feedBlocks.getValue(1).size)
        assertTrue(store.feeds.getValue(1).lastError!!.contains("incomplete"))
        assertEquals(100L, store.feeds.getValue(1).lastFetchedAt)
    }

    @Test
    fun nonCalendarBodyKeepsExistingBlocksAndSetsError() = runBlocking {
        val store = InMemorySourceStore().seedFeed(feed())
        store.seedBlocks(1, listOf(block("u1")))
        val fetcher = FakeIcalFetcher().apply { body = "{\"error\":\"not authorized\"}" }

        manager(store, fetcher).fetchFeed(1)

        assertEquals(1, store.feedBlocks.getValue(1).size)
        assertNotNull(store.feeds.getValue(1).lastError)
    }

    @Test
    fun networkErrorUsesTargetedErrorWriteAndKeepsBlocks() = runBlocking {
        val store = InMemorySourceStore().seedFeed(feed(lastFetchedAt = 55L, lastError = null))
        store.seedBlocks(1, listOf(block("u1")))
        val fetcher = FakeIcalFetcher().apply { error = IcalFetchException("The server replied with HTTP 500.") }

        val result = manager(store, fetcher).fetchFeed(1)

        assertFalse(result.success)
        assertEquals(1, store.feedBlocks.getValue(1).size)
        assertEquals(55L, store.feeds.getValue(1).lastFetchedAt)
        assertEquals("The server replied with HTTP 500.", store.feeds.getValue(1).lastError)
    }

    @Test
    fun firstEmptyCalendarKeepsBlocksAndSecondConsecutiveEmptyWipesThem() = runBlocking {
        val store = InMemorySourceStore().seedFeed(feed(emptyStreak = 0))
        store.seedBlocks(1, listOf(block("u1"), block("u2")))
        val fetcher = FakeIcalFetcher().apply { body = emptyValidCalendar }
        val mgr = manager(store, fetcher, clock = now + 1000)

        val first = mgr.fetchFeed(1)

        assertFalse(first.success)
        assertTrue(first.message.contains("keeping the previous blocks"))
        assertEquals(listOf("u1", "u2"), store.feedBlocks.getValue(1).map { it.uid })
        val afterFirst = store.feeds.getValue(1)
        assertEquals(1, afterFirst.emptyStreak)
        assertEquals(ExternalSourceManager.EMPTY_WARNING, afterFirst.lastError)
        assertEquals(100L, afterFirst.lastFetchedAt) // previous successful fetch time is kept

        val second = mgr.fetchFeed(1)

        assertTrue(second.success)
        assertTrue(store.feedBlocks.getValue(1).isNullOrEmpty())
        val afterSecond = store.feeds.getValue(1)
        assertEquals(0, afterSecond.emptyStreak)
        assertNull(afterSecond.lastError)
        assertEquals(now + 1000, afterSecond.lastFetchedAt)
        assertTrue(second.message.contains("twice in a row"))
    }

    @Test
    fun zeroEventCalendarWithoutExistingBlocksIsAcceptedImmediately() = runBlocking {
        val store = InMemorySourceStore().seedFeed(feed())
        val fetcher = FakeIcalFetcher().apply { body = emptyValidCalendar }

        val result = manager(store, fetcher, clock = now + 500).fetchFeed(1)

        assertTrue(result.success)
        assertTrue(store.feedBlocks[1].isNullOrEmpty())
        val updated = store.feeds.getValue(1)
        assertEquals(0, updated.emptyStreak)
        assertNull(updated.lastError)
        assertEquals(now + 500, updated.lastFetchedAt)
    }

    @Test
    fun validEventsReplaceBlocksAndResetEmptyStreak() = runBlocking {
        val store = InMemorySourceStore().seedFeed(feed(emptyStreak = 1, lastError = ExternalSourceManager.EMPTY_WARNING))
        store.seedBlocks(1, listOf(block("old", day(12, 1), day(12, 2))))
        val fetcher = FakeIcalFetcher().apply { body = oneEventCalendar }

        val result = manager(store, fetcher, clock = now + 900).fetchFeed(1)

        assertTrue(result.success)
        val blocks = store.feedBlocks.getValue(1)
        assertEquals(listOf("evt-1@example.com"), blocks.map { it.uid })
        assertEquals(day(12, 28), blocks[0].startEpochDay)
        assertEquals(day(12, 30), blocks[0].endEpochDay)
        assertEquals(1L, blocks[0].feedId)
        assertNull(blocks[0].sourceKey)
        val updated = store.feeds.getValue(1)
        assertEquals(0, updated.emptyStreak)
        assertNull(updated.lastError)
        assertEquals(now + 900, updated.lastFetchedAt)
    }

    @Test
    fun repeatingEventIsExpandedWithinHorizonAndUnsupportedRuleShowsWarning() = runBlocking {
        val store = InMemorySourceStore().seedFeed(feed())
        val ics = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VEVENT
            UID:weekly-1
            SUMMARY:Weekly block
            DTSTART;VALUE=DATE:20261201
            DTEND;VALUE=DATE:20261203
            RRULE:FREQ=WEEKLY;COUNT=2
            END:VEVENT
            BEGIN:VEVENT
            UID:weekly-2
            SUMMARY:Weekly in horizon
            DTSTART;VALUE=DATE:20261228
            DTEND;VALUE=DATE:20261230
            RRULE:FREQ=WEEKLY;COUNT=2
            END:VEVENT
            BEGIN:VEVENT
            UID:weird-1
            SUMMARY:Odd repeat
            DTSTART;VALUE=DATE:20261230
            DTEND;VALUE=DATE:20261231
            RRULE:FREQ=HOURLY;COUNT=5
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()
        val fetcher = FakeIcalFetcher().apply { body = ics }

        val result = manager(store, fetcher).fetchFeed(1)

        assertTrue(result.success)
        val blocks = store.feedBlocks.getValue(1)
        // weekly-1: both occurrences (1 and 8 Dec) are outside the horizon, so nothing is stored.
        // weekly-2: 28 Dec and 4 Jan are inside the horizon and get stable per-occurrence uids.
        // weird-1 uses an unsupported rule: only its first date is kept and a warning is shown.
        assertEquals(
            listOf(
                "weekly-2#${day(12, 28)}",
                "weekly-2#${LocalDate.of(2027, 1, 4).toEpochDay()}",
                "weird-1"
            ),
            blocks.map { it.uid }
        )
        assertEquals(2L, blocks[0].endEpochDay - blocks[0].startEpochDay)
        val notice = store.feeds.getValue(1).lastError
        assertNotNull(notice)
        assertTrue(notice!!.startsWith("Warning:"))
        assertTrue(notice.contains("cannot expand"))
    }

    @Test
    fun staleEnabledFetchSkipsFreshAndDisabledFeeds() = runBlocking {
        val store = InMemorySourceStore()
            .seedFeed(feed(id = 1, label = "never", url = "https://example.com/1.ics", lastFetchedAt = null))
            .seedFeed(feed(id = 2, label = "stale", url = "https://example.com/2.ics", lastFetchedAt = now - 31 * 60 * 1000L))
            .seedFeed(feed(id = 3, label = "fresh", url = "https://example.com/3.ics", lastFetchedAt = now - 29 * 60 * 1000L))
            .seedFeed(feed(id = 4, label = "disabled", url = "https://example.com/4.ics", lastFetchedAt = null, enabled = false))
            .seedFeed(feed(id = 5, label = "old", url = "https://example.com/5.ics", lastFetchedAt = now - 45 * 60 * 1000L))
        val fetcher = FakeIcalFetcher().apply { body = emptyValidCalendar }

        val (ok, failed) = manager(store, fetcher).fetchStaleEnabled(maxAgeMillis = 30 * 60 * 1000L, now = now)

        assertEquals(3, ok)
        assertEquals(0, failed)
        assertEquals(
            listOf("https://example.com/1.ics", "https://example.com/2.ics", "https://example.com/5.ics"),
            fetcher.requestedUrls
        )
        assertEquals(now - 29 * 60 * 1000L, store.feeds.getValue(3).lastFetchedAt) // untouched
        assertNull(store.feeds.getValue(4).lastFetchedAt)
        assertEquals(now, store.feeds.getValue(1).lastFetchedAt)
    }

    @Test
    fun allEnabledFetchIgnoresFreshness() = runBlocking {
        val store = InMemorySourceStore()
            .seedFeed(feed(id = 1, url = "https://example.com/1.ics", lastFetchedAt = now - 60_000L))
            .seedFeed(feed(id = 2, url = "https://example.com/2.ics", lastFetchedAt = now - 60_000L))
        val fetcher = FakeIcalFetcher().apply { body = emptyValidCalendar }

        val (ok, failed) = manager(store, fetcher).fetchAllEnabled()

        assertEquals(2, ok)
        assertEquals(0, failed)
        assertEquals(2, fetcher.requestedUrls.size)
    }

    // ------------------------------------------------------------------ L4

    @Test
    fun deviceCalendarsWithSameDisplayNameDoNotOverwriteEachOther() = runBlocking {
        val store = InMemorySourceStore()
        val settings = FakeSyncSettings().apply { deviceIds = setOf(1L, 2L) }
        val reader = FakeDeviceCalendarReader()
        reader.calendars[1] = DeviceCalendarEvents(
            calendarId = 1,
            calendarName = "Family",
            events = listOf(DeviceCalendarEvent("10:${day(12, 28)}", 10, "A", day(12, 28), day(12, 29)))
        )
        reader.calendars[2] = DeviceCalendarEvents(
            calendarId = 2,
            calendarName = "Family",
            events = listOf(DeviceCalendarEvent("20:${day(12, 29)}", 20, "B", day(12, 29), day(12, 30)))
        )
        val fetcher = FakeIcalFetcher()
        val mgr = manager(store, fetcher, settings, reader)

        mgr.syncDeviceCalendars()

        assertEquals(setOf("calendar:1", "calendar:2"), store.deviceBlocks.keys)
        assertEquals(listOf("10:${day(12, 28)}"), store.deviceBlocks.getValue("calendar:1").map { it.uid })
        assertEquals(listOf("20:${day(12, 29)}"), store.deviceBlocks.getValue("calendar:2").map { it.uid })
        store.deviceBlocks.values.flatten().forEach { block ->
            assertEquals("Family", block.sourceLabel)
            assertNull(block.feedId)
            assertNull(block.unitId)
            assertTrue(block.sourceKey!!.startsWith("calendar:"))
        }

        // Unticking calendar 2 removes only its blocks, calendar 1 keeps blocking.
        settings.deviceIds = setOf(1L)
        mgr.syncDeviceCalendars()

        assertEquals(setOf("calendar:1"), store.deviceBlocks.keys)
        assertEquals(1, store.deviceBlocks.getValue("calendar:1").size)

        // Unticking everything clears all device blocks.
        settings.deviceIds = emptySet()
        mgr.syncDeviceCalendars()
        assertTrue(store.deviceBlocks.isEmpty())
    }

    // ------------------------------------------------------------------ N2 targeted enable toggle

    @Test
    fun setFeedEnabledOnlyTouchesEnabledAndFetchesWhenEnabling() = runBlocking {
        val store = InMemorySourceStore().seedFeed(
            feed(enabled = true, lastFetchedAt = 50L, lastError = "old error", emptyStreak = 1)
        )
        store.seedBlocks(1, listOf(block("u1")))
        val fetcher = FakeIcalFetcher().apply { body = htmlLoginPage }
        val mgr = manager(store, fetcher)

        val disabled = mgr.setFeedEnabled(1, false)

        assertTrue(disabled!!.success)
        val afterDisable = store.feeds.getValue(1)
        assertFalse(afterDisable.enabled)
        // A stale whole-row write would have reverted one of these fetch-owned fields.
        assertEquals(50L, afterDisable.lastFetchedAt)
        assertEquals("old error", afterDisable.lastError)
        assertEquals(1, afterDisable.emptyStreak)
        assertEquals(1, store.feedBlocks.getValue(1).size)
        assertTrue(fetcher.requestedUrls.isEmpty())

        // Enabling toggles only "enabled" and then fetches under the same lock. The fetch fails (HTML),
        // so the targeted error write replaces lastError while lastFetchedAt and emptyStreak stay intact.
        val enabled = mgr.setFeedEnabled(1, true)

        assertFalse(enabled!!.success)
        val afterEnable = store.feeds.getValue(1)
        assertTrue(afterEnable.enabled)
        assertEquals(50L, afterEnable.lastFetchedAt)
        assertEquals(1, afterEnable.emptyStreak)
        assertTrue(afterEnable.lastError!!.contains("did not return a valid calendar"))
        assertEquals(listOf("https://example.com/feed.ics"), fetcher.requestedUrls)
        assertEquals(1, store.feedBlocks.getValue(1).size)

        assertNull(mgr.setFeedEnabled(99, true))
    }

    @Test
    fun mirroredDeviceCalendarsUseTheirPerCalendarRoomMapping() = runBlocking {
        val store = InMemorySourceStore()
            .seedUnit(UnitEntity(id = 1, name = "Room 1", colorArgb = 0, isActive = true))
            .seedUnit(UnitEntity(id = 2, name = "Room 2", colorArgb = 0, isActive = true))
        val settings = FakeSyncSettings().apply {
            deviceIds = setOf(1L, 2L)
            mapDeviceCalendar(1L, 2L) // calendar 1 blocks Room 2
            // calendar 2 has no mapping -> Whole Villa
        }
        val reader = FakeDeviceCalendarReader()
        reader.calendars[1] = DeviceCalendarEvents(
            calendarId = 1,
            calendarName = "go-mmt calendar",
            events = listOf(DeviceCalendarEvent("10:${day(12, 28)}", 10, "A", day(12, 28), day(12, 29)))
        )
        reader.calendars[2] = DeviceCalendarEvents(
            calendarId = 2,
            calendarName = "Other calendar",
            events = listOf(DeviceCalendarEvent("20:${day(12, 29)}", 20, "B", day(12, 29), day(12, 30)))
        )
        val mgr = manager(store, FakeIcalFetcher(), settings, reader)

        mgr.syncDeviceCalendars()

        assertEquals(listOf(2L), store.deviceBlocks.getValue("calendar:1").map { it.unitId })
        assertEquals(listOf<Long?>(null), store.deviceBlocks.getValue("calendar:2").map { it.unitId })
        assertEquals("go-mmt calendar", store.deviceBlocks.getValue("calendar:1").single().sourceLabel)

        // Changing the mapping re-mirrors the same calendar into the new room.
        settings.mapDeviceCalendar(1L, 1L)
        settings.mapDeviceCalendar(2L, null)
        mgr.syncDeviceCalendars()
        assertEquals(listOf(1L), store.deviceBlocks.getValue("calendar:1").map { it.unitId })
        assertEquals(listOf<Long?>(null), store.deviceBlocks.getValue("calendar:2").map { it.unitId })
    }

    @Test
    fun mirrorMappingIsIgnoredForUntickedCalendarsAndFallsBackForDeletedOrInactiveRooms() = runBlocking {
        val store = InMemorySourceStore()
            .seedUnit(UnitEntity(id = 1, name = "Room 1", colorArgb = 0, isActive = true))
            .seedUnit(UnitEntity(id = 2, name = "Room 2", colorArgb = 0, isActive = false))
            .seedUnit(UnitEntity(id = 3, name = "Room 3", colorArgb = 0, isActive = true))
        val settings = FakeSyncSettings().apply {
            // Calendar 1 is ticked and mapped to an inactive room -> Whole Villa fallback.
            // Calendar 2 is NOT ticked; its mapping to Room 1 must be ignored because it isn't mirrored.
            deviceIds = setOf(1L)
            mapDeviceCalendar(1L, 2L)
            mapDeviceCalendar(2L, 1L)
            // Calendar 3 is ticked and mapped to a room that does not exist -> Whole Villa fallback.
            deviceIds = setOf(1L, 3L)
            mapDeviceCalendar(3L, 999L)
        }
        val reader = FakeDeviceCalendarReader()
        reader.calendars[1] = DeviceCalendarEvents(
            calendarId = 1, calendarName = "Inactive mapping",
            events = listOf(DeviceCalendarEvent("a", 1, "A", day(12, 28), day(12, 29)))
        )
        reader.calendars[2] = DeviceCalendarEvents(
            calendarId = 2, calendarName = "Unticked",
            events = listOf(DeviceCalendarEvent("b", 2, "B", day(12, 28), day(12, 29)))
        )
        reader.calendars[3] = DeviceCalendarEvents(
            calendarId = 3, calendarName = "Deleted mapping",
            events = listOf(DeviceCalendarEvent("c", 3, "C", day(12, 28), day(12, 29)))
        )
        val mgr = manager(store, FakeIcalFetcher(), settings, reader)

        mgr.syncDeviceCalendars()

        assertEquals(setOf("calendar:1", "calendar:3"), store.deviceBlocks.keys)
        assertEquals(listOf<Long?>(null), store.deviceBlocks.getValue("calendar:1").map { it.unitId })
        assertEquals(listOf<Long?>(null), store.deviceBlocks.getValue("calendar:3").map { it.unitId })
        assertNull("Unticked calendar's mapping/events are ignored", store.deviceBlocks["calendar:2"])
        assertNull("Fake settings hide mappings for unticked calendars", settings.deviceCalendarUnitId(2L))
        assertEquals(2L, settings.deviceCalendarUnitId(1L))
    }
}
