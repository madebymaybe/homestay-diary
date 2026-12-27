package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.ExternalBlockEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import javax.net.ssl.SSLException

class IcalFetchException(message: String) : Exception(message)

data class FeedFetchResult(val success: Boolean, val message: String)

interface IcalFetcher {
    suspend fun fetch(url: String): String
}

/** Fetch helper: HttpURLConnection on IO, 20 s timeouts, redirects, gzip and a 5 MB size cap. */
class HttpIcalFetcher : IcalFetcher {
    override suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        val first = try {
            URL(normalizeUrl(url))
        } catch (_: MalformedURLException) {
            throw IcalFetchException("That does not look like a valid web link.")
        }
        readFollowingRedirects(first)
    }

    /**
     * Follows redirects manually (up to 5 hops) so that http -> https and cross-host redirects,
     * which HttpURLConnection does not follow by itself, still work for iCal links.
     */
    private fun readFollowingRedirects(first: URL): String {
        var current = first
        var redirects = 0
        while (true) {
            val protocol = current.protocol.lowercase()
            if (protocol != "http" && protocol != "https") {
                throw IcalFetchException("Only http and https links are supported.")
            }
            val connection = current.openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("User-Agent", "HomestayDiary/0.1")
                connection.setRequestProperty("Accept", "text/calendar, text/plain, */*")
                connection.setRequestProperty("Accept-Encoding", "gzip")
                val code = connection.responseCode
                if (code in REDIRECT_CODES) {
                    val location = connection.getHeaderField("Location")
                    if (location.isNullOrBlank()) {
                        throw IcalFetchException("The server sent a redirect without a destination.")
                    }
                    redirects++
                    if (redirects > MAX_REDIRECTS) {
                        throw IcalFetchException("The link redirects too many times.")
                    }
                    current = try {
                        URL(current, location.trim())
                    } catch (_: MalformedURLException) {
                        throw IcalFetchException("The link redirects to an invalid address.")
                    }
                    continue
                }
                if (code !in 200..299) throw IcalFetchException("The server replied with HTTP $code.")
                val encoding = connection.contentEncoding?.lowercase().orEmpty()
                val raw: InputStream = connection.inputStream
                val stream: InputStream = if (encoding.contains("gzip")) GZIPInputStream(raw) else raw
                stream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BYTES) {
                            throw IcalFetchException("The calendar file is larger than 5 MB.")
                        }
                        out.write(buffer, 0, read)
                    }
                    return out.toString("UTF-8")
                }
            } finally {
                connection.disconnect()
            }
        }
    }

    companion object {
        const val TIMEOUT_MS = 20_000
        const val MAX_BYTES = 5 * 1024 * 1024
        const val MAX_REDIRECTS = 5
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        /** Many hosts hand out webcal:// links; those are fetched over https. */
        fun normalizeUrl(raw: String): String {
            val trimmed = raw.trim()
            return when {
                trimmed.startsWith("webcal://", ignoreCase = true) -> "https://" + trimmed.substring("webcal://".length)
                trimmed.startsWith("webcals://", ignoreCase = true) -> "https://" + trimmed.substring("webcals://".length)
                else -> trimmed
            }
        }
    }
}

/**
 * Owns everything coming from outside: iCal feed downloads and read-only mirroring of other
 * device calendars. External data is stored as [ExternalBlockEntity] rows, which are read-only
 * in the UI and take part in conflict checks.
 */
