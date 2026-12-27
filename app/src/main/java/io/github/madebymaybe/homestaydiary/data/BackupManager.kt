package io.github.madebymaybe.homestaydiary.data

import io.github.madebymaybe.homestaydiary.domain.BookingSource
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import io.github.madebymaybe.homestaydiary.domain.RoomPalette
import io.github.madebymaybe.homestaydiary.domain.StayMath
import io.github.madebymaybe.homestaydiary.sync.HttpIcalFetcher
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class BackupData(
    val propertyName: String,
    val units: List<UnitEntity>,
    val bookings: List<BookingEntity>,
    val feeds: List<IcalFeedEntity>
)

/**
 * JSON backup/restore. Includes rooms, bookings, external sources (URLs included) and the property
 * name. Calendar ids/accounts, sync state and mirrored external blocks are deliberately excluded.
 */
object BackupManager {
    const val FORMAT_VERSION = 1
    private const val APP_TAG = "Homestay Diary"

    // Validation bounds (M7): reject absurd or corrupted values with a clear message before wiping anything.
    val MIN_EPOCH_DAY: Long = LocalDate.of(2000, 1, 1).toEpochDay()
    val MAX_EPOCH_DAY: Long = LocalDate.of(2100, 12, 31).toEpochDay()
    const val MAX_NIGHTS = 3650L
    const val MAX_AMOUNT = 100_000_000L
    const val MAX_BOOKINGS = 20_000
    const val MAX_FEEDS = 100
    private const val MAX_PROPERTY_NAME = 120
    private const val MAX_ROOM_NAME = 60
    private const val MAX_GUEST_NAME = 120
    private const val MAX_PHONE = 40
    private const val MAX_NOTES = 2000
    private const val MAX_FEED_LABEL = 60
    private const val MAX_URL = 2000
    private const val MAX_ADULTS = 50
    private const val MAX_CHILDREN = 50

    fun buildJson(propertyName: String, units: List<UnitEntity>, bookings: List<BookingEntity>, feeds: List<IcalFeedEntity>, exportedAt: Long): String {
        val root = JSONObject()
        root.put("app", APP_TAG)
        root.put("formatVersion", FORMAT_VERSION)
        root.put("exportedAt", exportedAt)
        root.put("propertyName", propertyName)

        val unitsJson = JSONArray()
        for (unit in units) {
            unitsJson.put(
                JSONObject()
                    .put("id", unit.id)
                    .put("name", unit.name)
                    .put("colorArgb", unit.colorArgb)
                    .put("capacity", unit.capacity)
                    .put("sortOrder", unit.sortOrder)
                    .put("isActive", unit.isActive)
            )
        }
        root.put("units", unitsJson)

        val bookingsJson = JSONArray()
        for (b in bookings) {
            val obj = JSONObject()
                .put("id", b.id)
                .put("unitId", b.unitId ?: JSONObject.NULL)
                .put("guestName", b.guestName)
                .put("phone", b.phone)
                .put("checkInEpochDay", b.checkInEpochDay)
                .put("checkOutEpochDay", b.checkOutEpochDay)
                .put("adults", b.adults)
                .put("children", b.children)
                .put("totalAmount", b.totalAmount)
                .put("advanceAmount", b.advanceAmount)
                .put("source", b.source.name)
                .put("status", b.status.name)
                .put("notes", b.notes)
                .put("createdAt", b.createdAt)
            bookingsJson.put(obj)
        }
        root.put("bookings", bookingsJson)

        val feedsJson = JSONArray()
        for (feed in feeds) {
            feedsJson.put(
                JSONObject()
                    .put("id", feed.id)
                    .put("label", feed.label)
                    .put("url", feed.url)
                    .put("unitId", feed.unitId ?: JSONObject.NULL)
                    .put("enabled", feed.enabled)
            )
        }
        root.put("feeds", feedsJson)
        return root.toString(2)
    }

