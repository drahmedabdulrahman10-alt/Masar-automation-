package com.example.triggers

import android.content.Context
import com.example.data.repository.FlowRepository
import com.example.data.repository.PreferencesRepository
import com.example.domain.model.AutomationFlow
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
 * - Starts/stops lightweight MasarForegroundService ONLY when enabled flows need Battery or Wi-Fi listeners
 */
class TriggerCoordinator(
    private val context: Context,
    private val flowRepository: FlowRepository,
    private val preferencesRepository: PreferencesRepository,
    private val alarmScheduler: AlarmScheduler,
    private val geofenceManager: GeofenceManager
) {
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

        val foregroundRequiringFlows = if (engineEnabled) {
            enabledFlows.filter { flow ->
                flow.triggers.any { it is Trigger.BatteryState || it is Trigger.WifiState }
            }
        } else {
            emptyList()
        }

        if (foregroundRequiringFlows.isNotEmpty()) {
            MasarForegroundService.start(context, foregroundRequiringFlows.size)
        } else {
            MasarForegroundService.stop(context)
        }
    }
}
