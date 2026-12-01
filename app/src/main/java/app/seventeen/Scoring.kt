package app.seventeen

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The same scoring as the website (logic.js). All durations are milliseconds. */
const val HOUR = 3_600_000.0
const val MINUTE = 60_000.0
const val CHECK_POINTS = 40.0
const val WASTE = "w"

data class Cat(val id: String, val name: String, val hours: Double, val weight: Double)
data class Rule(val start: Double, val r1: Double, val z2: Double, val r2: Double)
data class Cfg(val cats: List<Cat>, val wasteOn: Boolean, val rule: Rule, val chk: Double, val idleOn: Boolean)
data class Part(val name: String, val ms: Double, val target: Double, val got: Double, val max: Double)
data class Breakdown(
    val parts: List<Part>, val check: Double, val checkMax: Double, val penalty: Int, val total: Int,
    val planCount: Int, val planDone: Int, val wasted: Double, val tracked: Double, val started: Boolean,
)

private val DEFAULT_RULE = Rule(5.0, 12.0, 8.0, 6.0)
private val LEGACY_RULE = Rule(4.0, 12.0, 6.0, 6.0)

fun num(v: Any?): Double = when (v) { is Number -> v.toDouble(); is String -> v.toDoubleOrNull() ?: 0.0; else -> 0.0 }

@Suppress("UNCHECKED_CAST")
fun parseCfg(raw: Any?): Cfg {
    val c = raw as? Map<String, Any?> ?: emptyMap()
    val cats = ((c["cats"] as? List<*>) ?: emptyList<Any>()).take(4).mapNotNull { x ->
        val m = x as? Map<String, Any?> ?: return@mapNotNull null
        val name = (m["name"] as? String)?.trim().orEmpty()
        if (name.isEmpty()) null else Cat((m["id"] as? String).orEmpty(), name, num(m["hours"]).let { if (it <= 0) 1.0 else it.coerceIn(0.25, 16.0) }, num(m["weight"]).let { if (it <= 0) 1.0 else it.coerceIn(0.5, 20.0) })
    }.ifEmpty { listOf(Cat("study", "Study", 7.0, 3.0), Cat("prod", "Productive", 4.0, 1.0)) }
    val w = c["waste"] as? Map<String, Any?> ?: emptyMap()
    val custom = w["mode"] == "custom"
    val rule = if (custom) {
        val start = if (num(w["start"]) >= 0 && w["start"] != null) num(w["start"]).coerceIn(0.0, 16.0) else 5.0
        val z2 = (if (w["z2"] != null && num(w["z2"]) >= 0) num(w["z2"]).coerceIn(0.0, 17.0) else 8.0).let { max(it, start) }
        Rule(start, (num(w["r1"]).takeIf { it > 0 } ?: 12.0).coerceIn(1.0, 120.0), z2, (num(w["r2"]).takeIf { it > 0 } ?: 6.0).coerceIn(1.0, 120.0))
    } else if (num(w["v"]) == 2.0) DEFAULT_RULE else LEGACY_RULE
    val idle = c["idle"] as? Map<String, Any?> ?: emptyMap()
    val chk = if (c["chk"] == null || num(c["chk"]).isNaN()) CHECK_POINTS else num(c["chk"]).roundToInt().toDouble().coerceIn(10.0, 90.0)
    return Cfg(cats, w["on"] != false, rule, chk, idle["on"] == true)
}

/** Which rules a day was scored under (cfgLog keeps the older rules for older days). */
@Suppress("UNCHECKED_CAST")
fun cfgAt(acct: Map<String, Any?>, key: String, today: String): Cfg {
    val log = acct["cfgLog"] as? List<*>
    if (log != null && key < today) {
        for (e in log) {
            val m = e as? Map<String, Any?> ?: continue
            if ((m["id"] as? String ?: "") > key) return parseCfg(m["cfg"])
        }
    }
    return parseCfg(acct["cfg"])
}

fun penaltyPoints(w: Double, r: Rule): Int {
    val s = r.start * HOUR
    val z = max(r.z2, r.start) * HOUR
    if (!(w > s)) return 0
    var p = floor((min(w, z) - s) / (r.r1 * MINUTE)).toInt()
    if (w > z) p += floor((w - z) / (r.r2 * MINUTE)).toInt()
    return p
}

