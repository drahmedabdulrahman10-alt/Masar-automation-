package com.example.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Polymorphic Actions ("نفّذ...") covering all 11 device/system actions
 * plus Wait/Delay, Variable mutation, If/Else branching, and Loops.
 */
@Serializable
sealed interface FlowAction {
    val id: String

    /** 1. Volume & Ringer Mode */
    @Serializable
    @SerialName("volume_ringer")
    data class SetVolumeOrRinger(
        override val id: String = UUID.randomUUID().toString(),
        val streamType: AudioStreamType? = AudioStreamType.MEDIA,
        val volumePercent: Int? = 50,
        val ringerMode: RingerModeOption? = null
    ) : FlowAction

    /** 2. Do Not Disturb (DND) */
    @Serializable
    @SerialName("dnd")
    data class SetDoNotDisturb(
        override val id: String = UUID.randomUUID().toString(),
        val enabled: Boolean = true,
        val allowAlarmsOnly: Boolean = true
    ) : FlowAction

    /** 3. Keep Screen On (safe time-limited WakeLock) */
    @Serializable
    @SerialName("keep_screen_on")
    data class KeepScreenOn(
        override val id: String = UUID.randomUUID().toString(),
        val durationSeconds: Int = 60,
        val releaseEarly: Boolean = false
    ) : FlowAction

    /** 4. Text-to-Speech (TTS) */
    @Serializable
    @SerialName("tts")
    data class SpeakText(
        override val id: String = UUID.randomUUID().toString(),
        val text: String = "تم تشغيل المهمة",
        val languageTag: String = "ar",
        val speechRate: Float = 1.0f
    ) : FlowAction

    /** 5. Launch App / Open URL / Deep Link */
    @Serializable
    @SerialName("launch_app_url")
    data class LaunchAppOrUrl(
        override val id: String = UUID.randomUUID().toString(),
        val packageName: String? = null,
        val appLabel: String = "",
        val urlOrDeepLink: String? = null
    ) : FlowAction

    /** 6. Auto-Click & UI Interaction (via AccessibilityService) */
    @Serializable
    @SerialName("ui_interaction")
    data class UiInteraction(
        override val id: String = UUID.randomUUID().toString(),
        val mode: UiInteractionMode = UiInteractionMode.CLICK_BY_TEXT,
        val x: Float = 540f,
        val y: Float = 1200f,
        val targetText: String? = null,
        val targetViewId: String? = null
    ) : FlowAction

    /** 7. Take Screenshot (via AccessibilityService API 28+) */
    @Serializable
    @SerialName("take_screenshot")
    data class TakeScreenshot(
        override val id: String = UUID.randomUUID().toString()
    ) : FlowAction

    /** 8. Clipboard Control */
    @Serializable
    @SerialName("clipboard")
    data class ClipboardControl(
        override val id: String = UUID.randomUUID().toString(),
        val clearClipboard: Boolean = false,
        val text: String = ""
    ) : FlowAction

    /** 9. HTTP Request / Webhook */
    @Serializable
    @SerialName("http_request")
    data class HttpRequest(
        override val id: String = UUID.randomUUID().toString(),
        val url: String = "https://",
        val method: HttpMethod = HttpMethod.POST,
        val headers: Map<String, String> = emptyMap(),
        val jsonBody: String? = null,
        val responseVariableName: String? = null,
        val responseJsonPath: String? = null
    ) : FlowAction

    /** 10. Write / Append to Local File (app-scoped or SAF) */
    @Serializable
    @SerialName("write_file")
    data class WriteLocalFile(
        override val id: String = UUID.randomUUID().toString(),
        val fileName: String = "masar_notes.txt",
        val contentTemplate: String = "{notif_title}: {notif_text}",
        val append: Boolean = true,
        val includeTimestamp: Boolean = true,
        val safFileUri: String? = null
    ) : FlowAction

    /** 11. Deep System Toggles via Shizuku */
    @Serializable
    @SerialName("shizuku_toggle")
    data class ShizukuSystemToggle(
        override val id: String = UUID.randomUUID().toString(),
        val command: ShizukuToggleCommand = ShizukuToggleCommand.WIFI_DISABLE,
        val customShellCommand: String? = null
    ) : FlowAction

    /** 12. Custom Local Notification */
    @Serializable
    @SerialName("send_notification")
    data class SendNotification(
        override val id: String = UUID.randomUUID().toString(),
        val title: String = "تنبيه من مسار",
        val message: String = "{flow_name}",
        val highPriority: Boolean = false
    ) : FlowAction

    /** B.5 Non-blocking Coroutine Wait / Delay */
    @Serializable
    @SerialName("wait_delay")
    data class WaitDelay(
        override val id: String = UUID.randomUUID().toString(),
        val delayMillis: Long = 3_000L
    ) : FlowAction

    /** B.6 Set Persistent or Local Variable */
    @Serializable
    @SerialName("set_variable")
    data class SetVariable(
        override val id: String = UUID.randomUUID().toString(),
        val name: String = "my_var",
        val valueTemplate: String = "",
        val type: VariableType = VariableType.STRING,
        val persistent: Boolean = true,
        val operation: VariableOperation = VariableOperation.SET
    ) : FlowAction

    /** B.6 Conditional If / Else Branch */
    @Serializable
    @SerialName("if_else")
    data class IfElseBlock(
        override val id: String = UUID.randomUUID().toString(),
        val condition: Condition,
        val thenActions: List<FlowAction> = emptyList(),
        val elseActions: List<FlowAction> = emptyList()
    ) : FlowAction

