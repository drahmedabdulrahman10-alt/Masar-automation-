package com.example.domain.engine

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.InputStream
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

enum class ShizukuPermissionRequestResult {
    ALREADY_GRANTED,
    REQUESTED,
    PERMANENTLY_DENIED,
    UNAVAILABLE
}

enum class ShizukuStatus(val arabicLabel: String) {
    NOT_INSTALLED("تطبيق Shizuku غير مثبّت"),
    STOPPED("خدمة Shizuku متوقفة"),
    PERMISSION_REQUIRED("بانتظار منح إذن Shizuku"),
    UNSUPPORTED_VERSION("إصدار Shizuku قديم وغير مدعوم"),
    READY("متصل وجاهز")
}

data class ShizukuCommandResult(
    val success: Boolean,
    val exitCode: Int,
    val output: String,
    val errorMessage: String? = null
)

/**
 * Manages Shizuku non-root privileged binder lifecycle, permissions, and safe shell execution.
 */
class ShizukuManager(private val context: Context) {

    companion object {
        const val SHIZUKU_PACKAGE_NAME = "moe.shizuku.privileged.api"
        const val SHIZUKU_PERMISSION_REQUEST_CODE = 4091
        private const val COMMAND_TIMEOUT_SECONDS = 8L
        private const val MAX_OUTPUT_CHARS = 16_384

        internal suspend fun runProcessWithTimeout(
            process: Process,
            timeoutSeconds: Long = COMMAND_TIMEOUT_SECONDS,
            maxOutputChars: Int = MAX_OUTPUT_CHARS
        ): ShizukuCommandResult {
            // Close stdin immediately so interactive commands never block waiting for input
            runCatching { process.outputStream.close() }

            val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause != null) {
                    destroyProcessSafely(process)
                }
            }

            // Drain stdout and stderr concurrently on daemon threads so a grandchild holding a pipe
            // open after timeout can never trap structured coroutineScope or monitor locks.
            val stdoutDeferred = startBoundedStreamReader(
                stream = process.inputStream,
                maxChars = maxOutputChars,
                threadName = "masar-shizuku-stdout"
            )
            val stderrDeferred = startBoundedStreamReader(
                stream = process.errorStream,
                maxChars = maxOutputChars,
                threadName = "masar-shizuku-stderr"
            )

