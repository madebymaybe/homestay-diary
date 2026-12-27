package io.github.madebymaybe.homestaydiary.data

/**
 * Pure (de)serialization of mirrored device calendar room mappings for SharedPreferences string
 * sets. Entries look like `<calendarId>:<unitId>` where unitId `-1` means Whole Villa (null).
 */
object DeviceCalendarMappingCodec {
    fun encode(mappings: Map<Long, Long?>): Set<String> =
        mappings.map { (calendarId, unitId) -> "$calendarId:${unitId ?: -1L}" }.toSet()

    fun decode(raw: Set<String>?): Map<Long, Long?> {
        if (raw == null) return emptyMap()
        val map = LinkedHashMap<Long, Long?>()
        for (entry in raw) {
            if (entry.isBlank()) continue
            val sep = entry.indexOf(':')
            if (sep <= 0 || sep == entry.length - 1) continue
            val calendarId = entry.substring(0, sep).trim().toLongOrNull() ?: continue
            val unitValue = entry.substring(sep + 1).trim().toLongOrNull() ?: continue
            map[calendarId] = if (unitValue < 0L) null else unitValue
        }
        return map
    }
}
