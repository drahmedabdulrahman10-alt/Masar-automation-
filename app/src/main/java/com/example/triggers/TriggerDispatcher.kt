package com.example.triggers

import com.example.data.repository.FlowRepository
import com.example.data.repository.PreferencesRepository
import com.example.domain.engine.FlowExecutor
import com.example.domain.model.AutomationFlow
import com.example.domain.model.BatteryTriggerMode
import com.example.domain.model.Trigger
import com.example.domain.model.VolumeKeyDirection
import com.example.domain.model.VolumeKeyPressType
import com.example.domain.model.arabicSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

internal data class DispatcherSnapshot(
    val loaded: Boolean = false,
    val engineEnabled: Boolean = true,
    val enabledFlows: List<AutomationFlow> = emptyList(),
    val hasBatteryLevelTriggers: Boolean = false,
    val hasChargingTriggers: Boolean = false,
    val hasWifiTriggers: Boolean = false,
    val hasAppEventTriggers: Boolean = false,
    val hasNotificationTriggers: Boolean = false,
    val hasVolumeTriggers: Boolean = false
) {
    companion object {
        fun from(engineEnabled: Boolean, enabledFlows: List<AutomationFlow>): DispatcherSnapshot {
            if (!engineEnabled) {
                return DispatcherSnapshot(
                    loaded = true,
                    engineEnabled = false,
                    enabledFlows = emptyList()
                )
            }
            var hasBatteryLevel = false
            var hasCharging = false
            var hasWifi = false
            var hasAppEvent = false
            var hasNotification = false
            var hasVolume = false

            for (flow in enabledFlows) {
                for (trigger in flow.triggers) {
                    when (trigger) {
                        is Trigger.BatteryState -> when (trigger.mode) {
                            BatteryTriggerMode.LEVEL_BELOW,
                            BatteryTriggerMode.LEVEL_ABOVE -> hasBatteryLevel = true
                            BatteryTriggerMode.CHARGING_PLUGGED,
                            BatteryTriggerMode.CHARGING_UNPLUGGED -> hasCharging = true
                        }
                        is Trigger.WifiState -> hasWifi = true
                        is Trigger.AppEvent -> hasAppEvent = true
                        is Trigger.NotificationReceived -> hasNotification = true
                        is Trigger.VolumeButton -> hasVolume = true
                        is Trigger.TimeSchedule,
                        is Trigger.Geofence,
                        is Trigger.Manual -> Unit
                    }
                }
            }
            return DispatcherSnapshot(
                loaded = true,
                engineEnabled = true,
                enabledFlows = enabledFlows,
                hasBatteryLevelTriggers = hasBatteryLevel,
                hasChargingTriggers = hasCharging,
                hasWifiTriggers = hasWifi,
                hasAppEventTriggers = hasAppEvent,
                hasNotificationTriggers = hasNotification,
                hasVolumeTriggers = hasVolume
            )
        }
    }
}

/**
 * Central event router matching incoming OS trigger signals against enabled flows,
 * caching active flows in memory for O(1) short-circuiting on high-frequency OS broadcasts,
 * enforcing bounded anti-loop cooldown debouncing, and launching FlowExecutor asynchronously.
 */
