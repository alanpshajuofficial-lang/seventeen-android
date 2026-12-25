@file:Suppress("UNCHECKED_CAST")
package app.seventeen

import android.content.Context
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlin.math.max
import kotlin.math.min

/** The website's stopwatch (acct.sw) and timers (acct.timers), shared by every device. Same fields, same run names, same rules. */
object Clocks {
    fun devId(c: Context): String {
        val p = c.getSharedPreferences("dev", Context.MODE_PRIVATE)
        var d = p.getString("id", null)
        if (d == null) { d = "and" + java.util.UUID.randomUUID().toString().replace("-", "").take(10); p.edit().putString("id", d).apply() }
        return d
    }

    private fun mm(v: Any?): MutableMap<String, Any?> = (v as? Map<String, Any?>)?.toMutableMap() ?: mutableMapOf()
    private fun l(o: Map<String, Any?>, k: String): Long = num(o[k]).toLong()
    fun validCat(a: Map<String, Any?>, cat: String): Boolean {
        if (cat.isEmpty()) return false
        val c = parseCfg(a["cfg"])
        return c.cats.any { it.id == cat } || (c.wasteOn && cat == WASTE)
    }
    fun linked(a: Map<String, Any?>, o: Map<String, Any?>) = o["running"] == true && validCat(a, (o["cat"] as? String).orEmpty())
    fun runKey(kind: String, o: Map<String, Any?>): String =
        (((o["cat"] as? String).orEmpty()) + "@" + (if (kind == "timer") "t" else "w") + l(o, "rs")).replace(Regex("[^A-Za-z0-9_@.-]"), "").take(48)

    /** Saves the run so far into the day(s), like the website's flush. */
    private suspend fun flush(uid: String, a: Map<String, Any?>, kind: String, o: MutableMap<String, Any?>, now: Long) {
        if (!linked(a, o)) return
        var mark = l(o, "mark"); if (mark == 0L) mark = now
        var rs = l(o, "rs"); if (rs == 0L) { rs = mark; o["rs"] = rs }
        val end = if (kind == "timer") min(now, l(o, "endAt")) else now
        if (end > mark) {
            val key = runKey(kind, o); val cat = (o["cat"] as? String).orEmpty()
            for ((dk, s, e) in splitDays(rs, end)) Repo.upsertRun(uid, a, dk, key, cat, s, e)
            o["mark"] = end
        }
    }

    private fun pauseSrc(kind: String, o: MutableMap<String, Any?>, now: Long) {
        if (o["running"] != true) return
        if (kind == "timer") o["left"] = max(0.0, (l(o, "endAt") - now) / 1000.0)
        else o["base"] = num(o["base"]) + (now - l(o, "t0"))
        o["running"] = false; o["rv"] = now
    }

