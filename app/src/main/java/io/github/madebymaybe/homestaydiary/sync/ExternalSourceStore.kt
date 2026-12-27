package io.github.madebymaybe.homestaydiary.sync

import androidx.room.withTransaction
import io.github.madebymaybe.homestaydiary.data.AppDatabase
import io.github.madebymaybe.homestaydiary.data.ExternalBlockEntity
import io.github.madebymaybe.homestaydiary.data.IcalFeedEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity

/**
 * Storage operations for [ExternalSourceManager]: iCal feed blocks and read-only device calendar
 * mirrors. An interface so feed validation / empty-streak behavior can be unit-tested with a fake.
 */
interface ExternalSourceStore {
    suspend fun getUnit(unitId: Long): UnitEntity?
    suspend fun getFeed(feedId: Long): IcalFeedEntity?
    suspend fun getAllFeeds(): List<IcalFeedEntity>
    suspend fun getEnabledFeeds(): List<IcalFeedEntity>
    suspend fun countBlocksForFeed(feedId: Long): Int

    /** Targeted toggle so concurrent fetch results (lastError, emptyStreak, lastFetchedAt) are never reverted. */
    suspend fun setFeedEnabled(feedId: Long, enabled: Boolean): Boolean

    /**
     * Replaces all blocks of a feed and updates lastFetchedAt / lastError / emptyStreak in one
     * transaction. Returns false when the feed no longer exists (deleted while downloading).
     */
    suspend fun replaceFeedBlocks(
        feedId: Long,
        blocks: List<ExternalBlockEntity>,
        fetchedAt: Long,
        lastError: String?,
        emptyStreak: Int
    ): Boolean

    /** First empty result: keep the existing blocks, record the warning and bump the streak. */
    suspend fun keepBlocksAndRecordEmpty(feedId: Long, message: String, emptyStreak: Int): Boolean

    /** Targeted error write; never touches blocks, lastFetchedAt or a stale feed snapshot. */
    suspend fun updateFetchError(feedId: Long, message: String)

    suspend fun deleteFeedAndBlocks(feedId: Long)

    /** Replaces all device-mirror blocks for one source key atomically. */
    suspend fun replaceDeviceBlocks(sourceKey: String, blocks: List<ExternalBlockEntity>)
    suspend fun deleteAllDeviceBlocks()
    suspend fun deleteDeviceBlocksNotInSourceKeys(sourceKeys: List<String>)
}

class RoomExternalSourceStore(db: AppDatabase) : ExternalSourceStore {
    private val database = db
    private val unitDao = db.unitDao()
    private val feedDao = db.icalFeedDao()
    private val blockDao = db.externalBlockDao()

    override suspend fun getUnit(unitId: Long): UnitEntity? = unitDao.getById(unitId)

    override suspend fun getFeed(feedId: Long): IcalFeedEntity? = feedDao.getById(feedId)

    override suspend fun getAllFeeds(): List<IcalFeedEntity> = feedDao.getAll()

    override suspend fun getEnabledFeeds(): List<IcalFeedEntity> = feedDao.getAll().filter { it.enabled }

    override suspend fun countBlocksForFeed(feedId: Long): Int = blockDao.countForFeed(feedId)

    override suspend fun setFeedEnabled(feedId: Long, enabled: Boolean): Boolean =
        feedDao.setEnabled(feedId, enabled) > 0

    override suspend fun replaceFeedBlocks(
        feedId: Long,
        blocks: List<ExternalBlockEntity>,
        fetchedAt: Long,
        lastError: String?,
        emptyStreak: Int
    ): Boolean {
        var updated = false
        database.withTransaction {
            val exists = feedDao.getById(feedId) != null
            if (exists) {
                blockDao.deleteForFeed(feedId)
                if (blocks.isNotEmpty()) blockDao.insertReplaceAll(blocks)
                updated = feedDao.updateFeedAfterFetch(feedId, fetchedAt, lastError, emptyStreak) > 0
            }
        }
        return updated
    }

    override suspend fun keepBlocksAndRecordEmpty(feedId: Long, message: String, emptyStreak: Int): Boolean =
        feedDao.keepBlocksAndRecordEmpty(feedId, message, emptyStreak) > 0

    override suspend fun updateFetchError(feedId: Long, message: String) {
        feedDao.updateFetchError(feedId, message)
    }

    override suspend fun deleteFeedAndBlocks(feedId: Long) {
        database.withTransaction {
            blockDao.deleteForFeed(feedId)
            feedDao.deleteById(feedId)
        }
    }

    override suspend fun replaceDeviceBlocks(sourceKey: String, blocks: List<ExternalBlockEntity>) {
        database.withTransaction {
            blockDao.deleteDeviceBlocksForSourceKey(sourceKey)
            if (blocks.isNotEmpty()) blockDao.insertReplaceAll(blocks)
        }
    }

    override suspend fun deleteAllDeviceBlocks() {
        blockDao.deleteAllDeviceBlocks()
    }

    override suspend fun deleteDeviceBlocksNotInSourceKeys(sourceKeys: List<String>) {
        blockDao.deleteDeviceBlocksNotInSourceKeys(sourceKeys)
    }
}
