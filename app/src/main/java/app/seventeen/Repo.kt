@file:Suppress("UNCHECKED_CAST")
package app.seventeen

import org.json.JSONObject
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** Name -> private account id, exactly as the website does it. */
fun slugFor(name: String): String {
    val norm = name.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
    val h = MessageDigest.getInstance("SHA-256").digest("seventeen:$norm".toByteArray(Charsets.UTF_8))
    return "a" + h.joinToString("") { "%02x".format(it) }.take(32)
}

@Suppress("UNCHECKED_CAST")
private fun mapOf2(v: Any?): MutableMap<String, Any?> = (v as? Map<String, Any?>)?.toMutableMap() ?: mutableMapOf()

private fun tally(v: Any?, neg: Boolean = false): MutableMap<String, Long> {
    val out = mutableMapOf<String, Long>()
    mapOf2(v).forEach { (k, x) -> val n = num(x).roundToLong(); if (n > 0 || (neg && n != 0L)) out[k] = n }
    return out
}

private fun runSum(rn: Map<String, Any?>): MutableMap<String, Long> {
    val o = mutableMapOf<String, Long>()
    rn.values.forEach { r ->
        val l = r as? List<*> ?: return@forEach
        if (l.size >= 3) { val c = l[0] as? String ?: return@forEach; o[c] = (o[c] ?: 0L) + (num(l[2]) - num(l[1])).roundToLong() }
    }
    return o
}

/** The two parts of a day's hours: non-clock (t0, k0) and the timer runs (rn). t and ck are worked out from them, like the website's refit. */
class DayParts(val t0: MutableMap<String, Long>, val k0: MutableMap<String, Long>, val rn: MutableMap<String, Any?>) {
    fun t(): Map<String, Long> { val rs = runSum(rn); val o = mutableMapOf<String, Long>(); (t0.keys + rs.keys).forEach { k -> val v = max(0L, (t0[k] ?: 0L) + (rs[k] ?: 0L)); if (v > 0) o[k] = v }; return o }
    fun ck(): Map<String, Long> { val rs = runSum(rn); val o = mutableMapOf<String, Long>(); (k0.keys + rs.keys).forEach { k -> val v = max(0L, (k0[k] ?: 0L) + (rs[k] ?: 0L)); if (v > 0) o[k] = v }; return o }
}

/** Read the parts from a stored day: line for line the website's cleanDay, so both always count the same hours (checked by ScoreTest on every build). */
fun partsOf(d: Map<String, Any?>?): DayParts {
    val dd = d ?: emptyMap()
    val rn = mapOf2(dd["rn"])
    val rs = runSum(rn)
    val tIn = tally(dd["t"]); val kIn = tally(dd["ck"])
    val t0: MutableMap<String, Long>; val k0: MutableMap<String, Long>
    if (dd["t0"] is Map<*, *>) {
        t0 = tally(dd["t0"], true); k0 = tally(dd["k0"], true)
        // tv 2: t and ck are only a copy. A copy that is behind must never take hours away.
        if (num(dd["tv"]) < 2) {
            if (dd["t"] is Map<*, *>) (tIn.keys.toList() + t0.keys.toList() + rs.keys.toList()).forEach { k ->
                val der = max(0L, (t0[k] ?: 0L) + (rs[k] ?: 0L)); val cur = tIn[k] ?: 0L
                if (abs(cur - der) > 1) t0[k] = (t0[k] ?: 0L) + (cur - der)
            }
            if (dd["ck"] is Map<*, *>) (kIn.keys.toList() + k0.keys.toList() + rs.keys.toList()).forEach { k ->
                val der = max(0L, (k0[k] ?: 0L) + (rs[k] ?: 0L)); val cur = kIn[k] ?: 0L
                if (abs(cur - der) > 1) k0[k] = (k0[k] ?: 0L) + (cur - der)
            }
        }
    } else {
        t0 = mutableMapOf(); k0 = mutableMapOf()
        tIn.forEach { (k, v) -> val x = v - (rs[k] ?: 0L); if (x != 0L) t0[k] = x }
        kIn.forEach { (k, v) -> val x = v - (rs[k] ?: 0L); if (x != 0L) k0[k] = x }
    }
    // Clock hours outside any run can never be below zero. When they are, a copy that was behind took a run's minutes away: they are given back.
    for (k in k0.keys.toList()) { val v = k0[k] ?: 0L; if (v < 0) { t0[k] = (t0[k] ?: 0L) - v; k0[k] = 0L } }
    t0.entries.removeAll { it.value == 0L }; k0.entries.removeAll { it.value == 0L }
    return DayParts(t0, k0, rn)
}

/** The same day with these parts, as it is stored and as the score reads it. */
fun DayParts.into(d: Map<String, Any?>?): MutableMap<String, Any?> { val m = (d ?: emptyMap()).toMutableMap(); m["t0"] = t0; m["k0"] = k0; m["rn"] = rn; m["t"] = t(); m["ck"] = ck(); m["tv"] = 2L; return m }

