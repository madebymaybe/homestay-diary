package io.github.madebymaybe.homestaydiary.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCalendarMappingCodecTest {

    @Test
    fun encodesNullAsMinusOneAndRoundTrips() {
        val mappings = linkedMapOf<Long, Long?>(
            10L to null,
            20L to 5L,
            30L to 1L
        )
        val encoded = DeviceCalendarMappingCodec.encode(mappings)
        assertEquals(setOf("10:-1", "20:5", "30:1"), encoded)
        assertEquals(mappings, DeviceCalendarMappingCodec.decode(encoded))
        assertEquals(mappings, DeviceCalendarMappingCodec.decode(encoded.toList().toSet()))
    }

    @Test
    fun missingOrEmptyInputDecodesToEmptyMap() {
        assertTrue(DeviceCalendarMappingCodec.decode(null).isEmpty())
        assertTrue(DeviceCalendarMappingCodec.decode(emptySet()).isEmpty())
        assertTrue(DeviceCalendarMappingCodec.encode(emptyMap()).isEmpty())
    }

    @Test
    fun malformedEntriesAreSkippedSafely() {
        val raw = setOf(
            "",
            "   ",
            "abc:5",
            "10:xyz",
            "20",
            "30:",
            ":40",
            "50:7",
            "60:-1",
            "70:-99",
            "80:0",
            " extra : 3 ",
            "90:12:34"
        )
        val decoded = DeviceCalendarMappingCodec.decode(raw)
        // 90:12:34 parses unit "12:34" -> null, so skipped; " extra " not numeric -> skipped.
        assertEquals(mapOf(50L to 7L, 60L to null, 70L to null, 80L to 0L), decoded)
    }
}
