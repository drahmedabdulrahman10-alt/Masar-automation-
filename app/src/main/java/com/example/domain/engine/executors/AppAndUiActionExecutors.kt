package com.example.domain.engine.executors

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.MainActivity
import com.example.MasarApplication
import com.example.R
import com.example.domain.engine.AccessibilityBridgeHolder
import com.example.domain.engine.ActionExecutionResult
import com.example.domain.engine.ExecutionContext
import com.example.domain.model.FlowAction
import com.example.domain.model.UiInteractionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * Action #5: Launch an installed app by package name or open a URL / deep link.
 *
 * Android 10+ blocks activity starts from the background (BAL). Strategy:
 *  1. Direct launch when allowed: our app is visible/foreground, or "display over other apps" (SYSTEM_ALERT_WINDOW) is granted.
 *  2. Otherwise a high-priority notification (with full-screen intent when permitted) whose tap opens the target.
 * The execution log reflects what REALLY happened (Success = launched, Warning = only notified, Error = nothing).
 */
class LaunchAppOrUrlExecutor(
    private val context: Context,
    private val isForegroundOrOverlayAllowed: () -> Boolean = { defaultCanLaunchDirectly(context) }
) {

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
            return launchOrNotify(
                intent = intent,
                title = "افتح الرابط",
                targetDescription = rawUrl,
                successDetail = "تم فتح الرابط: $rawUrl"
            )
        }

        val pkg = action.packageName?.let { execContext.interpolate(it).trim() }.orEmpty()
        if (pkg.isEmpty()) {
            return ActionExecutionResult.Error("لم يتم تحديد حزمة تطبيق أو رابط للفتح.")
        }

        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return ActionExecutionResult.Error("التطبيق ($pkg) غير مثبّت أو لا يحتوي على واجهة تشغيل.")

        val label = action.appLabel.ifBlank { pkg }
        return launchOrNotify(
            intent = launchIntent,
            title = "افتح $label",
            targetDescription = label,
            successDetail = "تم تشغيل تطبيق $label."
        )
    }

    /** True when the system lets us start activities right now (visible app, or overlay permission). */
    internal fun canLaunchDirectly(): Boolean = isForegroundOrOverlayAllowed()

    private fun launchOrNotify(
        intent: Intent,
        title: String,
        targetDescription: String,
        successDetail: String
    ): ActionExecutionResult {
        if (canLaunchDirectly()) {
            return try {
                context.startActivity(intent)
                ActionExecutionResult.Success(successDetail)
            } catch (_: ActivityNotFoundException) {
                ActionExecutionResult.Error("تعذر فتح «$targetDescription» (لا يوجد تطبيق متوافق مثبّت).")
            } catch (_: Throwable) {
                // Direct launch failed or blocked (e.g. BAL restriction): fall through to the notification fallback.
                postLaunchNotification(intent, title, targetDescription)
            }
        }
        return postLaunchNotification(intent, title, targetDescription)
    }

    @SuppressLint("MissingPermission") // guarded by areNotificationsEnabled() + SecurityException catch
    private fun postLaunchNotification(
        intent: Intent,
        title: String,
        targetDescription: String
    ): ActionExecutionResult {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) {
            return ActionExecutionResult.Error(
                "منع النظام الفتح من الخلفية ولا يمكن إرسال إشعار بديل (إشعارات مسار معطّلة). " +
                    "فعّل «العرض فوق التطبيقات الأخرى» أو إشعارات مسار من الإعدادات."
            )
        }
        val pending = PendingIntent.getActivity(
            context,
            targetDescription.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, MasarApplication.CHANNEL_LAUNCH_ID)
            .setSmallIcon(R.drawable.ic_masar_tile)
            .setContentTitle(title)
            .setContentText("اضغط لفتح $targetDescription (منع أندرويد الفتح التلقائي من الخلفية)")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(pending)
            .setAutoCancel(true)
        val canFullScreen = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true
        if (canFullScreen) builder.setFullScreenIntent(pending, true)

        return try {
            nm.notify(NOTIFICATION_ID_BASE + (targetDescription.hashCode() and 0xFFFF), builder.build())
            ActionExecutionResult.Warning(
                "منع النظام فتح «$targetDescription» مباشرةً من الخلفية، فتم إرسال إشعار عاجل للضغط عليه. " +
                    "لتفعيل الفتح المباشر امنح «العرض فوق التطبيقات الأخرى»."
            )
        } catch (e: SecurityException) {
            ActionExecutionResult.Error("تعذر فتح «$targetDescription» من الخلفية وتعذر إرسال الإشعار البديل: ${e.localizedMessage}")
        }
    }

    internal companion object {
        private const val NOTIFICATION_ID_BASE = 52_000

        internal fun defaultCanLaunchDirectly(context: Context): Boolean {
            if (Settings.canDrawOverlays(context)) return true
            val am = context.getSystemService(ActivityManager::class.java) ?: return false
            val info = ActivityManager.RunningAppProcessInfo()
            ActivityManager.getMyMemoryState(info)
            // IMPORTANCE_FOREGROUND == our UI is on screen; foreground *service* alone does NOT lift the BAL restriction.
            return info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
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

/**
 * Action #12: Post a customizable local notification with variable interpolation and priority choice.
 */
class SendNotificationExecutor(private val context: Context) {

    @SuppressLint("MissingPermission") // guarded by areNotificationsEnabled() + SecurityException catch
    fun execute(
        action: FlowAction.SendNotification,
        execContext: ExecutionContext
    ): ActionExecutionResult {
        val resolvedTitle = execContext.interpolate(action.title).trim().ifBlank { "تنبيه من مسار" }
        val resolvedMessage = execContext.interpolate(action.message).trim()
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) {
            return ActionExecutionResult.Warning(
                "إشعارات تطبيق «مسار» معطّلة من إعدادات النظام؛ لم يتم عرض الإشعار."
            )
        }

        val notifId = CUSTOM_NOTIFICATION_ID_BASE + (notificationCounter.incrementAndGet() and 0x3FFF)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val channelId = if (action.highPriority) {
            MasarApplication.CHANNEL_LAUNCH_ID
        } else {
            MasarApplication.CHANNEL_ALERTS_ID
        }
        val priority = if (action.highPriority) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_DEFAULT
        }

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_masar_tile)
            .setContentTitle(resolvedTitle)
            .setContentText(resolvedMessage)
            .setStyle(NotificationCompat.BigTextStyle().bigText(resolvedMessage))
            .setPriority(priority)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()

        return try {
            nm.notify(notifId, notification)
            ActionExecutionResult.Success("تم إرسال الإشعار «${resolvedTitle.take(32)}».")
        } catch (e: SecurityException) {
            ActionExecutionResult.Error("تعذر إرسال الإشعار: ${e.localizedMessage ?: "صلاحية مفقودة"}")
        }
    }

    private companion object {
        private const val CUSTOM_NOTIFICATION_ID_BASE = 62_000
        private val notificationCounter = AtomicInteger(0)
    }
}
