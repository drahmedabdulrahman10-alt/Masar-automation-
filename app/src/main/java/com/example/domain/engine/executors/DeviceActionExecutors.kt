package com.example.domain.engine.executors

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.domain.engine.ActionExecutionResult
import com.example.domain.engine.ExecutionContext
import com.example.domain.model.AudioStreamType
import com.example.domain.model.FlowAction
import com.example.domain.model.RingerModeOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Action #1: Set Media/Ring/Alarm/Notification volume or switch Normal/Vibrate/Silent.
 */
class VolumeRingerExecutor(private val context: Context) {

    fun execute(action: FlowAction.SetVolumeOrRinger): ActionExecutionResult {
        val audioManager = context.getSystemService(AudioManager::class.java)
            ?: return ActionExecutionResult.Error("خدمة الصوت غير متوفرة على هذا الجهاز.")

        val summaries = mutableListOf<String>()
        var hasWarning = false

        action.ringerMode?.let { mode ->
            val notificationManager = context.getSystemService(NotificationManager::class.java)
            val dndGranted = notificationManager?.isNotificationPolicyAccessGranted == true
            if (mode == RingerModeOption.SILENT && !dndGranted) {
                hasWarning = true
                summaries += "تعذر التبديل إلى الصامت بدون صلاحية عدم الإزعاج"
            } else {
                val targetMode = when (mode) {
                    RingerModeOption.NORMAL -> AudioManager.RINGER_MODE_NORMAL
                    RingerModeOption.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
                    RingerModeOption.SILENT -> AudioManager.RINGER_MODE_SILENT
                }
                runCatching {
                    audioManager.ringerMode = targetMode
                    summaries += "وضع الرنين: ${mode.arabicLabel}"
                }.onFailure {
                    hasWarning = true
                    summaries += "تعذر تغيير وضع الرنين (${it.localizedMessage ?: "صلاحية مرفوضة"})"
                }
            }
        }

        if (action.streamType != null && action.volumePercent != null) {
            val androidStream = when (action.streamType) {
                AudioStreamType.MEDIA -> AudioManager.STREAM_MUSIC
                AudioStreamType.RING -> AudioManager.STREAM_RING
                AudioStreamType.ALARM -> AudioManager.STREAM_ALARM
                AudioStreamType.NOTIFICATION -> AudioManager.STREAM_NOTIFICATION
            }
            val clampedPercent = action.volumePercent.coerceIn(0, 100)
            val maxVol = audioManager.getStreamMaxVolume(androidStream)
            val targetVol = ((maxVol * clampedPercent) / 100f).roundToInt().coerceIn(0, maxVol)
            runCatching {
                audioManager.setStreamVolume(androidStream, targetVol, 0)
                summaries += "صوت ${action.streamType.arabicLabel} = $clampedPercent%"
            }.onFailure {
                hasWarning = true
                summaries += "تعذر ضبط صوت ${action.streamType.arabicLabel}"
            }
        }

        if (summaries.isEmpty()) {
            return ActionExecutionResult.Warning("لم يتم تحديد قناة صوت أو وضع رنين.")
        }
        val text = summaries.joinToString(" • ")
        return if (hasWarning) ActionExecutionResult.Warning(text) else ActionExecutionResult.Success(text)
    }
}

/**
 * Action #2: Toggle Do Not Disturb (DND) via NotificationManager.
 */
class DndExecutor(private val context: Context) {

    fun execute(action: FlowAction.SetDoNotDisturb): ActionExecutionResult {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return ActionExecutionResult.Error("خدمة الإشعارات غير متوفرة.")

        if (!nm.isNotificationPolicyAccessGranted) {
            return ActionExecutionResult.Error("يرجى منح صلاحية «الوصول إلى عدم الإزعاج» من الإعدادات أولاً.")
        }

        val filter = when {
            !action.enabled -> NotificationManager.INTERRUPTION_FILTER_ALL
            action.allowAlarmsOnly -> NotificationManager.INTERRUPTION_FILTER_ALARMS
            else -> NotificationManager.INTERRUPTION_FILTER_NONE
        }

        return runCatching {
            nm.setInterruptionFilter(filter)
            val label = when {
                !action.enabled -> "تم إيقاف وضع عدم الإزعاج."
                action.allowAlarmsOnly -> "تم تفعيل عدم الإزعاج (مع السماح بالمنبّه)."
                else -> "تم تفعيل وضع عدم الإزعاج الكامل."
            }
            ActionExecutionResult.Success(label)
        }.getOrElse {
            ActionExecutionResult.Error("فشل تعديل وضع عدم الإزعاج: ${it.localizedMessage ?: "خطأ"}")
        }
    }
}

/**
 * Action #3: Acquire or release a safe, strictly time-limited WakeLock to keep screen awake.
 */
class KeepScreenOnExecutor(private val context: Context) {

    companion object {
        private const val WAKELOCK_TAG = "Masar:KeepScreenOnLock"
        private const val MIN_SECONDS = 5
        private const val MAX_SECONDS = 1800 // 30 minutes safety cap

        private val lockGuard = Any()

        @Volatile
        private var activeWakeLock: PowerManager.WakeLock? = null

        fun releaseIfHeld() {
            synchronized(lockGuard) {
                activeWakeLock?.let { wl ->
                    runCatching {
                        if (wl.isHeld) wl.release()
                    }
                }
                activeWakeLock = null
            }
        }
    }

