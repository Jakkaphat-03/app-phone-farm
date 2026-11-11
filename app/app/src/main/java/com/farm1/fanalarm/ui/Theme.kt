package com.farm1.fanalarm.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object FarmColors {
    val Ok = Color(0xFF2E7D32)
    val Fault = Color(0xFFC62828)
    val Lost = Color(0xFF5F6B7A)
    val Warn = Color(0xFFE65100)

    val Background = Color(0xFFF4F5F7)
    val Surface = Color.White
    val Text = Color(0xFF1C1F23)
    val TextSoft = Color(0xFF5A6270)
    val Line = Color(0xFFE3E6EA)
}

/**
 * Sized for readers aged 40–50+: body text 17–19 sp, Thai-friendly line height (Thai vowels and
 * tone marks stack above/below), headings that are clearly larger than body. All in sp, so the
 * phone's own font-size setting still scales everything.
 */
private val FarmTypography = Typography(
    displaySmall = TextStyle(fontSize = 40.sp, lineHeight = 52.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 30.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 26.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 21.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 19.sp, lineHeight = 28.sp),
    bodyMedium = TextStyle(fontSize = 17.sp, lineHeight = 25.sp),
    bodySmall = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    labelLarge = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun FarmTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Color(0xFF1B5E20),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFDCEFDD),
            onPrimaryContainer = Color(0xFF0D3B12),
            secondary = Color(0xFF455A64),
            background = FarmColors.Background,
            onBackground = FarmColors.Text,
            surface = FarmColors.Background,
            onSurface = FarmColors.Text,
            onSurfaceVariant = FarmColors.TextSoft,
            surfaceContainer = FarmColors.Surface,
            outline = Color(0xFFB8BEC6),
            outlineVariant = FarmColors.Line,
        ),
        typography = FarmTypography,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(20.dp),
        ),
        content = content,
    )
}
