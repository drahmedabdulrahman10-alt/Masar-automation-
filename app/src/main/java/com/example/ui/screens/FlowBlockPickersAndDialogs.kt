package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import com.example.domain.model.arabicSummary
import kotlin.reflect.KProperty
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.ArabicDays
import com.example.domain.model.AudioStreamType
import com.example.domain.model.BatteryTriggerMode
import com.example.domain.model.ComparisonOperator
import com.example.domain.model.Condition
import com.example.domain.model.FlowAction
import com.example.domain.model.HttpMethod
import com.example.domain.model.NetworkConditionType
import com.example.domain.model.RingerModeOption
import com.example.domain.model.ScreenStateOption
import com.example.domain.model.ShizukuToggleCommand
import com.example.domain.model.Trigger
import com.example.domain.model.UiInteractionMode
import com.example.domain.model.VariableOperation
import com.example.domain.model.VariableType
import com.example.domain.model.VolumeKeyDirection
import com.example.domain.model.VolumeKeyPressType
import kotlin.math.roundToInt

/** Maximum nesting of If/Else + Loop blocks the editor lets a user build (the engine itself allows 6). */
internal const val MAX_UI_BLOCK_DEPTH = 3

/** Lets editor bodies keep the `current = x.copy(...)` style while the state is hoisted to the caller. */
private class HoistedValue<T>(private val value: T, private val onChange: (T) -> Unit) {
    operator fun getValue(thisRef: Any?, property: KProperty<*>): T = value
    operator fun setValue(thisRef: Any?, property: KProperty<*>, newValue: T) = onChange(newValue)
}

// ---------------- TRIGGER PICKER & CONFIG ----------------

