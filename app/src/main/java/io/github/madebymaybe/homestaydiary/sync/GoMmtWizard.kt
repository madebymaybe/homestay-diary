package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.IcalFeedEntity

/** Prefill for the "Add a booking website link" sheet opened from a wizard or the generic button. */
data class AddFeedPrefill(val label: String = "", val unitId: Long? = null)

/**
 * State of the per-room "Set up go-mmt" wizard, mirroring go-mmt's own 2. Export Calendar /
 * 3. Import Calendar screens. Steps 1 ("created the calendar and copied its Secret address") and
 * go-mmt step 3 ("pasted it in go-mmt") are manual checkmarks persisted in preferences; the
 * connected-calendar status and inbound status (feeds + mirrored device calendars, either route)
 * are derived automatically from live settings and feeds.
 */
data class GoMmtWizardState(
    val calendarCopied: Boolean = false,
    val calendarConnected: Boolean = false,
    val pastedInGoMmt: Boolean = false,
    /** Labels of enabled feeds reaching the room (room feeds + Whole Villa feeds), in feed order. */
    val inboundFeedLabels: List<String> = emptyList(),
    /** Labels of ticked mirrored calendars reaching the room (room mapping + Whole Villa mapping). */
    val inboundMirrorLabels: List<String> = emptyList()
) {
    val inboundFeedCount: Int get() = inboundFeedLabels.size
    val inboundMirrorCount: Int get() = inboundMirrorLabels.size
    val inboundLabels: List<String> get() = inboundFeedLabels + inboundMirrorLabels
    val inboundLinkCount: Int get() = inboundLabels.size
    val step1Done: Boolean get() = calendarCopied
    val step2Done: Boolean get() = calendarConnected
    val step3Done: Boolean get() = pastedInGoMmt
    /** Inbound exists (either route): go-mmt step 2 export is received in the app. */
    val step4Done: Boolean get() = inbound
    val inbound: Boolean get() = inboundLabels.isNotEmpty()
    val bothRoutes: Boolean get() = inboundFeedCount > 0 && inboundMirrorCount > 0
}

object GoMmtWizard {
    const val STEP_CALENDAR_COPIED = "calendarCopied"
    const val STEP_PASTED_IN_GOMMT = "pastedInGoMmt"

    const val GOOGLE_CALENDAR_SETTINGS_URL = "https://calendar.google.com/calendar/r/settings"

    fun key(unitId: Long, step: String): String = "room:$unitId:$step"

    /** Sheet prefill for a room's go-mmt step 2: suggested source name plus that room preselected. */
    fun addFeedPrefillForRoom(unitName: String, unitId: Long): AddFeedPrefill =
        AddFeedPrefill(label = "go-mmt - ${unitName.trim()}", unitId = unitId)

    /** Generic "Add booking source" prefill: empty name, Whole Villa preselected (unitId null). */
    fun addFeedPrefillForWholeVilla(): AddFeedPrefill = AddFeedPrefill(label = "", unitId = null)

    fun isManualStepDone(unitId: Long, step: String, progress: Set<String>): Boolean =
        key(unitId, step) in progress

    fun stateFor(
        unitId: Long,
        slots: List<CalendarSlot>,
        feeds: List<IcalFeedEntity>,
        progress: Set<String>,
        mirroredCalendars: List<MirroredCalendar> = emptyList()
    ): GoMmtWizardState {
        val protection = RoomProtection.statusForRoom(unitId, slots, feeds, mirroredCalendars)
        return GoMmtWizardState(
            calendarCopied = isManualStepDone(unitId, STEP_CALENDAR_COPIED, progress),
            calendarConnected = slots.any {
                it.kind == CalendarSlotKind.ROOM && it.unitId == unitId && it.isConnected
            },
            pastedInGoMmt = isManualStepDone(unitId, STEP_PASTED_IN_GOMMT, progress),
            inboundFeedLabels = protection.inboundFeedLabels,
            inboundMirrorLabels = protection.inboundMirrorLabels
        )
    }
}
