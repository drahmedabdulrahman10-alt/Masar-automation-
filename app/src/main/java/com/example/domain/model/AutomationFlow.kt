package com.example.domain.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * Shared Kotlinx Serialization JSON configuration used by Room converters
 * and JSON Backup/Restore to guarantee deterministic polymorphic encoding.
 */
object MasarJson {
    val instance: Json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        prettyPrint = true
        coerceInputValues = true
        classDiscriminator = "block_type"
    }
}

@Serializable
data class AutomationFlow(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String = "",
    val category: FlowCategory = FlowCategory.CUSTOM,
    val isEnabled: Boolean = true,
    val isFavorite: Boolean = false,
    val triggers: List<Trigger> = emptyList(),
    val conditions: List<Condition> = emptyList(),
    val matchAllConditions: Boolean = true,
    val actions: List<FlowAction> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val lastRunAt: Long? = null,
    val lastRunStatus: ExecutionStatus? = null,
    val runCount: Int = 0
) {
    fun requiredBadges(): Set<RequiredPermissionBadge> = buildSet {
        triggers.forEach { addAll(it.requiredBadges()) }
        conditions.forEach { addAll(it.requiredBadges()) }
        actions.forEach { addAll(it.requiredBadges()) }
    }
}

@Serializable
data class MasarVariable(
    val name: String,
    val value: String,
    val type: VariableType = VariableType.STRING,
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
data class ExecutionStepLog(
    val stepIndex: Int,
    val blockTitle: String,
    val status: ExecutionStatus,
    val detail: String,
    val timestampMillis: Long = System.currentTimeMillis()
)

@Serializable
data class ExecutionLog(
    val id: Long = 0L,
    val flowId: String,
    val flowName: String,
    val triggerSummary: String,
    val status: ExecutionStatus,
    val summaryMessage: String,
    val steps: List<ExecutionStepLog> = emptyList(),
    val startedAt: Long = System.currentTimeMillis(),
    val durationMillis: Long = 0L
)
