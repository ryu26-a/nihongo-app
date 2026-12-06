package app.nihongo.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Colori delle bozze approvate da Giuseppe (tema scuro, rosso torii). */
object Pal {
    val Bg = Color(0xFF121318)
    val Nav = Color(0xFF16171D)
    val Surface = Color(0xFF1C1E25)
    val Surface2 = Color(0xFF262933)
    val Line = Color(0xFF3A3D48)
    val Text = Color(0xFFF2EFE8)
    val TextSoft = Color(0xFFD6D2CA)
    val Muted = Color(0xFFA3A7B3)
    val Faint = Color(0xFF6B6F7A)
    val Accent = Color(0xFFE8573E)
    val AccentSoft = Color(0xFF2B2420)
    val AccentLine = Color(0xFF5A3A30)
    val Yellow = Color(0xFFF2C14E)
    val YellowSoft = Color(0xFF33291A)
    val Green = Color(0xFF7FC8A9)
    val GreenSoft = Color(0xFF1E2E28)
    val Red = Color(0xFFFFB4A6)
}

@Composable
fun NihongoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Pal.Accent,
            onPrimary = Pal.Bg,
            secondary = Pal.Yellow,
            onSecondary = Pal.Bg,
            background = Pal.Bg,
            onBackground = Pal.Text,
            surface = Pal.Surface,
            onSurface = Pal.Text,
            surfaceVariant = Pal.Surface2,
            onSurfaceVariant = Pal.Muted,
            outline = Pal.Line,
            error = Pal.Red,
        ),
        content = content,
    )
}