    /** op: "start", "pause", "finish", "reset", "unlink" (the running stopwatch goes on without counting). kind: "sw" or "timer". cat only for the stopwatch start. */
    suspend fun act(uid: String, dev: String, op: String, kind: String, id: String, cat: String? = null) = SaveLock.acct.withLock { actNow(uid, dev, op, kind, id, cat) }
    private suspend fun actNow(uid: String, dev: String, op: String, kind: String, id: String, cat: String?) {
        val ref = Repo.acctRef(uid)
        val db = FirebaseFirestore.getInstance()
        val a = Fast.readNow(ref).data ?: return
        val now = Tm.now()
        val sw = mm(a["sw"])
        val timers = ((a["timers"] as? List<*>) ?: emptyList<Any>()).map { mm(it) }.toMutableList()
        val changedT = mutableMapOf<String, MutableMap<String, Any?>>()
        var changedSw: MutableMap<String, Any?>? = null
        fun target(): MutableMap<String, Any?>? = if (kind == "sw") sw else timers.firstOrNull { it["id"] == id }
        val t = target() ?: return
        fun mark(k: String, o: MutableMap<String, Any?>) { if (k == "sw") changedSw = o else changedT[(o["id"] as? String).orEmpty()] = o }
        when (op) {
            "unlink" -> { flush(uid, a, "sw", sw, now); sw["cat"] = ""; sw["rv"] = now; mark("sw", sw) }
            "goal" -> { if (kind != "sw" || sw["running"] == true) return; sw["cat"] = cat.orEmpty(); sw["rv"] = now; mark("sw", sw) } // a paused stopwatch: only its goal
            "pause", "finish" -> {
                if (t["running"] != true) return // another device was first
                flush(uid, a, kind, t, now)
                if (op == "finish") { t["running"] = false; t["left"] = 0.0; t["done"] = true; t["rv"] = now } else pauseSrc(kind, t, now)
                mark(kind, t)
            }
            "reset" -> { // stopwatch only
                flush(uid, a, "sw", sw, now); pauseSrc("sw", sw, now)
                sw["running"] = false; sw["base"] = 0L; sw["t0"] = 0L; sw["laps"] = emptyList<Any>(); sw["lastLap"] = 0L; sw["rv"] = now; mark("sw", sw)
            }
            "start" -> {
                val c = if (kind == "sw") (cat ?: (sw["cat"] as? String).orEmpty()) else (t["cat"] as? String).orEmpty()
                val willLink = validCat(a, c)
                if (willLink) {
                    for (o in timers) if (!(kind == "timer" && o["id"] == id) && linked(a, o)) { flush(uid, a, "timer", o, now); pauseSrc("timer", o, now); changedT[(o["id"] as? String).orEmpty()] = o }
                    if (kind != "sw" && linked(a, sw)) { flush(uid, a, "sw", sw, now); pauseSrc("sw", sw, now); changedSw = sw }
                }
                if (kind == "sw") {
                    val was = sw["running"] == true
                    if (was) flush(uid, a, "sw", sw, now)
                    sw["cat"] = c
                    if (!was) sw["t0"] = now
                } else {
                    if (t["running"] == true) return
                    if (t["done"] == true || num(t["left"]) <= 0.0) { t["left"] = t["total"]; t["done"] = false } // a finished timer starts again from its full time
                    val left = num(t["left"]); if (left <= 0.0) return
                    t["endAt"] = now + (left * 1000).toLong(); t["done"] = false
                }
                t["running"] = true; t["mark"] = now; t["rs"] = now; t["dev"] = dev; t["rv"] = now
                mark(kind, t)
            }
        }
        run {
            val s = Fast.read(ref)
            val d = s.data ?: mutableMapOf()
            val swNew = mm(d["sw"]); val tNew = ((d["timers"] as? List<*>) ?: emptyList<Any>()).map { mm(it) }.toMutableList()
            changedSw?.let { m -> for ((k, v) in m) if (k != "laps" && k != "lastLap") swNew[k] = v; if (op == "reset") { swNew["laps"] = emptyList<Any>(); swNew["lastLap"] = 0L } }
            for (i in tNew.indices) { val m = changedT[tNew[i]["id"] as? String ?: ""]; if (m != null) tNew[i] = m }
            Fast.update(ref, FieldPath.of("sw"), swNew, FieldPath.of("timers"), tNew)
        }
    }

    /** Called about every 30 seconds while a clock that this phone started is running: keeps the hours safe in the cloud. */
    suspend fun saveRunning(uid: String, dev: String, a: Map<String, Any?>, now: Long) {
        val sw = mm(a["sw"])
        if (linked(a, sw) && (sw["dev"] as? String ?: "") == dev) flush(uid, a, "sw", sw, now)
        for (t0 in (a["timers"] as? List<*>) ?: emptyList<Any>()) { val t = mm(t0); if (linked(a, t) && (t["dev"] as? String ?: "") == dev) flush(uid, a, "timer", t, now) }
    }

    /** The clock that is counting right now: its kind ("sw" or "timer") and its fields. */
    fun counting(a: Map<String, Any?>): Pair<String, Map<String, Any?>>? {
        for (t0 in (a["timers"] as? List<*>) ?: emptyList<Any>()) { val t = mm(t0); if (linked(a, t)) return "timer" to t }
        val sw = mm(a["sw"]); return if (linked(a, sw)) "sw" to sw else null
    }
    /** Two taps on the running clock: count toward the next goal (and, last of all, Wasted). Returns the goal's name. */
    suspend fun nextGoal(uid: String, dev: String, a: Map<String, Any?>): String? {
        val (kind, o) = counting(a) ?: return null
        val c = parseCfg(a["cfg"]); val all = c.cats.map { it.id to it.name } + (if (c.wasteOn) listOf(WASTE to "Wasted") else emptyList())
        val i = all.indexOfFirst { it.first == o["cat"] }; if (all.size < 2 || i < 0) return ""
        val nx = all[(i + 1) % all.size]
        if (kind == "timer") ClockOps.setCat(uid, dev, o["id"] as? String ?: "", nx.first, true) else act(uid, dev, "start", "sw", "sw", nx.first)
        return nx.second
    }

