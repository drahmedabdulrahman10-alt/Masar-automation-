package com.example.data.repository

import com.example.data.local.FlowDao
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.domain.model.AutomationFlow
import com.example.domain.model.ExecutionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

class FlowRepository(private val flowDao: FlowDao) {

    fun observeAllFlows(): Flow<List<AutomationFlow>> =
        flowDao.observeAllFlows()
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    fun observeEnabledFlows(): Flow<List<AutomationFlow>> =
        flowDao.observeEnabledFlows()
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    fun observeFavoriteFlows(): Flow<List<AutomationFlow>> =
        flowDao.observeFavoriteFlows()
            .map { list -> list.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    suspend fun getAllFlowsOnce(): List<AutomationFlow> =
        flowDao.getAllFlowsOnce().map { it.toDomain() }

    suspend fun getEnabledFlowsOnce(): List<AutomationFlow> =
        flowDao.getEnabledFlowsOnce().map { it.toDomain() }

    suspend fun getFlowById(id: String): AutomationFlow? =
        flowDao.getFlowById(id)?.toDomain()

    suspend fun saveFlow(flow: AutomationFlow) {
        val now = System.currentTimeMillis()
        flowDao.upsertFlow(flow.copy(updatedAt = now).toEntity())
    }

    suspend fun saveFlows(flows: List<AutomationFlow>) {
        flowDao.upsertFlows(flows.map { it.toEntity() })
    }

    suspend fun setFlowEnabled(id: String, enabled: Boolean) {
        flowDao.setFlowEnabled(id = id, enabled = enabled, updatedAt = System.currentTimeMillis())
    }

    suspend fun setFlowFavorite(id: String, favorite: Boolean) {
        flowDao.setFlowFavorite(id = id, favorite = favorite, updatedAt = System.currentTimeMillis())
    }

    suspend fun recordFlowRun(id: String, status: ExecutionStatus, timestamp: Long = System.currentTimeMillis()) {
        flowDao.recordFlowRun(id = id, status = status.name, lastRunAt = timestamp)
    }

    suspend fun deleteFlow(id: String) {
        flowDao.deleteFlowById(id)
    }

    suspend fun deleteAllFlows() {
        flowDao.deleteAllFlows()
    }
}
