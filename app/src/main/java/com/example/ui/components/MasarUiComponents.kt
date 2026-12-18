package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.engine.ShizukuStatus
import com.example.domain.model.ExecutionStatus
import com.example.domain.model.RequiredPermissionBadge
import com.example.ui.permissions.PermissionHealthSnapshot
import com.example.ui.theme.LocalMasarSemantics
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class FlowStageKind {
    TRIGGER,
    CONDITION,
    ACTION
}

@Composable
fun FlowStageChip(
    kind: FlowStageKind,
    text: String,
    modifier: Modifier = Modifier
) {
    val semantics = LocalMasarSemantics.current
    val (bg, fg, icon, prefix) = when (kind) {
        FlowStageKind.TRIGGER -> Quadruple(
            semantics.triggerContainer,
            semantics.onTriggerContainer,
            Icons.Rounded.Bolt,
            "عندما:"
        )
        FlowStageKind.CONDITION -> Quadruple(
            semantics.conditionContainer,
            semantics.onConditionContainer,
            Icons.Rounded.FilterAlt,
            "بشرط:"
        )
        FlowStageKind.ACTION -> Quadruple(
            semantics.actionContainer,
            semantics.onActionContainer,
            Icons.Rounded.PlayArrow,
            "نفّذ:"
        )
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = bg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = "$prefix $text",
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

fun RequiredPermissionBadge.isGrantedIn(health: PermissionHealthSnapshot): Boolean = when (this) {
    RequiredPermissionBadge.ACCESSIBILITY -> health.accessibilityEnabled
    RequiredPermissionBadge.NOTIFICATION_LISTENER -> health.notificationListenerEnabled
    RequiredPermissionBadge.DND_ACCESS -> health.dndAccessGranted
    RequiredPermissionBadge.LOCATION -> health.fineLocationGranted
    RequiredPermissionBadge.BACKGROUND_LOCATION -> health.geofenceReady
    RequiredPermissionBadge.EXACT_ALARM -> health.exactAlarmGranted
    RequiredPermissionBadge.POST_NOTIFICATIONS -> health.postNotificationsGranted
    RequiredPermissionBadge.SHIZUKU -> health.shizukuStatus == ShizukuStatus.READY
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PermissionBadgesRow(
    badges: Set<RequiredPermissionBadge>,
    modifier: Modifier = Modifier,
    health: PermissionHealthSnapshot? = null,
    onMissingPermissionClick: (() -> Unit)? = null
) {
    if (badges.isEmpty()) return
    val semantics = LocalMasarSemantics.current
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        badges.forEach { badge ->
            val isMissing = health != null && !badge.isGrantedIn(health)
            val isShizuku = badge == RequiredPermissionBadge.SHIZUKU
            val bgColor = when {
                isMissing -> semantics.warningContainer
                isShizuku -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            }
            val fgColor = when {
                isMissing -> semantics.onWarningContainer
                isShizuku -> MaterialTheme.colorScheme.onTertiaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val borderColor = if (isMissing) {
                semantics.warningContainer
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
            val badgeModifier = if (isMissing && onMissingPermissionClick != null) {
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onMissingPermissionClick)
            } else {
                Modifier
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = bgColor,
                border = BorderStroke(width = 0.8.dp, color = borderColor),
                modifier = badgeModifier
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (isMissing) Icons.Rounded.Warning else Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = fgColor,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = if (isMissing) "${badge.arabicLabel} • غير مفعّل" else badge.arabicLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = fgColor
                    )
                }
            }
        }
    }
}

@Composable
fun ExecutionStatusBadge(
    status: ExecutionStatus,
    modifier: Modifier = Modifier
) {
    val semantics = LocalMasarSemantics.current
    val (bg, fg, icon) = when (status) {
        ExecutionStatus.SUCCESS -> Triple(
            semantics.successContainer,
            semantics.onSuccessContainer,
            Icons.Rounded.CheckCircle
        )
        ExecutionStatus.WARNING -> Triple(
            semantics.warningContainer,
            semantics.onWarningContainer,
            Icons.Rounded.Warning
        )
        ExecutionStatus.ERROR -> Triple(
            semantics.errorContainer,
            semantics.onErrorContainer,
            Icons.Rounded.Error
        )
        ExecutionStatus.SKIPPED -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Rounded.RemoveCircleOutline
        )
    }

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = bg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = status.arabicLabel,
                tint = fg,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = status.arabicLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fg
            )
        }
    }
}

@Composable
fun MasarEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
            modifier = Modifier.size(72.dp)
        ) {
            androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (action != null) {
            Spacer(modifier = Modifier.height(18.dp))
            action()
        }
    }
}

private val arabicTimestampFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM • HH:mm", Locale.US)

fun formatArabicTimestamp(epochMillis: Long): String {
    return Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .format(arabicTimestampFormatter)
}

fun formatArabicDuration(durationMillis: Long): String {
    val safe = durationMillis.coerceAtLeast(0L)
    return when {
        safe < 1_000L -> "$safe مللي ثانية"
        safe < 60_000L -> "${String.format(Locale.US, "%.1f", safe / 1000.0)} ثانية"
        else -> "${safe / 60_000L} د و ${(safe % 60_000L) / 1000L} ث"
    }
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)
