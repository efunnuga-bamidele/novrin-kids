package org.novrin.kids.update

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.novrin.kids.BuildConfig
import org.novrin.kids.policy.AndroidDevicePolicyGateway
import org.novrin.kids.policy.NovrinStudyTrust
import org.novrin.kids.store.KeystoreStore
import org.novrin.kids.store.Settings
import org.novrin.kids.sync.UrlConnectionHttp
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Self-update (docs/ANDROID_PROVISIONING.md, "Automatic updates"): an hourly job, one check after boot or enrolment
 * and one on each pull-down "check now", on any network (Wi-Fi or mobile data). See [Updater].
 */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            // The phone's default network, whichever it is, as for sync.
            val outcome = check(applicationContext)
            Log.i(TAG, "update check: $outcome")
        } catch (e: RuntimeException) {
            Log.w(TAG, "update check failed", e)
        }
        // The hourly job is the retry.
        Result.success()
    }

    companion object {
        private const val TAG = "NovrinUpdate"
        /** The periodic job. Its stored name is kept from the daily Wi-Fi job, so UPDATE moves those phones to hourly. */
        private const val PERIODIC = "novrin-update-daily"
        private const val CHECK = "novrin-update-check"
        /** The old one-off check, which waited for Wi-Fi. Cancelled so it does not linger; [CHECK] replaces it. */
        private const val WIFI_NOW = "novrin-update-now"

        private val anyNetwork = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /**
         * One update check now, on the phone's default network (Wi-Fi or mobile data): the job's run and "Check for
         * updates" on the status screen both come here. Blocking: call off the main thread.
         */
        fun check(app: Context): Updater.Outcome {
            val settings = Settings(KeystoreStore(app))
            return Updater(
                http = UrlConnectionHttp(),
                downloader = UrlConnectionDownloader(),
                installer = PackageInstallerApkInstaller(app),
                installedVersionName = BuildConfig.VERSION_NAME,
                cacheDir = File(app.noBackupFilesDir, "cache"),
                isDeviceOwner = { AndroidDevicePolicyGateway(app).isDeviceOwner },
                restriction = deviceInstallRestriction(app, settings),
                studyInstaller = PackageInstallerApkInstaller(app, NovrinStudyTrust.PACKAGE),
                installedStudyVersionCode = { installedStudyVersionCode(app) },
                studySignedByNovrin = { NovrinStudyTrust.trusted(AndroidDevicePolicyGateway(app)) },
                settings = settings,
            ).run { Log.i(TAG, it) }
        }

        fun cancel(context: Context) {
            val wm = WorkManager.getInstance(context)
            for (name in listOf(PERIODIC, CHECK, WIFI_NOW)) wm.cancelUniqueWork(name)
        }

        /**
         * Starts the hourly check on any network. Every sync run calls it, so updates never depend on BOOT_COMPLETED,
         * which MIUI withholds from apps without Autostart. UPDATE, not KEEP: a phone that already has the daily Wi-Fi
         * job gets the hourly interval and any network too; WorkManager keeps the job's schedule when nothing changed.
         */
        fun ensurePeriodic(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.HOURS).setConstraints(anyNetwork).build(),
            )
        }

        /** Starts the hourly check and one check as soon as there is a network, both on any network. */
        fun schedule(context: Context) {
            ensurePeriodic(context)
            WorkManager.getInstance(context).cancelUniqueWork(WIFI_NOW)
            checkNow(context)
        }

        /**
         * One check as soon as there is a network (pull-down "check now", boot, enrolment). KEEP: a check already
         * waiting or running is joined, not restarted. Returns at once; nothing waits for the check.
         */
        fun checkNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                CHECK, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<UpdateWorker>().setConstraints(anyNetwork).build(),
            )
        }
    }
}
