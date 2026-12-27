package io.github.madebymaybe.homestaydiary.update

import java.net.URI

/** Pure allowlist policy for updater URLs (HTTPS only, GitHub release hosts/repo only). */
object UpdateUrlPolicy {
    private val ALLOWED_APK_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

    fun isAllowedApkUrl(raw: String?): Boolean {
        val uri = parseHttps(raw) ?: return false
        return uri.host?.lowercase() in ALLOWED_APK_HOSTS
    }

    fun isAllowedReleasePageUrl(raw: String?): Boolean {
        val uri = parseHttps(raw) ?: return false
        if (uri.host?.lowercase() != "github.com") return false
        val path = uri.path.orEmpty()
        return path == "/madebymaybe/homestay-diary" ||
            path.startsWith("/madebymaybe/homestay-diary/")
    }

    private fun parseHttps(raw: String?): URI? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.host.isNullOrBlank()) return null
        if (uri.userInfo != null) return null
        if (uri.port != -1 && uri.port != 443) return null
        return uri
    }
}
