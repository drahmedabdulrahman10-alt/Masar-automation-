package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// Installed-apps picker (I3)
// ---------------------------------------------------------------------------------------------

/** A launchable app shown in [AppPickerDialog]. */
data class InstalledApp(val label: String, val packageName: String)

/**
 * Lists apps that expose a launcher activity. Uses the `MAIN/LAUNCHER` `<queries>` declaration in the manifest,
 * so no broad QUERY_ALL_PACKAGES permission is required.
 */
@Suppress("DEPRECATION")
internal fun loadLaunchableApps(context: Context): List<InstalledApp> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val infos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
    } else {
        pm.queryIntentActivities(intent, 0)
    }
    return infos
        .mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            InstalledApp(label = info.loadLabel(pm).toString().ifBlank { pkg }, packageName = pkg)
        }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

/** Resolves the user-visible app name for [packageName], or "" when the app is not installed / not visible. */
internal fun resolveAppLabel(context: Context, packageName: String): String {
    if (packageName.isBlank()) return ""
    return runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(packageName, 0)
        }
        pm.getApplicationLabel(info).toString()
    }.getOrDefault("")
}

@Composable
private fun AppIcon(packageName: String, size: Dp) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(packageName).toBitmap(96, 96).asImageBitmap()
            }.getOrNull()
        }
    }
    val icon = bitmap
    if (icon != null) {
        Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(size))
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Apps, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
        }
    }
}

/** Searchable list of installed apps with their icons. */
@Composable
fun AppPickerDialog(
    onDismiss: () -> Unit,
    onPicked: (packageName: String, label: String) -> Unit
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val apps by produceState<List<InstalledApp>?>(initialValue = null) {
        value = withContext(Dispatchers.Default) { loadLaunchableApps(context) }
    }
    val all = apps
    val filtered = remember(all, query) {
        val q = query.trim().lowercase()
        if (all == null) emptyList()
        else if (q.isEmpty()) all
        else all.filter { it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("اختر تطبيقاً") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text("ابحث باسم التطبيق") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth()
                )
                Box(modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp)) {
                    when {
                        all == null -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                        filtered.isEmpty() -> Text(
                            "لا توجد تطبيقات مطابقة.",
                            modifier = Modifier.align(Alignment.Center),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            items(filtered, key = { it.packageName }) { app ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onPicked(app.packageName, app.label) }
                                        .padding(horizontal = 6.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    AppIcon(app.packageName, 40.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            app.label,
                                            style = MaterialTheme.typography.bodyLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            app.packageName,
                                            style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}

/**
 * A package-name field with a "pick from installed apps" button and the chosen app's icon/name.
 * Typing a package manually remains possible (power users / apps hidden from the launcher).
 * A blank package is reported as `("", "")` so callers can map it to `null` for optional fields.
 */
@Composable
fun AppPickerField(
    packageName: String,
    appLabel: String,
    fieldLabel: String,
    onChange: (packageName: String, appLabel: String) -> Unit
) {
    val context = LocalContext.current
    var showPicker by remember { mutableStateOf(false) }

    val resolvedFallbackLabel by produceState(initialValue = appLabel, packageName, appLabel) {
        value = if (appLabel.isNotBlank() || packageName.isBlank()) {
            appLabel
        } else {
            withContext(Dispatchers.IO) { resolveAppLabel(context, packageName) }
        }
    }

    if (packageName.isNotBlank()) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AppIcon(packageName, 36.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        resolvedFallbackLabel.ifBlank { packageName },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        packageName,
                        style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { onChange("", "") }) {
                    Icon(Icons.Rounded.Close, contentDescription = "إزالة التطبيق المختار")
                }
            }
        }
    }

    OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(18.dp))
        HGap(6)
        Text(if (packageName.isBlank()) "اختيار من التطبيقات المثبّتة" else "تغيير التطبيق")
    }

    OutlinedTextField(
        value = packageName,
        onValueChange = {
            val pkg = it.trim()
            val label = if (pkg.contains('.')) resolveAppLabel(context, pkg) else ""
            onChange(pkg, label)
        },
        label = { Text(fieldLabel) },
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
        modifier = Modifier.fillMaxWidth()
    )

    if (showPicker) {
        AppPickerDialog(
            onDismiss = { showPicker = false },
            onPicked = { pkg, label ->
                showPicker = false
                onChange(pkg, label)
            }
        )
    }
}

@Composable
private fun HGap(width: Int) {
    androidx.compose.foundation.layout.Spacer(modifier = Modifier.width(width.dp))
}

// ---------------------------------------------------------------------------------------------
// "Use my current location" (I3)
// ---------------------------------------------------------------------------------------------

/**
 * Fills latitude/longitude from `FusedLocationProviderClient`. Asks for the runtime location permission when needed and
 * reports failure reasons (permission denied, GPS off, timeout) in Arabic instead of failing silently.
 */
@Composable
fun CurrentLocationButton(onLocation: (latitude: Double, longitude: Double) -> Unit) {
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val cancellation = remember { CancellationTokenSource() }
    DisposableEffect(Unit) { onDispose { cancellation.cancel() } }

    @SuppressLint("MissingPermission")
    fun fetchLocation() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            message = "صلاحية الموقع الدقيق غير ممنوحة."
            return
        }
        busy = true
        message = null
        val client = LocationServices.getFusedLocationProviderClient(context)
        try {
            client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancellation.token)
                .addOnSuccessListener { location ->
                    if (location != null) {
                        busy = false
                        onLocation(location.latitude, location.longitude)
                        message = "تم تحديد موقعك الحالي ✓"
                    } else {
                        // Fall back to the last known location before giving up.
                        client.lastLocation
                            .addOnSuccessListener { last ->
                                busy = false
                                if (last != null) {
                                    onLocation(last.latitude, last.longitude)
                                    message = "تم استخدام آخر موقع معروف ✓"
                                } else {
                                    message = "تعذّر تحديد الموقع. فعّل GPS وحاول في مكان مفتوح."
                                }
                            }
                            .addOnFailureListener {
                                busy = false
                                message = "تعذّر تحديد الموقع: ${it.localizedMessage ?: "خطأ"}"
                            }
                    }
                }
                .addOnFailureListener {
                    busy = false
                    message = "تعذّر تحديد الموقع: ${it.localizedMessage ?: "خطأ"}"
                }
        } catch (e: SecurityException) {
            busy = false
            message = "تم رفض صلاحية الموقع."
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            fetchLocation()
        } else {
            message = "لا يمكن تحديد موقعك بدون صلاحية الموقع الدقيق. يمكنك إدخال الإحداثيات يدوياً."
        }
    }

    OutlinedButton(
        onClick = {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
            if (granted) {
                fetchLocation()
            } else {
                permissionLauncher.launch(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                )
            }
        },
        enabled = !busy,
        modifier = Modifier.fillMaxWidth()
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        HGap(6)
        Text("استخدام موقعي الحالي")
    }
    message?.let {
        Text(
            it,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

internal fun formatCoordinate(value: Double): String = String.format(Locale.US, "%.6f", value)
