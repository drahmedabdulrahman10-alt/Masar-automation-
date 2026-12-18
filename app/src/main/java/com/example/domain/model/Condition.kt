package com.example.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Polymorphic Conditions ("بشرط...") evaluated before executing flow actions
 * or inside If/Else logic blocks.
 */
@Serializable
sealed interface Condition {
    val id: String

    /** 1. Time Range & Day of Week */
    @Serializable
    @SerialName("time_range")
    data class TimeRange(
        override val id: String = UUID.randomUUID().toString(),
        val startHour: Int = 22,
        val startMinute: Int = 0,
        val endHour: Int = 7,
        val endMinute: Int = 0,
        val daysOfWeek: Set<Int> = setOf(1, 2, 3, 4, 5, 6, 7)
    ) : Condition

    /** 2. Battery level % or charging state */
    @Serializable
    @SerialName("battery_check")
    data class BatteryCheck(
        override val id: String = UUID.randomUUID().toString(),
        val requireCharging: Boolean? = null,
        val levelOperator: ComparisonOperator? = ComparisonOperator.LESS_OR_EQUAL,
        val thresholdPercent: Int? = 30
    ) : Condition

    /** 3. Network / Bluetooth state */
    @Serializable
    @SerialName("network_bluetooth")
    data class NetworkBluetooth(
        override val id: String = UUID.randomUUID().toString(),
        val type: NetworkConditionType = NetworkConditionType.WIFI_CONNECTED,
        val expectedSsid: String? = null
    ) : Condition

    /** 4. Screen state (On / Off / Locked / Unlocked) */
    @Serializable
    @SerialName("screen_state")
    data class ScreenState(
        override val id: String = UUID.randomUUID().toString(),
        val state: ScreenStateOption = ScreenStateOption.UNLOCKED
    ) : Condition

    /** 5. Variable comparison (supports persistent and runtime/trigger variables) */
    @Serializable
    @SerialName("variable_check")
    data class VariableCheck(
        override val id: String = UUID.randomUUID().toString(),
        val variableName: String = "battery_level",
        val operator: ComparisonOperator = ComparisonOperator.EQUALS,
        val expectedValue: String = ""
    ) : Condition
}

fun Condition.requiredBadges(): Set<RequiredPermissionBadge> = when (this) {
    is Condition.NetworkBluetooth -> if (!expectedSsid.isNullOrBlank()) {
        setOf(RequiredPermissionBadge.LOCATION)
    } else {
        emptySet()
    }
    else -> emptySet()
}

fun Condition.arabicSummary(): String = when (this) {
    is Condition.TimeRange -> {
        val from = "%02d:%02d".format(startHour, startMinute)
        val to = "%02d:%02d".format(endHour, endMinute)
        "الوقت بين $from و $to (${ArabicDays.formatDays(daysOfWeek)})"
    }
    is Condition.BatteryCheck -> {
        val parts = buildList {
            if (requireCharging != null) {
                add(if (requireCharging) "قيد الشحن" else "غير متصل بالشاحن")
            }
            if (levelOperator != null && thresholdPercent != null) {
                add("البطارية ${levelOperator.symbol} $thresholdPercent%")
            }
        }
        parts.joinToString(" و ").ifBlank { "فحص البطارية" }
    }
    is Condition.NetworkBluetooth -> {
        val ssid = expectedSsid?.takeIf { it.isNotBlank() }?.let { " «$it»" } ?: ""
        "${type.arabicLabel}$ssid"
    }
    is Condition.ScreenState -> state.arabicLabel
    is Condition.VariableCheck -> "المتغير {$variableName} ${operator.arabicLabel} «$expectedValue»"
}
