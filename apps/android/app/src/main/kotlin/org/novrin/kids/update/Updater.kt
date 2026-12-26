package org.novrin.kids.update

import org.novrin.kids.store.Settings
import org.novrin.kids.sync.HttpClient
import org.novrin.kids.sync.HttpRequest
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Streams [url] into [dest]. Throws [IOException] on a network failure or a non-2xx response. */
fun interface Downloader {
    @Throws(IOException::class)
    fun download(url: String, dest: File)
}

/**
 * Hands a verified APK to the system installer. Returns when the install session is committed; on failure abandons
 * the session and throws. The caller has lifted the install restriction ([InstallRestriction]).
 */
fun interface ApkInstaller {
    @Throws(IOException::class)
    fun install(apk: File)
}

/**
 * One self-update check: latest GitHub release, compare, download, verify SHA-256, install.
 * Only a Device Owner installs without the child seeing a prompt, so anything else does nothing.
 * Android itself refuses an APK signed with another key or with a lower versionCode.
 *
 * When Novrin Kids needs no update from the release, the same check then ensures Novrin Study
 * (docs/ADR/0001-novrin-study-separate-app.md, decision 2): installed and at the release's versionCode, verified against
 * the same SHA256SUMS. Never in a run that updates Novrin Kids (Kids first; Study on the next run), and a Study failure is
 * only logged: [run] reports Novrin Kids' outcome. Once installed, policy.NovrinStudyTrust decides its protection; the
 * install status receiver re-applies the protections, which runs that check. A Study not signed by Novrin is never
 * replaced, and a Study versionCode tried [StudyInstallFailures.MAX] times without being installed is skipped until the
 * release's versionCode changes: no daily download, and no daily lift of the install restriction.
 */
