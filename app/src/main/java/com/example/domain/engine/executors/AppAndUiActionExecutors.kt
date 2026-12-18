package com.example.domain.engine.executors

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.example.domain.engine.AccessibilityBridgeHolder
import com.example.domain.engine.ActionExecutionResult
import com.example.domain.engine.ExecutionContext
import com.example.domain.model.FlowAction
import com.example.domain.model.UiInteractionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Action #5: Launch an installed app by package name or open a URL / deep link.
 */
class LaunchAppOrUrlExecutor(private val context: Context) {

    fun execute(
        action: FlowAction.LaunchAppOrUrl,
        execContext: ExecutionContext
    ): ActionExecutionResult {
        val rawUrl = action.urlOrDeepLink?.let { execContext.interpolate(it).trim() }.orEmpty()
        if (rawUrl.isNotEmpty()) {
            val uri = runCatching { Uri.parse(rawUrl) }.getOrNull()
            if (uri == null || uri.scheme.isNullOrBlank()) {
                return ActionExecutionResult.Error("الرابط غير صالح: «$rawUrl»")
            }
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return runCatching {
                context.startActivity(intent)
                ActionExecutionResult.Success("تم فتح الرابط: $rawUrl")
            }.getOrElse {
                ActionExecutionResult.Error("تعذر فتح الرابط (لا يوجد تطبيق يدعمه): $rawUrl")
            }
        }

        val pkg = action.packageName?.let { execContext.interpolate(it).trim() }.orEmpty()
        if (pkg.isEmpty()) {
            return ActionExecutionResult.Error("لم يتم تحديد حزمة تطبيق أو رابط للفتح.")
        }

        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return ActionExecutionResult.Error("التطبيق ($pkg) غير مثبّت أو لا يحتوي على واجهة تشغيل.")

        return runCatching {
            context.startActivity(launchIntent)
            val label = action.appLabel.ifBlank { pkg }
            ActionExecutionResult.Success("تم تشغيل تطبيق $label.")
        }.getOrElse {
            ActionExecutionResult.Error("فشل فتح التطبيق $pkg: ${it.localizedMessage ?: "خطأ"}")
        }
    }
}

/**
 * Action #6: Perform auto-click at (x, y) or click a UI node by text / viewId via AccessibilityService.
 */
class UiInteractionExecutor {

    suspend fun execute(
        action: FlowAction.UiInteraction,
        execContext: ExecutionContext
    ): ActionExecutionResult {
        val bridge = AccessibilityBridgeHolder.current()
            ?: return ActionExecutionResult.Error("خدمة «إمكانية الوصول» لمسار غير مفعّلة. فعّلها من الإعدادات لتنفيذ النقر التلقائي.")

        return when (action.mode) {
            UiInteractionMode.TAP_COORDINATES -> {
                if (action.x < 0f || action.y < 0f) {
                    ActionExecutionResult.Error("إحداثيات النقر غير صالحة (${action.x}, ${action.y}).")
                } else {
                    bridge.tapAt(action.x, action.y)
                }
            }

            UiInteractionMode.CLICK_BY_TEXT -> {
                val target = action.targetText?.let { execContext.interpolate(it).trim() }.orEmpty()
                if (target.isEmpty()) {
                    ActionExecutionResult.Error("لم يتم تحديد نص العنصر المطلوب النقر عليه.")
                } else {
                    bridge.clickNodeByText(target)
                }
            }

            UiInteractionMode.CLICK_BY_VIEW_ID -> {
                val viewId = action.targetViewId?.let { execContext.interpolate(it).trim() }.orEmpty()
                if (viewId.isEmpty()) {
                    ActionExecutionResult.Error("لم يتم تحديد معرّف العنصر (View ID).")
                } else {
                    bridge.clickNodeByViewId(viewId)
                }
            }
        }
    }
}

/**
 * Action #7: Take system screenshot via AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT (API 28+).
 */
class TakeScreenshotExecutor {

    suspend fun execute(): ActionExecutionResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return ActionExecutionResult.Error("التقاط لقطة الشاشة التلقائي يتطلب أندرويد 9 (API 28) فأحدث.")
        }
        val bridge = AccessibilityBridgeHolder.current()
            ?: return ActionExecutionResult.Error("خدمة «إمكانية الوصول» لمسار غير مفعّلة. فعّلها من الإعدادات لالتقاط الشاشة.")

        return bridge.takeScreenshot()
    }
}

/**
 * Action #8: Set custom text to system clipboard or clear it.
 */
class ClipboardExecutor(private val context: Context) {

    suspend fun execute(
        action: FlowAction.ClipboardControl,
        execContext: ExecutionContext
    ): ActionExecutionResult = withContext(Dispatchers.Main) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
            ?: return@withContext ActionExecutionResult.Error("خدمة الحافظة غير متوفرة.")

        runCatching {
            if (action.clearClipboard) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    clipboard.clearPrimaryClip()
                } else {
                    clipboard.setPrimaryClip(ClipData.newPlainText("masar_clear", ""))
                }
                ActionExecutionResult.Success("تم مسح محتوى الحافظة بنجاح.")
            } else {
                val resolved = execContext.interpolate(action.text)
                clipboard.setPrimaryClip(ClipData.newPlainText("masar_clip", resolved))
                ActionExecutionResult.Success("تم نسخ النص إلى الحافظة («${resolved.take(36)}»).")
            }
        }.getOrElse {
            ActionExecutionResult.Error("تعذر تعديل الحافظة: ${it.localizedMessage ?: "خطأ"}")
        }
    }
}
