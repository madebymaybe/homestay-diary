package io.github.madebymaybe.homestaydiary.update

import org.json.JSONObject

/** Parsed GitHub release information relevant to the in-app updater. */
data class ReleaseInfo(
    val tagName: String,
    val version: String,
    val notes: String,
    val htmlUrl: String,
    val apkUrl: String?,
    val apkName: String?,
    val apkSize: Long
)

/** Result of a manual update check. */
sealed class UpdateCheckResult {
    data class UpToDate(val version: String) : UpdateCheckResult()
    data class Available(val release: ReleaseInfo) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/** An update remembered from an earlier (manual or weekly) check. */
data class AvailableUpdate(
    val version: String,
    val htmlUrl: String,
    val apkUrl: String?
)

/** Outcome of fetching the latest release from GitHub. */
sealed class UpdateFetchResult {
    data class Ok(val release: ReleaseInfo) : UpdateFetchResult()
    data class Failed(val message: String? = null) : UpdateFetchResult()
}

/** Pure decision from a fetch result: what to report and what to persist. */
data class UpdateCheckDecision(
    val result: UpdateCheckResult,
    val updateLastCheckedAt: Boolean = false,
    val persistAvailable: AvailableUpdate? = null,
    val clearAvailable: Boolean = false
)

/** Pure GitHub release JSON parsing and version comparison (JVM-testable). */
object UpdateChecker {

    /**
     * Parses GitHub's `/releases/latest` JSON. Returns null for malformed JSON, drafts or
     * prereleases (or a missing/blank tag). The APK asset prefers a `-release.apk` asset, else the
     * first `.apk` asset; if there is none, [ReleaseInfo.apkUrl] is null. Missing fields are tolerated.
     */
    fun parseLatestRelease(json: String): ReleaseInfo? {
        return try {
            val obj = JSONObject(json)
            if (obj.optBoolean("draft", false)) return null
            if (obj.optBoolean("prerelease", false)) return null
            val tag = obj.optString("tag_name", "").trim()
            if (tag.isEmpty()) return null
            val assetsArray = obj.optJSONArray("assets")
            var preferred: JSONObject? = null
            var fallback: JSONObject? = null
            if (assetsArray != null) {
                for (i in 0 until assetsArray.length()) {
                    val asset = assetsArray.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "")
                    val url = asset.optString("browser_download_url", "").trim()
                    if (url.isEmpty()) continue
                    val lower = name.lowercase()
                    if (lower.endsWith("-release.apk")) {
                        if (preferred == null) preferred = asset
                    } else if (lower.endsWith(".apk")) {
                        if (fallback == null) fallback = asset
                    }
                }
            }
            val apkAsset = preferred ?: fallback
            ReleaseInfo(
                tagName = tag,
                version = cleanVersion(tag),
                notes = obj.optString("body", ""),
                htmlUrl = obj.optString("html_url", ""),
                apkUrl = apkAsset?.optString("browser_download_url", "")?.trim()?.takeIf { it.isNotEmpty() },
                apkName = apkAsset?.optString("name", "")?.trim()?.takeIf { it.isNotEmpty() },
                apkSize = apkAsset?.optLong("size", 0L) ?: 0L
            )
        } catch (_: Exception) {
            null
        }
    }

    /** Strips a leading `v`/`V` and any pre-release suffix after the first `-`. */
    fun cleanVersion(raw: String): String {
        val noPrefix = raw.trim().removePrefix("v").removePrefix("V")
        return noPrefix.substringBefore('-').trim()
    }

    /** Numeric dotted comparison: 0.10.0 > 0.9.0, `v` prefixes ignored, suffix after `-` ignored. */
    fun compareVersions(a: String, b: String): Int {
        val left = cleanVersion(a).split('.')
        val right = cleanVersion(b).split('.')
        val size = maxOf(left.size, right.size)
        for (i in 0 until size) {
            val lv = left.getOrNull(i)?.trim()?.toIntOrNull() ?: 0
            val rv = right.getOrNull(i)?.trim()?.toIntOrNull() ?: 0
            if (lv != rv) return if (lv > rv) 1 else -1
        }
        return 0
    }

    fun isNewer(latest: String, current: String): Boolean = compareVersions(latest, current) > 0

    /** True only when a stored "update available" version is still newer than the running app. */
    fun isStoredUpdateNewer(storedVersion: String?, currentVersion: String): Boolean =
        !storedVersion.isNullOrBlank() && isNewer(storedVersion, currentVersion)

    /**
     * Pure mapping of a fetch result to the check result and persistence side effects.
     * Failed fetches never update lastCheckedAt; a successful up-to-date check clears availability;
     * a newer release persists its version/URLs.
     */
    fun decideUpdateCheck(fetch: UpdateFetchResult, currentVersion: String): UpdateCheckDecision =
        when (fetch) {
            is UpdateFetchResult.Failed -> UpdateCheckDecision(
                result = UpdateCheckResult.Error(
                    fetch.message?.takeIf { it.isNotBlank() }
                        ?: "Couldn't check for updates. Check your internet connection and try again."
                )
            )
            is UpdateFetchResult.Ok -> {
                val release = fetch.release
                if (isNewer(release.version, currentVersion)) {
                    UpdateCheckDecision(
                        result = UpdateCheckResult.Available(release),
                        updateLastCheckedAt = true,
                        persistAvailable = AvailableUpdate(release.version, release.htmlUrl, release.apkUrl)
                    )
                } else {
                    UpdateCheckDecision(
                        result = UpdateCheckResult.UpToDate(currentVersion),
                        updateLastCheckedAt = true,
                        clearAvailable = true
                    )
                }
            }
        }
}
