@file:Suppress("UNCHECKED_CAST")
package app.seventeen

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import kotlin.math.max

/** true while Seventeen is on the screen */
object Fore { @Volatile var on = false }

/** A countdown timer that reached zero: it rings once, however many parts of the app notice it, and is marked as finished. */
object TimerEnd {
    private val rang = HashSet<String>(); private val busy = HashSet<String>()
    fun key(t: Map<String, Any?>) = (t["id"] as? String).orEmpty() + "@" + num(t["endAt"]).toLong()
    /** The phone that started the timer rings. Another device only steps in when that one did not finish it within 20 seconds (it may be closed). */
    fun due(t: Map<String, Any?>, dev: String): Long = num(t["endAt"]).toLong() + (if (t["dev"] == dev) 0L else 20000L)
    suspend fun run(ctx: Context, uid: String, dev: String, a: Map<String, Any?>, t: Map<String, Any?>) {
        val k = key(t); if (!busy.add(k)) return
        try {
            if (rang.add(k)) {
                val snd = (a["sound"] as? Map<String, Any?>) ?: emptyMap(); val only = (snd["only"] as? String).orEmpty(); val here = only.isEmpty() || only == dev
                if (here) Chimes.timer((snd["timer"] as? String) ?: "glass")
                val name = (t["name"] as? String)?.ifBlank { null }
                if (Fore.on) { Aurora.pulseMood(1f); Toasts.show(name?.let { "$it is done." } ?: "Timer finished.") }
                else ClockNote.finished(ctx, a, t, here)
            }
            Clocks.act(uid, dev, "finish", "timer", (t["id"] as? String).orEmpty())
        } catch (e: Exception) { busy.remove(k) }
    }
}

/**
 * Seventeen outside the app: a notification that shows the running clock, the timer's sound at the end, and focus sounds that keep playing.
 * One listener for the whole app keeps it true to the account, so a clock paused on another device leaves the notification too.
 */
object ClockNote {
    const val RUN = "clock"; const val DONE = "timerdone"
    const val PAUSE = "app.seventeen.PAUSE"; const val RESUME = "app.seventeen.RESUME"; const val RING = "app.seventeen.RING"; const val QUIET = "app.seventeen.QUIET"; const val RESET = "app.seventeen.RESET"; const val NEXT = "app.seventeen.NEXT"; const val GONE = "app.seventeen.GONE"
    const val MAIN = 17; private const val PAUSED = 18; private const val FIN = 19
    private class Item(val kind: String, val id: String, val name: String, val sub: String, val col: Int, val from: Long, val end: Long, val linked: Boolean, val total: Long = 0L, val cat: String = "") { val sig get() = "$kind|$id|$name|$sub|$from|$end|$linked|$total|$col|$cat" }

    private var ctx: Context? = null
    private var uid = ""
    private var reg: com.google.firebase.firestore.ListenerRegistration? = null
    private var auth: FirebaseAuth.AuthStateListener? = null
    private var last = ""
    private var extra = emptySet<Int>()
    private val set = HashMap<String, Long>()
    internal var starting = false
    var main: Notification? = null; private set
    var sound = false; private set
    /** which notification the service carries: the running clock, a paused one, or a finished timer */
    var mainId = MAIN; private set

    private fun nm(c: Context) = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private fun sp(c: Context) = c.getSharedPreferences("clocknote", 0)
    fun allowed(c: Context) = androidx.core.app.NotificationManagerCompat.from(c).areNotificationsEnabled()

    fun channels(c: Context) {
        nm(c).createNotificationChannel(NotificationChannel(RUN, "Running clock", NotificationManager.IMPORTANCE_LOW).apply { description = "The stopwatch or timer that is running, and focus sounds"; setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC })
        // the chime you picked in Profile is played by the app itself, so the phone adds only a buzz
        nm(c).createNotificationChannel(NotificationChannel(DONE, "Timer finished", NotificationManager.IMPORTANCE_HIGH).apply { description = "When a countdown timer ends"; setSound(null, null); enableVibration(true); vibrationPattern = longArrayOf(0, 260, 160, 260); lockscreenVisibility = Notification.VISIBILITY_PUBLIC })
    }

    /** Follow this account's clocks from now on (main thread). */
    fun watch(c0: Context, u: String) {
        val c = c0.applicationContext; ctx = c
        if (reg != null && uid == u) return
        reg?.remove(); uid = u; last = ""
        channels(c); measure(c); Tm.sync(c); Amb.init(c)
        reg = Fast.listen(Repo.acctRef(u)) { s, _ -> if (s != null && uid == u) { LiveCache.putAcct(u, s.data ?: emptyMap()); refresh() } }
        if (auth == null) auth = FirebaseAuth.AuthStateListener { if (it.currentUser == null && uid.isNotEmpty()) clear() }.also { FirebaseAuth.getInstance().addAuthStateListener(it) }
    }

