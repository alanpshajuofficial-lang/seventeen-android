"""The scribble guard. Someone writes a 524-word essay in cursive, in letters that don't touch, in a slanted hand and in a very bad hand, with a real pen's events, on low, medium and high:
nothing may disappear while writing. Then 1, 2, 3 and 4 words, whole lines and paragraphs are struck.
   python3 ci/guard/site_scribble.py http://localhost:8765/apps/ink/index.html scribble_fixture.json"""
import sys, json, time
from playwright.sync_api import sync_playwright
URL, FX = sys.argv[1], json.load(open(sys.argv[2])); bad = []
def ok(n, c, x=""):
    print(("ok   " if c else "FAIL ") + n, x if not c else "", flush=True)
    if not c: bad.append(n)
IP = "Mozilla/5.0 (iPad; CPU OS 16_7 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1"
JS = """(()=>{cv.setPointerCapture=()=>{};const ev=(t,x,y,o={})=>cv.dispatchEvent(new PointerEvent(t,{pointerId:9,pointerType:'pen',clientX:x,clientY:y,pressure:t=='pointerup'?0:.4,buttons:t=='pointerup'||t=='pointercancel'?0:1,bubbles:true,cancelable:true,...o}));
window.W_={ev,scr(x,y){const r=cv.getBoundingClientRect();return[x*view.z+view.x+r.left,y*view.z+view.y+r.top]},
 draw(s,end='pointerup',step=1){const q=i=>this.scr(s[2*i],s[2*i+1]),n=s.length>>1;ev('pointerdown',...q(0));for(let i=step;i<n-1;i+=step)ev('pointermove',...q(i));ev('pointermove',...q(n-1));ev(end,...q(n-1))},
 // writes the strokes one by one; returns what disappeared
 async write(S,step=1){const lost=[];for(let i=0;i<S.length;i++){const n=cp().o.length;this.draw(S[i],'pointerup',step);const m=cp().o.length;if(m!=n+1)lost.push([i,n,m]);if(i%200==0)await new Promise(r=>setTimeout(r,0))}return lost}}})()"""
def open_note(p, ua=None):
    b = p.chromium.launch(channel="chrome", args=["--no-sandbox"]); g = b.new_context(viewport={"width": 1100, "height": 820}, device_scale_factor=1, has_touch=True, **({"user_agent": ua} if ua else {})).new_page(); g.er = []; g.on("pageerror", lambda e: g.er.append(str(e)))
    g.goto(URL); g.wait_for_timeout(1200); g.get_by_text("New", exact=True).first.click(); g.get_by_text("New note").click(); g.wait_for_timeout(400); g.get_by_text("Notebook", exact=False).first.click(); g.wait_for_timeout(400); g.locator("input:focus").fill("S"); g.get_by_role("button", name="Create").first.click(); g.wait_for_timeout(1200)
    g.evaluate("()=>{cp().w=1000;cp().h=9000;view={x:20,y:60,z:1};tool='pen';T.hs=0;T.scr=1;T.scl=2;bar();draw()}"); g.evaluate(JS); return b, g
