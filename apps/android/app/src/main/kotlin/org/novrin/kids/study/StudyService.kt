package org.novrin.kids.study

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.util.Log
import org.novrin.kids.BuildConfig
import org.novrin.kids.policy.PhoneSchedule
import org.novrin.kids.store.KeystoreStore
import org.novrin.kids.store.Settings
import org.novrin.kids.study.contract.StudyContract
import org.novrin.kids.sync.Clock
import org.novrin.kids.sync.SyncLock
import org.novrin.kids.sync.UploadQueue
import java.io.File

/**
 * The bound service Novrin Study talks to ([StudyContract]): exported for [StudyContract.ACTION], guarded by the
 * signature permission [StudyContract.PERMISSION]. Requests are answered one at a time on a background thread by one
 * [StudyLogic], kept for the service's lifetime (its sessions live in memory).
 */
class StudyService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var messenger: Messenger

    override fun onCreate() {
        super.onCreate()
        val app = applicationContext
        val settings = Settings(KeystoreStore(app))
        val logic = StudyLogic(
            cache = cache(app),
            settings = settings,
            clock = Clock(System::currentTimeMillis),
            // SyncLock: a sync cycle reads and rewrites the queue; an item added meanwhile would be lost.
            enqueue = { path, body -> synchronized(SyncLock) { UploadQueue(settings).enqueue(path, body) } },
            earnRate = { StudyLogic.earnRate(settings.cachedRules("rule_set")) },
            credit = { minutes -> PhoneSchedule.policy(app, settings).addBonus(minutes) },
            childId = { settings.childId },
            deviceId = { settings.deviceId },
            // Read on every call: the schedule's suspension stops the app, but not a client that binds anyway.
            blocked = { StudyLogic.studyBlocked(settings.cachedRules("rule_set")) },
        )
        thread = HandlerThread("novrin-study").apply { start() }
        messenger = Messenger(RequestHandler(thread.looper, logic))
    }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onDestroy() {
        thread.quitSafely()
        super.onDestroy()
    }

    private class RequestHandler(looper: Looper, private val logic: StudyLogic) : Handler(looper) {
        override fun handleMessage(msg: Message) {
            if (msg.what != StudyContract.WHAT_REQUEST) return
            val replyTo = msg.replyTo ?: return
            val data = msg.data
            val reply = try {
                logic.handle(data.getString(StudyContract.KEY_OP), data.getString(StudyContract.KEY_JSON))
            } catch (e: Exception) {
                // StudyLogic answers its own refusals; this is the store, the file or the schedule failing. Never let it
                // escape: an uncaught exception here would kill Novrin Kids itself.
                Log.w(TAG, "study request failed", e)
                StudyReply(null, "please wait")
            }
            val out = Message.obtain(null, StudyContract.WHAT_REPLY, msg.arg1, 0)
            out.data = Bundle().apply {
                if (reply.json != null) putString(StudyContract.KEY_JSON, reply.json) else putString(StudyContract.KEY_ERROR, reply.error)
            }
            try {
                replyTo.send(out)
            } catch (e: RemoteException) {
                Log.i(TAG, "Novrin Study went away before the reply")
            }
        }
    }

    companion object {
        private const val TAG = "NovrinStudy"

        /** The study content cache, in no-backup app storage, with the lessons bundled in the app's assets. */
        fun cache(context: Context) = StudyCache(
            PrivateFile(File(context.noBackupFilesDir, "study/content.json")),
            openBundle = { context.assets.open(BUNDLE_ASSET) },
            log = { Log.i(TAG, it) },
            bundleVersion = BuildConfig.VERSION_CODE,
        )

        /** apps/study-bundle/study-lessons.json, packaged as an asset by app/build.gradle.kts. */
        const val BUNDLE_ASSET = "study-lessons.json"
    }
}
