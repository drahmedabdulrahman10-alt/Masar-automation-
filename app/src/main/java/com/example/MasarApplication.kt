package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.example.data.MasarContainer

/**
 * Application entry point for Masar (مسار).
 * Initializes notification channels, dependency container, Shizuku binder listeners,
 * and automatic background trigger synchronization.
 */
class MasarApplication : Application() {

    lateinit var container: MasarContainer
        private set

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        container = MasarContainer(this)
        container.shizukuManager.registerListeners()
        container.triggerCoordinator.startObserving()
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return

        val engineChannel = NotificationChannel(
            CHANNEL_ENGINE_ID,
            getString(R.string.channel_engine_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.channel_engine_desc)
            setShowBadge(false)
        }

        val alertsChannel = NotificationChannel(
            CHANNEL_ALERTS_ID,
            getString(R.string.channel_alerts_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = getString(R.string.channel_alerts_desc)
        }

        manager.createNotificationChannel(engineChannel)
        manager.createNotificationChannel(alertsChannel)
    }

    companion object {
        const val CHANNEL_ENGINE_ID = "masar_engine_channel"
        const val CHANNEL_ALERTS_ID = "masar_alerts_channel"
    }
}
