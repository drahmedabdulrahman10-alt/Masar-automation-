package com.example.data.repository

import com.example.data.local.ExecutionLogDao
import com.example.data.local.VariableDao
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.domain.model.ExecutionLog
import com.example.domain.model.ExecutionStatus
import com.example.domain.model.MasarVariable
import com.example.domain.model.VariableType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

class VariableRepository(private val variableDao: VariableDao) {

    fun observeAllVariables(): Flow<List<MasarVariable>> =
        variableDao.observeAllVariables()
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    suspend fun getAllVariablesOnce(): List<MasarVariable> =
        variableDao.getAllVariablesOnce().map { it.toDomain() }

    suspend fun getVariablesSnapshot(): Map<String, String> =
        variableDao.getAllVariablesOnce().associate { it.name to it.value }

    suspend fun getVariable(name: String): MasarVariable? =
        variableDao.getVariable(name)?.toDomain()

    suspend fun setVariable(name: String, value: String, type: VariableType = VariableType.STRING) {
        val sanitizedName = name.trim()
        if (sanitizedName.isEmpty()) return
        variableDao.upsertVariable(
            MasarVariable(
                name = sanitizedName,
                value = value,
                type = type,
                updatedAt = System.currentTimeMillis()
            ).toEntity()
        )
    }

    suspend fun saveVariables(variables: List<MasarVariable>) {
        variableDao.upsertVariables(variables.map { it.toEntity() })
    }

    suspend fun deleteVariable(name: String) {
        variableDao.deleteVariable(name)
    }

    suspend fun deleteAllVariables() {
        variableDao.deleteAllVariables()
    }
}

class ExecutionLogRepository(private val executionLogDao: ExecutionLogDao) {

    fun observeRecentLogs(limit: Int = 200): Flow<List<ExecutionLog>> =
        executionLogDao.observeRecentLogs(limit)
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    fun observeLogsByStatus(status: ExecutionStatus, limit: Int = 200): Flow<List<ExecutionLog>> =
        executionLogDao.observeLogsByStatus(status.name, limit)
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    fun observeLogsForFlow(flowId: String, limit: Int = 50): Flow<List<ExecutionLog>> =
        executionLogDao.observeLogsForFlow(flowId, limit)
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    suspend fun recordLog(log: ExecutionLog): Long {
        return executionLogDao.insertAndTrimIfNeeded(log.toEntity())
    }

    suspend fun clearAllLogs() {
        executionLogDao.deleteAllLogs()
    }
}
