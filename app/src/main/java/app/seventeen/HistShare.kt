package app.seventeen

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.time.YearMonth
import kotlin.math.roundToInt

/** One day as it is shown on a history calendar (same short keys the website writes). */
data class DayRec(val s: Int, val k: Int, val w: Int, val pe: Int, val n: Boolean, val td: Int, val tt: Int, val c: List<CatRec>?, val l: List<ItemRec>?)
class CatRec(val n: String, val m: Int, val p: Double)
class ItemRec(val x: String, val f: Double, val p: Double, val v: Int, val g: Int)
class MonthDoc(val ym: String, val lv: Int, val from: String, val days: Map<String, DayRec>)

/**
 * Sharing the history calendar with the groups. It writes the same documents as the website
 * (groups/<code>/hist/<uid>_<yyyy-MM>), so a friend on the website sees an app user's calendar and the other way round.
 */
object HistShare {
    const val MONTHS = 24
    private val db get() = FirebaseFirestore.getInstance()
    private val mutex = Mutex()
    private val sigs = HashMap<String, String>()
    private val fullCodes = HashSet<String>()
    private var owner = ""
    private var fullAt = 0L
    private var lvAt = -1
    private var fromYm = ""

    /** true once the groups really hold my calendar; false while sharing is off or not yet written. */
    var ok by mutableStateOf(false)
    /** "", "rules" (the database rules need the one-time update) or "net". */
    var err by mutableStateOf("")
    var busy by mutableStateOf(false)
    /** Raise this to make the next publish a full one (after a level change or the rules fix). */
    var kick by mutableStateOf(0)

    fun reset() { sigs.clear(); fullCodes.clear(); fullAt = 0; lvAt = -1; fromYm = ""; ok = false; err = "" }