    /** The day as it stands including the minutes of running clocks that are not saved yet, so the score moves smoothly. */
    fun withLive(day: Map<String, Any?>?, a: Map<String, Any?>, key: String, now: Long): Map<String, Any?>? {
        val srcs = mutableListOf<Pair<String, Map<String, Any?>>>()
        mm(a["sw"]).let { if (linked(a, it)) srcs.add("sw" to it) }
        for (t0 in (a["timers"] as? List<*>) ?: emptyList<Any>()) { val t = mm(t0); if (linked(a, t)) srcs.add("timer" to t) }
        if (srcs.isEmpty()) return day
        val ds = dayStartMs(key); val de = dayEndMs(key)
        val p = partsOf(day)
        val rn = p.rn
        var any = false
        for ((kind, o) in srcs) {
            val rs = l(o, "rs").let { if (it == 0L) l(o, "mark") else it }
            if (rs == 0L) continue
            val end = if (kind == "timer") min(now, l(o, "endAt")) else now
            val s = max(rs, ds); val e = min(end, de)
            if (e <= s) continue
            val k = runKey(kind, o)
            val cur = rn[k] as? List<*>
            val na = if (cur != null && cur.size >= 3) min(num(cur[1]).toLong(), s) else s
            val nb = if (cur != null && cur.size >= 3) max(num(cur[2]).toLong(), e) else e
            rn[k] = listOf((o["cat"] as? String).orEmpty(), na, nb); any = true
        }
        if (!any) return day
        return p.into(day)
    }
}

/** Timer and stopwatch edits that the website also makes (add, rename, retime, remove, laps). */
object ClockOps {
    @Suppress("UNCHECKED_CAST")
    private suspend fun editTimers(uid: String, f: (MutableList<MutableMap<String, Any?>>) -> Unit) {
        val ref = Repo.acctRef(uid)
        SaveLock.acct.withLock {
            val d = Fast.read(ref).data ?: mutableMapOf()
            val list = ((d["timers"] as? List<*>) ?: emptyList<Any>()).map { (it as? Map<String, Any?>)?.toMutableMap() ?: mutableMapOf() }.toMutableList()
            f(list)
            Fast.update(ref, FieldPath.of("timers"), list)
        }
    }

    suspend fun addTimer(uid: String) = editTimers(uid) { l ->
        if (l.size < 5) l.add(mutableMapOf("id" to java.util.UUID.randomUUID().toString().replace("-", "").take(10), "name" to "", "total" to 600L, "left" to 600L, "running" to false, "endAt" to 0L, "done" to false, "cat" to "", "mark" to 0L, "rs" to 0L, "rv" to 0L, "dev" to ""))
    }

    suspend fun editTimer(uid: String, id: String, f: (MutableMap<String, Any?>) -> Unit) = editTimers(uid) { l -> l.firstOrNull { it["id"] == id }?.let(f) }

    suspend fun setTotal(uid: String, id: String, seconds: Long) = editTimer(uid, id) { t ->
        if (t["running"] != true) { val s = seconds.coerceIn(0, 359999); t["total"] = s; t["left"] = s; t["done"] = false }
    }

    suspend fun setCat(uid: String, dev: String, id: String, cat: String, wasRunning: Boolean) {
        if (wasRunning) Clocks.act(uid, dev, "pause", "timer", id)
        editTimer(uid, id) { it["cat"] = cat }
        if (wasRunning) Clocks.act(uid, dev, "start", "timer", id)
    }

    suspend fun resetTimer(uid: String, dev: String, id: String) {
        Clocks.act(uid, dev, "pause", "timer", id)
        editTimer(uid, id) { t -> t["left"] = t["total"]; t["done"] = false; t["running"] = false }
    }

    suspend fun removeTimer(uid: String, dev: String, id: String, running: Boolean) {
        if (running) Clocks.act(uid, dev, "pause", "timer", id)
        editTimers(uid) { l -> l.removeAll { it["id"] == id } }
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun lap(uid: String, elapsedMs: Long) {
        val ref = Repo.acctRef(uid)
        SaveLock.acct.withLock {
            val d = Fast.read(ref).data ?: mutableMapOf()
            val sw = (d["sw"] as? Map<String, Any?>)?.toMutableMap() ?: mutableMapOf()
            val laps = ((sw["laps"] as? List<*>) ?: emptyList<Any>()).toMutableList()
            val last = num(sw["lastLap"]).toLong()
            laps.add(mapOf("total" to elapsedMs, "split" to (elapsedMs - last)))
            while (laps.size > 200) laps.removeAt(0)
            Fast.update(ref, FieldPath.of("sw", "laps"), laps, FieldPath.of("sw", "lastLap"), elapsedMs)
        }
    }
}
