package com.example.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Polymorphic Triggers ("عندما...") supporting all 7 automated triggers plus Manual activation.
 */
@Serializable
sealed interface Trigger {
    val id: String

    /** 1. Time & Schedule (via AlarmManager) */
    @Serializable
    @SerialName("time_schedule")
    data class TimeSchedule(
        override val id: String = UUID.randomUUID().toString(),
        val hour: Int = 23,
        val minute: Int = 0,
        val daysOfWeek: Set<Int> = setOf(1, 2, 3, 4, 5, 6, 7)
    ) : Trigger

    /** 2. Battery & Charging threshold or charger state */
    @Serializable
    @SerialName("battery_state")
    data class BatteryState(
        override val id: String = UUID.randomUUID().toString(),
        val mode: BatteryTriggerMode = BatteryTriggerMode.LEVEL_BELOW,
        val thresholdPercent: Int = 20
    ) : Trigger

    /** 3. Wi-Fi Connected / Disconnected (specific SSID or any) */
    @Serializable
    @SerialName("wifi_state")
    data class WifiState(
        override val id: String = UUID.randomUUID().toString(),
        val connected: Boolean = true,
        val ssidFilter: String? = null
    ) : Trigger

    /** 4. Location / Geofencing Enter or Exit */
    @Serializable
    @SerialName("geofence")
    data class Geofence(
        override val id: String = UUID.randomUUID().toString(),
        val placeName: String = "المنزل",
        val latitude: Double = 24.7136,
        val longitude: Double = 46.6753,
        val radiusMeters: Float = 150f,
        val triggerOnEnter: Boolean = true,
        val triggerOnExit: Boolean = false
    ) : Trigger

    /** 5. App Launched / Closed (via AccessibilityService) */
    @Serializable
    @SerialName("app_event")
    data class AppEvent(
        override val id: String = UUID.randomUUID().toString(),
        val packageName: String,
        val appLabel: String = "",
        val onLaunch: Boolean = true
    ) : Trigger

    /** 6. Notification Received (via NotificationListenerService) */
    @Serializable
    @SerialName("notification_received")
    data class NotificationReceived(
        override val id: String = UUID.randomUUID().toString(),
        val packageNameFilter: String? = null,
        val appLabel: String = "",
        val titleKeyword: String? = null,
        val textKeyword: String? = null
    ) : Trigger

    /** 7. Hardware Volume Buttons (Long press or Double press via AccessibilityService) */
    @Serializable
    @SerialName("volume_button")
    data class VolumeButton(
        override val id: String = UUID.randomUUID().toString(),
        val direction: VolumeKeyDirection = VolumeKeyDirection.VOLUME_DOWN,
        val pressType: VolumeKeyPressType = VolumeKeyPressType.LONG_PRESS
    ) : Trigger

    /** Manual Trigger (Quick Settings Tile, Glance Widget, or Test Run) */
    @Serializable
    @SerialName("manual")
    data class Manual(
        override val id: String = UUID.randomUUID().toString()
    ) : Trigger
}

fun Trigger.requiredBadges(): Set<RequiredPermissionBadge> = when (this) {
    is Trigger.TimeSchedule -> setOf(RequiredPermissionBadge.EXACT_ALARM)
    is Trigger.BatteryState -> emptySet()
    is Trigger.WifiState -> if (!ssidFilter.isNullOrBlank()) {
        setOf(RequiredPermissionBadge.LOCATION)
    } else {
        emptySet()
    }
    is Trigger.Geofence -> setOf(RequiredPermissionBadge.BACKGROUND_LOCATION)
    is Trigger.AppEvent -> setOf(RequiredPermissionBadge.ACCESSIBILITY)
    is Trigger.NotificationReceived -> setOf(RequiredPermissionBadge.NOTIFICATION_LISTENER)
    is Trigger.VolumeButton -> setOf(RequiredPermissionBadge.ACCESSIBILITY)
    is Trigger.Manual -> emptySet()
}

fun Trigger.arabicSummary(): String = when (this) {
    is Trigger.TimeSchedule -> {
        val time = "%02d:%02d".format(hour, minute)
        "الساعة $time (${ArabicDays.formatDays(daysOfWeek)})"
    }
    is Trigger.BatteryState -> when (mode) {
        BatteryTriggerMode.LEVEL_BELOW -> "البطارية أقل من $thresholdPercent%"
        BatteryTriggerMode.LEVEL_ABOVE -> "البطارية أعلى من $thresholdPercent%"
        BatteryTriggerMode.CHARGING_PLUGGED -> "توصيل الشاحن"
        BatteryTriggerMode.CHARGING_UNPLUGGED -> "فصل الشاحن"
    }
    is Trigger.WifiState -> {
        val state = if (connected) "الاتصال بواي فاي" else "فصل واي فاي"
        val target = ssidFilter?.takeIf { it.isNotBlank() }?.let { " «$it»" } ?: " (أي شبكة)"
        "$state$target"
    }
    is Trigger.Geofence -> {
        val dir = when {
            triggerOnEnter && triggerOnExit -> "دخول أو مغادرة"
            triggerOnExit -> "مغادرة"
            else -> "دخول"
        }
        "$dir موقع «$placeName» (${radiusMeters.toInt()}م)"
    }
    is Trigger.AppEvent -> {
        val verb = if (onLaunch) "فتح تطبيق" else "إغلاق تطبيق"
        val label = appLabel.ifBlank { packageName }
        "$verb $label"
    }
    is Trigger.NotificationReceived -> {
        val source = appLabel.ifBlank { packageNameFilter?.ifBlank { null } ?: "أي تطبيق" }
        val kw = listOfNotNull(
            titleKeyword?.takeIf { it.isNotBlank() },
            textKeyword?.takeIf { it.isNotBlank() }
        ).joinToString(" / ")
        if (kw.isNotBlank()) "إشعار من $source يحتوي «$kw»" else "إشعار من $source"
    }
    is Trigger.VolumeButton -> "${pressType.arabicLabel} على زر ${direction.arabicLabel}"
    is Trigger.Manual -> "تشغيل يدوي (اختصار أو بلاطة سريعة)"
}
