package com.example.data

import android.content.Context
import com.example.data.backup.JsonBackupManager
import com.example.data.local.MasarDatabase
import com.example.data.repository.ExecutionLogRepository
import com.example.data.repository.FlowRepository
import com.example.data.repository.PreferencesRepository
import com.example.data.repository.VariableRepository
import com.example.domain.engine.ConditionEvaluator
import com.example.domain.engine.FlowExecutor
import com.example.domain.engine.ShizukuManager
import com.example.triggers.AlarmScheduler
import com.example.triggers.GeofenceManager
import com.example.triggers.TriggerCoordinator
import com.example.triggers.TriggerDispatcher

/**
 * Simple manual dependency container (constructor injection) for Masar.
 * Provides singletons for Room repositories, JSON backup, ShizukuManager,
 * FlowExecutor, and all Trigger managers/coordinators.
 */
class MasarContainer(context: Context) {
    val appContext: Context = context.applicationContext

    val database: MasarDatabase by lazy {
        MasarDatabase.getInstance(appContext)
    }

    val flowRepository: FlowRepository by lazy {
        FlowRepository(database.flowDao())
    }

    val variableRepository: VariableRepository by lazy {
        VariableRepository(database.variableDao())
    }

    val executionLogRepository: ExecutionLogRepository by lazy {
        ExecutionLogRepository(database.executionLogDao())
    }

    val preferencesRepository: PreferencesRepository by lazy {
        PreferencesRepository(appContext)
    }

    val backupManager: JsonBackupManager by lazy {
        JsonBackupManager(
            context = appContext,
            flowRepository = flowRepository,
            variableRepository = variableRepository,
            database = database
        )
    }

    val shizukuManager: ShizukuManager by lazy {
        ShizukuManager(appContext)
    }

    val conditionEvaluator: ConditionEvaluator by lazy {
        ConditionEvaluator(appContext)
    }

    val flowExecutor: FlowExecutor by lazy {
        FlowExecutor(
            context = appContext,
            flowRepository = flowRepository,
            variableRepository = variableRepository,
            executionLogRepository = executionLogRepository,
            conditionEvaluator = conditionEvaluator,
            shizukuManager = shizukuManager
        )
    }

    val triggerDispatcher: TriggerDispatcher by lazy {
        TriggerDispatcher(
            flowRepository = flowRepository,
            preferencesRepository = preferencesRepository,
            flowExecutor = flowExecutor
        )
    }

    val alarmScheduler: AlarmScheduler by lazy {
        AlarmScheduler(appContext)
    }

    val geofenceManager: GeofenceManager by lazy {
        GeofenceManager(appContext)
    }

    val triggerCoordinator: TriggerCoordinator by lazy {
        TriggerCoordinator(
            context = appContext,
            flowRepository = flowRepository,
            preferencesRepository = preferencesRepository,
            alarmScheduler = alarmScheduler,
            geofenceManager = geofenceManager
        )
    }
}
