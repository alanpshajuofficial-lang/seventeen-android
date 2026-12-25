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
     * the colour new ink is saved in. Black and white always stay readable: on a page shown dark, black ink writes white (and is saved as real black);
     * ink nobody could see on its page (white on white, black on black) turns into the other one. Every other colour stays what was picked. The website has the same: INKO in ink.js
     */
    fun ink(c: String, bg: String, dark: Boolean): String {
        if (!Regex("^#[0-9a-fA-F]{6}$").matches(c)) return c
        fun lum(h: String): Double { val n = h.substring(1).toInt(16); return (.299 * (n shr 16) + .587 * ((n shr 8) and 255) + .114 * (n and 255)) / 255 }
        val n = c.substring(1).toInt(16); val a = intArrayOf(n shr 16, (n shr 8) and 255, n and 255); val gray = a.max() - a.min() <= 24; val l = lum(c)
        if (dark) return if (gray && l < .25) "#000000" else flip(c)
        if (!gray || !Regex("^#[0-9a-fA-F]{6}$").matches(bg)) return c
        val b = lum(bg); return if (kotlin.math.abs(l - b) < .12) (if (b > .5) "#000000" else "#ffffff") else c
    }
}
