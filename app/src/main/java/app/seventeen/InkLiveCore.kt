package app.seventeen

import org.json.JSONArray
import org.json.JSONObject

/** What the live engine asks of the app around it. Everything runs on one thread. */
interface LiveOut {
    /** puts one message into the room and gives back its name; later the app calls core.ack or core.fail with that name */
    fun send(op: JSONObject): String
    fun delPage(key: String)
    /** call core.flush() in ms from now (an earlier call that is already planned stays) */
    fun later(ms: Long)
    /** the one copy of a page that this device shows and saves */
    fun page(lid: String): JSONObject?
    fun list(nid: String): List<String>
    fun setList(nid: String, l: List<String>)
    fun newPage(lid: String, nid: String, page: JSONObject)
    fun dropPage(lid: String, nid: String)
    /** the text a thing is compared by */
    fun text(o: JSONObject): String
    /** these things leave the page, these are put on it (LiveCore.put does the work on the page itself). one = a single change while looking, so a line may appear as if it is being written */
    fun show(lid: String, gone: Set<String>, put: List<JSONObject>, one: Boolean)
    /** the order of things on a page, or its paper, was changed */
    fun changed(lid: String)
    fun save(lid: String)
    fun saveBase()
    fun part(lid: String, op: JSONObject)
    fun partEnd(id: String)
    fun laser(op: JSONObject)
    fun media(o: JSONObject)
    fun piece(op: JSONObject)
    fun gone(name: String, old: Boolean)
    fun trouble(limit: Boolean)
}

/** A page of the room as the host put it there: its paper, and its things as checked text. Made away from the screen's own thread (LiveCore.page). */
class LivePg(val key: String, val ni: Int, val paper: String, val things: List<Pair<String, String>>)
/** One message from the room, already read and checked. Made away from the screen's own thread (LiveCore.read). */
class LiveMsg(val k: String, val pg: String, val op: JSONObject, val things: List<Pair<String, String?>>)

/**
 * Live sharing, the same engine as the website's (apps/ink/ink.js, "live sharing").
 * Every device keeps the same picture of the room: for each thing on each page its newest version and when the server got it (the server's own clock, so wrong clocks do not matter).
 * What changes here is compared with what the room had (base) and sent. What arrives is put on the page unless it was just changed here too; then the last one the server got wins on every device.
 * Opening a note again, or coming back after a lost connection, compares three ways (here, the room, what both had), so nothing goes missing.
 */
class LiveCore(val host: Boolean, val nids: List<String>, val out: LiveOut) {
    var img = false; var aud = false; var rep = false; var ro = false
    class E(val v: String?, val s: String, val doc: String? = null, var alt: E? = null)
    val room = HashMap<String, LinkedHashMap<String, E>>()
    private val base = HashMap<String, LinkedHashMap<String, String>>()
    private val wait = HashMap<String, List<Pair<String, String>>>()
    private val seen = HashSet<String>()
    /** the room's name of a page -> the page here, and back */
    val pmap = LinkedHashMap<String, String>(); val kof = HashMap<String, String>()
    private val kl = HashMap<String, List<String>>()
    private val dt = LinkedHashMap<String, LinkedHashSet<String>?>()
    private val left = HashSet<String>(); private val myp = HashSet<String>()
    private var before: JSONObject? = null
    var ready = false; private set
    private var dn = false; private var busy = false
    val waiting get() = wait.size

    private fun r(k: String) = room.getOrPut(k) { LinkedHashMap() }
    private fun b(k: String) = base.getOrPut(k) { LinkedHashMap() }
    private fun objs(q: JSONObject): JSONArray = q.optJSONArray("o") ?: JSONArray().also { q.put("o", it) }
    private fun can(o: JSONObject?, voices: Boolean = aud): String = canon(o, voices)
    /** answers worked out beforehand, away from the screen's own thread */
    private var memo: Map<String, String>? = null
    private fun can(v: String): String = memo?.get(v) ?: can(JSONObject(v))
    private fun canO(o: JSONObject): String { val m = memo ?: return can(o); return m[out.text(o)] ?: can(o) }
    private fun h(o: JSONObject) = hash(out.text(o))
    private fun pp(q: JSONObject) = LiveFmt.paper(q).toString()

    fun link(key: String, lid: String) { pmap[key] = lid; kof[lid] = key }

