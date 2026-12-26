package org.novrin.kids.update

import org.novrin.kids.policy.DevicePolicyGateway
import org.novrin.kids.policy.Protection
import org.novrin.kids.store.Settings
import org.novrin.kids.sync.Clock
import org.novrin.kids.sync.HttpClient
import org.novrin.kids.testing.FakeGateway
import org.novrin.kids.testing.FakeHttp
import org.novrin.kids.testing.MemoryStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.security.MessageDigest

class UpdaterTest {
    @TempDir
    lateinit var dir: File

    private val tag = "v0.1.2"
    private val apkName = "NovrinKids-Android-$tag.apk"
    private val apkUrl = "https://github.com/efunnuga-bamidele/novrin-kids/releases/download/$tag/$apkName"
    private val sumsUrl = "https://github.com/efunnuga-bamidele/novrin-kids/releases/download/$tag/SHA256SUMS-android.txt"
    private val apkBytes = "signed apk bytes".toByteArray()
    private val apkHash = MessageDigest.getInstance("SHA-256").digest(apkBytes).joinToString("") { "%02x".format(it) }

    private val http = FakeHttp()
    private val downloads = mutableListOf<String>()
    private var served = apkBytes
    private var studyServed = "signed study apk bytes".toByteArray()
    private val installed = mutableListOf<ByteArray>()
    private var deviceOwner = true
    private var unmetered = true
    private var installerAction: () -> Unit = {}
    private var downloaderAction: () -> Unit = {}
    private val log = mutableListOf<String>()

    private val studyName = "NovrinStudy-Android-$tag.apk"
    private val studyUrl = "https://github.com/efunnuga-bamidele/novrin-kids/releases/download/$tag/$studyName"
    private val studyBytes = "signed study apk bytes".toByteArray()
    private val studyHash = MessageDigest.getInstance("SHA-256").digest(studyBytes).joinToString("") { "%02x".format(it) }
    private val studyInstalled = mutableListOf<ByteArray>()
    /** Novrin Study's installed versionCode; null: not installed. v0.1.2 is versionCode 102. */
    private var studyVersionCode: Long? = 102L
    /** The installed Novrin Study is signed with Novrin Kids' own certificates. */
    private var studyNovrin = true
    private var studyInstallerAction: () -> Unit = {}

    private val installApps = Protection.INSTALL_APPS.restriction
    private val gateway = FakeGateway(isDeviceOwner = true)
    /** An enrolled phone past its setup mode, so every protection a parent left on is applied. */
    private val settings = Settings(MemoryStore()).apply { hotpSecret = ByteArray(20) }
    private var now = 1_700_000_000_000L
    private var activeSession = false
    private val restriction = InstallRestriction(gateway, settings, Clock { now }) { activeSession }

    private fun updater(version: String = "0.1.1", client: HttpClient = http) = Updater(
        http = client,
        downloader = { url, dest -> downloaderAction(); downloads += url; dest.writeBytes(if (url == studyUrl) studyServed else served) },
        installer = { apk -> installerAction(); installed += apk.readBytes() },
        installedVersionName = version,
        cacheDir = File(dir, "cache"),
        isDeviceOwner = { deviceOwner },
        networkAllowed = { unmetered },
        restriction = restriction,
        studyInstaller = { apk -> studyInstallerAction(); studyInstalled += apk.readBytes() },
        installedStudyVersionCode = { studyVersionCode },
        studySignedByNovrin = { studyNovrin },
        settings = settings,
    )

    private fun latest(tagName: String = tag, assets: List<Pair<String, String>> = listOf(apkName to apkUrl, "SHA256SUMS-android.txt" to sumsUrl)) {
        val list = assets.joinToString(",") { (n, u) -> """{"name":"$n","browser_download_url":"$u"}""" }
        http.on("GET", Updater.LATEST_URL, 200, """{"tag_name":"$tagName","assets":[$list]}""")
    }

    private fun sums(body: String) = http.on("GET", sumsUrl, 200, body)

    private fun cacheEmpty() = File(dir, "cache").listFiles().orEmpty().isEmpty()

