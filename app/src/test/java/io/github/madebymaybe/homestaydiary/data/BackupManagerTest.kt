package io.github.madebymaybe.homestaydiary.data

import io.github.madebymaybe.homestaydiary.domain.BookingSource
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import io.github.madebymaybe.homestaydiary.domain.RoomPalette
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate

class BackupManagerTest {

    private fun day(year: Int, month: Int, date: Int): Long = LocalDate.of(year, month, date).toEpochDay()

    private fun units() = listOf(
        UnitEntity(id = 1, name = "Room 1", colorArgb = RoomPalette.colors[0], capacity = 2, sortOrder = 0, isActive = true),
        UnitEntity(id = 2, name = "Suite", colorArgb = RoomPalette.colors[3], capacity = 3, sortOrder = 1, isActive = true)
    )

    private fun bookings() = listOf(
        BookingEntity(
            id = 5, unitId = 1L, guestName = "Ramesh Patil", phone = "98765 43210",
            checkInEpochDay = day(2026, 12, 26), checkOutEpochDay = day(2026, 12, 28),
            adults = 2, children = 1, totalAmount = 5000, advanceAmount = 2000,
            source = BookingSource.CALL, status = BookingStatus.CONFIRMED, notes = "Late arrival", createdAt = 123
        ),
        BookingEntity(
            id = 6, unitId = null, guestName = "Whole Villa Group", phone = "",
            checkInEpochDay = day(2027, 1, 1), checkOutEpochDay = day(2027, 1, 4),
            adults = 6, children = 0, totalAmount = 0, advanceAmount = 0,
            source = BookingSource.WHATSAPP, status = BookingStatus.TENTATIVE, notes = ""
        )
    )

    private fun feeds() = listOf(
        IcalFeedEntity(id = 3, label = "go-mmt", url = "https://example.com/feed.ics", unitId = 1L, enabled = true)
    )

    private fun validJson(propertyName: String = "Green Hill Homestay"): String =
        BackupManager.buildJson(propertyName, units(), bookings(), feeds(), exportedAt = 1_234L)

    private fun mutate(change: (JSONObject) -> Unit): String {
        val root = JSONObject(validJson())
        change(root)
        return root.toString()
    }

    private fun expectRejected(json: String, messageContains: String) {
        try {
            BackupManager.parseBackup(json)
            fail("Expected the backup to be rejected with a message containing: $messageContains")
        } catch (e: IllegalArgumentException) {
            assertTrue("Message was: ${e.message}", e.message.orEmpty().contains(messageContains, ignoreCase = true))
        }
    }

    @Test
    fun validBackupRoundTripsAllIncludedData() {
        val json = validJson()
        val parsed = BackupManager.parseBackup(json)

        assertEquals("Green Hill Homestay", parsed.propertyName)
        assertEquals(2, parsed.units.size)
        assertEquals("Room 1", parsed.units[0].name)
        assertEquals(RoomPalette.colors[0], parsed.units[0].colorArgb)
        assertEquals("Suite", parsed.units[1].name)

        assertEquals(2, parsed.bookings.size)
        val first = parsed.bookings[0]
        assertEquals(5L, first.id)
        assertEquals(1L, first.unitId)
        assertEquals("Ramesh Patil", first.guestName)
        assertEquals("98765 43210", first.phone)
        assertEquals(day(2026, 12, 26), first.checkInEpochDay)
        assertEquals(day(2026, 12, 28), first.checkOutEpochDay)
        assertEquals(2, first.adults)
        assertEquals(1, first.children)
        assertEquals(5000L, first.totalAmount)
        assertEquals(2000L, first.advanceAmount)
        assertEquals(BookingSource.CALL, first.source)
        assertEquals(BookingStatus.CONFIRMED, first.status)
        assertEquals("Late arrival", first.notes)
        assertNull(parsed.bookings[1].unitId) // Whole Villa survives the round trip as null
        assertEquals(BookingStatus.TENTATIVE, parsed.bookings[1].status)

        assertEquals(1, parsed.feeds.size)
        assertEquals("go-mmt", parsed.feeds[0].label)
        assertEquals("https://example.com/feed.ics", parsed.feeds[0].url)
        assertEquals(1L, parsed.feeds[0].unitId)
    }