    /**
     * Parses and validates the whole backup before anything is wiped.
     * @throws IllegalArgumentException with a plain-language message when the file cannot be used.
     */
    fun parseBackup(json: String): BackupData {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            throw IllegalArgumentException("This file is not a valid Homestay Diary backup.")
        }
        try {
            val app = root.optString("app", "")
            if (app.isNotBlank() && app != APP_TAG) {
                throw IllegalArgumentException("This file is not a valid Homestay Diary backup.")
            }
            if (!root.has("formatVersion")) {
                throw IllegalArgumentException("This file is not a valid Homestay Diary backup.")
            }
            val version = root.getInt("formatVersion")
            if (version > FORMAT_VERSION) {
                throw IllegalArgumentException("This backup was made by a newer version of Homestay Diary. Please update the app first.")
            }
            if (version < 1) throw IllegalArgumentException("This backup file is not supported.")

            val rawPropertyName = root.optString("propertyName", "My Homestay")
            if (rawPropertyName.length > MAX_PROPERTY_NAME) {
                throw IllegalArgumentException("The property name in the backup is too long (maximum $MAX_PROPERTY_NAME characters).")
            }
            val propertyName = rawPropertyName.trim().ifBlank { "My Homestay" }

            val unitsJson = root.optJSONArray("units")
                ?: throw IllegalArgumentException("The backup has no rooms list.")
            if (unitsJson.length() == 0) throw IllegalArgumentException("The backup has no rooms.")
            if (unitsJson.length() > 12) throw IllegalArgumentException("The backup has more than 12 rooms, which is not supported.")

            val units = mutableListOf<UnitEntity>()
            val unitIds = mutableSetOf<Long>()
            for (i in 0 until unitsJson.length()) {
                val obj = unitsJson.optJSONObject(i)
                    ?: throw IllegalArgumentException("The rooms list in the backup is damaged.")
                val id = requireLong(obj, "id")
                if (id <= 0 || !unitIds.add(id)) throw IllegalArgumentException("The backup has an invalid room id.")
                val rawName = obj.optString("name", "")
                if (rawName.trim().isEmpty()) throw IllegalArgumentException("A room in the backup has no name.")
                if (rawName.length > MAX_ROOM_NAME) {
                    throw IllegalArgumentException("A room name in the backup is too long (maximum $MAX_ROOM_NAME characters).")
                }
                val rawColor = if (obj.has("colorArgb") && !obj.isNull("colorArgb")) {
                    obj.getInt("colorArgb")
                } else {
                    RoomPalette.colorForIndex(i)
                }
                val color = RoomPalette.normalizeColor(rawColor)
                if (color !in RoomPalette.colors) {
                    throw IllegalArgumentException("A room in the backup has a colour that Homestay Diary does not support.")
                }
                val capacity = obj.optInt("capacity", 2)
                if (capacity !in 1..20) throw IllegalArgumentException("A room in the backup has an invalid capacity.")
                val sortOrder = obj.optInt("sortOrder", i)
                if (sortOrder < 0) throw IllegalArgumentException("The rooms order in the backup is invalid.")
                units.add(
                    UnitEntity(
                        id = id,
                        name = rawName.trim(),
                        colorArgb = color,
                        capacity = capacity,
                        sortOrder = sortOrder,
                        isActive = obj.optBoolean("isActive", true)
                    )
                )
            }

            val bookings = mutableListOf<BookingEntity>()
            val bookingIds = mutableSetOf<Long>()
            val bookingsJson = root.optJSONArray("bookings") ?: JSONArray()
            if (bookingsJson.length() > MAX_BOOKINGS) {
                throw IllegalArgumentException("The backup has too many bookings (maximum $MAX_BOOKINGS).")
            }
            for (i in 0 until bookingsJson.length()) {
                val obj = bookingsJson.optJSONObject(i)
                    ?: throw IllegalArgumentException("The bookings list in the backup is damaged.")
                val id = requireLong(obj, "id")
                if (id <= 0 || !bookingIds.add(id)) throw IllegalArgumentException("The backup has an invalid booking id.")
                val unitId = nullableLong(obj, "unitId")
                if (unitId != null && unitId !in unitIds) {
                    throw IllegalArgumentException("A booking in the backup refers to a room that is not in the backup.")
                }
                val checkIn = requireLong(obj, "checkInEpochDay")
                val checkOut = requireLong(obj, "checkOutEpochDay")
                if (checkIn !in MIN_EPOCH_DAY..MAX_EPOCH_DAY || checkOut !in MIN_EPOCH_DAY..MAX_EPOCH_DAY) {
                    throw IllegalArgumentException("A booking in the backup has a date outside the supported years 2000 to 2100.")
                }
                if (checkOut <= checkIn) {
                    throw IllegalArgumentException("A booking in the backup has an invalid date range.")
                }
                if (checkOut - checkIn > MAX_NIGHTS) {
                    throw IllegalArgumentException("A booking in the backup is longer than $MAX_NIGHTS nights.")
                }
                val status = BookingStatus.fromKey(obj.optString("status", ""))
                    ?: throw IllegalArgumentException("A booking in the backup has an unknown status.")
                val sourceRaw = obj.optString("source", "")
                val source = BookingSource.entries.firstOrNull { it.name == sourceRaw }
                    ?: BookingSource.fromLabel(sourceRaw)
                    ?: BookingSource.OTHER
                val totalRaw = obj.optLong("totalAmount", 0L)
                val advanceRaw = obj.optLong("advanceAmount", 0L)
                if (totalRaw < 0 || totalRaw > MAX_AMOUNT) {
                    throw IllegalArgumentException("A booking in the backup has an invalid total amount.")
                }
                if (advanceRaw < 0 || advanceRaw > MAX_AMOUNT) {
                    throw IllegalArgumentException("A booking in the backup has an invalid advance amount.")
                }
                val total = totalRaw
                val advance = StayMath.clampAdvance(advanceRaw, total)
                val adults = obj.optInt("adults", 1)
                val children = obj.optInt("children", 0)
                if (adults !in 1..MAX_ADULTS) {
                    throw IllegalArgumentException("A booking in the backup has an invalid number of adults.")
                }
                if (children !in 0..MAX_CHILDREN) {
                    throw IllegalArgumentException("A booking in the backup has an invalid number of children.")
                }
                val guestRaw = obj.optString("guestName", "")
                val phoneRaw = obj.optString("phone", "")
                val notesRaw = obj.optString("notes", "")
                if (guestRaw.length > MAX_GUEST_NAME) throw IllegalArgumentException("A guest name in the backup is too long.")
                if (phoneRaw.length > MAX_PHONE) throw IllegalArgumentException("A phone number in the backup is too long.")
                if (notesRaw.length > MAX_NOTES) throw IllegalArgumentException("Booking notes in the backup are too long.")
                bookings.add(
                    BookingEntity(
                        id = id,
                        unitId = unitId,
                        guestName = guestRaw.trim(),
                        phone = phoneRaw.trim(),
                        checkInEpochDay = checkIn,
                        checkOutEpochDay = checkOut,
                        adults = adults,
                        children = children,
                        totalAmount = total,
                        advanceAmount = advance,
                        source = source,
                        status = status,
                        notes = notesRaw.trim(),
                        createdAt = obj.optLong("createdAt", 0L)
                    )
                )
            }

            val feeds = mutableListOf<IcalFeedEntity>()
            val feedIds = mutableSetOf<Long>()
            val feedsJson = root.optJSONArray("feeds") ?: JSONArray()
            if (feedsJson.length() > MAX_FEEDS) {
                throw IllegalArgumentException("The backup has too many booking sources (maximum $MAX_FEEDS).")
            }
            for (i in 0 until feedsJson.length()) {
                val obj = feedsJson.optJSONObject(i)
                    ?: throw IllegalArgumentException("The booking sources list in the backup is damaged.")
                val id = requireLong(obj, "id")
                if (id <= 0 || !feedIds.add(id)) throw IllegalArgumentException("The backup has an invalid source id.")
                val rawLabel = obj.optString("label", "")
                if (rawLabel.trim().isEmpty()) throw IllegalArgumentException("A booking source in the backup has no name.")
                if (rawLabel.length > MAX_FEED_LABEL) throw IllegalArgumentException("A booking source name in the backup is too long.")
                val label = rawLabel.trim()
                val rawUrl = obj.optString("url", "")
                if (rawUrl.length > MAX_URL) throw IllegalArgumentException("A booking source link in the backup is too long.")
                val url = HttpIcalFetcher.normalizeUrl(rawUrl)
                if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
                    throw IllegalArgumentException("A booking source in the backup has an invalid link.")
                }
                val unitId = nullableLong(obj, "unitId")
                if (unitId != null && unitId !in unitIds) {
                    throw IllegalArgumentException("A booking source in the backup refers to a room that is not in the backup.")
                }
                feeds.add(
                    IcalFeedEntity(
                        id = id,
                        label = label,
                        url = url,
                        unitId = unitId,
                        enabled = obj.optBoolean("enabled", true)
                    )
                )
            }

            return BackupData(propertyName, units, bookings, feeds)
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (_: Exception) {
            throw IllegalArgumentException("The backup file is damaged or incomplete.")
        }
    }

    private fun requireLong(obj: JSONObject, key: String): Long {
        if (!obj.has(key) || obj.isNull(key)) throw IllegalArgumentException("The backup is missing a required value.")
        return obj.getLong(key)
    }

    private fun nullableLong(obj: JSONObject, key: String): Long? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return obj.getLong(key)
    }
}
