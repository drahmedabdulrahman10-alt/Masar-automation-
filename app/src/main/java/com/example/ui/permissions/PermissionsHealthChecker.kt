package com.example.ui.permissions

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.domain.engine.AccessibilityBridgeHolder
import com.example.domain.engine.ShizukuStatus
import com.example.triggers.MasarAccessibilityService
import com.example.triggers.MasarNotificationListener

data class PermissionHealthSnapshot(
    val accessibilityEnabled: Boolean = false,
    val notificationListenerEnabled: Boolean = false,
    val dndAccessGranted: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
    val fineLocationGranted: Boolean = false,
    val backgroundLocationGranted: Boolean = false,
    val exactAlarmGranted: Boolean = true,
    val postNotificationsGranted: Boolean = true,
    val shizukuStatus: ShizukuStatus = ShizukuStatus.STOPPED,
    /** SYSTEM_ALERT_WINDOW ("display over other apps"): lets Masar open apps from the background directly. */
    val overlayGranted: Boolean = false
) {
    /** Geofencing needs BOTH precise location and "allow all the time" — never report ready with only one. */
    val geofenceReady: Boolean
        get() = fineLocationGranted && backgroundLocationGranted

    val readyCoreCount: Int
        get() = listOf(
            accessibilityEnabled,
            notificationListenerEnabled,
            dndAccessGranted,
            batteryOptimizationIgnored,
            fineLocationGranted,
            backgroundLocationGranted,
            exactAlarmGranted,
            postNotificationsGranted,
            shizukuStatus == ShizukuStatus.READY
        ).count { it }

    val totalCount: Int = 9
}

/**
 * Inspects live system permission and special-access status and opens the exact
 * Android system settings screen for each item in the Permissions Health Hub.
 */
object PermissionsHealthChecker {

    fun inspect(context: Context, shizukuStatus: ShizukuStatus): PermissionHealthSnapshot {
        val nm = context.getSystemService(NotificationManager::class.java)
        val pm = context.getSystemService(PowerManager::class.java)
        val am = context.getSystemService(AlarmManager::class.java)

        val accessibilityActive = AccessibilityBridgeHolder.isConnected.value ||
            isAccessibilityServiceEnabledInSettings(context)

        val enabledNotificationListeners = NotificationManagerCompat.getEnabledListenerPackages(context)
        val notifListenerActive = MasarNotificationListener.isConnected.value ||
            context.packageName in enabledNotificationListeners

        val dndGranted = nm?.isNotificationPolicyAccessGranted == true
        val batteryIgnored = pm?.isIgnoringBatteryOptimizations(context.packageName) == true

        val fineLoc = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val bgLoc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            fineLoc // before Android 10 there is no separate background permission
        }

        val exactAlarm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am?.canScheduleExactAlarms() == true
        } else {
            true
        }

        val postNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        return PermissionHealthSnapshot(
            accessibilityEnabled = accessibilityActive,
            notificationListenerEnabled = notifListenerActive,
            dndAccessGranted = dndGranted,
            batteryOptimizationIgnored = batteryIgnored,
            fineLocationGranted = fineLoc,
            backgroundLocationGranted = bgLoc,
            exactAlarmGranted = exactAlarm,
            postNotificationsGranted = postNotif,
            shizukuStatus = shizukuStatus,
            overlayGranted = Settings.canDrawOverlays(context)
        )
    }

    fun openOverlaySettings(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        if (!launchSafe(context, intent)) openAppDetailsSettings(context)
    }

    private fun isAccessibilityServiceEnabledInSettings(context: Context): Boolean {
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val expected = ComponentName(context, MasarAccessibilityService::class.java).flattenToString()
        val shortExpected = ComponentName(context, MasarAccessibilityService::class.java).flattenToShortString()
        return enabledServices.split(':').any {
            it.equals(expected, ignoreCase = true) || it.equals(shortExpected, ignoreCase = true)
        }
    }

    fun openAccessibilitySettings(context: Context) {
        launchSafe(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    fun openNotificationListenerSettings(context: Context) {
        launchSafe(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    fun openDndAccessSettings(context: Context) {
        launchSafe(context, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val directIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        if (!launchSafe(context, directIntent)) {
            launchSafe(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            if (!launchSafe(context, intent)) {
                openAppDetailsSettings(context)
            }
        }
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        launchSafe(context, intent)
    }

    fun openShizukuApp(context: Context) {
        val launch = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        if (launch != null) {
            launchSafe(context, launch)
        } else {
            val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/"))
            launchSafe(context, web)
        }
    }

    private fun launchSafe(context: Context, intent: Intent): Boolean {
        return runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
