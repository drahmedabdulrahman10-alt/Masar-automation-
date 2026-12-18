package com.example.triggers

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.MasarApplication
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Lightweight, event-driven Foreground Service (zero polling).
 * Started ONLY when active enabled flows require real-time Battery/Charging or Wi-Fi listeners.
 * Fully compliant with Android 14/15/16+ foregroundServiceType="specialUse".
 */
class MasarForegroundService : Service() {

    companion object {
        private const val NOTIFICATION_ID = 1042
        const val ACTION_START = "com.example.masar.ACTION_START_ENGINE_SERVICE"
        const val ACTION_STOP = "com.example.masar.ACTION_STOP_ENGINE_SERVICE"
        const val EXTRA_ACTIVE_FLOW_COUNT = "extra_active_flow_count"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context, activeFlowCount: Int) {
            val intent = Intent(context, MasarForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_ACTIVE_FLOW_COUNT, activeFlowCount)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            if (!_isRunning.value) return
            runCatching {
                context.stopService(Intent(context, MasarForegroundService::class.java))
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var lastBatteryPercent: Int? = null
    private var lastChargingState: Boolean? = null
    private var batteryReceiverRegistered = false
    private var wifiCallbackRegistered = false

    private val batteryAndPowerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val action = intent?.action ?: return
            val dispatcher = (applicationContext as? MasarApplication)?.container?.triggerDispatcher ?: return

            when (action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    if (level < 0 || scale <= 0) return
                    val percent = ((level * 100f) / scale).toInt().coerceIn(0, 100)
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL

                    val prevPercent = lastBatteryPercent
                    if (prevPercent != percent) {
                        lastBatteryPercent = percent
                        // Only dispatch threshold crossings after initial baseline reading
                        if (prevPercent != null) {
                            dispatcher.dispatchBatteryLevelChange(
                                previousPercent = prevPercent,
                                currentPercent = percent,
                                isCharging = charging
                            )
                        }
                    }
                    lastChargingState = charging
                }

                Intent.ACTION_POWER_CONNECTED -> {
                    val percent = lastBatteryPercent ?: 50
                    if (lastChargingState != true) {
                        lastChargingState = true
                        dispatcher.dispatchChargingStateChange(isPlugged = true, currentPercent = percent)
                    }
                }

                Intent.ACTION_POWER_DISCONNECTED -> {
                    val percent = lastBatteryPercent ?: 50
                    if (lastChargingState != false) {
                        lastChargingState = false
                        dispatcher.dispatchChargingStateChange(isPlugged = false, currentPercent = percent)
                    }
                }
            }
        }
    }

    private val wifiNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        private var lastKnownSsid: String? = null
        private var isWifiConnected: Boolean? = null

        override fun onAvailable(network: Network) {
            val ssid = readCurrentWifiSsid()
            lastKnownSsid = ssid
            if (isWifiConnected != true) {
                isWifiConnected = true
                (applicationContext as? MasarApplication)?.container?.triggerDispatcher
                    ?.dispatchWifiStateChange(connected = true, ssid = ssid)
            }
        }

        override fun onLost(network: Network) {
            if (isWifiConnected != false) {
                isWifiConnected = false
                (applicationContext as? MasarApplication)?.container?.triggerDispatcher
                    ?.dispatchWifiStateChange(connected = false, ssid = lastKnownSsid)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        _isRunning.value = true
        registerBatteryReceiver()
        registerWifiCallback()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            serviceScope.launch {
                (applicationContext as? MasarApplication)?.container?.preferencesRepository
                    ?.setEngineEnabled(false)
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val activeCount = intent?.getIntExtra(EXTRA_ACTIVE_FLOW_COUNT, 1)?.coerceAtLeast(1) ?: 1
        val notification = buildNotification(activeCount)

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }

        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        }.onFailure {
            stopSelf()
            return START_NOT_STICKY
        }

        return START_STICKY
    }

    override fun onDestroy() {
        _isRunning.value = false
        unregisterBatteryReceiver()
        unregisterWifiCallback()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(activeFlowCount: Int): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, MasarForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, MasarApplication.CHANNEL_ENGINE_ID)
            .setSmallIcon(R.drawable.ic_masar_tile)
            .setContentTitle("محرك مسار يعمل في الخلفية")
            .setContentText("يراقب $activeFlowCount مهمة نشطة بكفاءة عالية للبطارية")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppPending)
            .addAction(0, "إيقاف مؤقت", stopPending)
            .build()
    }

    private fun registerBatteryReceiver() {
        if (batteryReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(
            this,
            batteryAndPowerReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        batteryReceiverRegistered = true
    }

    private fun unregisterBatteryReceiver() {
        if (!batteryReceiverRegistered) return
        runCatching { unregisterReceiver(batteryAndPowerReceiver) }
        batteryReceiverRegistered = false
    }

    private fun registerWifiCallback() {
        if (wifiCallbackRegistered) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        runCatching {
            cm.registerNetworkCallback(request, wifiNetworkCallback)
            wifiCallbackRegistered = true
        }
    }

    private fun unregisterWifiCallback() {
        if (!wifiCallbackRegistered) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        runCatching { cm.unregisterNetworkCallback(wifiNetworkCallback) }
        wifiCallbackRegistered = false
    }

    @Suppress("DEPRECATION")
    private fun readCurrentWifiSsid(): String? {
        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) return null
        val wifiManager = applicationContext.getSystemService(WifiManager::class.java)
        val raw = runCatching { wifiManager?.connectionInfo?.ssid }.getOrNull().orEmpty()
        val cleaned = raw.removePrefix("\"").removeSuffix("\"")
        return cleaned.takeIf { it.isNotBlank() && !it.equals("<unknown ssid>", ignoreCase = true) }
    }
}
