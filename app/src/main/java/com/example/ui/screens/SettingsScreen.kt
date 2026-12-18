package com.example.ui.screens

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.clickable
import com.example.domain.model.MasarVariable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.backup.RestoreMode
import com.example.domain.engine.ShizukuStatus
import com.example.domain.model.ThemeMode
import com.example.domain.model.VariableType
import com.example.ui.MasarUiState
import com.example.ui.permissions.PermissionsHealthChecker
import com.example.ui.theme.LocalMasarSemantics

@Composable
fun SettingsScreen(
    state: MasarUiState,
    onRefreshPermissions: () -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onTestShizuku: () -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onSelectQuickTileFlow: (String?) -> Unit,
    onSaveVariable: (String, String, VariableType) -> Unit,
    onDeleteVariable: (String) -> Unit,
    onExportBackup: (Uri) -> Unit,
    onImportBackup: (Uri, RestoreMode) -> Unit,
    onImportFromClipboard: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Automatically refresh permission health every time user returns from Android System Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var showAddVariableDialog by remember { mutableStateOf(false) }
    var editingVariable by remember { mutableStateOf<MasarVariable?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) onExportBackup(uri)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingImportUri = uri
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshPermissions()
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onRefreshPermissions()
    }

    val health = state.permissionsHealth

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "settings_title") {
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
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text("الإعدادات والصلاحيات", style = MaterialTheme.typography.headlineSmall)
                    }
                    IconButton(onClick = onRefreshPermissions) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "تحديث حالة الصلاحيات")
                    }
                }
            }

            // 1. Permissions Health Hub
            item(key = "permissions_hub") {
                SettingsSectionCard(
                    icon = Icons.Rounded.Security,
                    title = "مركز صحة الصلاحيات (${health.readyCoreCount}/${health.totalCount})",
                    subtitle = "تحقق فوري من جميع الأذونات مع فتح مباشر لصفحة الإعدادات المطلوبة."
                ) {
                    PermissionRowItem(
                        title = "خدمة إمكانية الوصول (Accessibility)",
                        subtitle = "لرصد التطبيقات، أزرار الصوت، النقر التلقائي، ولقطة الشاشة",
                        granted = health.accessibilityEnabled,
                        actionLabel = "تفعيل",
                        onAction = { PermissionsHealthChecker.openAccessibilitySettings(context) }
                    )
                    PermissionRowItem(
                        title = "قراءة الإشعارات (Notification Listener)",
                        subtitle = "لمحفّز وصول الإشعارات وتصفية الكلمات المفتاحية",
                        granted = health.notificationListenerEnabled,
                        actionLabel = "تفعيل",
                        onAction = { PermissionsHealthChecker.openNotificationListenerSettings(context) }
                    )
                    PermissionRowItem(
                        title = "الوصول إلى عدم الإزعاج (DND)",
                        subtitle = "لتفعيل/إيقاف وضع عدم الإزعاج والوضع الصامت",
                        granted = health.dndAccessGranted,
                        actionLabel = "منح",
                        onAction = { PermissionsHealthChecker.openDndAccessSettings(context) }
                    )
                    PermissionRowItem(
                        title = "استثناء تحسين البطارية",
                        subtitle = "يضمن استمرارية عمل المهام في الخلفية دون إيقاف النظام لها",
                        granted = health.batteryOptimizationIgnored,
                        actionLabel = "استثناء",
                        onAction = { PermissionsHealthChecker.openBatteryOptimizationSettings(context) }
                    )
                    PermissionRowItem(
                        title = "الموقع الدقيق (أثناء الاستخدام)",
                        subtitle = "لمحفّز الدخول/الخروج من موقع واسم شبكة Wi-Fi وزر «استخدام موقعي الحالي»",
                        granted = health.fineLocationGranted,
                        actionLabel = if (health.fineLocationGranted) "الإعدادات" else "منح",
                        onAction = {
                            if (!health.fineLocationGranted) {
                                locationPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            } else {
                                PermissionsHealthChecker.openAppDetailsSettings(context)
                            }
                        }
                    )
                    PermissionRowItem(
                        title = "الموقع في الخلفية «طوال الوقت»",
                        subtitle = when {
                            health.backgroundLocationGranted -> "السياج الجغرافي جاهز للعمل والتطبيق مغلق"
                            !health.fineLocationGranted -> "امنح الموقع الدقيق أولاً ثم اختر «السماح طوال الوقت»"
                            else -> "ضروري للسياج الجغرافي: افتح الأذونات ← الموقع ← «السماح طوال الوقت»"
                        },
                        granted = health.backgroundLocationGranted,
                        actionLabel = "السماح طوال الوقت",
                        onAction = {
                            if (!health.fineLocationGranted) {
                                locationPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
                                locationPermissionLauncher.launch(
                                    arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                                )
                            } else {
                                // Android 11+: the system only allows granting this from the app's settings page.
                                PermissionsHealthChecker.openAppDetailsSettings(context)
                            }
                        }
                    )
                    PermissionRowItem(
                        title = "العرض فوق التطبيقات الأخرى (اختياري)",
                        subtitle = "يسمح لـ«مسار» بفتح التطبيقات مباشرة من الخلفية. بدونه يُرسَل لك إشعار تضغط عليه لفتح التطبيق.",
                        granted = health.overlayGranted,
                        actionLabel = "تفعيل",
                        onAction = { PermissionsHealthChecker.openOverlaySettings(context) }
                    )
                    PermissionRowItem(
                        title = "المنبّهات الدقيقة (Exact Alarms)",
                        subtitle = "لتشغيل المهام المجدولة في الوقت المحدد بالثانية",
                        granted = health.exactAlarmGranted,
                        actionLabel = "ضبط",
                        onAction = { PermissionsHealthChecker.openExactAlarmSettings(context) }
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        PermissionRowItem(
                            title = "إشعارات التطبيق",
                            subtitle = "لعرض إشعار المحرك الخفيف في شريط الحالة",
                            granted = health.postNotificationsGranted,
                            actionLabel = "سماح",
                            onAction = {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        )
                    }
                }
            }

            // 2. Shizuku Non-Root Control Card
            item(key = "shizuku_hub") {
                SettingsSectionCard(
                    icon = Icons.Rounded.Terminal,
                    title = "التحكم العميق عبر Shizuku (بدون روت)",
                    subtitle = "الحالة الحالية: ${state.shizukuStatus.arabicLabel}"
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (state.shizukuStatus == ShizukuStatus.PERMISSION_REQUIRED) {
                            Button(
                                onClick = onRequestShizukuPermission,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("request_shizuku_button")
                            ) {
                                Text("منح إذن Shizuku")
                            }
                        } else {
                            OutlinedButton(
                                onClick = { PermissionsHealthChecker.openShizukuApp(context) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("فتح Shizuku")
                            }
                        }

                        FilledTonalButton(
                            onClick = onTestShizuku,
                            enabled = !state.isTestingShizuku,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("test_shizuku_button")
                        ) {
                            if (state.isTestingShizuku) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text("اختبار الاتصال")
                        }
                    }
                }
            }

            // 3. Appearance & Material You
            item(key = "appearance") {
                SettingsSectionCard(
                    icon = Icons.Rounded.Palette,
                    title = "المظهر والألوان (Material You)",
                    subtitle = "اختر الوضع اللوني المفضل والألوان الديناميكية."
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.preferences.themeMode == mode,
                                onClick = { onThemeModeChange(mode) },
                                label = { Text(mode.arabicLabel) },
                                modifier = Modifier.testTag("theme_mode_${mode.name.lowercase()}")
                            )
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("الألوان الديناميكية (Dynamic Color)", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "تستمد الألوان تلقائياً من خلفية جهازك",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = state.preferences.useDynamicColor,
                                onCheckedChange = onDynamicColorChange,
                                modifier = Modifier.testTag("dynamic_color_switch")
                            )
                        }
                    }
                }
            }

            // 4. Persistent Variables Manager
            item(key = "variables_manager") {
                SettingsSectionCard(
                    icon = Icons.Rounded.DataObject,
                    title = "المتغيرات الدائمة (${state.variables.size})",
                    subtitle = "استخدمها داخل الإجراءات والشروط بالصيغة {اسم_المتغير} مثل {battery_level} أو {notif_text}."
                ) {
                    if (state.variables.isEmpty()) {
                        Text(
                            text = "لا توجد متغيرات مخصصة محفوظة بعد.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        state.variables.forEach { variable ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { editingVariable = variable }
                                    .testTag("variable_row_${variable.name}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "{${variable.name}} (${variable.type.arabicLabel})",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = variable.value,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteVariable(variable.name) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Delete,
                                        contentDescription = "حذف المتغير",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { showAddVariableDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_variable_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("إضافة أو تعديل متغير")
                    }
                }
            }

            // 5. JSON Backup & Restore (SAF)
            item(key = "json_backup") {
                SettingsSectionCard(
                    icon = Icons.Rounded.Upload,
                    title = "النسخ الاحتياطي والاستعادة (JSON)",
                    subtitle = "خصوصية كاملة: صدّر مهامك ومتغيراتك محلياً في ملف JSON واستعدها في أي وقت."
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { exportLauncher.launch("masar_backup.json") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("export_json_button")
                        ) {
                            Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("تصدير JSON")
                        }
                        FilledTonalButton(
                            onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("import_json_button")
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("استيراد JSON")
                        }
                    }
                    OutlinedButton(
                        onClick = onImportFromClipboard,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("import_clipboard_json_button")
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("لصق واستيراد JSON من الحافظة")
                    }
                }
            }

            // 6. Quick Settings Tile & Home Widget Guide
            item(key = "widgets_tiles") {
                SettingsSectionCard(
                    icon = Icons.Rounded.Widgets,
                    title = "البلاطة السريعة وويدجت الشاشة الرئيسية",
                    subtitle = "اختر المهمة المرتبطة ببلاطة الإعدادات السريعة، أو أضف ويدجت «مسار» للشاشة الرئيسية لتشغيل مهامك المفضلة بنقرة واحدة."
                ) {
                    if (state.flows.isNotEmpty()) {
                        Text(
                            text = "مهمة البلاطة السريعة:",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.flows.forEach { flow ->
                                val selected = state.preferences.quickTileFlowId == flow.id
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        onSelectQuickTileFlow(if (selected) null else flow.id)
                                    },
                                    label = { Text(flow.name) }
                                )
                            }
                        }
                    }
                    Text(
                        text = "• لإضافة البلاطة: اسحب لوحة الإعدادات السريعة للأسفل ← تعديل (القلم) ← اسحب بلاطة «مهمة مسار» للأعلى.\n• لإضافة الويدجت: اضغط مطوّلاً على الشاشة الرئيسية ← التطبيقات المصغّرة (Widgets) ← مسار.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    pendingImportUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImportUri = null },
            title = { Text("استيراد النسخة الاحتياطية") },
            text = { Text("اختر طريقة الاستيراد: دمج المهام مع الحالية، أو استبدال جميع المهام والمتغيرات بالكامل.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onImportBackup(uri, RestoreMode.MERGE)
                        pendingImportUri = null
                    }
                ) {
                    Text("دمج مع الحالية")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        onImportBackup(uri, RestoreMode.REPLACE_ALL)
                        pendingImportUri = null
                    }
                ) {
                    Text("استبدال الكل", color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }

    if (showAddVariableDialog) {
        AddVariableDialog(
            initial = null,
            onDismiss = { showAddVariableDialog = false },
            onSave = { name, value, type ->
                onSaveVariable(name, value, type)
                showAddVariableDialog = false
            }
        )
    }

    editingVariable?.let { variable ->
        AddVariableDialog(
            initial = variable,
            onDismiss = { editingVariable = null },
            onSave = { name, value, type ->
                onSaveVariable(name, value, type)
                editingVariable = null
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            content()
        }
    }
}

@Composable
private fun PermissionRowItem(
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    val semantics = LocalMasarSemantics.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
            contentDescription = if (granted) "ممنوحة" else "غير ممنوحة",
            tint = if (granted) semantics.actionAccent else semantics.conditionAccent,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        FilledTonalButton(
            onClick = onAction,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(if (granted) "جاهز" else actionLabel, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun AddVariableDialog(
    initial: MasarVariable?,
    onDismiss: () -> Unit,
    onSave: (String, String, VariableType) -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var value by remember(initial) { mutableStateOf(initial?.value.orEmpty()) }
    var type by remember(initial) { mutableStateOf(initial?.type ?: VariableType.STRING) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "متغير دائم جديد" else "تعديل المتغير") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("اسم المتغير (حروف عربية أو إنجليزية وأرقام و _ بدون مسافات)") },
                    singleLine = true,
                    readOnly = initial != null,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("القيمة") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    VariableType.entries.forEach { t ->
                        FilterChip(
                            selected = type == t,
                            onClick = { type = t },
                            label = { Text(t.arabicLabel) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, value, type) }) {
                Text("حفظ")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء")
            }
        }
    )
}
