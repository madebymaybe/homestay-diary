package io.github.madebymaybe.homestaydiary.domain

/** Phone helpers for dialling and WhatsApp links. */
object PhoneUtils {
    /** Keeps a leading + and all digits, e.g. "+91 98765 43210" -> "+919876543210". */
    fun normalizeForDial(raw: String): String {
        val trimmed = raw.trim()
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        return if (trimmed.startsWith("+")) "+$digits" else digits
    }

    /**
     * Normalises a phone number for wa.me. Indian 10-digit numbers get the 91 country code,
     * leading zeros are dropped, spaces and dashes removed. Other country codes are kept.
     */
    fun normalizeForWhatsApp(raw: String): String {
        var digits = raw.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        if (digits.length == 11 && digits.startsWith("0")) digits = digits.drop(1)
        if (digits.length == 13 && digits.startsWith("091")) digits = digits.drop(1)
        return when {
            digits.length == 10 -> "91$digits"
            digits.length == 12 && digits.startsWith("91") -> digits
            else -> digits
        }
    }

    fun whatsAppUrl(raw: String): String? {
        val normalized = normalizeForWhatsApp(raw)
        return if (normalized.isEmpty()) null else "https://wa.me/$normalized"
    }

    fun dialUri(raw: String): String? {
        val normalized = normalizeForDial(raw)
        return if (normalized.isEmpty()) null else "tel:$normalized"
    }
}
