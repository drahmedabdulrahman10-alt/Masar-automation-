package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.model.AutomationFlow
import com.example.domain.model.Condition
import com.example.domain.model.ExecutionLog
import com.example.domain.model.ExecutionStatus
import com.example.domain.model.ExecutionStepLog
import com.example.domain.model.FlowAction
import com.example.domain.model.FlowCategory
import com.example.domain.model.MasarJson
import com.example.domain.model.MasarVariable
import com.example.domain.model.Trigger
import com.example.domain.model.VariableType
import kotlinx.serialization.builtins.ListSerializer

@Entity(
    tableName = "automation_flows",
    indices = [
        Index(value = ["isEnabled"]),
        Index(value = ["isFavorite"]),
        Index(value = ["category"])
    ]
)
data class FlowEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val category: String,
    val isEnabled: Boolean,
    val isFavorite: Boolean,
    val triggersJson: String,
    val conditionsJson: String,
    val matchAllConditions: Boolean,
    val actionsJson: String,
    val createdAt: Long,
    val updatedAt: Long,
    val lastRunAt: Long?,
    val lastRunStatus: String?,
    val runCount: Int
)

@Entity(tableName = "masar_variables")
data class VariableEntity(
    @PrimaryKey val name: String,
    val value: String,
    val type: String,
    val updatedAt: Long
)

@Entity(
    tableName = "execution_logs",
    indices = [
        Index(value = ["startedAt"]),
        Index(value = ["flowId"]),
        Index(value = ["status"])
    ]
)
data class ExecutionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val flowId: String,
    val flowName: String,
    val triggerSummary: String,
    val status: String,
    val summaryMessage: String,
    val stepsJson: String,
    val startedAt: Long,
    val durationMillis: Long
)

private val triggerListSerializer = ListSerializer(Trigger.serializer())
private val conditionListSerializer = ListSerializer(Condition.serializer())
private val actionListSerializer = ListSerializer(FlowAction.serializer())
private val stepLogListSerializer = ListSerializer(ExecutionStepLog.serializer())

fun AutomationFlow.toEntity(): FlowEntity = FlowEntity(
    id = id,
    name = name,
    description = description,
    category = category.name,
    isEnabled = isEnabled,
    isFavorite = isFavorite,
    triggersJson = MasarJson.instance.encodeToString(triggerListSerializer, triggers),
    conditionsJson = MasarJson.instance.encodeToString(conditionListSerializer, conditions),
    matchAllConditions = matchAllConditions,
    actionsJson = MasarJson.instance.encodeToString(actionListSerializer, actions),
    createdAt = createdAt,
    updatedAt = updatedAt,
    lastRunAt = lastRunAt,
    lastRunStatus = lastRunStatus?.name,
    runCount = runCount
)

fun FlowEntity.toDomain(): AutomationFlow {
    val parsedTriggers = runCatching {
        MasarJson.instance.decodeFromString(triggerListSerializer, triggersJson)
    }.getOrDefault(emptyList())

    val parsedConditions = runCatching {
        MasarJson.instance.decodeFromString(conditionListSerializer, conditionsJson)
    }.getOrDefault(emptyList())

    val parsedActions = runCatching {
        MasarJson.instance.decodeFromString(actionListSerializer, actionsJson)
    }.getOrDefault(emptyList())

    val parsedCategory = runCatching { FlowCategory.valueOf(category) }
        .getOrDefault(FlowCategory.CUSTOM)

    val parsedLastStatus = lastRunStatus?.let {
        runCatching { ExecutionStatus.valueOf(it) }.getOrNull()
    }

    return AutomationFlow(
        id = id,
        name = name,
        description = description,
        category = parsedCategory,
        isEnabled = isEnabled,
        isFavorite = isFavorite,
        triggers = parsedTriggers,
        conditions = parsedConditions,
        matchAllConditions = matchAllConditions,
        actions = parsedActions,
        createdAt = createdAt,
        updatedAt = updatedAt,
        lastRunAt = lastRunAt,
        lastRunStatus = parsedLastStatus,
        runCount = runCount
    )
}

fun MasarVariable.toEntity(): VariableEntity = VariableEntity(
    name = name,
    value = value,
    type = type.name,
    updatedAt = updatedAt
)

fun VariableEntity.toDomain(): MasarVariable = MasarVariable(
    name = name,
    value = value,
    type = runCatching { VariableType.valueOf(type) }.getOrDefault(VariableType.STRING),
    updatedAt = updatedAt
)

fun ExecutionLog.toEntity(): ExecutionLogEntity = ExecutionLogEntity(
    id = id,
    flowId = flowId,
    flowName = flowName,
    triggerSummary = triggerSummary,
    status = status.name,
    summaryMessage = summaryMessage,
    stepsJson = MasarJson.instance.encodeToString(stepLogListSerializer, steps),
    startedAt = startedAt,
    durationMillis = durationMillis
)

fun ExecutionLogEntity.toDomain(): ExecutionLog {
    val parsedSteps = runCatching {
        MasarJson.instance.decodeFromString(stepLogListSerializer, stepsJson)
    }.getOrDefault(emptyList())

    return ExecutionLog(
        id = id,
        flowId = flowId,
        flowName = flowName,
        triggerSummary = triggerSummary,
        status = runCatching { ExecutionStatus.valueOf(status) }.getOrDefault(ExecutionStatus.ERROR),
        summaryMessage = summaryMessage,
        steps = parsedSteps,
        startedAt = startedAt,
        durationMillis = durationMillis
    )
}
