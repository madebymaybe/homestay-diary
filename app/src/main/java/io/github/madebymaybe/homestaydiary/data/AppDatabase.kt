package io.github.madebymaybe.homestaydiary.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.madebymaybe.homestaydiary.domain.BookingSource
import io.github.madebymaybe.homestaydiary.domain.BookingStatus

class Converters {
    @TypeConverter
    fun statusToString(value: BookingStatus): String = value.name

    @TypeConverter
    fun stringToStatus(value: String): BookingStatus =
        BookingStatus.entries.firstOrNull { it.name == value } ?: BookingStatus.CONFIRMED

    @TypeConverter
    fun sourceToString(value: BookingSource): String = value.name

    @TypeConverter
    fun stringToSource(value: String): BookingSource =
        BookingSource.entries.firstOrNull { it.name == value } ?: BookingSource.OTHER
}

@Database(
    entities = [
        UnitEntity::class,
        BookingEntity::class,
        ExternalBlockEntity::class,
        IcalFeedEntity::class,
        DeletedBookingEntity::class,
        BookingEventEntity::class,
        DeletedBookingEventEntity::class
    ],
    version = 3,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun unitDao(): UnitDao
    abstract fun bookingDao(): BookingDao
    abstract fun externalBlockDao(): ExternalBlockDao
    abstract fun icalFeedDao(): IcalFeedDao
    abstract fun deletedBookingDao(): DeletedBookingDao
    abstract fun bookingEventDao(): BookingEventDao
    abstract fun deletedBookingEventDao(): DeletedBookingEventDao

    companion object {
        /**
         * v1 -> v2: deletion tombstones, feed empty-streak counter and a per-calendar source key
         * for mirrored device calendar blocks.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `deleted_bookings` (" +
                        "`bookingId` INTEGER NOT NULL, " +
                        "`calendarEventId` INTEGER, " +
                        "`calendarEventUid` TEXT, " +
                        "`deletedAt` INTEGER NOT NULL, " +
                        "`calendarId` INTEGER, " +
                        "PRIMARY KEY(`bookingId`))"
                )
                db.execSQL("ALTER TABLE `ical_feeds` ADD COLUMN `emptyStreak` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `external_blocks` ADD COLUMN `sourceKey` TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_external_blocks_sourceKey` ON `external_blocks` (`sourceKey`)")
                // Mirrored device-calendar blocks are derived data. Old v1 rows have no sourceKey and
                // are dropped here; the next device-calendar sync rebuilds them with per-calendar keys.
                db.execSQL("DELETE FROM `external_blocks` WHERE `feedId` IS NULL")
            }
        }

        /**
         * v2 -> v3: per-slot calendar links (booking_events) and per-calendar deletion tombstones
         * (deleted_booking_events). Legacy columns on bookings/deleted_bookings stay in the schema
         * for the one-time link migration and are no longer used by the sync engine afterwards.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `booking_events` (" +
                        "`bookingId` INTEGER NOT NULL, " +
                        "`slotKey` TEXT NOT NULL, " +
                        "`calendarId` INTEGER NOT NULL, " +
                        "`eventId` INTEGER NOT NULL, " +
                        "`eventUid` TEXT, " +
                        "`syncedSignature` TEXT, " +
                        "PRIMARY KEY(`bookingId`, `slotKey`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_booking_events_calendarId` ON `booking_events` (`calendarId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_booking_events_eventId` ON `booking_events` (`eventId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_booking_events_slotKey` ON `booking_events` (`slotKey`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `deleted_booking_events` (" +
                        "`bookingId` INTEGER NOT NULL, " +
                        "`calendarId` INTEGER NOT NULL, " +
                        "`eventId` INTEGER NOT NULL, " +
                        "`eventUid` TEXT, " +
                        "`deletedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`bookingId`, `calendarId`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_deleted_booking_events_eventId` ON `deleted_booking_events` (`eventId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_deleted_booking_events_calendarId` ON `deleted_booking_events` (`calendarId`)")
            }
        }

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "homestay-diary.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