    /** The protections a parent left on, as [org.novrin.kids.policy.PolicyManager.applyProtections] sets them. */
    private fun protectionsApplied() =
        gateway.uninstallBlockedFlag && gateway.restrictions == Protection.entries.filter { settings.isEnabled(it) }.map { it.restriction }.toSet()

    @BeforeEach
    fun setUp() {
        gateway.restrictions += installApps
        latest()
        sums("$apkHash  $apkName\n${"0".repeat(64)}  provisioning-$tag.json\n")
    }

    @Test
    fun `installs a newer release whose checksum matches, then deletes the download`() {
        assertEquals(Updater.Outcome.INSTALL_COMMITTED, updater().run { log += it })
        assertEquals(listOf(apkUrl), downloads)
        assertEquals(1, installed.size)
        assertTrue(installed[0].contentEquals(apkBytes))
        assertTrue(cacheEmpty())
        val latestRequest = http.requests.first()
        assertEquals("NovrinKids", latestRequest.headers["User-Agent"])
    }

    @Test
    fun `a checksum mismatch never installs and deletes the download`() {
        served = "tampered apk bytes".toByteArray()
        assertEquals(Updater.Outcome.CHECKSUM_MISMATCH, updater().run { log += it })
        assertEquals(listOf(apkUrl), downloads)
        assertTrue(installed.isEmpty())
        assertTrue(cacheEmpty())
    }

    @Test
    fun `no line for the APK in SHA256SUMS means no download`() {
        sums("$apkHash  NovrinParent-Android-$tag.apk\n")
        assertEquals(Updater.Outcome.NO_CHECKSUM, updater().run())
        assertTrue(downloads.isEmpty())
        assertTrue(installed.isEmpty())
    }

    @Test
    fun `equal, older and malformed releases download nothing`() {
        assertEquals(Updater.Outcome.UP_TO_DATE, updater("0.1.2").run())
        assertEquals(Updater.Outcome.UP_TO_DATE, updater("0.2.0").run())
        latest(tagName = "vfoo")
        assertEquals(Updater.Outcome.SKIPPED, updater().run())
        assertTrue(downloads.isEmpty())
        assertTrue(installed.isEmpty())
    }

    @Test
    fun `a release missing the APK asset is skipped`() {
        latest(assets = listOf("SHA256SUMS-android.txt" to sumsUrl))
        assertEquals(Updater.Outcome.SKIPPED, updater().run())
        assertTrue(downloads.isEmpty())
        assertTrue(installed.isEmpty())
    }

    @Test
    fun `not Device Owner does nothing at all`() {
        deviceOwner = false
        assertEquals(Updater.Outcome.NOT_DEVICE_OWNER, updater().run())
        assertTrue(http.requests.isEmpty())
        assertTrue(downloads.isEmpty())
    }

    @Test
    fun `never downloads on a metered network`() {
        unmetered = false
        assertEquals(Updater.Outcome.METERED, updater().run())
        assertTrue(http.requests.isEmpty())
        assertTrue(downloads.isEmpty())
    }

    @Test
    fun `network failures and missing releases install nothing`() {
        http.offline = true
        assertEquals(Updater.Outcome.OFFLINE, updater().run())
        http.offline = false
        http.on("GET", Updater.LATEST_URL, 404, """{"message":"Not Found"}""")
        assertEquals(Updater.Outcome.NO_RELEASE, updater().run())
        assertTrue(installed.isEmpty())
    }

    @Test
    fun `a failed install is reported and the download deleted`() {
        installerAction = { throw IOException("session refused") }
        assertEquals(Updater.Outcome.INSTALL_FAILED, updater().run())
        assertTrue(cacheEmpty())
    }

    @Test
    fun `a second update cannot start while one runs`() {
        var nested: Updater.Outcome? = null
        installerAction = { nested = updater().run() }
        assertEquals(Updater.Outcome.INSTALL_COMMITTED, updater().run())
        assertEquals(Updater.Outcome.BUSY, nested)
        // And the lock is released afterwards.
        installerAction = {}
        assertEquals(Updater.Outcome.INSTALL_COMMITTED, updater().run())
    }

