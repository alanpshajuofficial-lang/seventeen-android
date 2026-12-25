package app.seventeen

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint

/** Dark mode colours, the same as the website's CSS filter "invert(1) hue-rotate(180deg)": white and black swap, colours keep their hue */
object Dk {
    private val L = floatArrayOf(-.574f, 1.43f, .144f, .426f, .43f, .144f, .426f, 1.43f, -.856f)
    val paint = Paint().apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            -L[0], -L[1], -L[2], 0f, 255f,
            -L[3], -L[4], -L[5], 0f, 255f,
            -L[6], -L[7], -L[8], 0f, 255f,
            0f, 0f, 0f, 1f, 0f)))
    }
    fun flip(c: String): String {
        if (!Regex("^#[0-9a-fA-F]{6}$").matches(c)) return c
        val n = c.substring(1).toInt(16); val r = 255 - (n shr 16); val g = 255 - ((n shr 8) and 255); val b = 255 - (n and 255)
        fun cl(v: Float) = Math.round(v).coerceIn(0, 255)
        val R = cl(L[0] * r + L[1] * g + L[2] * b); val G = cl(L[3] * r + L[4] * g + L[5] * b); val B = cl(L[6] * r + L[7] * g + L[8] * b)
        return String.format("#%02x%02x%02x", R, G, B)
    }
    /**
     * the colour new ink is saved in: the ink you pick is the ink you see, always, also black on black or white on white. Never choose another colour for the person.
     * On a page shown dark the opposite is saved, because the page is turned over on the screen: white is saved as black, black as pure white (never a grey). The website has the same: INKO in ink.js
     */
    fun ink(c: String, dark: Boolean): String {
        if (!dark || !Regex("^#[0-9a-fA-F]{6}$").matches(c)) return c
        val n = c.substring(1).toInt(16); val a = intArrayOf(n shr 16, (n shr 8) and 255, n and 255)
        return if (a.max() - a.min() <= 24 && (.299 * a[0] + .587 * a[1] + .114 * a[2]) / 255 < .25) "#ffffff" else flip(c)
    }
}
