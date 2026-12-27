package io.github.madebymaybe.homestaydiary.domain

import java.net.URI

enum class CalendarLinkKind {
    /** Google Calendar iCal address (secret or public, http(s) or webcal): belongs in go-mmt's Import step. */
    GOOGLE_ICAL,

    /** Looks like a booking website's iCal export link (.ics / .ical). */
    BOOKING_ICAL,

    /** Any other http(s) link. */
    OTHER_URL,

    /** Not a usable link (blank, plain text, unsupported scheme, ...). */
    NOT_A_URL
}

data class CalendarLinkSuggestion(
    val kind: CalendarLinkKind,
    val url: String? = null,
    val host: String? = null,
    val suggestedLabel: String? = null
) {
    val isUrl: Boolean get() = kind != CalendarLinkKind.NOT_A_URL
}

/**
 * Pure classifier for clipboard text in the "Add a booking website link" sheet. Never throws on
 * malformed input; everything unrecognised becomes [CalendarLinkKind.NOT_A_URL].
 */
object CalendarLinkClassifier {
    const val GOOGLE_HOST = "calendar.google.com"

    fun classify(raw: String?): CalendarLinkSuggestion {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) {
            return CalendarLinkSuggestion(CalendarLinkKind.NOT_A_URL)
        }
        val lower = trimmed.lowercase()
        val parseable = when {
            lower.startsWith("webcal://") -> "https://" + trimmed.substring("webcal://".length)
            lower.startsWith("webcals://") -> "https://" + trimmed.substring("webcals://".length)
            lower.startsWith("http://") || lower.startsWith("https://") -> trimmed
            else -> return CalendarLinkSuggestion(CalendarLinkKind.NOT_A_URL)
        }
        val uri = try {
            URI(parseable)
        } catch (_: Exception) {
            return CalendarLinkSuggestion(CalendarLinkKind.NOT_A_URL)
        }
        val host = uri.host?.lowercase()?.trimEnd('.')?.takeIf { it.isNotBlank() }
            ?: return CalendarLinkSuggestion(CalendarLinkKind.NOT_A_URL)
        val path = uri.path.orEmpty().lowercase()

        val isGoogleCalendar = (host == GOOGLE_HOST || host == "www.$GOOGLE_HOST" || host.endsWith(".google.com")) &&
            path.contains("/calendar/ical/")
        if (isGoogleCalendar) {
            return CalendarLinkSuggestion(
                kind = CalendarLinkKind.GOOGLE_ICAL,
                url = trimmed,
                host = host
            )
        }
        val knownBookingHost = isKnownBookingSiteHost(host)
        val knownExportPath = knownBookingHost && path.contains("/ical")
        if (path.contains(".ics") || path.contains(".ical") || knownExportPath) {
            return CalendarLinkSuggestion(
                kind = CalendarLinkKind.BOOKING_ICAL,
                url = trimmed,
                host = host,
                suggestedLabel = suggestedLabelFor(host)
            )
        }
        return CalendarLinkSuggestion(
            kind = CalendarLinkKind.OTHER_URL,
            url = trimmed,
            host = host
        )
    }

    fun isKnownBookingSiteHost(host: String): Boolean {
        val h = host.lowercase()
        return h.contains("airbnb") ||
            h.contains("booking.com") ||
            h.contains("agoda") ||
            h.contains("vrbo") ||
            h.contains("homeaway") ||
            h.contains("makemytrip") ||
            h.contains("goibibo") ||
            h.contains("go-mmt") ||
            h.contains("gommt")
    }

    fun suggestedLabelFor(host: String): String {
        val h = host.lowercase()
        return when {
            h.contains("airbnb") -> "Airbnb"
            h.contains("booking.com") -> "Booking.com"
            h.contains("agoda") -> "Agoda"
            h.contains("vrbo") || h.contains("homeaway") -> "Vrbo"
            h.contains("makemytrip") || h.contains("goibibo") || h.contains("go-mmt") || h.contains("gommt") -> "go-mmt"
            else -> "Booking link"
        }
    }
}
