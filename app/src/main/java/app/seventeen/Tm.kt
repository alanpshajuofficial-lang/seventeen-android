package app.seventeen

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The same time on every device. A stopwatch is shared as "it started at this moment", so two devices whose own clocks are a few seconds apart showed
 * different seconds. The app and the website both measure how far their clock is from the Seventeen site's clock and add that difference.
 */
object Tm {
    @Volatile private var off = 0L
    private var at = 0L; private var busy = false
    private val sc = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    fun now(): Long = System.currentTimeMillis() + off
    fun off(): Long = off
    /** a device whose clock is wrong by more than this is left alone: its day would start at another moment too */
    private const val MAX = 120000L
    fun sync(ctx: Context) {
        val sp = ctx.applicationContext.getSharedPreferences("tm", 0); if (at == 0L) off = sp.getLong("off", 0L)
        val n = android.os.SystemClock.elapsedRealtime(); if (busy || (at != 0L && n - at < 900000)) return
        busy = true
        sc.launch { try { measure()?.let { m -> at = n; off = if (Math.abs(m) > MAX) 0L else m; sp.edit().putLong("off", off).apply() } } finally { busy = false } }
    }
    /** The site answers with its time in whole seconds. Asking a few times, each time right where the second should change, narrows it down to a fraction of a second. */
    private suspend fun measure(): Long? {
        var lo = Long.MIN_VALUE / 4; var hi = Long.MAX_VALUE / 4; var ok = 0; var trip = 150L
        for (i in 0 until 9) {
            if (ok > 0) { val mid = (lo + hi) / 2; val w = 1000 - Math.floorMod(System.currentTimeMillis() + mid + trip / 2, 1000L); delay(w) }
            val t0 = System.currentTimeMillis()
            val d = try {
                val c = java.net.URL("https://progress-seventeen.netlify.app/version.json?t=$t0").openConnection() as java.net.HttpURLConnection
                c.requestMethod = "HEAD"; c.connectTimeout = 5000; c.readTimeout = 5000; c.useCaches = false; val s = c.date; c.responseCode; s
            } catch (e: Exception) { 0L }
            val t1 = System.currentTimeMillis(); if (d <= 0L) { if (ok == 0 && i > 1) return null; continue }
            if (ok == 0) { ok = 1; trip = 120; continue } // the first call also opens the connection, so its timing says little
            trip = t1 - t0; val l = d - t1; val h = d + 1000 - t0
            if (l > hi || h < lo) { lo = l; hi = h; ok = 1 } else { lo = maxOf(lo, l); hi = minOf(hi, h); ok++ }
            if (hi - lo < 80) break
        }
        return if (ok < 2 || hi - lo > 1500) null else (lo + hi) / 2
    }
}
