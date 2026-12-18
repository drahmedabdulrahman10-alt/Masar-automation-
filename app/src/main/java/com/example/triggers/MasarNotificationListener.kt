package com.example.triggers

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.MasarApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Trigger #6 Service: Listens to incoming Android notifications locally on-device
 * and dispatches matching NotificationReceived triggers with {notif_package}, {notif_title}, {notif_text}.
 */
class MasarNotificationListener : NotificationListenerService() {

    companion object {
        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
    }

    override fun onListenerDisconnected() {
        _isConnected.value = false
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return

        // Avoid recursive loops from Masar's own notifications or persistent ongoing foreground notifications
        val pkg = sbn.packageName ?: return
        if (pkg == applicationContext.packageName) return
        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val regularText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val body = bigText.ifBlank { regularText }

        if (title.isEmpty() && body.isEmpty()) return

        val app = applicationContext as? MasarApplication ?: return
        app.container.triggerDispatcher.dispatchNotificationReceived(
            packageName = pkg,
            title = title,
            text = body
        )
    }
}