    /** B.6 Repeat Loop Block */
    @Serializable
    @SerialName("loop")
    data class LoopBlock(
        override val id: String = UUID.randomUUID().toString(),
        val repeatCount: Int = 2,
        val actions: List<FlowAction> = emptyList()
    ) : FlowAction
}

fun FlowAction.requiredBadges(): Set<RequiredPermissionBadge> = when (this) {
    is FlowAction.SetDoNotDisturb -> setOf(RequiredPermissionBadge.DND_ACCESS)
    is FlowAction.UiInteraction -> setOf(RequiredPermissionBadge.ACCESSIBILITY)
    is FlowAction.TakeScreenshot -> setOf(RequiredPermissionBadge.ACCESSIBILITY)
    is FlowAction.ShizukuSystemToggle -> setOf(RequiredPermissionBadge.SHIZUKU)
    is FlowAction.SendNotification -> setOf(RequiredPermissionBadge.POST_NOTIFICATIONS)
    is FlowAction.IfElseBlock -> buildSet {
        addAll(condition.requiredBadges())
        thenActions.forEach { addAll(it.requiredBadges()) }
        elseActions.forEach { addAll(it.requiredBadges()) }
    }
    is FlowAction.LoopBlock -> buildSet {
        actions.forEach { addAll(it.requiredBadges()) }
    }
    else -> emptySet()
}

fun FlowAction.arabicSummary(): String = when (this) {
    is FlowAction.SetVolumeOrRinger -> buildList {
        ringerMode?.let { add("وضع الرنين: ${it.arabicLabel}") }
        if (streamType != null && volumePercent != null) {
            add("صوت ${streamType.arabicLabel} إلى $volumePercent%")
        }
    }.joinToString(" • ").ifBlank { "ضبط الصوت" }

    is FlowAction.SetDoNotDisturb -> if (enabled) {
        if (allowAlarmsOnly) "تفعيل عدم الإزعاج (السماح بالمنبه)" else "تفعيل عدم الإزعاج الكامل"
    } else {
        "إيقاف عدم الإزعاج"
    }

    is FlowAction.KeepScreenOn -> if (releaseEarly) {
        "إلغاء إبقاء الشاشة مضيئة"
    } else {
        "إبقاء الشاشة مضيئة لمدة $durationSeconds ثانية"
    }

    is FlowAction.SpeakText -> "نطق نص: «${text.take(32)}»"

    is FlowAction.LaunchAppOrUrl -> when {
        !urlOrDeepLink.isNullOrBlank() -> "فتح رابط: ${urlOrDeepLink.take(36)}"
        !packageName.isNullOrBlank() -> "فتح تطبيق ${appLabel.ifBlank { packageName }}"
        else -> "فتح تطبيق أو رابط"
    }

    is FlowAction.UiInteraction -> when (mode) {
        UiInteractionMode.TAP_COORDINATES -> "نقر تلقائي عند (${x.toInt()}, ${y.toInt()})"
        UiInteractionMode.CLICK_BY_TEXT -> "نقر على النص «${targetText.orEmpty()}»"
        UiInteractionMode.CLICK_BY_VIEW_ID -> "نقر على المعرّف «${targetViewId.orEmpty()}»"
    }

    is FlowAction.TakeScreenshot -> "التقاط لقطة شاشة"

    is FlowAction.ClipboardControl -> if (clearClipboard) {
        "مسح الحافظة"
    } else {
        "نسخ إلى الحافظة: «${text.take(28)}»"
    }

    is FlowAction.HttpRequest -> {
        val pathNote = responseJsonPath?.takeIf { it.isNotBlank() }?.let { " [$it]" }.orEmpty()
        "طلب ${method.value} إلى ${url.take(32)}$pathNote"
    }

    is FlowAction.WriteLocalFile -> {
        val op = if (append) "إضافة إلى ملف" else "كتابة ملف"
        val target = if (!safFileUri.isNullOrBlank()) "«$fileName» (SAF)" else "«$fileName»"
        "$op $target"
    }

    is FlowAction.ShizukuSystemToggle -> if (command == ShizukuToggleCommand.CUSTOM_SHELL) {
        "Shizuku: ${customShellCommand.orEmpty().take(28)}"
    } else {
        "Shizuku: ${command.arabicLabel}"
    }

    is FlowAction.SendNotification -> "إشعار: «${title.take(24)}» — ${message.take(28)}"

    is FlowAction.WaitDelay -> {
        val secs = delayMillis / 1000.0
        if (delayMillis >= 1000L && delayMillis % 1000L == 0L) {
            "انتظار ${delayMillis / 1000L} ثانية"
        } else {
            "انتظار ${"%.1f".format(secs)} ثانية"
        }
    }

    is FlowAction.SetVariable -> {
        val scope = if (persistent) "متغير دائم" else "متغير محلي"
        when (operation) {
            VariableOperation.SET -> "تعيين $scope {$name} = «$valueTemplate»"
            VariableOperation.INCREMENT -> "زيادة $scope {$name} بمقدار «${valueTemplate.ifBlank { "1" }}»"
            VariableOperation.DECREMENT -> "إنقاص $scope {$name} بمقدار «${valueTemplate.ifBlank { "1" }}»"
            VariableOperation.APPEND -> "إلحاق «${valueTemplate.take(24)}» إلى $scope {$name}"
        }
    }

    is FlowAction.IfElseBlock -> if (elseActions.isEmpty()) {
        "إذا تحقق (${condition.arabicSummary()}) ← ${thenActions.size} إجراء"
    } else {
        "إذا تحقق (${condition.arabicSummary()}) ← ${thenActions.size} إجراء / وإلا ${elseActions.size}"
    }

    is FlowAction.LoopBlock -> "تكرار $repeatCount مرات (${actions.size} إجراء)"
}
