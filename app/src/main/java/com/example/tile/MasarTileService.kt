package com.example.tile

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.MasarApplication
import com.example.domain.model.AutomationFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android Quick Settings Tile (بلاطة الإعدادات السريعة) that runs the user's
 * selected Masar flow (or first favorite/enabled flow) with a single tap.
 */
class MasarTileService : TileService() {

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onStartListening() {
        super.onStartListening()
        tileScope.launch {
            refreshTileAppearance()
        }
    }

    override fun onClick() {
        super.onClick()
        val app = applicationContext as? MasarApplication ?: return

        qsTile?.apply {
            state = Tile.STATE_ACTIVE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = "جاري التنفيذ..."
            }
            updateTile()
        }

        tileScope.launch {
            val targetFlow = resolveBoundFlow(app)
            if (targetFlow != null) {
                val log = app.container.flowExecutor.executeFlow(
                    flow = targetFlow,
                    triggerSummary = "بلاطة الإعدادات السريعة",
                    triggerVariables = mapOf("trigger_type" to "quick_settings_tile")
                )
                qsTile?.apply {
                    state = Tile.STATE_INACTIVE
                    label = targetFlow.name.take(24)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        subtitle = log.status.arabicLabel
                    }
                    updateTile()
                }
            } else {
                qsTile?.apply {
                    state = Tile.STATE_UNAVAILABLE
                    label = "مهمة مسار"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        subtitle = "أضف مهمة من التطبيق"
                    }
                    updateTile()
                }
            }
        }
    }

    override fun onDestroy() {
        tileScope.cancel()
        super.onDestroy()
    }

    private suspend fun refreshTileAppearance() {
        val app = applicationContext as? MasarApplication ?: return
        val tile = qsTile ?: return
        val targetFlow = resolveBoundFlow(app)

        if (targetFlow != null) {
            tile.state = Tile.STATE_INACTIVE
            tile.label = targetFlow.name.take(24)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = "اضغط للتشغيل"
            }
        } else {
            tile.state = Tile.STATE_UNAVAILABLE
            tile.label = "مهمة مسار"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = "لا توجد مهام"
            }
        }
        tile.updateTile()
    }

    private suspend fun resolveBoundFlow(app: MasarApplication): AutomationFlow? {
        val prefs = app.container.preferencesRepository.getPreferencesOnce()
        val explicitId = prefs.quickTileFlowId
        if (!explicitId.isNullOrBlank()) {
            app.container.flowRepository.getFlowById(explicitId)?.let { return it }
        }
        val all = app.container.flowRepository.getAllFlowsOnce()
        return all.firstOrNull { it.isFavorite && it.isEnabled }
            ?: all.firstOrNull { it.isFavorite }
            ?: all.firstOrNull { it.isEnabled }
            ?: all.firstOrNull()
    }
}