/** Work the user started with a tap is finished even if he leaves the page in the same moment. */
object AppScope { val s = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate) }
/** One change at a time: two quick taps must not both start from the same old number. */
object SaveLock { val day = kotlinx.coroutines.sync.Mutex(); val acct = kotlinx.coroutines.sync.Mutex(); val board = kotlinx.coroutines.sync.Mutex() }

/** Today counts as a no-cheat day before it exists when "No-cheat by default" is on (website dayLocked). */
fun dayLocked(acct: Map<String, Any?>?, key: String, d: Map<String, Any?>?): Boolean =
    if (d != null) d["nc"] == true else key == todayKey() && acct?.get("setupDone") == true && acct["ncDefault"] == true
/** Goals and penalty rules lock once a no-cheat day has real hours or a plan in it (website rulesLocked). */
fun rulesLocked(d: Map<String, Any?>?): Boolean = d != null && d["nc"] == true && (d["ncx"] == true || partsOf(d).t().values.sum() > 0 || ((d["plan"] as? Map<*, *>)?.get("tasks") as? List<*>)?.isNotEmpty() == true)

object Repo {
    private val db get() = FirebaseFirestore.getInstance()
    fun acctRef(uid: String) = db.collection("users").document(uid)
    fun dayRef(uid: String, key: String) = acctRef(uid).collection("days").document(key)

    private fun freshDay(key: String, p: DayParts, acct: Map<String, Any?>, plan: Map<String, Any?>?): MutableMap<String, Any?> {
        val m = mutableMapOf<String, Any?>("key" to key, "t" to p.t(), "ck" to p.ck(), "t0" to p.t0, "k0" to p.k0, "rn" to p.rn, "tv" to 2L)
        if (key == todayKey() && acct["setupDone"] == true && acct["ncDefault"] == true) m["nc"] = true
        if (plan != null) m["plan"] = plan
        return m
    }

    /** Save the hours of one run (start to end) into a day. The run keeps the same name while it grows, so saving it again never counts it twice. */
    suspend fun upsertRun(uid: String, acct: Map<String, Any?>, dayKey: String, runKey: String, cat: String, a: Long, b: Long) {
        val ref = dayRef(uid, dayKey)
        SaveLock.day.withLock {
            val snap = Fast.read(ref)
            val d = snap.data
            val p = partsOf(d)
            val cur = p.rn[runKey] as? List<*>
            val na = if (cur != null && cur.size >= 3) min(num(cur[1]).roundToLong(), a) else a
            val nb = if (cur != null && cur.size >= 3) max(num(cur[2]).roundToLong(), b) else b
            p.rn[runKey] = listOf(cat, na, nb)
            // only this run is written (t and ck are a copy): what another device saved meanwhile stays
            if (snap.exists() && num(d?.get("tv")) >= 2) Fast.update(ref, FieldPath.of("rn", runKey), p.rn[runKey], FieldPath.of("t"), p.t(), FieldPath.of("ck"), p.ck())
            else if (snap.exists()) Fast.update(ref, FieldPath.of("rn", runKey), p.rn[runKey], FieldPath.of("t0"), p.t0, FieldPath.of("k0"), p.k0, FieldPath.of("t"), p.t(), FieldPath.of("ck"), p.ck(), FieldPath.of("tv"), 2L)
            else Fast.set(ref, freshDay(dayKey, p, acct, null))
        }
    }

    /** Add (or take away) hours by hand, which goes into the non-clock part of the day. */
    suspend fun addMillis(uid: String, acct: Map<String, Any?>, dayKey: String, cat: String, delta: Long) {
        val ref = dayRef(uid, dayKey)
        SaveLock.day.withLock {
            val snap = Fast.read(ref)
            val d = snap.data
            if (dayLocked(acct, dayKey, d)) throw IllegalStateException("This day is locked (no-cheat).")
            val p = partsOf(d)
            val v = max(0L, (p.t0[cat] ?: 0L) + delta)
            if (v > 0) p.t0[cat] = v else p.t0.remove(cat)
            if (snap.exists()) Fast.update(ref, FieldPath.of("t0"), p.t0, FieldPath.of("k0"), p.k0, FieldPath.of("t"), p.t(), FieldPath.of("ck"), p.ck(), FieldPath.of("tv"), 2L)
            else Fast.set(ref, freshDay(dayKey, p, acct, null))
        }
    }

    /** Sets the day's total hours for some goals (what the website's Log a day / Edit day sheet does). Clock runs stay; the hand part is adjusted to reach the total. */
    suspend fun setTotals(uid: String, acct: Map<String, Any?>, dayKey: String, totals: Map<String, Long>) {
        val ref = dayRef(uid, dayKey)
        SaveLock.day.withLock {
            val snap = Fast.read(ref)
            val d = snap.data
            if (dayLocked(acct, dayKey, d)) throw IllegalStateException("This day is locked (no-cheat).")
            val p = partsOf(d)
            val rs = runSum(p.rn)
            totals.forEach { (cat, ms) -> val v = max(0L, ms) - (rs[cat] ?: 0L); if (v != 0L) p.t0[cat] = v else p.t0.remove(cat) }
            if (snap.exists()) Fast.update(ref, FieldPath.of("t0"), p.t0, FieldPath.of("k0"), p.k0, FieldPath.of("t"), p.t(), FieldPath.of("ck"), p.ck(), FieldPath.of("tv"), 2L)
            else Fast.set(ref, freshDay(dayKey, p, acct, null))
        }
    }