    // ---- the room
    private fun put(key: String, id: String, v: String?, s: String, doc: String?): Boolean {
        val m = r(key); val e = m[id]
        if (doc != null) { m[id] = E(v, "~", doc, if (e != null) (if (e.doc != null) e.alt else e) else null); return true }
        if (e?.doc != null) { val a = e.alt; if (a == null || a.s < s) e.alt = E(v, s); return false }
        if (e != null && e.s >= s) return false
        m[id] = E(v, s); return true
    }
    /** the server has my message */
    fun ack(doc: String, s: String) {
        val l = wait.remove(doc) ?: return; val ch = ArrayList<Pair<String, String>>()
        for ((key, id) in l) { val m = r(key); val e = m[id] ?: continue; if (e.doc != doc) continue; val a = e.alt; if (a != null && a.s > s) { m[id] = a; ch.add(key to id) } else m[id] = E(e.v, s) }
        if (ch.isNotEmpty()) show(ch, true); out.saveBase()
    }
    /** the server refused it: it is sent again */
    fun fail(doc: String, limit: Boolean) {
        val l = wait.remove(doc) ?: return
        for ((key, id) in l) { val m = r(key); val e = m[id] ?: continue; if (e.doc != doc) continue; val a = e.alt; if (a != null) m[id] = a else m.remove(id); b(key).remove(id); if (key == PGS) kl.clear() else add(key, id) }
        out.trouble(limit); if (!ro) out.later(if (limit) 60000 else 4000)
    }
    private fun write(op: JSONObject, l: List<Pair<String, String>> = emptyList()): String { val d = out.send(op); if (l.isNotEmpty()) wait[d] = l; return d }

    // ---- what changes here goes out
    private fun add(key: String, id: String?) { if (id == null) dt[key] = null else if (!dt.containsKey(key)) dt[key] = linkedSetOf(id) else dt[key]?.add(id) }
    /** something on this page was added, changed or taken away (ids = null: look at all of it) */
    fun touch(lid: String, ids: Collection<String>?) { if (busy) return; val k = kof[lid] ?: return; if (ids == null) add(k, null) else ids.forEach { add(k, it) }; out.later(250) }
    /** pages of a note were added, moved or taken away, or a page got other paper */
    fun touchNote() { if (busy) return; dn = true; out.later(60) }