    @Test
    fun `a suffixed latest release is never downloaded`() {
        latest(tagName = "v0.2.0-rc1", assets = listOf("NovrinKids-Android-v0.2.0-rc1.apk" to apkUrl, "SHA256SUMS-android.txt" to sumsUrl))
        assertEquals(Updater.Outcome.SKIPPED, updater().run())
        assertTrue(downloads.isEmpty())
        assertTrue(installed.isEmpty())
    }

    @Test
    fun `a leftover download from a killed run is deleted even when nothing is installed`() {
        val leftover = File(dir, "cache/${Updater.APK_FILE}")
        leftover.parentFile.mkdirs()
        leftover.writeBytes(apkBytes)
        assertEquals(Updater.Outcome.UP_TO_DATE, updater("0.1.2").run())
        assertFalse(leftover.exists())
    }

    @Test
    fun `losing Wi-Fi after the checksum fetch stops before the download`() {
        val dropsWifi = HttpClient { request -> http.send(request).also { if (request.url == sumsUrl) unmetered = false } }
        assertEquals(Updater.Outcome.METERED, updater(client = dropsWifi).run())
        assertEquals(listOf(Updater.LATEST_URL, sumsUrl), http.requests.map { it.url })
        assertTrue(downloads.isEmpty())
        assertTrue(installed.isEmpty())
    }

    @Test
    fun `the lift is recorded before the restriction is cleared, and the install runs with it cleared`() {
        val markerWhenCleared = mutableListOf<Long>()
        val recording = object : DevicePolicyGateway by gateway {
            override fun clearUserRestriction(restriction: String) {
                markerWhenCleared += settings.installRestrictionLiftedAt
                gateway.clearUserRestriction(restriction)
            }
        }
        InstallRestriction(recording, settings, Clock { now }) { false }.lift()
        // Both install restrictions: apps and, set by the parent's installs control, installs from files.
        assertEquals(listOf(now, now), markerWhenCleared)
        assertFalse(installApps in gateway.restrictions)

        gateway.restrictions += installApps
        settings.installRestrictionLiftedAt = 0L
        var stateAtInstall: Pair<Long, Boolean>? = null
        installerAction = { stateAtInstall = settings.installRestrictionLiftedAt to (installApps in gateway.restrictions) }
        assertEquals(Updater.Outcome.INSTALL_COMMITTED, updater().run())
        assertEquals(now to false, stateAtInstall)
        // Committed: the status receiver puts it back, so the record stays until then.
        assertEquals(now, settings.installRestrictionLiftedAt)
        assertFalse(installApps in gateway.restrictions)
    }

    @Test
    fun `putting the restriction back applies the protections from Settings and clears the record`() {
        restriction.lift()
        restriction.restore()
        assertTrue(installApps in gateway.restrictions)
        assertTrue(protectionsApplied())
        assertEquals(0L, settings.installRestrictionLiftedAt)

        // A parent who relaxed it during the install keeps it relaxed.
        restriction.lift()
        settings.setEnabled(Protection.INSTALL_APPS, false)
        restriction.restore()
        assertFalse(installApps in gateway.restrictions)
        assertTrue(protectionsApplied())
        assertEquals(0L, settings.installRestrictionLiftedAt)
    }

    @Test
    fun `a failed install puts the restriction back`() {
        installerAction = { throw IOException("session refused") }
        assertEquals(Updater.Outcome.INSTALL_FAILED, updater().run())
        assertTrue(installApps in gateway.restrictions)
        assertTrue(protectionsApplied())
        assertEquals(0L, settings.installRestrictionLiftedAt)
    }

    @Test
    fun `an install abandoned without a session is put back on the next run`() {
        // The process died between lift and commit: no status broadcast, no session.
        restriction.lift()
        latest(tagName = "v0.1.1")
        assertEquals(Updater.Outcome.UP_TO_DATE, updater().run { log += it })
        assertTrue(installApps in gateway.restrictions)
        assertTrue(protectionsApplied())
        assertEquals(0L, settings.installRestrictionLiftedAt)
    }

