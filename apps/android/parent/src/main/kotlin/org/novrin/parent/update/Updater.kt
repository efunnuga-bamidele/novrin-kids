package org.novrin.parent.update

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import org.novrin.parent.BuildConfig
import org.novrin.parent.R
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * In-app update from this repository's GitHub releases. On launch, at most once a day and only on an unmetered
 * network (or now, from "Check for updates", on any Wi-Fi), asks GitHub for the latest release; if it is newer and has the Novrin Parent APK, offers it. On yes,
 * downloads the APK, checks it against SHA256SUMS-android.txt and hands it to Android's package installer, which
 * asks the user to confirm and only accepts an APK signed with this app's key.
 */
class Updater(private val activity: Activity) {
    private companion object {
        const val TAG = "NovrinParentUpdate"
        const val LATEST_RELEASE_URL = "https://api.github.com/repos/efunnuga-bamidele/novrin-kids/releases/latest"
        const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000
        const val PREFS = "updater"
        const val KEY_LAST_CHECK = "last_check_millis"
        const val MAX_TEXT_BYTES = 1 shl 20
    }

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()

    /** Accepted, waiting for the user to allow "Install unknown apps" in Settings. */
    private var waitingForPermission: AvailableUpdate? = null
    private var downloading = false

    fun checkOnLaunch() = check(manual = false)

    /**
     * One update check; offers a newer release. [manual]: "Check for updates" on the More page, which skips the daily
     * limit and also runs on a Wi-Fi flagged metered ([networkAllowed]). [onResult] runs on the UI thread.
     */
    fun check(manual: Boolean, onResult: (CheckResult) -> Unit = {}) {
        if (!BuildConfig.SELF_UPDATE) return onResult(CheckResult.DISABLED)
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!checkDue(manual, prefs.getLong(KEY_LAST_CHECK, 0), now, CHECK_INTERVAL_MS)) return onResult(CheckResult.NOT_DUE)
        if (!networkOk(manual)) return onResult(CheckResult.NO_WIFI)
        prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
        executor.execute {
            val (update, result) = try {
                findUpdate(fetchText(LATEST_RELEASE_URL), BuildConfig.VERSION_NAME)
                    .let { it to if (it != null) CheckResult.FOUND else CheckResult.LATEST }
            } catch (e: Exception) {
                Log.i(TAG, "Update check failed", e)
                null to CheckResult.UNREACHABLE
            }
            onUi {
                if (update != null) offer(update)
                onResult(result)
            }
        }
    }

    /** Called from the activity's onResume: continues an accepted update once installing apps is allowed. */
    fun onResume() {
        val update = waitingForPermission ?: return
        waitingForPermission = null
        if (activity.packageManager.canRequestPackageInstalls()) {
            download(update)
        } else {
            toast(R.string.update_needs_permission)
        }
    }

    fun cancel() {
        executor.shutdownNow()
    }

    private fun offer(update: AvailableUpdate) {
        AlertDialog.Builder(activity)
            .setTitle(R.string.update_title)
            .setMessage(activity.getString(R.string.update_message, update.tag.removePrefix("v"), BuildConfig.VERSION_NAME))
            .setPositiveButton(R.string.update_install) { _, _ -> accept(update) }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }

    private fun accept(update: AvailableUpdate) {
        if (activity.packageManager.canRequestPackageInstalls()) {
            download(update)
            return
        }
        waitingForPermission = update
        toast(R.string.update_allow_install)
        try {
            activity.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")),
            )
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No settings screen for unknown app sources", e)
            waitingForPermission = null
            toast(R.string.update_needs_permission)
        }
    }

    private fun download(update: AvailableUpdate) {
        if (downloading) return
        // The parent may tap Update long after the check, by then on mobile data: downloads never use it.
        if (!networkOk(manual = true)) { toast(R.string.update_needs_wifi); return }
        downloading = true
        toast(R.string.update_downloading)
        executor.execute {
            try {
                val dir = File(activity.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
                val sums = fetchText(update.sumsUrl)
                val apk = File(dir, update.apkName)
                open(update.apkUrl).use { input -> apk.outputStream().use { input.copyTo(it) } }
                if (!verifyChecksum(apk, update.apkName, sums)) {
                    apk.delete()
                    Log.w(TAG, "Checksum mismatch for ${update.apkName}")
                    onUi { toast(R.string.update_checksum_failed) }
                    return@execute
                }
                install(apk)
            } catch (e: Exception) {
                Log.w(TAG, "Update download or install failed", e)
                onUi { toast(R.string.update_failed) }
            } finally {
                onUi { downloading = false }
            }
        }
    }

    /** Commits [apk] to a PackageInstaller session; [InstallResultReceiver] shows Android's confirmation. */
    private fun install(apk: File) {
        val installer = activity.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(activity.packageName)
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val result = PendingIntent.getBroadcast(
                    activity, sessionId, Intent(activity, InstallResultReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or mutable,
                )
                session.commit(result.intentSender)
            }
        } catch (e: Exception) {
            installer.abandonSession(sessionId)
            throw e
        }
    }

    private fun networkOk(manual: Boolean): Boolean {
        val cm = activity.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return networkAllowed(
            manual = manual,
            internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
            cellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
            unmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
        )
    }

    private fun fetchText(url: String): String = open(url).use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_TEXT_BYTES) throw IOException("$url is larger than $MAX_TEXT_BYTES bytes")
        }
        out.toString(Charsets.UTF_8.name())
    }

    /** GET [url] (following GitHub's redirect to its download host); the caller closes the stream. */
    private fun open(url: String): InputStream {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        conn.setRequestProperty("Accept", if (url == LATEST_RELEASE_URL) "application/vnd.github+json" else "*/*")
        conn.setRequestProperty("User-Agent", "NovrinParent/${BuildConfig.VERSION_NAME}")
        val code = conn.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            conn.disconnect()
            throw IOException("HTTP $code for $url")
        }
        return conn.inputStream
    }

    private fun onUi(block: () -> Unit) {
        activity.runOnUiThread { if (!activity.isFinishing && !activity.isDestroyed) block() }
    }

    private fun toast(message: Int) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }
}
