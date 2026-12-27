package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.domain.BookingSource
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import io.github.madebymaybe.homestaydiary.domain.StayMath
import java.time.LocalDate

/**
 * The fields of a booking that are mirrored to a calendar event. Its signature is used to detect
 * edits made outside the app without relying on CalendarContract ExtendedProperties.
 */
data class SyncSnapshot(
    val guestName: String,
    val unitId: Long?,
    val checkInEpochDay: Long,
    val checkOutEpochDay: Long,
    val status: BookingStatus,
    val totalAmount: Long,
    val advanceAmount: Long,
    val adults: Int,
    val children: Int,
    val source: BookingSource,
    val phone: String,
    val notes: String
) {
    fun normalized(): SyncSnapshot {
        val t = totalAmount.coerceAtLeast(0)
        return SyncSnapshot(
            guestName = BookingSync.normalizeGuest(guestName, status),
            unitId = unitId,
            checkInEpochDay = checkInEpochDay,
            checkOutEpochDay = checkOutEpochDay,
            status = status,
            totalAmount = t,
            advanceAmount = advanceAmount.coerceIn(0, t),
            adults = adults.coerceAtLeast(1),
            children = children.coerceAtLeast(0),
            source = source,
            phone = phone.trim(),
            notes = BookingSync.normalizeNotes(notes)
        )
    }

    fun signature(): String {
        val s = normalized()
        val fields = listOf(
            s.guestName,
            s.unitId?.toString() ?: "whole-villa",
            s.checkInEpochDay.toString(),
            s.checkOutEpochDay.toString(),
            s.status.name,
            s.totalAmount.toString(),
            s.advanceAmount.toString(),
            s.adults.toString(),
            s.children.toString(),
            s.source.name,
            s.phone,
            s.notes
        )
        // Length-prefixed encoding keeps the signature unambiguous even if fields contain separators.
        return fields.joinToString(separator = "") { "${it.length}:$it" }
    }
}

/** Parsed pieces of a calendar event description. Every field is optional; unknown keys are ignored. */
data class ParsedDescription(
    val bookingId: Long? = null,
    val phone: String? = null,
    val checkInEpochDay: Long? = null,
    val checkOutEpochDay: Long? = null,
    val status: BookingStatus? = null,
    val totalAmount: Long? = null,
    val advanceAmount: Long? = null,
    val adults: Int? = null,
    val children: Int? = null,
    val source: BookingSource? = null,
    val notes: String? = null
)

/**
 * Encodes and parses the calendar event title and description. Descriptions contain a human-readable
 * part followed by a machine footer:
 *
 * ```
 * Phone: 9876543210
 * Check-in: 2026-12-26
 * ...
 *
 * --- homestay diary ---
 * hd:v1;id=12;in=2026-12-26;out=2026-12-28;status=CONFIRMED;...
 * ```
 */
object BookingSync {
    const val TITLE_SEPARATOR = " · "
    const val WHOLE_VILLA = "Whole Villa"
    /** Placeholder guest shown in events of a "Share only dates" (private/public calendar) slot. */
    const val PRIVACY_GUEST = "Booked"
    private const val FOOTER_MARKER = "--- homestay diary ---"
    private val footerRegex = Regex("(?m)^\\s*hd:v1(?:;([^\\r\\n]+))?\\s*$")
    private val whitespace = Regex("\\s+")

    fun normalizeNotes(notes: String): String = notes.trim().replace(whitespace, " ")

    fun normalizeGuest(raw: String, status: BookingStatus): String {
        val trimmed = raw.trim()
        if (trimmed.isNotEmpty()) return trimmed
        return if (status == BookingStatus.TENTATIVE) "Hold" else "Guest"
    }

    fun isoDate(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).toString()

    fun parseIsoDate(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        return try {
            LocalDate.parse(raw.trim()).toEpochDay()
        } catch (_: Exception) {
            null
        }
    }

    fun snapshotOf(booking: BookingEntity): SyncSnapshot = SyncSnapshot(
        guestName = booking.guestName,
        unitId = booking.unitId,
        checkInEpochDay = booking.checkInEpochDay,
        checkOutEpochDay = booking.checkOutEpochDay,
        status = booking.status,
        totalAmount = booking.totalAmount,
        advanceAmount = booking.advanceAmount,
        adults = booking.adults,
        children = booking.children,
        source = booking.source,
        phone = booking.phone,
        notes = booking.notes
    ).normalized()

    fun signatureOf(booking: BookingEntity): String = snapshotOf(booking).signature()

    /** Title is "<Guest> · <Unit Name>" or "<Guest> · Whole Villa". */
    fun titleFor(guestName: String, status: BookingStatus, unitName: String?): String =
        normalizeGuest(guestName, status) + TITLE_SEPARATOR + (unitName?.trim()?.takeIf { it.isNotEmpty() } ?: WHOLE_VILLA)

