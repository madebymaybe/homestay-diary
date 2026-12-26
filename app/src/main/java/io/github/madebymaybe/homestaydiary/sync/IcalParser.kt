package io.github.madebymaybe.homestaydiary.sync

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

data class IcalEvent(
    val uid: String,
    val summary: String,
    val startEpochDay: Long,
    val endEpochDay: Long
)

/**
 * Result of parsing an iCalendar body. [validCalendar] is false when the body is not a complete
 * VCALENDAR (HTML login page, garbage, truncated download); feeds must not wipe their blocks then.
 */
data class IcalParseResult(
    val events: List<IcalEvent>,
    val validCalendar: Boolean,
    val invalidReason: String? = null,
    val warnings: List<String> = emptyList()
)

/**
 * Hand-rolled, tolerant iCalendar reader for VEVENTs. Reads UID, SUMMARY, DTSTART, DTEND, RRULE and
 * STATUS; expands simple DAILY/WEEKLY/MONTHLY/YEARLY repeat rules within a bounded horizon.
 * No external library.
 */
object IcalParser {
    private val dateRegex = Regex("^(\\d{4})(\\d{2})(\\d{2})")
    private val basicDate = DateTimeFormatter.BASIC_ISO_DATE
    const val DEFAULT_MAX_INSTANCES = 2000
    private const val MAX_ITERATIONS_PER_EVENT = 50_000

    /** Convenience for callers that only need the events. Invalid calendars yield an empty list. */
    fun parse(text: String): List<IcalEvent> = parseResult(text).events

    /**
     * @param windowStartEpochDay first day returned for expanded repeat occurrences (null = no lower bound)
     * @param windowEndEpochDay last day on which a repeat occurrence may start (null = DTSTART + 10 years)
     * @param maxInstances maximum number of events/occurrences returned for the whole feed
     */
    fun parseResult(
        text: String,
        windowStartEpochDay: Long? = null,
        windowEndEpochDay: Long? = null,
        maxInstances: Int = DEFAULT_MAX_INSTANCES
    ): IcalParseResult {
        val lines = unfold(text)
        var sawCalendarBegin = false
        var sawCalendarEnd = false
        for (line in lines) {
            when (line.trim().uppercase()) {
                "BEGIN:VCALENDAR" -> sawCalendarBegin = true
                "END:VCALENDAR" -> sawCalendarEnd = true
            }
        }
        if (!sawCalendarBegin) {
            return IcalParseResult(
                events = emptyList(),
                validCalendar = false,
                invalidReason = "The link did not return a valid calendar file (it may be a login page or a broken link)."
            )
        }
        if (!sawCalendarEnd) {
            return IcalParseResult(
                events = emptyList(),
                validCalendar = false,
                invalidReason = "The calendar file looks incomplete (it was cut off before the end)."
            )
        }

        val rawEvents = mutableListOf<Map<String, String>>()
        val methods = mutableListOf<String>()
        var current: MutableMap<String, String>? = null

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val upper = trimmed.uppercase()
            when (upper) {
                "BEGIN:VEVENT" -> {
                    current = linkedMapOf()
                    continue
                }
                "END:VEVENT" -> {
                    current?.let { rawEvents.add(it) }
                    current = null
                    continue
                }
            }
            val colon = trimmed.indexOf(':')
            if (colon <= 0) continue
            val head = trimmed.substring(0, colon)
            val value = trimmed.substring(colon + 1)
            val name = head.substringBefore(';').trim().uppercase()
            if (current == null) {
                if (name == "METHOD") methods.add(value.trim())
            } else {
                // Keep the first occurrence of each property inside a VEVENT.
                if (!current.containsKey(name)) current[name] = value
            }
        }

        // METHOD:CANCEL at the calendar level cancels the whole feed.
        if (methods.any { it.equals("CANCEL", ignoreCase = true) }) {
            return IcalParseResult(emptyList(), validCalendar = true)
        }

        val result = mutableListOf<IcalEvent>()
        val warnings = LinkedHashSet<String>()
        var remaining = maxInstances.coerceAtLeast(0)
        var capWarned = false

