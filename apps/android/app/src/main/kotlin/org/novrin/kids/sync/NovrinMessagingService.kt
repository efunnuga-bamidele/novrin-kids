package org.novrin.kids.sync

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** FCM delivery ([Push]). Both callbacks run on Firebase's own background thread. */
class NovrinMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        PushSetup.tokenReceived(applicationContext, token, alwaysSync = true)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (Push.wantsSync(message.data)) PushSetup.pushSync(applicationContext)
    }
}
