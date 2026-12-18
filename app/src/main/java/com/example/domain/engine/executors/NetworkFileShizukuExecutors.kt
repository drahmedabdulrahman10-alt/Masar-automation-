package com.example.domain.engine.executors

import android.content.Context
import android.net.Uri
import com.example.data.repository.VariableRepository
import com.example.domain.engine.ActionExecutionResult
import com.example.domain.engine.ExecutionContext
import com.example.domain.engine.ShizukuManager
import com.example.domain.model.FlowAction
import com.example.domain.model.HttpMethod
import com.example.domain.model.ShizukuToggleCommand
import com.example.domain.model.VariableType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Action #9: Execute HTTP GET/POST/PUT webhooks with custom headers & JSON body,
 * optionally storing the response body into a variable.
 */
class HttpRequestExecutor(
    private val variableRepository: VariableRepository,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val MAX_STORED_RESPONSE_CHARS = 64_000
    }

    suspend fun execute(
        action: FlowAction.HttpRequest,
        execContext: ExecutionContext
    ): ActionExecutionResult = withContext(Dispatchers.IO) {
        val resolvedUrl = execContext.interpolate(action.url).trim()
        val parsedUri = runCatching { Uri.parse(resolvedUrl) }.getOrNull()
        val scheme = parsedUri?.scheme?.lowercase(Locale.US)
        if (scheme != "http" && scheme != "https") {
            return@withContext ActionExecutionResult.Error("يجب أن يبدأ رابط الطلب بـ http:// أو https://")
        }

        runCatching {
            val builder = Request.Builder().url(resolvedUrl)

            action.headers.forEach { (key, value) ->
                val cleanKey = key.trim()
                if (cleanKey.isNotEmpty()) {
                    builder.addHeader(cleanKey, execContext.interpolate(value))
                }
            }

            val bodyString = action.jsonBody?.let { execContext.interpolate(it) }.orEmpty()
            when (action.method) {
                HttpMethod.GET -> builder.get()
                HttpMethod.POST -> builder.post(bodyString.toRequestBody(JSON_MEDIA_TYPE))
                HttpMethod.PUT -> builder.put(bodyString.toRequestBody(JSON_MEDIA_TYPE))
            }

            httpClient.newCall(builder.build()).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                val trimmedBody = rawBody.take(MAX_STORED_RESPONSE_CHARS)

                val targetVar = action.responseVariableName?.trim().orEmpty()
                if (targetVar.isNotEmpty()) {
                    execContext.setVariable(targetVar, trimmedBody)
                    variableRepository.setVariable(targetVar, trimmedBody, VariableType.STRING)
                }

                if (response.isSuccessful) {
                    val varNote = if (targetVar.isNotEmpty()) " وحُفظ الرد في {$targetVar}" else ""
                    ActionExecutionResult.Success("نجح طلب ${action.method.value} (HTTP ${response.code})$varNote.")
                } else {
                    ActionExecutionResult.Warning("اكتمل الطلب برمز استجابة HTTP ${response.code}: ${trimmedBody.take(120)}")
                }
            }
        }.getOrElse { error ->
            ActionExecutionResult.Error("فشل تنفيذ طلب الشبكة: ${error.localizedMessage ?: "خطأ اتصال"}")
        }
    }
}

/**
 * Action #10: Safely write or append timestamped text to app-scoped storage or a SAF-selected URI.
 */
class WriteLocalFileExecutor(private val context: Context) {

    companion object {
        private val timestampFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
        private val safeFileNameRegex = Regex("[^a-zA-Z0-9._\\-\\u0600-\\u06FF]")
    }

    suspend fun execute(
        action: FlowAction.WriteLocalFile,
        execContext: ExecutionContext
    ): ActionExecutionResult = withContext(Dispatchers.IO) {
        val interpolatedContent = execContext.interpolate(action.contentTemplate)
        val linePrefix = if (action.includeTimestamp) {
            "[${LocalDateTime.now().format(timestampFormatter)}] "
        } else {
            ""
        }
        val payload = "$linePrefix$interpolatedContent\n"

        val safUriString = action.safFileUri?.trim().orEmpty()
        if (safUriString.isNotEmpty()) {
            return@withContext runCatching {
                val uri = Uri.parse(safUriString)
                val mode = if (action.append) "wa" else "wt"
                val out = context.contentResolver.openOutputStream(uri, mode)
                    ?: return@withContext ActionExecutionResult.Error("تعذر فتح ملف SAF المحدد للكتابة.")
                out.use { stream ->
                    stream.write(payload.toByteArray(Charsets.UTF_8))
                    stream.flush()
                }
                ActionExecutionResult.Success("تمت الكتابة في ملف SAF بنجاح.")
            }.getOrElse { error ->
                ActionExecutionResult.Error("فشلت الكتابة في ملف SAF: ${error.localizedMessage ?: "صلاحية مفقودة"}")
            }
        }

        runCatching {
            val baseDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "masar_files")
            if (!baseDir.exists()) baseDir.mkdirs()

            val rawName = execContext.interpolate(action.fileName).trim().ifBlank { "masar_log.txt" }
            val sanitizedName = rawName
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .replace(safeFileNameRegex, "_")
                .ifBlank { "masar_log.txt" }

            val targetFile = File(baseDir, sanitizedName)
            FileOutputStream(targetFile, action.append).use { fos ->
                fos.write(payload.toByteArray(Charsets.UTF_8))
                fos.flush()
            }
            val verb = if (action.append) "الإضافة إلى" else "الكتابة في"
            ActionExecutionResult.Success("تمت $verb الملف «$sanitizedName» داخل مجلد التطبيق.")
        }.getOrElse { error ->
            ActionExecutionResult.Error("فشل حفظ الملف المحلي: ${error.localizedMessage ?: "خطأ"}")
        }
    }
}

/**
 * Action #11: Execute deep non-root system toggles via Shizuku binder with graceful error logging.
 */
class ShizukuToggleExecutor(private val shizukuManager: ShizukuManager) {

    suspend fun execute(
        action: FlowAction.ShizukuSystemToggle,
        execContext: ExecutionContext
    ): ActionExecutionResult {
        val rawCommand = if (action.command == ShizukuToggleCommand.CUSTOM_SHELL) {
            execContext.interpolate(action.customShellCommand.orEmpty()).trim()
        } else {
            action.command.shellCommand
        }

        if (rawCommand.isEmpty()) {
            return ActionExecutionResult.Error("لم يتم تحديد أمر Shizuku للتنفيذ.")
        }

        val result = shizukuManager.executeShellCommand(rawCommand)
        return if (result.success) {
            val title = if (action.command == ShizukuToggleCommand.CUSTOM_SHELL) {
                rawCommand.take(40)
            } else {
                action.command.arabicLabel
            }
            ActionExecutionResult.Success("Shizuku: $title (${result.output.take(80)})")
        } else {
            ActionExecutionResult.Error(result.errorMessage ?: "فشل تنفيذ أمر Shizuku.")
        }
    }
}
