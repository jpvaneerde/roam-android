package cloud.jplay.roam.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

import androidx.compose.ui.text.font.FontWeight

/** The JPlay look (the CSS variables of the web app, src/app.css in jpvaneerde/roam). */
data class RoamPalette(
    val bg: Color,
    val bg2: Color,
    val card: Color,
    val line: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val accent2: Color,
    val accentDeep: Color,
    val accentInk: Color,
    val danger: Color,
    val gold: Color,
    val vinyl: Color,
    val vinylGroove: Color,
    val labelInk: Color,
    val dark: Boolean,
)

private fun hex(v: Long) = Color(0xFF000000 or v)

private val DARK = RoamPalette(
    bg = hex(0x0F111A), bg2 = hex(0x161926), card = Color(0x0DFFFFFF), line = Color(0x17FFFFFF),
    text = Color.White, muted = hex(0x9AA1B2), accent = hex(0x10B981), accent2 = hex(0x34D399),
    accentDeep = hex(0x047857), accentInk = hex(0x052E22), danger = hex(0xF87171), gold = hex(0xF5B83D),
    vinyl = hex(0x0A0C12), vinylGroove = Color(0x0BFFFFFF), labelInk = hex(0x062E22), dark = true,
)

private val LIGHT = RoamPalette(
    bg = hex(0xF3F4F6), bg2 = Color.White, card = Color.White, line = hex(0xE5E7EB),
    text = hex(0x111827), muted = hex(0x6B7280), accent = hex(0x059669), accent2 = hex(0x10B981),
    accentDeep = hex(0x047857), accentInk = Color.White, danger = hex(0xDC2626), gold = hex(0xD97706),
    vinyl = hex(0x15171F), vinylGroove = Color(0x0DFFFFFF), labelInk = hex(0x062E22), dark = false,
)

private val RETRO = RoamPalette(
    bg = hex(0x1C1917), bg2 = hex(0x292524), card = Color(0x0FF59E0B), line = Color(0x29F59E0B),
    text = hex(0xFBBF24), muted = hex(0xB08A4A), accent = hex(0xF59E0B), accent2 = hex(0xFBBF24),
    accentDeep = hex(0xB45309), accentInk = hex(0x1C1917), danger = hex(0xFB7185), gold = hex(0xFDE68A),
    vinyl = hex(0x0C0A09), vinylGroove = Color(0x0DFBBF24), labelInk = hex(0x431407), dark = true,
)

fun parseHex(s: String): Color? {
    val m = Regex("^#([0-9a-fA-F]{6})$").matchEntire(s.trim()) ?: return null
    return hex(m.groupValues[1].toLong(16))
}

/** A palette for the chosen theme ("dark", "light", "retro", "auto"), with an optional #rrggbb accent. */
fun paletteFor(theme: String, accentHex: String, systemDark: Boolean): RoamPalette {
    val base = when (theme) {
        "light" -> LIGHT
        "retro" -> RETRO
        "auto" -> if (systemDark) DARK else LIGHT
        else -> DARK
    }
    val accent = parseHex(accentHex) ?: return base
    val inkIsDark = (accent.red * 0.299f + accent.green * 0.587f + accent.blue * 0.114f) > 0.55f
    return base.copy(
        accent = accent,
        accent2 = lerp(accent, Color.White, 0.25f),
        accentDeep = lerp(accent, Color.Black, 0.3f),
        accentInk = if (inkIsDark) hex(0x07140F) else Color.White,
    )
}

val LocalPalette = staticCompositionLocalOf { DARK }

/** Shortcut: `palette.accent` inside composables. */
val palette: RoamPalette
    @Composable get() = LocalPalette.current

@Composable
fun RoamTheme(theme: String, accent: String, content: @Composable () -> Unit) {
    val p = paletteFor(theme, accent, isSystemInDarkTheme())
    val scheme = if (p.dark) {
        darkColorScheme(
            primary = p.accent, onPrimary = p.accentInk, primaryContainer = p.accentDeep, onPrimaryContainer = Color.White,
            secondary = p.accent2, onSecondary = p.accentInk,
            secondaryContainer = p.accent.copy(alpha = 0.22f), onSecondaryContainer = p.text,
            background = p.bg, onBackground = p.text, surface = p.bg2, onSurface = p.text,
            surfaceVariant = p.card, onSurfaceVariant = p.muted, outline = p.line, outlineVariant = p.line,
            error = p.danger, surfaceContainer = p.bg2, surfaceContainerHigh = p.bg2, surfaceContainerHighest = p.bg2,
        )
    } else {
        lightColorScheme(
            primary = p.accent, onPrimary = p.accentInk, primaryContainer = p.accent.copy(alpha = 0.18f), onPrimaryContainer = p.text,
            secondary = p.accent2, onSecondary = p.accentInk,
            secondaryContainer = p.accent.copy(alpha = 0.18f), onSecondaryContainer = p.text,
            background = p.bg, onBackground = p.text, surface = p.bg2, onSurface = p.text,
            surfaceVariant = p.card, onSurfaceVariant = p.muted, outline = p.line, outlineVariant = p.line,
            error = p.danger, surfaceContainer = p.bg2, surfaceContainerHigh = p.bg2, surfaceContainerHighest = p.bg2,
        )
    }
    val base = Typography()
    val typography = base.copy(
        headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.ExtraBold),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Bold),
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}

