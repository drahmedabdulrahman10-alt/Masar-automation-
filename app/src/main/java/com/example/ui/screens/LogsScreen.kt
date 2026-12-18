package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.ExecutionLog
import com.example.domain.model.ExecutionStatus
import com.example.ui.components.ExecutionStatusBadge
import com.example.ui.components.MasarEmptyState
import com.example.ui.components.formatArabicDuration
import com.example.ui.components.formatArabicTimestamp

@Composable
fun LogsScreen(
    logs: List<ExecutionLog>,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier,
    filterFlowId: String? = null,
    filterFlowName: String? = null,
    onClearFlowFilter: (() -> Unit)? = null
) {
    var selectedStatus by remember { mutableStateOf<ExecutionStatus?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }

    val baseLogs = remember(logs, filterFlowId) {
        if (filterFlowId == null) logs else logs.filter { it.flowId == filterFlowId }
    }

    val statusCounts = remember(baseLogs) { baseLogs.groupingBy { it.status }.eachCount() }

    val filteredLogs = remember(baseLogs, selectedStatus, searchQuery) {
        val q = searchQuery.trim()
        baseLogs.filter { log ->
            val statusOk = selectedStatus == null || log.status == selectedStatus
            if (!statusOk) return@filter false
            if (q.isEmpty()) return@filter true
            log.flowName.contains(q, ignoreCase = true) ||
                log.triggerSummary.contains(q, ignoreCase = true) ||
                log.summaryMessage.contains(q, ignoreCase = true) ||
                log.steps.any {
                    it.detail.contains(q, ignoreCase = true) ||
                        it.blockTitle.contains(q, ignoreCase = true)
                }
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "logs_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "سجل التنفيذ",
                            style = MaterialTheme.typography.headlineSmall
                        )
                    }

                    if (logs.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = { confirmClear = true },
                            modifier = Modifier.testTag("clear_logs_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteSweep,
                                contentDescription = "مسح السجل",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("مسح السجل")
                        }
                    }
                }
            }

            if (filterFlowId != null) {
                item(key = "flow_filter_banner") {
                    val resolvedName = filterFlowName
                        ?: baseLogs.firstOrNull()?.flowName
                        ?: "مهمة محددة"
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("logs_flow_filter_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "سجل المهمة: «$resolvedName» (${baseLogs.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { onClearFlowFilter?.invoke() }) {
                                Text("عرض الكل ✕")
                            }
                        }
                    }
                }
            }

            if (baseLogs.isNotEmpty()) {
                item(key = "logs_search") {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("ابحث في السجلات (المهمة أو الخطوة)...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "مسح البحث")
                                }
                            }
                        } else {
                            null
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("logs_search_input")
                    )
                }
            }

            item(key = "log_filters") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedStatus == null,
                            onClick = { selectedStatus = null },
                            label = { Text("الكل (${baseLogs.size})") }
                        )
                    }
                    items(ExecutionStatus.entries, key = { it.name }) { status ->
                        FilterChip(
                            selected = selectedStatus == status,
                            onClick = {
                                selectedStatus = if (selectedStatus == status) null else status
                            },
                            label = { Text("${status.arabicLabel} (${statusCounts[status] ?: 0})") }
                        )
                    }
                }
            }

            if (filteredLogs.isEmpty()) {
                item(key = "empty_logs") {
                    MasarEmptyState(
                        icon = Icons.Outlined.History,
                        title = when {
                            logs.isEmpty() -> "لا توجد سجلات تنفيذ حتى الآن"
                            baseLogs.isEmpty() -> "لا توجد سجلات لهذه المهمة بعد"
                            else -> "لا توجد سجلات مطابقة"
                        },
                        subtitle = if (baseLogs.isEmpty()) {
                            "عند تشغيل المهمة تلقائياً أو الضغط على «تجربة»، سيظهر هنا التتبع الكامل لكل خطوة."
                        } else {
                            "جرّب تغيير الفلتر أو مسح نص البحث."
                        }
                    )
                }
            } else {
                items(
                    items = filteredLogs,
                    key = { it.id },
                    contentType = { "log_card" }
                ) { log ->
                    ExpandableLogCard(log = log)
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("مسح سجل التنفيذ") },
            text = { Text("هل تريد حذف جميع سجلات التنفيذ المحفوظة؟") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearLogs()
                        confirmClear = false
                    }
                ) {
                    Text("مسح", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@Composable
private fun ExpandableLogCard(log: ExecutionLog) {
    var expanded by remember(log.id) { mutableStateOf(false) }
    val headerSubtitle = remember(log.startedAt, log.durationMillis) {
        "${formatArabicTimestamp(log.startedAt)} • ${formatArabicDuration(log.durationMillis)}"
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable { expanded = !expanded }
            .testTag("log_card_${log.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = log.flowName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = headerSubtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                ExecutionStatusBadge(status = log.status)
            }

            Text(
                text = "المحفّز: ${log.triggerSummary}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = log.summaryMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "إخفاء التفاصيل" else "عرض الخطوات",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (log.steps.isEmpty()) {
                        Text(
                            text = "لا توجد تفاصيل خطوات إضافية.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        log.steps.forEach { step ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${step.stepIndex}. ${step.blockTitle}",
                                            style = MaterialTheme.typography.labelLarge,
                                            modifier = Modifier.weight(1f)
                                        )
                                        ExecutionStatusBadge(status = step.status)
                                    }
                                    Text(
                                        text = step.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
