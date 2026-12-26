package org.novrin.study.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp

/** Brand colours, as in Novrin Parent (apps/parent/app/globals.css). */
val BrandGreen = Color(0xFF12724A)
val BrandYellow = Color(0xFFF5C542)

/** Right and wrong answers. */
val RightColor = Color(0xFF1E8E52)
val WrongColor = Color(0xFFC62828)

private val Light = lightColorScheme(
    primary = BrandGreen, onPrimary = Color.White,
    primaryContainer = Color(0xFFD5EBDE), onPrimaryContainer = Color(0xFF0D5A3A),
    secondary = Color(0xFF39433D), tertiary = BrandYellow, onTertiary = Color(0xFF3A2A00),
    background = Color(0xFFF7F7F4), onBackground = Color(0xFF1B221E),
    surface = Color.White, onSurface = Color(0xFF1B221E),
    surfaceVariant = Color(0xFFF1F2EE), onSurfaceVariant = Color(0xFF56615B),
    outline = Color(0xFFC6CDC7), outlineVariant = Color(0xFFE3E6E1),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF7BD8A8), onPrimary = Color(0xFF003822),
    primaryContainer = Color(0xFF0D5A3A), onPrimaryContainer = Color(0xFFD5EBDE),
    secondary = Color(0xFFC0C9C3), tertiary = BrandYellow, onTertiary = Color(0xFF3A2A00),
    background = Color(0xFF111714), onBackground = Color(0xFFE2E8E3),
    surface = Color(0xFF1A211D), onSurface = Color(0xFFE2E8E3),
    surfaceVariant = Color(0xFF242C27), onSurfaceVariant = Color(0xFFA9B4AD),
    outline = Color(0xFF56615B), outlineVariant = Color(0xFF2E3832),
    error = Color(0xFFF2B8B5),
)

/** Larger text than the Material defaults: the readers are children on 6-inch phones. */
private val Large = Typography().let { t ->
    t.copy(
        headlineMedium = t.headlineMedium.copy(fontSize = 30.sp, lineHeight = 38.sp),
        headlineSmall = t.headlineSmall.copy(fontSize = 26.sp, lineHeight = 34.sp),
        titleLarge = t.titleLarge.copy(fontSize = 24.sp, lineHeight = 32.sp),
        titleMedium = t.titleMedium.copy(fontSize = 20.sp, lineHeight = 28.sp),
        bodyLarge = t.bodyLarge.copy(fontSize = 20.sp, lineHeight = 30.sp),
        bodyMedium = t.bodyMedium.copy(fontSize = 18.sp, lineHeight = 26.sp),
        labelLarge = t.labelLarge.copy(fontSize = 20.sp, lineHeight = 26.sp),
    )
}

@Composable
fun StudyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, typography = Large, content = content)
}
