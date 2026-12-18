package com.example.ui

import android.content.ClipboardManager
import android.content.ComponentName
import android.net.Uri
import android.service.quicksettings.TileService
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.MasarContainer
import com.example.data.backup.BackupOperationResult
import com.example.data.backup.RestoreMode
import com.example.data.repository.MasarUserPreferences
import com.example.domain.engine.ShizukuPermissionRequestResult
import com.example.domain.engine.ShizukuStatus
import com.example.domain.model.AutomationFlow
import com.example.domain.model.ExecutionLog
import com.example.domain.model.MasarVariable
import com.example.domain.model.ThemeMode
import com.example.domain.model.VariableType
import com.example.domain.templates.MasarTemplate
import com.example.tile.MasarTileService
import com.example.triggers.MasarForegroundService
import com.example.ui.permissions.PermissionHealthSnapshot
import com.example.ui.permissions.PermissionsHealthChecker
import com.example.widget.MasarGlanceWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class MasarUiState(
    val flows: List<AutomationFlow> = emptyList(),
    val logs: List<ExecutionLog> = emptyList(),
    val variables: List<MasarVariable> = emptyList(),
    val preferences: MasarUserPreferences = MasarUserPreferences(),
    val shizukuStatus: ShizukuStatus = ShizukuStatus.STOPPED,
    val foregroundServiceRunning: Boolean = false,
    val permissionsHealth: PermissionHealthSnapshot = PermissionHealthSnapshot(),
    val runningFlowIds: Set<String> = emptySet(),
    val isTestingShizuku: Boolean = false
)

