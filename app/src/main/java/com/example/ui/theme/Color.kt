package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Custom Masar Material 3 Brand Palette (Deep Emerald-Teal + Warm Sand/Amber accents)
val MasarPrimaryLight = Color(0xFF0B6B61)
val MasarOnPrimaryLight = Color(0xFFFFFFFF)
val MasarPrimaryContainerLight = Color(0xFF9EF2E4)
val MasarOnPrimaryContainerLight = Color(0xFF00201C)

val MasarSecondaryLight = Color(0xFF3E6373)
val MasarOnSecondaryLight = Color(0xFFFFFFFF)
val MasarSecondaryContainerLight = Color(0xFFC2E8FB)
val MasarOnSecondaryContainerLight = Color(0xFF001F2A)

val MasarTertiaryLight = Color(0xFF8B5000)
val MasarOnTertiaryLight = Color(0xFFFFFFFF)
val MasarTertiaryContainerLight = Color(0xFFFFDCBE)
val MasarOnTertiaryContainerLight = Color(0xFF2D1600)

val MasarBackgroundLight = Color(0xFFF5F8F7)
val MasarOnBackgroundLight = Color(0xFF141D1B)
val MasarSurfaceLight = Color(0xFFF5F8F7)
val MasarOnSurfaceLight = Color(0xFF141D1B)
val MasarSurfaceVariantLight = Color(0xFFDAE5E2)
val MasarOnSurfaceVariantLight = Color(0xFF3F4946)
val MasarSurfaceContainerLight = Color(0xFFE9F0EE)
val MasarSurfaceContainerHighLight = Color(0xFFE2EAE8)
val MasarOutlineLight = Color(0xFF6F7976)

// Dark Palette (Rich Obsidian-Teal surfaces, luminous Emerald & Cyan highlights)
val MasarPrimaryDark = Color(0xFF5ADBC7)
val MasarOnPrimaryDark = Color(0xFF003731)
val MasarPrimaryContainerDark = Color(0xFF005048)
val MasarOnPrimaryContainerDark = Color(0xFF9EF2E4)

val MasarSecondaryDark = Color(0xFFA6CCDF)
val MasarOnSecondaryDark = Color(0xFF093543)
val MasarSecondaryContainerDark = Color(0xFF254B5B)
val MasarOnSecondaryContainerDark = Color(0xFFC2E8FB)

val MasarTertiaryDark = Color(0xFFFFB870)
val MasarOnTertiaryDark = Color(0xFF4A2800)
val MasarTertiaryContainerDark = Color(0xFF6A3C00)
val MasarOnTertiaryContainerDark = Color(0xFFFFDCBE)

val MasarBackgroundDark = Color(0xFF0D1414)
val MasarOnBackgroundDark = Color(0xFFE0E8E6)
val MasarSurfaceDark = Color(0xFF0D1414)
val MasarOnSurfaceDark = Color(0xFFE0E8E6)
val MasarSurfaceVariantDark = Color(0xFF3A4543)
val MasarOnSurfaceVariantDark = Color(0xFFBEC9C6)
val MasarSurfaceContainerDark = Color(0xFF151F1F)
val MasarSurfaceContainerHighDark = Color(0xFF1E2A2A)
val MasarOutlineDark = Color(0xFF889390)

// Semantic Flow-Stage Colors (Blue = Trigger, Amber = Condition/Logic, Emerald = Action)
data class MasarSemanticColors(
    val triggerContainer: Color,
    val onTriggerContainer: Color,
    val triggerAccent: Color,
    val conditionContainer: Color,
    val onConditionContainer: Color,
    val conditionAccent: Color,
    val actionContainer: Color,
    val onActionContainer: Color,
    val actionAccent: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val errorContainer: Color,
    val onErrorContainer: Color
)

val LightMasarSemanticColors = MasarSemanticColors(
    triggerContainer = Color(0xFFE0F2FE),
    onTriggerContainer = Color(0xFF075985),
    triggerAccent = Color(0xFF0284C7),
    conditionContainer = Color(0xFFFEF3C7),
    onConditionContainer = Color(0xFF92400E),
    conditionAccent = Color(0xFFD97706),
    actionContainer = Color(0xFFD1FAE5),
    onActionContainer = Color(0xFF065F46),
    actionAccent = Color(0xFF059669),
    successContainer = Color(0xFFDCFCE7),
    onSuccessContainer = Color(0xFF166534),
    warningContainer = Color(0xFFFEF3C7),
    onWarningContainer = Color(0xFF92400E),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF991B1B)
)

val DarkMasarSemanticColors = MasarSemanticColors(
    triggerContainer = Color(0xFF0C2D48),
    onTriggerContainer = Color(0xFF7DD3FC),
    triggerAccent = Color(0xFF38BDF8),
    conditionContainer = Color(0xFF3D2808),
    onConditionContainer = Color(0xFFFCD34D),
    conditionAccent = Color(0xFFF59E0B),
    actionContainer = Color(0xFF063729),
    onActionContainer = Color(0xFF6EE7B7),
    actionAccent = Color(0xFF10B981),
    successContainer = Color(0xFF0B3B24),
    onSuccessContainer = Color(0xFF86EFAC),
    warningContainer = Color(0xFF422C08),
    onWarningContainer = Color(0xFFFDE68A),
    errorContainer = Color(0xFF4A1216),
    onErrorContainer = Color(0xFFFCA5A5)
)
