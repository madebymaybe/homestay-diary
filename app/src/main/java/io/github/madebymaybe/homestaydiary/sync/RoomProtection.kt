package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.IcalFeedEntity

/**
 * Plain-language two-way protection status for one room:
 * - outbound: the room's own calendar slot is connected, so direct bookings reach the calendar
 *   that go-mmt imports;
 * - inbound: at least one enabled booking-website (iCal) feed is mapped to this room or to the
 *   Whole Villa (a whole-villa link covers every room).
 */
data class RoomProtectionStatus(
    val unitId: Long = 0L,
    val outboundCalendarConnected: Boolean = false,
    val inboundEnabledLinks: Int = 0
) {
    val outbound: Boolean get() = outboundCalendarConnected
    val inbound: Boolean get() = inboundEnabledLinks > 0

    val outboundLine: String
        get() = if (outboundCalendarConnected) {
            "Sending to go-mmt: Yes \u2014 calendar connected"
        } else {
            "Sending to go-mmt: Not yet \u2014 connect this room's calendar"
        }

    val inboundLine: String
        get() = if (inboundEnabledLinks > 0) {
            val links = if (inboundEnabledLinks == 1) "link" else "links"
            "Receiving from go-mmt: Yes \u2014 $inboundEnabledLinks enabled $links"
        } else {
            "Receiving from go-mmt: Not yet \u2014 add this room's go-mmt link"
        }

    /** Guidance shown when at least one direction is still missing; null when both are wired. */
    val guidance: String?
        get() = when {
            outbound && !inbound ->
                "go-mmt can see your direct bookings, but go-mmt's own bookings won't appear here. " +
                    "Add this room's go-mmt export link under Booking website links."
            !outbound && inbound ->
                "go-mmt's bookings appear here, but your direct bookings aren't sent to go-mmt. " +
                    "Connect this room's calendar."
            !outbound && !inbound ->
                "Not connected either way yet. Use 'Set up go-mmt' to do it step by step."
            else -> null
        }
}

object RoomProtection {

    /** Enabled iCal feeds mapped to this room, or to Whole Villa (which blocks/covers every room). */
    fun enabledFeedCountForRoom(unitId: Long, feeds: List<IcalFeedEntity>): Int =
        enabledFeedsForRoom(unitId, feeds).size

    /** The enabled feeds reaching a room, with their actual labels (Whole Villa feeds are marked). */
    fun enabledFeedLabelsForRoom(unitId: Long, feeds: List<IcalFeedEntity>): List<String> =
        enabledFeedsForRoom(unitId, feeds).map { feed ->
            val label = feed.label.trim().ifEmpty { "Booking link" }
            if (feed.unitId == null) "$label (Whole Villa)" else label
        }

    private fun enabledFeedsForRoom(unitId: Long, feeds: List<IcalFeedEntity>): List<IcalFeedEntity> =
        feeds.filter { feed -> feed.enabled && (feed.unitId == null || feed.unitId == unitId) }

    fun statusForRoom(
        unitId: Long,
        slots: List<CalendarSlot>,
        feeds: List<IcalFeedEntity>
    ): RoomProtectionStatus = RoomProtectionStatus(
        unitId = unitId,
        outboundCalendarConnected = slots.any {
            it.kind == CalendarSlotKind.ROOM && it.unitId == unitId && it.isConnected
        },
        inboundEnabledLinks = enabledFeedCountForRoom(unitId, feeds)
    )
}
