"""The two-device guard: the real website, opened twice on one pretend account (no real database is touched), plus writes exactly like the app's.
   python3 site_two_devices.py http://localhost:8765/index.html"""
import json, sys, time, copy, threading
from playwright.sync_api import sync_playwright
URL = sys.argv[1]; D = {}; N = [0]; LOG = []
def op(s):
    o = json.loads(s); k = o["op"]
    if k == "set": D[o["p"]] = o["d"]; N[0] += 1; LOG.append(o["p"]); return "1"
    if k == "del": D.pop(o["p"], None); N[0] += 1; return "1"
    if k == "get": return json.dumps(D.get(o["p"]))
    if k == "list": return json.dumps({q: v for q, v in D.items() if q.rsplit("/", 1)[0] == o["p"]})
    if k == "n": return str(N[0])
MOCK = """(()=>{const C=o=>window.pyop(JSON.stringify(o));const L=[];
const snap=(p,d)=>({exists:d!=null,id:p.split('/').pop(),data:()=>d,metadata:{hasPendingWrites:false,fromCache:false},ref:null});
const doc=p=>({path:p,collection:c=>col(p+'/'+c),set:async(d,o)=>{if(o&&o.merge)d=Object.assign(JSON.parse(await C({op:'get',p}))||{},d);await C({op:'set',p,d})},delete:()=>C({op:'del',p}),get:async()=>snap(p,JSON.parse(await C({op:'get',p}))),
 onSnapshot(f){const s={p,f,one:1,last:undefined};L.push(s);return()=>L.splice(L.indexOf(s),1)}});
const col=p=>{const c={doc:i=>doc(p+'/'+i),where:()=>c,orderBy:()=>c,limit:()=>c,get:async()=>{const r=JSON.parse(await C({op:'list',p}));return{docs:Object.keys(r).map(k=>snap(k,r[k])),forEach(f){this.docs.forEach(f)}}},onSnapshot(f){const s={p,f,last:{}};L.push(s);return()=>L.splice(L.indexOf(s),1)}};return c};
let ln='';setInterval(async()=>{if(window.OFFLINE)return;const n=await C({op:'n'});if(n===ln&&L.every(s=>s.seen))return;ln=n;for(const s of L.slice()){s.seen=1;if(s.one){const d=await C({op:'get',p:s.p});if(d!==s.last){s.last=d;s.f(snap(s.p,JSON.parse(d)))}}else{const r=JSON.parse(await C({op:'list',p:s.p})),ch=[];for(const k in r){const j=JSON.stringify(r[k]);if(s.last[k]!==j){ch.push({type:s.last[k]?'modified':'added',doc:snap(k,r[k])});s.last[k]=j}}if(ch.length)s.f({docChanges:()=>ch,docs:Object.keys(r).map(k=>snap(k,r[k]))})}}},150);
let q=Promise.resolve();const db={collection:c=>col(c),runTransaction:f=>{if(window.OFFLINE)return Promise.reject({code:'unavailable'});return q=q.catch(()=>{}).then(async()=>{const w=[];const r=await f({get:x=>x.get(),set:(x,d)=>w.push(()=>x.set(d)),delete:x=>w.push(()=>x.delete())});for(const g of w)await g();return r})}};
const u={uid:'U1',email:'tester@x.y'},auth={currentUser:u,onAuthStateChanged(f){setTimeout(()=>f(u),0);return()=>{}},signOut:async()=>{}};const app={};
const FB={apps:[app],app:()=>app,initializeApp:()=>app,auth:()=>auth,firestore:()=>db};Object.defineProperty(window,'firebase',{get:()=>FB,set(){}})})();"""
M = 60000; bad = []
def ok(n, c, x=""):
    print(("ok   " if c else "FAIL ") + n, x, flush=True)
    if not c: bad.append(n)