    /** Logged out: nothing of this account stays behind. */
    private fun clear() {
        val c = ctx ?: return
        reg?.remove(); reg = null; hold = null; uid = ""; last = ""; Amb.stop(); main = null; sound = false
        alarms(c, emptyList()); extra.forEach { nm(c).cancel(it) }; extra = emptySet()
        nm(c).cancel(MAIN); nm(c).cancel(PAUSED); nm(c).cancel(FIN); ClockService.me?.end()
    }

    /** The app is open again: what it already shows does not need a notification. */
    fun seen(c: Context) { hold = null; nm(c).cancel(FIN); nm(c).cancel(PAUSED); refresh() }

    private fun timers(a: Map<String, Any?>) = ((a["timers"] as? List<*>) ?: emptyList<Any>()).mapNotNull { it as? Map<String, Any?> }
    private fun item(a: Map<String, Any?>, kind: String, o: Map<String, Any?>): Item {
        val cfg = parseCfg(a["cfg"]); val i = cfg.cats.indexOfFirst { it.id == o["cat"] }; val waste = cfg.wasteOn && o["cat"] == WASTE
        val goal = if (i >= 0) cfg.cats[i].name else if (waste) "Wasted" else ""
        // the goal's own colour from the app; the third goal's is almost white there, so here it is the app's green
        val col = if (i >= 0) catColor(i, cfg.cats[i].id).let { (if (it == T.List) T.Good else it).toArgb() } else if (waste) T.Waste.toArgb() else PLAIN
        return if (kind == "sw") Item("sw", "sw", goal.ifEmpty { "Stopwatch" }, if (goal.isEmpty()) "Not counting toward a goal" else "Stopwatch", col, num(o["t0"]).toLong() - num(o["base"]).toLong(), 0L, goal.isNotEmpty(), 0L, (o["cat"] as? String).orEmpty())
        else Item("timer", (o["id"] as? String).orEmpty(), (o["name"] as? String)?.ifBlank { null } ?: "Timer", if (goal.isEmpty()) "Not counting toward a goal" else "Counting toward $goal", col, 0L, num(o["endAt"]).toLong(), goal.isNotEmpty(), num(o["total"]).toLong(), (o["cat"] as? String).orEmpty())
    }

    /** Make the notification, the alarms and the background service match what is running now. */
    fun refresh() {
        val c = ctx ?: return; val a = LiveCache.acct(uid) ?: return
        val now = Tm.now(); val dev = Clocks.devId(c)
        val sw = (a["sw"] as? Map<String, Any?>) ?: emptyMap()
        val run = timers(a).filter { it["running"] == true && num(it["endAt"]) > now - 60000 && !(hold?.done == true && hold?.id == it["id"] && hold?.end == num(it["endAt"]).toLong()) }
        val list = ArrayList<Item>(); if (sw["running"] == true) list.add(item(a, "sw", sw)); run.forEach { list.add(item(a, "timer", it)) }
        list.sortByDescending { it.linked }
        if (!Fore.on) { // the Today page does this while the app is open; in the background it is asleep
            val only = ((a["sound"] as? Map<String, Any?>)?.get("only") as? String).orEmpty()
            Amb.clocks((Clocks.linked(a, sw) && sw["cat"] != WASTE) || run.any { Clocks.linked(a, it) && it["cat"] != WASTE }, only.isEmpty() || only == dev)
        }
        alarms(c, run.map { Triple((it["id"] as? String).orEmpty(), num(it["endAt"]).toLong(), TimerEnd.due(it, dev)) })
        hold?.let { o -> if (list.any { it.kind == o.kind && it.id == o.id }) hold = null } // it runs again
        sound = Amb.playing
        val o = hold
        val sig = list.joinToString(";") { it.sig } + "#" + sound + Amb.mix.joinToString { it.id } + "#" + allowed(c) + Tm.off() / 1000 + "#" + o?.at + o?.done
        val none = list.isEmpty() && !sound && o == null
        if (sig == last && (none || ClockService.me != null || starting)) return
        last = sig
        if (none) { main = null; shown = null; mainId = MAIN; extra.forEach { nm(c).cancel(it) }; extra = emptySet(); if (!starting) { ClockService.me?.end(); nm(c).cancel(MAIN); nm(c).cancel(PAUSED); nm(c).cancel(FIN) }; return }
        shown = list.firstOrNull()
        if (list.isEmpty() && !sound) { main = o!!.note(false); mainId = if (o.done) FIN else PAUSED }
        else { main = build(c, shown, sound); mainId = MAIN; if (o != null) post(c, if (o.done) FIN else PAUSED, o.note(true)) else { nm(c).cancel(PAUSED); nm(c).cancel(FIN) } }
        val more = list.drop(1).associateBy { 1000 + (it.id.hashCode() and 0xffff) }
        (extra - more.keys).forEach { nm(c).cancel(it) }; extra = more.keys.toSet()
        more.forEach { (id, x) -> post(c, id, build(c, x, false, true)) }
        val s = ClockService.me
        if (s != null) s.show()
        else if (!starting) try { starting = true; ContextCompat.startForegroundService(c, Intent(c, ClockService::class.java)) }
        catch (e: Exception) { starting = false; main?.let { post(c, mainId, if (list.isEmpty() && !sound) o!!.note(true) else build(c, shown, sound, true)) } } // the phone does not let a closed app start this: the notification alone still counts
    }

