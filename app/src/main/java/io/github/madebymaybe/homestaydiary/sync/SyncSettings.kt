package io.github.madebymaybe.homestaydiary.sync

/** Identity of the connected calendar. Stored in preferences and re-validated on every sync. */
data class CalendarConnection(
    val calendarId: Long = -1L,
    val accountName: String = "",
    val accountType: String = "",
    val displayName: String = "",
    val ownerAccount: String = ""
) {
    val isConnected: Boolean get() = calendarId != -1L
}

/** Small settings surface needed by the sync, external-source and backup-restore logic. */
interface SyncSettingsProvider {
    fun calendarConnection(): CalendarConnection
    fun saveCalendarConnection(connection: CalendarConnection)
    fun clearCalendarConnection()

    fun lastSyncAt(): Long
    fun setLastSyncAt(millis: Long)

    fun lastSyncRunAt(): Long
    fun setLastSyncRunAt(millis: Long)

    fun deviceSourceCalendarIds(): Set<Long>
    fun setDeviceSourceCalendarIds(ids: Set<Long>)

    fun propertyName(): String
    fun setPropertyName(name: String)
}
