package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AutomationFlow
import com.example.domain.model.Condition
import com.example.domain.model.FlowAction
import com.example.domain.model.FlowCategory
import com.example.domain.model.Trigger
import com.example.domain.model.arabicSummary
import com.example.ui.components.PermissionBadgesRow
import com.example.ui.theme.LocalMasarSemantics
import java.util.UUID

/**
 * Visual vertical block editor for creating or editing a Masar Automation Flow:
 * عندما (Triggers - Blue) ↓ بشرط (Conditions - Amber) ↓ نفّذ (Actions & Logic - Emerald)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlowBuilderScreen(
    existingFlow: AutomationFlow?,
    onBack: () -> Unit,
    onSave: (AutomationFlow) -> Unit,
    runningFlowIds: Set<String> = emptySet(),
    onTestRunDraft: ((AutomationFlow, Boolean) -> Unit)? = null
) {
    val semantics = LocalMasarSemantics.current

    val flowId = remember(existingFlow?.id) { existingFlow?.id ?: UUID.randomUUID().toString() }
    val initialTriggers = remember(existingFlow?.id) { existingFlow?.triggers ?: listOf(Trigger.Manual()) }
    var name by remember(existingFlow?.id) { mutableStateOf(existingFlow?.name ?: "") }
    var description by remember(existingFlow?.id) { mutableStateOf(existingFlow?.description ?: "") }
    var category by remember(existingFlow?.id) { mutableStateOf(existingFlow?.category ?: FlowCategory.CUSTOM) }
    var isFavorite by remember(existingFlow?.id) { mutableStateOf(existingFlow?.isFavorite ?: false) }
    var matchAllConditions by remember(existingFlow?.id) { mutableStateOf(existingFlow?.matchAllConditions ?: true) }
    var triggers by remember(existingFlow?.id) { mutableStateOf(initialTriggers) }
    var conditions by remember(existingFlow?.id) { mutableStateOf(existingFlow?.conditions ?: emptyList()) }
    var actions by remember(existingFlow?.id) { mutableStateOf(existingFlow?.actions ?: emptyList()) }

    var showTriggerPicker by remember { mutableStateOf(false) }
    var pendingNewTrigger by remember { mutableStateOf<Trigger?>(null) }
    var editingTriggerIndex by remember { mutableStateOf<Int?>(null) }

    var showConditionPicker by remember { mutableStateOf(false) }
    var pendingNewCondition by remember { mutableStateOf<Condition?>(null) }
    var editingConditionIndex by remember { mutableStateOf<Int?>(null) }

    var showActionPicker by remember { mutableStateOf(false) }
    var pendingNewAction by remember { mutableStateOf<FlowAction?>(null) }
    var editingActionIndex by remember { mutableStateOf<Int?>(null) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showTestMenu by remember { mutableStateOf(false) }

    val hasUnsavedChanges = remember(
        existingFlow,
        initialTriggers,
        name,
        description,
        category,
        isFavorite,
        matchAllConditions,
        triggers,
        conditions,
        actions
    ) {
        if (existingFlow == null) {
            name.isNotBlank() ||
                description.isNotBlank() ||
                category != FlowCategory.CUSTOM ||
                isFavorite ||
                !matchAllConditions ||
                triggers != initialTriggers ||
                conditions.isNotEmpty() ||
                actions.isNotEmpty()
        } else {
            name != existingFlow.name ||
                description != existingFlow.description ||
                category != existingFlow.category ||
                isFavorite != existingFlow.isFavorite ||
                matchAllConditions != existingFlow.matchAllConditions ||
                triggers != existingFlow.triggers ||
                conditions != existingFlow.conditions ||
                actions != existingFlow.actions
        }
    }

    val requestBack = remember(hasUnsavedChanges, onBack) {
        {
            if (hasUnsavedChanges) showDiscardDialog = true else onBack()
        }
    }

    BackHandler(enabled = hasUnsavedChanges) {
        showDiscardDialog = true
    }

    val requiredBadges = remember(triggers, conditions, actions) {
        AutomationFlow(
            id = flowId,
            name = "",
            triggers = triggers,
            conditions = conditions,
            actions = actions
        ).requiredBadges()
    }
    val triggerSummaries = remember(triggers) { triggers.map { it.arabicSummary() } }
    val conditionSummaries = remember(conditions) { conditions.map { it.arabicSummary() } }
    val actionSummaries = remember(actions) { actions.mapIndexed { idx, action -> "${idx + 1}. ${action.arabicSummary()}" } }

    val draftFlow = remember(flowId, existingFlow, name, description, category, isFavorite, matchAllConditions, triggers, conditions, actions) {
        (existingFlow ?: AutomationFlow(id = flowId, name = name)).copy(
            id = flowId,
            name = name.trim().ifBlank { "مهمة بدون عنوان" },
            description = description.trim(),
            category = category,
            isFavorite = isFavorite,
            matchAllConditions = matchAllConditions,
            triggers = triggers,
            conditions = conditions,
            actions = actions
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (existingFlow == null) "إنشاء مهمة جديدة" else "تعديل المهمة",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = requestBack,
                        modifier = Modifier.testTag("builder_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "رجوع"
                        )
                    }
                },
                actions = {
                    if (onTestRunDraft != null) {
                        val isTestingThis = flowId in runningFlowIds
                        Box {
                            FilledTonalButton(
                                onClick = {
                                    if (conditions.isEmpty()) {
                                        onTestRunDraft(draftFlow, false)
                                    } else {
                                        showTestMenu = true
                                    }
                                },
                                enabled = actions.isNotEmpty() && !isTestingThis,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .testTag("builder_test_button")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("تجربة")
                                if (conditions.isNotEmpty()) {
                                    Icon(Icons.Rounded.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                            }
                            DropdownMenu(
                                expanded = showTestMenu,
                                onDismissRequest = { showTestMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("تجربة عادية (مع فحص الشروط)") },
                                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                                    onClick = {
                                        showTestMenu = false
                                        onTestRunDraft(draftFlow, false)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("تجربة فورية (تخطي الشروط)") },
                                    leadingIcon = { Icon(Icons.Rounded.Bolt, contentDescription = null) },
                                    onClick = {
                                        showTestMenu = false
                                        onTestRunDraft(draftFlow, true)
                                    }
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            onSave(draftFlow)
                            onBack()
                        },
                        enabled = triggers.isNotEmpty() && actions.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .testTag("builder_save_button")
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("حفظ")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Metadata card
                item(key = "flow_meta") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = name,
                                onValueChange = { name = it },
                                label = { Text("اسم المهمة") },
                                placeholder = { Text("مثال: وضع النوم الذكي") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("builder_name_input")
                            )
                            OutlinedTextField(
                                value = description,
                                onValueChange = { description = it },
                                label = { Text("وصف مختصر (اختياري)") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(FlowCategory.entries, key = { it.name }) { cat ->
                                    FilterChip(
                                        selected = category == cat,
                                        onClick = { category = cat },
                                        label = { Text(cat.arabicLabel) }
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("تثبيت في المفضلة والويدجت", style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = isFavorite, onCheckedChange = { isFavorite = it })
                            }
                            PermissionBadgesRow(badges = requiredBadges)
                        }
                    }
                }

                // SECTION 1: TRIGGERS (عندما... - Blue)
                item(key = "section_triggers") {
                    StageBlockSection(
                        title = "عندما... (المحفّزات)",
                        subtitle = "الحدث الذي يبدأ تشغيل المهمة تلقائياً",
                        icon = Icons.Rounded.Bolt,
                        containerColor = semantics.triggerContainer,
                        onContainerColor = semantics.onTriggerContainer,
                        accentColor = semantics.triggerAccent,
                        addButtonLabel = "إضافة محفّز",
                        addButtonTestTag = "builder_add_trigger",
                        onAddClick = { showTriggerPicker = true }
                    ) {
                        if (triggers.isEmpty()) {
                            Text(
                                "أضف محفّزاً واحداً على الأقل لتشغيل المهمة.",
                                style = MaterialTheme.typography.bodySmall,
                                color = semantics.onTriggerContainer.copy(alpha = 0.8f)
                            )
                        } else {
                            triggerSummaries.forEachIndexed { idx, summary ->
                                EditableBlockRow(
                                    index = idx,
                                    total = triggers.size,
                                    label = summary,
                                    onEdit = { editingTriggerIndex = idx },
                                    onMoveUp = { triggers = triggers.swapItems(idx, idx - 1) },
                                    onMoveDown = { triggers = triggers.swapItems(idx, idx + 1) },
                                    onDelete = { triggers = triggers.filterIndexed { i, _ -> i != idx } }
                                )
                            }
                        }
                    }
                }

                item(key = "arrow_1") { FlowConnectorArrow() }

                // SECTION 2: CONDITIONS (بشرط... - Amber)
                item(key = "section_conditions") {
                    StageBlockSection(
                        title = "بشرط... (اختياري)",
                        subtitle = "قيود إضافية يجب تحققها قبل التنفيذ",
                        icon = Icons.Rounded.FilterAlt,
                        containerColor = semantics.conditionContainer,
                        onContainerColor = semantics.onConditionContainer,
                        accentColor = semantics.conditionAccent,
                        addButtonLabel = "إضافة شرط",
                        addButtonTestTag = "builder_add_condition",
                        onAddClick = { showConditionPicker = true }
                    ) {
                        if (conditions.size > 1) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = matchAllConditions,
                                    onClick = { matchAllConditions = true },
                                    label = { Text("تحقق جميع الشروط (AND)") }
                                )
                                FilterChip(
                                    selected = !matchAllConditions,
                                    onClick = { matchAllConditions = false },
                                    label = { Text("أي شرط واحد (OR)") }
                                )
                            }
                        }
                        if (conditions.isEmpty()) {
                            Text(
                                "بدون شروط: ستعمل المهمة دائماً عند تحقق المحفّز.",
                                style = MaterialTheme.typography.bodySmall,
                                color = semantics.onConditionContainer.copy(alpha = 0.8f)
                            )
                        } else {
                            conditionSummaries.forEachIndexed { idx, summary ->
                                EditableBlockRow(
                                    index = idx,
                                    total = conditions.size,
                                    label = summary,
                                    onEdit = { editingConditionIndex = idx },
                                    onMoveUp = { conditions = conditions.swapItems(idx, idx - 1) },
                                    onMoveDown = { conditions = conditions.swapItems(idx, idx + 1) },
                                    onDelete = { conditions = conditions.filterIndexed { i, _ -> i != idx } }
                                )
                            }
                        }
                    }
                }

                item(key = "arrow_2") { FlowConnectorArrow() }

                // SECTION 3: ACTIONS & LOGIC (نفّذ... - Emerald)
                item(key = "section_actions") {
                    StageBlockSection(
                        title = "نفّذ... (الإجراءات والمنطق)",
                        subtitle = "الخطوات التي سيقوم بها مسار بالترتيب",
                        icon = Icons.Rounded.PlayArrow,
                        containerColor = semantics.actionContainer,
                        onContainerColor = semantics.onActionContainer,
                        accentColor = semantics.actionAccent,
                        addButtonLabel = "إضافة إجراء",
                        addButtonTestTag = "builder_add_action",
                        onAddClick = { showActionPicker = true }
                    ) {
                        if (actions.isEmpty()) {
                            Text(
                                "أضف إجراءً واحداً على الأقل لتفعيل الحفظ (صوت، عدم إزعاج، Shizuku، Webhook، انتظار، If/Else...).",
                                style = MaterialTheme.typography.bodySmall,
                                color = semantics.onActionContainer.copy(alpha = 0.8f)
                            )
                        } else {
                            actionSummaries.forEachIndexed { idx, summary ->
                                EditableBlockRow(
                                    index = idx,
                                    total = actions.size,
                                    label = summary,
                                    onEdit = { editingActionIndex = idx },
                                    onMoveUp = { actions = actions.swapItems(idx, idx - 1) },
                                    onMoveDown = { actions = actions.swapItems(idx, idx + 1) },
                                    onDelete = { actions = actions.filterIndexed { i, _ -> i != idx } }
                                )
                            }
                        }
                    }
                }

                item(key = "bottom_spacer") { Spacer(modifier = Modifier.height(32.dp)) }
            }
        }
    }

    // Pickers & Config Dialogs (new blocks are staged in pendingNew* and committed only on Save)
    if (showTriggerPicker) {
        TriggerTypePickerDialog(
            onDismiss = { showTriggerPicker = false },
            onPicked = { picked ->
                showTriggerPicker = false
                pendingNewTrigger = picked
            }
        )
    }

    pendingNewTrigger?.let { draft ->
        TriggerConfigDialog(
            initial = draft,
            onDismiss = { pendingNewTrigger = null },
            onSave = { saved ->
                triggers = triggers + saved
                pendingNewTrigger = null
            }
        )
    }

    editingTriggerIndex?.let { idx ->
        triggers.getOrNull(idx)?.let { target ->
            TriggerConfigDialog(
                initial = target,
                onDismiss = { editingTriggerIndex = null },
                onSave = { updated ->
                    triggers = triggers.toMutableList().apply { set(idx, updated) }
                    editingTriggerIndex = null
                }
            )
        }
    }

    if (showConditionPicker) {
        ConditionTypePickerDialog(
            onDismiss = { showConditionPicker = false },
            onPicked = { picked ->
                showConditionPicker = false
                pendingNewCondition = picked
            }
        )
    }

    pendingNewCondition?.let { draft ->
        ConditionConfigDialog(
            initial = draft,
            onDismiss = { pendingNewCondition = null },
            onSave = { saved ->
                conditions = conditions + saved
                pendingNewCondition = null
            }
        )
    }

    editingConditionIndex?.let { idx ->
        conditions.getOrNull(idx)?.let { target ->
            ConditionConfigDialog(
                initial = target,
                onDismiss = { editingConditionIndex = null },
                onSave = { updated ->
                    conditions = conditions.toMutableList().apply { set(idx, updated) }
                    editingConditionIndex = null
                }
            )
        }
    }

    if (showActionPicker) {
        ActionTypePickerDialog(
            onDismiss = { showActionPicker = false },
            onPicked = { picked ->
                showActionPicker = false
                pendingNewAction = picked
            }
        )
    }

    pendingNewAction?.let { draft ->
        ActionConfigDialog(
            initial = draft,
            onDismiss = { pendingNewAction = null },
            onSave = { saved ->
                actions = actions + saved
                pendingNewAction = null
            }
        )
    }

    editingActionIndex?.let { idx ->
        actions.getOrNull(idx)?.let { target ->
            ActionConfigDialog(
                initial = target,
                onDismiss = { editingActionIndex = null },
                onSave = { updated ->
                    actions = actions.toMutableList().apply { set(idx, updated) }
                    editingActionIndex = null
                }
            )
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("تجاهل التعديلات غير المحفوظة؟") },
            text = { Text("لديك تغييرات لم تُحفظ بعد في هذه المهمة. هل تريد الخروج وتجاهلها؟") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onBack()
                    }
                ) {
                    Text("تجاهل والخروج", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text("متابعة التعديل")
                }
            }
        )
    }
}

@Composable
private fun StageBlockSection(
    title: String,
    subtitle: String,
    icon: ImageVector,
    containerColor: Color,
    onContainerColor: Color,
    accentColor: Color,
    addButtonLabel: String,
    addButtonTestTag: String,
    onAddClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = containerColor.copy(alpha = 0.55f),
        border = BorderStroke(1.2.dp, accentColor.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = accentColor)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = onContainerColor
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = onContainerColor.copy(alpha = 0.8f)
                    )
                }
            }

            content()

            FilledTonalButton(
                onClick = onAddClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(addButtonTestTag)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(addButtonLabel)
            }
        }
    }
}

@Composable
private fun EditableBlockRow(
    index: Int,
    total: Int,
    label: String,
    onEdit: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onEdit)
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp)
            )
            if (index > 0) {
                IconButton(onClick = onMoveUp) {
                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "تحريك للأعلى", modifier = Modifier.size(20.dp))
                }
            }
            if (index < total - 1) {
                IconButton(onClick = onMoveDown) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "تحريك للأسفل", modifier = Modifier.size(20.dp))
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = "حذف الكتلة",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun FlowConnectorArrow() {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.ArrowDownward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(22.dp)
        )
    }
}

private fun <T> List<T>.swapItems(fromIndex: Int, toIndex: Int): List<T> {
    if (fromIndex !in indices || toIndex !in indices) return this
    val copy = toMutableList()
    val tmp = copy[fromIndex]
    copy[fromIndex] = copy[toIndex]
    copy[toIndex] = tmp
    return copy
}
