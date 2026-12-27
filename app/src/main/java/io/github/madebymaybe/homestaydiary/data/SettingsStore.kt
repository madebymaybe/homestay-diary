package io.github.madebymaybe.homestaydiary.data

import android.content.Context
import android.content.SharedPreferences
import io.github.madebymaybe.homestaydiary.sync.CalendarSlot
import io.github.madebymaybe.homestaydiary.sync.CalendarSlotKind
import io.github.madebymaybe.homestaydiary.sync.CalendarSlotLogic
import io.github.madebymaybe.homestaydiary.sync.GoMmtWizard
import io.github.madebymaybe.homestaydiary.sync.SyncSettingsProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class AppSettings(
    val propertyName: String = "My Homestay",
    /** Connected calendar slots: optional shared + one per room. */
    val calendarSlots: List<CalendarSlot> = emptyList(),
    val lastSyncAt: Long = 0L,
    /** Last time any full sync (calendars + feeds + device calendars) ran, used for startup freshness. */
    val lastSyncRunAt: Long = 0L,
    val deviceSourceCalendarIds: Set<Long> = emptySet(),
    /** Persisted manual checkmarks from the per-room "Set up go-mmt" wizard (see [GoMmtWizard.key]). */
    val wizardProgress: Set<String> = emptySet(),
    /** Last privacy mode used per calendar id, kept even after that calendar's slot is removed. */
    val calendarPrivacyDefaults: Map<Long, Boolean> = emptyMap(),
    /** Room a ticked mirrored device calendar blocks; absent/null = Whole Villa. */
    val deviceCalendarMappings: Map<Long, Long?> = emptyMap(),
    /** Opt-in weekly update check against GitHub releases. */
    val updateAutoCheck: Boolean = false,
    val updateAvailableVersion: String? = null,
    val updateAvailableHtmlUrl: String? = null,
    val updateAvailableApkUrl: String? = null,
    val updateLastCheckedAt: Long = 0L
) {
    val connectedSlots: List<CalendarSlot> get() = calendarSlots.filter { it.isConnected }
    val isAnyCalendarConnected: Boolean get() = calendarSlots.any { it.isConnected }
    fun slot(slotKey: String): CalendarSlot? = calendarSlots.firstOrNull { it.slotKey == slotKey }
}

/** JSON (de)serialization of the connected calendar slots stored in SharedPreferences. */
internal object CalendarSlotPrefsCodec {
    fun encode(slots: List<CalendarSlot>): String {
        val array = JSONArray()
        for (slot in slots) {
            array.put(
                JSONObject()
                    .put("slotKey", slot.slotKey)
                    .put("kind", slot.kind.name)
                    .put("unitId", slot.unitId ?: JSONObject.NULL)
                    .put("calendarId", slot.calendarId)
                    .put("accountName", slot.accountName)
                    .put("accountType", slot.accountType)
                    .put("displayName", slot.displayName)
                    .put("ownerAccount", slot.ownerAccount)
                    .put("shareOnlyDates", slot.shareOnlyDates)
                    .put("syncedShareOnlyDates", slot.syncedShareOnlyDates ?: JSONObject.NULL)
            )
        }
        return array.toString()
    }

    fun decode(json: String?): List<CalendarSlot> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(json)
            val slots = ArrayList<CalendarSlot>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val kind = runCatching { CalendarSlotKind.valueOf(obj.optString("kind")) }.getOrNull() ?: continue
                val unitId = if (obj.isNull("unitId")) null else obj.optLong("unitId").takeIf { obj.has("unitId") }
                if (kind == CalendarSlotKind.ROOM && unitId == null) continue
                val slotKey = when (kind) {
                    CalendarSlotKind.SHARED -> CalendarSlot.SHARED_SLOT_KEY
                    CalendarSlotKind.ROOM -> CalendarSlot.roomKey(unitId!!)
                }
                val slot = CalendarSlot(
                    slotKey = slotKey,
                    kind = kind,
                    unitId = if (kind == CalendarSlotKind.SHARED) null else unitId,
                    calendarId = obj.optLong("calendarId", -1L),
                    accountName = obj.optString("accountName", ""),
                    accountType = obj.optString("accountType", ""),
                    displayName = obj.optString("displayName", ""),
                    ownerAccount = obj.optString("ownerAccount", ""),
                    shareOnlyDates = obj.optBoolean("shareOnlyDates", false),
                    syncedShareOnlyDates = if (obj.has("syncedShareOnlyDates") && !obj.isNull("syncedShareOnlyDates")) {
                        obj.optBoolean("syncedShareOnlyDates")
                    } else {
                        null
                    }
                )
                // At most one slot per key.
                if (slots.none { it.slotKey == slot.slotKey }) slots.add(slot)
            }
            slots
        } catch (_: Exception) {
            emptyList()
        }
    }
}