    private fun isDenied(e: Exception) = (e as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
        (e.message ?: "").contains("PERMISSION_DENIED", true)

    fun groupCodes(a: Map<String, Any?>): List<String> =
        ((a["groups"] as? List<*>) ?: emptyList<Any>()).mapNotNull { (it as? Map<*, *>)?.get("code") as? String }

    fun level(a: Map<String, Any?>?): Int = num(a?.get("share")).toInt().coerceIn(0, 2)

    private fun frac(t: Map<String, Any?>): Double =
        if (t["kind"] == "counter") { val g = num(t["target"]); if (g > 0) (num(t["count"]) / g).coerceIn(0.0, 1.0) else 0.0 } else if (t["done"] == true) 1.0 else 0.0

    @Suppress("UNCHECKED_CAST")
    private fun tasksOf(d: Map<String, Any?>?): List<Map<String, Any?>> =
        (((d?.get("plan") as? Map<String, Any?>)?.get("tasks") as? List<*>) ?: emptyList<Any>()).mapNotNull { it as? Map<String, Any?> }

    /** One day's record, written for the group. lv 1 = scores only, 2 = scores and checklist. */
    fun dayRec(d: Map<String, Any?>?, bd: Breakdown, lv: Int): Map<String, Any?> {
        val tasks = tasksOf(d)
        val rec = linkedMapOf<String, Any?>(
            "s" to bd.total, "k" to (bd.parts.sumOf { it.ms } / 60000.0).roundToInt(), "w" to (bd.wasted / 60000.0).roundToInt(), "pe" to bd.penalty,
            "n" to (if (d?.get("nc") == true) 1 else 0), "td" to tasks.count { frac(it) >= 1.0 }, "tt" to tasks.size,
        )
        if (lv == 2) {
            rec["c"] = bd.parts.filter { it.ms >= 60000 }.map { mapOf("n" to it.name.take(24), "m" to (it.ms / 60000.0).roundToInt(), "p" to Math.round(it.got * 10) / 10.0) }
            val totalW = tasks.sumOf { num(it["weight"]).let { w -> if (w > 0) w else 0.0 } }
            rec["l"] = tasks.map { t ->
                val counter = t["kind"] == "counter"
                val pts = if (bd.checkMax > 0 && totalW > 0) bd.checkMax * num(t["weight"]) / totalW else 0.0
                mapOf("x" to (if (t["gid"] != null) "Calendar event" else (t["text"] as? String ?: "").take(80)), "f" to Math.round(frac(t) * 100) / 100.0,
                    "p" to Math.round(pts * 10) / 10.0, "v" to (if (counter) num(t["count"]).toInt() else 0), "g" to (if (counter) num(t["target"]).toInt() else 0))
            }
        }
        return rec
    }

    /** All days of a month of mine, read straight from the account (used for my own calendar and for publishing). */
    suspend fun monthOf(uid: String, acct: Map<String, Any?>, ym: String, lv: Int, now: Long): Map<String, Map<String, Any?>> {
        val first = YearMonth.parse(ym).atDay(1).toString(); val last = YearMonth.parse(ym).atEndOfMonth().toString()
        val snap = db.collection("users").document(uid).collection("days").whereGreaterThanOrEqualTo("key", first).whereLessThanOrEqualTo("key", last).get().await()
        val today = todayKey()
        val list = snap.documents.map { it.id to (it.data ?: emptyMap()) }.toMutableList()
        if (today.startsWith(ym) && list.none { it.first == today }) list.add(today to emptyMap())
        val out = linkedMapOf<String, Map<String, Any?>>()
        for ((k, d) in list.sortedBy { it.first }) {
            val bd = breakdownAt(d, cfgAt(acct, k, today), now)
            if (!bd.started) continue
            out[k.substring(8, 10)] = dayRec(d, bd, lv)
        }
        return out
    }

    /** My own calendar for the calendar pop-up. */
    suspend fun myMonth(uid: String, acct: Map<String, Any?>, ym: String): MonthDoc? {
        val days = monthOf(uid, acct, ym, 2, System.currentTimeMillis())
        return if (days.isEmpty()) null else clean(mapOf("lv" to 2, "from" to "", "days" to days), ym)
    }

    private suspend fun docsFor(uid: String, acct: Map<String, Any?>, lv: Int, now: Long, recentOnly: Boolean): Map<String, Map<String, Any?>> {
        val today = todayKey(); val tYm = YearMonth.parse(today.substring(0, 7))
        val firstYm = if (recentOnly) tYm.minusMonths(1) else tYm.minusMonths(MONTHS - 1L)
        val snap = db.collection("users").document(uid).collection("days").whereGreaterThanOrEqualTo("key", firstYm.atDay(1).toString()).get().await()
        val list = snap.documents.map { it.id to (it.data ?: emptyMap()) }.toMutableList()
        if (list.none { it.first == today }) list.add(today to emptyMap())
        val byYm = sortedMapOf<String, MutableMap<String, Any?>>()
        for ((k, d) in list.sortedBy { it.first }) {
            if (k.length != 10) continue
            val bd = breakdownAt(d, cfgAt(acct, k, today), now)
            if (!bd.started) continue
            byYm.getOrPut(k.substring(0, 7)) { linkedMapOf() }[k.substring(8, 10)] = dayRec(d, bd, lv)
        }
        val name = (acct["name"] as? String).orEmpty()
        if (!recentOnly) fromYm = byYm.keys.firstOrNull() ?: ""
        val from = if (recentOnly && fromYm.isNotEmpty()) fromYm else (byYm.keys.firstOrNull() ?: "")
        return byYm.mapValues { (ym, days) -> mapOf("uid" to uid, "ym" to ym, "lv" to lv, "name" to name, "from" to from, "days" to days) }
    }

    /** Takes my calendar off a group. Must run before I leave the group (the rules need me to be a member). */
    suspend fun dropMine(uid: String, code: String) {
        val snap = db.collection("groups").document(code).collection("hist").whereEqualTo("uid", uid).get().await()
        for (d in snap.documents) d.reference.delete().await()
        sigs.keys.filter { it.startsWith("$code|") }.forEach { sigs.remove(it) }
        fullCodes.remove(code)
    }

    /** Keeps the groups' copy of my calendar in step with my days. Cheap to call often: it only writes what changed. */
    suspend fun publish(uid: String, slug: String, acct: Map<String, Any?>, force: Boolean) = mutex.withLock {
        if (owner != uid) { reset(); owner = uid }
        if (acct["setupDone"] != true) return@withLock
        val lv = level(acct); val codes = groupCodes(acct)
        val dropFlag = acct["histDrop"] == true
        val dropping = lv == 0 && (ok || dropFlag)
        if (!force && err == "rules") return@withLock
        if (lv == 0 && !dropping) { if (ok) { ok = false; try { publishBoard(uid, slug) } catch (e: Exception) {} }; return@withLock }
        if (lv > 0 && codes.isEmpty()) { ok = false; return@withLock }
        busy = true
        var e2 = ""
        val before = ok
        try {
            val now = System.currentTimeMillis()
            val name = (acct["name"] as? String)?.ifBlank { null } ?: "Me"
            if (lv > 0) {
                for (code in codes) if (code !in fullCodes) db.collection("groups").document(code).collection("members").document(uid).set(mapOf("uid" to uid, "name" to name, "at" to now)).await()
                val light = !force && fullAt > 0 && now - fullAt < 20 * 60000 && lvAt == lv && codes.all { it in fullCodes }
                val docs = docsFor(uid, acct, lv, now, light)
                if (!light) { fullAt = now; lvAt = lv }
                for (code in codes) {
                    val col = db.collection("groups").document(code).collection("hist")
                    for ((ym, doc) in docs) {
                        val key = "$code|$ym"; val sig = doc.toString()
                        if (sigs[key] == sig) continue
                        col.document(uid + "_" + ym).set(HashMap(doc) + mapOf("at" to now)).await()
                        sigs[key] = sig
                    }
                    if (!light) {
                        for (key in sigs.keys.filter { it.startsWith("$code|") }) {
                            val ym = key.substring(code.length + 1)
                            if (docs.containsKey(ym)) continue
                            col.document(uid + "_" + ym).delete().await(); sigs.remove(key)
                        }
                        fullCodes.add(code)
                    }
                }
                ok = true
            } else {
                for (code in codes) { try { dropMine(uid, code) } catch (e: Exception) { if (isDenied(e)) throw e } }
                sigs.clear(); fullCodes.clear(); fullAt = 0; ok = false
                if (dropFlag) Repo.acctRef(uid).update("histDrop", FieldValue.delete()).await()
            }
        } catch (e: kotlinx.coroutines.CancellationException) { busy = false; throw e
        } catch (e: Exception) {
            e2 = if (isDenied(e)) "rules" else "net"
            if (e2 == "rules") ok = false
        }
        err = e2; busy = false
        if (ok != before) { try { publishBoard(uid, slug) } catch (e: Exception) {} }
    }

    /** Anything read from another person's account is checked and trimmed first. */
    @Suppress("UNCHECKED_CAST")
    fun clean(raw: Map<String, Any?>, ym: String): MonthDoc {
        val lv = if (num(raw["lv"]).toInt() == 2) 2 else 1
        val from = (raw["from"] as? String)?.takeIf { Regex("^\\d{4}-(0[1-9]|1[0-2])$").matches(it) } ?: ""
        val n = YearMonth.parse(ym).lengthOfMonth()
        val days = linkedMapOf<String, DayRec>()
        val rd = raw["days"] as? Map<String, Any?> ?: emptyMap()
        fun nn(v: Any?, lo: Double, hi: Double) = (Math.round(num(v) * 10) / 10.0).coerceIn(lo, hi)
        for (dd in rd.keys.sortedBy { it.toIntOrNull() ?: 0 }) {
            val day = dd.toIntOrNull() ?: continue
            val r = rd[dd] as? Map<String, Any?> ?: continue
            if (day < 1 || day > n) continue
            val tt = nn(r["tt"], 0.0, 99.0).roundToInt(); val td = minOf(nn(r["td"], 0.0, 99.0).roundToInt(), tt)
            val c = (r["c"] as? List<*>)?.take(8)?.mapNotNull { it as? Map<String, Any?> }?.map { CatRec(((it["n"] as? String) ?: "").take(24), nn(it["m"], 0.0, 1440.0).roundToInt(), nn(it["p"], 0.0, 100.0)) }?.filter { it.n.isNotEmpty() }
            val l = (r["l"] as? List<*>)?.take(20)?.mapNotNull { it as? Map<String, Any?> }?.map { ItemRec(((it["x"] as? String) ?: "").take(80), num(it["f"]).coerceIn(0.0, 1.0), nn(it["p"], 0.0, 100.0), nn(it["v"], 0.0, 99999.0).roundToInt(), nn(it["g"], 0.0, 9999.0).roundToInt()) }
            days["%s-%02d".format(ym, day)] = DayRec(nn(r["s"], 0.0, 100.0).roundToInt(), nn(r["k"], 0.0, 1440.0).roundToInt(), nn(r["w"], 0.0, 1440.0).roundToInt(), nn(r["pe"], 0.0, 100.0).roundToInt(),
                num(r["n"]) != 0.0 || r["n"] == true, td, tt, c, l)
        }
        return MonthDoc(ym, lv, from, days)
    }

    /** A friend's month, read from the group. null when they shared nothing for it. */
    suspend fun friendMonth(code: String, uid: String, ym: String): MonthDoc? {
        val snap = db.collection("groups").document(code).collection("hist").document(uid + "_" + ym).get().await()
        return if (snap.exists()) clean(snap.data ?: emptyMap(), ym) else null
    }

    fun deniedOf(e: Exception) = isDenied(e)
}

/** The numbers behind the monthly review (same maths as the website). */
class WeekAvg(val from: Int, val to: Int, val avg: Int?)
class Habit(val x: String, var seen: Int, var done: Int)
class Review(
    val tracked: Int, val span: Int, val avg: Int, val bestKey: String, val best: Int, val worstKey: String, val worst: Int, val good: Int, val streak: Int,
    val minutes: Int, val wasted: Int, val tasksDone: Int, val tasksTotal: Int, val nc: Int, val delta: Int?, val bars: List<Int?>, val weeks: List<WeekAvg>,
    val cats: List<Pair<String, Int>>, val kept: List<Habit>, val missed: List<Habit>,
)

fun monthReview(days: Map<String, DayRec>, ym: String, todayK: String, prevAvg: Int?): Review? {
    val keys = days.keys.filter { it.startsWith(ym) }.sorted()
    if (keys.isEmpty()) return null
    val total = YearMonth.parse(ym).lengthOfMonth()
    val tYm = todayK.take(7)
    val span = if (tYm == ym) todayK.substring(8, 10).toInt() else if (ym > tYm) 0 else total
    val bars = (1..total).map { d -> days["%s-%02d".format(ym, d)]?.s }
    var sum = 0; var run = 0; var prev = 0L; var streak = 0; var good = 0
    var best = keys[0]; var worst = keys[0]
    var minutes = 0; var wasted = 0; var td = 0; var tt = 0; var nc = 0
    for (k in keys) {
        val r = days[k]!!
        sum += r.s
        if (r.s > days[best]!!.s) best = k
        if (r.s < days[worst]!!.s) worst = k
        if (r.s >= 60) good++
        val dn = dayNum(k)
        if (r.s >= 60) { run = if (dn == prev + 1 && run > 0) run + 1 else 1; streak = maxOf(streak, run) } else run = 0
        prev = dn
        minutes += r.k; wasted += r.w; td += r.td; tt += r.tt; if (r.n) nc++
    }
    val avg = Math.round(sum.toDouble() / keys.size).toInt()
    val weeks = ArrayList<WeekAvg>()
    var a = 1
    while (a <= total) {
        val b = minOf(a + 6, total)
        val v = (a..b).mapNotNull { bars[it - 1] }
        weeks.add(WeekAvg(a, b, if (v.isEmpty()) null else Math.round(v.sum().toDouble() / v.size).toInt()))
        a += 7
    }
    val cats = LinkedHashMap<String, Int>(); val habits = LinkedHashMap<String, Habit>()
    for (k in keys) {
        days[k]!!.c?.forEach { cats[it.n] = (cats[it.n] ?: 0) + it.m }
        days[k]!!.l?.forEach { t ->
            val id = t.x.lowercase().replace(Regex("\\s+"), " ").trim()
            val h = habits.getOrPut(id) { Habit(t.x, 0, 0) }
            h.seen++; if (t.f >= 1) h.done++
        }
    }
    val hs = habits.values.filter { it.seen >= 3 }
    val kept = hs.filter { it.done > 0 }.sortedWith(compareByDescending<Habit> { it.done.toDouble() / it.seen }.thenByDescending { it.done }).take(3)
    val missed = hs.filter { it.done.toDouble() / it.seen < 0.5 }.sortedWith(compareBy<Habit> { it.done.toDouble() / it.seen }.thenByDescending { it.seen }).take(2)
    return Review(keys.size, span, avg, best, days[best]!!.s, worst, days[worst]!!.s, good, streak, minutes, wasted, td, tt, nc, prevAvg?.let { avg - it }, bars, weeks,
        cats.entries.filter { it.value > 0 }.sortedByDescending { it.value }.map { it.key to it.value }, kept, missed)
}
