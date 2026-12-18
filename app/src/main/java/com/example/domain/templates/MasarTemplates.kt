package com.example.domain.templates

import com.example.domain.model.AudioStreamType
import com.example.domain.model.AutomationFlow
import com.example.domain.model.BatteryTriggerMode
import com.example.domain.model.ComparisonOperator
import com.example.domain.model.Condition
import com.example.domain.model.FlowAction
import com.example.domain.model.FlowCategory
import com.example.domain.model.NetworkConditionType
import com.example.domain.model.RingerModeOption
import com.example.domain.model.ShizukuToggleCommand
import com.example.domain.model.Trigger
import com.example.domain.model.VolumeKeyDirection
import com.example.domain.model.VolumeKeyPressType
import java.util.UUID

data class MasarTemplate(
    val templateId: String,
    val title: String,
    val subtitle: String,
    val category: FlowCategory,
    val buildFlow: () -> AutomationFlow
)

/**
 * Built-in ready-to-use Arabic automation templates (القوالب) for 1-tap installation.
 */
object MasarTemplates {

    val all: List<MasarTemplate> = listOf(
        MasarTemplate(
            templateId = "tpl_sleep_battery",
            title = "وضع النوم وتوفير البطارية",
            subtitle = "الساعة 11 مساءً يفعّل عدم الإزعاج مع السماح بالمنبه، يكتم الوسائط، ويفعّل توفير الطاقة عبر Shizuku.",
            category = FlowCategory.FOCUS_SLEEP,
            buildFlow = {
                AutomationFlow(
                    id = UUID.randomUUID().toString(),
                    name = "وضع النوم وتوفير البطارية",
                    description = "تجهيز الهاتف تلقائياً للنوم العميق والحفاظ على البطارية طوال الليل.",
                    category = FlowCategory.FOCUS_SLEEP,
                    isEnabled = true,
                    isFavorite = true,
                    triggers = listOf(
                        Trigger.TimeSchedule(hour = 23, minute = 0, daysOfWeek = setOf(1, 2, 3, 4, 5, 6, 7))
                    ),
                    conditions = listOf(
                        Condition.BatteryCheck(requireCharging = false, levelOperator = null, thresholdPercent = null)
                    ),
                    actions = listOf(
                        FlowAction.SetDoNotDisturb(enabled = true, allowAlarmsOnly = true),
                        FlowAction.SetVolumeOrRinger(
                            streamType = AudioStreamType.MEDIA,
                            volumePercent = 0,
                            ringerMode = RingerModeOption.VIBRATE
                        ),
                        FlowAction.ShizukuSystemToggle(command = ShizukuToggleCommand.LOW_POWER_ENABLE)
                    )
                )
            }
        ),
        MasarTemplate(
            templateId = "tpl_study_focus",
            title = "وضع المذاكرة والتركيز",
            subtitle = "تشغيل يدوي أو عبر البلاطة السريعة: يفعّل عدم الإزعاج، يوقف الواي فاي بـ Shizuku، وينطق رسالة تحفيزية.",
            category = FlowCategory.FOCUS_SLEEP,
            buildFlow = {
                AutomationFlow(
                    id = UUID.randomUUID().toString(),
                    name = "وضع المذاكرة والتركيز",
                    description = "عزل المشتتات فوراً وبدء جلسة تركيز هادئة.",
                    category = FlowCategory.FOCUS_SLEEP,
                    isEnabled = true,
                    isFavorite = true,
                    triggers = listOf(Trigger.Manual()),
                    conditions = emptyList(),
                    actions = listOf(
                        FlowAction.SetDoNotDisturb(enabled = true, allowAlarmsOnly = true),
                        FlowAction.SetVolumeOrRinger(
                            streamType = AudioStreamType.NOTIFICATION,
                            volumePercent = 0,
                            ringerMode = RingerModeOption.SILENT
                        ),
                        FlowAction.SpeakText(text = "تم تفعيل وضع التركيز، بالتوفيق في المذاكرة", languageTag = "ar"),
                        FlowAction.ShizukuSystemToggle(command = ShizukuToggleCommand.WIFI_DISABLE)
                    )
                )
            }
        ),
        MasarTemplate(
            templateId = "tpl_bank_notifications_file",
            title = "حفظ إشعارات البنوك في ملف",
            subtitle = "عند وصول أي إشعار يحتوي على «خصم» أو «حوالة»، يحفظه تلقائياً بالتاريخ والوقت في ملف محلي آمن.",
            category = FlowCategory.APPS_NOTIFICATIONS,
            buildFlow = {
                AutomationFlow(
                    id = UUID.randomUUID().toString(),
                    name = "حفظ إشعارات البنوك في ملف",
                    description = "أرشفة الإشعارات المالية محلياً على جهازك لمتابعة مصاريفك بخصوصية تامة.",
                    category = FlowCategory.APPS_NOTIFICATIONS,
                    isEnabled = true,
                    triggers = listOf(
                        Trigger.NotificationReceived(
                            packageNameFilter = null,
                            appLabel = "التطبيقات البنكية",
                            titleKeyword = null,
                            textKeyword = "خصم"
                        ),
                        Trigger.NotificationReceived(
                            packageNameFilter = null,
                            appLabel = "التطبيقات البنكية",
                            titleKeyword = null,
                            textKeyword = "حوالة"
                        )
                    ),
                    conditions = emptyList(),
                    actions = listOf(
                        FlowAction.WriteLocalFile(
                            fileName = "bank_notifications.txt",
                            contentTemplate = "[{notif_package}] {notif_title} - {notif_text}",
                            append = true,
                            includeTimestamp = true
                        )
                    )
                )
            }
        ),
        MasarTemplate(
            templateId = "tpl_auto_car_mode",
            title = "وضع السيارة التلقائي",
            subtitle = "عند توصيل الشاحن والبلوتوث مفعّل: يرفع صوت الوسائط، يبقي الشاشة مضيئة، ويفتح خرائط Google مع ترحيب صوتي.",
            category = FlowCategory.CAR_LOCATION,
            buildFlow = {
                AutomationFlow(
                    id = UUID.randomUUID().toString(),
                    name = "وضع السيارة التلقائي",
                    description = "تجربة قيادة ذكية وآمنة تبدأ فور توصيل الهاتف في السيارة.",
                    category = FlowCategory.CAR_LOCATION,
                    isEnabled = true,
                    isFavorite = true,
                    triggers = listOf(
                        Trigger.BatteryState(mode = BatteryTriggerMode.CHARGING_PLUGGED)
                    ),
                    conditions = listOf(
                        Condition.NetworkBluetooth(type = NetworkConditionType.BLUETOOTH_ENABLED)
                    ),
                    actions = listOf(
                        FlowAction.SetVolumeOrRinger(
                            streamType = AudioStreamType.MEDIA,
                            volumePercent = 85,
                            ringerMode = RingerModeOption.NORMAL
                        ),
                        FlowAction.KeepScreenOn(durationSeconds = 600),
                        FlowAction.SpeakText(text = "رحلة آمنة، تم تفعيل وضع السيارة", languageTag = "ar"),
                        FlowAction.LaunchAppOrUrl(
                            packageName = "com.google.android.apps.maps",
                            appLabel = "خرائط Google"
                        )
                    )
                )
            }
        ),
        MasarTemplate(
            templateId = "tpl_mute_on_app",
            title = "كتم الصوت عند فتح تطبيق معين",
            subtitle = "عند فتح YouTube أو أي تطبيق تختاره، يخفض صوت الوسائط تلقائياً إلى 0% لتجنب الإحراج في الأماكن العامة.",
            category = FlowCategory.APPS_NOTIFICATIONS,
            buildFlow = {
                AutomationFlow(
                    id = UUID.randomUUID().toString(),
                    name = "كتم الصوت عند فتح تطبيق معين",
                    description = "كتم الوسائط تلقائياً لحظة فتح التطبيق المحدد.",
                    category = FlowCategory.APPS_NOTIFICATIONS,
                    isEnabled = true,
                    triggers = listOf(
                        Trigger.AppEvent(
                            packageName = "com.google.android.youtube",
                            appLabel = "YouTube",
                            onLaunch = true
                        )
                    ),
                    conditions = emptyList(),
                    actions = listOf(
                        FlowAction.SetVolumeOrRinger(
                            streamType = AudioStreamType.MEDIA,
                            volumePercent = 0,
                            ringerMode = null
                        )
                    )
                )
            }
        ),
        MasarTemplate(
            templateId = "tpl_shizuku_network_battery",
            title = "أتمتة Shizuku للشبكة والطاقة",
            subtitle = "عند انخفاض البطارية تحت 15% وعدم الشحن: يوقف بيانات الجوال ويفعّل وضع توفير الطاقة عبر Shizuku مع تنبيه صوتي.",
            category = FlowCategory.SYSTEM_SHIZUKU,
            buildFlow = {
                AutomationFlow(
                    id = UUID.randomUUID().toString(),
                    name = "أتمتة Shizuku للشبكة والطاقة",
                    description = "إنقاذ البطارية الحرجة باستخدام أوامر النظام العميقة بدون روت.",
                    category = FlowCategory.SYSTEM_SHIZUKU,
                    isEnabled = true,
                    triggers = listOf(
                        Trigger.BatteryState(mode = BatteryTriggerMode.LEVEL_BELOW, thresholdPercent = 15)
                    ),
                    conditions = emptyList(),
                    actions = listOf(
                        FlowAction.IfElseBlock(
                            condition = Condition.BatteryCheck(
                                requireCharging = false,
                                levelOperator = ComparisonOperator.LESS_OR_EQUAL,
                                thresholdPercent = 15
                            ),
                            thenActions = listOf(
                                FlowAction.ShizukuSystemToggle(command = ShizukuToggleCommand.MOBILE_DATA_DISABLE),
                                FlowAction.ShizukuSystemToggle(command = ShizukuToggleCommand.LOW_POWER_ENABLE),
                                FlowAction.SpeakText(
                                    text = "تنبيه، البطارية وصلت {battery_level} بالمئة وتم تفعيل وضع التوفير",
                                    languageTag = "ar"
                                )
                            ),
                            elseActions = emptyList()
                        )
                    )
                )
            }
        ),
        MasarTemplate(
            templateId = "tpl_volume_screenshot",
            title = "لقطة شاشة بضغطتين على زر خفض الصوت",
            subtitle = "ضغطتان سريعتان على زر خفض الصوت تلتقطان لقطة شاشة فورية بعد لحظة قصيرة.",
            category = FlowCategory.CUSTOM,
            buildFlow = {
                AutomationFlow(
                    id = UUID.randomUUID().toString(),
                    name = "لقطة شاشة بضغطتين على زر الصوت",
                    description = "اختصار مريح لالتقاط الشاشة بيد واحدة عبر إمكانية الوصول.",
                    category = FlowCategory.CUSTOM,
                    isEnabled = true,
                    triggers = listOf(
                        Trigger.VolumeButton(
                            direction = VolumeKeyDirection.VOLUME_DOWN,
                            pressType = VolumeKeyPressType.DOUBLE_PRESS
                        )
                    ),
                    conditions = emptyList(),
                    actions = listOf(
                        FlowAction.WaitDelay(delayMillis = 300L),
                        FlowAction.TakeScreenshot()
                    )
                )
            }
        )
    )
}
