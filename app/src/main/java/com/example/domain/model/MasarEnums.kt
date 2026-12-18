package com.example.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class FlowCategory(val arabicLabel: String) {
    @SerialName("battery_power") BATTERY_POWER("البطارية والطاقة"),
    @SerialName("focus_sleep") FOCUS_SLEEP("النوم والتركيز"),
    @SerialName("connectivity") CONNECTIVITY("الشبكة والاتصال"),
    @SerialName("apps_notifications") APPS_NOTIFICATIONS("التطبيقات والإشعارات"),
    @SerialName("car_location") CAR_LOCATION("السيارة والموقع"),
    @SerialName("system_shizuku") SYSTEM_SHIZUKU("النظام و Shizuku"),
    @SerialName("custom") CUSTOM("مخصصة")
}

@Serializable
enum class RequiredPermissionBadge(val arabicLabel: String) {
    @SerialName("accessibility") ACCESSIBILITY("يحتاج إمكانية الوصول"),
    @SerialName("notification_listener") NOTIFICATION_LISTENER("يحتاج قراءة الإشعارات"),
    @SerialName("dnd_access") DND_ACCESS("يحتاج عدم الإزعاج"),
    @SerialName("location") LOCATION("يحتاج الموقع الجغرافي"),
    @SerialName("background_location") BACKGROUND_LOCATION("يحتاج الموقع «طوال الوقت»"),
    @SerialName("exact_alarm") EXACT_ALARM("يحتاج المنبه الدقيق"),
    @SerialName("post_notifications") POST_NOTIFICATIONS("يحتاج إشعارات التطبيق"),
    @SerialName("shizuku") SHIZUKU("يحتاج Shizuku")
}

@Serializable
enum class ExecutionStatus(val arabicLabel: String) {
    @SerialName("success") SUCCESS("نجح"),
    @SerialName("warning") WARNING("تحذير"),
    @SerialName("error") ERROR("فشل"),
    @SerialName("skipped") SKIPPED("لم تتحقق الشروط")
}

@Serializable
enum class VariableType(val arabicLabel: String) {
    @SerialName("string") STRING("نص"),
    @SerialName("int") INT("رقم"),
    @SerialName("boolean") BOOLEAN("منطقي")
}

@Serializable
enum class VariableOperation(val arabicLabel: String) {
    @SerialName("set") SET("تعيين قيمة (=)"),
    @SerialName("increment") INCREMENT("زيادة رقمية (+)"),
    @SerialName("decrement") DECREMENT("إنقاص رقمي (-)"),
    @SerialName("append") APPEND("إلحاق نص (+=)")
}

@Serializable
enum class ComparisonOperator(val arabicLabel: String, val symbol: String) {
    @SerialName("eq") EQUALS("يساوي", "="),
    @SerialName("neq") NOT_EQUALS("لا يساوي", "≠"),
    @SerialName("gt") GREATER_THAN("أكبر من", ">"),
    @SerialName("lt") LESS_THAN("أقل من", "<"),
    @SerialName("gte") GREATER_OR_EQUAL("أكبر أو يساوي", "≥"),
    @SerialName("lte") LESS_OR_EQUAL("أقل أو يساوي", "≤"),
    @SerialName("contains") CONTAINS("يحتوي على", "∋"),
    @SerialName("regex") MATCHES_REGEX("يطابق نمط Regex", "~=")
}

@Serializable
enum class BatteryTriggerMode(val arabicLabel: String) {
    @SerialName("level_below") LEVEL_BELOW("انخفضت البطارية عن"),
    @SerialName("level_above") LEVEL_ABOVE("ارتفعت البطارية فوق"),
    @SerialName("charging_plugged") CHARGING_PLUGGED("عند توصيل الشاحن"),
    @SerialName("charging_unplugged") CHARGING_UNPLUGGED("عند فصل الشاحن")
}

@Serializable
enum class VolumeKeyDirection(val arabicLabel: String) {
    @SerialName("volume_up") VOLUME_UP("رفع الصوت"),
    @SerialName("volume_down") VOLUME_DOWN("خفض الصوت")
}

@Serializable
enum class VolumeKeyPressType(val arabicLabel: String) {
    @SerialName("long_press") LONG_PRESS("ضغطة مطوّلة"),
    @SerialName("double_press") DOUBLE_PRESS("ضغطتان سريعتان")
}