    private fun post(c: Context, id: Int, n: Notification) { try { nm(c).notify(id, n) } catch (e: Exception) { } }
    private fun open(c: Context) = PendingIntent.getActivity(c, 17, Intent(c, MainActivity::class.java).setAction("app.seventeen.CLOCK").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun tell(c: Context, action: String, kind: String = "", id: String = "", end: Long = 0L) = PendingIntent.getBroadcast(c, (action + kind + id).hashCode(), Intent(c, ClockReceiver::class.java).setAction(action).putExtra("kind", kind).putExtra("id", id).putExtra("end", end), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    // ---- the look: the app's black glass card with a glow in the goal's colour, the title in its own font (a picture, because a notification may only use the phone's fonts)
    private const val PLAIN = 0xFF9DB4FF.toInt(); private const val INK = 0xFFF4F5FA.toInt(); private const val BLACK = 0xFF08090C.toInt()
    private fun title(c: Context, t: String, dp: Float, wide: Float): android.graphics.Bitmap {
        val d = c.resources.displayMetrics.density; val h = Math.ceil((dp * d).toDouble()).toInt().coerceAtLeast(1)
        val p = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = INK; textSize = dp * d * 0.76f; try { typeface = androidx.core.content.res.ResourcesCompat.getFont(c, R.font.syne_700) } catch (e: Exception) { } }
        val s = android.text.TextUtils.ellipsize(t, p, wide * d, android.text.TextUtils.TruncateAt.END).toString()
        val b = android.graphics.Bitmap.createBitmap((p.measureText(s) + 2 * d).toInt().coerceAtLeast(1), h, android.graphics.Bitmap.Config.ARGB_8888); val f = p.fontMetrics
        android.graphics.Canvas(b).drawText(s, 0f, (h - f.descent - f.ascent) / 2f, p); return b
    }
    private fun fade(col: Int, a: Float) = (col and 0xFFFFFF) or ((a * 255).toInt() shl 24)
    /** a soft light in the middle of the card; it ends before the edges, so no box shows */
    private fun glow(col: Int): android.graphics.Bitmap {
        val w = 360; val h = 150; val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888); val cv = android.graphics.Canvas(b); val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.DITHER_FLAG)
        fun light(x: Float, y: Float, rx: Float, ry: Float, k: Int, a: Float) {
            cv.save(); cv.translate(x, y); cv.scale(rx, ry)
            p.shader = android.graphics.RadialGradient(0f, 0f, 1f, intArrayOf(fade(k, a), fade(k, a * .5f), fade(k, 0f)), floatArrayOf(0f, .5f, 1f), android.graphics.Shader.TileMode.CLAMP); cv.drawCircle(0f, 0f, 1f, p); cv.restore()
        }
        light(180f, 76f, 178f, 72f, col, .3f); return b
    }
    /** which of the colours in WaterRes */
    private fun tone(col: Int) = when (col) { T.Study.toArgb() -> 0; T.Prod.toArgb() -> 1; T.Waste.toArgb() -> 2; T.Good.toArgb() -> 3; else -> 4 }
    /** the dot at the end of the line: a light shade of the goal's colour */
    private fun light(col: Int) = androidx.core.graphics.ColorUtils.blendARGB(col or 0xFF000000.toInt(), 0xFFFFFFFF.toInt(), .62f)
    /** [f] 0..1 of the line is done. The phone itself shares out the width (see the layout), so half the time is half the line on every screen. Only the length of the water is a guess, and a careful one: the longest that surely fits. */
    private fun water(c: Context, v: RemoteViews, big: Boolean, f: Float, col: Int, still: Boolean, own: Boolean) {
        val g = f.coerceIn(.0001f, 1f); v.setFloat(R.id.n_fill, "setWeightSum", 1f / g); v.removeAllViews(R.id.n_water)
        v.setInt(R.id.n_done, "setColorFilter", if (still) androidx.core.graphics.ColorUtils.blendARGB(BLACK, col or 0xFF000000.toInt(), .62f) else col); v.setInt(R.id.n_dot, "setColorFilter", if (still) col else light(col))
        if (still) return
        val room = (10 + (inner(c, big) - (if (big) 10 else 48) - (if (own) (if (big) 28 else 20) else 0)) * g) * (if (big) 1 else 2) + 5; val i = WaterRes.LEN.indexOfLast { it <= room }.coerceAtLeast(0)
        v.addView(R.id.n_water, RemoteViews(c.packageName, (if (big) WaterRes.BIG else WaterRes.SMALL)[tone(col)][i]))
    }
    /**
     * The phone keeps more room on the left (for its icon) than on the right, and every maker does it a little differently. So the card is laid out once, unseen, with this phone's own notification frame,
     * and the difference is what [even] adds on the narrower side: what is in the middle is then in the middle of the card.
     */
    private var sides: Array<IntArray>? = null
    /** how wide what we draw is, in dp: the card without the gaps on both sides. The card's own width is a careful guess (a tablet shows a card in the middle). */
    private fun inner(c: Context, big: Boolean): Int { val d = c.resources.displayMetrics.density; val sw = c.resources.configuration.screenWidthDp; return (if (sw < 600) sw - 32 else 440) - 2 * ((gap[if (big) 1 else 0] + fake) / d).toInt() }
    private val gap = intArrayOf(0, 0); private var sidesD = 0f
    private fun measure(c: Context) {
        val d = c.resources.displayMetrics.density
        if (c.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) fake = (android.provider.Settings.Global.getInt(c.contentResolver, "s17_fake", 0) * d).toInt()
        if (sides != null && sidesD == d) return // again when the display size is changed in the settings
        sidesD = d; val new = Build.VERSION.SDK_INT >= 31; val o = arrayOf(intArrayOf(if (new) (4 * d).toInt() else 0, 0), intArrayOf(0, if (new) (36 * d).toInt() else 0)); sides = o; gap[0] = ((if (new) 56 else 16) * d).toInt(); gap[1] = ((if (new) 52 else 16) * d).toInt()
        // Samsung (One UI 7 and later) puts the app's own big icon on the left: 72 there, 16 on the right, seen on a real phone. Used when the frame below does not say so itself.
        val sam = Build.MANUFACTURER.equals("samsung", true) && try { Build.VERSION::class.java.getField("SEM_PLATFORM_INT").getInt(null) >= 160000 } catch (e: Throwable) { false }
        for (k in 0..1) try {
            val n = base(c, RUN, "Seventeen", "").setOngoing(true).setCustomContentView(RemoteViews(c.packageName, R.layout.note_clock)).setCustomBigContentView(RemoteViews(c.packageName, R.layout.note_clock_big)).build()
            @Suppress("DEPRECATION") val t = Notification.Builder.recoverBuilder(c, n).let { if (k == 0) it.createContentView() else it.createBigContentView() }
            val w = (400 * d).toInt(); val all = t.apply(c, android.widget.FrameLayout(c)); all.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); all.layout(0, 0, w, all.measuredHeight)
            val box = all.findViewById<View>(R.id.n_box) ?: continue; var l = 0; var p: View? = box; while (p != null && p !== all) { l += p.left; p = p.parent as? View }
            val e = w - l - box.width; if (sam && l < 60 * d) l = (72 * d).toInt()
            if (box.width > w / 2 && l >= 0 && e >= 0) { o[k] = intArrayOf(max(0, e - l), max(0, l - e)); gap[k] = max(l, e) }
        } catch (e: Throwable) { android.util.Log.w("app.seventeen", "notification sides", e) }
        android.util.Log.i("app.seventeen", "notification sides ${o[0].toList()} ${o[1].toList()} gaps ${gap.toList()} density $d")
    }
    private var fake = 0 // only in test builds: pretend the phone keeps this much more on both sides, like a Samsung
    private fun even(v: RemoteViews, big: Boolean) { sides?.get(if (big) 1 else 0)?.let { v.setViewPadding(R.id.n_box, it[0] + fake, 0, it[1] + fake, 0) } }

    /** a round button: lit from above in the goal's colour with a soft shine around it, or dark glass with a rim. The picture is [dp] wide; the shine of a filled one takes [rim] of it on each side. */
    private fun button(c: Context, icon: Int, col: Int, full: Boolean, dp: Int, rim: Int): android.graphics.Bitmap {
        val d = c.resources.displayMetrics.density; val n = (dp * d).toInt(); val b = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888); val cv = android.graphics.Canvas(b); val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.DITHER_FLAG); val m = n / 2f; val r = m - rim * d
        val clamp = android.graphics.Shader.TileMode.CLAMP; val solid = col or 0xFF000000.toInt()
        if (rim > 0) { p.shader = android.graphics.RadialGradient(m, m, m, intArrayOf(fade(col, .5f), fade(col, .5f), fade(col, 0f)), floatArrayOf(0f, r / m * .97f, 1f), clamp); cv.drawCircle(m, m, m, p) }
        p.shader = if (full) android.graphics.LinearGradient(0f, m - r, 0f, m + r, intArrayOf(light(col), solid, solid), floatArrayOf(0f, .55f, 1f), clamp) else android.graphics.LinearGradient(0f, 0f, 0f, n.toFloat(), fade(col, .26f), fade(col, .08f), clamp)
        cv.drawCircle(m, m, r, p); p.shader = null
        if (!full) { p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = d; p.shader = android.graphics.LinearGradient(0f, 0f, 0f, n.toFloat(), fade(col, .6f), fade(col, .24f), clamp); cv.drawCircle(m, m, r - d / 2, p) }
        ContextCompat.getDrawable(c, icon)?.mutate()?.let { val q = (m - r * .47f).toInt(); it.setBounds(q, q, n - q, n - q); it.setTint(if (full) BLACK else light(col)); it.draw(cv) }
        return b
    }
    private class Btn(val word: String, val icon: Int, val act: PendingIntent)
    private fun put(c: Context, v: RemoteViews, id: Int, b: Btn?, col: Int, full: Boolean, dp: Int) {
        v.setViewVisibility(id, if (b != null) View.VISIBLE else View.GONE); when (id) { R.id.n_reset -> R.id.g_reset; R.id.n_next -> R.id.g_next; R.id.n_quiet -> R.id.g_quiet; else -> 0 }.let { if (it != 0) v.setViewVisibility(it, if (b != null) View.VISIBLE else View.GONE) }; if (b == null) return
        v.setImageViewBitmap(id, button(c, b.icon, col, full, dp, if (dp > 60) 4 else 0)); v.setContentDescription(id, b.word); v.setOnClickPendingIntent(id, b.act)
    }

    /** [still]: a time that stands still (paused). [bar]: how full the line is and what stands under it, or null for no line. [own]: draw the black card itself, because the phone only lets a running clock colour the whole notification. */
    private fun card(c: Context, big: Boolean, title: String, sub: String, col: Int, x: Item?, still: String?, bar: Level?, go: Btn?, reset: Btn?, next: Btn?, quiet: Boolean, own: Boolean): RemoteViews {
        val v = RemoteViews(c.packageName, if (big) R.layout.note_clock_big else R.layout.note_clock); val d = c.resources.displayMetrics.density; measure(c); even(v, big)
        if (own) { v.setInt(R.id.n_root, "setBackgroundResource", R.drawable.note_card); val a = (14 * d).toInt(); v.setViewPadding(R.id.n_in, a, if (big) a else 0, if (big) a else (6 * d).toInt(), if (big) a else 0) }
        if (still == null) { v.removeAllViews(R.id.n_light); v.addView(R.id.n_light, RemoteViews(c.packageName, WaterRes.GLOW[tone(col)])) } else v.setImageViewBitmap(R.id.n_glow, glow(col))
        // everything is sized by the room there is, so nothing is cut on a narrow phone
        val room = inner(c, big) - (if (big) 0 else 48) - (if (own) (if (big) 28 else 20) else 0); val chars = still?.length ?: if (x == null) 0 else clk(Math.abs(Tm.now() - (if (x.kind == "timer") x.end else x.from)) / 1000).length
        val size = if (!big) (if (chars > 5) 20f else 23f) else if (chars > 5) (if (room >= 330) 38f else if (room >= 260) 30f else 26f) else if (room >= 260) 38f else 32f
        for (id in intArrayOf(R.id.n_clock, R.id.n_still)) v.setTextViewTextSize(id, android.util.TypedValue.COMPLEX_UNIT_DIP, size)
        val left = room - (if (chars == 0) 0f else 10 + size * (if (chars > 7) 4.3f else if (chars > 5) 3.7f else 2.7f)); val tall = if (!big) 19f else if (room >= 260) 24f else 21f
        v.setImageViewBitmap(R.id.n_title, title(c, title, tall, left)); v.setContentDescription(R.id.n_title, title)
        v.setTextViewText(R.id.n_sub, if (left > 135) sub else sub.replace("Not counting toward a goal", "No goal").replace("Counting toward ", "Toward "))
        v.setViewVisibility(R.id.n_clock, if (x != null && still == null) View.VISIBLE else View.GONE); v.setViewVisibility(R.id.n_still, if (still != null) View.VISIBLE else View.GONE)
        v.setTextColor(R.id.n_clock, col); v.setTextColor(R.id.n_still, fade(col, .62f))
        if (still != null) v.setTextViewText(R.id.n_still, still)
        else if (x != null) { // the phone itself moves the seconds, so this costs no battery
            val now = Tm.now(); val er = SystemClock.elapsedRealtime()
            v.setChronometerCountDown(R.id.n_clock, x.kind == "timer"); v.setChronometer(R.id.n_clock, if (x.kind == "timer") er + (x.end - now) else er - (now - x.from), null, true)
        }
        v.setViewVisibility(if (big) R.id.n_bar else R.id.n_tank, if (bar != null) View.VISIBLE else View.GONE); if (bar != null) water(c, v, big, bar.f, col, still != null, own)
        if (big && bar != null) { // under the line: how much has gone, and the whole
            v.setViewVisibility(R.id.n_gone, if (bar.gone >= 0) View.VISIBLE else View.GONE); v.setViewVisibility(R.id.n_from, if (bar.gone >= 0) View.GONE else View.VISIBLE)
            if (bar.gone >= 0) v.setChronometer(R.id.n_gone, SystemClock.elapsedRealtime() - bar.gone, null, true) else v.setTextViewText(R.id.n_from, bar.from)
            v.setTextViewText(R.id.n_to, bar.to)
        }
        if (!big) v.setViewPadding(R.id.n_top, 0, 0, 0, if (bar != null) (14 * d).toInt() else 0)
        val mute = if (quiet) Btn("Stop sound", R.drawable.ic_note_mute, tell(c, QUIET)) else null
        if (big) {
            put(c, v, R.id.n_reset, reset, col, false, 44); put(c, v, R.id.n_go, go ?: mute, col, true, 62); put(c, v, R.id.n_next, next, col, false, 44); put(c, v, R.id.n_quiet, if (go != null) mute else null, col, false, 44)
        } else put(c, v, R.id.n_go, go ?: mute, col, true, 36)
        return v
    }
    private fun base(c: Context, ch: String, title: String, sub: String) = NotificationCompat.Builder(c, ch).setSmallIcon(R.drawable.ic_note_logo).setContentTitle(title).setContentText(sub).setColor(BLACK).setColorized(true).setShowWhen(false).setContentIntent(open(c)).setVisibility(NotificationCompat.VISIBILITY_PUBLIC).setStyle(NotificationCompat.DecoratedCustomViewStyle()).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
    private fun reset(c: Context, x: Item) = Btn("Reset", R.drawable.ic_note_reset, tell(c, RESET, x.kind, x.id))

    // today, for the stopwatch: its water rises toward the goal of the day
    private var day: Map<String, Any?>? = null; private var dayK = ""
    private suspend fun readDay() {
        val u = uid; val k = todayKey(); if (u.isEmpty()) return
        val d = if (Fore.on && LiveCache.hasDay(u, k)) LiveCache.day(u, k) else try { Fast.read(Repo.dayRef(u, k)).data } catch (e: Exception) { null }
        if (d != null || dayK != k) { day = d; dayK = k }
    }
    /** How full the line is, always the true share. [sub]: the same in words, for the small card. [from] and [to]: what stands under the two ends; [gone]: milliseconds that go on counting there, instead of [from]. */
    private class Level(val f: Float, val sub: String, val from: String, val to: String, val gone: Long = -1L)
    private fun clk(s: Long) = if (s >= 3600) hms(s).removePrefix("0") else hms(s).substring(3)
    /** A timer: how much of it has gone. A stopwatch: today's time on that goal; for wasted time, how much of the free time is used; with no goal, the running hour. [still]: a paused clock's time (gone or left) in seconds. */
    private fun level(x: Item, still: Long = -1L): Level {
        val now = Tm.now()
        if (x.kind == "timer") { val all = x.total * 1000; val gone = (if (still >= 0) all - still * 1000 else all - (x.end - now)).coerceIn(0L, all); return Level(if (all > 0) gone.toFloat() / all else 1f, x.sub, clk(gone / 1000), clk(x.total), if (still >= 0) -1L else gone) }
        val a = LiveCache.acct(uid)
        if (!x.linked || a == null) { val e = (if (still >= 0) still * 1000 else now - x.from).coerceAtLeast(0L).mod(3600000L); return Level(e / 3600000f, x.sub, "${e / 60000}m of this hour", "1h") }
        val k = todayKey(); val cfg = cfgAt(a, k, k); val b = breakdownAt(Clocks.withLive(if (dayK == k) day else null, a, k, now), cfg, now)
        if (x.cat == WASTE) { val free = cfg.rule.start; val t = fmtHM(b.wasted); return if (b.wasted < free * HOUR) Level((b.wasted / (free * HOUR)).toFloat(), t + " of " + fmtH(free) + " before points come off", "$t today", fmtH(free) + " free") else Level(1f, "$t today, points are coming off", "$t today", "points coming off") }
        val p = b.parts.firstOrNull { it.id == x.cat } ?: return Level(0f, x.sub, "", ""); val t = fmtHM(p.ms); val h = fmtH(p.target / HOUR)
        return if (p.ms < p.target) Level((p.ms / p.target).toFloat(), "$t of $h today", "$t today", "$h goal") else Level(1f, "$t today, goal reached", "$t today", "$h goal reached")
    }

    private fun build(c: Context, x: Item?, snd: Boolean, own: Boolean = false): Notification {
        val lv = x?.let { level(it) }
        val title = x?.name ?: "Focus sounds"; val sub = lv?.sub ?: Amb.mix.joinToString(", ") { Amb.nameOf(it.id) }; val col = x?.col ?: PLAIN
        val go = if (x != null) Btn("Pause", R.drawable.ic_note_pause, tell(c, PAUSE, x.kind, x.id)) else null; val rs = x?.let { reset(c, it) }; val nx = x?.let { Btn("Next goal", R.drawable.ic_note_next, tell(c, NEXT, it.kind, it.id)) }
        return base(c, RUN, title, sub).setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setCustomContentView(card(c, false, title, sub, col, x, null, lv, go, null, null, snd, own)).setCustomBigContentView(card(c, true, title, x?.sub ?: sub, col, x, null, lv, go, rs, nx, snd, own)).build()
    }
    /** What the service shows until the account has been read. */
    fun waiting(c: Context): Notification { channels(c); return base(c, RUN, "Seventeen", "Checking your clocks").setSilent(true).setCustomContentView(card(c, false, "Seventeen", "Checking your clocks", PLAIN, null, null, null, null, null, null, false, false)).build() }

    private var shown: Item? = null
    /** The water rises while someone can see it. Returns how long to wait for the next step, or 0 when nothing runs. */
    fun step(c: Context): Long {
        val o = hold; if (o != null && SystemClock.elapsedRealtime() - o.at > 900000) { hold = null; if (mainId != MAIN) { last = ""; main = null; shown = null; ClockService.me?.end(o.done) }; return 0L }
        val x = shown ?: return 0L
        if ((c.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive && (x.kind != "timer" || Tm.now() < x.end)) AppScope.s.launch {
            if (x.kind == "sw") readDay()
            if (shown === x && ClockService.me != null) { main = build(c, x, sound); ClockService.me?.show() }
        }
        return if (x.kind == "timer") (x.total * 10).coerceIn(3000L, 15000L) else 15000L
    }

    /**
     * A card that stays after the clock stopped: paused from the notification (with a button to go on), or a timer that is done. It stays up to 15 minutes, until it is swiped away or the app is opened.
     * The service carries it, like a paused song, because only then may it be black from edge to edge.
     */
    private class Hold(val done: Boolean, val kind: String, val id: String, val end: Long, val note: (Boolean) -> Notification) { val at = SystemClock.elapsedRealtime() }
    private var hold: Hold? = null
    fun drop() { hold = null; refresh() }

    /** Paused from the notification. */
    suspend fun paused(c: Context, u: String, kind: String, id: String) {
        val a = Fast.read(Repo.acctRef(u)).data ?: return
        val o = (if (kind == "sw") a["sw"] as? Map<String, Any?> else timers(a).firstOrNull { it["id"] == id }) ?: return
        if (o["running"] == true || Fore.on) return
        val x = item(a, kind, o); val s = if (kind == "sw") (num(o["base"]) / 1000).toLong() else Math.ceil(num(o["left"])).toLong()
        val time = clk(s); val go = Btn("Resume", R.drawable.ic_note_play, tell(c, RESUME, kind, id))
        if (kind == "sw") readDay()
        val f = level(x, s)
        hold = Hold(false, kind, id, 0L) { own -> base(c, RUN, x.name, "Paused at $time").setSilent(true).setAutoCancel(true).setDeleteIntent(tell(c, GONE))
            .setCustomContentView(card(c, false, x.name, "Paused", x.col, x, time, f, go, null, null, false, own)).setCustomBigContentView(card(c, true, x.name, "Paused", x.col, x, time, f, go, reset(c, x), Btn("Next goal", R.drawable.ic_note_next, tell(c, NEXT, kind, id)), false, own)).build() }
        refresh()
    }

    fun finished(c: Context, a: Map<String, Any?>, t: Map<String, Any?>, loud: Boolean) {
        channels(c); val x = item(a, "timer", t); val tot = num(t["total"]) * 1000
        val title = (t["name"] as? String)?.ifBlank { null }?.let { "$it is done" } ?: "Timer finished"
        val sub = (if (tot >= MINUTE) fmtHM(tot) else "${(tot / 1000).toInt()}s") + (if (x.linked) ", " + x.sub.replace("Counting", "counted") else "")
        val full = Level(1f, "", clk(x.total), clk(x.total))
        val go = Btn("Start again", R.drawable.ic_note_play, tell(c, RESUME, "timer", x.id))
        hold = Hold(true, "timer", x.id, num(t["endAt"]).toLong()) { own ->
            val small = card(c, false, title, sub, x.col, null, null, full, go, null, null, false, own)
            base(c, if (loud) DONE else RUN, title, sub).setAutoCancel(true).setDeleteIntent(tell(c, GONE)).setCategory(NotificationCompat.CATEGORY_ALARM).setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCustomContentView(small).setCustomHeadsUpContentView(small).setCustomBigContentView(card(c, true, title, sub, x.col, null, null, full, go, null, null, false, own)).build() }
        refresh()
    }

    /** The next goal, like two taps on the clock at the top of the app. A clock that counts toward nothing starts with the first goal. */
    suspend fun next(u: String, dev: String, a: Map<String, Any?>, kind: String, id: String) {
        val o = (if (kind == "sw") a["sw"] as? Map<String, Any?> else timers(a).firstOrNull { it["id"] == id }) ?: return
        val cfg = parseCfg(a["cfg"]); val all = cfg.cats.map { it.id } + (if (cfg.wasteOn) listOf(WASTE) else emptyList()); val to = all[(all.indexOf(o["cat"]) + 1) % all.size]
        if (o["running"] == true) { if (kind == "sw") Clocks.act(u, dev, "start", "sw", "sw", to) else ClockOps.setCat(u, dev, id, to, true); return }
        // paused: it stays paused, only its goal changes
        if (kind == "sw") Clocks.act(u, dev, "goal", "sw", "sw", to) else ClockOps.setCat(u, dev, id, to, false)
        ctx?.let { paused(it, u, kind, id) }
    }

    /** The phone wakes Seventeen at the exact end of each timer, even when the app was closed or the screen is off. */
    private fun alarms(c: Context, l: List<Triple<String, Long, Long>>) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val had = sp(c).getStringSet("al", emptySet())!!; val ids = l.map { it.first }.toSet()
        (had + set.keys - ids).forEach { am.cancel(tell(c, RING, "timer", it)); set.remove(it) }
        for ((id, end, due) in l) {
            val at = System.currentTimeMillis() + max(0L, due - Tm.now()); if (set[id]?.let { Math.abs(it - at) < 150 } == true) continue
            val p = tell(c, RING, "timer", id, end)
            try { if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p); set[id] = at } catch (e: Exception) { }
        }
        if (had != ids) sp(c).edit().putStringSet("al", ids).apply()
    }

    /** The account as it is now, for a phone that may have been asleep: asked for a moment, then what the phone remembers. */
    suspend fun latest(u: String): Map<String, Any?>? =
        try { withTimeout(1500) { Repo.acctRef(u).get(com.google.firebase.firestore.Source.SERVER).await() }.data } catch (e: Exception) { try { Fast.read(Repo.acctRef(u)).data } catch (x: Exception) { null } }
}

