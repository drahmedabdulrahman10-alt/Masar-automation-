package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.example.data.MasarContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Application entry point for Masar (مسار).
 * Keeps onCreate() non-blocking on the Main Thread and defers notification channel creation,
 * Shizuku binder listeners, and background trigger observation to Dispatchers.IO.
 */
class MasarApplication : Application() {

    lateinit var container: MasarContainer
        private set

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var channelsCreated = false

    override fun onCreate() {
        super.onCreate()
        // MasarContainer only initializes lazy delegates (zero I/O or IPC on main thread).
        container = MasarContainer(this)
        applicationScope.launch(Dispatchers.IO) {
            ensureNotificationChannels()
            container.shizukuManager.registerListeners()
            container.triggerDispatcher.startObserving()
            container.triggerCoordinator.startObserving()
        }
    }

    /**
     * Idempotently creates Masar's notification channels. Safe to call from both background
     * startup and service entry points (e.g., if the OS starts MasarForegroundService early).
     */
    fun ensureNotificationChannels() {
        if (channelsCreated) return
        synchronized(this) {
            if (channelsCreated) return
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

            val launchChannel = NotificationChannel(
                CHANNEL_LAUNCH_ID,
                getString(R.string.channel_launch_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.channel_launch_desc)
            }

            manager.createNotificationChannel(launchChannel)
            manager.createNotificationChannel(engineChannel)
            manager.createNotificationChannel(alertsChannel)
            channelsCreated = true
        }
    }

    companion object {
        const val CHANNEL_ENGINE_ID = "masar_engine_channel"
        const val CHANNEL_ALERTS_ID = "masar_alerts_channel"
        const val CHANNEL_LAUNCH_ID = "masar_launch_channel"
    }
}