    suspend fun deleteDay(uid: String, dayKey: String) { dayRef(uid, dayKey).delete().await() }

    /** Turns no-cheat on for the day: hand-added hours are removed, only clock time stays. */
    suspend fun setNoCheat(uid: String, acct: Map<String, Any?>, dayKey: String) {
        val ref = dayRef(uid, dayKey)
        var win: List<Any?>? = null
        SaveLock.day.withLock {
            val snap = Fast.read(ref)
            val d = snap.data
            if (d?.get("nc") != true) {
                val p = partsOf(d)
                val c = parseCfg(acct["cfg"]); val before = trackedIn(p.t(), c)
                p.t0.clear(); p.t0.putAll(p.k0)
                // the idle window remembers how much was tracked when it opened: that number shrinks with the removed hours, like on the website
                val w = d?.get("win") as? List<*>
                if (w != null && w.size >= 3) { val after = trackedIn(p.t(), c); val n = max(0.0, min(num(w[2]) - max(0.0, before - after), after)).roundToLong(); if (n != num(w[2]).toLong()) win = w.mapIndexed { i, v -> if (i == 2) n else v } }
                if (snap.exists()) Fast.update(ref, FieldPath.of("t0"), p.t0, FieldPath.of("k0"), p.k0, FieldPath.of("t"), p.t(), FieldPath.of("ck"), p.ck(), FieldPath.of("tv"), 2L, FieldPath.of("nc"), true, FieldPath.of("ncx"), true, *(win?.let { arrayOf<Any?>(FieldPath.of("win"), it) } ?: emptyArray<Any?>()))
                else { val m = freshDay(dayKey, p, acct, null); m["nc"] = true; m["ncx"] = true; Fast.set(ref, m) }
            }
        }
    }

    /** Change the checklist of a day. The change is applied to the newest copy in the cloud, in one step. */
    suspend fun changePlan(uid: String, acct: Map<String, Any?>, dayKey: String, f: (MutableMap<String, Any?>, MutableList<MutableMap<String, Any?>>) -> Unit) {
        val ref = dayRef(uid, dayKey)
        SaveLock.day.withLock {
            val snap = Fast.readNow(ref)
            val d = snap.data
            val was = d?.get("plan") as? Map<*, *>
            val plan = mapOf2(d?.get("plan"))
            if (plan.isEmpty()) { plan["locked"] = false; plan["at"] = 0L }
            val tasks = ((plan["tasks"] as? List<*>) ?: emptyList<Any>()).map { mapOf2(it) }.toMutableList()
            f(plan, tasks)
            plan["tasks"] = tasks
            // the lock is only written when it was changed here, so a plan locked on another device a moment ago stays locked
            if (snap.exists() && was != null) {
                val more = ArrayList<Any?>()
                if (plan["locked"] != was["locked"]) { more.add(FieldPath.of("plan", "locked")); more.add(plan["locked"]) }
                if (plan["at"] != was["at"]) { more.add(FieldPath.of("plan", "at")); more.add(plan["at"]) }
                Fast.update(ref, FieldPath.of("plan", "tasks"), tasks, *more.toTypedArray())
            }
            else if (snap.exists()) Fast.update(ref, FieldPath.of("plan"), plan)
            else Fast.set(ref, freshDay(dayKey, partsOf(null), acct, plan))
        }
    }
}

/** Split a time span at local midnights. */
fun splitDays(a: Long, b: Long): List<Triple<String, Long, Long>> {
    val out = mutableListOf<Triple<String, Long, Long>>()
    var cur = a; var guard = 0
    while (cur < b && guard++ < 400) {
        val c = Calendar.getInstance().apply { timeInMillis = cur }
        val key = String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0); c.add(Calendar.DAY_OF_MONTH, 1)
        val end = min(b, c.timeInMillis)
        if (end <= cur) break
        out.add(Triple(key, cur, end)); cur = end
    }
    return out
}

