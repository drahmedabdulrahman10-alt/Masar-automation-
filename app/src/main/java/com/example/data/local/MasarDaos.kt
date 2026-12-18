package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface FlowDao {

    @Query("SELECT * FROM automation_flows ORDER BY isFavorite DESC, updatedAt DESC")
    fun observeAllFlows(): Flow<List<FlowEntity>>

    @Query("SELECT * FROM automation_flows WHERE isEnabled = 1 ORDER BY updatedAt DESC")
    fun observeEnabledFlows(): Flow<List<FlowEntity>>

    @Query("SELECT * FROM automation_flows WHERE isFavorite = 1 ORDER BY updatedAt DESC")
    fun observeFavoriteFlows(): Flow<List<FlowEntity>>

    @Query("SELECT * FROM automation_flows ORDER BY updatedAt DESC")
    suspend fun getAllFlowsOnce(): List<FlowEntity>

    @Query("SELECT * FROM automation_flows WHERE isEnabled = 1")
    suspend fun getEnabledFlowsOnce(): List<FlowEntity>

    @Query("SELECT * FROM automation_flows WHERE id = :id LIMIT 1")
    suspend fun getFlowById(id: String): FlowEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFlow(flow: FlowEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFlows(flows: List<FlowEntity>)

    @Query("UPDATE automation_flows SET isEnabled = :enabled, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setFlowEnabled(id: String, enabled: Boolean, updatedAt: Long)

    @Query("UPDATE automation_flows SET isFavorite = :favorite, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setFlowFavorite(id: String, favorite: Boolean, updatedAt: Long)

    @Query(
        """
        UPDATE automation_flows
        SET lastRunAt = :lastRunAt, lastRunStatus = :status, runCount = runCount + 1
        WHERE id = :id
        """
    )
    suspend fun recordFlowRun(id: String, status: String, lastRunAt: Long)

    @Query("DELETE FROM automation_flows WHERE id = :id")
    suspend fun deleteFlowById(id: String)

    @Query("DELETE FROM automation_flows")
    suspend fun deleteAllFlows()
}

@Dao
interface VariableDao {

    @Query("SELECT * FROM masar_variables ORDER BY name ASC")
    fun observeAllVariables(): Flow<List<VariableEntity>>

    @Query("SELECT * FROM masar_variables ORDER BY name ASC")
    suspend fun getAllVariablesOnce(): List<VariableEntity>

    @Query("SELECT * FROM masar_variables WHERE name = :name LIMIT 1")
    suspend fun getVariable(name: String): VariableEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVariable(variable: VariableEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVariables(variables: List<VariableEntity>)

    @Query("DELETE FROM masar_variables WHERE name = :name")
    suspend fun deleteVariable(name: String)

    @Query("DELETE FROM masar_variables")
    suspend fun deleteAllVariables()
}

@Dao
interface ExecutionLogDao {

    @Query("SELECT * FROM execution_logs ORDER BY startedAt DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 200): Flow<List<ExecutionLogEntity>>

    @Query("SELECT * FROM execution_logs WHERE status = :status ORDER BY startedAt DESC LIMIT :limit")
    fun observeLogsByStatus(status: String, limit: Int = 200): Flow<List<ExecutionLogEntity>>

    @Query("SELECT * FROM execution_logs WHERE flowId = :flowId ORDER BY startedAt DESC LIMIT :limit")
    fun observeLogsForFlow(flowId: String, limit: Int = 50): Flow<List<ExecutionLogEntity>>

    @Query("SELECT COUNT(*) FROM execution_logs")
    suspend fun countLogs(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: ExecutionLogEntity): Long

    @Query("DELETE FROM execution_logs")
    suspend fun deleteAllLogs()

    @Query(
        """
        DELETE FROM execution_logs
        WHERE id NOT IN (
            SELECT id FROM execution_logs ORDER BY startedAt DESC LIMIT :keepCount
        )
        """
    )
    suspend fun trimOldLogs(keepCount: Int = 500)

    @Transaction
    suspend fun insertAndTrimIfNeeded(
        log: ExecutionLogEntity,
        keepCount: Int = 500,
        trimSlack: Int = 25
    ): Long {
        val insertedId = insertLog(log)
        if (countLogs() > keepCount + trimSlack) {
            trimOldLogs(keepCount)
        }
        return insertedId
    }
}
