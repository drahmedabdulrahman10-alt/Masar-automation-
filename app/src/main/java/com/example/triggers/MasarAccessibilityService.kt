package com.example.triggers

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.MasarApplication
import com.example.domain.engine.AccessibilityActionBridge
import com.example.domain.engine.AccessibilityBridgeHolder
import com.example.domain.engine.ActionExecutionResult
import com.example.domain.model.VolumeKeyDirection
import com.example.domain.model.VolumeKeyPressType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Masar Accessibility Service powering:
 * - Trigger #5: App Launched / Closed (TYPE_WINDOW_STATE_CHANGED)
 * - Trigger #7: Hardware Volume Buttons Long Press & Double Press (onKeyEvent)
 * - Action #6: Auto-Click by (x, y), text, or viewId
 * - Action #7: System Screenshot (GLOBAL_ACTION_TAKE_SCREENSHOT on API 28+)
 */
class MasarAccessibilityService : AccessibilityService(), AccessibilityActionBridge {

    companion object {
        private const val LONG_PRESS_THRESHOLD_MS = 600L
        private const val DOUBLE_PRESS_WINDOW_MS = 400L

        private val IGNORED_TRANSIENT_PACKAGES = setOf(
            "com.android.systemui",
            "com.google.android.inputmethod.latin",
            "com.samsung.android.honeyboard"
        )
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var currentForegroundPackage: String? = null
    private var longPressJob: Job? = null
    private var keyFilterObserverJob: Job? = null
    private var longPressFiredForCurrentHold: Boolean = false
    private var lastQuickTapKeyCode: Int = -1
    private var lastQuickTapTimeMs: Long = 0L

    private fun dispatcher(): TriggerDispatcher? =
        (applicationContext as? MasarApplication)?.container?.triggerDispatcher

    override fun onServiceConnected() {
        super.onServiceConnected()
        AccessibilityBridgeHolder.attach(this)
        keyFilterObserverJob?.cancel()
        val triggerDispatcher = dispatcher() ?: return
        keyFilterObserverJob = serviceScope.launch {
            combine(
                triggerDispatcher.hasVolumeTriggers,
                triggerDispatcher.hasAppEventTriggers
            ) { enableKeyFilter, enableAppEvents ->
                enableKeyFilter to enableAppEvents
            }
                .distinctUntilChanged()
                .collectLatest { (enableKeyFilter, enableAppEvents) ->
                    runCatching {
                        val info = serviceInfo ?: return@collectLatest
                        val updatedFlags = if (enableKeyFilter) {
                            info.flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
                        } else {
                            info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS.inv()
                        }
                        val updatedEventTypes = if (enableAppEvents) {
                            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                        } else {
                            0
                        }
                        if (info.flags != updatedFlags || info.eventTypes != updatedEventTypes) {
                            info.flags = updatedFlags
                            info.eventTypes = updatedEventTypes
                            serviceInfo = info
                        }
                    }
                }
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        keyFilterObserverJob?.cancel()
        keyFilterObserverJob = null
        AccessibilityBridgeHolder.detach(this)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        keyFilterObserverJob?.cancel()
        AccessibilityBridgeHolder.detach(this)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onInterrupt() {
        longPressJob?.cancel()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val newPkg = event.packageName?.toString()?.trim().orEmpty()
        if (newPkg.isEmpty() || newPkg in IGNORED_TRANSIENT_PACKAGES) return

        val prevPkg = currentForegroundPackage
        if (newPkg == prevPkg) return

        currentForegroundPackage = newPkg
        val triggerDispatcher = dispatcher() ?: return
        if (!triggerDispatcher.canDispatchAppEvents()) return

        if (!prevPkg.isNullOrBlank()) {
            triggerDispatcher.dispatchAppEvent(packageName = prevPkg, launched = false)
        }
        triggerDispatcher.dispatchAppEvent(packageName = newPkg, launched = true)
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event == null) return false
        val triggerDispatcher = dispatcher() ?: return false
        if (!triggerDispatcher.canDispatchVolumeButtons()) return false

        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> VolumeKeyDirection.VOLUME_UP
            KeyEvent.KEYCODE_VOLUME_DOWN -> VolumeKeyDirection.VOLUME_DOWN
            else -> return false
        }

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    longPressFiredForCurrentHold = false
                    longPressJob?.cancel()
                    longPressJob = serviceScope.launch {
                        delay(LONG_PRESS_THRESHOLD_MS)
                        longPressFiredForCurrentHold = true
                        triggerDispatcher.dispatchVolumeButton(direction, VolumeKeyPressType.LONG_PRESS)
                    }
                }
            }

