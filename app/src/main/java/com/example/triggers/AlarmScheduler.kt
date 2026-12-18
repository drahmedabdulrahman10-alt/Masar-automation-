package com.example.triggers

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.MasarApplication
import com.example.domain.model.AutomationFlow
import com.example.domain.model.Trigger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/**
 * Trigger #1 Scheduler: manages exact recurring alarms via Android AlarmManager.
 */
class AlarmScheduler(private val context: Context) {

    companion object {
        const val ACTION_MASAR_ALARM = "com.example.masar.ACTION_SCHEDULED_TRIGGER"
        const val EXTRA_FLOW_ID = "extra_flow_id"
        const val EXTRA_TRIGGER_ID = "extra_trigger_id"
        private const val PREFS_NAME = "masar_scheduled_alarms"
        private const val KEY_ACTIVE_KEYS = "active_alarm_keys"
    }

    private val alarmManager: AlarmManager?
        get() = context.getSystemService(AlarmManager::class.java)

    private val prefs
        get() = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun canScheduleExactAlarms(): Boolean {
        val am = alarmManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun syncAllAlarms(enabledFlows: List<AutomationFlow>, engineEnabled: Boolean) {
        val previousKeys = prefs.getStringSet(KEY_ACTIVE_KEYS, emptySet()).orEmpty()
        val newKeys = mutableSetOf<String>()

        if (engineEnabled) {
            for (flow in enabledFlows) {
                for (trigger in flow.triggers.filterIsInstance<Trigger.TimeSchedule>()) {
                    val key = "${flow.id}::${trigger.id}"
                    scheduleSingleAlarm(flow.id, trigger)
                    newKeys += key
                }
            }
        }

        // Cancel obsolete alarms
        val toCancel = previousKeys - newKeys
        for (key in toCancel) {
            val parts = key.split("::")
            if (parts.size == 2) {
                cancelAlarm(parts[0], parts[1])
            }
        }

        prefs.edit().putStringSet(KEY_ACTIVE_KEYS, newKeys).apply()
    }

    fun scheduleSingleAlarm(flowId: String, trigger: Trigger.TimeSchedule) {
        val am = alarmManager ?: return
        val nextTriggerMillis = computeNextTriggerMillis(trigger) ?: return
        val pendingIntent = buildPendingIntent(flowId, trigger.id)

        runCatching {
            if (canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTriggerMillis, pendingIntent)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTriggerMillis, pendingIntent)
            }
        }
    }

    fun cancelAlarm(flowId: String, triggerId: String) {
        val am = alarmManager ?: return
        val pendingIntent = buildPendingIntent(flowId, triggerId)
        am.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    private fun buildPendingIntent(flowId: String, triggerId: String): PendingIntent {
        val intent = Intent(context, AlarmTriggerReceiver::class.java).apply {
            action = ACTION_MASAR_ALARM
            putExtra(EXTRA_FLOW_ID, flowId)
            putExtra(EXTRA_TRIGGER_ID, triggerId)
        }
        val requestCode = "$flowId::$triggerId".hashCode()
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun computeNextTriggerMillis(
        trigger: Trigger.TimeSchedule,
        now: ZonedDateTime = ZonedDateTime.now()
    ): Long? {
        val allowedDays = if (trigger.daysOfWeek.isEmpty()) setOf(1, 2, 3, 4, 5, 6, 7) else trigger.daysOfWeek
        val safeHour = trigger.hour.coerceIn(0, 23)
        val safeMinute = trigger.minute.coerceIn(0, 59)

        for (dayOffset in 0L..7L) {
            val candidate = now
                .plusDays(dayOffset)
                .withHour(safeHour)
                .withMinute(safeMinute)
                .withSecond(0)
                .withNano(0)

            val isoDay = candidate.dayOfWeek.value
            if (isoDay in allowedDays && candidate.isAfter(now.plusSeconds(1))) {
                return candidate.toInstant().toEpochMilli()
            }
        }
        return null
    }
}

/**
 * BroadcastReceiver invoked by AlarmManager when a Time & Schedule trigger fires.
 * Dispatches the flow and immediately schedules the next recurring alarm.
 */
class AlarmTriggerReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != AlarmScheduler.ACTION_MASAR_ALARM) return
        val flowId = intent.getStringExtra(AlarmScheduler.EXTRA_FLOW_ID) ?: return
        val triggerId = intent.getStringExtra(AlarmScheduler.EXTRA_TRIGGER_ID) ?: return

        val app = context.applicationContext as? MasarApplication ?: return
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // Re-schedule next recurring occurrence FIRST so long-running flows never kill recurring alarms
                val flow = app.container.flowRepository.getFlowById(flowId)
                val prefs = app.container.preferencesRepository.getPreferencesOnce()
                if (flow != null && flow.isEnabled && prefs.engineEnabled) {
                    val trigger = flow.triggers
                        .filterIsInstance<Trigger.TimeSchedule>()
                        .firstOrNull { it.id == triggerId }
                    if (trigger != null) {
                        app.container.alarmScheduler.scheduleSingleAlarm(flowId, trigger)
                        TriggerExecutionWorker.enqueueTimeTrigger(app, flowId, triggerId)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