    @Test
    fun `a lift older than the limit is put back even with a session left over`() {
        activeSession = true
        restriction.lift()
        now += InstallRestriction.STALE_MILLIS - 1
        assertFalse(restriction.recoverIfAbandoned())
        assertFalse(installApps in gateway.restrictions)
        now += 1
        assertTrue(Updater.recoverAbandonedInstall(restriction))
        assertTrue(protectionsApplied())
        assertEquals(0L, settings.installRestrictionLiftedAt)
        // Nothing recorded: nothing to do.
        gateway.restrictions.clear()
        assertFalse(restriction.recoverIfAbandoned())
        assertTrue(gateway.restrictions.isEmpty())
    }

    @Test
    fun `the sync worker's check waits while an update runs in this process`() {
        var fromSync: Boolean? = null
        installerAction = { fromSync = Updater.recoverAbandonedInstall(restriction) }
        assertEquals(Updater.Outcome.INSTALL_COMMITTED, updater().run())
        assertEquals(false, fromSync)
        assertFalse(installApps in gateway.restrictions)
    }

    @Test
    fun `a second run while an install is in progress is busy and lifts nothing`() {
        installerAction = { activeSession = true }
        assertEquals(Updater.Outcome.INSTALL_COMMITTED, updater().run())
        val requests = http.requests.size
        // The status broadcast has not come yet. Set the restriction again so that a second lift would show.
        gateway.restrictions += installApps
        now += 60_000
        assertEquals(Updater.Outcome.BUSY, updater().run())
        assertEquals(requests, http.requests.size)
        assertEquals(1, downloads.size)
        assertTrue(installApps in gateway.restrictions)
    }

    @Test
    fun `setup mode's re-apply waits while an update runs in this process, before its lift too`() {
        var fromSetupMode: Boolean? = null
        downloaderAction = { fromSetupMode = Updater.unlessUpdating { restriction.reapplyUnlessInstalling() } }
        // Cleared by hand: a re-apply would set it again.
        gateway.restrictions -= installApps
        assertEquals(Updater.Outcome.INSTALL_COMMITTED, updater().run())
        assertEquals(false, fromSetupMode)
        assertFalse(gateway.uninstallBlockedFlag)
        assertFalse(installApps in gateway.restrictions)
        // And the lock is released afterwards.
        assertTrue(Updater.unlessUpdating { true })
    }

    @Test
    fun `a fresh lift with no session yet is an install in progress, so setup mode's re-apply leaves it lifted`() {
        restriction.lift()
        assertTrue(restriction.installInProgress())
        assertFalse(Updater.unlessUpdating { restriction.reapplyUnlessInstalling() })
        assertFalse(installApps in gateway.restrictions)
        assertFalse(gateway.uninstallBlockedFlag)

        // Once the lift is stale it re-applies everything, the install restriction included.
        now += InstallRestriction.STALE_MILLIS
        assertFalse(restriction.installInProgress())
        assertTrue(Updater.unlessUpdating { restriction.reapplyUnlessInstalling() })
        assertTrue(protectionsApplied())
        assertTrue(installApps in gateway.restrictions)
    }

    /** v0.1.2 published with Novrin Study; Novrin Kids 0.1.2 is installed, so only Study can be due. */
    private fun latestWithStudy() {
        latest(assets = listOf(apkName to apkUrl, studyName to studyUrl, "SHA256SUMS-android.txt" to sumsUrl))
        sums("$apkHash  $apkName\n$studyHash  $studyName\n")
    }

    @Test
    fun `Novrin Study missing is downloaded, verified and installed with the install restriction lifted`() {
        latestWithStudy()
        studyVersionCode = null
        val result = updater("0.1.2").run { log += it }
        assertEquals(Updater.Outcome.UP_TO_DATE, result)
        assertEquals(listOf(studyUrl), downloads)
        assertEquals(1, studyInstalled.size)
        assertTrue(studyInstalled[0].contentEquals(studyBytes))
        assertTrue(installed.isEmpty())
        assertFalse(installApps in gateway.restrictions)
        assertEquals(now, settings.installRestrictionLiftedAt)
        assertTrue(cacheEmpty())
        assertTrue("Novrin Study: INSTALL_COMMITTED" in log)

        // An older Study is updated the same way.
        studyInstalled.clear()
        settings.installRestrictionLiftedAt = 0L
        studyVersionCode = 101L
        assertEquals(Updater.Outcome.UP_TO_DATE, updater("0.1.2").run())
        assertEquals(1, studyInstalled.size)
    }