    @Suppress("DEPRECATION")
    fun execute(action: FlowAction.KeepScreenOn): ActionExecutionResult {
        if (action.releaseEarly) {
            releaseIfHeld()
            return ActionExecutionResult.Success("تم تحرير قفل إبقاء الشاشة مضيئة.")
        }

        val pm = context.getSystemService(PowerManager::class.java)
            ?: return ActionExecutionResult.Error("خدمة إدارة الطاقة غير متوفرة.")

        val seconds = action.durationSeconds.coerceIn(MIN_SECONDS, MAX_SECONDS)
        val timeoutMs = seconds * 1_000L

        return runCatching {
            synchronized(lockGuard) {
                releaseIfHeld()
                val wl = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    WAKELOCK_TAG
                )
                wl.setReferenceCounted(false)
                wl.acquire(timeoutMs)
                activeWakeLock = wl
            }
            ActionExecutionResult.Success("تم تفعيل إبقاء الشاشة مضيئة لمدة $seconds ثانية.")
        }.getOrElse {
            ActionExecutionResult.Error("تعذر تفعيل قفل الشاشة: ${it.localizedMessage ?: "خطأ"}")
        }
    }
}

/**
 * Action #4: Speak custom Arabic or English text using Android TextToSpeech.
 * Keeps a warm instance cached for 30s of inactivity to avoid Binder cold-start latency on repeated runs.
 */
class TextToSpeechExecutor(private val context: Context) {

    companion object {
        private const val IDLE_SHUTDOWN_MS = 30_000L
    }

    private val ttsScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ttsMutex = Mutex()
    private var cachedTts: TextToSpeech? = null
    private var idleShutdownJob: Job? = null

    fun shutdownNow() {
        ttsScope.launch {
            ttsMutex.withLock {
                idleShutdownJob?.cancel()
                idleShutdownJob = null
                releaseCachedTtsLocked()
            }
        }
    }

    private fun releaseCachedTtsLocked() {
        val current = cachedTts ?: return
        cachedTts = null
        runCatching {
            current.stop()
            current.shutdown()
        }
    }

    private fun scheduleIdleShutdownLocked() {
        idleShutdownJob?.cancel()
        idleShutdownJob = ttsScope.launch {
            delay(IDLE_SHUTDOWN_MS)
            ttsMutex.withLock {
                releaseCachedTtsLocked()
            }
        }
    }

    suspend fun execute(
        action: FlowAction.SpeakText,
        execContext: ExecutionContext
    ): ActionExecutionResult = withContext(Dispatchers.Main) {
        val textToSpeak = execContext.interpolate(action.text).trim()
        if (textToSpeak.isEmpty()) {
            return@withContext ActionExecutionResult.Warning("النص المطلوب نطقه فارغ.")
        }

        ttsMutex.withLock {
            idleShutdownJob?.cancel()
            idleShutdownJob = null

            var tts = cachedTts
            if (tts == null) {
                var localTts: TextToSpeech? = null
                val initStatus = withTimeoutOrNull(8_000L) {
                    suspendCancellableCoroutine<Int> { cont ->
                        val created = TextToSpeech(context.applicationContext) { status ->
                            if (cont.isActive) cont.resume(status)
                        }
                        localTts = created
                        cont.invokeOnCancellation {
                            runCatching { created.shutdown() }
                        }
                    }
                }

                val candidate = localTts
                if (initStatus != TextToSpeech.SUCCESS || candidate == null) {
                    if (candidate != null) {
                        runCatching { candidate.shutdown() }
                    }
                    return@withLock ActionExecutionResult.Error("تعذر تهيئة محرك تحويل النص إلى كلام (TTS).")
                }
                cachedTts = candidate
                tts = candidate
            }

            try {
                val locale = Locale.forLanguageTag(action.languageTag.ifBlank { "ar" })
                val langResult = tts.setLanguage(locale)
                val missingVoice = langResult == TextToSpeech.LANG_MISSING_DATA ||
                    langResult == TextToSpeech.LANG_NOT_SUPPORTED

                if (missingVoice) {
                    tts.setLanguage(Locale.getDefault())
                }
                tts.setSpeechRate(action.speechRate.coerceIn(0.5f, 2.0f))

                val utteranceId = "masar_tts_${UUID.randomUUID()}"
                val speakSuccess = withTimeoutOrNull(25_000L) {
                    suspendCancellableCoroutine<Boolean> { cont ->
                        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(id: String?) = Unit
                            override fun onDone(id: String?) {
                                if (id == utteranceId && cont.isActive) cont.resume(true)
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(id: String?) {
                                if (id == utteranceId && cont.isActive) cont.resume(false)
                            }

                            override fun onError(id: String?, errorCode: Int) {
                                if (id == utteranceId && cont.isActive) cont.resume(false)
                            }
                        })

                        cont.invokeOnCancellation {
                            runCatching { tts.stop() }
                        }

                        val params = Bundle().apply {
                            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
                        }
                        val queueResult = tts.speak(textToSpeak, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
                        if (queueResult != TextToSpeech.SUCCESS && cont.isActive) {
                            cont.resume(false)
                        }
                    }
                }

                when {
                    speakSuccess == true && missingVoice ->
                        ActionExecutionResult.Warning("تم نطق النص باللغة الافتراضية لعدم توفر حزمة الصوت للغة (${action.languageTag}).")
                    speakSuccess == true ->
                        ActionExecutionResult.Success("تم نطق النص: «${textToSpeak.take(40)}»")
                    speakSuccess == null -> {
                        releaseCachedTtsLocked()
                        ActionExecutionResult.Warning("انتهت مهلة انتظار اكتمال النطق.")
                    }
                    else -> {
                        releaseCachedTtsLocked()
                        ActionExecutionResult.Error("فشل نطق النص عبر محرك الصوت.")
                    }
                }
            } finally {
                runCatching { tts.setOnUtteranceProgressListener(null) }
                if (cachedTts != null) {
                    scheduleIdleShutdownLocked()
                }
            }
        }
    }
}