    data class ParsedTitle(val guestName: String, val unitSuffix: String?)

    /**
     * Splits a calendar title into guest and room/Whole Villa suffix.
     *
     * A guest name may itself contain " · " (for example "Ramesh · Family"). The suffix is therefore
     * resolved from the right: the longest known unit name (or "Whole Villa") that the title ends
     * with wins; otherwise the text after the LAST " · " is the suffix. The guest part is never cut
     * at the first separator.
     */
    fun parseTitle(title: String?, unitNames: Collection<String> = emptyList(), status: BookingStatus): ParsedTitle {
        // Only trailing whitespace is trimmed so a blank guest with a leading separator (" · Room 1")
        // still splits correctly.
        val t = title.orEmpty().trimEnd()
        if (t.isBlank()) return ParsedTitle(normalizeGuest("", status), null)

        val candidates = buildList {
            add(WHOLE_VILLA)
            unitNames.forEach { name -> name.trim().takeIf { it.isNotEmpty() }?.let { add(it) } }
        }.distinctBy { it.lowercase() }.sortedByDescending { it.length }

        for (candidate in candidates) {
            val ending = TITLE_SEPARATOR + candidate
            if (t.endsWith(ending, ignoreCase = true)) {
                val guest = t.substring(0, t.length - ending.length).trim()
                return ParsedTitle(normalizeGuest(guest, status), candidate)
            }
        }

        val trimmedStart = t.trimStart()
        if (trimmedStart.startsWith("\u00B7 ")) {
            val suffix = trimmedStart.removePrefix("\u00B7 ").trim().takeIf { it.isNotEmpty() }
            return ParsedTitle(normalizeGuest("", status), suffix)
        }

        val lastSep = t.lastIndexOf(TITLE_SEPARATOR)
        return if (lastSep >= 0) {
            ParsedTitle(
                guestName = normalizeGuest(t.substring(0, lastSep).trim(), status),
                unitSuffix = t.substring(lastSep + TITLE_SEPARATOR.length).trim().takeIf { it.isNotEmpty() }
            )
        } else {
            ParsedTitle(normalizeGuest(t.trim(), status), null)
        }
    }

    fun guestFromTitle(title: String?, status: BookingStatus): String = parseTitle(title, emptyList(), status).guestName

    /** Returns the suffix after the resolved room / "Whole Villa" part, or null if the title has no separator. */
    fun unitSuffixFromTitle(title: String?): String? = parseTitle(title, emptyList(), BookingStatus.CONFIRMED).unitSuffix

    fun encodeDescription(booking: BookingEntity): String {
        val s = snapshotOf(booking)
        val nights = StayMath.nights(s.checkInEpochDay, s.checkOutEpochDay)
        val balance = StayMath.balance(s.totalAmount, s.advanceAmount)
        val adultsText = if (s.adults == 1) "1 adult" else "${s.adults} adults"
        val childrenText = if (s.children == 1) "1 child" else "${s.children} children"
        val nightsText = if (nights == 1L) "1 night" else "$nights nights"
        val footer = buildString {
            append("hd:v1")
            append(";id=").append(booking.id)
            append(";in=").append(isoDate(s.checkInEpochDay))
            append(";out=").append(isoDate(s.checkOutEpochDay))
            append(";status=").append(s.status.name)
            append(";total=").append(s.totalAmount)
            append(";advance=").append(s.advanceAmount)
            append(";adults=").append(s.adults)
            append(";children=").append(s.children)
            append(";source=").append(s.source.name)
        }
        return buildString {
            append("Phone: ").append(s.phone).append('\n')
            append("Check-in: ").append(isoDate(s.checkInEpochDay)).append('\n')
            append("Check-out: ").append(isoDate(s.checkOutEpochDay)).append(" (").append(nightsText).append(")\n")
            append("Guests: ").append(adultsText).append(", ").append(childrenText).append('\n')
            append("Total: Rs ").append(s.totalAmount)
                .append(", Advance: Rs ").append(s.advanceAmount)
                .append(", Balance: Rs ").append(balance).append('\n')
            append("Source: ").append(s.source.label).append('\n')
            append("Notes: ").append(s.notes).append('\n')
            append('\n')
            append(FOOTER_MARKER).append('\n')
            append(footer)
        }
    }

    /** Title for a privacy ("Share only dates") slot: `Booked · <Room>` or `Booked · Whole Villa`. */
    fun privacyTitleFor(booking: BookingEntity, unitName: String?): String =
        titleFor(PRIVACY_GUEST, booking.status, unitName)

