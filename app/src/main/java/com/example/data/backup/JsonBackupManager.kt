package com.example.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.room.withTransaction
import com.example.BuildConfig
import com.example.data.local.MasarDatabase
import com.example.data.local.toEntity
import com.example.data.repository.FlowRepository
import com.example.data.repository.VariableRepository
import com.example.domain.model.AutomationFlow
import com.example.domain.model.MasarJson
import com.example.domain.model.MasarVariable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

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
 * using Kotlinx Serialization, bounded streaming, and transactional Room persistence.
 */
class JsonBackupManager(
    private val context: Context,
    private val flowRepository: FlowRepository,
    private val variableRepository: VariableRepository,
    private val database: MasarDatabase? = null
) {
    companion object {
        internal const val MAX_BACKUP_BYTES = 10 * 1024 * 1024 // 10 MB safety limit

        internal sealed interface BoundedReadResult {
            data class Success(val bytes: ByteArray) : BoundedReadResult
            data object TooLarge : BoundedReadResult
        }

        /**
         * Reads at most [maxBytes] from [inputStream] in fixed chunks so selecting an oversized
         * file never triggers an OutOfMemoryError before size validation.
         */
        internal fun readStreamBoundedBytes(
            inputStream: InputStream,
            maxBytes: Int = MAX_BACKUP_BYTES
        ): BoundedReadResult {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8_192)
            var total = 0
            while (true) {
                val read = inputStream.read(buffer)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    return BoundedReadResult.TooLarge
                }
                out.write(buffer, 0, read)
            }
            return BoundedReadResult.Success(out.toByteArray())
        }
    }

    private suspend fun runAtomically(block: suspend () -> Unit) {
        val db = database
        if (db != null) {
            db.withTransaction { block() }
        } else {
            block()
        }
    }

    fun encodeSingleFlowJson(flow: AutomationFlow): String {
        val cleanFlow = flow.copy(
            runCount = 0,
            lastRunAt = null,
            lastRunStatus = null
        )
        val payload = MasarBackupPayload(
            exportedAt = System.currentTimeMillis(),
            flows = listOf(cleanFlow),
            variables = emptyList()
        )
        return MasarJson.instance.encodeToString(MasarBackupPayload.serializer(), payload)
    }

    fun createShareFlowIntent(flow: AutomationFlow): Intent {
        val json = encodeSingleFlowJson(flow)
        val shareIntent = runCatching {
            val dir = File(context.cacheDir, "shared_flows").apply { mkdirs() }
            val safeSlug = flow.name.trim()
                .replace(Regex("[^a-zA-Z0-9._\\-\\u0600-\\u06FF]"), "_")
                .trim('_')
                .ifBlank { "masar_flow" }
                .take(40)
            val shareFile = File(dir, "masar_flow_$safeSlug.json").apply {
                writeText(json, Charsets.UTF_8)
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                shareFile
            )
            Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "مهمة مسار: ${flow.name}")
                putExtra(Intent.EXTRA_TEXT, json)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }.getOrElse {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "مهمة مسار: ${flow.name}")
                putExtra(Intent.EXTRA_TEXT, json)
            }
        }
        return Intent.createChooser(shareIntent, "مشاركة المهمة «${flow.name}»").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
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
        try {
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
        } catch (ce: CancellationException) {
            throw ce
        } catch (error: Throwable) {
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
        try {
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return@withContext BackupOperationResult.Error("تعذر قراءة الملف المحدد.")

            val readResult = inputStream.use { readStreamBoundedBytes(it, MAX_BACKUP_BYTES) }
            val bytes = when (readResult) {
                is BoundedReadResult.TooLarge -> {
                    return@withContext BackupOperationResult.Error(
                        "حجم ملف النسخة الاحتياطية يتجاوز الحد المسموح (10 ميجابايت)."
                    )
                }
                is BoundedReadResult.Success -> readResult.bytes
            }

            val jsonText = bytes.toString(Charsets.UTF_8)
            importFromJsonString(jsonText, mode)
        } catch (ce: CancellationException) {
            throw ce
        } catch (error: Throwable) {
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
        if (jsonText.length > MAX_BACKUP_BYTES) {
            return@withContext BackupOperationResult.Error(
                "حجم نص النسخة الاحتياطية يتجاوز الحد المسموح (10 ميجابايت)."
            )
        }
        try {
            val rootObj = MasarJson.instance.parseToJsonElement(jsonText) as? JsonObject
                ?: return@withContext BackupOperationResult.Error(
                    "بنية ملف النسخة الاحتياطية غير صالحة (يجب أن يكون كائن JSON)."
                )

            val hasFlowsKey = "flows" in rootObj
            val hasVariablesKey = "variables" in rootObj
            if (!hasFlowsKey && !hasVariablesKey) {
                return@withContext BackupOperationResult.Error(
                    "الملف المحدد ليس نسخة احتياطية صالحة لتطبيق مسار (لا يحتوي على حقل flows أو variables)."
                )
            }
            if (hasFlowsKey && rootObj["flows"] !is JsonArray) {
                return@withContext BackupOperationResult.Error("حقل المهام (flows) في النسخة الاحتياطية ليس قائمة صالحة.")
            }
            if (hasVariablesKey && rootObj["variables"] !is JsonArray) {
                return@withContext BackupOperationResult.Error("حقل المتغيرات (variables) في النسخة الاحتياطية ليس قائمة صالحة.")
            }

            val payload = MasarJson.instance.decodeFromJsonElement(
                MasarBackupPayload.serializer(),
                rootObj
            )
            if (payload.schemaVersion < 1) {
                return@withContext BackupOperationResult.Error(
                    "إصدار النسخة الاحتياطية (${payload.schemaVersion}) غير صالح."
                )
            }
            if (payload.schemaVersion > MasarBackupPayload.CURRENT_SCHEMA_VERSION) {
                return@withContext BackupOperationResult.Error(
                    "إصدار النسخة الاحتياطية (${payload.schemaVersion}) أحدث من إصدار التطبيق الحالي."
                )
            }

            val validFlows = payload.flows
                .filter { it.id.isNotBlank() && it.name.isNotBlank() }
                .distinctBy { it.id }
            val validVariables = payload.variables
                .filter { it.name.isNotBlank() }
                .distinctBy { it.name.trim() }

            if ((payload.flows.isNotEmpty() || payload.variables.isNotEmpty()) &&
                validFlows.isEmpty() &&
                validVariables.isEmpty()
            ) {
                return@withContext BackupOperationResult.Error(
                    "لا تحتوي النسخة الاحتياطية على أي مهام أو متغيرات صالحة للاستيراد."
                )
            }

            // Pre-validate serialization to Room entities before modifying database state
            validFlows.forEach { it.toEntity() }
            validVariables.forEach { it.toEntity() }

            runAtomically {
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
            }

            BackupOperationResult.ImportSuccess(
                flowsCount = validFlows.size,
                variablesCount = validVariables.size
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (error: Throwable) {
            BackupOperationResult.Error(
                arabicMessage = "تنسيق ملف JSON غير صالح أو تالف: ${error.localizedMessage ?: ""}",
                cause = error
            )
        }
    }
}
