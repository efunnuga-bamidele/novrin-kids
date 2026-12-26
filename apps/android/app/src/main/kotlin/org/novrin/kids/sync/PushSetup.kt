package org.novrin.kids.sync

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import org.novrin.kids.BuildConfig
import org.novrin.kids.store.KeystoreStore
import org.novrin.kids.store.Settings
import kotlin.concurrent.thread

/**
 * Sets up Firebase from the build's public values, with no google-services.json. The manifest turns FCM auto-init
 * off, so nothing starts unless [start] finds every value. Never throws: without push the app polls.
 */
object PushSetup {
    private const val TAG = "NovrinPush"

    fun start(context: Context) {
        if (!Push.isConfigured(BuildConfig.FIREBASE_PROJECT_ID, BuildConfig.FIREBASE_APP_ID, BuildConfig.FIREBASE_API_KEY, BuildConfig.FIREBASE_SENDER_ID)) {
            Log.i(TAG, "push off: Firebase is not configured in this build")
            return
        }
        try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                val options = FirebaseOptions.Builder()
                    .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                    .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                    .setApiKey(BuildConfig.FIREBASE_API_KEY)
                    .setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID)
                    .build()
                FirebaseApp.initializeApp(context, options)
            }
            val messaging = FirebaseMessaging.getInstance()
            // Configured: token refreshes now reach NovrinMessagingService.onNewToken.
            messaging.isAutoInitEnabled = true
            messaging.token.addOnCompleteListener { task ->
                val token = if (task.isSuccessful) task.result else null
                if (token == null) {
                    Log.w(TAG, "push token not fetched", task.exception)
                    return@addOnCompleteListener
                }
                // Off the main thread: the settings are encrypted with a Keystore key.
                thread(name = "novrin-push-token") { tokenReceived(context.applicationContext, token) }
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "push off: Firebase setup failed", e)
        }
    }

    /** Stores a new token; when it changed, a sync reports it in the heartbeat. Never throws. */
    fun tokenReceived(context: Context, token: String, alwaysSync: Boolean = false) {
        try {
            if (Push.storeToken(Settings(KeystoreStore(context)), token) || alwaysSync) wakeSync(context)
        } catch (e: RuntimeException) {
            Log.w(TAG, "push token not stored", e)
        }
    }

    /** One sync now ([SyncWorker.syncNow]), e.g. to report a new token, unless the phone was released: its jobs stay cancelled. Never throws. */
    fun wakeSync(context: Context) = unlessReleased(context) { SyncWorker.syncNow(context) }

    /** One sync for a push ([SyncWorker.syncOnPush]): queued behind a running sync, never replacing it. Never throws. */
    fun pushSync(context: Context) = unlessReleased(context) { SyncWorker.syncOnPush(context) }

    private fun unlessReleased(context: Context, start: () -> Unit) {
        try {
            if (Settings(KeystoreStore(context)).released) return
            start()
        } catch (e: RuntimeException) {
            Log.w(TAG, "sync not started", e)
        }
    }
}