    @Test
    fun exportedJsonExcludesCalendarConnectionSyncStateAndBlocks() {
        val json = validJson()
        assertFalse(json.contains("calendarEventId"))
        assertFalse(json.contains("calendarEventUid"))
        assertFalse(json.contains("lastSyncedSignature"))
        assertFalse(json.contains("calendarAccount"))
        assertFalse(json.contains("dirty"))
        assertFalse(json.contains("externalBlock"))
        assertTrue(json.contains("https://example.com/feed.ics")) // feed URLs are intentionally included
        assertTrue(json.contains("Ramesh Patil")) // guests are intentionally included
    }

    @Test
    fun rejectsDateOutsideSupportedYears() {
        expectRejected(
            mutate { it.getJSONArray("bookings").getJSONObject(0).put("checkInEpochDay", day(1999, 12, 31)) },
            "outside the supported years"
        )
        expectRejected(
            mutate { it.getJSONArray("bookings").getJSONObject(0).put("checkOutEpochDay", day(2101, 1, 1)) },
            "outside the supported years"
        )
    }

    @Test
    fun rejectsStayLongerThanTenYears() {
        val start = day(2090, 1, 1)
        expectRejected(
            mutate {
                val b = it.getJSONArray("bookings").getJSONObject(0)
                b.put("checkInEpochDay", start)
                b.put("checkOutEpochDay", start + 3651)
            },
            "longer than"
        )
    }

    @Test
    fun acceptsBoundaryDatesAndLongestAllowedStay() {
        val start = day(2000, 1, 1)
        val json = mutate {
            val b = it.getJSONArray("bookings").getJSONObject(0)
            b.put("checkInEpochDay", start)
            b.put("checkOutEpochDay", start + 3650)
        }
        val parsed = BackupManager.parseBackup(json)
        assertEquals(start, parsed.bookings[0].checkInEpochDay)
        assertEquals(start + 3650, parsed.bookings[0].checkOutEpochDay)
    }

    @Test
    fun rejectsInvalidOrInvertedDateRange() {
        expectRejected(
            mutate { it.getJSONArray("bookings").getJSONObject(0).put("checkOutEpochDay", day(2026, 12, 26)) },
            "invalid date range"
        )
    }

    @Test
    fun rejectsAbsurdAmounts() {
        expectRejected(
            mutate { it.getJSONArray("bookings").getJSONObject(0).put("totalAmount", -1) },
            "invalid total amount"
        )
        expectRejected(
            mutate { it.getJSONArray("bookings").getJSONObject(0).put("totalAmount", BackupManager.MAX_AMOUNT + 1) },
            "invalid total amount"
        )
        expectRejected(
            mutate { it.getJSONArray("bookings").getJSONObject(0).put("advanceAmount", -5) },
            "invalid advance amount"
        )
        expectRejected(
            mutate { it.getJSONArray("bookings").getJSONObject(0).put("advanceAmount", BackupManager.MAX_AMOUNT + 1) },
            "invalid advance amount"
        )
        // Advance above total but within the allowed range is still clamped, like in the app.
        val parsed = BackupManager.parseBackup(
            mutate { it.getJSONArray("bookings").getJSONObject(0).put("advanceAmount", 9000) }
        )
        assertEquals(5000L, parsed.bookings[0].advanceAmount)
    }

    @Test
    fun rejectsUnreasonableGuestCounts() {
        expectRejected(
            mutate { it.getJSONArray("bookings").getJSONObject(0).put("adults", 0) },
            "invalid number of adults"
        )
        expectRejected(
            mutate { it.getJSONArray("bookings").getJSONObject(0).put("adults", 51) },
            "invalid number of adults"
        )
        expectRejected(
            mutate { it.getJSONArray("bookings").getJSONObject(0).put("children", -1) },
            "invalid number of children"
        )
        expectRejected(
            mutate { it.getJSONArray("bookings").getJSONObject(0).put("children", 51) },
            "invalid number of children"
        )
    }