    private fun sendPage(key: String, ids: Set<String>?) {
        val lid = pmap[key] ?: return; val q = out.page(lid) ?: return; val B = b(key); val R = r(key); val sn = HashSet<String>()
        class U(val id: String, val j: String, val o: JSONObject)
        val up = ArrayList<U>(); val dl = ArrayList<String>(); val a = objs(q)
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue; val id = o.optString("id"); if (id.isEmpty() || (ids != null && id !in ids)) continue
            if (!LiveFmt.inShare(o, img, aud)) { if (!host) sn.add(id); continue } // only the host decides that photos or recordings go away
            sn.add(id); val k = h(o); if (B[id] == k) continue; B[id] = k
            val s = LiveFmt.shareObj(o, img, aud, rep) ?: continue; val v = R[id]?.v; if (v != null && can(JSONObject(v), true) == can(s, true)) continue
            val j = s.toString(); if (j.length <= 950000) up.add(U(id, j, o))
        }
        for (id in ids?.toList() ?: B.keys.toList()) if (id !in sn && B.containsKey(id)) { B.remove(id); val e = R[id]; if (e == null || e.v != null) dl.add(id) }
        if (up.isEmpty() && dl.isEmpty()) return
        if (up.size + dl.size < 5) {
            for (u in up) put(key, u.id, u.j, "", write(JSONObject().put("k", "u").put("pg", key).put("id", u.id).put("o", JSONObject(u.j)), listOf(key to u.id)))
            for (id in dl) put(key, id, null, "", write(JSONObject().put("k", "d").put("pg", key).put("id", id), listOf(key to id)))
        } else {
            var u = ArrayList<U>(); var n = 0
            fun go(d: List<String>) {
                if (u.isEmpty() && d.isEmpty()) return
                val doc = write(JSONObject().put("k", "m").put("pg", key).put("u", JSONArray().also { x -> u.forEach { x.put(JSONObject(it.j)) } }).put("d", JSONArray(d)), u.map { key to it.id } + d.map { key to it })
                u.forEach { put(key, it.id, it.j, "", doc) }; d.forEach { put(key, it, null, "", doc) }; u = ArrayList(); n = 0
            }
            for (x in up) { if (n > 0 && n + x.j.length > 300000) go(emptyList()); u.add(x); n += x.j.length }
            go(dl)
        }
        up.forEach { if (it.o.optString("t") == "img" || aud) out.media(it.o) }; out.saveBase()
    }
    private fun sendNote(nid: String) {
        val ni = nids.indexOf(nid); if (ni < 0 || nid.isEmpty()) return; val B = b(PGS); val R = r(PGS); val keys = ArrayList<String>(); val pg = out.list(nid)
        for (id in pg) {
            val q = out.page(id); val k0: String? = kof[id]; val key: String = k0 ?: (q ?: continue).optString("lv").ifEmpty { id }
            if (k0 == null) { link(key, id); add(key, null); myp.add(key) }
            keys.add(key); if (q == null) continue
            val v = pp(q); if (B[key] == v) continue; B[key] = v; val e = R[key]?.v; if (e != null && LiveFmt.paper(JSONObject(e).getJSONObject("q")).toString() == v) continue
            put(PGS, key, JSONObject().put("ni", ni).put("q", JSONObject(v)).toString(), "", write(JSONObject().put("k", "g").put("pg", key).put("id", key).put("ni", ni).put("q", JSONObject(v)), listOf(PGS to key)))
        }
        val was = kl[nid] ?: emptyList(); val now = keys.joinToString(",")
        if (host) was.forEach { key -> if (key !in keys && pmap.containsKey(key) && pg.isNotEmpty()) { pmap.remove(key)?.let { kof.remove(it) }; B.remove(key); put(PGS, key, null, "", write(JSONObject().put("k", "g").put("pg", key).put("id", key).put("ni", ni).put("del", 1), listOf(PGS to key))); out.delPage(key) } }
        else was.forEach { if (it !in keys) left.add(it) }
        kl[nid] = keys; val o = "@$ni"
        if (was.isNotEmpty() && was.joinToString(",") != now && B[o] != now) { B[o] = now; put(PGS, o, JSONObject().put("l", JSONArray(keys)).toString(), "", write(JSONObject().put("k", "l").put("id", o).put("ni", ni).put("l", JSONArray(keys)), listOf(PGS to o))) }
        out.saveBase()
    }
    fun flush() {
        if (!ready || ro) return
        if (dn) { dn = false; nids.forEach { sendNote(it) } }
        val l = LinkedHashMap(dt); dt.clear(); l.forEach { (k, ids) -> sendPage(k, ids) }
    }
    /** which thing lies on top of which: sent when that was changed by hand, or when undo put something back in the middle (was = the order before) */
    fun order(lid: String, was: List<String>?) {
        if (!ready || ro) return; val key = kof[lid] ?: return; val q = out.page(lid) ?: return; val a = objs(q); val now = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("id") }
        if (was != null) { val x = now.toSet(); val y = was.toSet(); if (was.filter { it in x } + now.filter { it !in y } == now) return }
        flush(); val id = "$$key"; put(PGS, id, JSONObject().put("l", JSONArray(now)).toString(), "", write(JSONObject().put("k", "o").put("pg", key).put("l", JSONArray(now)), listOf(PGS to id)))
    }
    /** a message that changes nothing for good: a piece of a line, the laser, hello */
    fun say(op: JSONObject) { if (ready && !ro) write(op) }
    /** words that are still being typed: shown at the friends, and replaced (or taken away) when the box is closed */
    fun draft(lid: String, o: JSONObject) {
        val key = kof[lid] ?: return; val id = o.optString("id"); if (!ready || ro || id.isEmpty()) return; val c = LiveFmt.shareObj(o, img, aud, rep) ?: return; val v = r(key)[id]?.v; if (v != null && can(v) == can(c)) return
        b(key)[id] = "typing"; put(key, id, c.toString(), "", write(JSONObject().put("k", "u").put("pg", key).put("id", id).put("o", c), listOf(key to id)))
    }
    /** photos or recordings were switched on or off by the host */
    fun shareChanged(audio: Boolean) {
        if (!ready) return
        if (audio) for ((key, lid) in pmap) { val q = out.page(lid) ?: continue; val B = b(key); val a = objs(q); for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; val id = o.optString("id"); if (B.containsKey(id) && LiveFmt.audios(o).isNotEmpty()) B[id] = "" } }
        pmap.keys.forEach { add(it, null) }; flush()
    }

    /** what this device last agreed on with the room, kept between visits (! = not confirmed yet) */
    fun baseOut(): JSONObject {
        val o = JSONObject()
        for ((key, B) in base) {
            val R = r(key); val m = JSONObject(); val pg = key == PGS
            B.forEach { (id, k) -> m.put(id, if (R[id]?.doc != null || k == "") "!" else if (pg) hash(k) else k) }; R.forEach { (id, e) -> if (e.doc != null && e.v == null) m.put(id, "!") }; o.put(key, m)
        }
        return o.put("#k", JSONArray().also { a -> kof.forEach { (l, k) -> a.put(JSONArray().put(l).put(k)) } })
    }
    fun baseIn(o: JSONObject?) { before = o }
    /** the connection to the room broke: everything is compared again once it is back */
    fun lost() { if (ready) before = baseOut(); ready = false }

    // ---- what arrives
    /** one message from the room; stale = it was already there when this device came in */
    fun arrive(doc: String, msg: LiveMsg, s: String, stale: Boolean, mine: Boolean, ch: ArrayList<Pair<String, String>>) {
        val op = msg.op; val pg = msg.pg
        // my own drawings from before this note was closed and opened again count like everybody's; my own half lines do not
        if (mine && op.optString("k").let { it.length == 1 && it in "axzhf" }) { if (op.optString("k") != "f") out.gone(doc, stale); return }
        val old = stale || !ready
        when (msg.k) {
            "z" -> { if (!old) { pmap[pg]?.let { op.put("pg", it); out.laser(op) } }; out.gone(doc, stale) }
            "h" -> out.gone(doc, stale)
            "a" -> { if (!old) pmap[pg]?.let { out.part(it, op) }; out.gone(doc, stale) }
            "x" -> { out.partEnd(op.optString("id")); out.gone(doc, stale) }
            "f" -> out.piece(op)
            "u", "d", "m" -> for ((id, v) in msg.things) if (put(pg, id, v, s, null)) ch.add(pg to id)
            "g" -> if (put(PGS, pg, if (op.optInt("del") != 0) null else JSONObject().put("ni", op.optInt("ni")).put("q", LiveFmt.paper(op.optJSONObject("q") ?: JSONObject())).toString(), s, null)) ch.add(PGS to pg)
            "o" -> op.optJSONArray("l")?.let { if (put(PGS, "$$pg", JSONObject().put("l", it).toString(), s, null)) ch.add(PGS to "$$pg") }
            "l" -> op.optJSONArray("l")?.let { val id = "@" + op.optInt("ni"); if (put(PGS, id, JSONObject().put("l", it).toString(), s, null)) ch.add(PGS to id) }
        }
    }
    /** true once: this message was not looked at before */
    fun fresh(doc: String) = seen.add(doc)
    fun isMine(doc: String) = wait.containsKey(doc)

    private fun find(q: JSONObject, id: String): JSONObject? { val a = objs(q); for (i in a.length() - 1 downTo 0) { val o = a.optJSONObject(i); if (o != null && o.optString("id") == id) return o }; return null }
    /** the room's version of these things is shown here */
    fun show(ch: List<Pair<String, String>>, force: Boolean = false) {
        val by = LinkedHashMap<String, LinkedHashSet<String>>(); ch.forEach { (k, id) -> by.getOrPut(k) { LinkedHashSet() }.add(id) }; val one = ch.size < 5 && !force; val was = busy; busy = true
        try {
            by[PGS]?.let { l -> l.filter { it[0] != '$' }.sortedBy { if (it[0] == '@') 1 else 0 }.forEach { showPg(it) } }
            for ((key, ids) in by) {
                if (key == PGS) continue; val lid = pmap[key] ?: continue; val q = out.page(lid) ?: continue; val B = b(key); val R = r(key)
                val ix: HashMap<String, JSONObject>? = if (ids.size > 8) HashMap<String, JSONObject>().also { m -> val a = objs(q); for (i in 0 until a.length()) a.optJSONObject(i)?.let { m[it.optString("id")] = it } } else null
                val gone = HashSet<String>(); val puts = ArrayList<JSONObject>()
                for (id in ids) {
                    val e = R[id] ?: continue; val lo = if (ix != null) ix[id] else find(q, id); val bb = B[id]
                    // changed here too and not sent yet: mine goes out next and is the newer one
                    if (!ro && !force && (if (lo != null) (if (bb != null) bb != h(lo) else !(e.v != null && can(e.v) == can(lo))) else bb != null)) continue
                    if (e.v == null) { B.remove(id); out.partEnd(id); if (lo != null && (!host || LiveFmt.inShare(lo, img, aud))) gone.add(id); continue }
                    val o = JSONObject(e.v)
                    if (lo != null) { if (lo.has("rv")) o.put("rv", lo.get("rv")); if (lo.has("sb")) o.put("sb", lo.get("sb")); if (o.optString("t") == "img" && lo.has("d") && !o.has("d")) o.put("d", lo.get("d"))
                        // recordings that are not shared stay on the thing when a friend changes it
                        if (host && !aud && lo.has("au") && !o.has("au")) o.put("au", lo.get("au")); if (host && !rep && lo.has("rpl") && !o.has("rpl")) o.put("rpl", lo.get("rpl")) }
                    puts.add(o); B[id] = h(o)
                }
                if (gone.isNotEmpty() || puts.isNotEmpty()) { out.show(lid, gone, puts, one); out.save(lid) }
            }
            val ords = LinkedHashSet<String>(); by[PGS]?.filterTo(ords) { it[0] == '$' }; by.keys.forEach { if (it != PGS && r(PGS).containsKey("$$it")) ords.add("$$it") }; ords.forEach { showOrder(it) }
        } finally { busy = was }
    }
    private fun showOrder(id: String) {
        val v = r(PGS)[id]?.v ?: return; val lid = pmap[id.substring(1)] ?: return; val q = out.page(lid) ?: return; val l = JSONObject(v).optJSONArray("l") ?: return
        val ix = HashMap<String, Int>(); for (i in 0 until l.length()) ix[l.optString(i)] = i
        val a = objs(q); val all = (0 until a.length()).mapNotNull { a.optJSONObject(it) }; val o = all.filter { ix.containsKey(it.optString("id")) }.sortedBy { ix[it.optString("id")]!! } + all.filter { !ix.containsKey(it.optString("id")) }
        if (o.indices.all { o[it] === all[it] }) return
        q.put("o", JSONArray().also { n -> o.forEach { n.put(it) } }); out.changed(lid); out.save(lid)
    }
    private fun showPg(id: String) {
        val e = r(PGS)[id] ?: return; val B = b(PGS)
        if (id[0] == '@') {
            val nid = nids.getOrNull(id.substring(1).toIntOrNull() ?: return) ?: return; val a = JSONObject(e.v ?: return).optJSONArray("l") ?: return; val pg = out.list(nid)
            val want = (0 until a.length()).mapNotNull { pmap[a.optString(it)] }.filter { it in pg }.distinct(); if (want.isEmpty()) return
            val l = ArrayList(want); pg.forEachIndexed { i, p -> if (p !in l) { var at = 0; for (j in i - 1 downTo 0) { val k = l.indexOf(pg[j]); if (k >= 0) { at = k + 1; break } }; l.add(at, p) } }
            kl[nid] = l.mapNotNull { kof[it] }; B[id] = kl[nid]!!.joinToString(",")
            // somebody moved pages at the moment I added one: the list with my page in it goes out again, so everybody puts it in the same place
            val got = (0 until a.length()).map { a.optString(it) }; if (!ro && pg.any { p -> kof[p]?.let { it in myp && it !in got } == true }) { B.remove(id); kl[nid] = got; dn = true; out.later(60) }
            if (l != pg) out.setList(nid, l); return
        }
        val lid = pmap[id]; val q = lid?.let { out.page(it) }
        if (e.v == null) {
            B.remove(id); if (lid == null) return; pmap.remove(id); kof.remove(lid); val nid = nids.firstOrNull { it.isNotEmpty() && lid in out.list(it) } ?: return; val pg = out.list(nid); if (pg.size < 2) return
            kl[nid] = (kl[nid] ?: emptyList()).filter { it != id }; out.setList(nid, pg.filter { it != lid }); out.dropPage(lid, nid); return
        }
        val v = JSONObject(e.v); val s = LiveFmt.paper(v.optJSONObject("q") ?: JSONObject())
        if (q != null) {
            val was = pp(q); if (was == s.toString()) { B[id] = was; return }
            if (!ro && B[id].let { it != null && it != was }) return
            q.remove("mg"); s.keys().forEach { k -> q.put(k, s.get(k)) }; B[id] = pp(q); out.changed(lid); out.save(lid); return
        }
        if (lid != null || id in left) return; val nid = nids.getOrNull(v.optInt("ni")) ?: return; if (nid.isEmpty()) return
        val o = JSONArray(); val np = JSONObject(s.toString()).put("id", id).put("n", nid).put("lv", id).put("ts", 0L)
        r(id).forEach { (k, x) -> if (x.v != null) { val y = JSONObject(x.v); o.put(y); b(id)[k] = h(y) } }
        np.put("o", o); link(id, id); B[id] = pp(np); out.newPage(id, nid, np); out.save(id); val pg = out.list(nid); if (id !in pg) out.setList(nid, pg + id); kl[nid] = out.list(nid).mapNotNull { kof[it] }
        showPg("@" + v.optInt("ni")) // its place: the list may have come before the page itself
    }

    /** the first time, and after every lost connection: here, the room and what both had are compared, thing by thing */
    fun ready(pages: List<LivePg>, known: Map<String, String>? = null) {
        val G = r(PGS); memo = known
        for (e in pages) { val m = r(e.key); for ((id, v) in e.things) if (!m.containsKey(id)) m[id] = E(v, ""); if (!G.containsKey(e.key)) G[e.key] = E(JSONObject().put("ni", e.ni).put("q", JSONObject(e.paper)).toString(), "") }
        val bh = before ?: JSONObject(); val gb = bh.optJSONObject(PGS) ?: JSONObject(); val ch = ArrayList<Pair<String, String>>(); base.clear(); val BG = b(PGS)
        for ((key, e) in LinkedHashMap(G)) {
            if (key[0] == '@' || key[0] == '$') { ch.add(PGS to key); continue }
            if (!pmap.containsKey(key)) { if (e.v == null) continue; if (gb.has(key) && host) { BG[key] = ""; continue }; if (gb.has(key)) { left.add(key); continue }; ch.add(PGS to key); continue }
            val q = out.page(pmap[key]!!); if (e.v == null) { if (host && !gb.has(key)) continue; ch.add(PGS to key); continue }
            if (q == null) continue; val v = pp(q); val hh = gb.optString(key); if (hh.isNotEmpty() && hh != "!" && hh != hash(v) && !ro) BG[key] = "" else { BG[key] = v; ch.add(PGS to key) }
        }
        for ((key, lid) in LinkedHashMap(pmap)) {
            val q = out.page(lid) ?: continue; val m = r(key); val B = b(key); val hb = bh.optJSONObject(key) ?: JSONObject(); val lo = HashMap<String, JSONObject>(); val a = objs(q); for (i in 0 until a.length()) a.optJSONObject(i)?.let { lo[it.optString("id")] = it }
            val few = a.length() == 0 && hb.length() > 4
            for ((id, e) in m) {
                val o = lo[id]; if (o != null && host && !LiveFmt.inShare(o, img, aud)) continue; val k = o?.let { h(it) }; val hh = if (hb.has(id)) hb.optString(id) else null
                if (o != null && e.v != null && can(e.v) == canO(o)) { B[id] = k!!; continue }
                val mine = !ro && !few && hh != null && (if (o != null) hh == "!" || hh != k else e.v != null); if (mine) { if (e.v != null) B[id] = ""; continue }
                if (k != null) B[id] = k; if (o != null || e.v != null) ch.add(key to id)
            }
        }
        nids.forEach { if (it.isNotEmpty()) kl[it] = out.list(it).mapNotNull { p -> kof[p] } }
        ready = true; before = null; show(ch, true); memo = null; dn = true; pmap.keys.forEach { add(it, null) }
        if (host && !ro) for ((key, v) in LinkedHashMap(BG)) if (v == "" && !pmap.containsKey(key) && key[0] != '@' && key[0] != '$') { BG.remove(key); put(PGS, key, null, "", write(JSONObject().put("k", "g").put("pg", key).put("id", key).put("del", 1), listOf(PGS to key))); out.delPage(key) }
        flush(); if (!ro && !host) write(JSONObject().put("k", "h")); out.saveBase()
    }
    /** this account's own sync brings a page that is live: the room already keeps every device in step, so it never takes anything away here. Only things the room never heard of are added */
    fun mix(lid: String, remote: JSONObject) {
        val key = kof[lid] ?: return; if (!ready) return; val q = out.page(lid) ?: return; val m = r(key); val B = b(key); val a = remote.optJSONArray("o") ?: return
        val l = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { val id = it.optString("id"); id.isNotEmpty() && !m.containsKey(id) && !B.containsKey(id) && find(q, id) == null }
        if (l.isNotEmpty()) { busy = true; try { out.show(lid, emptySet(), l, false); out.save(lid) } finally { busy = false }; l.forEach { add(key, it.optString("id")) }; out.later(250) }
    }

    /** the texts that ready() will compare: what is on the pages here and what the room sent so far. Handed to compare(), away from the screen's own thread */
    fun texts(): List<String> { val l = ArrayList<String>(); for (lid in pmap.values) { val a = out.page(lid)?.optJSONArray("o") ?: continue; for (i in 0 until a.length()) a.optJSONObject(i)?.let { l.add(out.text(it)) } }; for ((k, m) in room) if (k != PGS) m.values.forEach { e -> e.v?.let { l.add(it) } }; return l }

    companion object {
        const val PGS = "#pg"
        /** a thing the way it is compared: only what is shared, whole hundredths */
        fun canon(o: JSONObject?, voices: Boolean): String {
            // the host only sends what is shared, so whatever comes is taken: a photo can arrive a moment before the news that photos are switched on
            val n = LiveFmt.sane(o, true, true) ?: return "null"; n.remove("d"); if (!voices) n.remove("au")
            if (n.optString("t") == "s") { val p = n.getJSONArray("p"); for (i in 0 until p.length()) p.put(i, Math.round(p.getDouble(i) * 100) / 100.0) }
            return n.toString()
        }
        fun compare(texts: List<String>, pages: List<LivePg>, voices: Boolean): Map<String, String> { val m = HashMap<String, String>(); fun one(t: String) { if (!m.containsKey(t)) try { m[t] = canon(JSONObject(t), voices) } catch (e: Exception) { } }; texts.forEach { one(it) }; pages.forEach { p -> p.things.forEach { one(it.second) } }; return m }
        fun page(key: String, ni: Int, q: JSONObject): LivePg { val a = q.optJSONArray("o") ?: JSONArray(); return LivePg(key, ni, LiveFmt.paper(q).toString(), (0 until a.length()).mapNotNull { LiveFmt.sane(a.optJSONObject(it), true, true)?.let { n -> n.optString("id") to n.toString() } }) }
        fun read(j: String): LiveMsg {
            val op = JSONObject(j); val k = op.optString("k"); val l = ArrayList<Pair<String, String?>>()
            fun inn(id: String, o: JSONObject?) { if (o == null) return; val n = LiveFmt.sane(o, true, true) ?: return; if (n.optString("id") == id) l.add(id to n.toString()) }
            when (k) { "u" -> { inn(op.optString("id"), op.optJSONObject("o")); op.remove("o") }; "d" -> l.add(op.optString("id") to null)
                "m" -> { op.optJSONArray("u")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { inn(it.optString("id"), it) } }; op.optJSONArray("d")?.let { a -> for (i in 0 until a.length()) l.add(a.optString(i) to null) }; op.remove("u"); op.remove("d") } }
            return LiveMsg(k, op.optString("pg"), op, l)
        }
        fun hash(s: String): String { var a = 7; var b = 11; for (c in s) { a = a * 31 + c.code; b = b * 131 + c.code }; return a.toString(36) + "." + b.toString(36) }
        /** the order the server got things in; a sender that does not ask for the server's time (an older app) is placed by its own clock */
        fun ord(sec: Long?, nano: Int, ts: Long, doc: String): String = (sec ?: Math.floorDiv(ts, 1000L)).toString().padStart(12, '0') + (if (sec != null) nano.toLong() else Math.floorMod(ts, 1000L) * 1000000L).toString().padStart(9, '0') + doc
        /** takes things off a page and puts others on it; a thing that is there keeps its place and stays the same object, so a selection or an open text box does not lose it */
        fun put(q: JSONObject, gone: Set<String>, l: List<JSONObject>): List<JSONObject> {
            val a = q.optJSONArray("o") ?: JSONArray(); val at = HashMap<String, JSONObject>(); for (i in 0 until a.length()) a.optJSONObject(i)?.let { at[it.optString("id")] = it }; val res = ArrayList<JSONObject>()
            val n = if (gone.isEmpty()) a else JSONArray().also { x -> for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; if (o.optString("id") !in gone) x.put(o) } }
            for (o in l) { val lo = at[o.optString("id")]; if (lo == null || o.optString("id") in gone) { n.put(o); res.add(o) } else { lo.keys().asSequence().toList().forEach { lo.remove(it) }; o.keys().forEach { k -> lo.put(k, o.get(k)) }; res.add(lo) } }
            q.put("o", n); return res
        }
        /** a big page (the texts of its things) goes into the room in parts */
        fun parts(texts: List<String>, img: Boolean, aud: Boolean, rep: Boolean): List<String> {
            val res = ArrayList<String>(); var u = StringBuilder()
            for (t in texts) {
                val o = JSONObject(t); if (o.optString("id").isEmpty() || !LiveFmt.inShare(o, img, aud)) continue; val c = LiveFmt.shareObj(o, img, aud, rep) ?: continue
                var j = c.toString(); if (j.length > 900000 && c.has("pr")) { c.remove("pr"); j = c.toString() }; if (j.length > 900000) continue
                if (u.isNotEmpty() && u.length + j.length > 320000) { res.add(u.toString()); u = StringBuilder() }; if (u.isNotEmpty()) u.append(','); u.append(j)
            }
            res.add(u.toString()); return res
        }
        /** what the host agreed on with the room at the very start */
        fun startBase(pages: List<Shot>, img: Boolean, aud: Boolean): JSONObject {
            val o = JSONObject(); val g = JSONObject(); val k = JSONArray()
            for (p in pages) { val m = JSONObject(); for (t in p.things) if (t.id.isNotEmpty() && (if (t.t == "img") img else if (t.t == "vo") aud else true)) m.put(t.id, hash(t.key)); o.put(p.id, m); g.put(p.id, hash(p.paper)); k.put(JSONArray().put(p.id).put(p.id)) }
            return o.put(PGS, g).put("#k", k)
        }
        /** a page as it is right now, as text, so that the slow work on it can be done elsewhere */
        class Thing(val id: String, val t: String, val text: String, val key: String)
        class Shot(val id: String, val paper: String, val things: List<Thing>)
        fun shot(q: JSONObject, text: (JSONObject) -> String): Shot { val a = q.optJSONArray("o") ?: JSONArray(); return Shot(q.optString("id"), LiveFmt.paper(q).toString(), (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o -> val t = o.optString("t"); val x = text(o); Thing(o.optString("id"), t, x, if (t == "img") LiveCore.text(o) else x) }) }
        fun text(o: JSONObject): String = if (o.optString("t") != "img" || !o.has("d")) o.toString() else { val c = JSONObject(); o.keys().forEach { if (it != "d") c.put(it, o.get(it)) }; c.toString() }
    }
}

