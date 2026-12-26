package io.github.madebymaybe.homestaydiary.domain

/** Booking status. TENTATIVE is shown to the user as "Hold". */
enum class BookingStatus(val label: String) {
    TENTATIVE("Hold"),
    CONFIRMED("Confirmed"),
    CANCELLED("Cancelled");

    val holdLabel: String
        get() = if (this == TENTATIVE) "Hold (tentative)" else label

    companion object {
        fun fromKey(raw: String?): BookingStatus? {
            val value = raw?.trim()?.uppercase() ?: return null
            return entries.firstOrNull { it.name == value }
                ?: when (value) {
                    "HOLD", "TENTATIVE" -> TENTATIVE
                    "CONFIRMED", "CONFIRM", "BOOKED" -> CONFIRMED
                    "CANCELLED", "CANCELED", "CANCEL" -> CANCELLED
                    else -> null
                }
        }
    }
}

/** Where the booking came from. */
enum class BookingSource(val label: String) {
    CALL("Call"),
    WHATSAPP("WhatsApp"),
    WALK_IN("Walk-in"),
    REFERRAL("Referral"),
    MAKEMYTRIP("MakeMyTrip"),
    GOIBIBO("Goibibo"),
    AIRBNB("Airbnb"),
    BOOKING_COM("Booking.com"),
    OTHER("Other");

    companion object {
        fun fromLabel(raw: String?): BookingSource? {
            val value = raw?.trim()?.lowercase() ?: return null
            if (value.isEmpty()) return null
            entries.firstOrNull { it.label.lowercase() == value || it.name.lowercase() == value }?.let { return it }
            return when (value) {
                "walk in", "walkin", "walk_in", "direct" -> WALK_IN
                "mmt", "make my trip", "makemytrip" -> MAKEMYTRIP
                "go-mmt", "go mmt", "goibibo" -> GOIBIBO
                "booking.com", "bookingcom", "booking" -> BOOKING_COM
                "air bnb" -> AIRBNB
                else -> null
            }
        }
    }
}

/** A room colour that is readable with white text on top. */
object RoomPalette {
    val colors: List<Int> = listOf(
        0xFF00796B.toInt(), // teal
        0xFF1565C0.toInt(), // blue
        0xFF3949AB.toInt(), // indigo
        0xFF6A1B9A.toInt(), // purple
        0xFFAD1457.toInt(), // pink
        0xFFC62828.toInt(), // red
        0xFFD84315.toInt(), // deep orange
        0xFF6D4C41.toInt(), // brown
        0xFF2E7D32.toInt(), // green
        0xFF00838F.toInt()  // cyan
    )

    fun colorForIndex(index: Int): Int = colors[((index % colors.size) + colors.size) % colors.size]
}

/** A plain-language description of something a new booking would clash with. */
data class Conflict(
    val kind: Kind,
    val label: String,
    val unitLabel: String,
    val startEpochDay: Long,
    val endEpochDay: Long
) {
    enum class Kind { BOOKING, EXTERNAL_BLOCK }
}
