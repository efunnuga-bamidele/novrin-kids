package org.novrin.kids.sync

import org.novrin.kids.store.Settings

/**
 * Push wake-ups (DEVICE_SYNC.md): the server sends a high-priority FCM data message `{kind: "sync"}` when it queues
 * a command, and the phone runs one sync at once. The message carries no command; the sync fetches and verifies them.
 * Polling stays the fallback. Pure, for JVM tests; the Android side is [PushSetup] and [NovrinMessagingService].
 */
object Push {
    /** Firebase is set up only with every value present ([org.novrin.kids.BuildConfig] FIREBASE_*); else push is off. */
    fun isConfigured(projectId: String, appId: String, apiKey: String, senderId: String): Boolean =
        listOf(projectId, appId, apiKey, senderId).all { it.isNotBlank() }

    /** Only `kind = sync` wakes the sync; any other message is ignored. */
    fun wantsSync(data: Map<String, String>): Boolean = data["kind"] == "sync"

    /** Stores [token] as [Settings.pushToken]; true when it changed, so the next heartbeat should report it soon. */
    fun storeToken(settings: Settings, token: String): Boolean {
        if (token.isBlank() || settings.pushToken == token) return false
        settings.pushToken = token
        return true
    }
}
