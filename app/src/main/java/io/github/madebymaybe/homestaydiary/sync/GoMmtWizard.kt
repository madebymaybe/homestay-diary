package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.IcalFeedEntity

/**
 * State of the per-room "Set up go-mmt" wizard. Steps 1 ("I created the calendar and copied its
 * address") and 3 ("I pasted it in go-mmt") are manual checkmarks persisted in preferences; steps
 * 2 (room calendar connected) and 4 (booking-website link added) are derived automatically from
 * live settings and feeds.
 */
/** Prefill for the "Add a booking website link" sheet opened from a wizard or the generic button. */
data class AddFeedPrefill(val label: String = "", val unitId: Long? = null)

data class GoMmtWizardState(
    val calendarCopied: Boolean = false,
    val calendarConnected: Boolean = false,
    val pastedInGoMmt: Boolean = false,
    /** Labels of enabled feeds reaching the room (room feeds + Whole Villa feeds), in feed order. */
    val inboundLabels: List<String> = emptyList()
) {
    val inboundLinkCount: Int get() = inboundLabels.size
    val step1Done: Boolean get() = calendarCopied
    val step2Done: Boolean get() = calendarConnected
    val step3Done: Boolean get() = pastedInGoMmt
    val step4Done: Boolean get() = inboundLinkCount > 0
    val inbound: Boolean get() = inboundLinkCount > 0
}

object GoMmtWizard {
    const val STEP_CALENDAR_COPIED = "calendarCopied"
    const val STEP_PASTED_IN_GOMMT = "pastedInGoMmt"

    const val GOOGLE_CALENDAR_SETTINGS_URL = "https://calendar.google.com/calendar/r/settings"

    fun key(unitId: Long, step: String): String = "room:$unitId:$step"

    /** Sheet prefill for a room's go-mmt step 4: suggested source name plus that room preselected. */
    fun addFeedPrefillForRoom(unitName: String, unitId: Long): AddFeedPrefill =
        AddFeedPrefill(label = "go-mmt \u2014 ${unitName.trim()}", unitId = unitId)

    /** Generic "Add booking source" prefill: empty name, Whole Villa preselected (unitId null). */
    fun addFeedPrefillForWholeVilla(): AddFeedPrefill = AddFeedPrefill(label = "", unitId = null)

    fun isManualStepDone(unitId: Long, step: String, progress: Set<String>): Boolean =
        key(unitId, step) in progress

    fun stateFor(
        unitId: Long,
        slots: List<CalendarSlot>,
        feeds: List<IcalFeedEntity>,
        progress: Set<String>
    ): GoMmtWizardState = GoMmtWizardState(
        calendarCopied = isManualStepDone(unitId, STEP_CALENDAR_COPIED, progress),
        calendarConnected = slots.any {
            it.kind == CalendarSlotKind.ROOM && it.unitId == unitId && it.isConnected
        },
        pastedInGoMmt = isManualStepDone(unitId, STEP_PASTED_IN_GOMMT, progress),
        inboundLabels = RoomProtection.enabledFeedLabelsForRoom(unitId, feeds)
    )
}