/** Change goals and checklist points. The old rules are filed under today, so older days keep the rules they were scored under (like the website). */
suspend fun saveSettings(uid: String, today: String, cats: List<Map<String, Any?>>, chk: Int, ncDefault: Boolean, catMode: String = "custom") {
    val db = FirebaseFirestore.getInstance()
    val ref = Repo.acctRef(uid)
    val todayRef = Repo.dayRef(uid, today)
    db.runTransaction { tx ->
        val snap = tx.get(ref)
        val a = snap.data ?: throw IllegalStateException("Account not found.")
        val td = tx.get(todayRef).data
        if (td?.get("nc") == true && a["setupDone"] == true) {
            val tp = partsOf(td); val hasTime = tp.t().values.sum() > 0
            val hasPlan = ((td["plan"] as? Map<*, *>)?.get("tasks") as? List<*>)?.isNotEmpty() == true
            if (hasTime || hasPlan || td["ncx"] == true) throw IllegalStateException("Goals are locked today: a no-cheat day already has hours or a plan.")
        }
        val prev = mapOf2(a["cfg"])
        val next = mapOf2(a["cfg"])
        next["cats"] = cats; next["chk"] = chk.toLong(); next["catMode"] = if (catMode == "default") "default" else "custom"
        val log = ((a["cfgLog"] as? List<*>) ?: emptyList<Any>()).mapNotNull { it as? Map<String, Any?> }.toMutableList()
        if (log.none { it["id"] == today }) { log.add(mapOf("id" to today, "cfg" to prev)); log.sortBy { it["id"] as String }; while (log.size > 24) log.removeAt(0) }
        tx.update(ref, FieldPath.of("cfg"), next, FieldPath.of("cfgLog"), log, FieldPath.of("ncDefault"), ncDefault)
        null
    }.await()
}

/**
 * What was tracked before the idle window opens (the website's trackedBefore): every hour added by hand, plus clock time up to the start.
 * Clock time after the start counts inside the window, so idle time begins exactly at the start, whenever the window is made.
 */
fun trackedBefore(p: DayParts, c: Cfg, acct: Map<String, Any?>, key: String, startMs: Long, now: Long): Long {
    val ids = c.cats.map { it.id } + WASTE
    val ds = dayStartMs(key)
    var n = 0.0
    ids.forEach { n += max(0L, p.t0[it] ?: 0L).toDouble() }
    p.rn.values.forEach { r -> val l = r as? List<*> ?: return@forEach; if (l.size >= 3 && (l[0] as? String) in ids) n += max(0.0, min(num(l[2]), startMs.toDouble()) - max(num(l[1]), ds.toDouble())) }
    val srcs = mutableListOf<Pair<String, Map<String, Any?>>>()
    (acct["sw"] as? Map<String, Any?>)?.let { srcs.add("sw" to it) }
    ((acct["timers"] as? List<*>) ?: emptyList<Any>()).forEach { t -> (t as? Map<String, Any?>)?.let { srcs.add("timer" to it) } }
    for ((kind, o) in srcs) {
        if (!Clocks.linked(acct, o) || (o["cat"] as? String) !in ids) continue
        val rec = p.rn[Clocks.runKey(kind, o)] as? List<*>
        val from = max(num(o["mark"]).let { if (it > 0) it else now.toDouble() }, if (rec != null && rec.size >= 3) num(rec[2]) else 0.0)
        val end = if (kind == "timer") min(now.toDouble(), num(o["endAt"])) else now.toDouble()
        n += max(0.0, min(end, startMs.toDouble()) - max(from, ds.toDouble()))
    }
    return n.roundToLong()
}

/** Start today's idle window, if idle counting is on and today has none yet. */
@Suppress("UNCHECKED_CAST")
suspend fun ensureWin(uid: String, acct: Map<String, Any?>, key: String, startMs: Long) {
    val c = parseCfg(acct["cfg"])
    if (!c.wasteOn || !c.idleOn) return
    val ref = Repo.dayRef(uid, key)
    val snap = Fast.read(ref); val d = snap.data
    if (d?.get("win") is List<*>) return
    val s = max(startMs, dayStartMs(key)); if (s >= dayEndMs(key)) return
    val w = windowFor(key, s, idleEndOf(c)); if (!(w.second > w.first)) return
    val p = partsOf(d)
    val win = listOf(w.first, w.second, trackedBefore(p, c, acct, key, w.first, Tm.now()))
    if (snap.exists()) Fast.update(ref, FieldPath.of("win"), win)
    else { val m = mutableMapOf<String, Any?>("key" to key, "t" to p.t(), "ck" to p.ck(), "t0" to p.t0, "k0" to p.k0, "rn" to p.rn, "tv" to 2L, "win" to win); if (key == todayKey() && acct["setupDone"] == true && acct["ncDefault"] == true) m["nc"] = true; Fast.set(ref, m) }
}

/** The website's planIdle (every 5 seconds): a set start time makes the window when that time comes, never ahead of it; "after my first timer" makes it from the earliest running clock. */
@Suppress("UNCHECKED_CAST")
suspend fun planIdle(uid: String, acct: Map<String, Any?>, day: Map<String, Any?>?, key: String, now: Long) {
    val c = parseCfg(acct["cfg"])
    if (!c.wasteOn || !c.idleOn || day?.get("win") is List<*>) return
    if (c.idleMode == "time") { val st = max(atTime(key, c.idleAt), c.idleSince.toLong()); if (now >= st) ensureWin(uid, acct, key, st) }
    else {
        val marks = mutableListOf<Long>()
        (acct["sw"] as? Map<String, Any?>)?.let { if (Clocks.linked(acct, it)) marks.add(num(it["mark"]).toLong().takeIf { m -> m > 0 } ?: now) }
        ((acct["timers"] as? List<*>) ?: emptyList<Any>()).forEach { t -> (t as? Map<String, Any?>)?.let { if (Clocks.linked(acct, it)) marks.add(num(it["mark"]).toLong().takeIf { m -> m > 0 } ?: now) } }
        if (marks.isNotEmpty()) ensureWin(uid, acct, key, marks.min())
    }
}

