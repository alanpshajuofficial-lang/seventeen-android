package app.seventeen

import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

/** The four looks of Ink, with the same colours as the website's themes. Clean, Original and Apple follow the phone's light or dark mode, Seventeen is always dark. */
object IT {
    var name by mutableStateOf("seventeen")
    var sysDark by mutableStateOf(true)
    var forceDark by mutableStateOf<Boolean?>(null) // test builds only
    val isDark get() = forceDark ?: sysDark
    private val dark get() = name == "seventeen" || isDark
    private fun c(l: Long, d: Long, s: Long = d) = Color(if (name == "seventeen") s else if (dark) d else l)
    val bg get() = when (name) { "clean" -> c(0xFFF5F5F7, 0xFF111113); "original" -> c(0xFFF7F7F5, 0xFF1C1C1C); "apple" -> c(0xFFF2F2F7, 0xFF000000); else -> Color(0xFF000000) }
    /** website drawBody(): behind a paper page the stage is grey (#46464c, or #b5b5bb for a light page); an endless canvas or fill-the-screen page shows the theme stage */
    fun stageFor(pageBg: Int, paper: Boolean): Int {
        if (!paper) return stage.toArgb()
        val r = android.graphics.Color.red(pageBg); val g = android.graphics.Color.green(pageBg); val b = android.graphics.Color.blue(pageBg)
        return if ((.299 * r + .587 * g + .114 * b) / 255 < .4) android.graphics.Color.parseColor("#46464c") else android.graphics.Color.parseColor("#b5b5bb")
    }
    val stage get() = when (name) { "clean" -> c(0xFFE9EBF0, 0xFF0E0E10); "original" -> Color(0xFF3A3A3A); "apple" -> c(0xFFE5E5EA, 0xFF1C1C1E); else -> Color(0xFF05060A) }
    val dlg get() = when (name) { "clean" -> c(0xFFFFFFFF, 0xFF1A1A1D); "original" -> c(0xFFFFFFFF, 0xFF2A2A2A); "apple" -> c(0xFFFAFAFC, 0xFF2C2C2E); else -> Color(0xFF0E0F14) }
    val ctlH get() = when (name) { "clean" -> c(0xFFE6E8ED, 0xFF303137); "original" -> Color(0xFF4A4A4A); "apple" -> c(0x33787880, 0x5C787880); else -> Color(0x24FFFFFF) }
    val ctl get() = when (name) { "clean" -> c(0xFFF0F1F4, 0xFF26272C); "original" -> c(0xFFEDEDEB, 0xFF3A3A3A); "apple" -> c(0xFFE8E8ED, 0xFF3A3A3C); else -> Color(0xFF1A1B22) }
    val ink get() = when (name) { "clean" -> c(0xFF17171A, 0xFFF2F2F4); "original" -> c(0xFF000000, 0xFFFFFFFF); "apple" -> c(0xFF1C1C1E, 0xFFF5F5F7); else -> Color(0xFFF4F5F8) }
    val ink2 get() = when (name) { "clean" -> c(0xFF4A4E56, 0xFFC8C9CE); "original" -> c(0xFF3A3A3A, 0xFFD0D0D0); "apple" -> c(0xFF48484A, 0xFFD1D1D6); else -> Color(0xFFB9BFCC) }
    val mut get() = when (name) { "clean" -> c(0xFF6B6F76, 0xFF9A9DA5); "original" -> c(0xFF6B6B6B, 0xFFA8A8A8); "apple" -> c(0xFF6E6E73, 0xFF98989D); else -> Color(0xFF8B93A4) }
    val line get() = when (name) { "clean" -> c(0xFFE4E5E9, 0xFF2A2B30); "original" -> c(0xFFE6E6E6, 0xFF3D3D3D); "apple" -> c(0x24000000, 0x29FFFFFF); else -> Color(0x14FFFFFF) }
    val soft get() = when (name) { "clean" -> c(0xFFF0F1F4, 0xFF26272C); "original" -> c(0xFFF0F0EE, 0xFF333333); "apple" -> c(0x1A787880, 0x33787880); else -> Color(0x0DFFFFFF) }
    val ac get() = when (name) { "clean" -> c(0xFF2F6DF6, 0xFF6B9BFF); "original" -> Color(0xFF5AA9FF); "apple" -> c(0xFF007AFF, 0xFF0A84FF); else -> Color(0xFFB4B8FF) }
    val acSoft get() = when (name) { "clean" -> c(0x1A2F6DF6, 0x246B9BFF); "original" -> Color(0x243B7BE0); "apple" -> c(0x1F007AFF, 0x330A84FF); else -> Color(0x33B196FF) }
    /** the toolbar at the top: dark in Original even by day, like the website */
    val bar get() = when (name) { "clean" -> c(0xFFFFFFFF, 0xFF1A1A1D); "original" -> Color(0xFF2B2B2B); "apple" -> c(0xFFF6F6F8, 0xFF1C1C1E); else -> Color(0xFF05060A) }
    val barInk get() = when (name) { "original" -> Color(0xFFE8E8E8); else -> ink }
    val dock get() = when (name) { "clean" -> c(0xF2FFFFFF, 0xF21A1A1D); "original" -> Color(0xF22B2B2B); "apple" -> c(0xF2FAFAFC, 0xF22C2C30); else -> Color(0xF2101116) }
    val priBg get() = when (name) { "apple" -> c(0xFF007AFF, 0xFF0A84FF); else -> ink }
    val priInk get() = when (name) { "clean" -> c(0xFFFFFFFF, 0xFF111113); "original" -> c(0xFFF7F7F5, 0xFF1C1C1C); "apple" -> Color.White; else -> Color(0xFF05060A) }
}

/** the same as sx, but its text colour follows the Ink theme */
fun ix(size: Float, weight: FontWeight = FontWeight.Normal, family: FontFamily = ISans, color: Color = IT.ink, spacing: Float = 0f) =
    TextStyle(fontSize = size.sp, fontWeight = weight, fontFamily = family, color = color, letterSpacing = spacing.sp)

@Composable fun InkThemeSync() {
    IT.sysDark = isSystemInDarkTheme()
    val c = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) { IT.name = InkSet.theme(c) }
}

/** fixed dark colours for the screens that are always dark (replay, mind map, curtain) */
val DkPanel = Color(0xFF0E0F14)
val DkFill = Color(0xFF1A1B22)
val DkEdge = Color(0x1FFFFFFF)
val DkAccent = Color(0xFFB4B8FF)
val DkMuted = Color(0xFF8B93A4)