            try {
                val finished = withContext(Dispatchers.IO) {
                    process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
                }
                if (!finished) {
                    destroyProcessSafely(process)
                    val partialOut = withTimeoutOrNull(200L) { stdoutDeferred.await() }.orEmpty()
                    return ShizukuCommandResult(
                        success = false,
                        exitCode = -2,
                        output = partialOut,
                        errorMessage = "انتهت مهلة تنفيذ أمر Shizuku ($timeoutSeconds ثوانٍ)."
                    )
                }

                val stdout = withTimeoutOrNull(500L) { stdoutDeferred.await() }.orEmpty()
                val stderr = withTimeoutOrNull(500L) { stderrDeferred.await() }.orEmpty()

                val code = process.exitValue()
                return if (code == 0) {
                    ShizukuCommandResult(
                        success = true,
                        exitCode = 0,
                        output = stdout.ifBlank { "تم التنفيذ بنجاح" }
                    )
                } else {
                    ShizukuCommandResult(
                        success = false,
                        exitCode = code,
                        output = stdout,
                        errorMessage = stderr.ifBlank { "فشل الأمر برمز خروج $code" }
                    )
                }
            } finally {
                cancelHandle?.dispose()
                if (runCatching { process.isAlive }.getOrDefault(false)) {
                    destroyProcessSafely(process)
                }
            }
        }

        private fun startBoundedStreamReader(
            stream: InputStream,
            maxChars: Int,
            threadName: String
        ): CompletableDeferred<String> {
            val deferred = CompletableDeferred<String>()
            Thread(
                {
                    val result = readStreamBounded(stream, maxChars)
                    deferred.complete(result)
                },
                threadName
            ).apply {
                isDaemon = true
                start()
            }
            return deferred
        }

        private fun readStreamBounded(stream: InputStream, maxChars: Int): String {
            return runCatching {
                InputStreamReader(stream, Charsets.UTF_8).use { reader ->
                    val sb = StringBuilder()
                    val buffer = CharArray(2048)
                    var read: Int
                    while (reader.read(buffer).also { read = it } != -1) {
                        val remaining = maxChars - sb.length
                        if (remaining > 0) {
                            sb.append(buffer, 0, minOf(read, remaining))
                        }
                        // Keep draining remaining bytes so child process never blocks on full pipe
                    }
                    sb.toString().trim()
                }
            }.getOrDefault("")
        }

        private fun destroyProcessSafely(process: Process) {
            runCatching { process.outputStream.close() }
            runCatching {
                process.destroy()
                if (process.isAlive) {
                    process.destroyForcibly()
                }
            }
        }
    }

    private val _status = MutableStateFlow(ShizukuStatus.STOPPED)
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        refreshStatus()
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, _ ->
        if (requestCode == SHIZUKU_PERMISSION_REQUEST_CODE) {
            refreshStatus()
        }
    }

    private var listenersRegistered = false

    fun registerListeners() {
        if (listenersRegistered) {
            refreshStatus()
            return
        }
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
            listenersRegistered = true
        }
        refreshStatus()
    }

    fun unregisterListeners() {
        if (!listenersRegistered) return
        runCatching {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        }
        listenersRegistered = false
    }

    fun isShizukuAppInstalled(): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE_NAME, 0)
            true
        }.getOrDefault(false)
    }

    fun refreshStatus(): ShizukuStatus {
        val current = computeStatus()
        _status.value = current
        return current
    }

    private fun computeStatus(): ShizukuStatus {
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!binderAlive) {
            return if (isShizukuAppInstalled()) ShizukuStatus.STOPPED else ShizukuStatus.NOT_INSTALLED
        }
        return runCatching {
            if (Shizuku.isPreV11()) {
                ShizukuStatus.UNSUPPORTED_VERSION
            } else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                ShizukuStatus.READY
            } else {
                ShizukuStatus.PERMISSION_REQUIRED
            }
        }.getOrDefault(ShizukuStatus.STOPPED)
    }

    /**
     * Asks Shizuku for permission. When the user previously chose "deny and don't ask again"
     * ([Shizuku.shouldShowRequestPermissionRationale] == true) the system dialog will never appear again,
     * so we report [ShizukuPermissionRequestResult.PERMANENTLY_DENIED] and let the UI send the user to the Shizuku app.
     */
    fun requestPermission(): ShizukuPermissionRequestResult {
        val current = refreshStatus()
        if (current == ShizukuStatus.READY) return ShizukuPermissionRequestResult.ALREADY_GRANTED
        if (current != ShizukuStatus.PERMISSION_REQUIRED) return ShizukuPermissionRequestResult.UNAVAILABLE
        return runCatching {
            if (Shizuku.shouldShowRequestPermissionRationale()) {
                ShizukuPermissionRequestResult.PERMANENTLY_DENIED
            } else {
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
                ShizukuPermissionRequestResult.REQUESTED
            }
        }.getOrDefault(ShizukuPermissionRequestResult.UNAVAILABLE)
    }

    /**
     * Executes a shell command via Shizuku's privileged process API with strict timeout,
     * concurrent stdout/stderr draining, and graceful Arabic fallback diagnostics.
     */
    suspend fun executeShellCommand(command: String): ShizukuCommandResult = withContext(Dispatchers.IO) {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) {
            return@withContext ShizukuCommandResult(
                success = false,
                exitCode = -1,
                output = "",
                errorMessage = "أمر Shizuku فارغ."
            )
        }

        val currentStatus = refreshStatus()
        if (currentStatus != ShizukuStatus.READY) {
            return@withContext ShizukuCommandResult(
                success = false,
                exitCode = -1,
                output = "",
                errorMessage = when (currentStatus) {
                    ShizukuStatus.NOT_INSTALLED -> "تطبيق Shizuku غير مثبّت على الجهاز. يرجى تثبيته وتفعيله أولاً."
                    ShizukuStatus.STOPPED -> "خدمة Shizuku غير نشطة حالياً. افتح تطبيق Shizuku واضغط «بدء»."
                    ShizukuStatus.PERMISSION_REQUIRED -> "لم يتم منح مسار صلاحية Shizuku. افتح الإعدادات واضغط «منح الإذن»."
                    ShizukuStatus.UNSUPPORTED_VERSION -> "إصدار Shizuku المثبت قديم. يرجى التحديث إلى الإصدار الأحدث."
                    ShizukuStatus.READY -> ""
                }
            )
        }

        try {
            val newProcessMethod = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            ).apply {
                isAccessible = true
            }

            val process = newProcessMethod.invoke(
                null,
                arrayOf("sh", "-c", trimmed),
                null,
                null
            ) as Process

            runProcessWithTimeout(process)
        } catch (ce: CancellationException) {
            throw ce
        } catch (error: Throwable) {
            ShizukuCommandResult(
                success = false,
                exitCode = -3,
                output = "",
                errorMessage = "تعذر الاتصال بـ Shizuku: ${error.cause?.localizedMessage ?: error.localizedMessage ?: "خطأ غير متوقع"}"
            )
        }
    }
}
