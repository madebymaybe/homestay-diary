package io.github.madebymaybe.homestaydiary.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.madebymaybe.homestaydiary.BuildConfig
import io.github.madebymaybe.homestaydiary.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** Result of downloading and validating an update APK. */
sealed class UpdateDownloadResult {
    data class Ready(val file: File, val version: String) : UpdateDownloadResult()
    data class Failed(val message: String) : UpdateDownloadResult()
}

/** Result of trying to open the Android installer for a downloaded APK. */
sealed class UpdateInstallResult {
    data class InstallerOpened(
        val message: String = "Installer opened. If nothing happens, open the notification or allow 'Install unknown apps'."
    ) : UpdateInstallResult()

    data class NeedsPermission(
        val message: String = "Allow 'Install unknown apps' for Homestay Diary, then tap Download & install again."
    ) : UpdateInstallResult()

    data class Error(val message: String) : UpdateInstallResult()
}

/**
 * Android-side updater: checks GitHub releases, remembers the result in SettingsStore, downloads
 * and validates the APK (package name + signing certificate digest on Android 8+, i.e. every
 * supported version), and opens the system installer (requesting the unknown-sources permission
 * when needed).
 */
class UpdateManager(
    private val context: Context,
    private val settings: SettingsStore,
    private val fetcher: UpdateFetcher
) {
    suspend fun checkNow(): UpdateCheckResult {
        val since = System.currentTimeMillis()
        val fetch = fetcher.fetchLatest()
        val decision = UpdateChecker.decideUpdateCheck(fetch, BuildConfig.VERSION_NAME)
        if (decision.updateLastCheckedAt) settings.setUpdateLastCheckedAt(since)
        if (decision.clearAvailable) {
            settings.setUpdateAvailable(null, null, null)
            clearUpdatesCache()
        }
        decision.persistAvailable?.let { available ->
            settings.setUpdateAvailable(available.version, available.htmlUrl, available.apkUrl)
        }
        return decision.result
    }

    /** Clears a remembered update that is no longer newer than the running app (after installing). */
    fun pruneStaleAvailableUpdate() {
        val stored = settings.current.updateAvailableVersion ?: return
        if (!UpdateChecker.isStoredUpdateNewer(stored, BuildConfig.VERSION_NAME)) {
            settings.setUpdateAvailable(null, null, null)
            clearUpdatesCache()
        }
    }

    fun availableUpdate(): AvailableUpdate? {
        pruneStaleAvailableUpdate()
        val s = settings.current
        val version = s.updateAvailableVersion?.takeIf { it.isNotBlank() } ?: return null
        if (!UpdateChecker.isStoredUpdateNewer(version, BuildConfig.VERSION_NAME)) return null
        return AvailableUpdate(version, s.updateAvailableHtmlUrl.orEmpty(), s.updateAvailableApkUrl)
    }

    fun setAutoCheck(enabled: Boolean) {
        settings.setUpdateAutoCheck(enabled)
        if (enabled) UpdateCheckWorker.schedule(context) else UpdateCheckWorker.cancel(context)
    }

    suspend fun downloadUpdate(apkUrl: String): UpdateDownloadResult = withContext(Dispatchers.IO) {
        if (!UpdateUrlPolicy.isAllowedApkUrl(apkUrl)) {
            return@withContext UpdateDownloadResult.Failed(
                "The update link is not from the official Homestay Diary GitHub release."
            )
        }
        val version = settings.current.updateAvailableVersion
            ?: UpdateChecker.cleanVersion(BuildConfig.VERSION_NAME)
        val dest = HttpUpdateFetcher.apkDestination(context.cacheDir, version)
        val ok = fetcher.downloadApk(apkUrl, dest)
        if (!ok) {
            return@withContext UpdateDownloadResult.Failed(
                "Couldn't download the update. Check your internet connection and try again."
            )
        }
        if (!isValidHomestayApk(dest)) {
            try {
                dest.delete()
            } catch (_: Exception) {
            }
            return@withContext UpdateDownloadResult.Failed("The downloaded file is not a valid Homestay Diary update.")
        }
        cleanOtherCachedApks(keep = dest)
        UpdateDownloadResult.Ready(dest, version)
    }

    fun installUpdate(download: UpdateDownloadResult.Ready): UpdateInstallResult {
        val file = download.file
        if (!file.exists()) {
            return UpdateInstallResult.Error("The downloaded update is missing. Tap Download & install again.")
        }
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !pm.canRequestPackageInstalls()) {
            return try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                UpdateInstallResult.NeedsPermission()
            } catch (_: Exception) {
                UpdateInstallResult.Error(
                    "Couldn't open the install permission screen. Open Android Settings, Apps, Homestay Diary, Install unknown apps."
                )
            }
        }
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            UpdateInstallResult.InstallerOpened()
        } catch (_: Exception) {
            UpdateInstallResult.Error(
                "Couldn't open the installer. Use Open release page and install the APK from your Downloads."
            )
        }
    }

    private fun isValidHomestayApk(file: File): Boolean {
        return try {
            val pm = context.packageManager
            val archiveFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            @Suppress("DEPRECATION")
            val archive: PackageInfo = pm.getPackageArchiveInfo(file.absolutePath, archiveFlags) ?: return false
            if (archive.packageName != EXPECTED_PACKAGE) return false
            signatureMatches(pm, archive)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Compares the archive's signing certificate SHA-256 digests with the installed app's certs.
     * Uses GET_SIGNING_CERTIFICATES on API 28+ and GET_SIGNATURES on API 26-27; fails closed when
     * either side has no readable certificate.
     */
    private fun signatureMatches(pm: PackageManager, archive: PackageInfo): Boolean {
        return try {
            val installedFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            val installed = pm.getPackageInfo(context.packageName, installedFlags)
            val installedDigests = certDigests(installed)
            val archiveDigests = certDigests(archive)
            installedDigests.isNotEmpty() &&
                archiveDigests.isNotEmpty() &&
                archiveDigests.any { it in installedDigests }
        } catch (_: Exception) {
            false
        }
    }

    private fun certDigests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo ?: return emptySet()
            signing.apkContentsSigners?.takeIf { it.isNotEmpty() }
                ?: signing.signingCertificateHistory
                ?: return emptySet()
        } else {
            @Suppress("DEPRECATION")
            info.signatures ?: return emptySet()
        }
        return signatures.map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    private fun updatesCacheDir(): File = File(context.cacheDir, "updates")

    private fun cleanOtherCachedApks(keep: File) {
        try {
            updatesCacheDir().listFiles()?.forEach { file ->
                if (file.isFile && file.absolutePath != keep.absolutePath) file.delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun clearUpdatesCache() {
        try {
            updatesCacheDir().listFiles()?.forEach { file ->
                if (file.isFile) file.delete()
            }
        } catch (_: Exception) {
        }
    }

    companion object {
        const val EXPECTED_PACKAGE = "io.github.madebymaybe.homestaydiary"
    }
}