class Updater(
    private val http: HttpClient,
    private val downloader: Downloader,
    private val installer: ApkInstaller,
    private val installedVersionName: String,
    private val cacheDir: File,
    private val isDeviceOwner: () -> Boolean,
    /** Whether this run may use the network now (UpdateCheck.kt networkAllowed): never mobile data. */
    private val networkAllowed: () -> Boolean,
    private val restriction: InstallRestriction,
    /** Installs Novrin Study's APK (its own package name on the session). */
    private val studyInstaller: ApkInstaller,
    /** Novrin Study's installed versionCode, or null when it is not installed. */
    private val installedStudyVersionCode: () -> Long?,
    /** Whether the installed Novrin Study is signed with Novrin Kids' own certificates (policy.NovrinStudyTrust). */
    private val studySignedByNovrin: () -> Boolean,
    /** Holds [Settings.studyInstallFailures]. */
    private val settings: Settings,
) {
    enum class Outcome { NOT_DEVICE_OWNER, METERED, BUSY, OFFLINE, NO_RELEASE, UP_TO_DATE, SKIPPED, NO_CHECKSUM, CHECKSUM_MISMATCH, INSTALL_FAILED, INSTALL_COMMITTED }

    fun run(log: (String) -> Unit = {}): Outcome {
        if (!isDeviceOwner()) return Outcome.NOT_DEVICE_OWNER
        if (!tryLock()) return Outcome.BUSY
        try {
            if (restriction.recoverIfAbandoned()) log("put back the install restriction of an abandoned install")
            // The lock ends at commit, but the install and its status broadcast come later: one install at a time.
            if (restriction.installInProgress()) return Outcome.BUSY
            return check(log)
        } finally {
            unlock()
        }
    }

    private fun check(log: (String) -> Unit): Outcome {
        // A run killed mid-download leaves its file behind.
        val apk = File(cacheDir, APK_FILE)
        apk.delete()
        File(cacheDir, STUDY_APK_FILE).delete()
        // Never on mobile data: WorkManager's UNMETERED constraint can be met when the job starts and lost later.
        if (!networkAllowed()) return Outcome.METERED
        val response = try {
            http.send(HttpRequest("GET", LATEST_URL, HEADERS))
        } catch (e: IOException) {
            log("release check failed: $e")
            return Outcome.OFFLINE
        }
        if (response.code != 200) {
            log("release check: HTTP ${response.code}")
            return Outcome.NO_RELEASE
        }
        val release = parseRelease(response.body) ?: return Outcome.NO_RELEASE
        val update = when (val d = decide(installedVersionName, release)) {
            Decision.UpToDate -> {
                ensureStudy(release, log)
                return Outcome.UP_TO_DATE
            }
            is Decision.Skip -> { log(d.reason); return Outcome.SKIPPED }
            is Decision.Update -> d
        }
        val outcome = verifiedInstall(update.apkName, update.apkUrl, update.sumsUrl, apk, installer, log)
        if (outcome == Outcome.INSTALL_COMMITTED) log("installing ${update.tag} over $installedVersionName")
        return outcome
    }

    /** Novrin Study from [release], when missing or older. Logs its outcome; never throws. */
    private fun ensureStudy(release: Release, log: (String) -> Unit) {
        val outcome = try {
            val installed = installedStudyVersionCode()
            val failures = settings.studyInstallFailures
            when (val d = decideStudy(installed, release, installed == null || studySignedByNovrin(), failures)) {
                StudyDecision.UpToDate -> {
                    if (failures != null) settings.studyInstallFailures = null
                    Outcome.UP_TO_DATE
                }
                is StudyDecision.NotNovrin -> { log("Novrin Study: installed Novrin Study is not signed by Novrin - not replacing it"); Outcome.SKIPPED }
                is StudyDecision.Skip -> { log("Novrin Study: ${d.reason}"); Outcome.SKIPPED }
                is StudyDecision.Install -> verifiedInstall(d.apkName, d.apkUrl, d.sumsUrl, File(cacheDir, STUDY_APK_FILE), studyInstaller) {
                    log("Novrin Study: $it")
                }.also {
                    // The restriction was lifted for it. Counted until a later run sees it installed (UpToDate clears it):
                    // a committed install can still fail in the status broadcast (e.g. INSTALL_FAILED_UPDATE_INCOMPATIBLE).
                    if (it == Outcome.INSTALL_COMMITTED || it == Outcome.INSTALL_FAILED) {
                        settings.studyInstallFailures = StudyInstallFailures.next(failures, d.versionCode)
                    }
                    if (it == Outcome.INSTALL_COMMITTED) log("Novrin Study: installing versionCode ${d.versionCode}")
                }
            }
        } catch (e: RuntimeException) {
            log("Novrin Study: check failed: $e")
            return
        }
        log("Novrin Study: $outcome")
    }

    /**
     * Fetches the checksum of [apkName] from [sumsUrl], downloads [apkUrl] into [apk], verifies its SHA-256 and installs it
     * with the install restriction lifted. Deletes the download in every case.
     */
    private fun verifiedInstall(apkName: String, apkUrl: String, sumsUrl: String, apk: File, installer: ApkInstaller, log: (String) -> Unit): Outcome {
        val sums = try {
            http.send(HttpRequest("GET", sumsUrl, mapOf("User-Agent" to USER_AGENT)))
        } catch (e: IOException) {
            log("checksum download failed: $e")
            return Outcome.OFFLINE
        }
        val expected = sums.takeIf { it.code == 200 }?.let { sha256For(it.body, apkName) } ?: return Outcome.NO_CHECKSUM

        if (!networkAllowed()) return Outcome.METERED
        cacheDir.mkdirs()
        try {
            try {
                downloader.download(apkUrl, apk)
            } catch (e: IOException) {
                log("download failed: $e")
                return Outcome.OFFLINE
            }
            val actual = sha256Hex(apk)
            if (actual != expected) {
                log("checksum mismatch for $apkName: got $actual, expected $expected")
                return Outcome.CHECKSUM_MISMATCH
            }
            restriction.lift()
            try {
                installer.install(apk)
            } catch (e: IOException) {
                restriction.restore()
                log("install failed: $e")
                return Outcome.INSTALL_FAILED
            }
            return Outcome.INSTALL_COMMITTED
        } finally {
            // The committed session holds its own copy.
            apk.delete()
        }
    }

    companion object {
        const val LATEST_URL = "https://api.github.com/repos/efunnuga-bamidele/novrin-kids/releases/latest"
        const val USER_AGENT = "NovrinKids"
        const val APK_FILE = "update.apk"
        const val STUDY_APK_FILE = "study.apk"
        private val HEADERS = mapOf("User-Agent" to USER_AGENT, "Accept" to "application/vnd.github+json")

        /** One update at a time per process: the daily job and the after-boot job can start together. Guards the two below. */
        private val lock = Any()
        private var running = false

        /** A block that found the lock held ([nowOrAfterUpdate]): handed the lock as soon as it is let go. */
        private var deferred: (() -> Unit)? = null

        private fun tryLock(): Boolean = synchronized(lock) {
            if (running) false else { running = true; true }
        }

        /** Lets go of the lock, handing it first to a deferred block, which runs here. */
        private fun unlock() {
            while (true) {
                val next = synchronized(lock) { deferred.also { deferred = null; if (it == null) running = false } } ?: return
                try { next() } catch (e: RuntimeException) { /* the block reports its own failures */ }
            }
        }

        /**
         * [InstallRestriction.recoverIfAbandoned] for other workers (sync). Skipped while an update runs in this
         * process: between its lift and its session's creation no session is active yet.
         */
        fun recoverAbandonedInstall(restriction: InstallRestriction): Boolean = unlessUpdating { restriction.recoverIfAbandoned() }

        /**
         * Runs [block] holding the update lock, so no update starts meanwhile; returns false without running it while an
         * update runs in this process. For other workers that touch the install restriction.
         */
        fun unlessUpdating(block: () -> Boolean): Boolean {
            if (!tryLock()) return false
            try {
                return block()
            } finally {
                unlock()
            }
        }

        /**
         * Runs [block] holding the update lock: now if it is free, else once right after the holder lets go (on its
         * thread). Only the latest deferred block is kept. Returns true when it ran now.
         */
        fun nowOrAfterUpdate(block: () -> Unit): Boolean {
            synchronized(lock) {
                if (running) {
                    deferred = block
                    return false
                }
                running = true
            }
            try {
                block()
            } finally {
                unlock()
            }
            return true
        }

        fun sha256Hex(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
