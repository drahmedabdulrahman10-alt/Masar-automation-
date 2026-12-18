package com.example.triggers

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.MasarApplication
import com.example.R
import com.example.widget.MasarGlanceWidget

/**
 * Executes Alarm and Geofence automation flows safely outside BroadcastReceiver's
 * strict 10-second ANR window using WorkManager expedited background execution.
 */
class TriggerExecutionWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MasarApplication ?: return Result.failure()
        val triggerType = inputData.getString(KEY_TRIGGER_TYPE) ?: return Result.failure()
        val flowId = inputData.getString(KEY_FLOW_ID) ?: return Result.failure()
        val triggerId = inputData.getString(KEY_TRIGGER_ID) ?: return Result.failure()

        when (triggerType) {
            TYPE_TIME_SCHEDULE -> {
                app.container.triggerDispatcher.dispatchTimeTrigger(
                    flowId = flowId,
                    triggerId = triggerId
                )
            }
            TYPE_GEOFENCE -> {
                val entered = inputData.getBoolean(KEY_ENTERED, true)
                app.container.triggerDispatcher.dispatchGeofenceTransition(
                    flowId = flowId,
                    triggerId = triggerId,
                    entered = entered
                )
            }
            else -> return Result.failure()
        }

        MasarGlanceWidget.refreshAll(applicationContext)
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification: Notification = NotificationCompat.Builder(
            applicationContext,
            MasarApplication.CHANNEL_ENGINE_ID
        )
            .setSmallIcon(R.drawable.ic_masar_tile)
            .setContentTitle("جاري تنفيذ مهمة مسار")
            .setContentText("ينفّذ محرك مسار المهمة المجدولة في الخلفية")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ForegroundInfo(
                EXPEDITED_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            ForegroundInfo(EXPEDITED_NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val EXPEDITED_NOTIFICATION_ID = 1043
        const val KEY_TRIGGER_TYPE = "trigger_type"
        const val KEY_FLOW_ID = "flow_id"
        const val KEY_TRIGGER_ID = "trigger_id"
        const val KEY_ENTERED = "geofence_entered"

        const val TYPE_TIME_SCHEDULE = "time_schedule"
        const val TYPE_GEOFENCE = "geofence"

        fun enqueueTimeTrigger(context: Context, flowId: String, triggerId: String) {
            val request = OneTimeWorkRequestBuilder<TriggerExecutionWorker>()
                .setInputData(
                    workDataOf(
                        KEY_TRIGGER_TYPE to TYPE_TIME_SCHEDULE,
                        KEY_FLOW_ID to flowId,
                        KEY_TRIGGER_ID to triggerId
                    )
                )
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueue(request)
        }

        fun enqueueGeofenceTrigger(
            context: Context,
            flowId: String,
            triggerId: String,
            entered: Boolean
        ) {
            val request = OneTimeWorkRequestBuilder<TriggerExecutionWorker>()
                .setInputData(
                    workDataOf(
                        KEY_TRIGGER_TYPE to TYPE_GEOFENCE,
                        KEY_FLOW_ID to flowId,
                        KEY_TRIGGER_ID to triggerId,
                        KEY_ENTERED to entered
                    )
                )
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueue(request)
        }
    }
}
