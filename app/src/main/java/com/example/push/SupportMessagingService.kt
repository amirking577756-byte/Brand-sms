package com.example.push

import com.example.BrandSmsApp
import com.example.R
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SupportMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val app = applicationContext as? BrandSmsApp ?: return
        serviceScope.launch {
            app.container.authRepository.syncFcmTokenBestEffort(explicitToken = token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        if (ChatVisibilityTracker.isChatVisible) {
            return
        }

        val title = message.notification?.title
            ?: message.data["title"]
            ?: getString(R.string.app_name)

        val body = message.notification?.body
            ?: message.data["body"]
            ?: message.data["text"]
            ?: "New reply from support"

        NotificationHelper.showSupportMessageNotification(
            context = applicationContext,
            title = title,
            body = body
        )
    }
}
