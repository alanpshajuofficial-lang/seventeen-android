// A friend on the website, as far as the room is concerned: writes and reads exactly what the website writes and reads. One JSON line in, one out.
import readline from 'node:readline';
import { initializeApp } from 'firebase/app';
import { getAuth, connectAuthEmulator, createUserWithEmailAndPassword } from 'firebase/auth';
import { getFirestore, connectFirestoreEmulator, doc, setDoc, getDoc, getDocs, collection, onSnapshot, serverTimestamp, deleteDoc, updateDoc } from 'firebase/firestore';
process.env.FIRESTORE_EMULATOR_HOST = '127.0.0.1:8080';
import admin from 'firebase-admin';
admin.initializeApp({ projectId: 'seventeen-progress' }); const AD = admin.firestore();
const app = initializeApp({ apiKey: 'x', projectId: 'seventeen-progress' }), au = getAuth(app), db = getFirestore(app);
connectAuthEmulator(au, 'http://127.0.0.1:9099', { disableWarnings: true }); connectFirestoreEmulator(db, '127.0.0.1', 8080);
const by = 'peer' + Math.random().toString(36).slice(2, 8); let me = '', code = '', un = null, OPS = [];
const L = p => 'live/' + code + p;
const watch = () => { un && un(); OPS = []; un = onSnapshot(collection(db, L('/ops')), s => s.docChanges().forEach(c => { if (c.type == 'added') OPS.push({ id: c.doc.id, ...c.doc.data(), op: JSON.parse(c.doc.data().j) }) })) };
// a second friend who only watches: how old is every line when it gets there
const W = initializeApp({ apiKey: 'x', projectId: 'seventeen-progress' }, 'w'), wa = getAuth(W), wd = getFirestore(W); connectAuthEmulator(wa, 'http://127.0.0.1:9099', { disableWarnings: true }); connectFirestoreEmulator(wd, '127.0.0.1', 8080); let wl = [];
const F = {
  async watcher() { await createUserWithEmailAndPassword(wa, by + 'w@seventeen.app', 'PeerPass123'); let f = 1; onSnapshot(collection(wd, L('/ops')), s => { if (!f) s.docChanges().forEach(c => { if (c.type == 'added') wl.push(Date.now() - c.doc.data().ts) }); f = 0 }); return 1 },
  async wlag() { const r = wl; wl = []; return r },
  async login() { me = (await createUserWithEmailAndPassword(au, by + '@seventeen.app', 'PeerPass123')).user.uid; return me },
  async host({ c, notes, pages, media, mode }) { code = c; await setDoc(doc(db, 'live/' + c), { exp: Date.now() + 3600000, host: me, mode: mode || 'edit', img: 1, aud: 1, keep: 0, notes, name: 'From the site', v: 2 });
    let i = 0; for (const p of pages) { const parts = p.parts || 1, n = Math.ceil(p.o.length / parts); for (let k = 0; k < parts; k++) { const o = p.o.slice(k * n, (k + 1) * n); await setDoc(doc(db, L('/pg/' + p.id + (k ? '~' + k : ''))), k ? { of: p.id, n: k, j: JSON.stringify({ o }), i: 99999, ni: 999, ts: Date.now() } : { j: JSON.stringify({ ...p.q, o }), i, ni: p.ni || 0, ts: Date.now() }) } i++ }
    for (const m of media || []) { await setDoc(doc(db, L('/media/' + m.id + '/c/0')), { i: 0, d: m.d }); await setDoc(doc(db, L('/media/' + m.id)), { j: JSON.stringify({ ok: 1, n: 1, mime: m.mime, k: m.k || 'i', dur: 3, name: m.name || '' }), ts: Date.now(), by }) } watch(); return 1 },
  async join({ c }) { code = c; const d = (await getDoc(doc(db, 'live/' + c))).data(); watch(); const pg = {}; (await getDocs(collection(db, L('/pg')))).forEach(x => pg[x.id] = x.data()); const md = {}; for (const x of (await getDocs(collection(db, L('/media')))).docs) md[x.id] = [x.data().j, (await getDocs(collection(db, L('/media/' + x.id + '/c')))).size]; return { d, pg, media: md } },
  async op({ op }) { await setDoc(doc(collection(db, L('/ops'))), { j: JSON.stringify(op), ts: Date.now(), by, st: serverTimestamp() }); return 1 },
  async ops({ from }) { return OPS.slice(from || 0).filter(x => x.by != by).map(x => x.op) },
  async n() { return OPS.length },
  async mode({ mode }) { await updateDoc(doc(db, 'live/' + code), { mode }); return 1 },
  // the room as everybody should see it: page -> thing -> its newest version
  async room() { const P = {}, S = {}, pg = await AD.collection(L('/pg')).get(), ord = [...pg.docs].sort((a, b) => (a.data().n || 0) - (b.data().n || 0)); for (const x of ord) { const d = x.data(), k = d.of || x.id, q = JSON.parse(d.j), T = P[k] || (P[k] = {}); (q.o || []).forEach(o => T[o.id] = o) }
    const l = (await AD.collection(L('/ops')).get()).docs.map(x => ({ id: x.id, ...x.data() })).sort((a, b) => { const p = a.st || { seconds: a.ts / 1000 | 0, nanoseconds: 0 }, q = b.st || { seconds: b.ts / 1000 | 0, nanoseconds: 0 }; return p.seconds - q.seconds || p.nanoseconds - q.nanoseconds });
    for (const x of l) { const o = JSON.parse(x.j), T = P[o.pg] || (o.k == 'g' && !o.del ? P[o.pg] = {} : null); if (o.k == 'g' && o.del) { delete P[o.pg]; continue } if (!T) continue; if (o.k == 'u') T[o.id] = o.o; else if (o.k == 'd') delete T[o.id]; else if (o.k == 'm') { (o.u || []).forEach(z => T[z.id] = z); (o.d || []).forEach(z => delete T[z]) } } return P },
  // what the app has kept in its own account
  async account({ uid }) { const r = {}; (await AD.collection('users/' + uid + '/ink_pages').get()).forEach(x => { try { const q = JSON.parse(x.data().j); r[x.id] = q } catch {} }); const nd = (await AD.collection('users/' + uid + '/ink_nodes').get()).docs.map(x => JSON.parse(x.data().j)); const md = (await AD.collection('users/' + uid + '/ink_media').get()).docs.map(x => x.id); return { pages: r, nodes: nd, media: md } },
  async acct({ uid, d }) { await AD.doc('users/' + uid).set(d, { merge: true }); return 1 },
  async users() { return (await AD.collection('users').listDocuments()).map(x => x.id) },
  async left({ c }) { const n = {}; for (const s of ['ops', 'pg', 'media']) n[s] = (await AD.collection('live/' + c + '/' + s).listDocuments()).length; n.room = (await AD.doc('live/' + c).get()).exists; return n },
};
const rl = readline.createInterface({ input: process.stdin }); let q = Promise.resolve();
rl.on('line', s => { q = q.then(async () => { let r; try { const o = JSON.parse(s); r = { r: await F[o.f](o) ?? null } } catch (e) { r = { err: String(e && e.message || e).slice(0, 600) } } process.stdout.write(JSON.stringify(r) + '\n') }) });
