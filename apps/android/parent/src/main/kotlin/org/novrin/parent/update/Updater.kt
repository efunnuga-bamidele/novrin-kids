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
import java.net.UnknownHostException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-app update from this repository's GitHub releases, on any network (Wi-Fi or mobile data). Each time the app
 * opens or comes back to the front it asks GitHub for the latest release, at most once every 10 minutes
 * ([AUTO_CHECK_INTERVAL_MS]); Settings' "Check for updates" asks at once ([checkNow]). If the release is newer and has
 * the Novrin Parent APK, offers it. On yes, downloads the APK, checks it against SHA256SUMS-android.txt and hands it
 * to Android's package installer, which asks the user to confirm and only accepts an APK signed with this app's key.
 */
class Updater(private val activity: Activity) {
    private companion object {
        const val TAG = "NovrinParentUpdate"
        const val LATEST_RELEASE_URL = "https://api.github.com/repos/efunnuga-bamidele/novrin-kids/releases/latest"
        const val PREFS = "updater"
        const val KEY_LAST_CHECK = "last_check_millis"
        const val MAX_TEXT_BYTES = 1 shl 20
    }

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()

    private val _check = MutableStateFlow<UpdateCheck>(if (BuildConfig.SELF_UPDATE) UpdateCheck.Idle else UpdateCheck.Off)

    /** Where the last check started from Settings ([checkNow]) has got to. */
    val check: StateFlow<UpdateCheck> = _check.asStateFlow()

    /** Accepted, waiting for the user to allow "Install unknown apps" in Settings. */
    private var waitingForPermission: AvailableUpdate? = null
    private var downloading = false
    private var checking = false
    private var offering = false

    /**
     * Called from the activity's onResume, so on launch and whenever the app comes back to the front. Continues an
     * accepted update once installing apps is allowed; otherwise checks for an update if one is due.
     */
    fun onResume() {
        val update = waitingForPermission
        if (update == null) {
            checkIfDue()
            return
        }
        waitingForPermission = null
        if (activity.packageManager.canRequestPackageInstalls()) {
            download(update)
        } else {
            toast(R.string.update_needs_permission)
        }
    }

    /** Settings' "Check for updates": checks now, however recently it last did, and reports the outcome in [check]. */
    fun checkNow() {
        if (!BuildConfig.SELF_UPDATE) {
            _check.value = UpdateCheck.Off
            return
        }
        if (_check.value == UpdateCheck.Checking) return
        if (!hasInternet()) {
            _check.value = UpdateCheck.NoInternet
            return
        }
        _check.value = UpdateCheck.Checking
        startCheck(fromSettings = true)
    }

    private fun checkIfDue() {
        if (!BuildConfig.SELF_UPDATE || checking || offering || downloading || !hasInternet()) return
        val last = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST_CHECK, 0)
        if (!autoCheckDue(System.currentTimeMillis(), last)) return
        startCheck(fromSettings = false)
    }

    private fun startCheck(fromSettings: Boolean) {
        checking = true
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
        executor.execute {
            val result = runCatching { findUpdate(fetchText(LATEST_RELEASE_URL), BuildConfig.VERSION_NAME) }
            result.exceptionOrNull()?.let { Log.i(TAG, "Update check failed", it) }
            onUi {
                checking = false
                val update = result.getOrNull()
                if (fromSettings) {
                    _check.value = when {
                        result.exceptionOrNull() is UnknownHostException -> UpdateCheck.NoInternet
                        result.isFailure -> UpdateCheck.Failed
                        update != null -> UpdateCheck.Available(update.tag)
                        else -> UpdateCheck.UpToDate
                    }
                }
                if (update != null) offer(update)
            }
        }
    }

    fun cancel() {
        executor.shutdownNow()
    }

    private fun offer(update: AvailableUpdate) {
        if (offering || downloading) return
        offering = true
        AlertDialog.Builder(activity)
            .setTitle(R.string.update_title)
            .setMessage(activity.getString(R.string.update_message, update.tag.removePrefix("v"), BuildConfig.VERSION_NAME))
            .setPositiveButton(R.string.update_install) { _, _ -> accept(update) }
            .setNegativeButton(R.string.update_later, null)
            .setOnDismissListener { offering = false }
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

    private fun hasInternet(): Boolean {
        val cm = activity.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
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
