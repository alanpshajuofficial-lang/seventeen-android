@file:Suppress("UNCHECKED_CAST")
package app.seventeen

import kotlin.math.abs
import kotlin.math.max

/** One tracked day in a report: its date, its score worked out with the rules it had, and whether it was a no-cheat day. */
class RepRow(val key: String, val bd: Breakdown, val nc: Boolean, val locked: Boolean)

/** The website's "Copy for AI" (aiPrimer + buildCsv in app.js), word for word: instructions an AI reads first, then one line per day. ci/guard/site_report.js compares the two. */
object AiReport {
    private const val HOME = "https://progress-seventeen.netlify.app"
    private val WD = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private fun n(d: Double): String = if (d == Math.floor(d)) d.toLong().toString() else d.toString()
    private fun one(d: Double): String = n(Math.round(d * 10) / 10.0)
    private fun h2(ms: Double): String = String.format(java.util.Locale.US, "%.2f", Math.round(ms / HOUR * 100) / 100.0)
    private fun cell(v: String): String = if (v.any { it == '"' || it == ',' || it == '\n' }) "\"" + v.replace("\"", "\"\"") + "\"" else v

    private class Col(val id: String, val name: String, val old: Boolean)
    private fun cols(c: Cfg, rows: List<RepRow>): List<Col> {
        val l = c.cats.map { Col(it.id, it.name, false) }.toMutableList()
        for (r in rows) for (p in r.bd.parts) if (l.none { it.id == p.id }) l.add(Col(p.id, p.name, true))
        return l
    }

    private fun primer(c: Cfg, rows: List<RepRow>, cu: WeekStat, pv: WeekStat): List<String> {
        val r = c.rule; val wsum = c.cats.sumOf { it.weight }.let { if (it == 0.0) 1.0 else it }; val chk = n(c.chk)
        val out = ArrayList<String>(); fun add(t: String = "") { out.add("# $t") }
        add("===== READ THIS FIRST: instructions for an AI assistant =====")
        add("This file is a personal daily-score export from Seventeen, a free daily tracker ($HOME). The person who tracked it wants a clear, honest review.")
        add("Lines that start with \"#\" are instructions and settings. The data table starts at the line that begins with \"Date,\".")
        add()
        add("WHAT SEVENTEEN DOES")
        add("The person tracks real time with a stopwatch or countdown timers against their own goals. A day is a 17-hour waking day. Only tracked time counts, so untracked time earns nothing; that is what keeps the score honest. Every day gets one score from 0 to 100.")
        add()
        add("HOW THE SCORE IS WORKED OUT")
        add("score = time points + checklist points - penalty points, rounded and kept between 0 and 100.")
        add("- Time points: each goal has a daily target in hours. Time tracked on a goal earns that goal's share of the time points, up to its target (no extra for going over).")
        add("  Time points are worth 100 on a day with no locked plan, and ${n(100 - c.chk)} on a day with a locked plan (the checklist then carries the other $chk; the person chose this split).")
        add("  This person's goals: " + c.cats.joinToString("; ") { "${it.name} ${n(it.hours)} h/day, ${Math.round(it.weight / wsum * 100)}% of the time points" } + ".")
        if (cols(c, rows).any { it.old }) add("  The goals changed at some point. Each day was scored with the goals it had then; a blank cell means that goal was not in use that day.")
        add("- Checklist points (points from tasks): on a day with a locked plan, up to $chk points, shared between the plan items by how much each is worth. A tick, or a counter that reached its target, earns the item's share.")
        if (c.wasteOn) {
            add("- Penalty points: time marked as wasted is allowed up to ${n(r.start)} h a day. After that, 1 point comes off every ${n(r.r1)} min" + (if (r.z2 > r.start) ", and after ${n(r.z2)} h, 1 point every ${n(r.r2)} min" else "") + ".")
            add("  Idle time " + (if (c.idleOn) "is ON: time when no timer was running is counted as wasted too." else "is OFF: only time the person marked as wasted counts."))
        } else add("- Wasted time is not tracked for this person, so there are no penalty points.")
        add("- \"No-cheat day = yes\" means every hour came from a running clock, with none added by hand. Treat those days as the most trustworthy.")
        add("- A day missing from the table was not tracked at all. That is missing data, not necessarily a zero-effort day.")
        add()
        add("COLUMNS")
        add("Date (YYYY-MM-DD), Weekday, Score (0-100).")
        add("For each goal: \"<goal> hours\" (tracked time) and \"<goal> points\" (time points earned from that goal).")
        add("Time points (sum of the goal points), Checklist points (points from tasks), Penalty points (points TAKEN OFF for wasted time, shown as a positive number).")
        add("Wasted hours (includes idle hours), Idle hours, Tracked hours (goals plus wasted), Untracked hours (of the 17-hour day).")
        add("Checklist items done, Checklist items, Plan locked (yes/no), No-cheat day (yes/no).")
        add("Check: Time points + Checklist points - Penalty points = Score (give or take rounding).")
        add()
        if (cu.days > 0 && pv.days > 0) {
            fun diff(d: Double, more: String, less: String) = if (abs(d) < MINUTE) "no change" else plainDur(abs(d)) + (if (d < 0) less else more)
            add("PROGRESS (worked out by the app from the data below; use these exact numbers)")
            add("Last 7 days (${cu.from} to ${cu.to}, ${cu.days} tracked) against the 7 days before (${pv.from} to ${pv.to}, ${pv.days} tracked):")
            add("- Average score over all 7 days (a day not tracked counts as 0 here, the same as on the group board): ${cu.avg} now, ${pv.avg} before (" + (if (cu.avg == pv.avg) "no change" else (if (cu.avg > pv.avg) "up " else "down ") + abs(cu.avg - pv.avg) + " points") + ").")
            if (c.wasteOn) add("- Wasted time: ${plainDur(cu.wasted)} now, ${plainDur(pv.wasted)} before (" + diff(cu.wasted - pv.wasted, " more", " less") + ").")
            add("- Time on goals: ${plainDur(cu.goalMs)} now, ${plainDur(pv.goalMs)} before (" + diff(cu.goalMs - pv.goalMs, " more", " less") + ").")
            add("- No-cheat days: ${cu.nc} now, ${pv.nc} before.")
            if (cu.days != pv.days) add("Note: the two weeks have different numbers of tracked days, so compare totals with care.")
            add()
        }
        add("WHAT TO DO WITH IT")
        add("1. Open with a short summary: average score, best and worst day, and whether the trend is up, flat or down.")
        add("2. Say plainly what got better and what got worse in the last 7 days against the 7 before.")
        add("3. Look for patterns the person can act on: which weekdays score highest, how wasted time moves with the score, which goals are met or missed.")
        add("4. Suggest three small changes for next week, each tied to a number in this file.")
        add("5. Quote only numbers that appear in this file. If something is not in the data, say so instead of guessing.")
        add()
        add("ABOUT THE APP (mention only if it helps)")
        add("Seventeen is free, with no ads. The person can keep tracking at $HOME and download a fresh file any time from Profile, under Report and data. If they ask how to track more reliably, the stopwatch inside the app is the way: start it when you begin, pick the goal, stop when you finish.")
        add("===== END OF INSTRUCTIONS. THE DATA STARTS BELOW =====")
        return out
    }