@Suppress("UNCHECKED_CAST")
fun breakdown(day: Map<String, Any?>?, cfg: Cfg): Breakdown {
    val d = day ?: emptyMap()
    val t = d["t"] as? Map<String, Any?> ?: emptyMap()
    val plan = d["plan"] as? Map<String, Any?>
    val tasks = (plan?.get("tasks") as? List<*>)?.mapNotNull { it as? Map<String, Any?> } ?: emptyList()
    var ptotal = 0.0; var pdone = 0.0; var pcount = 0
    for (tk in tasks) {
        val wt = num(tk["weight"]).let { if (it > 0) it else 0.0 }
        val f = if (tk["kind"] == "counter") { val tg = num(tk["target"]); if (tg > 0) (num(tk["count"]) / tg).coerceIn(0.0, 1.0) else 0.0 } else if (tk["done"] == true) 1.0 else 0.0
        ptotal += wt; pdone += wt * f; if (f >= 1.0) pcount++
    }
    val locked = plan?.get("locked") == true
    val has = locked && tasks.isNotEmpty() && ptotal > 0
    val chk = if (cfg.chk > 0) cfg.chk else CHECK_POINTS
    val timeMax = if (has) 100 - chk else 100.0
    val wsum = cfg.cats.sumOf { it.weight }.let { if (it == 0.0) 1.0 else it }
    var tracked = 0.0; var got = 0.0
    val parts = cfg.cats.map { c ->
        val ms = max(0.0, num(t[c.id])); val mx = timeMax * c.weight / wsum; val target = c.hours * HOUR
        val g = min(ms / target, 1.0) * mx
        tracked += ms; got += g
        Part(c.name, ms, target, g, mx)
    }
    val explicitW = max(0.0, num(t[WASTE]))
    val wasted = if (cfg.wasteOn) explicitW else 0.0
    if (cfg.wasteOn) tracked += explicitW
    val check = if (has) chk * pdone / ptotal else 0.0
    val penalty = if (cfg.wasteOn) penaltyPoints(wasted, cfg.rule) else 0
    val total = (got + check - penalty).roundToInt().coerceIn(0, 100)
    return Breakdown(parts, check, if (has) chk else 0.0, penalty, total, tasks.size, pcount, wasted, tracked, tracked > 0 || has)
}

fun tierOf(b: Breakdown): String {
    if (!b.started) return "Nothing logged yet"
    val n = b.total
    return if (n >= 90) "Locked in" else if (n >= 75) "Strong day" else if (n >= 60) "Steady" else if (n >= 40) "Slipping" else "Off day"
}

fun fmtHM(ms: Double): String {
    val m = floor(max(0.0, ms) / MINUTE).toInt(); val h = m / 60
    return if (h > 0) "${h}h ${(m % 60).toString().padStart(2, '0')}m" else "${m % 60}m"
}

const val STREAK_RULE_FROM = "2026-11-22"
fun dayNum(k: String): Long { val p = k.split("-"); return java.time.LocalDate.of(p[0].toInt(), p[1].toInt(), p[2].toInt()).toEpochDay() }
fun streakActive(key: String, b: Breakdown): Boolean {
    val effort = b.parts.sumOf { it.ms }
    return if (key >= STREAK_RULE_FROM) effort >= MINUTE else (b.planCount > 0 || effort > 0)
}

class Stats(val avg7: Int?, val avg7Count: Int, val bestScore: Int?, val bestKey: String?, val streak: Int, val total: Int)
fun computeStats(entries: List<Triple<String, Int, Boolean>>, today: String): Stats {
    val t = dayNum(today)
    val last7 = entries.filter { val n = dayNum(it.first); n > t - 7 && n <= t }
    val avg = if (last7.isEmpty()) null else Math.round(last7.sumOf { it.second }.toDouble() / last7.size).toInt()
    val best = entries.maxByOrNull { it.second }
    val set = entries.filter { it.third }.map { dayNum(it.first) }.toSet()
    var cur = if (set.contains(t)) t else t - 1; var s = 0
    while (set.contains(cur)) { s++; cur-- }
    return Stats(avg, last7.size, best?.second, best?.first, s, entries.size)
}