/** Settings store backed by SharedPreferences and exposed as a StateFlow. */
class SettingsStore(context: Context) : SyncSettingsProvider {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readInitial())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    val current: AppSettings get() = _settings.value

    private fun readInitial(): AppSettings = AppSettings(
        propertyName = prefs.getString(KEY_PROPERTY_NAME, "My Homestay") ?: "My Homestay",
        calendarSlots = readOrMigrateSlots(),
        lastSyncAt = prefs.getLong(KEY_LAST_SYNC_AT, 0L),
        lastSyncRunAt = prefs.getLong(KEY_LAST_SYNC_RUN_AT, 0L),
        deviceSourceCalendarIds = readDeviceIds(),
        wizardProgress = prefs.getStringSet(KEY_WIZARD_PROGRESS, emptySet())?.toSet() ?: emptySet(),
        calendarPrivacyDefaults = readCalendarPrivacyDefaults(),
        deviceCalendarMappings = readDeviceCalendarMappings(),
        updateAutoCheck = prefs.getBoolean(KEY_UPDATE_AUTO_CHECK, false),
        updateAvailableVersion = prefs.getString(KEY_UPDATE_AVAILABLE_VERSION, null),
        updateAvailableHtmlUrl = prefs.getString(KEY_UPDATE_AVAILABLE_HTML_URL, null),
        updateAvailableApkUrl = prefs.getString(KEY_UPDATE_AVAILABLE_APK_URL, null),
        updateLastCheckedAt = prefs.getLong(KEY_UPDATE_LAST_CHECKED_AT, 0L)
    ).let { settings ->
        val connectedIds = settings.calendarSlots.filter { it.isConnected }.map { it.calendarId }.toSet()
        settings.copy(deviceSourceCalendarIds = settings.deviceSourceCalendarIds - connectedIds)
    }

    /**
     * v0.2 and earlier stored one calendar in individual keys. On first read with the slots key
     * absent, turn a connected legacy calendar into the SHARED slot and persist the JSON list.
     */
    private fun readOrMigrateSlots(): List<CalendarSlot> {
        if (prefs.contains(KEY_CALENDAR_SLOTS)) {
            return CalendarSlotPrefsCodec.decode(prefs.getString(KEY_CALENDAR_SLOTS, "[]"))
        }
        val legacyId = prefs.getLong(KEY_CALENDAR_ID, -1L)
        val migrated = if (legacyId != -1L) {
            listOf(
                CalendarSlot(
                    slotKey = CalendarSlot.SHARED_SLOT_KEY,
                    kind = CalendarSlotKind.SHARED,
                    unitId = null,
                    calendarId = legacyId,
                    accountName = prefs.getString(KEY_CALENDAR_ACCOUNT_NAME, "") ?: "",
                    accountType = prefs.getString(KEY_CALENDAR_ACCOUNT_TYPE, "") ?: "",
                    displayName = prefs.getString(KEY_CALENDAR_DISPLAY_NAME, "") ?: "",
                    ownerAccount = prefs.getString(KEY_CALENDAR_OWNER_ACCOUNT, "") ?: ""
                )
            )
        } else {
            emptyList()
        }
        prefs.edit().putString(KEY_CALENDAR_SLOTS, CalendarSlotPrefsCodec.encode(migrated)).apply()
        return migrated
    }

    private fun readDeviceIds(): Set<Long> =
        prefs.getStringSet(KEY_DEVICE_CALENDARS, emptySet())
            ?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()

    private fun readCalendarPrivacyDefaults(): Map<Long, Boolean> {
        val map = LinkedHashMap<Long, Boolean>()
        val raw = prefs.getStringSet(KEY_CALENDAR_PRIVACY, emptySet()).orEmpty()
        for (entry in raw) {
            val id = entry.substringBefore('=').toLongOrNull() ?: continue
            val value = entry.substringAfter('=', "").toBooleanStrictOrNull() ?: continue
            map[id] = value
        }
        return map
    }

    private fun encodeCalendarPrivacyDefaults(map: Map<Long, Boolean>): Set<String> =
        map.map { (id, value) -> "$id=$value" }.toSet()

    private fun readDeviceCalendarMappings(): Map<Long, Long?> =
        DeviceCalendarMappingCodec.decode(prefs.getStringSet(KEY_DEVICE_CALENDAR_MAPPINGS, emptySet()))

    private fun encodeDeviceCalendarMappings(map: Map<Long, Long?>): Set<String> =
        DeviceCalendarMappingCodec.encode(map)

    @Synchronized
    private fun update(transform: (AppSettings) -> AppSettings) {
        val raw = transform(_settings.value)
        val connectedIds = raw.calendarSlots.filter { it.isConnected }.map { it.calendarId }.toSet()
        // A calendar connected to any slot must never also be mirrored as a read-only device source.
        val next = raw.copy(deviceSourceCalendarIds = raw.deviceSourceCalendarIds - connectedIds)
        _settings.value = next
        prefs.edit()
            .putString(KEY_PROPERTY_NAME, next.propertyName)
            .putString(KEY_CALENDAR_SLOTS, CalendarSlotPrefsCodec.encode(next.calendarSlots))
            .putLong(KEY_LAST_SYNC_AT, next.lastSyncAt)
            .putLong(KEY_LAST_SYNC_RUN_AT, next.lastSyncRunAt)
            .putStringSet(KEY_DEVICE_CALENDARS, next.deviceSourceCalendarIds.map { it.toString() }.toSet())
            .putStringSet(KEY_WIZARD_PROGRESS, next.wizardProgress)
            .putStringSet(KEY_CALENDAR_PRIVACY, encodeCalendarPrivacyDefaults(next.calendarPrivacyDefaults))
            .putStringSet(KEY_DEVICE_CALENDAR_MAPPINGS, encodeDeviceCalendarMappings(next.deviceCalendarMappings))
            .putBoolean(KEY_UPDATE_AUTO_CHECK, next.updateAutoCheck)
            .putString(KEY_UPDATE_AVAILABLE_VERSION, next.updateAvailableVersion)
            .putString(KEY_UPDATE_AVAILABLE_HTML_URL, next.updateAvailableHtmlUrl)
            .putString(KEY_UPDATE_AVAILABLE_APK_URL, next.updateAvailableApkUrl)
            .putLong(KEY_UPDATE_LAST_CHECKED_AT, next.updateLastCheckedAt)
            .apply()
    }

    // ---- SyncSettingsProvider ----
    override fun calendarSlots(): List<CalendarSlot> = current.calendarSlots

    override fun saveCalendarSlot(slot: CalendarSlot) {
        val canonical = when (slot.kind) {
            CalendarSlotKind.SHARED -> slot.copy(
                slotKey = CalendarSlot.SHARED_SLOT_KEY,
                unitId = null
            )
            CalendarSlotKind.ROOM -> slot.copy(
                slotKey = CalendarSlot.roomKey(slot.unitId ?: -1L)
            )
        }
        update { settings ->
            // A calendar can only belong to one slot. Never silently reassign it from another slot;
            // the caller (CalendarSyncManager.connectSlot) rejects the conflict before calling this.
            if (CalendarSlotLogic.findCalendarConflict(settings.calendarSlots, canonical) != null) {
                settings
            } else {
                val kept = settings.calendarSlots.filter { it.slotKey != canonical.slotKey }
                val privacy = if (canonical.isConnected) {
                    settings.calendarPrivacyDefaults + (canonical.calendarId to canonical.shareOnlyDates)
                } else {
                    settings.calendarPrivacyDefaults
                }
                settings.copy(calendarSlots = kept + canonical, calendarPrivacyDefaults = privacy)
            }
        }
    }

    override fun removeCalendarSlot(slotKey: String) {
        update { settings ->
            settings.copy(calendarSlots = settings.calendarSlots.filter { it.slotKey != slotKey })
        }
    }

    override fun lastSyncAt(): Long = current.lastSyncAt
    override fun setLastSyncAt(millis: Long) = update { it.copy(lastSyncAt = millis) }
    override fun lastSyncRunAt(): Long = current.lastSyncRunAt
    override fun setLastSyncRunAt(millis: Long) = update { it.copy(lastSyncRunAt = millis) }
    override fun deviceSourceCalendarIds(): Set<Long> = current.deviceSourceCalendarIds

    override fun setDeviceSourceCalendarIds(ids: Set<Long>) = update {
        it.copy(deviceSourceCalendarIds = ids)
    }

    override fun deviceCalendarUnitId(calendarId: Long): Long? = current.deviceCalendarMappings[calendarId]

    /** Persists which room a mirrored device calendar blocks (null = Whole Villa). */
    fun setDeviceCalendarMapping(calendarId: Long, unitId: Long?) = update {
        it.copy(deviceCalendarMappings = it.deviceCalendarMappings + (calendarId to unitId))
    }

    fun setUpdateAutoCheck(enabled: Boolean) = update { it.copy(updateAutoCheck = enabled) }

    fun setUpdateAvailable(version: String?, htmlUrl: String?, apkUrl: String?) = update {
        it.copy(
            updateAvailableVersion = version,
            updateAvailableHtmlUrl = htmlUrl,
            updateAvailableApkUrl = apkUrl
        )
    }

    fun setUpdateLastCheckedAt(millis: Long) = update { it.copy(updateLastCheckedAt = millis) }

    override fun rememberedShareOnlyDates(calendarId: Long): Boolean? =
        current.calendarPrivacyDefaults[calendarId]

    override fun rememberShareOnlyDates(calendarId: Long, shareOnlyDates: Boolean) = update {
        it.copy(calendarPrivacyDefaults = it.calendarPrivacyDefaults + (calendarId to shareOnlyDates))
    }

    override fun markSlotShareOnlyDatesSynced(slotKey: String, shareOnlyDates: Boolean) = update { settings ->
        settings.copy(
            calendarSlots = settings.calendarSlots.map { slot ->
                if (slot.slotKey == slotKey) slot.copy(syncedShareOnlyDates = shareOnlyDates) else slot
            }
        )
    }

    override fun propertyName(): String = current.propertyName
    override fun setPropertyName(name: String) = update { it.copy(propertyName = name) }

    /** Persists a manual checkmark of the per-room "Set up go-mmt" wizard. */
    fun setWizardStep(unitId: Long, step: String, done: Boolean) {
        val key = GoMmtWizard.key(unitId, step)
        update { settings ->
            settings.copy(
                wizardProgress = if (done) settings.wizardProgress + key else settings.wizardProgress - key
            )
        }
    }

    companion object {
        private const val PREFS_NAME = "homestay_diary_settings"
        private const val KEY_PROPERTY_NAME = "property_name"
        private const val KEY_CALENDAR_SLOTS = "calendar_slots_v3"
        private const val KEY_LAST_SYNC_AT = "last_sync_at"
        private const val KEY_LAST_SYNC_RUN_AT = "last_sync_run_at"
        private const val KEY_DEVICE_CALENDARS = "device_calendars"
        private const val KEY_WIZARD_PROGRESS = "go_mmt_wizard_v4"
        private const val KEY_CALENDAR_PRIVACY = "calendar_privacy_v4"
        private const val KEY_DEVICE_CALENDAR_MAPPINGS = "device_calendar_mappings_v5"
        private const val KEY_UPDATE_AUTO_CHECK = "update_auto_check"
        private const val KEY_UPDATE_AVAILABLE_VERSION = "update_available_version"
        private const val KEY_UPDATE_AVAILABLE_HTML_URL = "update_available_html_url"
        private const val KEY_UPDATE_AVAILABLE_APK_URL = "update_available_apk_url"
        private const val KEY_UPDATE_LAST_CHECKED_AT = "update_last_checked_at"

        // Legacy v0.1/v0.2 single-calendar keys. Read once for the migration, never written again.
        private const val KEY_CALENDAR_ID = "calendar_id"
        private const val KEY_CALENDAR_ACCOUNT_NAME = "calendar_account_name"
        private const val KEY_CALENDAR_ACCOUNT_TYPE = "calendar_account_type"
        private const val KEY_CALENDAR_DISPLAY_NAME = "calendar_display_name"
        private const val KEY_CALENDAR_OWNER_ACCOUNT = "calendar_owner_account"
    }
}
