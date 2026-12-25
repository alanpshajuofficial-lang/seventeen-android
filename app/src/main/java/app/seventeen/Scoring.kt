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
@androidx.compose.runtime.Immutable data class Cfg(val cats: List<Cat>, val wasteOn: Boolean, val rule: Rule, val chk: Double, val idleOn: Boolean, val idleMode: String = "first", val idleAt: String = "05:00", val idleEnd: String = "", val idleSince: Double = 0.0, val custom: Boolean = false)
data class Part(val name: String, val ms: Double, val target: Double, val got: Double, val max: Double, val id: String = "")
data class Breakdown(
    val parts: List<Part>, val check: Double, val checkMax: Double, val penalty: Int, val total: Int,
    val planCount: Int, val planDone: Int, val wasted: Double, val tracked: Double, val started: Boolean, val idle: Double = 0.0,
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
    val hh = Regex("^\\d{2}:\\d{2}$")
    return Cfg(cats, w["on"] != false, rule, chk, idle["on"] == true, if (idle["mode"] == "time") "time" else "first", (idle["at"] as? String)?.takeIf { hh.matches(it) } ?: "05:00", (idle["end"] as? String)?.takeIf { hh.matches(it) } ?: "", max(0.0, num(idle["since"])), custom)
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
fun breakdown(day: Map<String, Any?>?, cfg: Cfg, idle: Double = 0.0): Breakdown {
    val d = day ?: emptyMap()
    val t: Map<String, Any?> = partsOf(d).t() // worked out from the hours and the runs, like the website, never from the stored copy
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
        Part(c.name, ms, target, g, mx, c.id)
    }
    val explicitW = max(0.0, num(t[WASTE]))
    val idleUsed = if (cfg.wasteOn) max(0.0, idle) else 0.0
    val wasted = if (cfg.wasteOn) explicitW + idleUsed else 0.0
    if (cfg.wasteOn) tracked += explicitW
    val check = if (has) chk * pdone / ptotal else 0.0
    val penalty = if (cfg.wasteOn) penaltyPoints(wasted, cfg.rule) else 0
    val total = (got + check - penalty).roundToInt().coerceIn(0, 100)
    return Breakdown(parts, check, if (has) chk else 0.0, penalty, total, tasks.size, pcount, wasted, tracked, tracked > 0 || has || idleUsed > 0, idleUsed)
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
    // the same rule as the Board and the website: always 7 days, and a day not tracked counts as 0
    val avg = if (last7.isEmpty()) null else Math.round(last7.sumOf { it.second } / 7.0).toInt()
    val best = entries.maxByOrNull { it.second }
    val set = entries.filter { it.third }.map { dayNum(it.first) }.toSet()
    var cur = if (set.contains(t)) t else t - 1; var s = 0
    while (set.contains(cur)) { s++; cur-- }
    return Stats(avg, last7.size, best?.second, best?.first, s, entries.size)
}

/** Seven days that end on [to]. The average counts a day not tracked as 0, like the Board. */
class WeekStat(val days: Int, val avg: Int, val wasted: Double, val goalMs: Double, val nc: Int, val from: String, val to: String)
fun plusDays(k: String, n: Long): String = java.time.LocalDate.parse(k).plusDays(n).toString()
/** [day] gives a day's score and whether it was a no-cheat day, or null when nothing was tracked. */
fun weekStat(end: String, day: (String) -> Pair<Breakdown, Boolean>?): WeekStat {
    var days = 0; var sum = 0; var wasted = 0.0; var goal = 0.0; var nc = 0
    for (i in 0 until 7) {
        val (b, isNc) = day(plusDays(end, -i.toLong())) ?: continue
        days++; sum += b.total; wasted += b.wasted; goal += b.parts.sumOf { it.ms }; if (isNc) nc++
    }
    return WeekStat(days, Math.round(sum / 7.0).toInt(), wasted, goal, nc, plusDays(end, -6), end)
}
fun plainDur(ms: Double): String {
    val m = Math.round(max(0.0, ms) / MINUTE).toInt(); val h = m / 60; val mm = m % 60
    return if (h == 0) "$mm min" else if (mm > 0) "$h h $mm min" else if (h == 1) "1 hour" else "$h hours"
}