with sync_playwright() as p:
    b = p.chromium.launch(channel="chrome", args=["--no-sandbox"])
    def dev():
        c = b.new_context(viewport={"width": 1200, "height": 900}); c.expose_function("pyop", op); c.add_init_script(MOCK); c.route("**/gstatic.com/**", lambda r: r.fulfill(body="", content_type="text/javascript"))
        g = c.new_page(); g.on("pageerror", lambda e: print("PAGE ERROR", e)); g.goto(URL); g.wait_for_timeout(3500); return g
    now = int(time.time() * 1000)
    A0 = {"v": 3, "name": "Tester", "created": now, "setupDone": True, "ncDefault": False, "timers": [], "cfg": {"v": 1, "catMode": "custom", "chk": 40, "cats": [{"id": "study", "name": "Study", "hours": 8, "weight": 1}], "waste": {"on": False}, "idle": {"on": False}}, "sw": {"base": 0, "running": False, "t0": 0, "cat": "study", "mark": 0, "rs": 0, "rv": 0, "laps": [], "lastLap": 0, "dev": ""}}
    D["users/U1"] = A0
    a = dev(); key = a.evaluate("(()=>{const d=new Date();return d.getFullYear()+'-'+String(d.getMonth()+1).padStart(2,'0')+'-'+String(d.getDate()).padStart(2,'0')})()"); DK = f"users/U1/days/{key}"
    ok("site opens the account", a.evaluate("!document.getElementById('app').hidden"))
    led = lambda g: g.evaluate("(document.getElementById('ledger')||document.getElementById('vToday')).innerText.replace(/\\n/g,' ').slice(0,300)")
    study = lambda: sum(r[2] - r[1] for r in D.get(DK, {}).get("rn", {}).values() if r[0] == "study") + D.get(DK, {}).get("t0", {}).get("study", 0)
    import re
    def mins(g):
        t = g.evaluate("document.getElementById('vToday').innerText"); m = re.search(r"Study\s+(?:(\d+)h )?(?:(\d+)m )?.{0,12}?of", t); return t[t.find("Study"):][:60].replace("\n", " ")
    # 1. a stopwatch on the site for 13 minutes (the start is moved back), then paused
    a.click("#swGo"); a.wait_for_timeout(1500); ok("start reaches the cloud", D["users/U1"]["sw"]["running"])
    sw = D["users/U1"]["sw"]; d = copy.deepcopy(D["users/U1"]); d["sw"].update(t0=sw["t0"] - 13 * M, rs=sw["rs"] - 13 * M, mark=sw["mark"] - 13 * M, rv=sw["rv"] + 1); D["users/U1"] = d; N[0] += 1
    a.wait_for_timeout(1500); live = mins(a); ok("the running stopwatch counts live on the site", "13m" in live or "13 m" in live, live)
    a.click("#swGo"); a.wait_for_timeout(1500); ok("13 minutes are saved", 13 * M <= study() < 13.3 * M, round(study() / M, 2)); ok("the day is saved the new way", D[DK].get("tv") == 2)
    # 2. the app, which has not heard of that run, saves its own 40 minutes: t and ck say 40
    x = copy.deepcopy(D[DK]); t1 = min(r[1] for r in x["rn"].values()); x["rn"]["study@w1"] = ["study", t1 - 60 * M, t1 - 20 * M]; x["t"] = {"study": 40 * M}; x["ck"] = {"study": 40 * M}; D[DK] = x; N[0] += 1
    a.wait_for_timeout(1500); s2 = mins(a); ok("two devices: 13 + 40 = 53 minutes on the site", "53m" in s2, s2)
    c = dev(); s3 = mins(c); ok("a second website shows the same", "53m" in s3, s3)
    # 3. an old app version (no tv, stale totals and its own t0/k0)
    x = copy.deepcopy(D[DK]); x.pop("tv", None); x["t"] = {"study": 40 * M}; x["ck"] = {"study": 40 * M}; D[DK] = x; N[0] += 1
    a.wait_for_timeout(1500); s4 = mins(a); ok("an older app cannot take minutes away either", "53m" in s4, s4)
    # 4. a plan locked on the site; the app changes only the ticks
    x = copy.deepcopy(D[DK]); x["plan"] = {"locked": True, "at": now, "tasks": [{"id": "q1", "kind": "task", "text": "Read", "weight": 5, "done": False}]}; D[DK] = x; N[0] += 1; a.wait_for_timeout(1200)
    x = copy.deepcopy(D[DK]); x["plan"]["tasks"][0]["done"] = True; D[DK] = x; N[0] += 1; a.wait_for_timeout(1200); a.click("#swGo"); a.wait_for_timeout(1200); a.click("#swGo"); a.wait_for_timeout(1500)
    ok("the plan stays locked and ticked after more tracking", D[DK]["plan"]["locked"] and D[DK]["plan"]["tasks"][0]["done"])
    # 5. a clock state that arrives late does not replace a newer one
    a.click("#swGo"); a.wait_for_timeout(1200); old = copy.deepcopy(D["users/U1"]); old["sw"].update(running=False, rv=old["sw"]["rv"] - 600000, base=1000); D["users/U1"] = old; N[0] += 1; a.wait_for_timeout(2500)
    ok("a late old stopwatch state does not stop the running one", D["users/U1"]["sw"]["running"] and a.inner_text("#swGo") == "Pause")
    new = copy.deepcopy(D["users/U1"]); new["sw"].update(running=False, rv=int(time.time() * 1000), base=777000); D["users/U1"] = new; N[0] += 1; a.wait_for_timeout(1500)
    ok("a real pause from the other device still works", a.inner_text("#swGo") == "Resume", a.inner_text("#swGo")); c.wait_for_timeout(500); ok("both websites show the same stopwatch", a.inner_text("#swMain") == c.inner_text("#swMain"), a.inner_text("#swMain"))
    # 6. offline, then back
    a.evaluate("window.OFFLINE=1"); a.click("#swGo"); a.wait_for_timeout(2500); a.click("#swGo"); a.evaluate("window.OFFLINE=0"); before = study(); a.wait_for_timeout(9000); ok("time tracked offline arrives after", study() > before + 2000, round((study() - before) / 1000, 1))
    n0 = N[0]; a.wait_for_timeout(4000); ok("devices at rest write nothing", N[0] == n0, N[0] - n0)
    b.close()
print("two devices: all good" if not bad else f"{len(bad)} FAILED"); sys.exit(bool(bad))
