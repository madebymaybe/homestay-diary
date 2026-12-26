package io.github.madebymaybe.homestaydiary.data

import android.content.Context
import android.content.SharedPreferences
import io.github.madebymaybe.homestaydiary.sync.CalendarConnection
import io.github.madebymaybe.homestaydiary.sync.SyncSettingsProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val propertyName: String = "My Homestay",
    /** -1 means no calendar is connected. */
    val calendarId: Long = -1L,
    val calendarAccountName: String = "",
    val calendarAccountType: String = "",
    val calendarDisplayName: String = "",
    val calendarOwnerAccount: String = "",
    val lastSyncAt: Long = 0L,
    /** Last time any full sync (calendar + feeds + device calendars) ran, used for startup freshness. */
    val lastSyncRunAt: Long = 0L,
    val deviceSourceCalendarIds: Set<Long> = emptySet()
) {
    val isCalendarConnected: Boolean get() = calendarId != -1L

    fun toConnection(): CalendarConnection = CalendarConnection(
        calendarId = calendarId,
        accountName = calendarAccountName,
        accountType = calendarAccountType,
        displayName = calendarDisplayName,
        ownerAccount = calendarOwnerAccount
    )
}

/** Settings store backed by SharedPreferences and exposed as a StateFlow. */
class SettingsStore(context: Context) : SyncSettingsProvider {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    val current: AppSettings get() = _settings.value

    private fun read(): AppSettings = AppSettings(
        propertyName = prefs.getString(KEY_PROPERTY_NAME, "My Homestay") ?: "My Homestay",
        calendarId = prefs.getLong(KEY_CALENDAR_ID, -1L),
        calendarAccountName = prefs.getString(KEY_CALENDAR_ACCOUNT_NAME, "") ?: "",
        calendarAccountType = prefs.getString(KEY_CALENDAR_ACCOUNT_TYPE, "") ?: "",
        calendarDisplayName = prefs.getString(KEY_CALENDAR_DISPLAY_NAME, "") ?: "",
        calendarOwnerAccount = prefs.getString(KEY_CALENDAR_OWNER_ACCOUNT, "") ?: "",
        lastSyncAt = prefs.getLong(KEY_LAST_SYNC_AT, 0L),
        lastSyncRunAt = prefs.getLong(KEY_LAST_SYNC_RUN_AT, 0L),
        deviceSourceCalendarIds = prefs.getStringSet(KEY_DEVICE_CALENDARS, emptySet())
            ?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
    )

    @Synchronized
    private fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit()
            .putString(KEY_PROPERTY_NAME, next.propertyName)
            .putLong(KEY_CALENDAR_ID, next.calendarId)
            .putString(KEY_CALENDAR_ACCOUNT_NAME, next.calendarAccountName)
            .putString(KEY_CALENDAR_ACCOUNT_TYPE, next.calendarAccountType)
            .putString(KEY_CALENDAR_DISPLAY_NAME, next.calendarDisplayName)
            .putString(KEY_CALENDAR_OWNER_ACCOUNT, next.calendarOwnerAccount)
            .putLong(KEY_LAST_SYNC_AT, next.lastSyncAt)
            .putLong(KEY_LAST_SYNC_RUN_AT, next.lastSyncRunAt)
            .putStringSet(KEY_DEVICE_CALENDARS, next.deviceSourceCalendarIds.map { it.toString() }.toSet())
            .apply()
    }

    // ---- SyncSettingsProvider ----
    override fun calendarConnection(): CalendarConnection = current.toConnection()

    override fun saveCalendarConnection(connection: CalendarConnection) {
        update {
            it.copy(
                calendarId = connection.calendarId,
                calendarAccountName = connection.accountName,
                calendarAccountType = connection.accountType,
                calendarDisplayName = connection.displayName,
                calendarOwnerAccount = connection.ownerAccount,
                // A connected calendar must never also be mirrored as a read-only device source.
                deviceSourceCalendarIds = it.deviceSourceCalendarIds - connection.calendarId
            )
        }
    }

    override fun clearCalendarConnection() {
        update {
            it.copy(
                calendarId = -1L,
                calendarAccountName = "",
                calendarAccountType = "",
                calendarDisplayName = "",
                calendarOwnerAccount = ""
            )
        }
    }

    override fun lastSyncAt(): Long = current.lastSyncAt
    override fun setLastSyncAt(millis: Long) = update { it.copy(lastSyncAt = millis) }
    override fun lastSyncRunAt(): Long = current.lastSyncRunAt
    override fun setLastSyncRunAt(millis: Long) = update { it.copy(lastSyncRunAt = millis) }
    override fun deviceSourceCalendarIds(): Set<Long> = current.deviceSourceCalendarIds

    override fun setDeviceSourceCalendarIds(ids: Set<Long>) = update {
        it.copy(deviceSourceCalendarIds = ids - it.calendarId)
    }

    override fun propertyName(): String = current.propertyName
    override fun setPropertyName(name: String) = update { it.copy(propertyName = name) }

    // ---- UI convenience ----
    fun addCalendarToDeviceSources(calendarId: Long) = update {
        it.copy(deviceSourceCalendarIds = it.deviceSourceCalendarIds + calendarId)
    }

    companion object {
        private const val PREFS_NAME = "homestay_diary_settings"
        private const val KEY_PROPERTY_NAME = "property_name"
        private const val KEY_CALENDAR_ID = "calendar_id"
        private const val KEY_CALENDAR_ACCOUNT_NAME = "calendar_account_name"
        private const val KEY_CALENDAR_ACCOUNT_TYPE = "calendar_account_type"
        private const val KEY_CALENDAR_DISPLAY_NAME = "calendar_display_name"
        private const val KEY_CALENDAR_OWNER_ACCOUNT = "calendar_owner_account"
        private const val KEY_LAST_SYNC_AT = "last_sync_at"
        private const val KEY_LAST_SYNC_RUN_AT = "last_sync_run_at"
        private const val KEY_DEVICE_CALENDARS = "device_calendars"
    }
}