with sync_playwright() as p:
    b, g = open_note(p)
    ok("three levels, medium is where you start", g.evaluate("SCS.slice(1).map(x=>x.n).join()") == "Low,Medium,High" and g.evaluate("(()=>{const o=JSON.parse(localStorage.getItem(KP+'t')||'{}');return T.d5})()") == 1)
    quick = "quick" in sys.argv
    for f in FX:
        for lv, name in ((1, "low"), (2, "medium"), (3, "high")):
            pens = ["cal", "ink", "pen", "brush"]; pen = pens[(FX.index(f) + lv) % 4]
            g.evaluate("([l,k])=>{T.scl=l;T.pt=k;cp().o=[];UN=typeof UN=='undefined'?0:UN;draw()}", [lv, pen]); t = time.time()
            lost = g.evaluate("([S,st])=>W_.write(S,st)", [f["S"][:300] if quick else f["S"], 1 if lv != 1 else 3])
            ok(f"{f['kd']}, {name}, {pen} pen: {f['words']} words written, nothing disappeared ({round(time.time() - t)} s)", not lost, lost[:5])
        # the strikes, each on the whole page again
        if quick: continue
        g.evaluate("()=>{T.pt='cal';window.P0=JSON.stringify(cp().o)}")
        for lv, name in ((1, "low"), (2, "medium"), (3, "high")):
            r = g.evaluate("""async([K,lv])=>{T.scl=lv;const out={};const base=JSON.parse(P0);for(const k of K){cp().o=base.slice();const n=base.length;W_.draw(k.s);const left=new Set(cp().o.map(o=>o.id)),gone=new Set(base.map((o,i)=>left.has(o.id)?-1:i).filter(i=>i>=0)),x=out[k.name]=out[k.name]||{n:0,seen:0,want:0,left:0,extra:0};x.n++;if(gone.size&&cp().o.length<n){x.seen++;for(const i of k.want){x.want++;if(!gone.has(i))x.left++}const w=new Set(k.want);for(const i of gone)if(!w.has(i))x.extra++}await new Promise(r=>setTimeout(r,0))}return out}""", [f["K"], lv])
            print("    ", f["kd"], name, " ".join(f"{k}: {v['seen']}/{v['n']} left {v['left']}/{v['want']} next door {v['extra']};" for k, v in r.items()))
            S = sum(v["seen"] for v in r.values()); N = sum(v["n"] for v in r.values()); L = sum(v["left"] for v in r.values()); W = sum(v["want"] for v in r.values()); X = sum(v["extra"] for v in r.values())
            ok(f"{f['kd']}, {name}: strikes seen {S}/{N}, left {L} and taken from next door {X} of {W} strokes", S >= N * (.9 if lv > 1 else .6) and L <= .12 * W and X <= (.08 if f["kd"] != "shit" else .2) * W)
    # one strike and back
    f = FX[1]; k = f["K"][7]; g.evaluate("S=>{T.scl=2;T.pt='cal';cp().o=[];return W_.write(S)}", f["S"][:400]); n = g.evaluate("cp().o.length"); k = next(q for q in f["K"] if max(q["want"]) < 380); g.evaluate("s=>W_.draw(s)", k["s"]); m = g.evaluate("cp().o.length"); g.evaluate("undo()"); g.wait_for_timeout(200); ok("undo brings the words back", m < n and g.evaluate("cp().o.length") >= n, (n, m, g.evaluate("cp().o.length")))
    g.evaluate("()=>{cp().o=cp().o.slice(0,400)}"); n = g.evaluate("cp().o.length"); g.evaluate("s=>W_.draw(s,'pointercancel')", k["s"]); ok("a strike the system cut off erases nothing", g.evaluate("cp().o.length") >= n)
    g.evaluate("()=>{T.scr=0}"); n = g.evaluate("cp().o.length"); g.evaluate("s=>W_.draw(s)", k["s"]); ok("switched off, a scribble is just ink", g.evaluate("cp().o.length") == n + 1); g.evaluate("()=>{T.scr=1}")
    ok("no errors", not g.er, g.er[:3]); b.close()
    # an iPad, with the many points of a new Pencil and the few of an old one
    b, g = open_note(p, IP); ok("this one runs as an iPad", g.evaluate("IPAD"))
    for f in (FX[0], FX[1]):
        for step, nm in ((1, "new Pencil"), (2, "old Pencil")):
            g.evaluate("()=>{T.scl=2;T.pt='cal';cp().o=[]}"); lost = g.evaluate("([S,st])=>W_.write(S,st)", [f["S"], step]); ok(f"iPad, {nm}, {f['kd']}: nothing disappeared", not lost, lost[:4])
            r = g.evaluate("""([K,st])=>{const base=cp().o.slice();let n=0;for(const k of K){cp().o=base.slice();W_.draw(k.s,'pointerup',st);if(cp().o.length<base.length)n++}cp().o=base;return n}""", [f["K"], step]); ok(f"iPad, {nm}, {f['kd']}: strikes seen {r}/{len(f['K'])}", r >= .85 * len(f["K"]))
    ok("no errors on the iPad", not g.er, g.er[:3]); b.close()
print("scribble: all good" if not bad else f"scribble: {len(bad)} FAILED"); sys.exit(bool(bad))