/** Wasted-time rules and idle time. Like the website, the old rules are filed so older days keep what they were scored under. */
suspend fun saveTracking(uid: String, today: String, wasteOn: Boolean, custom: Boolean, start: Double, r1: Int, z2: Double, r2: Int, idleOn: Boolean, idleMode: String, idleAt: String, idleEnd: String) {
    val db = FirebaseFirestore.getInstance()
    val ref = Repo.acctRef(uid); val todayRef = Repo.dayRef(uid, today)
    val now = Tm.now()
    db.runTransaction { tx ->
        val a = tx.get(ref).data ?: throw IllegalStateException("Account not found.")
        val tsnap = tx.get(todayRef); val td = tsnap.data
        val before = parseCfg(a["cfg"])
        val prevRaw = (a["cfg"] as? Map<String, Any?>)?.toMutableMap() ?: mutableMapOf()
        val ruleChanged = wasteOn != before.wasteOn || custom != before.custom || (custom && (start != before.rule.start || r1.toDouble() != before.rule.r1 || z2 != before.rule.z2 || r2.toDouble() != before.rule.r2))
        if (ruleChanged && td?.get("nc") == true && a["setupDone"] == true) {
            val tp = partsOf(td)
            val hasPlan = ((td["plan"] as? Map<*, *>)?.get("tasks") as? List<*>)?.isNotEmpty() == true
            if (tp.t().values.sum() > 0 || hasPlan || td["ncx"] == true) throw IllegalStateException("The wasted-time rules are locked today: a no-cheat day already has hours or a plan.")
        }
        val next = prevRaw.toMutableMap()
        val w = ((prevRaw["waste"] as? Map<String, Any?>) ?: emptyMap()).toMutableMap()
        w["on"] = wasteOn; w["mode"] = if (custom) "custom" else "default"; if (!custom && before.custom) w["v"] = 2L // like the website: only choosing Default moves an old account to the new default rule
        if (custom) { val st = start.coerceIn(0.0, 16.0); w["start"] = st; w["r1"] = r1.coerceIn(1, 120).toLong(); w["z2"] = max(z2.coerceIn(0.0, 17.0), st); w["r2"] = r2.coerceIn(1, 120).toLong() }
        next["waste"] = w
        val idle = ((prevRaw["idle"] as? Map<String, Any?>) ?: emptyMap()).toMutableMap()
        val idleChangedKey = idleOn != before.idleOn || idleMode != before.idleMode || idleAt != before.idleAt
        idle["on"] = idleOn; idle["mode"] = idleMode; idle["at"] = idleAt; idle["end"] = idleEnd
        if (idleChangedKey) idle["since"] = now
        next["idle"] = idle
        val after = parseCfg(next)
        // today's idle window: freeze when switched off, carry on when switched on, start a window when due
        var newWin: List<Long>? = null
        val win = td?.get("win") as? List<*>
        val t = partsOf(td).t()
        if (before.idleOn && !after.idleOn) {
            if (win != null && win.size == 3) { val idleNow = idleMsOf(win, max(0.0, trackedIn(t, before) - num(win[2])), now); newWin = listOf(num(win[0]).toLong(), num(win[1]).toLong(), num(win[2]).toLong(), Math.round(idleNow)) }
        } else if (!before.idleOn && after.idleOn) {
            if (win != null && win.size >= 4 && now < num(win[1])) { val frozen = max(0.0, num(win[3])); newWin = if (now <= num(win[0])) listOf(num(win[0]).toLong(), num(win[1]).toLong(), num(win[2]).toLong()) else listOf((now - frozen).toLong(), num(win[1]).toLong(), trackedIn(t, after).toLong()) }
        }
        if (newWin == null && win == null && after.wasteOn && after.idleOn && after.idleMode == "time") {
            val s = max(atTime(today, after.idleAt), after.idleSince.toLong()).coerceAtLeast(dayStartMs(today))
            if (s < dayEndMs(today) && now >= s) { val ww = windowFor(today, s, idleEndOf(after)); if (ww.second > ww.first) newWin = listOf(ww.first, ww.second, trackedBefore(partsOf(td), after, a, today, ww.first, now)) }
        }
        val log = ((a["cfgLog"] as? List<*>) ?: emptyList<Any>()).mapNotNull { it as? Map<String, Any?> }.toMutableList()
        val changed = next.toString() != prevRaw.toString()
        if (changed && log.none { it["id"] == today }) { log.add(mapOf("id" to today, "cfg" to prevRaw)); log.sortBy { it["id"] as String }; while (log.size > 24) log.removeAt(0) }
        tx.update(ref, FieldPath.of("cfg"), next, FieldPath.of("cfgLog"), log)
        if (newWin != null) {
            if (tsnap.exists()) tx.update(todayRef, FieldPath.of("win"), newWin)
            else { val p = partsOf(null); tx.set(todayRef, mapOf("key" to today, "t" to p.t(), "ck" to p.ck(), "t0" to p.t0, "k0" to p.k0, "rn" to p.rn, "win" to newWin)) }
        }
        null
    }.await()
}