class MasarViewModel(
    private val container: MasarContainer
) : ViewModel() {

    private val _permissionsHealth = MutableStateFlow(PermissionHealthSnapshot())
    private val _runningFlowIds = MutableStateFlow<Set<String>>(emptySet())
    private val _isTestingShizuku = MutableStateFlow(false)

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    val themeSettings: StateFlow<Pair<ThemeMode, Boolean>> = container.preferencesRepository.preferencesFlow
        .map { it.themeMode to it.useDynamicColor }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ThemeMode.SYSTEM to true
        )

    val uiState: StateFlow<MasarUiState> = combine(
        container.flowRepository.observeAllFlows(),
        container.executionLogRepository.observeRecentLogs(150),
        container.variableRepository.observeAllVariables(),
        container.preferencesRepository.preferencesFlow,
        container.shizukuManager.status,
        MasarForegroundService.isRunning,
        _permissionsHealth,
        _runningFlowIds,
        _isTestingShizuku
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        MasarUiState(
            flows = values[0] as List<AutomationFlow>,
            logs = values[1] as List<ExecutionLog>,
            variables = values[2] as List<MasarVariable>,
            preferences = values[3] as MasarUserPreferences,
            shizukuStatus = values[4] as ShizukuStatus,
            foregroundServiceRunning = values[5] as Boolean,
            permissionsHealth = values[6] as PermissionHealthSnapshot,
            runningFlowIds = values[7] as Set<String>,
            isTestingShizuku = values[8] as Boolean
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MasarUiState(
            permissionsHealth = _permissionsHealth.value,
            shizukuStatus = container.shizukuManager.status.value
        )
    )

    init {
        refreshPermissionsHealth()
    }

    fun refreshPermissionsHealth() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                val shizuku = container.shizukuManager.refreshStatus()
                PermissionsHealthChecker.inspect(container.appContext, shizuku)
            }
            val previous = _permissionsHealth.value
            _permissionsHealth.value = snapshot
            // Location permissions may have just been granted/revoked: (re)register or drop geofences accordingly.
            if (previous.geofenceReady != snapshot.geofenceReady) {
                runCatching { container.triggerCoordinator.syncNow() }
            }
        }
    }

    fun toggleFlowEnabled(flowId: String, enabled: Boolean) {
        viewModelScope.launch {
            container.flowRepository.setFlowEnabled(flowId, enabled)
            MasarGlanceWidget.refreshAll(container.appContext)
            refreshQuickTile()
        }
    }

    fun toggleFlowFavorite(flowId: String, favorite: Boolean) {
        viewModelScope.launch {
            container.flowRepository.setFlowFavorite(flowId, favorite)
            MasarGlanceWidget.refreshAll(container.appContext)
            refreshQuickTile()
        }
    }

    fun saveFlow(flow: AutomationFlow) {
        viewModelScope.launch {
            container.flowRepository.saveFlow(flow)
            MasarGlanceWidget.refreshAll(container.appContext)
            refreshQuickTile()
            emitMessage("تم حفظ المهمة «${flow.name}»")
        }
    }

    fun duplicateFlow(flow: AutomationFlow) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val copy = flow.copy(
                id = UUID.randomUUID().toString(),
                name = "${flow.name} (نسخة)",
                runCount = 0,
                lastRunAt = null,
                lastRunStatus = null,
                createdAt = now,
                updatedAt = now
            )
            container.flowRepository.saveFlow(copy)
            MasarGlanceWidget.refreshAll(container.appContext)
            refreshQuickTile()
            emitMessage("تم نسخ المهمة إلى «${copy.name}»")
        }
    }

    fun shareFlow(flow: AutomationFlow) {
        viewModelScope.launch {
            val chooser = withContext(Dispatchers.IO) {
                container.backupManager.createShareFlowIntent(flow)
            }
            runCatching {
                container.appContext.startActivity(chooser)
            }.onFailure { err ->
                emitMessage("تعذر فتح نافذة المشاركة: ${err.localizedMessage ?: "خطأ"}")
            }
        }
    }

    fun deleteFlow(flow: AutomationFlow) {
        viewModelScope.launch {
            container.flowRepository.deleteFlow(flow.id)
            MasarGlanceWidget.refreshAll(container.appContext)
            refreshQuickTile()
            emitMessage("تم حذف المهمة «${flow.name}»")
        }
    }

    fun testRunFlow(flow: AutomationFlow, bypassConditions: Boolean = false) {
        if (flow.id in _runningFlowIds.value) return
        viewModelScope.launch {
            _runningFlowIds.value = _runningFlowIds.value + flow.id
            try {
                val log = container.flowExecutor.executeFlow(
                    flow = flow,
                    triggerSummary = if (bypassConditions) {
                        "تشغيل تجريبي (مع تخطي الشروط)"
                    } else {
                        "تشغيل تجريبي من الواجهة"
                    },
                    triggerVariables = mapOf("trigger_type" to "manual_test"),
                    bypassConditions = bypassConditions
                )
                emitMessage("${flow.name}: ${log.status.arabicLabel} — ${log.summaryMessage}")
            } finally {
                _runningFlowIds.value = _runningFlowIds.value - flow.id
            }
        }
    }

    fun addTemplateToMyFlows(template: MasarTemplate) {
        viewModelScope.launch {
            val newFlow = template.buildFlow()
            container.flowRepository.saveFlow(newFlow)
            MasarGlanceWidget.refreshAll(container.appContext)
            emitMessage("تمت إضافة «${template.title}» إلى مهامك")
        }
    }

    fun clearAllLogs() {
        viewModelScope.launch {
            container.executionLogRepository.clearAllLogs()
            emitMessage("تم مسح سجل التنفيذ بالكامل")
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            container.preferencesRepository.setThemeMode(mode)
        }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setUseDynamicColor(enabled)
        }
    }

    fun setEngineEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setEngineEnabled(enabled)
            MasarGlanceWidget.refreshAll(container.appContext)
            emitMessage(if (enabled) "تم تشغيل محرك مسار" else "تم إيقاف محرك مسار مؤقتاً")
        }
    }

    fun setQuickTileFlowId(flowId: String?) {
        viewModelScope.launch {
            container.preferencesRepository.setQuickTileFlowId(flowId)
            refreshQuickTile()
            emitMessage("تم تحديث مهمة بلاطة الإعدادات السريعة")
        }
    }

    /** Asks the system to rebind our Quick Settings tile so its label/state follow the new flow immediately. */
    private fun refreshQuickTile() {
        runCatching {
            val ctx = container.appContext
            TileService.requestListeningState(ctx, ComponentName(ctx, MasarTileService::class.java))
        }
    }

    fun saveVariable(name: String, value: String, type: VariableType) {
        viewModelScope.launch {
            // Letters (incl. Arabic), digits and underscore only — matches VariableInterpolator's placeholder syntax.
            val clean = name.trim()
                .replace(Regex("\\s+"), "_")
                .replace(Regex("[^\\p{L}\\p{N}_]"), "")
            if (clean.isEmpty()) {
                emitMessage("يرجى إدخال اسم صالح للمتغير")
                return@launch
            }
            container.variableRepository.setVariable(clean, value, type)
            emitMessage("تم حفظ المتغير {$clean}")
        }
    }

    fun deleteVariable(name: String) {
        viewModelScope.launch {
            container.variableRepository.deleteVariable(name)
            emitMessage("تم حذف المتغير {$name}")
        }
    }

    fun requestShizukuPermission() {
        when (container.shizukuManager.requestPermission()) {
            ShizukuPermissionRequestResult.ALREADY_GRANTED -> emitMessage("صلاحية Shizuku ممنوحة بالفعل ✓")
            ShizukuPermissionRequestResult.REQUESTED -> Unit // the system dialog is shown; status refreshes via the listener
            ShizukuPermissionRequestResult.PERMANENTLY_DENIED -> {
                emitMessage("تم رفض الإذن نهائياً. افتح Shizuku ← «التطبيقات المصرّح لها» ← فعّل «مسار».")
                PermissionsHealthChecker.openShizukuApp(container.appContext)
            }
            ShizukuPermissionRequestResult.UNAVAILABLE ->
                emitMessage("تأكد من تثبيت وتشغيل خدمة Shizuku أولاً.")
        }
        refreshPermissionsHealth()
    }

    fun testShizukuConnection() {
        if (_isTestingShizuku.value) return
        viewModelScope.launch {
            _isTestingShizuku.value = true
            try {
                val res = container.shizukuManager.executeShellCommand("echo masar_shizuku_ok && getprop ro.build.version.release")
                refreshPermissionsHealth()
                if (res.success) {
                    emitMessage("Shizuku يعمل بنجاح! (${res.output.replace("\n", " • ")})")
                } else {
                    emitMessage(res.errorMessage ?: "فشل اختبار Shizuku")
                }
            } finally {
                _isTestingShizuku.value = false
            }
        }
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            when (val res = container.backupManager.exportToUri(uri)) {
                is BackupOperationResult.ExportSuccess ->
                    emitMessage("تم تصدير ${res.flowsCount} مهمة و ${res.variablesCount} متغير بنجاح.")
                is BackupOperationResult.Error ->
                    emitMessage(res.arabicMessage)
                is BackupOperationResult.ImportSuccess -> Unit
            }
        }
    }

    fun importBackup(uri: Uri, mode: RestoreMode) {
        viewModelScope.launch {
            when (val res = container.backupManager.importFromUri(uri, mode)) {
                is BackupOperationResult.ImportSuccess -> {
                    MasarGlanceWidget.refreshAll(container.appContext)
                    refreshQuickTile()
                    emitMessage("تم استيراد ${res.flowsCount} مهمة و ${res.variablesCount} متغير بنجاح.")
                }
                is BackupOperationResult.Error ->
                    emitMessage(res.arabicMessage)
                is BackupOperationResult.ExportSuccess -> Unit
            }
        }
    }

    fun importBackupFromClipboard() {
        viewModelScope.launch {
            val clipboard = container.appContext.getSystemService(ClipboardManager::class.java)
            val clipText = clipboard?.primaryClip
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.coerceToText(container.appContext)
                ?.toString()
                .orEmpty()
                .trim()
            if (clipText.isEmpty()) {
                emitMessage("الحافظة فارغة — انسخ نص JSON لمهمة أو نسخة احتياطية أولاً.")
                return@launch
            }
            when (val res = container.backupManager.importFromJsonString(clipText, RestoreMode.MERGE)) {
                is BackupOperationResult.ImportSuccess -> {
                    MasarGlanceWidget.refreshAll(container.appContext)
                    refreshQuickTile()
                    emitMessage("تم استيراد ${res.flowsCount} مهمة و ${res.variablesCount} متغير من الحافظة بنجاح.")
                }
                is BackupOperationResult.Error ->
                    emitMessage(res.arabicMessage)
                is BackupOperationResult.ExportSuccess -> Unit
            }
        }
    }

    private fun emitMessage(message: String) {
        _snackbarMessages.tryEmit(message)
    }

    class Factory(private val container: MasarContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MasarViewModel(container) as T
        }
    }
}
