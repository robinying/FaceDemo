package com.robin.facedemo.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Light Palette - Tech Blue & Cyan
val PrimaryLight = Color(0xFF1A56DB)
val OnPrimaryLight = Color(0xFFFFFFFF)
val PrimaryContainerLight = Color(0xFFDBEAFE)
val OnPrimaryContainerLight = Color(0xFF0A2463)

val SecondaryLight = Color(0xFF0891B2)
val OnSecondaryLight = Color(0xFFFFFFFF)
val SecondaryContainerLight = Color(0xFFCFFAFE)
val OnSecondaryContainerLight = Color(0xFF083344)

val TertiaryLight = Color(0xFF7C3AED)
val OnTertiaryLight = Color(0xFFFFFFFF)
val TertiaryContainerLight = Color(0xFFEDE9FE)
val OnTertiaryContainerLight = Color(0xFF2E1065)

val BackgroundLight = Color(0xFFF8FAFC)
val OnBackgroundLight = Color(0xFF0F172A)
val SurfaceLight = Color(0xFFFFFFFF)
val OnSurfaceLight = Color(0xFF0F172A)
val SurfaceVariantLight = Color(0xFFE2E8F0)
val OnSurfaceVariantLight = Color(0xFF475569)
val OutlineLight = Color(0xFFCBD5E1)

// Dark Palette
val PrimaryDark = Color(0xFF93C5FD)
val OnPrimaryDark = Color(0xFF0A2463)
val PrimaryContainerDark = Color(0xFF1E3A8A)
val OnPrimaryContainerDark = Color(0xFFDBEAFE)

val SecondaryDark = Color(0xFF67E8F9)
val OnSecondaryDark = Color(0xFF083344)
val SecondaryContainerDark = Color(0xFF155E75)
val OnSecondaryContainerDark = Color(0xFFCFFAFE)

val TertiaryDark = Color(0xFFC4B5FD)
val OnTertiaryDark = Color(0xFF2E1065)
val TertiaryContainerDark = Color(0xFF5B21B6)
val OnTertiaryContainerDark = Color(0xFFEDE9FE)

val BackgroundDark = Color(0xFF0B1120)
val OnBackgroundDark = Color(0xFFF1F5F9)
val SurfaceDark = Color(0xFF111827)
val OnSurfaceDark = Color(0xFFF1F5F9)
val SurfaceVariantDark = Color(0xFF1E293B)
val OnSurfaceVariantDark = Color(0xFF94A3B8)
val OutlineDark = Color(0xFF334155)

@Immutable
data class ExtendedColors(
    val highMatch: Color,
    val highMatchContainer: Color,
    val possibleMatch: Color,
    val possibleMatchContainer: Color,
    val different: Color,
    val differentContainer: Color
)

val LightExtendedColors = ExtendedColors(
    highMatch = Color(0xFF15803D),
    highMatchContainer = Color(0xFFDCFCE7),
    possibleMatch = Color(0xFFB45309),
    possibleMatchContainer = Color(0xFFFEF3C7),
    different = Color(0xFFB91C1C),
    differentContainer = Color(0xFFFEE2E2)
)

val DarkExtendedColors = ExtendedColors(
    highMatch = Color(0xFF4ADE80),
    highMatchContainer = Color(0xFF14532D),
    possibleMatch = Color(0xFFFBBF24),
    possibleMatchContainer = Color(0xFF78350F),
    different = Color(0xFFF87171),
    differentContainer = Color(0xFF7F1D1D)
)