fun recDue(r: Map<String, Any?>, key: String): Boolean {
    val wd = (r["wd"] as? List<*>)?.map { num(it).toInt() }
    val c = java.util.Calendar.getInstance(); c.timeInMillis = dayStartMs(key)
    if (wd != null && wd.isNotEmpty()) return wd.contains(c.get(java.util.Calendar.DAY_OF_WEEK) - 1)
    val n = num(r["n"]).toInt()
    if (n >= 2) { val from = (r["from"] as? String) ?: "2024-01-01"; val gap = dayNum(key) - dayNum(from); return gap >= 0 && gap % n == 0L }
    return true
}

/** Add repeating items that today's plan has not seen yet (items you removed from today stay removed). */
suspend fun applyRecurring(uid: String, acct: Map<String, Any?>, today: String) {
    val rs = (acct["recurring"] as? List<*>)?.mapNotNull { it as? Map<String, Any?> } ?: return
    if (rs.isEmpty()) return
    val ref = Repo.dayRef(uid, today)
    FirebaseFirestore.getInstance().runTransaction { tx ->
        val snap = tx.get(ref); val d = snap.data
        val seen = ((d?.get("rec") as? List<*>) ?: emptyList<Any>()).map { it.toString() }
        val fresh = rs.filter { !seen.contains(it["id"]?.toString()) && recDue(it, today) }
        if (fresh.isEmpty()) return@runTransaction null
        val rec = seen + fresh.map { it["id"].toString() }
        val plan = ((d?.get("plan") as? Map<String, Any?>) ?: emptyMap()).toMutableMap()
        var plan2: Map<String, Any?>? = null
        if (plan["locked"] != true) {
            if (plan.isEmpty()) { plan["locked"] = false; plan["at"] = 0L }
            val tasks = ((plan["tasks"] as? List<*>) ?: emptyList<Any>()).map { (it as? Map<String, Any?>)?.toMutableMap() ?: mutableMapOf() }.toMutableList()
            fresh.forEach { r -> if (tasks.size < 20) tasks.add(mutableMapOf("id" to "rc" + r["id"], "rid" to r["id"], "kind" to (r["kind"] ?: "task"), "text" to r["text"], "weight" to r["weight"], "target" to (if (r["kind"] == "counter") r["target"] else 0L), "count" to 0L, "done" to false)) }
            plan["tasks"] = tasks; plan2 = plan
        }
        if (snap.exists()) { if (plan2 != null) tx.update(ref, FieldPath.of("rec"), rec, FieldPath.of("plan"), plan2) else tx.update(ref, FieldPath.of("rec"), rec) }
        else { val p = partsOf(null); val m = mutableMapOf<String, Any?>("key" to today, "t" to p.t(), "ck" to p.ck(), "t0" to p.t0, "k0" to p.k0, "rn" to p.rn, "rec" to rec); if (plan2 != null) m["plan"] = plan2; if (acct["setupDone"] == true && acct["ncDefault"] == true) m["nc"] = true; tx.set(ref, m) }
        null
    }.await()
}

suspend fun saveRecurring(uid: String, list: List<Map<String, Any?>>) {
    Repo.acctRef(uid).update(FieldPath.of("recurring"), list).await()
}

// ---------------- leaderboard ----------------
private val CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
fun newGroupCode(): String { val rnd = java.security.SecureRandom(); return "S17-" + (1..10).map { CODE_CHARS[rnd.nextInt(CODE_CHARS.length)] }.joinToString("") }
fun parseGroupCode(t: String): String = Regex("S17-[A-Z0-9]{6,12}", RegexOption.IGNORE_CASE).find(t)?.value?.uppercase() ?: ""

private fun groupList(a: Map<String, Any?>?): MutableList<MutableMap<String, Any?>> =
    ((a?.get("groups") as? List<*>) ?: emptyList<Any>()).mapNotNull { (it as? Map<String, Any?>)?.toMutableMap() }.toMutableList()

/** Change the list of groups on the account, applied to the newest copy. */
suspend fun changeGroups(uid: String, f: (MutableList<MutableMap<String, Any?>>) -> Unit) {
    val ref = Repo.acctRef(uid)
    FirebaseFirestore.getInstance().runTransaction { tx ->
        val s = tx.get(ref)
        val l = groupList(s.data); f(l)
        if (s.exists()) tx.update(ref, FieldPath.of("groups"), l) else tx.set(ref, mapOf("groups" to l))
        null
    }.await()
}