    @Test
    fun `Novrin Study at the release's versionCode or later downloads nothing`() {
        latestWithStudy()
        studyVersionCode = 102L
        assertEquals(Updater.Outcome.UP_TO_DATE, updater("0.1.2").run())
        studyVersionCode = 103L
        assertEquals(Updater.Outcome.UP_TO_DATE, updater("0.1.2").run())
        assertTrue(downloads.isEmpty())
        assertTrue(studyInstalled.isEmpty())
        assertEquals(listOf(Updater.LATEST_URL, Updater.LATEST_URL), http.requests.map { it.url })
    }

    @Test
    fun `a Novrin Study checksum mismatch never installs it`() {
        latestWithStudy()
        studyVersionCode = null
        studyServed = "tampered study bytes".toByteArray()
        assertEquals(Updater.Outcome.UP_TO_DATE, updater("0.1.2").run { log += it })
        assertEquals(listOf(studyUrl), downloads)
        assertTrue(studyInstalled.isEmpty())
        assertTrue(installApps in gateway.restrictions)
        assertEquals(0L, settings.installRestrictionLiftedAt)
        assertTrue(cacheEmpty())
        assertTrue("Novrin Study: CHECKSUM_MISMATCH" in log)
    }

    @Test
    fun `a release without a Novrin Study APK installs nothing for it`() {
        studyVersionCode = null
        assertEquals(Updater.Outcome.UP_TO_DATE, updater("0.1.2").run())
        assertTrue(downloads.isEmpty())
        assertTrue(studyInstalled.isEmpty())
        assertEquals(listOf(Updater.LATEST_URL), http.requests.map { it.url })
    }

    @Test
    fun `a pending Novrin Kids update defers Novrin Study to the next run`() {
        latestWithStudy()
        studyVersionCode = null
        assertEquals(Updater.Outcome.INSTALL_COMMITTED, updater("0.1.1").run())
        assertEquals(listOf(apkUrl), downloads)
        assertEquals(1, installed.size)
        assertTrue(studyInstalled.isEmpty())

        // A failed Kids update defers it too.
        downloads.clear()
        settings.installRestrictionLiftedAt = 0L
        served = "tampered apk bytes".toByteArray()
        assertEquals(Updater.Outcome.CHECKSUM_MISMATCH, updater("0.1.1").run())
        assertEquals(listOf(apkUrl), downloads)
        assertTrue(studyInstalled.isEmpty())
    }

    @Test
    fun `never fetches Novrin Study on a metered network`() {
        latestWithStudy()
        studyVersionCode = null
        unmetered = false
        assertEquals(Updater.Outcome.METERED, updater("0.1.2").run())
        assertTrue(http.requests.isEmpty())
        assertTrue(downloads.isEmpty())
        assertTrue(studyInstalled.isEmpty())
    }

    @Test
    fun `a Novrin Study not signed by Novrin is never downloaded nor the restriction lifted for it`() {
        latestWithStudy()
        studyVersionCode = 101L
        studyNovrin = false
        assertEquals(Updater.Outcome.UP_TO_DATE, updater("0.1.2").run { log += it })
        assertTrue(downloads.isEmpty())
        assertTrue(studyInstalled.isEmpty())
        assertTrue(installApps in gateway.restrictions)
        assertEquals(0L, settings.installRestrictionLiftedAt)
        assertEquals(listOf(Updater.LATEST_URL), http.requests.map { it.url })
        assertTrue("Novrin Study: installed Novrin Study is not signed by Novrin - not replacing it" in log)
        assertTrue("Novrin Study: SKIPPED" in log)
    }

