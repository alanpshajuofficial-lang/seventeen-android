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