    /** Minimal machine footer for a privacy slot: booking id, dates and status only. */
    fun privacyFooter(booking: BookingEntity): String {
        val s = snapshotOf(booking)
        return buildString {
            append("hd:v1")
            append(";id=").append(booking.id)
            append(";in=").append(isoDate(s.checkInEpochDay))
            append(";out=").append(isoDate(s.checkOutEpochDay))
            append(";status=").append(s.status.name)
        }
    }

    /**
     * Description for a privacy slot: only the footer marker and the minimal machine footer, with
     * no guest name, phone, notes, amounts, pax or source lines.
     */
    fun encodePrivateDescription(booking: BookingEntity): String =
        FOOTER_MARKER + "\n" + privacyFooter(booking)

    /**
     * Content-based privacy-placeholder detection (independent of the slot's privacy flag): the
     * title guest is [PRIVACY_GUEST] AND the event carries none of the full-detail fields (no human
     * Phone/Notes lines and no total/advance/adults/children/source in the footer). A real guest
     * named "Booked" with a full description is not a placeholder.
     */
    fun isPrivacyPlaceholder(guestName: String?, parsed: ParsedDescription): Boolean {
        if (guestName == null || !guestName.equals(PRIVACY_GUEST, ignoreCase = true)) return false
        return parsed.phone == null &&
            parsed.notes == null &&
            parsed.totalAmount == null &&
            parsed.advanceAmount == null &&
            parsed.adults == null &&
            parsed.children == null &&
            parsed.source == null
    }

    /**
     * Tolerant parser: the machine footer wins over human lines; missing pieces stay null;
     * unknown footer keys are ignored.
     */
    fun parseDescription(text: String?): ParsedDescription {
        if (text.isNullOrBlank()) return ParsedDescription()
        val footerMatch = footerRegex.find(text)
        var bookingId: Long? = null
        var checkIn: Long? = null
        var checkOut: Long? = null
        var status: BookingStatus? = null
        var total: Long? = null
        var advance: Long? = null
        var adults: Int? = null
        var children: Int? = null
        var source: BookingSource? = null

        if (footerMatch != null) {
            val body = footerMatch.groupValues.getOrNull(1).orEmpty()
            for (token in body.split(';')) {
                val eq = token.indexOf('=')
                if (eq <= 0) continue
                val key = token.substring(0, eq).trim().lowercase()
                val value = token.substring(eq + 1).trim()
                when (key) {
                    "id" -> bookingId = value.toLongOrNull()
                    "in" -> checkIn = parseIsoDate(value)
                    "out" -> checkOut = parseIsoDate(value)
                    "status" -> status = BookingStatus.fromKey(value)
                    "total" -> total = value.toLongOrNull()
                    "advance" -> advance = value.toLongOrNull()
                    "adults" -> adults = value.toIntOrNull()
                    "children" -> children = value.toIntOrNull()
                    "source" -> source = BookingSource.fromLabel(value)
                    else -> Unit // unknown keys are ignored on purpose
                }
            }
        }

        var phone: String? = null
        var notes: String? = null
        val humanPart = text
            .replace(footerRegex, "")
            .replace(FOOTER_MARKER, "")
        val totalRegex = Regex("^Total:\\s*Rs\\.?\\s*([\\d,]+)\\s*,\\s*Advance:\\s*Rs\\.?\\s*([\\d,]+)", RegexOption.IGNORE_CASE)
        val guestsRegex = Regex("^Guests:\\s*(\\d+)\\s*adults?\\s*,\\s*(\\d+)\\s*child(?:ren)?", RegexOption.IGNORE_CASE)

        for (rawLine in humanPart.split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("Phone:", ignoreCase = true) -> {
                    phone = line.substringAfter(':').trim()
                }
                line.startsWith("Notes:", ignoreCase = true) -> {
                    notes = line.substringAfter(':').trim()
                }
                line.startsWith("Source:", ignoreCase = true) -> {
                    val label = line.substringAfter(':').trim()
                    if (source == null) source = BookingSource.fromLabel(label)
                }
                else -> {
                    val totalMatch = totalRegex.find(line)
                    if (totalMatch != null) {
                        if (total == null) total = totalMatch.groupValues[1].replace(",", "").toLongOrNull()
                        if (advance == null) advance = totalMatch.groupValues[2].replace(",", "").toLongOrNull()
                        continue
                    }
                    val guestMatch = guestsRegex.find(line)
                    if (guestMatch != null) {
                        if (adults == null) adults = guestMatch.groupValues[1].toIntOrNull()
                        if (children == null) children = guestMatch.groupValues[2].toIntOrNull()
                    }
                }
            }
        }

        return ParsedDescription(
            bookingId = bookingId,
            phone = phone,
            checkInEpochDay = checkIn,
            checkOutEpochDay = checkOut,
            status = status,
            totalAmount = total,
            advanceAmount = advance,
            adults = adults,
            children = children,
            source = source,
            notes = notes
        )
    }
}
