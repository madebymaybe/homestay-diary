package io.github.madebymaybe.homestaydiary.update

import io.github.madebymaybe.homestaydiary.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Network surface used by the updater; an interface so it can be faked where needed. */
interface UpdateFetcher {
    /** Fetches the latest GitHub release, distinguishing success from a failed request. */
    suspend fun fetchLatest(): UpdateFetchResult

    /** Downloads an APK to [destFile]; true on success. Deletes a partial file on failure. */
    suspend fun downloadApk(url: String, destFile: File): Boolean
}

class HttpUpdateFetcher(
    private val userAgent: String = "HomestayDiary/${BuildConfig.VERSION_NAME}"
) : UpdateFetcher {

    override suspend fun fetchLatest(): UpdateFetchResult = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val url = URL(LATEST_RELEASE_URL)
            if (!url.protocol.equals("https", ignoreCase = true)) return@withContext UpdateFetchResult.Failed()
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", userAgent)
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext UpdateFetchResult.Failed()
            val bytes = readCapped(connection.inputStream, MAX_RESPONSE_BYTES)
                ?: return@withContext UpdateFetchResult.Failed()
            val release = UpdateChecker.parseLatestRelease(bytes.toString(Charsets.UTF_8))
                ?: return@withContext UpdateFetchResult.Failed()
            UpdateFetchResult.Ok(release)
        } catch (_: Exception) {
            UpdateFetchResult.Failed()
        } finally {
            connection?.disconnect()
        }
    }

    override suspend fun downloadApk(url: String, destFile: File): Boolean = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        var completed = false
        val partFile = File(destFile.parentFile, destFile.name + ".part")
        try {
            val parsed = URL(url)
            if (!parsed.protocol.equals("https", ignoreCase = true)) return@withContext false
            destFile.parentFile?.mkdirs()
            connection = (parsed.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", userAgent)
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext false
            val contentLength = connection.contentLengthLong
            if (contentLength > MAX_APK_BYTES) return@withContext false
            connection.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_APK_BYTES) return@withContext false
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            if (!partFile.exists() || partFile.length() <= 0L) return@withContext false
            // Atomic replace only after a complete download, so a failed re-download never destroys
            // a previously valid cached APK.
            if (destFile.exists()) destFile.delete()
            completed = partFile.renameTo(destFile)
            completed
        } catch (_: Exception) {
            false
        } finally {
            connection?.disconnect()
            try {
                if (partFile.exists()) partFile.delete()
            } catch (_: Exception) {
                // Best effort cleanup.
            }
        }
    }

    private fun readCapped(input: InputStream, cap: Int): ByteArray? {
        return input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > cap) return null
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }

    companion object {
        const val LATEST_RELEASE_URL = "https://api.github.com/repos/madebymaybe/homestay-diary/releases/latest"
        const val TIMEOUT_MS = 15_000
        const val MAX_RESPONSE_BYTES = 512 * 1024
        const val MAX_APK_BYTES = 80L * 1024 * 1024

        /** Destination file under `cacheDir/updates/` for a release version. */
        fun apkDestination(cacheDir: File, version: String): File {
            val safe = version.trim().replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "update" }
            return File(File(cacheDir, "updates"), "homestay-diary-$safe.apk")
        }
    }
}