            KeyEvent.ACTION_UP -> {
                longPressJob?.cancel()
                longPressJob = null

                if (!longPressFiredForCurrentHold) {
                    val now = System.currentTimeMillis()
                    if (lastQuickTapKeyCode == event.keyCode &&
                        (now - lastQuickTapTimeMs) <= DOUBLE_PRESS_WINDOW_MS
                    ) {
                        lastQuickTapKeyCode = -1
                        lastQuickTapTimeMs = 0L
                        triggerDispatcher.dispatchVolumeButton(direction, VolumeKeyPressType.DOUBLE_PRESS)
                    } else {
                        lastQuickTapKeyCode = event.keyCode
                        lastQuickTapTimeMs = now
                    }
                }
            }
        }

        // Return false to preserve normal hardware volume adjustment for the user
        return false
    }

    // ---- AccessibilityActionBridge Implementations ----

    override suspend fun tapAt(x: Float, y: Float): ActionExecutionResult = withContext(Dispatchers.Main) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        val completed = withTimeoutOrNull(5_000L) {
            suspendCancellableCoroutine<Boolean> { cont ->
                val dispatched = dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    null
                )
                if (!dispatched && cont.isActive) cont.resume(false)
            }
        }

        when (completed) {
            true -> ActionExecutionResult.Success("تم تنفيذ النقر التلقائي عند (${x.toInt()}, ${y.toInt()}).")
            false -> ActionExecutionResult.Error("تعذر تنفيذ إيماءة النقر عند (${x.toInt()}, ${y.toInt()}).")
            null -> ActionExecutionResult.Warning("انتهت مهلة انتظار استجابة إيماءة النقر.")
        }
    }

    override suspend fun clickNodeByText(targetText: String): ActionExecutionResult = withContext(Dispatchers.Main) {
        val root = rootInActiveWindow
            ?: return@withContext ActionExecutionResult.Error("تعذر قراءة محتوى النافذة النشطة حالياً.")

        val nodes = root.findAccessibilityNodeInfosByText(targetText).orEmpty()
        for (node in nodes) {
            if (performClickOnNodeOrParent(node)) {
                return@withContext ActionExecutionResult.Success("تم النقر على العنصر «$targetText» بنجاح.")
            }
        }
        ActionExecutionResult.Error("لم يتم العثور على عنصر قابل للنقر يحتوي النص «$targetText».")
    }

    override suspend fun clickNodeByViewId(viewId: String): ActionExecutionResult = withContext(Dispatchers.Main) {
        val root = rootInActiveWindow
            ?: return@withContext ActionExecutionResult.Error("تعذر قراءة محتوى النافذة النشطة حالياً.")

        val nodes = root.findAccessibilityNodeInfosByViewId(viewId).orEmpty()
        for (node in nodes) {
            if (performClickOnNodeOrParent(node)) {
                return@withContext ActionExecutionResult.Success("تم النقر على العنصر بمعرّف «$viewId» بنجاح.")
            }
        }
        ActionExecutionResult.Error("لم يتم العثور على عنصر بالمعرّف «$viewId» في الشاشة الحالية.")
    }

    override suspend fun takeScreenshot(): ActionExecutionResult = withContext(Dispatchers.Main) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return@withContext ActionExecutionResult.Error("التقاط الشاشة التلقائي يتطلب أندرويد 9 (API 28) فأحدث.")
        }
        val ok = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        if (ok) {
            ActionExecutionResult.Success("تم إرسال أمر التقاط لقطة الشاشة للنظام بنجاح.")
        } else {
            ActionExecutionResult.Error("رفض النظام تنفيذ أمر التقاط لقطة الشاشة.")
        }
    }

    private fun performClickOnNodeOrParent(startNode: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = startNode
        var hops = 0
        while (current != null && hops < 6) {
            if (current.isClickable && current.isEnabled) {
                if (current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }
            current = current.parent
            hops++
        }
        return false
    }
}