/** Keeps Seventeen awake while a clock runs or a focus sound plays, and carries the notification. */
class ClockService : Service() {
    companion object { var me: ClockService? = null }
    private var lock: android.os.PowerManager.WakeLock? = null
    private val h = android.os.Handler(android.os.Looper.getMainLooper())
    private val beat = object : Runnable { override fun run() { if (me !== this@ClockService) return; val w = ClockNote.step(this@ClockService); h.postDelayed(this, if (w > 0) w else 10000L) } }
    override fun onBind(i: Intent?): IBinder? = null
    fun show() {
        val n = ClockNote.main ?: ClockNote.waiting(this)
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(ClockNote.mainId, n, if (ClockNote.sound) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else if (Build.VERSION.SDK_INT >= 29) startForeground(ClockNote.mainId, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(ClockNote.mainId, n)
        } catch (e: Exception) { android.util.Log.w("app.seventeen", "clock service", e) }
        // focus sounds are made live, so the processor must stay awake while they play with the screen off
        if (ClockNote.sound && lock == null) lock = (getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "seventeen:sound").apply { setReferenceCounted(false); acquire(12 * 3600000L) }
        if (!ClockNote.sound) { try { lock?.release() } catch (e: Exception) { }; lock = null }
    }
    override fun onStartCommand(i: Intent?, f: Int, s: Int): Int {
        me = this; show(); ClockNote.starting = false; h.removeCallbacks(beat); h.postDelayed(beat, 700)
        val u = FirebaseAuth.getInstance().currentUser?.uid
        if (u == null) { end(); return START_NOT_STICKY }
        ClockNote.watch(this, u)
        if (ClockNote.main == null && LiveCache.acct(u) != null) { ClockNote.refresh(); if (ClockNote.main == null) { end(); return START_NOT_STICKY } }
        return START_STICKY
    }
    /** [keep]: the message that a timer is done stays in the list */
    fun end(keep: Boolean = false) { me = null; h.removeCallbacks(beat); try { lock?.release() } catch (e: Exception) { }; lock = null; stopForeground(if (keep) STOP_FOREGROUND_DETACH else STOP_FOREGROUND_REMOVE); stopSelf() }
    override fun onDestroy() { h.removeCallbacks(beat); if (me === this) me = null; try { lock?.release() } catch (e: Exception) { }; lock = null; super.onDestroy() }
}

/** The notification's buttons and the end of a timer. */
class ClockReceiver : BroadcastReceiver() {
    override fun onReceive(c0: Context, i: Intent) {
        val c = c0.applicationContext; val act = i.action ?: return
        if (act == ClockNote.QUIET) { Amb.stop(); ClockNote.refresh(); return }
        if (act == ClockNote.GONE) { ClockNote.drop(); return }
        val u = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val kind = i.getStringExtra("kind").orEmpty(); val id = i.getStringExtra("id").orEmpty(); val end = i.getLongExtra("end", 0L)
        val dev = Clocks.devId(c); val done = goAsync()
        AppScope.s.launch {
            try {
                ClockNote.watch(c, u)
                withTimeout(20000) {
                    when (act) {
                        ClockNote.PAUSE -> { Clocks.act(u, dev, "pause", kind, id); ClockNote.paused(c, u, kind, id); delay(400) }
                        ClockNote.RESUME -> { Clocks.act(u, dev, "start", kind, id); delay(400) }
                        ClockNote.RESET -> { if (kind == "sw") Clocks.act(u, dev, "reset", "sw", "sw") else ClockOps.resetTimer(u, dev, id); ClockNote.drop(); delay(400) }
                        ClockNote.NEXT -> { ClockNote.latest(u)?.let { ClockNote.next(u, dev, it, kind, id) }; delay(400) }
                        ClockNote.RING -> if (!Fore.on) { // with the app open, the app itself rings
                            val a = ClockNote.latest(u); val t = ((a?.get("timers") as? List<*>) ?: emptyList<Any>()).mapNotNull { it as? Map<String, Any?> }.firstOrNull { it["id"] == id }
                            // paused, reset or already finished somewhere else: stay quiet
                            if (a != null && t != null && t["running"] == true && num(t["endAt"]).toLong() == end) { TimerEnd.run(c, u, dev, a, t); delay(4500) }
                        }
                    }
                }
            } catch (e: Exception) { android.util.Log.w("app.seventeen", "clock button", e) } finally { try { done.finish() } catch (e: Exception) { } }
        }
    }
}