class TriggerDispatcher(
    private val flowRepository: FlowRepository,
    private val preferencesRepository: PreferencesRepository,
    private val flowExecutor: FlowExecutor
) {
    companion object {
        private const val DEFAULT_COOLDOWN_MS = 2_000L
        private const val MAX_COOLDOWN_ENTRIES = 256
        private const val COOLDOWN_MAX_AGE_MS = 300_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lastTriggerTimestamps = ConcurrentHashMap<String, Long>()

    @Volatile
    private var snapshot = DispatcherSnapshot()

    private val _hasVolumeTriggers = MutableStateFlow(false)
    val hasVolumeTriggers: StateFlow<Boolean> = _hasVolumeTriggers.asStateFlow()

    private val _hasAppEventTriggers = MutableStateFlow(false)
    val hasAppEventTriggers: StateFlow<Boolean> = _hasAppEventTriggers.asStateFlow()

    private var observerJob: Job? = null

    fun startObserving() {
        if (observerJob?.isActive == true) return
        observerJob = scope.launch {
            combine(
                flowRepository.observeEnabledFlows(),
                preferencesRepository.preferencesFlow
            ) { flows, prefs ->
                DispatcherSnapshot.from(prefs.engineEnabled, flows)
            }
                .distinctUntilChanged()
                .collect { next ->
                    snapshot = next
                    _hasVolumeTriggers.value = next.hasVolumeTriggers
                    _hasAppEventTriggers.value = next.hasAppEventTriggers
                }
        }
    }

    fun stopObserving() {
        observerJob?.cancel()
        observerJob = null
        snapshot = DispatcherSnapshot()
        _hasVolumeTriggers.value = false
        _hasAppEventTriggers.value = false
    }

    fun canDispatchAppEvents(): Boolean {
        val snap = snapshot
        return !snap.loaded || snap.hasAppEventTriggers
    }

    fun canDispatchNotifications(): Boolean {
        val snap = snapshot
        return !snap.loaded || snap.hasNotificationTriggers
    }

    fun canDispatchVolumeButtons(): Boolean {
        val snap = snapshot
        return !snap.loaded || snap.hasVolumeTriggers
    }

    private fun shouldDispatch(
        flowId: String,
        triggerId: String,
        cooldownMs: Long = DEFAULT_COOLDOWN_MS
    ): Boolean {
        val key = "$flowId:$triggerId"
        val now = System.currentTimeMillis()
        val prev = lastTriggerTimestamps[key] ?: 0L
        if (now - prev < cooldownMs) return false
        lastTriggerTimestamps[key] = now
        pruneCooldownsIfNeeded(now = now)
        return true
    }

    internal fun recordCooldownForTest(key: String, timestamp: Long) {
        lastTriggerTimestamps[key] = timestamp
    }

    internal fun cooldownCountForTest(): Int = lastTriggerTimestamps.size

    internal fun hasCooldownForTest(key: String): Boolean = lastTriggerTimestamps.containsKey(key)

    internal fun pruneCooldownsIfNeeded(
        now: Long = System.currentTimeMillis(),
        maxEntries: Int = MAX_COOLDOWN_ENTRIES,
        maxAgeMs: Long = COOLDOWN_MAX_AGE_MS
    ) {
        if (lastTriggerTimestamps.size <= maxEntries) return
        val iterator = lastTriggerTimestamps.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value > maxAgeMs) {
                iterator.remove()
            }
        }
        if (lastTriggerTimestamps.size > maxEntries) {
            val toDrop = lastTriggerTimestamps.entries
                .sortedBy { it.value }
                .take(lastTriggerTimestamps.size - maxEntries)
            for (victim in toDrop) {
                lastTriggerTimestamps.remove(victim.key, victim.value)
            }
        }
    }

    private suspend fun isEngineActive(): Boolean {
        val snap = snapshot
        return if (snap.loaded) snap.engineEnabled else preferencesRepository.getPreferencesOnce().engineEnabled
    }

    private suspend fun resolveActiveFlows(): List<AutomationFlow>? {
        val snap = snapshot
        if (snap.loaded) {
            return if (snap.engineEnabled) snap.enabledFlows else null
        }
        return if (preferencesRepository.getPreferencesOnce().engineEnabled) {
            flowRepository.getEnabledFlowsOnce()
        } else {
            null
        }
    }

    suspend fun dispatchTimeTrigger(flowId: String, triggerId: String) {
        val snap = snapshot
        if (snap.loaded) {
            if (!snap.engineEnabled) return
        } else if (!isEngineActive()) {
            return
        }
        val flow = (if (snap.loaded) snap.enabledFlows.firstOrNull { it.id == flowId } else null)
            ?: flowRepository.getFlowById(flowId)
            ?: return
        if (!flow.isEnabled) return
        val trigger = flow.triggers.filterIsInstance<Trigger.TimeSchedule>()
            .firstOrNull { it.id == triggerId } ?: return
        if (!shouldDispatch(flow.id, trigger.id, cooldownMs = 5_000L)) return

        flowExecutor.executeFlow(
            flow = flow,
            triggerSummary = trigger.arabicSummary(),
            triggerVariables = mapOf("trigger_type" to "time_schedule")
        )
    }

    fun dispatchBatteryLevelChange(previousPercent: Int?, currentPercent: Int, isCharging: Boolean) {
        val snap = snapshot
        if (snap.loaded && !snap.hasBatteryLevelTriggers) return
        scope.launch {
            val enabledFlows = resolveActiveFlows() ?: return@launch
            for (flow in enabledFlows) {
                for (trigger in flow.triggers.filterIsInstance<Trigger.BatteryState>()) {
                    val matched = when (trigger.mode) {
                        BatteryTriggerMode.LEVEL_BELOW -> {
                            val crossedDown = previousPercent == null || previousPercent >= trigger.thresholdPercent
                            currentPercent < trigger.thresholdPercent && crossedDown
                        }
                        BatteryTriggerMode.LEVEL_ABOVE -> {
                            val crossedUp = previousPercent == null || previousPercent <= trigger.thresholdPercent
                            currentPercent > trigger.thresholdPercent && crossedUp
                        }
                        BatteryTriggerMode.CHARGING_PLUGGED,
                        BatteryTriggerMode.CHARGING_UNPLUGGED -> false
                    }
                    if (matched && shouldDispatch(flow.id, trigger.id, cooldownMs = 30_000L)) {
                        launchFlow(
                            flow = flow,
                            triggerSummary = trigger.arabicSummary(),
                            variables = mapOf(
                                "battery_level" to currentPercent.toString(),
                                "is_charging" to isCharging.toString(),
                                "trigger_type" to "battery_level"
                            )
                        )
                    }
                }
            }
        }
    }

    fun dispatchChargingStateChange(isPlugged: Boolean, currentPercent: Int) {
        val snap = snapshot
        if (snap.loaded && !snap.hasChargingTriggers) return
        scope.launch {
            val enabledFlows = resolveActiveFlows() ?: return@launch
            val expectedMode = if (isPlugged) {
                BatteryTriggerMode.CHARGING_PLUGGED
            } else {
                BatteryTriggerMode.CHARGING_UNPLUGGED
            }
            for (flow in enabledFlows) {
                for (trigger in flow.triggers.filterIsInstance<Trigger.BatteryState>()) {
                    if (trigger.mode == expectedMode && shouldDispatch(flow.id, trigger.id, cooldownMs = 3_000L)) {
                        launchFlow(
                            flow = flow,
                            triggerSummary = trigger.arabicSummary(),
                            variables = mapOf(
                                "battery_level" to currentPercent.toString(),
                                "is_charging" to isPlugged.toString(),
                                "trigger_type" to "charging_state"
                            )
                        )
                    }
                }
            }
        }
    }

    fun dispatchWifiStateChange(connected: Boolean, ssid: String?) {
        val snap = snapshot
        if (snap.loaded && !snap.hasWifiTriggers) return
        scope.launch {
            val enabledFlows = resolveActiveFlows() ?: return@launch
            val cleanSsid = ssid?.trim().orEmpty()
            for (flow in enabledFlows) {
                for (trigger in flow.triggers.filterIsInstance<Trigger.WifiState>()) {
                    if (trigger.connected != connected) continue
                    val filter = trigger.ssidFilter?.trim().orEmpty()
                    val ssidMatches = filter.isEmpty() ||
                        (cleanSsid.isNotEmpty() && cleanSsid.equals(filter, ignoreCase = true))
                    if (ssidMatches && shouldDispatch(flow.id, trigger.id, cooldownMs = 5_000L)) {
                        launchFlow(
                            flow = flow,
                            triggerSummary = trigger.arabicSummary(),
                            variables = mapOf(
                                "wifi_connected" to connected.toString(),
                                "wifi_ssid" to cleanSsid,
                                "trigger_type" to "wifi_state"
                            )
                        )
                    }
                }
            }
        }
    }

    suspend fun dispatchGeofenceTransition(
        flowId: String,
        triggerId: String,
        entered: Boolean
    ) {
        val snap = snapshot
        if (snap.loaded) {
            if (!snap.engineEnabled) return
        } else if (!isEngineActive()) {
            return
        }
        val flow = (if (snap.loaded) snap.enabledFlows.firstOrNull { it.id == flowId } else null)
            ?: flowRepository.getFlowById(flowId)
            ?: return
        if (!flow.isEnabled) return
        val trigger = flow.triggers.filterIsInstance<Trigger.Geofence>()
            .firstOrNull { it.id == triggerId } ?: return
        val shouldFire = (entered && trigger.triggerOnEnter) || (!entered && trigger.triggerOnExit)
        if (!shouldFire || !shouldDispatch(flow.id, trigger.id, cooldownMs = 15_000L)) return

        flowExecutor.executeFlow(
            flow = flow,
            triggerSummary = trigger.arabicSummary(),
            triggerVariables = mapOf(
                "geofence_name" to trigger.placeName,
                "geofence_event" to if (entered) "enter" else "exit",
                "trigger_type" to "geofence"
            )
        )
    }

    fun dispatchAppEvent(packageName: String, launched: Boolean) {
        if (packageName.isBlank()) return
        val snap = snapshot
        if (snap.loaded && !snap.hasAppEventTriggers) return
        scope.launch {
            val enabledFlows = resolveActiveFlows() ?: return@launch
            for (flow in enabledFlows) {
                for (trigger in flow.triggers.filterIsInstance<Trigger.AppEvent>()) {
                    val matchesPkg = trigger.packageName.equals(packageName, ignoreCase = true)
                    if (matchesPkg && trigger.onLaunch == launched && shouldDispatch(flow.id, trigger.id)) {
                        launchFlow(
                            flow = flow,
                            triggerSummary = trigger.arabicSummary(),
                            variables = mapOf(
                                "app_package" to packageName,
                                "app_event" to if (launched) "launch" else "close",
                                "trigger_type" to "app_event"
                            )
                        )
                    }
                }
            }
        }
    }

    fun dispatchNotificationReceived(packageName: String, title: String, text: String) {
        val snap = snapshot
        if (snap.loaded && !snap.hasNotificationTriggers) return
        scope.launch {
            val enabledFlows = resolveActiveFlows() ?: return@launch
            for (flow in enabledFlows) {
                for (trigger in flow.triggers.filterIsInstance<Trigger.NotificationReceived>()) {
                    val pkgFilter = trigger.packageNameFilter?.trim().orEmpty()
                    val titleKw = trigger.titleKeyword?.trim().orEmpty()
                    val textKw = trigger.textKeyword?.trim().orEmpty()

                    val pkgMatches = pkgFilter.isEmpty() || pkgFilter.equals(packageName, ignoreCase = true)
                    val titleMatches = titleKw.isEmpty() || title.contains(titleKw, ignoreCase = true)
                    val textMatches = textKw.isEmpty() || text.contains(textKw, ignoreCase = true)

                    if (pkgMatches && titleMatches && textMatches && shouldDispatch(flow.id, trigger.id, cooldownMs = 1_000L)) {
                        launchFlow(
                            flow = flow,
                            triggerSummary = trigger.arabicSummary(),
                            variables = mapOf(
                                "notif_package" to packageName,
                                "notif_title" to title,
                                "notif_text" to text,
                                "trigger_type" to "notification_received"
                            )
                        )
                        // A single notification should run a flow only once even if several triggers match.
                        break
                    }
                }
            }
        }
    }

    fun dispatchVolumeButton(direction: VolumeKeyDirection, pressType: VolumeKeyPressType) {
        val snap = snapshot
        if (snap.loaded && !snap.hasVolumeTriggers) return
        scope.launch {
            val enabledFlows = resolveActiveFlows() ?: return@launch
            for (flow in enabledFlows) {
                for (trigger in flow.triggers.filterIsInstance<Trigger.VolumeButton>()) {
                    if (trigger.direction == direction &&
                        trigger.pressType == pressType &&
                        shouldDispatch(flow.id, trigger.id, cooldownMs = 1_500L)
                    ) {
                        launchFlow(
                            flow = flow,
                            triggerSummary = trigger.arabicSummary(),
                            variables = mapOf(
                                "volume_key" to direction.name.lowercase(),
                                "press_type" to pressType.name.lowercase(),
                                "trigger_type" to "volume_button"
                            )
                        )
                    }
                }
            }
        }
    }

    private fun launchFlow(
        flow: AutomationFlow,
        triggerSummary: String,
        variables: Map<String, String>
    ) {
        scope.launch {
            flowExecutor.executeFlow(
                flow = flow,
                triggerSummary = triggerSummary,
                triggerVariables = variables
            )
        }
    }
}
