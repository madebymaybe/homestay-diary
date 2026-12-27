package io.github.madebymaybe.homestaydiary.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun versionComparisonIsNumericAndHandlesPrefixesAndSuffixes() {
        assertTrue(UpdateChecker.compareVersions("0.10.0", "0.9.0") > 0)
        assertTrue(UpdateChecker.compareVersions("0.9.0", "0.10.0") < 0)
        assertEquals(0, UpdateChecker.compareVersions("0.5.0", "v0.5.0"))
        assertEquals(0, UpdateChecker.compareVersions("V0.5.0", "0.5.0"))
        assertEquals(0, UpdateChecker.compareVersions("0.5", "0.5.0"))
        assertEquals(0, UpdateChecker.compareVersions("0.5.0-beta", "0.5.0"))
        assertTrue(UpdateChecker.compareVersions("0.5.0", "0.4.9") > 0)
        assertTrue(UpdateChecker.compareVersions("v1.0.0", "0.99.99") > 0)
        assertTrue(UpdateChecker.compareVersions("1.2.3.4", "1.2.3") > 0)
        assertEquals(0, UpdateChecker.compareVersions("1.2.3", "1.2.3"))
        assertFalse(UpdateChecker.isNewer("0.5.0", "0.5.0"))
        assertFalse(UpdateChecker.isNewer("0.4.0", "0.5.0"))
        assertTrue(UpdateChecker.isNewer("0.6.0", "0.5.0"))
        assertTrue(UpdateChecker.isNewer("v0.6.0", "0.5.0"))
        assertEquals("0.5.0", UpdateChecker.cleanVersion("v0.5.0-beta.1"))
    }

    @Test
    fun parsesReleaseAndPrefersReleaseApkAsset() {
        val json = """
            {
              "tag_name": "v0.6.0",
              "html_url": "https://github.com/madebymaybe/homestay-diary/releases/tag/v0.6.0",
              "body": "Notes here",
              "draft": false,
              "prerelease": false,
              "assets": [
                {"name": "checksums.txt", "browser_download_url": "https://example.com/checksums.txt", "size": 12},
                {"name": "homestay-diary-0.6.0-debug.apk", "browser_download_url": "https://example.com/debug.apk", "size": 100},
                {"name": "homestay-diary-0.6.0-release.apk", "browser_download_url": "https://example.com/release.apk", "size": 999}
              ]
            }
        """.trimIndent()
        val info = UpdateChecker.parseLatestRelease(json)
        assertNotNull(info)
        assertEquals("v0.6.0", info!!.tagName)
        assertEquals("0.6.0", info.version)
        assertEquals("Notes here", info.notes)
        assertEquals("https://github.com/madebymaybe/homestay-diary/releases/tag/v0.6.0", info.htmlUrl)
        assertEquals("https://example.com/release.apk", info.apkUrl)
        assertEquals("homestay-diary-0.6.0-release.apk", info.apkName)
        assertEquals(999L, info.apkSize)
    }

    @Test
    fun fallsBackToAnyApkAssetOrNullWhenNone() {
        val anyApk = """
            {
              "tag_name": "v0.6.0",
              "html_url": "https://example.com/release",
              "body": "",
              "assets": [
                {"name": "source.zip", "browser_download_url": "https://example.com/source.zip"},
                {"name": "homestay-diary-0.6.0.apk", "browser_download_url": "https://example.com/app.apk", "size": 42}
              ]
            }
        """.trimIndent()
        val info = UpdateChecker.parseLatestRelease(anyApk)
        assertEquals("https://example.com/app.apk", info?.apkUrl)
        assertEquals("homestay-diary-0.6.0.apk", info?.apkName)
        assertEquals(42L, info?.apkSize)
        assertEquals("", info?.notes)

        val noApk = """
            {
              "tag_name": "v0.6.0",
              "html_url": "https://example.com/release",
              "assets": [{"name": "notes.txt", "browser_download_url": "https://example.com/notes.txt"}]
            }
        """.trimIndent()
        val noInfo = UpdateChecker.parseLatestRelease(noApk)
        assertNotNull(noInfo)
        assertNull(noInfo!!.apkUrl)
        assertNull(noInfo.apkName)
        assertEquals(0L, noInfo.apkSize)

        val noAssetsField = """{"tag_name": "0.7.0"}"""
        val missing = UpdateChecker.parseLatestRelease(noAssetsField)
        assertEquals("0.7.0", missing?.version)
        assertNull(missing?.apkUrl)
        assertEquals("", missing?.htmlUrl)
    }

    @Test
    fun urlPolicyAllowsOnlyHttpsGithubApkHosts() {
        assertTrue(UpdateUrlPolicy.isAllowedApkUrl("https://github.com/madebymaybe/homestay-diary/releases/download/v0.5.0/homestay-diary-0.5.0-release.apk"))
        assertTrue(UpdateUrlPolicy.isAllowedApkUrl("https://objects.githubusercontent.com/github-production-release-asset-1/abc?X-Amz-Signature=xyz"))
        assertTrue(UpdateUrlPolicy.isAllowedApkUrl("https://release-assets.githubusercontent.com/github-production-release-asset-2/def?token=1"))
        assertTrue(UpdateUrlPolicy.isAllowedApkUrl("HTTPS://GITHUB.COM/madebymaybe/homestay-diary/releases/download/v0.5.0/a.apk"))
        assertTrue(UpdateUrlPolicy.isAllowedApkUrl("https://github.com:443/madebymaybe/homestay-diary/releases/download/v0.5.0/a.apk?x=1"))

        assertFalse(UpdateUrlPolicy.isAllowedApkUrl("http://github.com/madebymaybe/homestay-diary/releases/download/v0.5.0/a.apk"))
        assertFalse(UpdateUrlPolicy.isAllowedApkUrl("https://github.com.evil.com/madebymaybe/homestay-diary/a.apk"))
        assertFalse(UpdateUrlPolicy.isAllowedApkUrl("https://evilgithub.com/a.apk"))
        assertFalse(UpdateUrlPolicy.isAllowedApkUrl("https://objects.githubusercontent.com.evil.com/a.apk"))
        assertFalse(UpdateUrlPolicy.isAllowedApkUrl("https://githubusercontent.com/a.apk"))
        assertFalse(UpdateUrlPolicy.isAllowedApkUrl("https://github.com:8443/a.apk"))
        assertFalse(UpdateUrlPolicy.isAllowedApkUrl("https://user:pass@github.com/a.apk"))
        assertFalse(UpdateUrlPolicy.isAllowedApkUrl("ftp://github.com/a.apk"))
        assertFalse(UpdateUrlPolicy.isAllowedApkUrl("not a url"))
        assertFalse(UpdateUrlPolicy.isAllowedApkUrl(""))
        assertFalse(UpdateUrlPolicy.isAllowedApkUrl(null))
    }

    @Test
    fun releasePagePolicyAllowsOnlyOurGithubRepo() {
        assertTrue(UpdateUrlPolicy.isAllowedReleasePageUrl("https://github.com/madebymaybe/homestay-diary/releases/tag/v0.6.0"))
        assertFalse(UpdateUrlPolicy.isAllowedReleasePageUrl("https://www.github.com/madebymaybe/homestay-diary/releases/tag/v0.6.0"))
        assertTrue(UpdateUrlPolicy.isAllowedReleasePageUrl("https://github.com/madebymaybe/homestay-diary"))
        assertTrue(UpdateUrlPolicy.isAllowedReleasePageUrl("HTTPS://GITHUB.COM/madebymaybe/homestay-diary/releases?page=1"))

        assertFalse(UpdateUrlPolicy.isAllowedReleasePageUrl("http://github.com/madebymaybe/homestay-diary/releases/tag/v0.6.0"))
        assertFalse(UpdateUrlPolicy.isAllowedReleasePageUrl("https://github.com/other/repo/releases/tag/v0.6.0"))
        assertFalse(UpdateUrlPolicy.isAllowedReleasePageUrl("https://github.com/madebymaybe/homestay-diary-evil/releases"))
        assertFalse(UpdateUrlPolicy.isAllowedReleasePageUrl("https://github.com.evil.com/madebymaybe/homestay-diary/releases"))
        assertFalse(UpdateUrlPolicy.isAllowedReleasePageUrl("https://evilgithub.com/madebymaybe/homestay-diary/releases"))
        assertFalse(UpdateUrlPolicy.isAllowedReleasePageUrl("https://objects.githubusercontent.com/madebymaybe/homestay-diary"))
        assertFalse(UpdateUrlPolicy.isAllowedReleasePageUrl("not a url"))
        assertFalse(UpdateUrlPolicy.isAllowedReleasePageUrl(null))
    }

    @Test
    fun storedUpdatePredicateOnlyAcceptsVersionsNewerThanRunningApp() {
        assertTrue(UpdateChecker.isStoredUpdateNewer("0.6.0", "0.5.0"))
        assertTrue(UpdateChecker.isStoredUpdateNewer("v0.10.0", "0.9.0"))
        assertFalse(UpdateChecker.isStoredUpdateNewer("0.5.0", "0.5.0"))
        assertFalse(UpdateChecker.isStoredUpdateNewer("0.4.9", "0.5.0"))
        assertFalse(UpdateChecker.isStoredUpdateNewer("", "0.5.0"))
        assertFalse(UpdateChecker.isStoredUpdateNewer("   ", "0.5.0"))
        assertFalse(UpdateChecker.isStoredUpdateNewer(null, "0.5.0"))
    }

    @Test
    fun decideUpdateCheckMapsFetchResultAndPersistenceSideEffects() {
        val release = ReleaseInfo(
            tagName = "v0.6.0",
            version = "0.6.0",
            notes = "note",
            htmlUrl = "https://github.com/madebymaybe/homestay-diary/releases/tag/v0.6.0",
            apkUrl = "https://github.com/madebymaybe/homestay-diary/releases/download/v0.6.0/a.apk",
            apkName = "a.apk",
            apkSize = 10
        )

        val failed = UpdateChecker.decideUpdateCheck(UpdateFetchResult.Failed(), "0.5.0")
        assertTrue(failed.result is UpdateCheckResult.Error)
        assertFalse("Failed checks must not update lastCheckedAt", failed.updateLastCheckedAt)
        assertNull(failed.persistAvailable)
        assertFalse(failed.clearAvailable)

        val customFailure = UpdateChecker.decideUpdateCheck(UpdateFetchResult.Failed("offline"), "0.5.0")
        assertEquals("offline", (customFailure.result as UpdateCheckResult.Error).message)
        assertFalse(customFailure.updateLastCheckedAt)

        val newer = UpdateChecker.decideUpdateCheck(UpdateFetchResult.Ok(release), "0.5.0")
        assertTrue(newer.result is UpdateCheckResult.Available)
        assertTrue(newer.updateLastCheckedAt)
        assertEquals(AvailableUpdate("0.6.0", release.htmlUrl, release.apkUrl), newer.persistAvailable)
        assertFalse(newer.clearAvailable)

        val same = UpdateChecker.decideUpdateCheck(UpdateFetchResult.Ok(release.copy(version = "0.5.0")), "0.5.0")
        assertTrue(same.result is UpdateCheckResult.UpToDate)
        assertEquals("0.5.0", (same.result as UpdateCheckResult.UpToDate).version)
        assertTrue(same.updateLastCheckedAt)
        assertTrue(same.clearAvailable)
        assertNull(same.persistAvailable)

        val older = UpdateChecker.decideUpdateCheck(UpdateFetchResult.Ok(release.copy(version = "0.4.9")), "0.5.0")
        assertTrue(older.result is UpdateCheckResult.UpToDate)
        assertTrue(older.clearAvailable)
        assertTrue(older.updateLastCheckedAt)
    }

    @Test
    fun skipsDraftsPrereleasesAndMalformedJson() {
        val draft = """{"tag_name":"v1.0.0","draft":true,"assets":[]}"""
        val prerelease = """{"tag_name":"v1.0.0","prerelease":true,"assets":[]}"""
        val blankTag = """{"tag_name":"  ","assets":[]}"""
        assertNull(UpdateChecker.parseLatestRelease(draft))
        assertNull(UpdateChecker.parseLatestRelease(prerelease))
        assertNull(UpdateChecker.parseLatestRelease(blankTag))
        assertNull(UpdateChecker.parseLatestRelease("not json"))
        assertNull(UpdateChecker.parseLatestRelease(""))
        assertNull(UpdateChecker.parseLatestRelease("[]"))
        assertNull(UpdateChecker.parseLatestRelease("{}"))
        // Assets with missing URLs or malformed entries are skipped safely.
        val weird = """{"tag_name":"v0.8.0","assets":[{"name":"a.apk"},null,{"name":"b.apk","browser_download_url":""}]}"""
        val weirdInfo = UpdateChecker.parseLatestRelease(weird)
        assertEquals("0.8.0", weirdInfo?.version)
        assertNull(weirdInfo?.apkUrl)
    }
}