class ExternalSourceManager(
    private val store: ExternalSourceStore,
    private val settings: SyncSettingsProvider,
    private val deviceReader: DeviceCalendarReader,
    private val fetcher: IcalFetcher = HttpIcalFetcher(),
    private val today: () -> LocalDate = { LocalDate.now() },
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    // Serialises feed downloads and device-calendar reads so parallel syncs cannot race each other.
    private val mutex = Mutex()

    suspend fun fetchFeed(feedId: Long): FeedFetchResult = mutex.withLock { fetchFeedLocked(feedId) }

    private suspend fun fetchFeedLocked(feedId: Long): FeedFetchResult {
        val feed = store.getFeed(feedId) ?: return FeedFetchResult(false, "That booking source no longer exists.")
        return try {
            val text = fetcher.fetch(feed.url)
            val horizonStart = today().minusDays(1).toEpochDay()
            val horizonEnd = today().plusDays(MIRROR_HORIZON_DAYS.toLong()).toEpochDay()
            val parse = IcalParser.parseResult(
                text = text,
                windowStartEpochDay = horizonStart,
                windowEndEpochDay = horizonEnd,
                maxInstances = IcalParser.DEFAULT_MAX_INSTANCES
            )
            if (!parse.validCalendar) {
                throw IcalFetchException(parse.invalidReason ?: "The link did not return a valid calendar file.")
            }
            val events = parse.events
            val cutoff = today().minusDays(1).toEpochDay()
            val blocks = events
                .filter { it.endEpochDay >= cutoff && it.endEpochDay > it.startEpochDay }
                .map { event ->
                    ExternalBlockEntity(
                        feedId = feed.id,
                        sourceLabel = feed.label,
                        unitId = feed.unitId,
                        startEpochDay = event.startEpochDay,
                        endEpochDay = event.endEpochDay,
                        uid = event.uid,
                        summary = event.summary.ifBlank { "(no guest name in feed)" },
                        sourceKey = null
                    )
                }
            val warningText = parse.warnings.takeIf { it.isNotEmpty() }
                ?.joinToString(" ") { "Warning: $it" }

            if (events.isEmpty()) {
                val existingBlocks = store.countBlocksForFeed(feed.id)
                if (existingBlocks > 0 && feed.emptyStreak < 1) {
                    // First empty answer for a source that currently blocks dates: keep the old blocks
                    // and require a second consecutive empty answer before wiping them.
                    val ok = store.keepBlocksAndRecordEmpty(feed.id, EMPTY_WARNING, feed.emptyStreak + 1)
                    if (!ok) {
                        FeedFetchResult(false, "That booking source no longer exists.")
                    } else {
                        FeedFetchResult(false, "${feed.label}: $EMPTY_WARNING")
                    }
                } else {
                    val ok = store.replaceFeedBlocks(feed.id, emptyList(), clock(), warningText, 0)
                    when {
                        !ok -> FeedFetchResult(false, "That booking source no longer exists.")
                        existingBlocks > 0 -> FeedFetchResult(
                            true,
                            "${feed.label}: the source returned no bookings twice in a row, so its old blocked dates were removed."
                        )
                        else -> FeedFetchResult(true, "${feed.label}: the source currently has no blocked dates.")
                    }
                }
            } else {
                val ok = store.replaceFeedBlocks(feed.id, blocks, clock(), warningText, 0)
                if (!ok) {
                    FeedFetchResult(false, "That booking source no longer exists.")
                } else {
                    val base = "${feed.label}: fetched ${events.size} events, ${blocks.size} upcoming blocked."
                    FeedFetchResult(true, if (warningText != null) "$base $warningText" else base)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = friendlyMessage(e)
            try {
                // Targeted error write: blocks, lastFetchedAt and emptyStreak keep their previous values.
                store.updateFetchError(feed.id, message)
            } catch (_: Exception) {
                // Never crash on a failed fetch; the error is also returned to the caller.
            }
            FeedFetchResult(false, "${feed.label}: $message")
        }
    }

    /**
     * Runs [block] while no fetch or device-calendar read is in progress. Used by backup restore so
     * an in-flight download cannot write blocks for feeds that were just replaced.
     */
    suspend fun <T> runExclusive(block: suspend () -> T): T = mutex.withLock { block() }

    /** Deletes a feed and its blocks atomically, waiting for any in-flight fetch of it to finish. */
    suspend fun deleteFeed(feedId: Long) = mutex.withLock {
        store.deleteFeedAndBlocks(feedId)
    }

    /**
     * Toggles automatic fetching with a targeted write, then fetches immediately when enabling.
     * Everything runs under the external-source mutex, so an in-flight fetch's lastError /
     * emptyStreak / lastFetchedAt can never be overwritten by a stale whole-row snapshot.
     */
    suspend fun setFeedEnabled(feedId: Long, enabled: Boolean): FeedFetchResult? = mutex.withLock {
        val feed = store.getFeed(feedId) ?: return@withLock null
        if (!store.setFeedEnabled(feedId, enabled)) return@withLock null
        if (enabled) {
            fetchFeedLocked(feedId)
        } else {
            FeedFetchResult(true, "${feed.label}: automatic fetching turned off.")
        }
    }

    /** Fetches every enabled feed (manual "Sync now" and the periodic worker). */
    suspend fun fetchAllEnabled(): Pair<Int, Int> = mutex.withLock {
        fetchEnabledLocked(maxAgeMillis = null, now = clock())
    }

    /** Startup path: only fetch feeds that were never fetched or are older than [maxAgeMillis]. */
    suspend fun fetchStaleEnabled(maxAgeMillis: Long, now: Long = clock()): Pair<Int, Int> = mutex.withLock {
        fetchEnabledLocked(maxAgeMillis = maxAgeMillis, now = now)
    }

    private suspend fun fetchEnabledLocked(maxAgeMillis: Long?, now: Long): Pair<Int, Int> {
        var ok = 0
        var failed = 0
        for (feed in store.getEnabledFeeds()) {
            if (maxAgeMillis != null) {
                val last = feed.lastFetchedAt
                if (last != null && now - last < maxAgeMillis) continue
            }
            val result = fetchFeedLocked(feed.id)
            if (result.success) ok++ else failed++
        }
        return ok to failed
    }

    /** Mirrors expanded instances from the selected device calendars as external blocks (per-calendar room mapping, default Whole Villa). */
    suspend fun syncDeviceCalendars() = mutex.withLock {
        // A calendar connected to any slot must never be mirrored as a read-only Whole Villa source.
        val connectedCalendarIds = settings.calendarSlots()
            .filter { it.isConnected }
            .map { it.calendarId }
            .toSet()
        val selected = settings.deviceSourceCalendarIds() - connectedCalendarIds
        if (selected.isEmpty()) {
            store.deleteAllDeviceBlocks()
            return@withLock
        }
        val cutoff = today().minusDays(1).toEpochDay()
        val sourceKeys = mutableSetOf<String>()
        var anyFailure = false
        for (calendarId in selected) {
            val data = deviceReader.readCalendarEvents(calendarId)
            if (data == null) {
                anyFailure = true
                continue
            }
            val sourceKey = sourceKeyFor(calendarId)
            sourceKeys.add(sourceKey)
            val rawMappedUnitId = settings.deviceCalendarUnitId(calendarId)
            // A mapping to a deleted or inactive room cannot be shown anywhere: fall back to Whole Villa.
            val mappedUnitId = rawMappedUnitId?.takeIf { unitId ->
                val unit = store.getUnit(unitId)
                unit != null && unit.isActive
            }
            val blocks = data.events
                .filter { it.endEpochDay >= cutoff }
                .map { event ->
                    ExternalBlockEntity(
                        feedId = null,
                        sourceLabel = data.calendarName,
                        unitId = mappedUnitId,
                        startEpochDay = event.startEpochDay,
                        endEpochDay = event.endEpochDay,
                        uid = event.eventKey,
                        summary = event.title.ifBlank { "(no title)" },
                        sourceKey = sourceKey
                    )
                }
            store.replaceDeviceBlocks(sourceKey, blocks)
        }
        if (sourceKeys.isEmpty()) {
            if (!anyFailure) store.deleteAllDeviceBlocks()
        } else if (!anyFailure) {
            store.deleteDeviceBlocksNotInSourceKeys(sourceKeys.toList())
        }
    }

    private fun friendlyMessage(e: Exception): String = when (e) {
        is IcalFetchException -> e.message ?: "Could not fetch the calendar."
        is SocketTimeoutException -> "The server took too long to answer. Try again later."
        is UnknownHostException -> "Could not reach the server. Check the link and your internet connection."
        is SSLException -> "A secure connection to the server could not be made."
        else -> e.message?.take(200)?.takeIf { it.isNotBlank() } ?: "Could not fetch the calendar."
    }

    companion object {
        const val MIRROR_HORIZON_DAYS = 270
        const val EMPTY_WARNING = "The source returned no bookings; keeping the previous blocks. Tap Fetch now again if this is unexpected."

        fun sourceKeyFor(calendarId: Long): String = "calendar:$calendarId"
    }
}