    @Test
    fun `a Novrin Study versionCode that failed to install twice is skipped until the release changes`() {
        latestWithStudy()
        studyVersionCode = 101L
        // A session the installer refuses at once.
        studyInstallerAction = { throw IOException("session refused") }
        assertEquals(Updater.Outcome.UP_TO_DATE, updater("0.1.2").run { log += it })
        assertTrue("Novrin Study: INSTALL_FAILED" in log)
        assertEquals(StudyInstallFailures(102L, 1), settings.studyInstallFailures)

        // Committed, but refused in the status broadcast (INSTALL_FAILED_UPDATE_INCOMPATIBLE): still 101 next run.
        studyInstallerAction = {}
        settings.installRestrictionLiftedAt = 0L
        assertEquals(Updater.Outcome.UP_TO_DATE, updater("0.1.2").run())
        assertEquals(1, studyInstalled.size)
        assertEquals(StudyInstallFailures(102L, 2), settings.studyInstallFailures)

        // Third run: no download, no lift. The status broadcast put the restriction back.
        restriction.restore()
        downloads.clear()
        log.clear()
        assertEquals(Updater.Outcome.UP_TO_DATE, updater("0.1.2").run { log += it })
        assertTrue(downloads.isEmpty())
        assertEquals(1, studyInstalled.size)
        assertTrue(installApps in gateway.restrictions)
        assertEquals(0L, settings.installRestrictionLiftedAt)
        assertTrue("Novrin Study: versionCode 102 failed to install 2 times; waiting for a new release" in log)

        // A release with a new Study versionCode is installed again.
        val study3 = "NovrinStudy-Android-v0.1.3.apk"
        latest(tagName = "v0.1.3", assets = listOf(study3 to "https://example.invalid/$study3", "SHA256SUMS-android.txt" to sumsUrl))
        sums("$apkHash  $study3\n")
        assertEquals(Updater.Outcome.UP_TO_DATE, updater("0.1.3").run())
        assertEquals(listOf("https://example.invalid/$study3"), downloads)
        assertEquals(2, studyInstalled.size)
        assertEquals(StudyInstallFailures(103L, 1), settings.studyInstallFailures)

        // Seen installed: the record is cleared.
        settings.installRestrictionLiftedAt = 0L
        studyVersionCode = 103L
        assertEquals(Updater.Outcome.UP_TO_DATE, updater("0.1.3").run())
        assertEquals(null, settings.studyInstallFailures)
        assertEquals(2, studyInstalled.size)
    }

    @Test
    fun `decideStudy for Novrin Study skips a foreign signer and a versionCode that failed twice`() {
        val release = Release(tag, mapOf(studyName to studyUrl, SUMS_ASSET to sumsUrl))
        assertEquals(StudyDecision.NotNovrin(102L), decideStudy(101L, release, signedByNovrin = false))
        assertEquals(StudyDecision.NotNovrin(102L), decideStudy(102L, release, signedByNovrin = false))
        // Not installed: there are no signers to compare.
        assertTrue(decideStudy(null, release, signedByNovrin = false) is StudyDecision.Install)
        assertTrue(decideStudy(101L, release, failures = StudyInstallFailures(102L, 1)) is StudyDecision.Install)
        assertTrue(decideStudy(101L, release, failures = StudyInstallFailures(102L, 2)) is StudyDecision.Skip)
        assertTrue(decideStudy(null, release, failures = StudyInstallFailures(102L, 2)) is StudyDecision.Skip)
        // A record of another versionCode does not hold the release's back.
        assertTrue(decideStudy(101L, release, failures = StudyInstallFailures(101L, 2)) is StudyDecision.Install)
        assertEquals(StudyDecision.UpToDate, decideStudy(102L, release, failures = StudyInstallFailures(102L, 2)))
        assertEquals(StudyInstallFailures(102L, 1), StudyInstallFailures.next(null, 102L))
        assertEquals(StudyInstallFailures(102L, 2), StudyInstallFailures.next(StudyInstallFailures(102L, 1), 102L))
        assertEquals(StudyInstallFailures(103L, 1), StudyInstallFailures.next(StudyInstallFailures(102L, 2), 103L))
    }

    @Test
    fun `Novrin Study versionCode follows the release workflow's scheme`() {
        assertEquals(102L, versionCode(Version(0, 1, 2)))
        assertEquals(10203L, versionCode(Version(1, 2, 3)))
        assertEquals(null, versionCode(Version(1, 100, 0)))
        assertEquals(null, versionCode(Version(0, 0, 0)))
        val release = Release("v0.1.2-rc1", mapOf(studyName to studyUrl, SUMS_ASSET to sumsUrl))
        assertTrue(decideStudy(null, release) is StudyDecision.Skip)
    }
}
