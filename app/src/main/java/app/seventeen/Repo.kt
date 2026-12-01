package app.seventeen

import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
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

private fun tally(v: Any?): MutableMap<String, Long> {
    val out = mutableMapOf<String, Long>()
    mapOf2(v).forEach { (k, x) -> val n = num(x).roundToLong(); if (n > 0) out[k] = n }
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

/** Read the parts from a stored day, with the same clean-up the website does (older days, and days written by older versions). */
fun partsOf(d: Map<String, Any?>?): DayParts {
    val dd = d ?: emptyMap()
    val rn = mapOf2(dd["rn"])
    val rs = runSum(rn)
    val tIn = tally(dd["t"]); val kIn = tally(dd["ck"])
    val t0: MutableMap<String, Long>; val k0: MutableMap<String, Long>
    if (dd["t0"] is Map<*, *>) {
        t0 = tally(dd["t0"]); k0 = tally(dd["k0"])
        (tIn.keys + t0.keys + rs.keys).forEach { k ->
            val der = max(0L, (t0[k] ?: 0L) + (rs[k] ?: 0L)); val cur = tIn[k] ?: 0L
            if (abs(cur - der) > 1 && dd["t"] is Map<*, *>) t0[k] = (t0[k] ?: 0L) + (cur - der)
        }
        if (dd["ck"] is Map<*, *>) (kIn.keys + k0.keys + rs.keys).forEach { k ->
            val der = max(0L, (k0[k] ?: 0L) + (rs[k] ?: 0L)); val cur = kIn[k] ?: 0L
            if (abs(cur - der) > 1) k0[k] = (k0[k] ?: 0L) + (cur - der)
        }
    } else {
        t0 = mutableMapOf(); k0 = mutableMapOf()
        tIn.forEach { (k, v) -> val x = v - (rs[k] ?: 0L); if (x != 0L) t0[k] = x }
        kIn.forEach { (k, v) -> val x = v - (rs[k] ?: 0L); if (x != 0L) k0[k] = x }
    }
    t0.entries.removeAll { it.value <= 0L }; k0.entries.removeAll { it.value <= 0L }
    return DayParts(t0, k0, rn)
}

object Repo {
    private val db get() = FirebaseFirestore.getInstance()
    fun acctRef(uid: String) = db.collection("users").document(uid)
    fun dayRef(uid: String, key: String) = acctRef(uid).collection("days").document(key)

    private fun freshDay(key: String, p: DayParts, acct: Map<String, Any?>, plan: Map<String, Any?>?): MutableMap<String, Any?> {
        val m = mutableMapOf<String, Any?>("key" to key, "t" to p.t(), "ck" to p.ck(), "t0" to p.t0, "k0" to p.k0, "rn" to p.rn)
        if (key == todayKey() && acct["setupDone"] == true && acct["ncDefault"] == true) m["nc"] = true
        if (plan != null) m["plan"] = plan
        return m
    }

    /** Save the hours of one run (start to end) into a day. The run keeps the same name while it grows, so saving it again never counts it twice. */
    suspend fun upsertRun(uid: String, acct: Map<String, Any?>, dayKey: String, runKey: String, cat: String, a: Long, b: Long) {
        val ref = dayRef(uid, dayKey)
        db.runTransaction { tx ->
            val snap = tx.get(ref)
            val d = snap.data
            if (d?.get("nc") == true) throw IllegalStateException("This day is locked (no-cheat).")
            val p = partsOf(d)
            val cur = p.rn[runKey] as? List<*>
            val na = if (cur != null && cur.size >= 3) min(num(cur[1]).roundToLong(), a) else a
            val nb = if (cur != null && cur.size >= 3) max(num(cur[2]).roundToLong(), b) else b
            p.rn[runKey] = listOf(cat, na, nb)
            if (snap.exists()) tx.update(ref, FieldPath.of("rn", runKey), p.rn[runKey], FieldPath.of("t0"), p.t0, FieldPath.of("k0"), p.k0, FieldPath.of("t"), p.t(), FieldPath.of("ck"), p.ck())
            else tx.set(ref, freshDay(dayKey, p, acct, null))
            null
        }.await()
    }

    /** Add (or take away) hours by hand, which goes into the non-clock part of the day. */
    suspend fun addMillis(uid: String, acct: Map<String, Any?>, dayKey: String, cat: String, delta: Long) {
        val ref = dayRef(uid, dayKey)
        db.runTransaction { tx ->
            val snap = tx.get(ref)
            val d = snap.data
            if (d?.get("nc") == true) throw IllegalStateException("This day is locked (no-cheat).")
            val p = partsOf(d)
            val v = max(0L, (p.t0[cat] ?: 0L) + delta)
            if (v > 0) p.t0[cat] = v else p.t0.remove(cat)
            if (snap.exists()) tx.update(ref, FieldPath.of("t0"), p.t0, FieldPath.of("k0"), p.k0, FieldPath.of("t"), p.t(), FieldPath.of("ck"), p.ck())
            else tx.set(ref, freshDay(dayKey, p, acct, null))
            null
        }.await()
    }

    /** Change the checklist of a day. The change is applied to the newest copy in the cloud, in one step. */
    suspend fun changePlan(uid: String, acct: Map<String, Any?>, dayKey: String, f: (MutableMap<String, Any?>, MutableList<MutableMap<String, Any?>>) -> Unit) {
        val ref = dayRef(uid, dayKey)
        db.runTransaction { tx ->
            val snap = tx.get(ref)
            val d = snap.data
            val plan = mapOf2(d?.get("plan"))
            if (plan.isEmpty()) { plan["locked"] = false; plan["at"] = 0L }
            val tasks = ((plan["tasks"] as? List<*>) ?: emptyList<Any>()).map { mapOf2(it) }.toMutableList()
            f(plan, tasks)
            plan["tasks"] = tasks
            if (snap.exists()) tx.update(ref, FieldPath.of("plan"), plan)
            else tx.set(ref, freshDay(dayKey, partsOf(null), acct, plan))
            null
        }.await()
    }
}

/** Split a time span at local midnights. */
fun splitDays(a: Long, b: Long): List<Triple<String, Long, Long>> {
    val out = mutableListOf<Triple<String, Long, Long>>()
    var cur = a; var guard = 0
    while (cur < b && guard++ < 40) {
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
suspend fun saveSettings(uid: String, today: String, cats: List<Map<String, Any?>>, chk: Int, ncDefault: Boolean) {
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
        next["cats"] = cats; next["chk"] = chk.toLong(); next["catMode"] = "custom"
        val log = ((a["cfgLog"] as? List<*>) ?: emptyList<Any>()).mapNotNull { it as? Map<String, Any?> }.toMutableList()
        if (log.none { it["id"] == today }) { log.add(mapOf("id" to today, "cfg" to prev)); log.sortBy { it["id"] as String }; while (log.size > 24) log.removeAt(0) }
        tx.update(ref, FieldPath.of("cfg"), next, FieldPath.of("cfgLog"), log, FieldPath.of("ncDefault"), ncDefault)
        null
    }.await()
}