const val DAY_TARGET = 17 * 3_600_000L
fun dayStartMs(key: String): Long { val p = key.split("-"); val c = java.util.Calendar.getInstance(); c.clear(); c.set(p[0].toInt(), p[1].toInt() - 1, p[2].toInt(), 0, 0, 0); return c.timeInMillis }
fun dayEndMs(key: String): Long { val c = java.util.Calendar.getInstance(); c.timeInMillis = dayStartMs(key); c.add(java.util.Calendar.DAY_OF_MONTH, 1); return c.timeInMillis }
fun atTime(key: String, hhmm: String): Long { val p = hhmm.split(":"); val c = java.util.Calendar.getInstance(); c.timeInMillis = dayStartMs(key); c.set(java.util.Calendar.HOUR_OF_DAY, p[0].toInt()); c.set(java.util.Calendar.MINUTE, p[1].toInt()); return c.timeInMillis }
fun idleEndOf(c: Cfg): String = if (c.idleMode == "time" && c.idleEnd.isNotEmpty() && c.idleEnd != "00:00" && c.idleEnd <= c.idleAt) "" else c.idleEnd
fun windowFor(key: String, startMs: Long, endHHMM: String): Pair<Long, Long> {
    var end = min(startMs + DAY_TARGET, dayEndMs(key))
    if (Regex("^\\d{2}:\\d{2}$").matches(endHHMM) && endHHMM != "00:00") end = min(end, atTime(key, endHHMM))
    return Pair(startMs, max(startMs, end))
}
fun trackedIn(t: Map<String, Long>, c: Cfg): Double { var n = max(0L, t[WASTE] ?: 0L).toDouble(); c.cats.forEach { n += max(0L, t[it.id] ?: 0L) }; return n }
fun idleMsOf(win: List<*>?, trackedMs: Double, now: Long): Double {
    if (win == null || win.size < 3) return 0.0
    if (win.size > 3 && num(win[3]) >= 0) return num(win[3])
    return max(0.0, min(now.toDouble(), num(win[1])) - num(win[0]) - trackedMs)
}
/** Idle time a day has counted as wasted so far (the window the day opened with, minus whatever was tracked in it). */
fun dayIdle(d: Map<String, Any?>?, c: Cfg, now: Long): Double {
    if (!c.wasteOn || d == null) return 0.0
    val win = d["win"] as? List<*> ?: return 0.0
    val t = partsOf(d).t()
    return idleMsOf(win, max(0.0, trackedIn(t, c) - num(win.getOrNull(2))), now)
}
fun breakdownAt(d: Map<String, Any?>?, c: Cfg, now: Long): Breakdown = breakdown(d, c, dayIdle(d, c, now))

/** Spectrum used for day colours (same five colours as the website). */
fun spectrum(score: Int): androidx.compose.ui.graphics.Color {
    val pts = listOf(0 to intArrayOf(255, 92, 48), 25 to intArrayOf(255, 170, 70), 50 to intArrayOf(160, 112, 255), 75 to intArrayOf(78, 150, 255), 100 to intArrayOf(175, 226, 255))
    val s = score.coerceIn(0, 100)
    for (i in 1 until pts.size) {
        if (s <= pts[i].first) {
            val a = pts[i - 1]; val b = pts[i]; val f = (s - a.first).toFloat() / (b.first - a.first)
            return androidx.compose.ui.graphics.Color((a.second[0] + (b.second[0] - a.second[0]) * f).toInt(), (a.second[1] + (b.second[1] - a.second[1]) * f).toInt(), (a.second[2] + (b.second[2] - a.second[2]) * f).toInt())
        }
    }
    return androidx.compose.ui.graphics.Color(175, 226, 255)
}
