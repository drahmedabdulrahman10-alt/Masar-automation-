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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Central event router matching incoming OS trigger signals against enabled flows,
 * enforcing anti-loop cooldown debouncing, and launching FlowExecutor asynchronously.
 */
class TriggerDispatcher(
    private val flowRepository: FlowRepository,
    private val preferencesRepository: PreferencesRepository,
    private val flowExecutor: FlowExecutor
) {
    companion object {
        private const val DEFAULT_COOLDOWN_MS = 2_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lastTriggerTimestamps = ConcurrentHashMap<String, Long>()

    private fun shouldDispatch(flowId: String, triggerId: String, cooldownMs: Long = DEFAULT_COOLDOWN_MS): Boolean {
        val key = "$flowId:$triggerId"
        val now = System.currentTimeMillis()
        val prev = lastTriggerTimestamps[key] ?: 0L
        if (now - prev < cooldownMs) return false
        lastTriggerTimestamps[key] = now
        return true
    }

    private suspend fun isEngineActive(): Boolean =
        preferencesRepository.getPreferencesOnce().engineEnabled

    suspend fun dispatchTimeTrigger(flowId: String, triggerId: String) {
        if (!isEngineActive()) return
        val flow = flowRepository.getFlowById(flowId) ?: return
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
        scope.launch {
            if (!isEngineActive()) return@launch
            val enabledFlows = flowRepository.getEnabledFlowsOnce()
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
        scope.launch {
            if (!isEngineActive()) return@launch
            val enabledFlows = flowRepository.getEnabledFlowsOnce()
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
        scope.launch {
            if (!isEngineActive()) return@launch
            val cleanSsid = ssid?.trim().orEmpty()
            val enabledFlows = flowRepository.getEnabledFlowsOnce()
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
        if (!isEngineActive()) return
        val flow = flowRepository.getFlowById(flowId) ?: return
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
        scope.launch {
            if (!isEngineActive()) return@launch
            val enabledFlows = flowRepository.getEnabledFlowsOnce()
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
        scope.launch {
            if (!isEngineActive()) return@launch
            val enabledFlows = flowRepository.getEnabledFlowsOnce()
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
                    }
                }
            }
        }
    }

    fun dispatchVolumeButton(direction: VolumeKeyDirection, pressType: VolumeKeyPressType) {
        scope.launch {
            if (!isEngineActive()) return@launch
            val enabledFlows = flowRepository.getEnabledFlowsOnce()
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
