package cl.bemu.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Brand = Color(0xFF1F6F5C)
val BrandSoft = Color(0xFFE3EFE9)
val Accent = Color(0xFFE0A33A)
val Paper = Color(0xFFF7F5EF)
val Ink = Color(0xFF1C2421)
val Muted = Color(0xFF5B6762)
val Warn = Color(0xFFB3261E)
val WarnSoft = Color(0xFFFBE9E7)
val Caution = Color(0xFF8A5A00)
val CautionSoft = Color(0xFFFFF3D6)

private val colors = lightColorScheme(
    primary = Brand,
    onPrimary = Color.White,
    primaryContainer = BrandSoft,
    onPrimaryContainer = Color(0xFF0D3B30),
    secondary = Accent,
    onSecondary = Ink,
    // Los chips seleccionados usan secondaryContainer: verde suave de la marca, con buen contraste.
    secondaryContainer = BrandSoft,
    onSecondaryContainer = Color(0xFF0D3B30),
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    onSurface = Ink,
    surfaceVariant = Color(0xFFECE9E1),
    onSurfaceVariant = Muted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFF1EEE6),
    error = Warn,
    errorContainer = WarnSoft,
    outline = Color(0xFFC9C4B8),
    outlineVariant = Color(0xFFE2DED4),
)

private val base = Typography()
private val typography = Typography(
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
)

val AmountStyle = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp)

@Composable
fun BemuTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}
