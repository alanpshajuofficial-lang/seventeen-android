package app.seventeen

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class CatEdit(val id: String, name: String, hours: String, weight: String) {
    var name by mutableStateOf(name); var hours by mutableStateOf(hours); var weight by mutableStateOf(weight)
}

fun trimNum(d: Double): String = if (d == Math.floor(d)) d.toLong().toString() else d.toString()

/**
 * Makes a full-screen pop-up fill the whole screen on every phone and tablet: edge to edge, and under the camera notch or the status bar,
 * so the screen behind never shows as a band at the top or the sides. Call it once at the top of the pop-up's content.
 */
@androidx.compose.runtime.Composable
fun FullWindow() {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect { (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.fillScreen() }
}

fun android.view.Window.fillScreen() {
    setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(this, false)
    if (android.os.Build.VERSION.SDK_INT >= 28) {
        val a = attributes
        a.layoutInDisplayCutoutMode = if (android.os.Build.VERSION.SDK_INT >= 30) android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        attributes = a
    }
    addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
}

/**
 * What fills the whole screen without the phone's bars: the big clock. It is drawn inside the app's own window, over the page. As a pop-up window of its own it was moved and resized
 * by the phone while the bars went away (Samsung: five jumps in the first third of a second, and a strip of the page left at the top).
 */
object FullScreen { var ui by mutableStateOf<(@androidx.compose.runtime.Composable () -> Unit)?>(null) }

private tailrec fun android.content.Context.activity(): android.app.Activity? = when (this) { is android.app.Activity -> this; is android.content.ContextWrapper -> baseContext.activity(); else -> null }

@androidx.compose.runtime.Composable
fun FullScreenHost() {
    val ui = FullScreen.ui; val on = ui != null
    val last = androidx.compose.runtime.remember { arrayOfNulls<@androidx.compose.runtime.Composable () -> Unit>(1) }; if (ui != null) last[0] = ui
    val view = androidx.compose.ui.platform.LocalView.current; val focus = androidx.compose.ui.platform.LocalFocusManager.current
    androidx.compose.runtime.DisposableEffect(on) {
        val w = view.context.activity()?.window; val bars = androidx.core.view.WindowInsetsCompat.Type.systemBars()
        if (on && w != null) { focus.clearFocus(); androidx.core.view.WindowInsetsControllerCompat(w, view).apply { systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(bars) } }
        onDispose { if (on && w != null) androidx.core.view.WindowInsetsControllerCompat(w, view).show(bars) }
    }
    androidx.compose.animation.AnimatedVisibility(on, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180))) { last[0]?.invoke() }
}
