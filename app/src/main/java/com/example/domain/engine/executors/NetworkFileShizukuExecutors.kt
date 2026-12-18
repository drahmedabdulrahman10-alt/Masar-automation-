package com.example.domain.engine.executors

import android.content.Context
import android.net.Uri
import com.example.data.repository.VariableRepository
import com.example.domain.engine.ActionExecutionResult
import com.example.domain.engine.ExecutionContext
import com.example.domain.engine.ShizukuManager
import com.example.domain.model.FlowAction
import com.example.domain.model.HttpMethod
import com.example.domain.model.MasarJson
import com.example.domain.model.ShizukuToggleCommand
import com.example.domain.model.VariableType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.Reader
import java.net.InetAddress
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Action #9: Execute HTTP GET/POST/PUT webhooks with custom headers & JSON body,
 * optionally storing the response body (or extracted JSON path) into a variable with bounded memory consumption.
 */
class HttpRequestExecutor(
    private val variableRepository: VariableRepository,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            val reqUrl = chain.request().url
            if (!reqUrl.isHttps && !isLocalNetworkHost(reqUrl.host)) {
                throw IOException("اتصال http:// غير المشفّر مسموح للشبكة المحلية فقط: ${reqUrl.host}")
            }
            chain.proceed(chain.request())
        }
        .addNetworkInterceptor { chain ->
            val reqUrl = chain.request().url
            if (!reqUrl.isHttps && !isLocalNetworkHost(reqUrl.host)) {
                throw IOException("اتصال http:// غير المشفّر مسموح للشبكة المحلية فقط: ${reqUrl.host}")
            }
            chain.proceed(chain.request())
        }
        .build()
) {
    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        internal const val MAX_STORED_RESPONSE_CHARS = 64_000
        private val ARRAY_INDEX_REGEX = Regex("\\[(\\d+)]")

        /**
         * Cleartext (`http://`) is only allowed for local-network targets: loopback, RFC1918 private
         * ranges, link-local, and local names (`.local`, `.lan`, `.home.arpa`, single-label hosts).
         * Android's network-security-config cannot express CIDR ranges, so the platform policy permits
         * cleartext and this guard enforces the "local only" rule (it resolves the host and requires
         * EVERY resolved address to be local, which also defeats public hosts disguised by DNS).
         */
        internal fun isLocalNetworkHost(
            host: String?,
            resolver: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() }
        ): Boolean {
            val h = host?.trim()?.removeSurrounding("[", "]")?.trimEnd('.')?.lowercase(Locale.US).orEmpty()
            if (h.isEmpty()) return false
            val addresses = runCatching { resolver(h) }.getOrNull().orEmpty()
            if (addresses.isEmpty()) return false
            return addresses.all {
                it.isLoopbackAddress || it.isSiteLocalAddress || it.isLinkLocalAddress ||
                    isUniqueLocalIpv6(it)
            }
        }

        private fun isUniqueLocalIpv6(address: InetAddress): Boolean {
            val bytes = address.address
            return bytes.size == 16 && (bytes[0].toInt() and 0xFE) == 0xFC // fc00::/7
        }

        internal fun readBoundedResponseText(
            reader: Reader,
            maxChars: Int = MAX_STORED_RESPONSE_CHARS
        ): String {
            val sb = StringBuilder()
            val buffer = CharArray(4096)
            while (sb.length < maxChars) {
                val toRead = minOf(buffer.size, maxChars - sb.length)
                val read = reader.read(buffer, 0, toRead)
                if (read == -1) break
                sb.append(buffer, 0, read)
            }
            return sb.toString()
        }

        /**
         * Extracts a dot-separated (or bracket-indexed, e.g. `data.items[0].price`) value
         * from a JSON payload. Returns `null` if JSON is malformed or any segment is missing.
         */
        internal fun extractJsonPath(jsonText: String, rawPath: String): String? {
            val normalizedSegments = rawPath.trim()
                .replace(ARRAY_INDEX_REGEX, ".$1")
                .split('.')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (normalizedSegments.isEmpty() || jsonText.isBlank()) return null

            var current: JsonElement = runCatching {
                MasarJson.instance.parseToJsonElement(jsonText)
            }.getOrNull() ?: return null

            for (segment in normalizedSegments) {
                current = when (current) {
                    is JsonObject -> current[segment] ?: return null
                    is JsonArray -> {
                        val index = segment.toIntOrNull() ?: return null
                        if (index !in current.indices) return null
                        current[index]
                    }
                    else -> return null
                }
            }

            return when (current) {
                is JsonNull -> ""
                is JsonPrimitive -> current.content.take(MAX_STORED_RESPONSE_CHARS)
                is JsonObject, is JsonArray -> current.toString().take(MAX_STORED_RESPONSE_CHARS)
            }
        }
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

        if (scheme == "http" && !isLocalNetworkHost(parsedUri.host)) {
            return@withContext ActionExecutionResult.Error(
                "اتصال http:// غير المشفّر مسموح للشبكة المحلية فقط (مثل 192.168.x.x). استخدم https:// للمواقع الخارجية."
            )
        }

        try {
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

            val call = httpClient.newCall(builder.build())
            val response = suspendCancellableCoroutine<Response> { cont ->
                cont.invokeOnCancellation {
                    runCatching { call.cancel() }
                }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isCancelled) return
                        cont.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (!cont.isActive) {
                            response.close()
                            return
                        }
                        cont.resume(response)
                    }
                })
            }

            response.use { res ->
                val trimmedBody = res.body?.charStream()?.use { reader ->
                    readBoundedResponseText(reader, MAX_STORED_RESPONSE_CHARS)
                }.orEmpty()

                val targetVar = action.responseVariableName?.trim().orEmpty()
                val jsonPath = action.responseJsonPath?.let { execContext.interpolate(it).trim() }.orEmpty()
                var missingJsonPath = false

                if (targetVar.isNotEmpty()) {
                    if (jsonPath.isNotEmpty()) {
                        val extracted = extractJsonPath(trimmedBody, jsonPath)
                        if (extracted != null) {
                            execContext.setVariable(targetVar, extracted)
                            variableRepository.setVariable(targetVar, extracted, VariableType.STRING)
                        } else {
                            missingJsonPath = true
                            execContext.setVariable(targetVar, "")
                        }
                    } else {
                        execContext.setVariable(targetVar, trimmedBody)
                        variableRepository.setVariable(targetVar, trimmedBody, VariableType.STRING)
                    }
                }

                when {
                    !res.isSuccessful ->
                        ActionExecutionResult.Warning("اكتمل الطلب برمز استجابة HTTP ${res.code}: ${trimmedBody.take(120)}")
                    missingJsonPath ->
                        ActionExecutionResult.Warning(
                            "اكتمل الطلب (HTTP ${res.code}) لكن تعذر استخراج المسار «$jsonPath» من استجابة JSON."
                        )
                    targetVar.isNotEmpty() && jsonPath.isNotEmpty() ->
                        ActionExecutionResult.Success(
                            "نجح طلب ${action.method.value} (HTTP ${res.code}) واستُخرج الحقل «$jsonPath» في {$targetVar}."
                        )
                    targetVar.isNotEmpty() ->
                        ActionExecutionResult.Success("نجح طلب ${action.method.value} (HTTP ${res.code}) وحُفظ الرد في {$targetVar}.")
                    else ->
                        ActionExecutionResult.Success("نجح طلب ${action.method.value} (HTTP ${res.code}).")
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (error: Throwable) {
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
class ShizukuToggleExecutor(
    private val shizukuManager: ShizukuManager
) {

    suspend fun execute(
        action: FlowAction.ShizukuSystemToggle,
        execContext: ExecutionContext
    ): ActionExecutionResult {
        val rawCommand = if (action.command == ShizukuToggleCommand.CUSTOM_SHELL) {
            execContext.interpolateForShell(action.customShellCommand.orEmpty()).trim()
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
