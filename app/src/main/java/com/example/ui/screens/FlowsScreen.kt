package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.engine.ShizukuStatus
import com.example.domain.model.AutomationFlow
import com.example.domain.model.FlowCategory
import com.example.domain.model.arabicSummary
import com.example.ui.MasarUiState
import com.example.ui.components.ExecutionStatusBadge
import com.example.ui.components.FlowStageChip
import com.example.ui.components.FlowStageKind
import com.example.ui.components.MasarEmptyState
import com.example.ui.components.PermissionBadgesRow
import com.example.ui.components.formatArabicTimestamp
import com.example.ui.theme.LocalMasarSemantics

@Composable
fun FlowsScreen(
    state: MasarUiState,
    onToggleEngine: (Boolean) -> Unit,
    onToggleFlowEnabled: (String, Boolean) -> Unit,
    onToggleFavorite: (String, Boolean) -> Unit,
    onTestRunFlow: (AutomationFlow) -> Unit,
    onEditFlow: (String) -> Unit,
    onDeleteFlow: (AutomationFlow) -> Unit,
    onOpenTemplates: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedCategory by remember { mutableStateOf<FlowCategory?>(null) }
    var flowPendingDelete by remember { mutableStateOf<AutomationFlow?>(null) }

    val filteredFlows = remember(state.flows, selectedCategory) {
        if (selectedCategory == null) {
            state.flows
        } else {
            state.flows.filter { it.category == selectedCategory }
        }
    }

    val activeCount = remember(state.flows) { state.flows.count { it.isEnabled } }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Atmospheric Hero Status Header (Engine Pill + Shizuku Pill)
            item(key = "hero_status") {
                EngineStatusHeader(
                    engineEnabled = state.preferences.engineEnabled,
                    activeFlowCount = activeCount,
                    totalFlowCount = state.flows.size,
                    shizukuStatus = state.shizukuStatus,
                    foregroundRunning = state.foregroundServiceRunning,
                    onToggleEngine = onToggleEngine,
                    onOpenSettings = onOpenSettings
                )
            }

            // Category Filter Chips
            item(key = "category_filters") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    item {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("الكل (${state.flows.size})") },
                            modifier = Modifier.testTag("filter_all_flows")
                        )
                    }
                    items(FlowCategory.entries, key = { it.name }) { category ->
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = {
                                selectedCategory = if (selectedCategory == category) null else category
                            },
                            label = { Text(category.arabicLabel) }
                        )
                    }
                }
            }

            if (filteredFlows.isEmpty()) {
                item(key = "empty_flows") {
                    MasarEmptyState(
                        icon = Icons.Outlined.AutoAwesome,
                        title = if (state.flows.isEmpty()) "لا توجد مهام أتمتة بعد" else "لا توجد مهام ضمن هذا التصنيف",
                        subtitle = "ابدأ بإنشاء مهمة جديدة عبر الزر أدناه أو أضف قالباً جاهزاً بنقرة واحدة.",
                        action = {
                            FilledTonalButton(
                                onClick = onOpenTemplates,
                                modifier = Modifier.testTag("empty_open_templates_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("تصفّح القوالب الجاهزة")
                            }
                        }
                    )
                }
            } else {
                items(filteredFlows, key = { it.id }) { flow ->
                    AutomationFlowCard(
                        flow = flow,
                        isRunning = flow.id in state.runningFlowIds,
                        onToggleEnabled = { onToggleFlowEnabled(flow.id, it) },
                        onToggleFavorite = { onToggleFavorite(flow.id, !flow.isFavorite) },
                        onTestRun = { onTestRunFlow(flow) },
                        onEdit = { onEditFlow(flow.id) },
                        onRequestDelete = { flowPendingDelete = flow }
                    )
                }
            }
        }
    }

    flowPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { flowPendingDelete = null },
            title = { Text("حذف المهمة") },
            text = { Text("هل تريد حذف المهمة «${target.name}» نهائياً؟") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteFlow(target)
                        flowPendingDelete = null
                    }
                ) {
                    Text("حذف", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { flowPendingDelete = null }) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@Composable
private fun EngineStatusHeader(
    engineEnabled: Boolean,
    activeFlowCount: Int,
    totalFlowCount: Int,
    shizukuStatus: ShizukuStatus,
    foregroundRunning: Boolean,
    onToggleEngine: (Boolean) -> Unit,
    onOpenSettings: () -> Unit
) {
    val semantics = LocalMasarSemantics.current
    val gradient = Brush.linearGradient(
        colors = listOf(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
        )
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .background(gradient)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "مسار • Masar",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "$activeFlowCount مفعّلة من أصل $totalFlowCount مهمة",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                    )
                }

                Switch(
                    checked = engineEnabled,
                    onCheckedChange = onToggleEngine,
                    modifier = Modifier.testTag("master_engine_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Engine Status Pill
                Surface(
                    shape = CircleShape,
                    color = if (engineEnabled) semantics.successContainer else semantics.warningContainer,
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PowerSettingsNew,
                            contentDescription = "حالة المحرك",
                            tint = if (engineEnabled) semantics.onSuccessContainer else semantics.onWarningContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = when {
                                !engineEnabled -> "المحرك متوقف"
                                foregroundRunning -> "المحرك نشط (خلفية)"
                                else -> "المحرك جاهز"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (engineEnabled) semantics.onSuccessContainer else semantics.onWarningContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Shizuku Status Pill
                val shizukuReady = shizukuStatus == ShizukuStatus.READY
                Surface(
                    shape = CircleShape,
                    color = if (shizukuReady) semantics.actionContainer else MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .clickable(onClick = onOpenSettings)
                        .testTag("shizuku_status_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = "حالة Shizuku",
                            tint = if (shizukuReady) semantics.onActionContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (shizukuReady) "Shizuku متصل" else "Shizuku غير نشط",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (shizukuReady) semantics.onActionContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutomationFlowCard(
    flow: AutomationFlow,
    isRunning: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleFavorite: () -> Unit,
    onTestRun: () -> Unit,
    onEdit: () -> Unit,
    onRequestDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = if (flow.isEnabled) 2.dp else 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onEdit)
            .testTag("flow_card_${flow.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = flow.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (flow.description.isNotBlank()) {
                        Text(
                            text = flow.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.testTag("favorite_flow_${flow.id}")
                ) {
                    Icon(
                        imageVector = if (flow.isFavorite) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (flow.isFavorite) "إزالة من المفضلة" else "إضافة للمفضلة",
                        tint = if (flow.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Switch(
                    checked = flow.isEnabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("toggle_flow_${flow.id}")
                )
            }

            // Visual Mini-Flow Chips: عندما ← بشرط ← نفّذ
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                flow.triggers.firstOrNull()?.let { trigger ->
                    val extra = if (flow.triggers.size > 1) " (+${flow.triggers.size - 1})" else ""
                    FlowStageChip(
                        kind = FlowStageKind.TRIGGER,
                        text = "${trigger.arabicSummary()}$extra"
                    )
                }
                flow.conditions.firstOrNull()?.let { condition ->
                    val extra = if (flow.conditions.size > 1) " (+${flow.conditions.size - 1})" else ""
                    FlowStageChip(
                        kind = FlowStageKind.CONDITION,
                        text = "${condition.arabicSummary()}$extra"
                    )
                }
                flow.actions.firstOrNull()?.let { action ->
                    val extra = if (flow.actions.size > 1) " (+${flow.actions.size - 1})" else ""
                    FlowStageChip(
                        kind = FlowStageKind.ACTION,
                        text = "${action.arabicSummary()}$extra"
                    )
                }
            }

            // Friendly Permission Badges
            PermissionBadgesRow(badges = flow.requiredBadges())

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Footer: Last Run + Test / Edit / Delete Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    flow.lastRunStatus?.let { status ->
                        ExecutionStatusBadge(status = status)
                    }
                    Text(
                        text = flow.lastRunAt?.let { "آخر تشغيل: ${formatArabicTimestamp(it)}" }
                            ?: flow.category.arabicLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    FilledTonalButton(
                        onClick = onTestRun,
                        enabled = !isRunning,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("test_run_flow_${flow.id}")
                    ) {
                        if (isRunning) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "تجربة المهمة",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("تجربة", style = MaterialTheme.typography.labelMedium)
                    }

                    IconButton(onClick = onEdit) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = "تعديل المهمة",
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(onClick = onRequestDelete) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = "حذف المهمة",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}
