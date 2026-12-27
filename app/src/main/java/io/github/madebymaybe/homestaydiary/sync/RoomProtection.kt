package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.IcalFeedEntity

/** A ticked read-only mirrored device calendar with the room it blocks (null = Whole Villa). */
data class MirroredCalendar(
    val id: Long,
    val displayName: String,
    val unitId: Long?
)

/**
 * Plain-language two-way protection status for one room:
 * - outbound (sending): the room's own calendar slot is connected, so direct bookings reach the
 *   calendar that go-mmt imports;
 * - inbound (receiving): enabled booking-website (iCal) feeds mapped to this room or Whole Villa,
 *   plus ticked mirrored device calendars mapped to this room or Whole Villa.
 */
data class RoomProtectionStatus(
    val unitId: Long = 0L,
    val outboundCalendarConnected: Boolean = false,
    val inboundFeedCount: Int = 0,
    val inboundMirrorCount: Int = 0,
    val inboundFeedLabels: List<String> = emptyList(),
    val inboundMirrorLabels: List<String> = emptyList()
) {
    val outbound: Boolean get() = outboundCalendarConnected
    val inboundCount: Int get() = inboundFeedCount + inboundMirrorCount
    val inbound: Boolean get() = inboundCount > 0
    val inboundEnabledLinks: Int get() = inboundFeedCount
    val bothRoutes: Boolean get() = inboundFeedCount > 0 && inboundMirrorCount > 0
    val inboundLabels: List<String> get() = inboundFeedLabels + inboundMirrorLabels

    val summaryLine: String
        get() = when {
            outboundCalendarConnected && inbound -> "go-mmt sync: sending and receiving."
            outboundCalendarConnected -> "go-mmt sync: sending only. Receiving is not set up yet."
            inbound -> "go-mmt sync: receiving only. Sending is not set up yet."
            else -> "go-mmt sync: not set up yet."
        }

    /** Guidance shown when at least one direction is still missing; null when both are wired. */
    val guidance: String?
        get() = when {
            outboundCalendarConnected && !inbound ->
                "Add this room's go-mmt link under Booking website links, or tick the Google calendar " +
                    "where you pasted it under Mirror another calendar and map it to this room."
            !outboundCalendarConnected && inbound ->
                "Connect this room's calendar so your direct bookings are sent to go-mmt."
            !outboundCalendarConnected && !inbound ->
                "Use Set up go-mmt to do it step by step."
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

    /** Ticketed mirrored calendars reaching a room, with their labels (Whole Villa sources marked). */
    fun mirroredLabelsForRoom(unitId: Long, mirroredCalendars: List<MirroredCalendar>): List<String> =
        mirroredCalendars
            .filter { it.unitId == null || it.unitId == unitId }
            .map { calendar ->
                val name = calendar.displayName.trim().ifEmpty { "Mirrored calendar" }
                if (calendar.unitId == null) {
                    "$name (mirrored calendar) (Whole Villa)"
                } else {
                    "$name (mirrored calendar)"
                }
            }

    fun statusForRoom(
        unitId: Long,
        slots: List<CalendarSlot>,
        feeds: List<IcalFeedEntity>,
        mirroredCalendars: List<MirroredCalendar> = emptyList()
    ): RoomProtectionStatus {
        val feedLabels = enabledFeedLabelsForRoom(unitId, feeds)
        val mirrorLabels = mirroredLabelsForRoom(unitId, mirroredCalendars)
        return RoomProtectionStatus(
            unitId = unitId,
            outboundCalendarConnected = slots.any {
                it.kind == CalendarSlotKind.ROOM && it.unitId == unitId && it.isConnected
            },
            inboundFeedCount = feedLabels.size,
            inboundMirrorCount = mirrorLabels.size,
            inboundFeedLabels = feedLabels,
            inboundMirrorLabels = mirrorLabels
        )
    }

    private fun enabledFeedsForRoom(unitId: Long, feeds: List<IcalFeedEntity>): List<IcalFeedEntity> =
        feeds.filter { feed -> feed.enabled && (feed.unitId == null || feed.unitId == unitId) }
}