/** Writes my line on every board I am in (same document and shape the website uses). */
val FC_MIN = listOf(5, 10, 20, 30, 45, 60, 90, 120, 150, 180, 240, 300, 360, 420, 480, 600, 720)
/** Where a forecast says someone's number is by now (website interp). */
fun boardInterp(at: Double, now: Long, base: Int, arr: List<*>?): Int {
    if (arr.isNullOrEmpty() || at <= 0) return base
    val e = (now - at) / 60000.0; if (e <= 0) return base
    var px = 0.0; var py = base.toDouble()
    for (i in FC_MIN.indices) { if (i >= arr.size) break; val x = FC_MIN[i].toDouble(); val y = num(arr[i]); if (e <= x) return Math.round(py + (y - py) * ((e - px) / (x - px))).toInt(); px = x; py = y }
    return Math.round(py).toInt()
}
suspend fun publishBoard(uid: String, slug: String) = SaveLock.board.withLock { publishBoardNow(uid, slug) }
private suspend fun publishBoardNow(uid: String, slug: String) {
    val db = FirebaseFirestore.getInstance()
    val a = Fast.read(Repo.acctRef(uid)).data ?: return
    val groups = groupList(a)
    if (a["setupDone"] != true) return
    val today = todayKey()
    val now = Tm.now()
    val cal = Calendar.getInstance()
    var sum = 0; var tracked = 0; var todayScore = 0; var ncd = 0
    var ncToday = false; var todayDoc: Map<String, Any?>? = null
    for (i in 0 until 7) {
        val c = Calendar.getInstance(); c.add(Calendar.DAY_OF_YEAR, -i)
        val k = "%04d-%02d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        val d = Fast.read(Repo.dayRef(uid, k)).data /* the copy kept on the phone: the live listeners keep it fresh, so no server read every minute */
        val b = breakdownAt(if (i == 0) Clocks.withLive(d, a, k, now) else d, cfgAt(a, k, today), now)
        if (b.started) { tracked++; if (d?.get("nc") == true) ncd++ }
        val sc = if (b.started) b.total else 0
        sum += sc
        if (i == 0) { todayScore = sc; ncToday = dayLocked(a, k, d); todayDoc = d }
    }
    // while a clock runs the score keeps climbing even if this app is closed: the line carries what it will be in 5, 10, 20 ... minutes, and everyone's screen follows it
    val cfT = cfgAt(a, today, today); val eod = dayEndMs(today) - 1000
    val ft = FC_MIN.map { m -> val at = min(now + m * 60000L, eod); breakdownAt(Clocks.withLive(todayDoc, a, today, at), cfT, at).let { if (it.started) it.total else 0 } }
    val fa = ft.map { Math.round((sum - todayScore + it) / 7.0).toInt() }; val moving = ft.any { it != todayScore }
    val name = (a["name"] as? String)?.ifBlank { null } ?: "Me"
    val prev = prefsGroups(uid)
    val codes = groups.mapNotNull { it["code"] as? String }
    /* nothing changed since the last line sent (same numbers, name and groups) and it was sent less than 5 minutes ago: nothing to write */
    val sig = listOf(name, codes, groups.map { it["name"] }, todayScore, today, Math.round(sum / 7.0).toInt(), tracked, ncToday, ncd, if (HistShare.ok) HistShare.level(a) else 0, if (moving) ft.map { it - todayScore } else null).toString()
    val lp = lastBoardPub[uid]
    if (lp != null && lp.first == sig && now - lp.second < 300000 && prev == codes) return
    for (g in groups) {
        val code = g["code"] as? String ?: continue
        val gn = (g["name"] as? String).orEmpty()
        db.collection("groups").document(code).collection("members").document(uid).set(mapOf("uid" to uid, "name" to name, "at" to now)).await()
        val line = hashMapOf<String, Any?>("name" to name, "groups" to listOf(code), "gn" to (if (gn.isNotBlank()) mapOf(code to gn) else emptyMap<String, String>()),
            "today" to todayScore, "dk" to today, "avg7" to Math.round(sum / 7.0).toInt(), "days" to tracked, "nc" to ncToday, "ncd" to ncd,
            "updated" to now, "at" to now, "u" to uid, "s" to slug, "sh" to (if (HistShare.ok) HistShare.level(a) else 0),
            "ft" to (if (moving) ft else com.google.firebase.firestore.FieldValue.delete()), "fa" to (if (moving) fa else com.google.firebase.firestore.FieldValue.delete()))
        db.collection("groups").document(code).collection("board").document(uid + "_" + slug).set(line, com.google.firebase.firestore.SetOptions.merge()).await()
    }
    for (old in prev.filter { it !in codes }) {
        try { db.collection("groups").document(old).collection("board").document(uid + "_" + slug).delete().await() } catch (e: Exception) {}
        try { db.collection("groups").document(old).collection("members").document(uid).delete().await() } catch (e: Exception) {}
    }
    setPrefsGroups(uid, codes)
    lastBoardPub[uid] = sig to now
}
private val lastBoardPub = HashMap<String, Pair<String, Long>>()