@Serializable
enum class NetworkConditionType(val arabicLabel: String) {
    @SerialName("wifi_connected") WIFI_CONNECTED("الواي فاي متصل"),
    @SerialName("wifi_disconnected") WIFI_DISCONNECTED("الواي فاي غير متصل"),
    @SerialName("mobile_data_active") MOBILE_DATA_ACTIVE("بيانات الجوال نشطة"),
    @SerialName("bluetooth_enabled") BLUETOOTH_ENABLED("البلوتوث مفعّل"),
    @SerialName("bluetooth_disabled") BLUETOOTH_DISABLED("البلوتوث متوقف"),
    @SerialName("any_internet") ANY_INTERNET("يوجد اتصال بالإنترنت")
}

@Serializable
enum class ScreenStateOption(val arabicLabel: String) {
    @SerialName("on") ON("الشاشة مضيئة"),
    @SerialName("off") OFF("الشاشة مطفأة"),
    @SerialName("locked") LOCKED("الجهاز مقفل"),
    @SerialName("unlocked") UNLOCKED("الجهاز مفتوح القفل")
}

@Serializable
enum class AudioStreamType(val arabicLabel: String) {
    @SerialName("media") MEDIA("الوسائط"),
    @SerialName("ring") RING("الرنين"),
    @SerialName("alarm") ALARM("المنبّه"),
    @SerialName("notification") NOTIFICATION("الإشعارات")
}

@Serializable
enum class RingerModeOption(val arabicLabel: String) {
    @SerialName("normal") NORMAL("عادي"),
    @SerialName("vibrate") VIBRATE("اهتزاز"),
    @SerialName("silent") SILENT("صامت")
}

@Serializable
enum class UiInteractionMode(val arabicLabel: String) {
    @SerialName("tap_coordinates") TAP_COORDINATES("نقر عند إحداثيات (X, Y)"),
    @SerialName("click_by_text") CLICK_BY_TEXT("نقر على عنصر بالنص"),
    @SerialName("click_by_view_id") CLICK_BY_VIEW_ID("نقر على عنصر بمعرّف الواجهة")
}

@Serializable
enum class HttpMethod(val value: String) {
    @SerialName("GET") GET("GET"),
    @SerialName("POST") POST("POST"),
    @SerialName("PUT") PUT("PUT")
}

@Serializable
enum class ShizukuToggleCommand(val arabicLabel: String, val shellCommand: String) {
    @SerialName("wifi_enable") WIFI_ENABLE("تفعيل الواي فاي", "svc wifi enable"),
    @SerialName("wifi_disable") WIFI_DISABLE("إيقاف الواي فاي", "svc wifi disable"),
    @SerialName("data_enable") MOBILE_DATA_ENABLE("تفعيل بيانات الجوال", "svc data enable"),
    @SerialName("data_disable") MOBILE_DATA_DISABLE("إيقاف بيانات الجوال", "svc data disable"),
    @SerialName("airplane_enable") AIRPLANE_MODE_ENABLE("تفعيل وضع الطيران", "cmd connectivity airplane-mode enable"),
    @SerialName("airplane_disable") AIRPLANE_MODE_DISABLE("إيقاف وضع الطيران", "cmd connectivity airplane-mode disable"),
    @SerialName("low_power_enable") LOW_POWER_ENABLE("تفعيل توفير الطاقة", "settings put global low_power 1"),
    @SerialName("low_power_disable") LOW_POWER_DISABLE("إيقاف توفير الطاقة", "settings put global low_power 0"),
    @SerialName("custom_shell") CUSTOM_SHELL("أمر طرفية مخصص عبر Shizuku", "")
}

@Serializable
enum class ThemeMode(val arabicLabel: String) {
    @SerialName("system") SYSTEM("تلقائي حسب النظام"),
    @SerialName("light") LIGHT("فاتح"),
    @SerialName("dark") DARK("داكن")
}

/**
 * ISO-8601 day of week numbers (1 = Monday .. 7 = Sunday) mapped to Arabic labels.
 */
object ArabicDays {
    val orderedDays: List<Pair<Int, String>> = listOf(
        6 to "السبت",
        7 to "الأحد",
        1 to "الإثنين",
        2 to "الثلاثاء",
        3 to "الأربعاء",
        4 to "الخميس",
        5 to "الجمعة"
    )

    fun formatDays(days: Set<Int>): String {
        if (days.isEmpty() || days.size == 7) return "يومياً"
        return orderedDays
            .filter { it.first in days }
            .joinToString("، ") { it.second }
    }
}
