package vn.deadline.app.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import vn.deadline.app.R

/** strong: mảng và thanh; container: nền khối; on: chữ trên nền khối. */
data class CatColors(val strong: Color, val container: Color, val on: Color)

data class AppColors(
    val background: Color, val surface: Color, val ink: Color, val onInk: Color, val muted: Color, val line: Color, val danger: Color,
    val cats: Map<String, CatColors>, val dark: Boolean,
) {
    fun cat(key: String?) = cats[key] ?: cats.getValue("personal")
}

private fun c(strong: Long, container: Long, on: Long) = CatColors(Color(strong), Color(container), Color(on))

val LightColors = AppColors(
    Color(0xFFEEF1F6), Color(0xFFFFFFFF), Color(0xFF141A2E), Color(0xFFFFFFFF), Color(0xFF59627A), Color(0xFFDCE1EA), Color(0xFFC92A3B),
    mapOf(
        "school" to c(0xFF2F62E0, 0xFFE3EBFF, 0xFF1B3F9C), "study" to c(0xFF8145D6, 0xFFF0E7FE, 0xFF5A2AA0),
        "project" to c(0xFFD9680B, 0xFFFFECD9, 0xFF8A3F00), "work" to c(0xFF0B827E, 0xFFDAF3F1, 0xFF075551),
        "health" to c(0xFF5E8F1B, 0xFFEAF4D9, 0xFF3D5F0C), "personal" to c(0xFFD03F86, 0xFFFDE6F0, 0xFF8E1F56),
    ), false,
)
val DarkColors = AppColors(
    Color(0xFF0E1220), Color(0xFF191F31), Color(0xFFEEF1F8), Color(0xFF141A2E), Color(0xFFA3ACC2), Color(0xFF2C344A), Color(0xFFFF8088),
    mapOf(
        "school" to c(0xFF7DA2FF, 0xFF22315C, 0xFFD3DFFF), "study" to c(0xFFB78CFA, 0xFF382A58, 0xFFE8DBFF),
        "project" to c(0xFFFFA45C, 0xFF4A2E17, 0xFFFFE0C4), "work" to c(0xFF4FC9C3, 0xFF153F40, 0xFFC5F3F0),
        "health" to c(0xFFA5D45E, 0xFF2F3F1A, 0xFFDFF3BF), "personal" to c(0xFFFF85B9, 0xFF4B2237, 0xFFFFD6E7),
    ), true,
)

private val LocalColors = staticCompositionLocalOf { LightColors }

private val BeVietnam = FontFamily(
    Font(R.font.bevietnam_regular, FontWeight.W400), Font(R.font.bevietnam_medium, FontWeight.W500),
    Font(R.font.bevietnam_semibold, FontWeight.W600), Font(R.font.bevietnam_bold, FontWeight.W700),
)

@OptIn(ExperimentalTextApi::class)
private val Bricolage = FontFamily(listOf(600, 700).map {
    Font(R.font.bricolage, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

object T {
    val display = TextStyle(fontFamily = Bricolage, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.W700, letterSpacing = (-0.4).sp)
    val title = TextStyle(fontFamily = Bricolage, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.W600)
    val number = TextStyle(fontFamily = Bricolage, fontSize = 32.sp, lineHeight = 32.sp, fontWeight = FontWeight.W700, fontFeatureSettings = "tnum")
    val clock = number.copy(fontSize = 64.sp, lineHeight = 64.sp, letterSpacing = (-1).sp)
    val time = TextStyle(fontFamily = Bricolage, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.W600, fontFeatureSettings = "tnum")
    val body = TextStyle(fontFamily = BeVietnam, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.W400)
    val strong = body.copy(fontWeight = FontWeight.W600)
    val label = TextStyle(fontFamily = BeVietnam, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.W500)
    val nav = TextStyle(fontFamily = BeVietnam, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.W500)
    val grid = TextStyle(fontFamily = BeVietnam, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.W600)
}

object Shape {
    val grid = RoundedCornerShape(6.dp)
    val block = RoundedCornerShape(12.dp)
    val card = RoundedCornerShape(16.dp)
    val sheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
}

val colors: AppColors @Composable get() = LocalColors.current

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val k = if (dark) DarkColors else LightColors
    val view = LocalView.current
    SideEffect {
        (view.context as? Activity)?.window?.let { w ->
            WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
        }
    }
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = k.ink, onPrimary = k.onInk, primaryContainer = k.line, onPrimaryContainer = k.ink, secondary = k.ink, onSecondary = k.onInk,
        secondaryContainer = k.line, onSecondaryContainer = k.ink, tertiary = k.ink, onTertiary = k.onInk, tertiaryContainer = k.line, onTertiaryContainer = k.ink,
        background = k.background, onBackground = k.ink, surface = k.surface, onSurface = k.ink, surfaceVariant = k.background, onSurfaceVariant = k.muted,
        surfaceTint = k.surface, surfaceContainer = k.surface, surfaceContainerLow = k.surface, surfaceContainerLowest = k.surface,
        surfaceContainerHigh = k.surface, surfaceContainerHighest = k.background, outline = k.muted, outlineVariant = k.line, error = k.danger,
        inverseSurface = k.ink, inverseOnSurface = k.onInk, inversePrimary = k.onInk,
    )
    val type = Typography(bodyLarge = T.body, bodyMedium = T.body, bodySmall = T.label, titleLarge = T.title, titleMedium = T.strong, titleSmall = T.strong,
        labelLarge = T.strong, labelMedium = T.label, labelSmall = T.label, headlineSmall = T.title, headlineLarge = T.display)
    CompositionLocalProvider(LocalColors provides k) {
        MaterialTheme(scheme, Shapes(small = Shape.block, medium = Shape.card, large = Shape.card, extraLarge = Shape.card), type, content)
    }
}