private var groupsCache = HashMap<String, List<String>>()
private fun prefsGroups(uid: String): List<String> = groupsCache[uid] ?: emptyList()
private fun setPrefsGroups(uid: String, l: List<String>) { groupsCache[uid] = l }


/**
 * The website changes its own copy at once and saves in the background. The app does the same: it reads the copy Firestore already
 * keeps on the phone (kept fresh by the live listeners) and writes without waiting for the server, so a tap shows on screen in the same
 * frame, and it works offline too. Firestore sends the writes in order when it can; a refused write shows in the save status.
 */
object Fast {
    /** A live link that the database ended (its free daily limit, a refused read) never comes back by itself and the screen would silently stop hearing from other devices: it is started again. */
    fun listen(ref: com.google.firebase.firestore.DocumentReference, meta: Boolean = false, f: (com.google.firebase.firestore.DocumentSnapshot?, com.google.firebase.firestore.FirebaseFirestoreException?) -> Unit): com.google.firebase.firestore.ListenerRegistration {
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        var on = true; var wait = 5000L
        var reg: com.google.firebase.firestore.ListenerRegistration? = null
        fun go() {
            if (!on) return
            reg?.remove()
            reg = ref.addSnapshotListener(if (meta) com.google.firebase.firestore.MetadataChanges.INCLUDE else com.google.firebase.firestore.MetadataChanges.EXCLUDE) { s, e ->
                if (!on) return@addSnapshotListener
                if (e == null) wait = 5000L
                f(s, e)
                if (e != null) { h.postDelayed({ go() }, wait); wait = minOf(wait * 2, 60000L) }
            }
        }
        go()
        return com.google.firebase.firestore.ListenerRegistration { on = false; h.removeCallbacksAndMessages(null); reg?.remove() }
    }
    /** Before a clock is started or stopped: if this device has not heard from the account yet (the app was just opened), ask it first, so a stopwatch already running on another device is continued and never replaced. */
    private var noAnswer = 0L
    suspend fun readNow(ref: com.google.firebase.firestore.DocumentReference): com.google.firebase.firestore.DocumentSnapshot {
        val t0 = android.os.SystemClock.elapsedRealtime()
        // offline: asked once and got no answer, so the next taps do not wait for it again
        if (!LiveCache.fresh && (noAnswer == 0L || t0 - noAnswer > 15000)) try { noAnswer = t0; return kotlinx.coroutines.withTimeout(2500) { ref.get(com.google.firebase.firestore.Source.SERVER).await() }.also { noAnswer = 0L } } catch (e: kotlinx.coroutines.TimeoutCancellationException) { } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        return read(ref)
    }
    suspend fun read(ref: com.google.firebase.firestore.DocumentReference): com.google.firebase.firestore.DocumentSnapshot =
        try { ref.get(com.google.firebase.firestore.Source.CACHE).await() } catch (e: Exception) { ref.get().await() }
    fun update(ref: com.google.firebase.firestore.DocumentReference, f: FieldPath, v: Any?, vararg more: Any?) { ref.update(f, v, *more).addOnFailureListener { Sync.failed(it) } }
    fun set(ref: com.google.firebase.firestore.DocumentReference, m: Map<String, Any?>) { ref.set(m, com.google.firebase.firestore.SetOptions.merge()).addOnFailureListener { Sync.failed(it) } } // added to, never replacing, what another device already saved
}


/** What the screens last heard from the account, kept in memory so a screen you come back to shows at once instead of "Loading...". */
object LiveCache {
    @Volatile private var u = ""
    @Volatile private var a: Map<String, Any?>? = null
    @Volatile private var dk = ""
    @Volatile private var d: Map<String, Any?>? = null
    @Volatile private var dHas = false
    /** true while what is known here comes straight from the account, false while it is only this device's own copy (just opened, or no connection) */
    @Volatile var fresh = false
    fun acct(uid: String) = if (u == uid) a else null
    fun putAcct(uid: String, v: Map<String, Any?>?) { if (u != uid) { u = uid; a = null; dk = ""; d = null; dHas = false }; a = v }
    fun hasDay(uid: String, key: String) = u == uid && dk == key && dHas
    fun day(uid: String, key: String) = if (hasDay(uid, key)) d else null
    fun putDay(uid: String, key: String, v: Map<String, Any?>?) { if (u != uid) { u = uid; a = null }; dk = key; d = v; dHas = true }
}

/** Ink's note list, listened to from shortly after start (the website's warmInk) so opening Ink shows the folders at once. */
object InkCache {
    @Volatile private var uid = ""
    @Volatile var nodes: List<JSONObject>? = null; private set
    private var reg: com.google.firebase.firestore.ListenerRegistration? = null
    fun get(u: String) = if (uid == u) nodes else null
    fun warm(u: String) {
        if (uid == u && reg != null) return
        reg?.remove(); uid = u; nodes = null
        reg = InkRepo.nodesCol(u).addSnapshotListener { s, _ -> if (s != null) nodes = InkRepo.parseNodes(s.documents) }
    }
    fun stop() { reg?.remove(); reg = null; nodes = null; uid = "" }
}