    @Test
    fun rejectsOverlongStrings() {
        expectRejected(
            mutate { it.put("propertyName", "x".repeat(121)) },
            "property name"
        )
        expectRejected(
            mutate { it.getJSONArray("bookings").getJSONObject(0).put("guestName", "x".repeat(121)) },
            "guest name"
        )
        expectRejected(
            mutate { it.getJSONArray("bookings").getJSONObject(0).put("notes", "x".repeat(2001)) },
            "notes"
        )
        expectRejected(
            mutate { it.getJSONArray("units").getJSONObject(0).put("name", "x".repeat(61)) },
            "room name"
        )
    }

    @Test
    fun legacyDeepOrangeFromV040BackupImportsAsNewDeepOrange() {
        val legacy = 0xFFD84315.toInt()
        val current = 0xFFBF360C.toInt()
        assertTrue(legacy !in RoomPalette.colors)
        assertTrue(current in RoomPalette.colors)
        assertEquals(current, RoomPalette.LEGACY_COLOR_MAP[legacy])
        val json = mutate { it.getJSONArray("units").getJSONObject(0).put("colorArgb", legacy) }

        val parsed = BackupManager.parseBackup(json)

        assertEquals(current, parsed.units[0].colorArgb)
        assertEquals(RoomPalette.colors[3], parsed.units[1].colorArgb)
    }

    @Test
    fun rejectsRoomColourOutsidePalette() {
        expectRejected(
            mutate { it.getJSONArray("units").getJSONObject(0).put("colorArgb", 0x00123456) },
            "colour that Homestay Diary does not support"
        )
    }

    @Test
    fun rejectsUnknownRoomReference() {
        expectRejected(
            mutate { it.getJSONArray("bookings").getJSONObject(0).put("unitId", 99) },
            "refers to a room that is not in the backup"
        )
        expectRejected(
            mutate { it.getJSONArray("feeds").getJSONObject(0).put("unitId", 99) },
            "refers to a room that is not in the backup"
        )
    }

    @Test
    fun rejectsInvalidFeedLink() {
        expectRejected(
            mutate { it.getJSONArray("feeds").getJSONObject(0).put("url", "ftp://example.com/feed.ics") },
            "invalid link"
        )
    }

    @Test
    fun rejectsWrongFileOrNewerFormat() {
        expectRejected("this is not json", "not a valid Homestay Diary backup")
        expectRejected("[]", "not a valid Homestay Diary backup")
        expectRejected(mutate { it.put("app", "Some Other App") }, "not a valid Homestay Diary backup")
        expectRejected(mutate { it.put("formatVersion", 2) }, "newer version")
        expectRejected(mutate { it.remove("formatVersion") }, "not a valid Homestay Diary backup")
    }

    @Test
    fun rejectsEmptyOrOversizedRoomLists() {
        expectRejected(
            mutate { it.put("units", JSONArray()) },
            "no rooms"
        )
        expectRejected(
            mutate {
                val arr = JSONArray()
                repeat(13) { i ->
                    arr.put(
                        JSONObject()
                            .put("id", i + 1)
                            .put("name", "Room ${i + 1}")
                            .put("colorArgb", RoomPalette.colors[0])
                    )
                }
                it.put("units", arr)
            },
            "more than 12 rooms"
        )
    }

    @Test
    fun rejectsDuplicateIdsAndMissingRequiredValues() {
        expectRejected(
            mutate {
                val arr = it.getJSONArray("bookings")
                arr.put(JSONObject(arr.getJSONObject(0).toString()))
            },
            "invalid booking id"
        )
        expectRejected(
            mutate { it.getJSONArray("bookings").getJSONObject(0).remove("checkInEpochDay") },
            "missing a required value"
        )
    }
}