@Composable
fun TriggerTypePickerDialog(
    onDismiss: () -> Unit,
    onPicked: (Trigger) -> Unit
) {
    val options = listOf(
        "الوقت والجدول (AlarmManager)" to { Trigger.TimeSchedule(hour = 22, minute = 30) },
        "البطارية والشحن" to { Trigger.BatteryState(mode = BatteryTriggerMode.LEVEL_BELOW, thresholdPercent = 20) },
        "حالة الواي فاي (Wi-Fi)" to { Trigger.WifiState(connected = true, ssidFilter = null) },
        "الموقع والسياج الجغرافي (Geofence)" to { Trigger.Geofence(placeName = "المنزل") },
        "فتح أو إغلاق تطبيق (Accessibility)" to { Trigger.AppEvent(packageName = "com.google.android.youtube", appLabel = "YouTube") },
        "وصول إشعار (Notification Listener)" to { Trigger.NotificationReceived(textKeyword = "") },
        "أزرار الصوت (ضغطة مطوّلة/مزدوجة)" to { Trigger.VolumeButton() },
        "تشغيل يدوي (ويدجت / بلاطة سريعة)" to { Trigger.Manual() }
    )
    PickerListDialog(
        title = "اختر محفّزاً جديداً (عندما...)",
        items = options,
        onDismiss = onDismiss,
        onSelected = { onPicked(it()) }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TriggerConfigDialog(
    initial: Trigger,
    onDismiss: () -> Unit,
    onSave: (Trigger) -> Unit
) {
    var current by remember(initial) { mutableStateOf(initial) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إعداد المحفّز") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (val t = current) {
                    is Trigger.TimeSchedule -> {
                        var hourText by remember(t.id) { mutableStateOf(t.hour.toString()) }
                        var minText by remember(t.id) { mutableStateOf(t.minute.toString()) }
                        var days by remember(t.id) { mutableStateOf(t.daysOfWeek) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = hourText,
                                onValueChange = {
                                    hourText = it.filter(Char::isDigit).take(2)
                                    current = t.copy(hour = hourText.toIntOrNull()?.coerceIn(0, 23) ?: t.hour, daysOfWeek = days)
                                },
                                label = { Text("الساعة (0-23)") },
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = minText,
                                onValueChange = {
                                    minText = it.filter(Char::isDigit).take(2)
                                    current = t.copy(minute = minText.toIntOrNull()?.coerceIn(0, 59) ?: t.minute, daysOfWeek = days)
                                },
                                label = { Text("الدقيقة (0-59)") },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Text("أيام التكرار:", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ArabicDays.orderedDays.forEach { (isoDay, label) ->
                                val selected = isoDay in days
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        days = if (selected) days - isoDay else days + isoDay
                                        current = (current as Trigger.TimeSchedule).copy(daysOfWeek = days)
                                    },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }

                    is Trigger.BatteryState -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            BatteryTriggerMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = t.mode == mode,
                                    onClick = { current = t.copy(mode = mode) },
                                    label = { Text(mode.arabicLabel) }
                                )
                            }
                        }
                        if (t.mode == BatteryTriggerMode.LEVEL_BELOW || t.mode == BatteryTriggerMode.LEVEL_ABOVE) {
                            Text("نسبة البطارية: ${t.thresholdPercent}%", style = MaterialTheme.typography.labelLarge)
                            Slider(
                                value = t.thresholdPercent.toFloat(),
                                onValueChange = { current = t.copy(thresholdPercent = it.roundToInt()) },
                                valueRange = 5f..95f
                            )
                        }
                    }

                    is Trigger.WifiState -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(if (t.connected) "عند الاتصال بالواي فاي" else "عند فصل الواي فاي")
                            Switch(checked = t.connected, onCheckedChange = { current = t.copy(connected = it) })
                        }
                        OutlinedTextField(
                            value = t.ssidFilter.orEmpty(),
                            onValueChange = { current = t.copy(ssidFilter = it.ifBlank { null }) },
                            label = { Text("اسم الشبكة SSID (اختياري لأي شبكة)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    is Trigger.Geofence -> {
                        var latText by remember(t.id) { mutableStateOf(t.latitude.toString()) }
                        var lngText by remember(t.id) { mutableStateOf(t.longitude.toString()) }
                        OutlinedTextField(
                            value = t.placeName,
                            onValueChange = { current = t.copy(placeName = it) },
                            label = { Text("اسم الموقع") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        CurrentLocationButton { lat, lng ->
                            latText = formatCoordinate(lat)
                            lngText = formatCoordinate(lng)
                            (current as? Trigger.Geofence)?.let { g -> current = g.copy(latitude = lat, longitude = lng) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val ltrStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                            OutlinedTextField(
                                value = latText,
                                onValueChange = {
                                    latText = it
                                    it.toDoubleOrNull()?.let { v -> current = t.copy(latitude = v) }
                                },
                                label = { Text("خط العرض Lat") },
                                textStyle = ltrStyle,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = lngText,
                                onValueChange = {
                                    lngText = it
                                    it.toDoubleOrNull()?.let { v -> current = t.copy(longitude = v) }
                                },
                                label = { Text("خط الطول Lng") },
                                textStyle = ltrStyle,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Text("نصف القطر: ${t.radiusMeters.toInt()} متر")
                        Slider(
                            value = t.radiusMeters,
                            onValueChange = { current = t.copy(radiusMeters = it) },
                            valueRange = 50f..2000f
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = t.triggerOnEnter,
                                onClick = { current = t.copy(triggerOnEnter = !t.triggerOnEnter) },
                                label = { Text("عند الدخول") }
                            )
                            FilterChip(
                                selected = t.triggerOnExit,
                                onClick = { current = t.copy(triggerOnExit = !t.triggerOnExit) },
                                label = { Text("عند المغادرة") }
                            )
                        }
                    }

                    is Trigger.AppEvent -> {
                        AppPickerField(
                            packageName = t.packageName,
                            appLabel = t.appLabel,
                            fieldLabel = "اسم الحزمة (مثال: com.whatsapp)",
                            onChange = { pkg, label -> current = t.copy(packageName = pkg, appLabel = label) }
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = t.onLaunch,
                                onClick = { current = t.copy(onLaunch = true) },
                                label = { Text("عند الفتح") }
                            )
                            FilterChip(
                                selected = !t.onLaunch,
                                onClick = { current = t.copy(onLaunch = false) },
                                label = { Text("عند الإغلاق") }
                            )
                        }
                    }

                    is Trigger.NotificationReceived -> {
                        AppPickerField(
                            packageName = t.packageNameFilter.orEmpty(),
                            appLabel = t.appLabel,
                            fieldLabel = "حزمة التطبيق (اختياري — فارغ = أي تطبيق)",
                            onChange = { pkg, label ->
                                current = t.copy(packageNameFilter = pkg.ifBlank { null }, appLabel = label)
                            }
                        )
                        OutlinedTextField(
                            value = t.titleKeyword.orEmpty(),
                            onValueChange = { current = t.copy(titleKeyword = it.ifBlank { null }) },
                            label = { Text("كلمة في عنوان الإشعار (اختياري)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = t.textKeyword.orEmpty(),
                            onValueChange = { current = t.copy(textKeyword = it.ifBlank { null }) },
                            label = { Text("كلمة في نص الإشعار (اختياري)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    is Trigger.VolumeButton -> {
                        Text("الزر:", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VolumeKeyDirection.entries.forEach { dir ->
                                FilterChip(
                                    selected = t.direction == dir,
                                    onClick = { current = t.copy(direction = dir) },
                                    label = { Text(dir.arabicLabel) }
                                )
                            }
                        }
                        Text("نوع الضغطة:", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VolumeKeyPressType.entries.forEach { pt ->
                                FilterChip(
                                    selected = t.pressType == pt,
                                    onClick = { current = t.copy(pressType = pt) },
                                    label = { Text(pt.arabicLabel) }
                                )
                            }
                        }
                    }

                    is Trigger.Manual -> {
                        Text("تُشغّل هذه المهمة يدوياً من زر «تجربة»، أو من البلاطة السريعة، أو من ويدجت الشاشة الرئيسية.")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(current) }) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

// ---------------- CONDITION PICKER & CONFIG ----------------

@Composable
fun ConditionTypePickerDialog(
    onDismiss: () -> Unit,
    onPicked: (Condition) -> Unit
) {
    val options = listOf(
        "نطاق زمني وأيام الأسبوع" to { Condition.TimeRange() },
        "حالة البطارية والشحن" to { Condition.BatteryCheck() },
        "الشبكة أو البلوتوث" to { Condition.NetworkBluetooth() },
        "حالة الشاشة (مضيئة/مقفلة)" to { Condition.ScreenState() },
        "مقارنة متغير (Variable Check)" to { Condition.VariableCheck() }
    )
    PickerListDialog(
        title = "اختر شرطاً جديداً (بشرط...)",
        items = options,
        onDismiss = onDismiss,
        onSelected = { onPicked(it()) }
    )
}

@Composable
fun ConditionConfigDialog(
    initial: Condition,
    onDismiss: () -> Unit,
    onSave: (Condition) -> Unit
) {
    var current by remember(initial) { mutableStateOf(initial) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إعداد الشرط") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ConditionEditorBody(value = current, onChange = { current = it })
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(current) }) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

/** Type chooser + fields for any [Condition]; reused by the condition dialog and the If/Else block editor. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ConditionEditorBody(value: Condition, onChange: (Condition) -> Unit) {
    var current by HoistedValue(value, onChange)
                when (val c = current) {
                    is Condition.TimeRange -> {
                        var startH by remember(c.id) { mutableStateOf(c.startHour.toString()) }
                        var startM by remember(c.id) { mutableStateOf(c.startMinute.toString()) }
                        var endH by remember(c.id) { mutableStateOf(c.endHour.toString()) }
                        var endM by remember(c.id) { mutableStateOf(c.endMinute.toString()) }
                        Text("من:", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = startH,
                                onValueChange = {
                                    startH = it.filter(Char::isDigit).take(2)
                                    current = c.copy(startHour = startH.toIntOrNull()?.coerceIn(0, 23) ?: c.startHour)
                                },
                                label = { Text("الساعة (0-23)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = startM,
                                onValueChange = {
                                    startM = it.filter(Char::isDigit).take(2)
                                    current = c.copy(startMinute = startM.toIntOrNull()?.coerceIn(0, 59) ?: c.startMinute)
                                },
                                label = { Text("الدقيقة (0-59)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Text("إلى:", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = endH,
                                onValueChange = {
                                    endH = it.filter(Char::isDigit).take(2)
                                    current = c.copy(endHour = endH.toIntOrNull()?.coerceIn(0, 23) ?: c.endHour)
                                },
                                label = { Text("الساعة (0-23)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = endM,
                                onValueChange = {
                                    endM = it.filter(Char::isDigit).take(2)
                                    current = c.copy(endMinute = endM.toIntOrNull()?.coerceIn(0, 59) ?: c.endMinute)
                                },
                                label = { Text("الدقيقة (0-59)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Text(
                            "النطاق: %02d:%02d ← %02d:%02d".format(c.startHour, c.startMinute, c.endHour, c.endMinute) +
                                if ((c.startHour * 60 + c.startMinute) > (c.endHour * 60 + c.endMinute)) " (يمتد لما بعد منتصف الليل)" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ArabicDays.orderedDays.forEach { (isoDay, label) ->
                                val selected = isoDay in c.daysOfWeek
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        val next = if (selected) c.daysOfWeek - isoDay else c.daysOfWeek + isoDay
                                        current = c.copy(daysOfWeek = next)
                                    },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }

                    is Condition.BatteryCheck -> {
                        Text("حالة الشحن:", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = c.requireCharging == null, onClick = { current = c.copy(requireCharging = null) }, label = { Text("لا يهم") })
                            FilterChip(selected = c.requireCharging == true, onClick = { current = c.copy(requireCharging = true) }, label = { Text("قيد الشحن") })
                            FilterChip(selected = c.requireCharging == false, onClick = { current = c.copy(requireCharging = false) }, label = { Text("على البطارية") })
                        }
                        val levelEnabled = c.levelOperator != null && c.thresholdPercent != null
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("فحص مستوى البطارية (%)")
                            Switch(
                                checked = levelEnabled,
                                onCheckedChange = { on ->
                                    current = if (on) {
                                        c.copy(
                                            levelOperator = c.levelOperator ?: ComparisonOperator.LESS_OR_EQUAL,
                                            thresholdPercent = c.thresholdPercent ?: 30
                                        )
                                    } else {
                                        c.copy(levelOperator = null, thresholdPercent = null)
                                    }
                                }
                            )
                        }
                        if (levelEnabled) {
                            Text("معامل المقارنة:", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ComparisonOperator.entries
                                    .filter { it != ComparisonOperator.CONTAINS && it != ComparisonOperator.MATCHES_REGEX }
                                    .forEach { op ->
                                        FilterChip(
                                            selected = c.levelOperator == op,
                                            onClick = { current = c.copy(levelOperator = op) },
                                            label = { Text("${op.symbol} ${op.arabicLabel}") }
                                        )
                                    }
                            }
                            val pct = c.thresholdPercent
                            Text("البطارية ${c.levelOperator.symbol} $pct%")
                            Slider(
                                value = pct.toFloat(),
                                onValueChange = { current = c.copy(thresholdPercent = it.roundToInt()) },
                                valueRange = 1f..100f
                            )
                        } else if (c.requireCharging == null) {
                            Text(
                                "تنبيه: لا يوجد فحص للشحن ولا للمستوى، فسيتحقق هذا الشرط دائماً.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    is Condition.NetworkBluetooth -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            NetworkConditionType.entries.forEach { type ->
                                FilterChip(
                                    selected = c.type == type,
                                    onClick = { current = c.copy(type = type) },
                                    label = { Text(type.arabicLabel) }
                                )
                            }
                        }
                        if (c.type == NetworkConditionType.WIFI_CONNECTED) {
                            OutlinedTextField(
                                value = c.expectedSsid.orEmpty(),
                                onValueChange = { current = c.copy(expectedSsid = it.ifBlank { null }) },
                                label = { Text("اسم الشبكة SSID (اختياري)") },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    is Condition.ScreenState -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ScreenStateOption.entries.forEach { opt ->
                                FilterChip(
                                    selected = c.state == opt,
                                    onClick = { current = c.copy(state = opt) },
                                    label = { Text(opt.arabicLabel) }
                                )
                            }
                        }
                    }

                    is Condition.VariableCheck -> {
                        OutlinedTextField(
                            value = c.variableName,
                            onValueChange = { current = c.copy(variableName = it.trim()) },
                            label = { Text("اسم المتغير (مثل battery_level)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ComparisonOperator.entries.forEach { op ->
                                FilterChip(
                                    selected = c.operator == op,
                                    onClick = { current = c.copy(operator = op) },
                                    label = { Text("${op.symbol} ${op.arabicLabel}") }
                                )
                            }
                        }
                        val isRegex = c.operator == ComparisonOperator.MATCHES_REGEX
                        OutlinedTextField(
                            value = c.expectedValue,
                            onValueChange = { current = c.copy(expectedValue = it) },
                            label = {
                                Text(
                                    if (isRegex) {
                                        "نمط Regex (مثال: \\b\\d{4,6}\\b)"
                                    } else {
                                        "القيمة المتوقعة"
                                    }
                                )
                            },
                            textStyle = if (isRegex) {
                                LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                            } else {
                                LocalTextStyle.current
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
}

// ---------------- ACTION PICKER & CONFIG ----------------

@Composable
fun ActionTypePickerDialog(
    onDismiss: () -> Unit,
    onPicked: (FlowAction) -> Unit,
    allowNestedBlocks: Boolean = true
) {
    val options: List<Pair<String, () -> FlowAction>> = listOf(
        "ضبط الصوت ووضع الرنين" to { FlowAction.SetVolumeOrRinger() },
        "وضع عدم الإزعاج (DND)" to { FlowAction.SetDoNotDisturb() },
        "إبقاء الشاشة مضيئة (WakeLock)" to { FlowAction.KeepScreenOn() },
        "نطق نص صوتياً (TTS)" to { FlowAction.SpeakText() },
        "إرسال إشعار مخصص" to { FlowAction.SendNotification() },
        "فتح تطبيق أو رابط (Deep Link)" to { FlowAction.LaunchAppOrUrl() },
        "نقر تلقائي وتفاعل مع الواجهة" to { FlowAction.UiInteraction() },
        "التقاط لقطة شاشة" to { FlowAction.TakeScreenshot() },
        "التحكم بالحافظة (نسخ / مسح)" to { FlowAction.ClipboardControl() },
        "طلب HTTP / Webhook" to { FlowAction.HttpRequest() },
        "الكتابة في ملف محلي" to { FlowAction.WriteLocalFile() },
        "أوامر النظام العميقة (Shizuku)" to { FlowAction.ShizukuSystemToggle() },
        "انتظار / تأخير زمني (Delay)" to { FlowAction.WaitDelay() },
        "تعيين متغير (Variable)" to { FlowAction.SetVariable() }
    ) + if (allowNestedBlocks) listOf(
        "تفرّع شرطي (If / Else)" to {
            FlowAction.IfElseBlock(
                condition = Condition.BatteryCheck(thresholdPercent = 25),
                thenActions = emptyList(),
                elseActions = emptyList()
            )
        },
        "حلقة تكرار (Loop)" to {
            FlowAction.LoopBlock(
                repeatCount = 2,
                actions = emptyList()
            )
        }
    ) else emptyList()
    PickerListDialog(
        title = "اختر إجراءً جديداً (نفّذ...)",
        items = options,
        onDismiss = onDismiss,
        onSelected = { onPicked(it()) }
    )
}

@Composable
fun ActionConfigDialog(
    initial: FlowAction,
    onDismiss: () -> Unit,
    onSave: (FlowAction) -> Unit,
    depth: Int = 0
) {
    var current by remember(initial) { mutableStateOf(initial) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إعداد الإجراء") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ActionEditorBody(value = current, depth = depth, onChange = { current = it })
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(current) }) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

/** Fields for any [FlowAction]; If/Else and Loop embed full nested action-list editors (see [ActionListEditor]). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActionEditorBody(value: FlowAction, depth: Int, onChange: (FlowAction) -> Unit) {
    var current by HoistedValue(value, onChange)
                when (val a = current) {
                    is FlowAction.SetVolumeOrRinger -> {
                        Text("قناة الصوت:", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AudioStreamType.entries.forEach { st ->
                                FilterChip(
                                    selected = a.streamType == st,
                                    onClick = { current = a.copy(streamType = st) },
                                    label = { Text(st.arabicLabel) }
                                )
                            }
                        }
                        val vol = a.volumePercent ?: 50
                        Text("مستوى الصوت: $vol%")
                        Slider(
                            value = vol.toFloat(),
                            onValueChange = { current = a.copy(volumePercent = it.roundToInt()) },
                            valueRange = 0f..100f
                        )
                        Text("وضع الرنين (اختياري):", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = a.ringerMode == null, onClick = { current = a.copy(ringerMode = null) }, label = { Text("بدون تغيير") })
                            RingerModeOption.entries.forEach { rm ->
                                FilterChip(
                                    selected = a.ringerMode == rm,
                                    onClick = { current = a.copy(ringerMode = rm) },
                                    label = { Text(rm.arabicLabel) }
                                )
                            }
                        }
                    }

                    is FlowAction.SetDoNotDisturb -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("تفعيل عدم الإزعاج")
                            Switch(checked = a.enabled, onCheckedChange = { current = a.copy(enabled = it) })
                        }
                        if (a.enabled) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("السماح بالمنبهات فقط")
                                Switch(checked = a.allowAlarmsOnly, onCheckedChange = { current = a.copy(allowAlarmsOnly = it) })
                            }
                        }
                    }

                    is FlowAction.KeepScreenOn -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("إلغاء قفل الشاشة مبكراً")
                            Switch(checked = a.releaseEarly, onCheckedChange = { current = a.copy(releaseEarly = it) })
                        }
                        if (!a.releaseEarly) {
                            Text("المدة: ${a.durationSeconds} ثانية")
                            Slider(
                                value = a.durationSeconds.toFloat(),
                                onValueChange = { current = a.copy(durationSeconds = it.roundToInt()) },
                                valueRange = 10f..900f
                            )
                        }
                    }

                    is FlowAction.SpeakText -> {
                        OutlinedTextField(
                            value = a.text,
                            onValueChange = { current = a.copy(text = it) },
                            label = { Text("النص (يدعم المتغيرات)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        QuickVariableChipsRow { token -> current = a.copy(text = a.text + token) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = a.languageTag == "ar", onClick = { current = a.copy(languageTag = "ar") }, label = { Text("العربية") })
                            FilterChip(selected = a.languageTag == "en", onClick = { current = a.copy(languageTag = "en") }, label = { Text("English") })
                        }
                        Text(
                            "سرعة النطق: ${String.format(java.util.Locale.US, "%.1f", a.speechRate)}x",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Slider(
                            value = a.speechRate.coerceIn(0.5f, 2.0f),
                            onValueChange = { current = a.copy(speechRate = (it * 10f).roundToInt() / 10f) },
                            valueRange = 0.5f..2.0f,
                            steps = 14
                        )
                    }

                    is FlowAction.LaunchAppOrUrl -> {
                        val ltrStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                        AppPickerField(
                            packageName = a.packageName.orEmpty(),
                            appLabel = a.appLabel,
                            fieldLabel = "حزمة التطبيق (مثال: com.google.android.apps.maps)",
                            onChange = { pkg, label -> current = a.copy(packageName = pkg.ifBlank { null }, appLabel = label) }
                        )
                        OutlinedTextField(
                            value = a.urlOrDeepLink.orEmpty(),
                            onValueChange = { current = a.copy(urlOrDeepLink = it.ifBlank { null }) },
                            label = { Text("أو رابط URL / Deep Link") },
                            textStyle = ltrStyle,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    is FlowAction.UiInteraction -> {
                        val ltrStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            UiInteractionMode.entries.forEach { m ->
                                FilterChip(selected = a.mode == m, onClick = { current = a.copy(mode = m) }, label = { Text(m.arabicLabel) })
                            }
                        }
                        when (a.mode) {
                            UiInteractionMode.TAP_COORDINATES -> {
                                var xText by remember(a.id) { mutableStateOf(a.x.toInt().toString()) }
                                var yText by remember(a.id) { mutableStateOf(a.y.toInt().toString()) }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = xText,
                                        onValueChange = {
                                            xText = it.filter(Char::isDigit)
                                            xText.toFloatOrNull()?.let { v -> current = a.copy(x = v) }
                                        },
                                        label = { Text("X") },
                                        textStyle = ltrStyle,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = yText,
                                        onValueChange = {
                                            yText = it.filter(Char::isDigit)
                                            yText.toFloatOrNull()?.let { v -> current = a.copy(y = v) }
                                        },
                                        label = { Text("Y") },
                                        textStyle = ltrStyle,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            UiInteractionMode.CLICK_BY_TEXT -> {
                                OutlinedTextField(
                                    value = a.targetText.orEmpty(),
                                    onValueChange = { current = a.copy(targetText = it) },
                                    label = { Text("النص الظاهر على الزر") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            UiInteractionMode.CLICK_BY_VIEW_ID -> {
                                OutlinedTextField(
                                    value = a.targetViewId.orEmpty(),
                                    onValueChange = { current = a.copy(targetViewId = it) },
                                    label = { Text("معرّف العنصر (pkg:id/name)") },
                                    textStyle = ltrStyle,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    is FlowAction.TakeScreenshot -> {
                        Text("سيقوم مسار بالتقاط لقطة شاشة للنظام فوراً باستخدام خدمة إمكانية الوصول (أندرويد 9 فأحدث).")
                    }

                    is FlowAction.ClipboardControl -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("مسح الحافظة بالكامل")
                            Switch(checked = a.clearClipboard, onCheckedChange = { current = a.copy(clearClipboard = it) })
                        }
                        if (!a.clearClipboard) {
                            OutlinedTextField(
                                value = a.text,
                                onValueChange = { current = a.copy(text = it) },
                                label = { Text("النص المراد نسخه (يدعم المتغيرات)") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            QuickVariableChipsRow { token -> current = a.copy(text = a.text + token) }
                        }
                    }

                    is FlowAction.HttpRequest -> {
                        val ltrStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            HttpMethod.entries.forEach { method ->
                                FilterChip(selected = a.method == method, onClick = { current = a.copy(method = method) }, label = { Text(method.value) })
                            }
                        }
                        OutlinedTextField(
                            value = a.url,
                            onValueChange = { current = a.copy(url = it.trim()) },
                            label = { Text("رابط الـ Webhook (https://... أو http:// للشبكة المحلية)") },
                            textStyle = ltrStyle,
                            modifier = Modifier.fillMaxWidth()
                        )
                        HeadersEditor(headers = a.headers, onChange = { current = a.copy(headers = it) })
                        if (a.method != HttpMethod.GET) {
                            OutlinedTextField(
                                value = a.jsonBody.orEmpty(),
                                onValueChange = { current = a.copy(jsonBody = it.ifBlank { null }) },
                                label = { Text("محتوى JSON (اختياري)") },
                                textStyle = ltrStyle,
                                modifier = Modifier.fillMaxWidth()
                            )
                            QuickVariableChipsRow { token ->
                                current = a.copy(jsonBody = a.jsonBody.orEmpty() + token)
                            }
                        }
                        OutlinedTextField(
                            value = a.responseVariableName.orEmpty(),
                            onValueChange = { current = a.copy(responseVariableName = it.ifBlank { null }) },
                            label = { Text("حفظ الاستجابة في متغير (اختياري)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (!a.responseVariableName.isNullOrBlank()) {
                            OutlinedTextField(
                                value = a.responseJsonPath.orEmpty(),
                                onValueChange = { current = a.copy(responseJsonPath = it.trim().ifBlank { null }) },
                                label = { Text("مسار حقل JSON للاستخراج (اختياري — مثال: data.price)") },
                                textStyle = ltrStyle,
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    is FlowAction.WriteLocalFile -> {
                        OutlinedTextField(
                            value = a.fileName,
                            onValueChange = { current = a.copy(fileName = it) },
                            label = { Text("اسم الملف (مثال: notes.txt)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = a.contentTemplate,
                            onValueChange = { current = a.copy(contentTemplate = it) },
                            label = { Text("المحتوى (يدعم {notif_text} و {date})") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        QuickVariableChipsRow { token ->
                            current = a.copy(contentTemplate = a.contentTemplate + token)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = a.append, onClick = { current = a.copy(append = true) }, label = { Text("إضافة للنهاية") })
                            FilterChip(selected = !a.append, onClick = { current = a.copy(append = false) }, label = { Text("استبدال الملف") })
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("إضافة التاريخ والوقت لكل سطر")
                            Switch(checked = a.includeTimestamp, onCheckedChange = { current = a.copy(includeTimestamp = it) })
                        }
                        SafFilePicker(
                            safFileUri = a.safFileUri,
                            suggestedName = a.fileName,
                            onChange = { current = a.copy(safFileUri = it) }
                        )
                    }

                    is FlowAction.ShizukuSystemToggle -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ShizukuToggleCommand.entries.forEach { cmd ->
                                FilterChip(
                                    selected = a.command == cmd,
                                    onClick = { current = a.copy(command = cmd) },
                                    label = { Text(cmd.arabicLabel) }
                                )
                            }
                        }
                        if (a.command == ShizukuToggleCommand.CUSTOM_SHELL) {
                            OutlinedTextField(
                                value = a.customShellCommand.orEmpty(),
                                onValueChange = { current = a.copy(customShellCommand = it) },
                                label = { Text("أمر Shell (مثال: settings put global ...)") },
                                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    is FlowAction.SendNotification -> {
                        OutlinedTextField(
                            value = a.title,
                            onValueChange = { current = a.copy(title = it) },
                            label = { Text("عنوان الإشعار (يدعم المتغيرات)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = a.message,
                            onValueChange = { current = a.copy(message = it) },
                            label = { Text("نص الإشعار (يدعم المتغيرات)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        QuickVariableChipsRow { token ->
                            current = a.copy(message = a.message + token)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("تنبيه عاجل عالي الأولوية")
                            Switch(checked = a.highPriority, onCheckedChange = { current = a.copy(highPriority = it) })
                        }
                    }

                    is FlowAction.WaitDelay -> {
                        var seconds by remember(a.id) { mutableFloatStateOf((a.delayMillis / 1000f).coerceIn(1f, 60f)) }
                        Text("مدة الانتظار: ${seconds.roundToInt()} ثانية")
                        Slider(
                            value = seconds,
                            onValueChange = {
                                seconds = it
                                current = a.copy(delayMillis = it.roundToInt() * 1000L)
                            },
                            valueRange = 1f..60f
                        )
                    }

                    is FlowAction.SetVariable -> {
                        OutlinedTextField(
                            value = a.name,
                            onValueChange = { current = a.copy(name = it.trim()) },
                            label = { Text("اسم المتغير") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("العملية:", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            VariableOperation.entries.forEach { op ->
                                FilterChip(
                                    selected = a.operation == op,
                                    onClick = {
                                        val isCounter = op == VariableOperation.INCREMENT || op == VariableOperation.DECREMENT
                                        current = a.copy(
                                            operation = op,
                                            valueTemplate = if (isCounter && a.valueTemplate.isBlank()) "1" else a.valueTemplate,
                                            type = if (isCounter) VariableType.INT else a.type
                                        )
                                    },
                                    label = { Text(op.arabicLabel) }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = a.valueTemplate,
                            onValueChange = { current = a.copy(valueTemplate = it) },
                            label = {
                                Text(
                                    when (a.operation) {
                                        VariableOperation.SET -> "القيمة"
                                        VariableOperation.INCREMENT -> "مقدار الزيادة (مثال: 1)"
                                        VariableOperation.DECREMENT -> "مقدار الإنقاص (مثال: 1)"
                                        VariableOperation.APPEND -> "النص المُلحق (يدعم المتغيرات)"
                                    }
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        QuickVariableChipsRow { token ->
                            current = a.copy(valueTemplate = a.valueTemplate + token)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            VariableType.entries.forEach { t ->
                                FilterChip(selected = a.type == t, onClick = { current = a.copy(type = t) }, label = { Text(t.arabicLabel) })
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("حفظ كمتغير دائم في قاعدة البيانات")
                            Switch(checked = a.persistent, onCheckedChange = { current = a.copy(persistent = it) })
                        }
                    }

                    is FlowAction.IfElseBlock -> {
                        Text(
                            text = "إذا تحقق الشرط تُنفَّذ إجراءات «نعم»، وإلا تُنفَّذ إجراءات «وإلا». يمكنك إضافة أي عدد من الإجراءات في كل فرع.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text("نوع الشرط:", style = MaterialTheme.typography.labelLarge)
                        ConditionTypeChips(
                            selected = a.condition,
                            onSelect = { current = a.copy(condition = it) }
                        )
                        ConditionEditorBody(
                            value = a.condition,
                            onChange = { current = a.copy(condition = it) }
                        )
                        HorizontalDivider()
                        Text("إذا تحقق الشرط (نعم):", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        ActionListEditor(
                            actions = a.thenActions,
                            level = depth + 1,
                            onChange = { current = a.copy(thenActions = it) }
                        )
                        Text("وإلا (لم يتحقق الشرط):", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        ActionListEditor(
                            actions = a.elseActions,
                            level = depth + 1,
                            onChange = { current = a.copy(elseActions = it) }
                        )
                    }

                    is FlowAction.LoopBlock -> {
                        Text("عدد مرات التكرار: ${a.repeatCount} (يدعم المتغير {loop_index})")
                        Slider(
                            value = a.repeatCount.coerceIn(1, 20).toFloat(),
                            onValueChange = { current = a.copy(repeatCount = it.roundToInt()) },
                            valueRange = 1f..20f
                        )
                        HorizontalDivider()
                        Text("الإجراءات المكرَّرة:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        ActionListEditor(
                            actions = a.actions,
                            level = depth + 1,
                            onChange = { current = a.copy(actions = it) }
                        )
                    }
                }
}

@Composable
private fun <T> PickerListDialog(
    title: String,
    items: List<Pair<String, T>>,
    onDismiss: () -> Unit,
    onSelected: (T) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items.forEach { (label, factory) ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelected(factory) }
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق") }
        }
    )
}

// ---------------- NESTED BLOCK EDITING (I1) ----------------

private val conditionTypeOptions: List<Pair<String, () -> Condition>> = listOf(
    "نطاق زمني" to { Condition.TimeRange() },
    "البطارية" to { Condition.BatteryCheck() },
    "الشبكة/البلوتوث" to { Condition.NetworkBluetooth() },
    "حالة الشاشة" to { Condition.ScreenState() },
    "مقارنة متغير" to { Condition.VariableCheck() }
)

private fun Condition.sameTypeAs(other: Condition): Boolean = this::class == other::class

/** Chips that switch an If/Else block to ANY condition type (not just a variable check). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConditionTypeChips(selected: Condition, onSelect: (Condition) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        conditionTypeOptions.forEach { (label, factory) ->
            val sample = remember { factory() }
            FilterChip(
                selected = sample.sameTypeAs(selected),
                onClick = { if (!sample.sameTypeAs(selected)) onSelect(factory()) },
                label = { Text(label) }
            )
        }
    }
}

/**
 * Editable list of sub-actions: add (type picker -> config dialog, committed only on "حفظ"), edit, delete, reorder.
 * [level] is the nesting level of the items; If/Else and Loop are offered only while `level < MAX_UI_BLOCK_DEPTH`.
 */
@Composable
internal fun ActionListEditor(
    actions: List<FlowAction>,
    level: Int,
    onChange: (List<FlowAction>) -> Unit
) {
    var showTypePicker by remember { mutableStateOf(false) }
    var pendingNew by remember { mutableStateOf<FlowAction?>(null) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (actions.isEmpty()) {
                Text(
                    "لا توجد إجراءات في هذا الفرع بعد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(4.dp)
                )
            }
            actions.forEachIndexed { index, action ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${index + 1}. ${action.arabicSummary()}",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { editingIndex = index }
                            .padding(horizontal = 6.dp, vertical = 8.dp)
                    )
                    IconButton(
                        onClick = {
                            onChange(actions.toMutableList().also { it.add(index - 1, it.removeAt(index)) })
                        },
                        enabled = index > 0,
                        modifier = Modifier.size(32.dp)
                    ) { Icon(Icons.Rounded.ArrowUpward, contentDescription = "نقل للأعلى", modifier = Modifier.size(18.dp)) }
                    IconButton(
                        onClick = {
                            onChange(actions.toMutableList().also { it.add(index + 1, it.removeAt(index)) })
                        },
                        enabled = index < actions.lastIndex,
                        modifier = Modifier.size(32.dp)
                    ) { Icon(Icons.Rounded.ArrowDownward, contentDescription = "نقل للأسفل", modifier = Modifier.size(18.dp)) }
                    IconButton(onClick = { editingIndex = index }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Edit, contentDescription = "تعديل الإجراء", modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = { onChange(actions.toMutableList().also { it.removeAt(index) }) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = "حذف الإجراء",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            TextButton(onClick = { showTypePicker = true }) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  إضافة إجراء")
            }
        }
    }

    if (showTypePicker) {
        ActionTypePickerDialog(
            allowNestedBlocks = level < MAX_UI_BLOCK_DEPTH,
            onDismiss = { showTypePicker = false },
            onPicked = {
                showTypePicker = false
                pendingNew = it
            }
        )
    }

    pendingNew?.let { fresh ->
        // The new action is only appended when the user presses "حفظ"; cancelling discards it.
        ActionConfigDialog(
            initial = fresh,
            depth = level,
            onDismiss = { pendingNew = null },
            onSave = { saved ->
                onChange(actions + saved)
                pendingNew = null
            }
        )
    }

    editingIndex?.let { index ->
        actions.getOrNull(index)?.let { existing ->
            ActionConfigDialog(
                initial = existing,
                depth = level,
                onDismiss = { editingIndex = null },
                onSave = { saved ->
                    onChange(actions.toMutableList().also { it[index] = saved })
                    editingIndex = null
                }
            )
        }
    }
}

/** Key/value editor for `HttpRequest.headers` (add, edit, delete). Blank keys are dropped when saving. */
@Composable
private fun HeadersEditor(headers: Map<String, String>, onChange: (Map<String, String>) -> Unit) {
    val rows = remember { mutableStateListOf<Pair<String, String>>().apply { addAll(headers.map { it.key to it.value }) } }
    fun push() = onChange(rows.filter { it.first.isNotBlank() }.associate { it.first.trim() to it.second })
    val ltr = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)

    Text("الترويسات (Headers) — اختياري", style = MaterialTheme.typography.labelLarge)
    rows.forEachIndexed { index, (key, value) ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = key,
                onValueChange = { rows[index] = it to rows[index].second; push() },
                label = { Text("الاسم") },
                placeholder = { Text("Authorization") },
                singleLine = true,
                textStyle = ltr,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = value,
                onValueChange = { rows[index] = rows[index].first to it; push() },
                label = { Text("القيمة") },
                placeholder = { Text("Bearer {token}") },
                singleLine = true,
                textStyle = ltr,
                modifier = Modifier.weight(1.2f)
            )
            IconButton(onClick = { rows.removeAt(index); push() }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Outlined.Delete, contentDescription = "حذف الترويسة", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
    TextButton(onClick = { rows.add("" to "") }) {
        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Text("  إضافة ترويسة")
    }
}

/** SAF (Storage Access Framework) target picker for WriteLocalFile: create a new file or pick an existing one. */
@Composable
private fun SafFilePicker(safFileUri: String?, suggestedName: String, onChange: (String?) -> Unit) {
    val context = LocalContext.current
    val persist: (Uri?) -> Unit = { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            onChange(uri.toString())
        }
    }
    val createLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain"), persist)
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), persist)

    val displayName = remember(safFileUri) {
        safFileUri?.let { raw ->
            val uri = Uri.parse(raw)
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: uri.lastPathSegment ?: raw
        }
    }

    Text(
        text = if (safFileUri == null) {
            "الموقع: مجلد «مسار» الخاص على الجهاز (masar_files)"
        } else {
            "الملف المختار: $displayName"
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    FlowRowSimple {
        OutlinedButton(onClick = { createLauncher.launch(suggestedName.ifBlank { "masar_notes.txt" }) }) {
            Text("ملف جديد…")
        }
        OutlinedButton(onClick = { openLauncher.launch(arrayOf("text/*", "application/json", "*/*")) }) {
            Text("اختيار ملف موجود…")
        }
        if (safFileUri != null) {
            TextButton(onClick = { onChange(null) }) { Text("استخدام الافتراضي") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowSimple(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) { content() }
}

private val quickVariableOptions = listOf(
    "+ عنوان الإشعار" to "{notif_title}",
    "+ نص الإشعار" to "{notif_text}",
    "+ البطارية" to "{battery_level}",
    "+ شبكة Wi-Fi" to "{wifi_ssid}",
    "+ التاريخ" to "{date}",
    "+ الوقت" to "{time}",
    "+ عداد التكرار" to "{loop_index}"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickVariableChipsRow(onInsert: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "إدراج متغير سريع:",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            quickVariableOptions.forEach { (label, token) ->
                FilterChip(
                    selected = false,
                    onClick = { onInsert(token) },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
    }
}
