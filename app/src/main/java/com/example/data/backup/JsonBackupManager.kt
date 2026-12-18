package com.example.data.backup

import android.content.Context
import android.net.Uri
import com.example.BuildConfig
import com.example.data.repository.FlowRepository
import com.example.data.repository.VariableRepository
import com.example.domain.model.AutomationFlow
import com.example.domain.model.MasarJson
import com.example.domain.model.MasarVariable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
data class MasarBackupPayload(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAt: Long = System.currentTimeMillis(),
    val appVersion: String = BuildConfig.VERSION_NAME,
    val flows: List<AutomationFlow> = emptyList(),
    val variables: List<MasarVariable> = emptyList()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

enum class RestoreMode {
    MERGE,
    REPLACE_ALL
}

sealed interface BackupOperationResult {
    data class ExportSuccess(val flowsCount: Int, val variablesCount: Int, val jsonLength: Int) : BackupOperationResult
    data class ImportSuccess(val flowsCount: Int, val variablesCount: Int) : BackupOperationResult
    data class Error(val arabicMessage: String, val cause: Throwable? = null) : BackupOperationResult
}

/**
 * Handles privacy-first local JSON Backup & Restore of all Masar flows and persistent variables
 * using Kotlinx Serialization and Android Storage Access Framework (SAF).
 */
class JsonBackupManager(
    private val context: Context,
    private val flowRepository: FlowRepository,
    private val variableRepository: VariableRepository
) {
    companion object {
        private const val MAX_BACKUP_BYTES = 10 * 1024 * 1024 // 10 MB safety limit
    }

    suspend fun exportToJsonString(): String = withContext(Dispatchers.IO) {
        val flows = flowRepository.getAllFlowsOnce()
        val variables = variableRepository.getAllVariablesOnce()
        val payload = MasarBackupPayload(
            exportedAt = System.currentTimeMillis(),
            flows = flows,
            variables = variables
        )
        MasarJson.instance.encodeToString(MasarBackupPayload.serializer(), payload)
    }

    suspend fun exportToUri(uri: Uri): BackupOperationResult = withContext(Dispatchers.IO) {
        runCatching {
            val flows = flowRepository.getAllFlowsOnce()
            val variables = variableRepository.getAllVariablesOnce()
            val payload = MasarBackupPayload(
                exportedAt = System.currentTimeMillis(),
                flows = flows,
                variables = variables
            )
            val json = MasarJson.instance.encodeToString(MasarBackupPayload.serializer(), payload)
            val outputStream = context.contentResolver.openOutputStream(uri, "wt")
                ?: return@withContext BackupOperationResult.Error("تعذر فتح ملف التصدير للكتابة.")

            outputStream.use { stream ->
                stream.write(json.toByteArray(Charsets.UTF_8))
                stream.flush()
            }
            BackupOperationResult.ExportSuccess(
                flowsCount = flows.size,
                variablesCount = variables.size,
                jsonLength = json.length
            )
        }.getOrElse { error ->
            BackupOperationResult.Error(
                arabicMessage = "فشل تصدير النسخة الاحتياطية: ${error.localizedMessage ?: "خطأ غير معروف"}",
                cause = error
            )
        }
    }

    suspend fun importFromUri(
        uri: Uri,
        mode: RestoreMode = RestoreMode.MERGE
    ): BackupOperationResult = withContext(Dispatchers.IO) {
        runCatching {
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return@withContext BackupOperationResult.Error("تعذر قراءة الملف المحدد.")

            val bytes = inputStream.use { it.readBytes() }
            if (bytes.size > MAX_BACKUP_BYTES) {
                return@withContext BackupOperationResult.Error("حجم ملف النسخة الاحتياطية يتجاوز الحد المسموح (10 ميجابايت).")
            }

            val jsonText = bytes.toString(Charsets.UTF_8)
            importFromJsonString(jsonText, mode)
        }.getOrElse { error ->
            BackupOperationResult.Error(
                arabicMessage = "فشل استيراد النسخة الاحتياطية: ${error.localizedMessage ?: "ملف غير صالح"}",
                cause = error
            )
        }
    }

    suspend fun importFromJsonString(
        jsonText: String,
        mode: RestoreMode = RestoreMode.MERGE
    ): BackupOperationResult = withContext(Dispatchers.IO) {
        if (jsonText.isBlank()) {
            return@withContext BackupOperationResult.Error("ملف النسخة الاحتياطية فارغ.")
        }
        runCatching {
            val payload = MasarJson.instance.decodeFromString(MasarBackupPayload.serializer(), jsonText)
            if (payload.schemaVersion > MasarBackupPayload.CURRENT_SCHEMA_VERSION) {
                return@withContext BackupOperationResult.Error(
                    "إصدار النسخة الاحتياطية (${payload.schemaVersion}) أحدث من إصدار التطبيق الحالي."
                )
            }

            val validFlows = payload.flows.filter { it.id.isNotBlank() && it.name.isNotBlank() }
            val validVariables = payload.variables.filter { it.name.isNotBlank() }

            if (mode == RestoreMode.REPLACE_ALL) {
                flowRepository.deleteAllFlows()
                variableRepository.deleteAllVariables()
            }

            if (validFlows.isNotEmpty()) {
                flowRepository.saveFlows(validFlows)
            }
            if (validVariables.isNotEmpty()) {
                variableRepository.saveVariables(validVariables)
            }

            BackupOperationResult.ImportSuccess(
                flowsCount = validFlows.size,
                variablesCount = validVariables.size
            )
        }.getOrElse { error ->
            BackupOperationResult.Error(
                arabicMessage = "تنسيق ملف JSON غير صالح أو تالف: ${error.localizedMessage ?: ""}",
                cause = error
            )
        }
    }
}
