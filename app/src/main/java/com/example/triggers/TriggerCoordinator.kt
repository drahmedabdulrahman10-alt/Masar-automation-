package com.example.triggers

import android.content.Context
import com.example.data.repository.FlowRepository
import com.example.data.repository.PreferencesRepository
import com.example.domain.model.AutomationFlow
import com.example.domain.model.BatteryTriggerMode
import com.example.domain.model.Trigger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Coordinates all background trigger registrations cleanly:
 * - Syncs exact alarms via AlarmScheduler
 * - Syncs geofences via GeofenceManager
 * - Starts/stops lightweight MasarForegroundService with ONLY the specific Battery / Charging / Wi-Fi listeners actually used
 */
class TriggerCoordinator(
    private val context: Context,
    private val flowRepository: FlowRepository,
    private val preferencesRepository: PreferencesRepository,
    private val alarmScheduler: AlarmScheduler,
    private val geofenceManager: GeofenceManager
) {
    companion object {
        internal data class ForegroundRequirements(
            val activeFlowCount: Int,
            val needsBatteryLevel: Boolean,
            val needsCharging: Boolean,
            val needsWifi: Boolean
        ) {
            val requiresService: Boolean get() = activeFlowCount > 0
        }

        internal fun computeForegroundRequirements(
            enabledFlows: List<AutomationFlow>,
            engineEnabled: Boolean
        ): ForegroundRequirements {
            if (!engineEnabled) {
                return ForegroundRequirements(
                    activeFlowCount = 0,
                    needsBatteryLevel = false,
                    needsCharging = false,
                    needsWifi = false
                )
            }
            var activeFlowCount = 0
            var needsBatteryLevel = false
            var needsCharging = false
            var needsWifi = false

            for (flow in enabledFlows) {
                var flowUsesForeground = false
                for (trigger in flow.triggers) {
                    when (trigger) {
                        is Trigger.BatteryState -> {
                            flowUsesForeground = true
                            when (trigger.mode) {
                                BatteryTriggerMode.LEVEL_BELOW,
                                BatteryTriggerMode.LEVEL_ABOVE -> needsBatteryLevel = true
                                BatteryTriggerMode.CHARGING_PLUGGED,
                                BatteryTriggerMode.CHARGING_UNPLUGGED -> needsCharging = true
                            }
                        }
                        is Trigger.WifiState -> {
                            flowUsesForeground = true
                            needsWifi = true
                        }
                        is Trigger.TimeSchedule,
                        is Trigger.Geofence,
                        is Trigger.AppEvent,
                        is Trigger.NotificationReceived,
                        is Trigger.VolumeButton,
                        is Trigger.Manual -> Unit
                    }
                }
                if (flowUsesForeground) activeFlowCount++
            }

            return ForegroundRequirements(
                activeFlowCount = activeFlowCount,
                needsBatteryLevel = needsBatteryLevel,
                needsCharging = needsCharging,
                needsWifi = needsWifi
            )
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var observing = false

    fun startObserving() {
        if (observing) return
        observing = true
        scope.launch {
            combine(
                flowRepository.observeEnabledFlows(),
                preferencesRepository.preferencesFlow
            ) { enabledFlows, prefs ->
                enabledFlows to prefs.engineEnabled
            }
                .distinctUntilChanged()
                .collect { (enabledFlows, engineEnabled) ->
                    applySync(enabledFlows, engineEnabled)
                }
        }
    }

    suspend fun syncNow() {
        val enabledFlows = flowRepository.getEnabledFlowsOnce()
        val engineEnabled = preferencesRepository.getPreferencesOnce().engineEnabled
        applySync(enabledFlows, engineEnabled)
    }

    private fun applySync(enabledFlows: List<AutomationFlow>, engineEnabled: Boolean) {
        alarmScheduler.syncAllAlarms(enabledFlows, engineEnabled)
        geofenceManager.syncAllGeofences(enabledFlows, engineEnabled)

        val req = computeForegroundRequirements(enabledFlows, engineEnabled)
        if (req.requiresService) {
            MasarForegroundService.start(
                context = context,
                activeFlowCount = req.activeFlowCount,
                needsBatteryLevel = req.needsBatteryLevel,
                needsCharging = req.needsCharging,
                needsWifi = req.needsWifi
            )
        } else {
            MasarForegroundService.stop(context)
        }
    }
}
