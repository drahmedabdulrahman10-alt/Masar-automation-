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
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import androidx.annotation.RequiresApi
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
 * Registers ONLY the specific Battery, Charging, or Wi-Fi listeners actually needed by active flows.
 * Fully compliant with Android 14/15/16+ foregroundServiceType="specialUse".
 */
class MasarForegroundService : Service() {

    companion object {
        private const val NOTIFICATION_ID = 1042
        const val ACTION_START = "com.example.masar.ACTION_START_ENGINE_SERVICE"
        const val ACTION_STOP = "com.example.masar.ACTION_STOP_ENGINE_SERVICE"
        const val EXTRA_ACTIVE_FLOW_COUNT = "extra_active_flow_count"
        const val EXTRA_NEEDS_BATTERY_LEVEL = "extra_needs_battery_level"
        const val EXTRA_NEEDS_CHARGING = "extra_needs_charging"
        const val EXTRA_NEEDS_WIFI = "extra_needs_wifi"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(
            context: Context,
            activeFlowCount: Int,
            needsBatteryLevel: Boolean = true,
            needsCharging: Boolean = true,
            needsWifi: Boolean = true
        ) {
            val intent = Intent(context, MasarForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_ACTIVE_FLOW_COUNT, activeFlowCount)
                putExtra(EXTRA_NEEDS_BATTERY_LEVEL, needsBatteryLevel)
                putExtra(EXTRA_NEEDS_CHARGING, needsCharging)
                putExtra(EXTRA_NEEDS_WIFI, needsWifi)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, MasarForegroundService::class.java))
            }
        }
    }

    private enum class BatteryListenMode {
        NONE,
        CHARGING_ONLY,
        LEVEL_AND_CHARGING
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var lastBatteryPercent: Int? = null
    private var lastChargingState: Boolean? = null
    private var currentBatteryMode = BatteryListenMode.NONE
    private var activeWifiCallback: ConnectivityManager.NetworkCallback? = null

    private var lastKnownSsid: String? = null
    private var isWifiConnected: Boolean? = null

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
                    val percent = readStickyBatteryPercent() ?: lastBatteryPercent ?: 50
                    lastBatteryPercent = percent
                    if (lastChargingState != true) {
                        lastChargingState = true
                        dispatcher.dispatchChargingStateChange(isPlugged = true, currentPercent = percent)
                    }
                }

                Intent.ACTION_POWER_DISCONNECTED -> {
                    val percent = readStickyBatteryPercent() ?: lastBatteryPercent ?: 50
                    lastBatteryPercent = percent
                    if (lastChargingState != false) {
                        lastChargingState = false
                        dispatcher.dispatchChargingStateChange(isPlugged = false, currentPercent = percent)
                    }
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private inner class WifiCallbackApi31 :
        ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
        override fun onAvailable(network: Network) = handleWifiAvailable()
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) =
            handleWifiCapabilitiesChanged(networkCapabilities)
        override fun onLost(network: Network) = handleWifiLost()
    }

    private inner class WifiCallbackLegacy : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = handleWifiAvailable()
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) =
            handleWifiCapabilitiesChanged(networkCapabilities)
        override fun onLost(network: Network) = handleWifiLost()
    }

    private fun handleWifiAvailable() {
        val ssid = readCurrentWifiSsid()
        if (ssid != null) lastKnownSsid = ssid
        if (isWifiConnected != true) {
            isWifiConnected = true
            (applicationContext as? MasarApplication)?.container?.triggerDispatcher
                ?.dispatchWifiStateChange(connected = true, ssid = lastKnownSsid)
        }
    }

    private fun handleWifiCapabilitiesChanged(capabilities: NetworkCapabilities) {
        val capabilitySsid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cleanSsid((capabilities.transportInfo as? WifiInfo)?.ssid)
        } else {
            null
        }
        val ssid = capabilitySsid ?: readCurrentWifiSsid()
        if (ssid != null && ssid != lastKnownSsid) {
            lastKnownSsid = ssid
            if (isWifiConnected == true) {
                (applicationContext as? MasarApplication)?.container?.triggerDispatcher
                    ?.dispatchWifiStateChange(connected = true, ssid = ssid)
            }
        }
    }

    private fun handleWifiLost() {
        if (isWifiConnected != false) {
            isWifiConnected = false
            (applicationContext as? MasarApplication)?.container?.triggerDispatcher
                ?.dispatchWifiStateChange(connected = false, ssid = lastKnownSsid)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        (applicationContext as? MasarApplication)?.ensureNotificationChannels()
        _isRunning.value = true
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
        val needsBatteryLevel = intent?.getBooleanExtra(EXTRA_NEEDS_BATTERY_LEVEL, true) ?: true
        val needsCharging = intent?.getBooleanExtra(EXTRA_NEEDS_CHARGING, true) ?: true
        val needsWifi = intent?.getBooleanExtra(EXTRA_NEEDS_WIFI, true) ?: true

        syncListeners(
            needsBatteryLevel = needsBatteryLevel,
            needsCharging = needsCharging,
            needsWifi = needsWifi
        )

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

    private fun syncListeners(
        needsBatteryLevel: Boolean,
        needsCharging: Boolean,
        needsWifi: Boolean
    ) {
        val targetBatteryMode = when {
            needsBatteryLevel -> BatteryListenMode.LEVEL_AND_CHARGING
            needsCharging -> BatteryListenMode.CHARGING_ONLY
            else -> BatteryListenMode.NONE
        }
        if (targetBatteryMode != currentBatteryMode) {
            unregisterBatteryReceiver()
            if (targetBatteryMode != BatteryListenMode.NONE) {
                registerBatteryReceiver(targetBatteryMode)
            }
        }

        if (needsWifi && activeWifiCallback == null) {
            registerWifiCallback()
        } else if (!needsWifi && activeWifiCallback != null) {
            unregisterWifiCallback()
        }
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

    private fun registerBatteryReceiver(mode: BatteryListenMode) {
        if (mode == BatteryListenMode.NONE) return
        val filter = IntentFilter().apply {
            if (mode == BatteryListenMode.LEVEL_AND_CHARGING) {
                addAction(Intent.ACTION_BATTERY_CHANGED)
            }
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(
            this,
            batteryAndPowerReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        currentBatteryMode = mode
    }

    private fun unregisterBatteryReceiver() {
        if (currentBatteryMode == BatteryListenMode.NONE) return
        runCatching { unregisterReceiver(batteryAndPowerReceiver) }
        currentBatteryMode = BatteryListenMode.NONE
        lastBatteryPercent = null
        lastChargingState = null
    }

    private fun registerWifiCallback() {
        if (activeWifiCallback != null) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        val callback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            WifiCallbackApi31()
        } else {
            WifiCallbackLegacy()
        }
        runCatching {
            cm.registerNetworkCallback(request, callback)
            activeWifiCallback = callback
        }
    }

    private fun unregisterWifiCallback() {
        val callback = activeWifiCallback ?: return
        val cm = getSystemService(ConnectivityManager::class.java)
        runCatching { cm?.unregisterNetworkCallback(callback) }
        activeWifiCallback = null
        isWifiConnected = null
        lastKnownSsid = null
    }

    private fun readStickyBatteryPercent(): Int? {
        val sticky = runCatching {
            registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return null
        val level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return null
        return ((level * 100f) / scale).toInt().coerceIn(0, 100)
    }

    @Suppress("DEPRECATION")
    private fun readCurrentWifiSsid(): String? {
        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) return null
        val wifiManager = applicationContext.getSystemService(WifiManager::class.java)
        return cleanSsid(runCatching { wifiManager?.connectionInfo?.ssid }.getOrNull())
    }

    private fun cleanSsid(raw: String?): String? {
        val cleaned = raw.orEmpty().removePrefix("\"").removeSuffix("\"")
        return cleaned.takeIf { it.isNotBlank() && !it.equals("<unknown ssid>", ignoreCase = true) }
    }
}
