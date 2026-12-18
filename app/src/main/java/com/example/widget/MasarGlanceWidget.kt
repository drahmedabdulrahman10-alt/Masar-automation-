package com.example.widget

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.example.MainActivity
import com.example.MasarApplication
import com.example.domain.model.AutomationFlow
import com.example.tile.MasarTileService

private val FlowIdParamKey = ActionParameters.Key<String>("masar_widget_flow_id")

/**
 * Jetpack Glance Home Screen Widget displaying favorite Masar flows
 * with 1-tap Run and Enable/Disable toggle actions.
 */
class MasarGlanceWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as? MasarApplication
        val flows = app?.container?.flowRepository?.getAllFlowsOnce().orEmpty()
        val displayFlows = (flows.filter { it.isFavorite } + flows.filterNot { it.isFavorite })
            .distinctBy { it.id }
            .take(4)
        val engineEnabled = app?.container?.preferencesRepository?.getPreferencesOnce()?.engineEnabled ?: true

        provideContent {
            GlanceTheme {
                MasarWidgetContent(
                    flows = displayFlows,
                    engineEnabled = engineEnabled
                )
            }
        }
    }

    companion object {
        suspend fun refreshAll(context: Context) {
            runCatching {
                MasarGlanceWidget().updateAll(context)
            }
        }
    }
}

@Composable
private fun MasarWidgetContent(
    flows: List<AutomationFlow>,
    engineEnabled: Boolean
) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.surface)
            .cornerRadius(22.dp)
            .padding(14.dp)
    ) {
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "مسار • المهام السريعة",
                style = TextStyle(
                    color = GlanceTheme.colors.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                ),
                modifier = GlanceModifier.defaultWeight()
            )
            Text(
                text = if (engineEnabled) "نشط" else "متوقف",
                style = TextStyle(
                    color = if (engineEnabled) GlanceTheme.colors.primary else GlanceTheme.colors.error,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            )
        }

        Spacer(modifier = GlanceModifier.height(10.dp))

        if (flows.isEmpty()) {
            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .clickable(actionStartActivity<MainActivity>()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "أضف مهامك المفضلة من تطبيق مسار",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                )
            }
        } else {
            flows.forEach { flow ->
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .background(GlanceTheme.colors.secondaryContainer)
                        .cornerRadius(14.dp)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = flow.name,
                        maxLines = 1,
                        style = TextStyle(
                            color = GlanceTheme.colors.onSecondaryContainer,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        modifier = GlanceModifier.defaultWeight()
                    )

                    Spacer(modifier = GlanceModifier.width(6.dp))

                    Text(
                        text = if (flow.isEnabled) "مفعّل" else "معطّل",
                        style = TextStyle(
                            color = if (flow.isEnabled) GlanceTheme.colors.primary else GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = GlanceModifier
                            .background(GlanceTheme.colors.surface)
                            .cornerRadius(10.dp)
                            .clickable(
                                actionRunCallback<ToggleFlowWidgetAction>(
                                    actionParametersOf(FlowIdParamKey to flow.id)
                                )
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )

                    Spacer(modifier = GlanceModifier.width(6.dp))

                    Text(
                        text = "تشغيل",
                        style = TextStyle(
                            color = GlanceTheme.colors.onPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = GlanceModifier
                            .background(GlanceTheme.colors.primary)
                            .cornerRadius(10.dp)
                            .clickable(
                                actionRunCallback<RunFlowWidgetAction>(
                                    actionParametersOf(FlowIdParamKey to flow.id)
                                )
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

class RunFlowWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val flowId = parameters[FlowIdParamKey] ?: return
        val app = context.applicationContext as? MasarApplication ?: return
        app.container.flowExecutor.executeFlowById(
            flowId = flowId,
            triggerSummary = "ويدجت الشاشة الرئيسية",
            triggerVariables = mapOf("trigger_type" to "glance_widget"),
            bypassEnabledCheck = true
        )
        MasarGlanceWidget.refreshAll(context)
    }
}

class ToggleFlowWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val flowId = parameters[FlowIdParamKey] ?: return
        val app = context.applicationContext as? MasarApplication ?: return
        val existing = app.container.flowRepository.getFlowById(flowId) ?: return
        app.container.flowRepository.setFlowEnabled(flowId, !existing.isEnabled)
        MasarGlanceWidget.refreshAll(context)
        runCatching {
            TileService.requestListeningState(context, ComponentName(context, MasarTileService::class.java))
        }
    }
}

class MasarGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MasarGlanceWidget()
}
