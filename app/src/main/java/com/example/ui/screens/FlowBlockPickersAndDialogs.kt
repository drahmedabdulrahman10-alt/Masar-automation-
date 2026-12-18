package com.example.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.domain.model.VariableType
import com.example.domain.model.VolumeKeyDirection
import com.example.domain.model.VolumeKeyPressType
import kotlin.math.roundToInt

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
                        var hourText by remember { mutableStateOf(t.hour.toString()) }
                        var minText by remember { mutableStateOf(t.minute.toString()) }
                        var days by remember { mutableStateOf(t.daysOfWeek) }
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
                        var latText by remember { mutableStateOf(t.latitude.toString()) }
                        var lngText by remember { mutableStateOf(t.longitude.toString()) }
                        OutlinedTextField(
                            value = t.placeName,
                            onValueChange = { current = t.copy(placeName = it) },
                            label = { Text("اسم الموقع") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = latText,
                                onValueChange = {
                                    latText = it
                                    it.toDoubleOrNull()?.let { v -> current = t.copy(latitude = v) }
                                },
                                label = { Text("خط العرض Lat") },
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = lngText,
                                onValueChange = {
                                    lngText = it
                                    it.toDoubleOrNull()?.let { v -> current = t.copy(longitude = v) }
                                },
                                label = { Text("خط الطول Lng") },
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
                        OutlinedTextField(
                            value = t.appLabel,
                            onValueChange = { current = t.copy(appLabel = it) },
                            label = { Text("اسم التطبيق (للعرض)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = t.packageName,
                            onValueChange = { current = t.copy(packageName = it.trim()) },
                            label = { Text("اسم الحزمة (مثال: com.whatsapp)") },
                            modifier = Modifier.fillMaxWidth()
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
                        OutlinedTextField(
                            value = t.packageNameFilter.orEmpty(),
                            onValueChange = { current = t.copy(packageNameFilter = it.ifBlank { null }) },
                            label = { Text("حزمة التطبيق (اختياري)") },
                            modifier = Modifier.fillMaxWidth()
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

@OptIn(ExperimentalLayoutApi::class)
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
                when (val c = current) {
                    is Condition.TimeRange -> {
                        var startH by remember { mutableStateOf(c.startHour.toString()) }
                        var endH by remember { mutableStateOf(c.endHour.toString()) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = startH,
                                onValueChange = {
                                    startH = it.filter(Char::isDigit).take(2)
                                    current = c.copy(startHour = startH.toIntOrNull()?.coerceIn(0, 23) ?: c.startHour)
                                },
                                label = { Text("من الساعة (0-23)") },
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = endH,
                                onValueChange = {
                                    endH = it.filter(Char::isDigit).take(2)
                                    current = c.copy(endHour = endH.toIntOrNull()?.coerceIn(0, 23) ?: c.endHour)
                                },
                                label = { Text("إلى الساعة (0-23)") },
                                modifier = Modifier.weight(1f)
                            )
                        }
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
                        val pct = c.thresholdPercent ?: 30
                        Text("البطارية ${c.levelOperator?.symbol ?: "≤"} $pct%")
                        Slider(
                            value = pct.toFloat(),
                            onValueChange = { current = c.copy(thresholdPercent = it.roundToInt(), levelOperator = c.levelOperator ?: ComparisonOperator.LESS_OR_EQUAL) },
                            valueRange = 5f..100f
                        )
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
                        OutlinedTextField(
                            value = c.expectedValue,
                            onValueChange = { current = c.copy(expectedValue = it) },
                            label = { Text("القيمة المتوقعة") },
                            modifier = Modifier.fillMaxWidth()
                        )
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

// ---------------- ACTION PICKER & CONFIG ----------------

@Composable
fun ActionTypePickerDialog(
    onDismiss: () -> Unit,
    onPicked: (FlowAction) -> Unit
) {
    val options = listOf(
        "ضبط الصوت ووضع الرنين" to { FlowAction.SetVolumeOrRinger() },
        "وضع عدم الإزعاج (DND)" to { FlowAction.SetDoNotDisturb() },
        "إبقاء الشاشة مضيئة (WakeLock)" to { FlowAction.KeepScreenOn() },
        "نطق نص صوتياً (TTS)" to { FlowAction.SpeakText() },
        "فتح تطبيق أو رابط (Deep Link)" to { FlowAction.LaunchAppOrUrl() },
        "نقر تلقائي وتفاعل مع الواجهة" to { FlowAction.UiInteraction() },
        "التقاط لقطة شاشة" to { FlowAction.TakeScreenshot() },
        "التحكم بالحافظة (نسخ / مسح)" to { FlowAction.ClipboardControl() },
        "طلب HTTP / Webhook" to { FlowAction.HttpRequest() },
        "الكتابة في ملف محلي" to { FlowAction.WriteLocalFile() },
        "أوامر النظام العميقة (Shizuku)" to { FlowAction.ShizukuSystemToggle() },
        "انتظار / تأخير زمني (Delay)" to { FlowAction.WaitDelay() },
        "تعيين متغير (Variable)" to { FlowAction.SetVariable() },
        "تفرّع شرطي (If / Else)" to {
            FlowAction.IfElseBlock(
                condition = Condition.BatteryCheck(thresholdPercent = 25),
                thenActions = listOf(FlowAction.SpeakText(text = "البطارية منخفضة")),
                elseActions = emptyList()
            )
        },
        "حلقة تكرار (Loop)" to {
            FlowAction.LoopBlock(
                repeatCount = 2,
                actions = listOf(FlowAction.WaitDelay(delayMillis = 1000L))
            )
        }
    )
    PickerListDialog(
        title = "اختر إجراءً جديداً (نفّذ...)",
        items = options,
        onDismiss = onDismiss,
        onSelected = { onPicked(it()) }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActionConfigDialog(
    initial: FlowAction,
    onDismiss: () -> Unit,
    onSave: (FlowAction) -> Unit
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
                            label = { Text("النص (يدعم {battery_level} و {notif_text})") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = a.languageTag == "ar", onClick = { current = a.copy(languageTag = "ar") }, label = { Text("العربية") })
                            FilterChip(selected = a.languageTag == "en", onClick = { current = a.copy(languageTag = "en") }, label = { Text("English") })
                        }
                    }

                    is FlowAction.LaunchAppOrUrl -> {
                        OutlinedTextField(
                            value = a.packageName.orEmpty(),
                            onValueChange = { current = a.copy(packageName = it.ifBlank { null }) },
                            label = { Text("حزمة التطبيق (مثال: com.google.android.apps.maps)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = a.urlOrDeepLink.orEmpty(),
                            onValueChange = { current = a.copy(urlOrDeepLink = it.ifBlank { null }) },
                            label = { Text("أو رابط URL / Deep Link") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    is FlowAction.UiInteraction -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            UiInteractionMode.entries.forEach { m ->
                                FilterChip(selected = a.mode == m, onClick = { current = a.copy(mode = m) }, label = { Text(m.arabicLabel) })
                            }
                        }
                        when (a.mode) {
                            UiInteractionMode.TAP_COORDINATES -> {
                                var xText by remember { mutableStateOf(a.x.toInt().toString()) }
                                var yText by remember { mutableStateOf(a.y.toInt().toString()) }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = xText,
                                        onValueChange = {
                                            xText = it.filter(Char::isDigit)
                                            xText.toFloatOrNull()?.let { v -> current = a.copy(x = v) }
                                        },
                                        label = { Text("X") },
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = yText,
                                        onValueChange = {
                                            yText = it.filter(Char::isDigit)
                                            yText.toFloatOrNull()?.let { v -> current = a.copy(y = v) }
                                        },
                                        label = { Text("Y") },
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
                        }
                    }

                    is FlowAction.HttpRequest -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            HttpMethod.entries.forEach { method ->
                                FilterChip(selected = a.method == method, onClick = { current = a.copy(method = method) }, label = { Text(method.value) })
                            }
                        }
                        OutlinedTextField(
                            value = a.url,
                            onValueChange = { current = a.copy(url = it.trim()) },
                            label = { Text("رابط الـ Webhook (https://...)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (a.method != HttpMethod.GET) {
                            OutlinedTextField(
                                value = a.jsonBody.orEmpty(),
                                onValueChange = { current = a.copy(jsonBody = it.ifBlank { null }) },
                                label = { Text("محتوى JSON (اختياري)") },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        OutlinedTextField(
                            value = a.responseVariableName.orEmpty(),
                            onValueChange = { current = a.copy(responseVariableName = it.ifBlank { null }) },
                            label = { Text("حفظ الاستجابة في متغير (اختياري)") },
                            modifier = Modifier.fillMaxWidth()
                        )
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
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = a.append, onClick = { current = a.copy(append = true) }, label = { Text("إضافة للنهاية") })
                            FilterChip(selected = !a.append, onClick = { current = a.copy(append = false) }, label = { Text("استبدال الملف") })
                        }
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
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    is FlowAction.WaitDelay -> {
                        var seconds by remember { mutableFloatStateOf((a.delayMillis / 1000f).coerceIn(1f, 60f)) }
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
                        OutlinedTextField(
                            value = a.valueTemplate,
                            onValueChange = { current = a.copy(valueTemplate = it) },
                            label = { Text("القيمة") },
                            modifier = Modifier.fillMaxWidth()
                        )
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
                            text = "شرط التفرّع: يعمل الفرع الأول (نعم) عند تحقق الشرط، والفرع الثاني (وإلا) عند عدم تحققه.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = (a.condition as? Condition.VariableCheck)?.variableName ?: "battery_level",
                            onValueChange = { v ->
                                current = a.copy(
                                    condition = Condition.VariableCheck(
                                        variableName = v.trim(),
                                        operator = ComparisonOperator.LESS_OR_EQUAL,
                                        expectedValue = (a.condition as? Condition.VariableCheck)?.expectedValue ?: "25"
                                    )
                                )
                            },
                            label = { Text("متغير الفحص (مثل battery_level)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = (a.condition as? Condition.VariableCheck)?.expectedValue ?: "25",
                            onValueChange = { exp ->
                                val prevName = (a.condition as? Condition.VariableCheck)?.variableName ?: "battery_level"
                                current = a.copy(
                                    condition = Condition.VariableCheck(
                                        variableName = prevName,
                                        operator = ComparisonOperator.LESS_OR_EQUAL,
                                        expectedValue = exp
                                    )
                                )
                            },
                            label = { Text("القيمة للمقارنة (≤)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    is FlowAction.LoopBlock -> {
                        var count by remember { mutableIntStateOf(a.repeatCount) }
                        Text("عدد مرات التكرار: $count (يدعم المتغير {loop_index})")
                        Slider(
                            value = count.toFloat(),
                            onValueChange = {
                                count = it.roundToInt()
                                current = a.copy(repeatCount = count)
                            },
                            valueRange = 1f..20f
                        )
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