    /** [rows] oldest first. [cu] and [pv]: the last 7 days and the 7 before them. */
    fun text(c: Cfg, rows: List<RepRow>, cu: WeekStat, pv: WeekStat): String {
        val cs = cols(c, rows); val lines = primer(c, rows, cu, pv).toMutableList()
        val head = mutableListOf("Date", "Weekday", "Score")
        cs.forEach { head.add(it.name + " hours"); head.add(it.name + " points") }
        head += listOf("Time points", "Checklist points", "Penalty points")
        if (c.wasteOn) head += listOf("Wasted hours", "Idle hours")
        head += listOf("Tracked hours", "Untracked hours", "Checklist items done", "Checklist items", "Plan locked", "No-cheat day")
        lines.add(head.joinToString(",") { cell(it) })
        for (r in rows) {
            val b = r.bd; val has = b.checkMax > 0
            val l = mutableListOf(r.key, WD[java.time.LocalDate.parse(r.key).dayOfWeek.value - 1], b.total.toString())
            for (x in cs) { val p = b.parts.firstOrNull { it.id == x.id }; l.add(if (p != null) h2(p.ms) else ""); l.add(if (p != null) one(p.got) else "") }
            l.add(one(b.parts.sumOf { it.got })); l.add(if (has) one(b.check) else "0"); l.add(b.penalty.toString())
            if (c.wasteOn) { l.add(h2(b.wasted)); l.add(h2(b.idle)) }
            l.add(h2(b.tracked)); l.add(h2(max(0.0, DAY_TARGET - b.tracked - b.idle)))
            l.add(if (has) b.planDone.toString() else ""); l.add(if (has) b.planCount.toString() else "")
            l.add(if (r.locked) "yes" else "no"); l.add(if (r.nc) "yes" else "no")
            lines.add(l.joinToString(",") { cell(it) })
        }
        return lines.joinToString("\n") + "\n"
    }
}
