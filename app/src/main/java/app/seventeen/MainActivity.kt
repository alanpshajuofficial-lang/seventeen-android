package app.seventeen

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    /** where the last finger or pen went down, in window pixels: the colour panel opens next to it */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean { if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) { CpAnchor.x = ev.x; CpAnchor.y = ev.y }; return super.dispatchTouchEvent(ev) }
    /** Many phones keep apps at 60 FPS unless asked: pick the display's fastest mode at the same screen size (90, 120, 144 ... whatever it has). */
    private fun askForFastestRefresh() {
        try {
            @Suppress("DEPRECATION") val d = windowManager.defaultDisplay
            val cur = d.mode
            val best = d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }.maxByOrNull { it.refreshRate } ?: return
            val lp = window.attributes
            if (lp.preferredDisplayModeId != best.modeId) { lp.preferredDisplayModeId = best.modeId; lp.preferredRefreshRate = best.refreshRate; window.attributes = lp }
        } catch (e: Throwable) { }
    }
    /** keyboard shortcuts for notes; key presses going into a text box are left alone */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        try { if ((InkKeys.rec != null || currentFocus !is android.widget.EditText) && InkKeys.handle(event)) return true } catch (e: Exception) { }
        return super.dispatchKeyEvent(event)
    }
    override fun onResume() { super.onResume(); askForFastestRefresh(); }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        askForFastestRefresh()
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(background = T.Bg, surface = Color(0xFF0B0C10), surfaceContainerHigh = Color(0xFF14161C), surfaceContainer = Color(0xFF101217), primary = T.C2, onBackground = T.Ink, onSurface = T.Ink),
                typography = seventeenTypography(),
                shapes = androidx.compose.material3.Shapes(extraSmall = RoundedCornerShape(12.dp), small = RoundedCornerShape(16.dp), medium = RoundedCornerShape(22.dp), large = RoundedCornerShape(28.dp), extraLarge = RoundedCornerShape(32.dp))
            ) {
                Surface(Modifier.fillMaxSize(), color = T.Bg) { Root() }
            }
        }
    }
}

/** Inknotes: the notes fill the app. Back at the top of the library leaves the app, like any other app. */
@Composable
fun Root() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.remember { InkCache.warm(); Aurora.paused = true; 0 }
    Box(Modifier.fillMaxSize().background(IT.bg)) { InkScreen("me", onExit = { (ctx as? android.app.Activity)?.moveTaskToBack(true) }) { }; InkStatusBar() }
}

/** the status bar icons follow the Ink theme */
@Composable
fun InkStatusBar() {
    val view = androidx.compose.ui.platform.LocalView.current
    val light = IT.bar.luminance() > .5f
    androidx.compose.runtime.DisposableEffect(light) {
        val w = (view.context as? android.app.Activity)?.window
        val c = w?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        c?.isAppearanceLightStatusBars = light
        onDispose { c?.isAppearanceLightStatusBars = false }
    }
}