/** Undo and redo go back to how the page was, but what friends drew, changed or erased since then stays as they left it (same as the website's hsLog / hsFix). */
object LiveUndo {
    class Snap(val l: List<String>, val sq: Int)
    private class Ev(val n: Int, val id: String, val j: String?)
    private val log = HashMap<String, ArrayList<Ev>>()
    var seq = 0; private set
    private val ID = Regex("\"id\":\"([^\"]+)\"")
    fun note(pid: String, id: String, j: String?) { val l = log.getOrPut(pid) { ArrayList() }; l.add(Ev(++seq, id, j)); if (l.size > 4000) l.subList(0, 1000).clear() }
    fun clear() = log.clear()
    fun snap(l: List<String>) = Snap(l, seq)
    fun fix(pid: String, s: Snap): Snap {
        val l = log[pid]; if (l == null || l.isEmpty() || l.last().n <= s.sq) return s
        val m = LinkedHashMap<String, String?>(); for (i in l.indices.reversed()) { val e = l[i]; if (e.n <= s.sq) break; if (!m.containsKey(e.id)) m[e.id] = e.j }
        val o = ArrayList<String>()
        for (j in s.l) { val id = ID.find(j)?.groupValues?.get(1) ?: ""; if (m.containsKey(id)) m.remove(id)?.let { o.add(it) } else o.add(j) }
        m.values.reversed().forEach { if (it != null) o.add(it) }
        return Snap(o, seq)
    }
}