        for (props in rawEvents) {
            if (props["STATUS"]?.trim().equals("CANCELLED", ignoreCase = true)) continue
            if (props["STATUS"]?.trim().equals("CANCELED", ignoreCase = true)) continue
            // Exceptions to a repeating series (RECURRENCE-ID) are skipped to keep the parser simple.
            if (props.containsKey("RECURRENCE-ID")) continue
            val start = parseDate(props["DTSTART"]) ?: continue
            val rawEnd = parseDate(props["DTEND"])
            val end = if (rawEnd != null && rawEnd.isAfter(start)) rawEnd else start.plusDays(1)
            val durationNights = end.toEpochDay() - start.toEpochDay()
            val summary = unescapeText(props["SUMMARY"]?.trim().orEmpty()).trim()
            val rawUid = props["UID"]?.trim().orEmpty()
            val baseUid = if (rawUid.isNotEmpty()) rawUid else "generated:${summary}:$start:$end"
            val rrule = props["RRULE"]?.trim()?.takeIf { it.isNotEmpty() }

            if (rrule == null) {
                if (remaining <= 0) {
                    if (!capWarned) {
                        warnings.add("Only the first $maxInstances events were read from this source.")
                        capWarned = true
                    }
                    continue
                }
                result.add(
                    IcalEvent(
                        uid = baseUid,
                        summary = summary,
                        startEpochDay = start.toEpochDay(),
                        endEpochDay = end.toEpochDay()
                    )
                )
                remaining--
                continue
            }

            val expansion = expandRecurrence(start, rrule, windowStartEpochDay, windowEndEpochDay, remaining)
            if (!expansion.supported) {
                warnings.add("Some repeating events use a repeat rule this app cannot expand, so only their first date is blocked.")
                if (remaining > 0) {
                    result.add(
                        IcalEvent(
                            uid = baseUid,
                            summary = summary,
                            startEpochDay = start.toEpochDay(),
                            endEpochDay = end.toEpochDay()
                        )
                    )
                    remaining--
                }
                continue
            }
            if (expansion.hitCap) {
                if (!capWarned) {
                    warnings.add("Only the first $maxInstances events were read from this source; later repeats were ignored.")
                    capWarned = true
                }
            }
            for (occurrence in expansion.starts) {
                if (remaining <= 0) break
                val occEnd = occurrence.plusDays(durationNights.toLong())
                result.add(
                    IcalEvent(
                        uid = "$baseUid#${occurrence.toEpochDay()}",
                        summary = summary,
                        startEpochDay = occurrence.toEpochDay(),
                        endEpochDay = occEnd.toEpochDay()
                    )
                )
                remaining--
            }
        }
        return IcalParseResult(result, validCalendar = true, warnings = warnings.toList())
    }

    private data class Expansion(val starts: List<LocalDate>, val supported: Boolean, val hitCap: Boolean)

    private fun expandRecurrence(
        dtStart: LocalDate,
        rrule: String,
        windowStartEpochDay: Long?,
        windowEndEpochDay: Long?,
        limit: Int
    ): Expansion {
        val params = HashMap<String, String>()
        for (part in rrule.split(';')) {
            val eq = part.indexOf('=')
            if (eq > 0) params[part.substring(0, eq).trim().uppercase()] = part.substring(eq + 1).trim()
        }
        val freq = params["FREQ"]?.uppercase()
        if (freq !in SUPPORTED_FREQS) return Expansion(emptyList(), supported = false, hitCap = false)
        if (limit <= 0) return Expansion(emptyList(), supported = true, hitCap = true)

        val interval = (params["INTERVAL"]?.toIntOrNull() ?: 1).let { if (it > 0) it.coerceAtMost(10_000) else 1 }
        val count = params["COUNT"]?.toIntOrNull()?.takeIf { it > 0 }
        val untilEpochDay = parseDate(params["UNTIL"])?.toEpochDay()
        val hardEnd = minOf(
            windowEndEpochDay ?: dtStart.plusYears(10).toEpochDay(),
            untilEpochDay ?: Long.MAX_VALUE
        )
        val minEmit = windowStartEpochDay ?: Long.MIN_VALUE
        val starts = ArrayList<LocalDate>()

        var generated = 0
        var hitCap = false

        fun consider(day: LocalDate): Boolean {
            if (day.isBefore(dtStart)) return true
            if (count != null && generated >= count) return false
            val epoch = day.toEpochDay()
            if (epoch > hardEnd) return false
            generated++
            if (epoch >= minEmit) {
                if (starts.size >= limit) {
                    hitCap = true
                    return false
                }
                starts.add(day)
            }
            return true
        }

        when (freq) {
            "DAILY" -> {
                var day = dtStart
                var iterations = 0
                while (iterations < MAX_ITERATIONS_PER_EVENT) {
                    iterations++
                    if (!consider(day)) break
                    day = day.plusDays(interval.toLong())
                }
            }
            "WEEKLY" -> {
                val byDays: Set<DayOfWeek> = parseByDay(params["BYDAY"]).ifEmpty { setOf(dtStart.dayOfWeek) }
                val weekStart0 = dtStart.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                var week = 0L
                var iterations = 0
                var keepGoing = true
                while (keepGoing && iterations < MAX_ITERATIONS_PER_EVENT) {
                    val weekStart = weekStart0.plusWeeks(week * interval.toLong())
                    if (weekStart.toEpochDay() > hardEnd) break
                    for (offset in 0..6) {
                        val candidate = weekStart.plusDays(offset.toLong())
                        if (candidate.dayOfWeek in byDays) {
                            iterations++
                            if (!consider(candidate)) {
                                keepGoing = false
                                break
                            }
                        }
                    }
                    week++
                }
            }
            "MONTHLY" -> {
                val dayOfMonth = dtStart.dayOfMonth
                val month0 = dtStart.withDayOfMonth(1)
                var month = 0L
                while (month < MAX_ITERATIONS_PER_EVENT) {
                    val monthStart = month0.plusMonths(month * interval.toLong())
                    if (monthStart.toEpochDay() > hardEnd) break
                    if (dayOfMonth <= monthStart.lengthOfMonth()) {
                        val candidate = monthStart.withDayOfMonth(dayOfMonth)
                        if (!consider(candidate)) break
                    }
                    month++
                }
            }
            "YEARLY" -> {
                var year = dtStart.year.toLong()
                val step = interval.toLong()
                while (year <= 9999L) {
                    val candidate = try {
                        LocalDate.of(year.toInt(), dtStart.monthValue, dtStart.dayOfMonth)
                    } catch (_: Exception) {
                        null // e.g. 29 February in a non-leap year
                    }
                    if (candidate != null && !consider(candidate)) break
                    if (year + step > 9999L) break
                    year += step
                }
            }
        }
        return Expansion(starts, supported = true, hitCap = hitCap)
    }

    private fun parseByDay(raw: String?): Set<DayOfWeek> {
        if (raw.isNullOrBlank()) return emptySet()
        val result = mutableSetOf<DayOfWeek>()
        for (token in raw.split(',')) {
            val cleaned = token.trim().uppercase().takeLast(2)
            val day = when (cleaned) {
                "MO" -> DayOfWeek.MONDAY
                "TU" -> DayOfWeek.TUESDAY
                "WE" -> DayOfWeek.WEDNESDAY
                "TH" -> DayOfWeek.THURSDAY
                "FR" -> DayOfWeek.FRIDAY
                "SA" -> DayOfWeek.SATURDAY
                "SU" -> DayOfWeek.SUNDAY
                else -> null
            }
            if (day != null) result.add(day)
        }
        return result
    }

    /** Unfolds RFC 5545 folded lines: CRLF/LF/CR followed by a space or tab continues the line. */
    fun unfold(text: String): List<String> {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val out = mutableListOf<String>()
        for (line in normalized.split('\n')) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && out.isNotEmpty()) {
                out[out.size - 1] = out[out.size - 1] + line.substring(1)
            } else {
                out.add(line)
            }
        }
        return out
    }

    /** Reads the date part (first YYYYMMDD) from a DATE or DATE-TIME value. */
    private fun parseDate(raw: String?): LocalDate? {
        if (raw.isNullOrBlank()) return null
        val value = raw.trim()
        val match = dateRegex.find(value) ?: return null
        return try {
            LocalDate.parse(match.groupValues[1] + match.groupValues[2] + match.groupValues[3], basicDate)
        } catch (_: Exception) {
            null
        }
    }

    fun unescapeText(input: String): String {
        if ('\\' !in input) return input
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '\\' && i + 1 < input.length) {
                when (val next = input[i + 1]) {
                    'n', 'N' -> sb.append(' ')
                    ',', ';', '\\', ':' -> sb.append(next)
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    private val SUPPORTED_FREQS = setOf("DAILY", "WEEKLY", "MONTHLY", "YEARLY")
}
