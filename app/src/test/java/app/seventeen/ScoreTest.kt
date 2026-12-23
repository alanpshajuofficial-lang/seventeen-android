package app.seventeen

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
/** The score guard, app half: the app must count exactly the hours the website counts. If this fails, no app is built. */
class ScoreTest {
    private fun j(v: Any?): Any? = when (v) {
        is JSONObject -> v.keys().asSequence().associateWith { j(v.get(it)) }
        is JSONArray -> (0 until v.length()).map { j(v.get(it)) }
        else -> v
    }
    @Suppress("UNCHECKED_CAST") private fun m(o: JSONObject) = j(o) as Map<String, Any?>
    private fun longs(o: Map<String, Any?>) = o.mapValues { num(it.value).toLong() }.filterValues { it != 0L }.toSortedMap()
    private val M = 60000L

    @Test fun sameHoursAsTheWebsite() {
        val a = JSONArray(javaClass.getResource("/score_cases.json")!!.readText())
        assertTrue(a.length() > 300)
        for (i in 0 until a.length()) {
            val c = a.getJSONObject(i); val p = partsOf(m(c.getJSONObject("d")))
            assertEquals(c.getString("name"), longs(m(c.getJSONObject("t"))), p.t().toSortedMap())
            assertEquals(c.getString("name") + " (clock hours)", longs(m(c.getJSONObject("ck"))), p.ck().toSortedMap())
        }
    }

    private fun acct(kind: String, cat: String, start: Long): Map<String, Any?> {
        val o = mapOf("id" to "x", "running" to true, "cat" to cat, "rs" to start, "mark" to start, "t0" to start, "endAt" to start + 600 * M)
        val cfg = mapOf("cats" to listOf(mapOf("id" to "study", "name" to "Study", "hours" to 8L, "weight" to 1L)))
        return mapOf("cfg" to cfg, "sw" to if (kind == "sw") o else emptyMap<String, Any?>(), "timers" to if (kind == "timer") listOf(o) else emptyList<Any>())
    }

    /** a running stopwatch or timer counts at once, not only after the next save */
    @Test fun runningClockCountsLive() {
        val key = "2026-12-23"; val s = dayStartMs(key) + 600 * M
        for (kind in listOf("sw", "timer")) for (day in listOf<Map<String, Any?>?>(null, mapOf("t" to mapOf("study" to 30 * M), "ck" to emptyMap<String, Any?>(), "t0" to mapOf("study" to 30 * M), "k0" to emptyMap<String, Any?>(), "rn" to emptyMap<String, Any?>()))) {
            val a = acct(kind, "study", s); val was = if (day == null) 0L else 30L
            val live = Clocks.withLive(day, a, key, s + 53 * M)
            val b = breakdown(live, parseCfg(a["cfg"]))
            assertEquals("$kind, $was min before", (was + 53) * M, b.parts.first { it.name == "Study" }.ms.toLong())
        }
    }

    /** saved half way, then still running: the saved minutes are not counted twice */
    @Test fun savedRunIsNotCountedTwice() {
        val key = "2026-12-23"; val s = dayStartMs(key) + 600 * M; val a = acct("sw", "study", s)
        val day = mapOf("tv" to 2L, "t" to mapOf("study" to 40 * M), "ck" to mapOf("study" to 40 * M), "t0" to emptyMap<String, Any?>(), "k0" to emptyMap<String, Any?>(), "rn" to mapOf("study@w$s" to listOf("study", s, s + 40 * M)))
        assertEquals(53 * M, breakdown(Clocks.withLive(day, a, key, s + 53 * M), parseCfg(a["cfg"])).parts.first { it.name == "Study" }.ms.toLong())
    }

    /** a stopwatch with no goal picked is not counted, as the screen says */
    @Test fun noGoalIsNotCounted() {
        val key = "2026-12-23"; val s = dayStartMs(key) + 600 * M; val a = acct("sw", "", s)
        assertEquals(0L, breakdown(Clocks.withLive(null, a, key, s + 53 * M), parseCfg(a["cfg"])).parts.sumOf { it.ms }.toLong())
    }
}
