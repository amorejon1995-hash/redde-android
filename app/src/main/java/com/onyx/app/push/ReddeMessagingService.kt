package com.onyx.app.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.onyx.app.di.AppContainer

/**
 * The FCM door: data messages from the relay land here, and token rotations with them.
 * Nothing is opened in this class — [PushService.handlePush] does that, so a push that
 * wakes the app and one that finds it running take the same path.
 */
class ReddeMessagingService : FirebaseMessagingService() {

    override fun onMessageReceived(message: RemoteMessage) {
        if (!AppContainer.isInstalled) return
        AppContainer.push.handlePush(message.data)
    }

    override fun onNewToken(token: String) {
        if (!AppContainer.isInstalled) return
        AppContainer.push.onNewToken(token)
    }
}
