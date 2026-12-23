"""The live sharing guard: the real website, opened by several friends at once in one live room of a pretend database.
   python3 ci/guard/site_live.py http://localhost:8765/apps/ink/index.html [seconds of random stress] [which parts, like 1,4]"""
import json, os, random, sys, time
from playwright.sync_api import sync_playwright
import fakefire
URL = sys.argv[1]; SECS = int(sys.argv[2]) if len(sys.argv) > 2 else 40; ONLY = sys.argv[3].split(",") if len(sys.argv) > 3 else None
bad = []
def ok(n, c, x=""):
    print(("ok   " if c else "FAIL ") + n, "" if c else str(x)[:500], flush=True)
    if not c: bad.append(n)
HELP = """()=>{window.G={
 note(name,pages){const n={id:uid(),p:'',k:'n',name,c:Date.now(),ts:0,inf:false,cv:0,sc:'v',fl:0,pg:[],th:''};for(const os of pages){const q=mkPage({size:'A5',or:'l',bg:'#000000',tp:'g',sp:24,rw:6,cl:4},n.id);q.o=os;pc.set(q.id,q);tpg(q);n.pg.push(q.id)}nodes.push(n);tn(n);return n.id},
 stroke(x,y,k,n){const p=[],pr=[];n=n||24;for(let i=0;i<n;i++){p.push(r1(x+i*3),r1(y+Math.sin(i/3)*14));pr.push(60+i%20)}return{t:'s',id:uid(),q:Date.now(),c:'#ffffff',w:2.4,a:1,k:k||'cal',p,pr}},
 add(o){snap();cp().o.push(o);chg();draw();return o.id},
 rm(id){snap();cp().o=cp().o.filter(o=>o.id!=id);chg();draw()},
 mv(id,dx,dy){const o=cp().o.find(o=>o.id==id);if(!o)return;snap();mv(o,dx,dy);chg();draw()},
 /* what this device shows: every page of the shared note, in order, whatever its private name is here */
 state(){const n=cur&&cur.live?cur:nodes.find(x=>x.live)||cur;const F=o=>{const c=JSON.parse(JSON.stringify(o));delete c.q;delete c.rv;delete c.sb;delete c.d;if(c.t=='st'||c.t=='tx')['b','i','u'].forEach(k=>{if(!c[k])delete c[k]});return JSON.stringify(Object.keys(c).sort().map(k=>[k,c[k]]))};return n?n.pg.map(id=>{const q=pc.get(id);return q?{key:q.lv||q.id,bg:q.bg,tp:q.tp,w:q.w,o:Object.fromEntries(q.o.map(o=>[o.id,F(o)]))}:null}):[]}}}"""
def start(g, ids, **o): return g.evaluate("async o=>{await liveStart(o);dlg.open&&dlg.close();return LIVE&&LIVE.code}", {"ids": ids, "ms": 3600000, "mode": "edit", "img": True, "aud": False, "rep": False, "keep": True, "nz": 1, **o})
def join(g, code): return g.evaluate("async c=>{const r=await liveJoin(c);dlg.open&&dlg.close();return r}", code)
def nrm(v):
    if isinstance(v, bool): return int(v)
    if isinstance(v, float): return int(v) if v == int(v) else round(v, 2)
    if isinstance(v, list): return [nrm(x) for x in v]
    if isinstance(v, dict): return {k: nrm(x) for k, x in v.items()}
    return v
def fmt(o):
    c = {k: v for k, v in o.items() if k not in ("q", "rv", "sb", "d") and v is not None}
    for k in ("b", "i", "u"):
        if c.get("t") in ("st", "tx") and not c.get(k): c.pop(k, None)
    return json.dumps([[k, nrm(c[k])] for k in sorted(c)])
def state(g):
    if hasattr(g, "raw"): return [{"key": q.get("lv") or q["id"], "bg": q.get("bg"), "tp": q.get("tp"), "w": nrm(q.get("w")), "o": {o["id"]: fmt(o) for o in q["o"]}} for q in g.raw()]
    r = g.evaluate("G.state()")
    for q in r:
        if q: q["o"] = {k: json.dumps([[x, nrm(y)] for x, y in json.loads(v) if y is not None]) for k, v in q["o"].items()}
    return r
def count(g): return [len(p["o"]) if p else -1 for p in state(g)]
def diff(a, b):
    out = []
    if len(a) != len(b): out.append(f"pages {len(a)} / {len(b)}")
    for i, (p, q) in enumerate(zip(a, b)):
        if not p or not q: out.append(f"page {i} missing"); continue
        for f in ("key", "bg", "tp", "w"):
            if p[f] != q[f]: out.append(f"page {i} {f} {p[f]}/{q[f]}")
        m = [k for k in p["o"] if k not in q["o"]]; e = [k for k in q["o"] if k not in p["o"]]; d = [k for k in p["o"] if k in q["o"] and p["o"][k] != q["o"][k]]
        if m or e or d: out.append(f"page {i}: {len(m)} missing, {len(e)} extra, {len(d)} different" + (f" {p['o'][d[0]][:160]} / {q['o'][d[0]][:160]}" if d else ""))
    return out
def same(gs, wait=9):
    """everybody shows the same thing within a few seconds"""
    t = time.time(); r = []
    while time.time() - t < wait:
        s = [state(g) for g in gs]; r = [d for x in s[1:] for d in diff(s[0], x)]
        if not r: return []
        PG[0].wait_for_timeout(300)
    return r
def scribe(g, x, y, w=160, steps=24, ms=14, wob=22):
    """a real pen movement on the page"""
    import math
    m = g.mouse; m.move(x, y); m.down()
    for i in range(1, steps + 1): m.move(x + w * i / steps, y + math.sin(i / 2.2) * wob); g.wait_for_timeout(ms)
    m.up()
PG = [None]
def part(n): return not ONLY or str(n) in ONLY
with sync_playwright() as p:
    b = p.chromium.launch(channel="chrome", args=["--no-sandbox"])
    def dev(S, uid, **k): g = fakefire.device(b, S, uid, URL, **k); g.evaluate(HELP); PG[0] = g; return g
    def close(*gs):
        for g in gs:
            if g.errs: ok(f"no errors on {g.uid}", False, g.errs[:3])
            g.close() if hasattr(g, 'raw') else g.context.close()
    if part(1):
        S = fakefire.Server(); h = dev(S, "HOST"); f = dev(S, "FRIEND")
        nid = h.evaluate("()=>{const a=[],b=[],c=[];for(let i=0;i<40;i++)a.push(G.stroke(30+i%8*90,40+Math.floor(i/8)*80));for(let i=0;i<420;i++)b.push(G.stroke(10+i%20*36,20+Math.floor(i/20)*24,'cal',90));for(let i=0;i<5;i++)c.push(G.stroke(50,60+i*70));return G.note('Old note',[a,b,c])}")
        h.wait_for_timeout(1500); big = h.evaluate("id=>JSON.stringify(pc.get(nodes.find(n=>n.id==id).pg[1])).length", nid)
        # the last page was written on another device: this one only knows it from the account
        h.evaluate("async id=>{const n=nodes.find(n=>n.id==id),k=n.pg[2];await flush();await qq;await new Promise(r=>setTimeout(r,800));pc.delete(k);await ID(k)}", nid)
        code = start(h, [nid]); er = join(f, code); f.wait_for_timeout(1500); h.evaluate("id=>openNote(id)", nid); h.wait_for_timeout(500)
        ok("1 joining works", er == "", er); ok(f"1 an old note arrives whole (40, 420 and 5 strokes, one page is {big // 1000} KB)", count(f) == [40, 420, 5], count(f)); ok("1 host still has it", count(h) == [40, 420, 5], count(h))
        close(h, f)
    if part(2):
        S = fakefire.Server(); h = dev(S, "HOST"); f = dev(S, "FRIEND"); nid = h.evaluate("()=>{const a=[];for(let i=0;i<150;i++)a.push(G.stroke(20+i%10*70,300+Math.floor(i/10)*14));return G.note('N',[a])}"); code = start(h, [nid]); join(f, code); h.evaluate("id=>openNote(id)", nid); h.wait_for_timeout(1500)
        # how it looks on the friend's screen while the host writes: ink may only ever grow (going away and coming back is flicker), and it must keep moving
        f.evaluate("""()=>{const A=window.INKLOG=[];const R=lay(pi),rc=()=>{const d=devicePixelRatio||1;return[Math.round((view.x+R.x*view.z+20*view.z)*d),Math.round((view.y+R.y*view.z+20*view.z)*d),Math.round(700*view.z*d),Math.round(230*view.z*d)]};const T0=document.createElement('canvas'),g=T0.getContext('2d',{willReadFrequently:true});
          const t=()=>{const r=rc();T0.width=r[2]>>1;T0.height=r[3]>>1;g.drawImage(cv,r[0],r[1],r[2],r[3],0,0,T0.width,T0.height);try{g.drawImage(OV,r[0],r[1],r[2],r[3],0,0,T0.width,T0.height)}catch{}const d=g.getImageData(0,0,T0.width,T0.height).data;let n=0;for(let i=0;i<d.length;i+=4)if(d[i]>150)n++;A.push([Math.round(performance.now()),n]);window._stop||requestAnimationFrame(t)};t()}""")
        w0 = dict(S.w); t0 = time.time()
        box = h.evaluate("()=>{const r=cv.getBoundingClientRect(),o=lay(pi);return[r.left+view.x+o.x*view.z,r.top+view.y+o.y*view.z,view.z]}")
        for i in range(8): scribe(h, box[0] + (40 + i % 4 * 170) * box[2], box[1] + (60 + i // 4 * 90) * box[2], w=140 * box[2], steps=34, ms=16, wob=18 * box[2])
        f.wait_for_timeout(2500); A = f.evaluate("()=>{window._stop=1;return INKLOG}"); wr = sum(S.w.values()) - sum(w0.values())
        n = [a[1] for a in A]; dips = sum(1 for i in range(1, len(n)) if n[i] < n[i - 1] - max(25, .02 * max(n)))
        moves = [A[i][0] for i in range(1, len(n)) if n[i] > n[i - 1] + 2]; gaps = sorted(y - x for x, y in zip(moves, moves[1:])); steps = [n[i] - n[i - 1] for i in range(1, len(n)) if n[i] > n[i - 1] + 2]
        fr = sorted(A[i][0] - A[i - 1][0] for i in range(1, len(A)))
        print(f"     frames {len(A)}, dips {dips}, ink moved in {len(moves)} frames, biggest jump {max(steps) if steps else 0} of {max(n)}, longest wait {gaps[-1] if gaps else '-'} ms, slowest frame {fr[-1]} ms, cloud writes {wr} for 8 strokes in {time.time() - t0:.0f}s", flush=True)
        ok("2 the friend's screen never flickers while the host writes", dips == 0, dips); ok("2 the writing flows (many small steps, not a few jumps)", len(moves) > 60 and max(steps or [1e9]) < .16 * max(n), (len(moves), max(steps or [0]), max(n)))
        ok("2 all 8 strokes arrive as written", not same([h, f]), same([h, f], 1)); close(h, f)
    if part(3):
        # clocks: the friend's is 5 minutes behind, the host's 3 minutes ahead
        S = fakefire.Server(); h = dev(S, "HOST", skew=180000); f = dev(S, "FRIEND", skew=-300000); nid = h.evaluate("()=>G.note('N',[[G.stroke(50,50)]])"); code = start(h, [nid]); join(f, code); h.evaluate("id=>openNote(id)", nid); h.wait_for_timeout(1200)
        for i in range(4): f.evaluate("i=>G.add(G.stroke(60,90+i*30))", i); h.evaluate("i=>G.add(G.stroke(360,90+i*30))", i); h.wait_for_timeout(200)
        r = same([h, f]); ok("3 two devices with wrong clocks see the same", not r, r)
        # the same line changed by both, one after the other: the last change wins on both
        k = h.evaluate("()=>cp().o[0].id"); h.evaluate("k=>G.mv(k,40,0)", k); h.wait_for_timeout(700); f.evaluate("k=>G.mv(k,0,60)", k); r = same([h, f]); ok("3 the same thing changed by both ends the same", not r, r)
        y = h.evaluate("k=>cp().o.find(o=>o.id==k).p[1]", k); ok("3 the last change won", y > 100, y)
        h.evaluate("()=>liveDetach()"); h.evaluate("()=>liveOpen(cur)"); f.evaluate("()=>liveDetach()"); f.evaluate("()=>liveOpen(cur)"); h.wait_for_timeout(1500); r = same([h, f]); ok("3 closing and opening the note does not turn a moved line back", not r and h.evaluate("k=>cp().o.find(o=>o.id==k).p[1]", k) > 100, r)
        # a reload in the middle: what was drawn meanwhile is not lost
        h.evaluate("window.OFFLINE=1"); h.evaluate("()=>{for(let i=0;i<3;i++)G.add(G.stroke(200,300+i*20))}"); 
        for i in range(5): f.evaluate("i=>G.add(G.stroke(60,250+i*20))", i)
        h.wait_for_timeout(600); h.evaluate("window.OFFLINE=0"); h.wait_for_timeout(1500); f.reload(); f.wait_for_timeout(2500); f.evaluate(HELP); f.evaluate("()=>{if(!cur)return openNote(nodes.find(n=>n.live).id)}"); r = same([h, f]); ok("3 nothing is lost by losing the internet or reloading", not r and count(h)[0] == 17, (r, count(h), count(f))); close(h, f)
    if part(4):
        random.seed(4); S = fakefire.Server(); G = [dev(S, "HOST", lat=60), dev(S, "ANNA", lat=140, skew=90000), dev(S, "BEN", lat=300, skew=-240000), dev(S, "CARA", lat=90)]
        nid = G[0].evaluate("()=>{const a=[];for(let i=0;i<30;i++)a.push(G.stroke(20+i%6*100,40+Math.floor(i/6)*60));return G.note('Stress',[a,[]])}"); code = start(G[0], [nid]); [join(g, code) for g in G[1:]]; G[0].evaluate("id=>openNote(id)", nid); G[0].wait_for_timeout(1500)
        t = time.time(); acts = {}; made = set(); offs = {}
        while time.time() - t < SECS:
            i = random.randrange(4); g = G[i]; a = random.choices(["add", "burst", "mv", "rm", "undo", "text", "page", "off", "dead", "reload", "pen"], [30, 10, 12, 8, 8, 6, 5, 3, 2, 1.5, 8])[0]; acts[a] = acts.get(a, 0) + 1
            for j, u in list(offs.items()):
                if time.time() > u: G[j].evaluate("()=>{window.OFFLINE=0;window.DEAD=0}"); offs.pop(j)
            try:
                if a == "add": g.evaluate("([x,y,k])=>G.add(G.stroke(x,y,k))", [random.randrange(600), random.randrange(480), random.choice(["cal", "ink", "brush", "pl"])])
                elif a == "burst": g.evaluate("([x,y])=>{for(let i=0;i<12;i++)G.add(G.stroke(x+i*8,y+i*5))}", [random.randrange(400), random.randrange(400)])
                elif a == "mv": g.evaluate("([r,x,y])=>{const o=cp().o;if(o.length)G.mv(o[Math.floor(r*o.length)].id,x,y)}", [random.random(), random.randrange(-30, 30), random.randrange(-30, 30)])
                elif a == "rm": g.evaluate("r=>{const o=cp().o;if(o.length>10)G.rm(o[Math.floor(r*o.length)].id)}", random.random())
                elif a == "undo": g.evaluate("r=>undo(r)", random.random() < .3)
                elif a == "text": g.evaluate("([x,y])=>G.add({t:'tx',id:uid(),q:Date.now(),x,y,w:90,h:24,tx:'hello '+uid(),c:'#ffffff',s:18,b:0,i:0,u:0})", [random.randrange(500), random.randrange(450)])
                elif a == "page": g.evaluate("i=>go(i)", random.randrange(2))
                elif a == "pen": scribe(g, 300 + random.randrange(300), 200 + random.randrange(300), steps=10, ms=12)
                elif a == "off" and i not in offs: g.evaluate("window.OFFLINE=1"); offs[i] = time.time() + random.uniform(1, 5)
                elif a == "dead" and i not in offs: g.evaluate("window.DEAD=1"); offs[i] = time.time() + random.uniform(2, 6)
                elif a == "reload" and i not in offs: g.reload(); g.wait_for_timeout(1800); g.evaluate(HELP); g.evaluate("()=>{if(!cur){const n=nodes.find(n=>n.live);if(n)return openNote(n.id)}}")
            except Exception as e: ok("4 random use works: " + a, False, e)
            g.wait_for_timeout(random.choice([0, 20, 60, 150]))
        for g in G: g.evaluate("()=>{window.OFFLINE=0;window.DEAD=0}")
        r = same(G, 25); print("     did", acts, "strokes now", count(G[0]), "writes", S.w, flush=True); ok(f"4 four friends, {sum(acts.values())} random things in {SECS}s (wrong clocks, lost internet, dead links, reloads): everybody ends with the same pages", not r, (r, [count(g) for g in G]))
        ok("4 the database refused nothing", not S.deny, S.deny[:3]); close(*G)
    if part(5):
        S = fakefire.Server(); h = dev(S, "HOST"); f = dev(S, "FRIEND"); nid = h.evaluate("()=>G.note('N',[[G.stroke(50,50)]])"); code = start(h, [nid]); join(f, code); h.evaluate("id=>openNote(id)", nid); h.wait_for_timeout(1200)
        AP = "([bg,x])=>{const q=mkPage({size:'A5',or:'l',bg,tp:'l',sp:32,rw:6,cl:4},cur.id);pc.set(q.id,q);tpg(q);pgs.splice(pi+1,0,q);cur.pg=pgs.map(z=>z.id);tn(cur);pi++;bar();draw();G.add(G.stroke(x,80))}"
        h.evaluate(AP, ["#101820", 60]); r = same([h, f]); ok("5 a page the host adds later is shared too", not r and len(state(f)) == 2, r); f.evaluate("()=>go(1)"); f.evaluate(AP, ["#ffffff", 90]); r = same([h, f]); ok("5 a page a friend adds is shared too", not r and len(state(h)) == 3, r)
        for _ in range(3): h.evaluate("()=>{pi=0;draw()}"); f.evaluate("()=>{pi=0;draw()}"); h.evaluate(AP, ["#331111", 60]); f.evaluate(AP, ["#113311", 90])
        r = same([h, f]); ok("5 both add pages in the same place at the same moment: same order everywhere", not r and len(state(h)) == 9, (r, len(state(h)))); [h.evaluate("()=>{const p=pgs[1];pi=1;pgs.splice(1,1);pc.delete(p.id);ID(p.id);cput('p',p.id,null);cur.pg=pgs.map(x=>x.id);tn(cur);pi=0;bar();draw()}") for _ in range(6)]; r = same([h, f]); ok("5 six pages deleted again", not r and len(state(f)) == 3, (r, len(state(f)))); h.evaluate("()=>{pi=0;draw()}")
        h.evaluate("()=>{const q=pgs[0];q.bg='#223344';q.tp='d';pi=0;chg();draw()}"); r = same([h, f]); ok("5 paper changes are shared", not r, r)
        h.evaluate("()=>{const p=pgs[1];pi=1;pgs.splice(1,1);pc.delete(p.id);ID(p.id);cput('p',p.id,null);cur.pg=pgs.map(x=>x.id);tn(cur);pi=0;bar();draw()}"); r = same([h, f]); ok("5 a page the host deletes goes away for friends", not r and len(state(f)) == 2, (r, len(state(f))))
        g = dev(S, "LATE"); join(g, code); r = same([h, g]); ok("5 a friend who joins late gets everything", not r, r); close(h, f, g)
    if part(6):
        S = fakefire.Server(); h = dev(S, "HOST"); f = dev(S, "FRIEND"); PH = "async([c,w,h])=>{const v=document.createElement('canvas');v.width=w;v.height=h;const g=v.getContext('2d');const im=g.createImageData(w,h);for(let i=0;i<im.data.length;i+=4){im.data[i]=c[0]+Math.random()*30;im.data[i+1]=c[1]+Math.random()*30;im.data[i+2]=c[2]+Math.random()*30;im.data[i+3]=255}g.putImageData(im,0,0);const bl=await new Promise(r=>v.toBlob(r,'image/jpeg',.9));placeImg({blob:bl,w,h});await new Promise(r=>setTimeout(r,300));sel=[];return bl.size}"
        nid = h.evaluate("()=>G.note('N',[[]])"); h.evaluate("id=>openNote(id)", nid); h.wait_for_timeout(300); s1 = h.evaluate(PH, [[200, 40, 40], 1400, 900]); h.wait_for_timeout(700); code = start(h, [nid]); join(f, code); f.wait_for_timeout(2500)
        SEES = "()=>cp().o.filter(o=>o.t=='img').map(o=>{const m=IMG.get(o.id);return!!(m&&m.complete&&m.naturalWidth)})"
        ok(f"6 an old photo of the host shows at the friend ({s1 // 1000} KB)", f.evaluate(SEES) == [True], f.evaluate(SEES)); h.evaluate(PH, [[40, 160, 60], 1200, 800]); f.wait_for_timeout(3500); ok("6 a photo added later shows too", f.evaluate(SEES) == [True, True], f.evaluate(SEES))
        s2 = f.evaluate(PH, [[40, 60, 200], 1300, 900]); h.wait_for_timeout(4000); ok(f"6 a friend's photo shows at the host ({s2 // 1000} KB)", h.evaluate(SEES) == [True] * 3, h.evaluate(SEES)); g = dev(S, "LATE"); join(g, code); g.wait_for_timeout(4000); ok("6 and at a friend who joins late", g.evaluate(SEES) == [True] * 3, g.evaluate(SEES)); close(h, f, g)
    if part(7):
        S = fakefire.Server(); h = dev(S, "HOST"); f = dev(S, "FRIEND"); nid = h.evaluate("()=>G.note('N',[[G.stroke(50,50)]])"); code = start(h, [nid]); join(f, code); h.evaluate("id=>openNote(id)", nid); h.wait_for_timeout(1200)
        h.evaluate("()=>G.add(G.stroke(50,120))"); h.wait_for_timeout(800)
        for i in range(3): f.evaluate("i=>G.add(G.stroke(300,100+i*40))", i)
        same([h, f]); h.evaluate("()=>undo(0)"); r = same([h, f]); ok("7 undo takes back only my own line, never a friend's", not r and count(h) == [4], (r, count(h)))
        h.evaluate("()=>undo(1)"); r = same([h, f]); ok("7 redo brings it back", not r and count(f) == [5], (r, count(f)))
        k = f.evaluate("()=>cp().o[3].id"); h.evaluate("k=>G.rm(k)", k); same([h, f]); f.evaluate("()=>undo(0)"); r = same([h, f]); ok("7 undo does not bring back what a friend erased, or lose the rest", not r, r)
        # things with extra settings arrive as they are
        h.evaluate("()=>{for(const o of [{t:'rect',x1:10,y1:300,x2:90,y2:360,w:3,c:'#ff0000',fl:'#00ff00',rd:40},{t:'ell',x1:110,y1:300,x2:190,y2:360,w:3,c:'#ff0000',fl:'#0000ff'},{t:'line',x1:210,y1:300,x2:290,y2:360,w:6,c:'#ff0000',cp:'butt'},{t:'tx',x:300,y:300,w:200,h:30,fw:200,al:'c',tx:'Big',c:'#ffffff',s:22,b:1,i:0,u:1,g:32,wl:2,lh:32,hd:1},{t:'tb',x:300,y:360,w:200,h:60,s:16,c:'#ffffff',hd:1,cw:[100,100],cl:[['a','b'],['c','d']],rh:[30,30]}])G.add({...o,id:uid(),q:Date.now()})}")
        r = same([h, f]); ok("7 filled shapes, headings and tables arrive as they are", not r, r)
        # a scribble that erases, and a stroke that is given up, leave nothing at the friend
        h.evaluate("()=>{live=G.stroke(200,200,'ink',60);liveStrokeNet(live)}"); h.wait_for_timeout(700); h.evaluate("()=>{live.p.push(400,300,420,310);live.pr.push(50,50);liveStrokeNet(live)}"); h.wait_for_timeout(500); h.evaluate("()=>{live=null;draw()}"); f.wait_for_timeout(6500); r = same([h, f], 2); vis = f.evaluate("()=>typeof RSV=='undefined'?0:RSV.size"); ok("7 a stroke that was given up does not stay at the friend", not r and not vis, (r, vis)); close(h, f)
    if part(8):
        S = fakefire.Server(); h = dev(S, "HOST"); f = dev(S, "FRIEND"); nid = h.evaluate("()=>G.note('N',[[G.stroke(50,50)]])"); code = start(h, [nid], mode="view"); join(f, code); h.evaluate("id=>openNote(id)", nid); h.wait_for_timeout(1200)
        ok("8 view only: the friend cannot draw", f.evaluate("RO()")); h.evaluate("()=>G.add(G.stroke(50,120))"); r = same([h, f]); ok("8 view only: the friend sees new writing", not r, r)
        h.evaluate("()=>liveApply({mode:'edit',img:true,aud:false,rep:false,keep:false,nz:1,left:0})"); f.wait_for_timeout(1500); ok("8 changed to edit: the friend can draw", not f.evaluate("RO()")); f.evaluate("()=>G.add(G.stroke(300,120))"); r = same([h, f]); ok("8 and it arrives", not r and count(h) == [3], (r, count(h)))
        ok("8 the database refused nothing", not S.deny, S.deny[:3])
        # photos switched off and on again while it runs: the host never loses one, not even after a reload
        h.evaluate("async()=>{const c=document.createElement('canvas');c.width=c.height=300;const g=c.getContext('2d');for(let i=0;i<400;i++){g.fillStyle='hsl('+i*7+',80%,50%)';g.fillRect(i%20*15,Math.floor(i/20)*15,15,15)}const bl=await new Promise(r=>c.toBlob(r,'image/jpeg',.9)),id=uid();await IS(id,{blob:bl,mime:'image/jpeg',k:'i',ts:Date.now()},'a');G.add({t:'img',id:uid(),q:Date.now(),x:50,y:200,w:100,h:100,mid:id})}"); same([h, f]); ni = lambda g: g.evaluate("()=>{const n=cur||nodes.find(x=>x.live);return n.pg.reduce((s,id)=>s+(pc.get(id)?pc.get(id).o.filter(o=>o.t=='img').length:0),0)}"); a1 = (ni(h), ni(f))
        AP = "i=>liveApply({mode:'edit',img:i,aud:false,rep:false,keep:false,nz:1,left:0})"; h.evaluate(AP, False); f.wait_for_timeout(2500); a2 = (ni(h), ni(f)); h.evaluate("()=>liveDetach()"); h.evaluate("()=>liveOpen(cur)"); h.wait_for_timeout(2000); a3 = (ni(h), ni(f)); h.evaluate(AP, True); f.wait_for_timeout(2500); a4 = (ni(h), ni(f))
        ok("8 photos switched off and on again: the friend's goes and comes back, the host keeps it", (a1, a2, a3, a4) == ((1, 1), (1, 0), (1, 0), (1, 1)), (a1, a2, a3, a4))
        h.evaluate("()=>liveStop(0)"); f.wait_for_timeout(2000); ok("8 stopped: the host keeps the note, the friend's copy goes (keep is off)", h.evaluate("()=>nodes.filter(n=>n.k=='n').length") == 1 and f.evaluate("()=>nodes.filter(n=>n.k=='n').length") == 0, f.evaluate("()=>nodes.length"))
        h.wait_for_timeout(1500); left = [k for k in S.D if k.startswith("live/")]; ok("8 the room is cleaned up", not left, left[:4]); close(h, f)
    if part(9):
        # one person with two devices in the room, and a friend: the account's own sync must never take away a friend's writing
        S = fakefire.Server(); h = dev(S, "HOST"); h2 = dev(S, "HOST"); f = dev(S, "FRIEND"); nid = h.evaluate("()=>G.note('N',[[G.stroke(50,50)]])"); h.evaluate("id=>openNote(id)", nid); h2.wait_for_timeout(2500); h2.evaluate("id=>openNote(id)", nid); code = start(h, [nid]); join(f, code); h.wait_for_timeout(2500)
        for i in range(12):
            random.choice([h, h2]).evaluate("i=>G.add(G.stroke(50,80+i*20))", i); f.evaluate("i=>G.add(G.stroke(350,80+i*20))", i); h.wait_for_timeout(random.choice([50, 300, 900]))
        r = same([h, h2, f], 15); ok("9 two of my devices and a friend: 25 strokes on all three", not r and count(f) == [25], (r, count(h), count(h2), count(f))); close(h, h2, f)
    if part(10):
        # every tool, used for real (mouse and keyboard) by one person, looked at by the other
        S = fakefire.Server(); h = dev(S, "HOST"); f = dev(S, "FRIEND"); nid = h.evaluate("()=>G.note('N',[[]])"); code = start(h, [nid], aud=True, rep=True); join(f, code); h.evaluate("id=>openNote(id)", nid); h.wait_for_timeout(1200)
        def at(g, x, y): q = g.evaluate("([x,y])=>{const r=cv.getBoundingClientRect(),o=lay(pi);return[r.left+view.x+(o.x+x)*view.z,r.top+view.y+(o.y+y)*view.z]}", [x, y]); return q
        def drag(g, x, y, x2, y2, n=12):
            a, b2 = at(g, x, y), at(g, x2, y2); g.mouse.move(*a); g.mouse.down()
            for i in range(1, n + 1): g.mouse.move(a[0] + (b2[0] - a[0]) * i / n, a[1] + (b2[1] - a[1]) * i / n); g.wait_for_timeout(12)
            g.mouse.up(); g.wait_for_timeout(150)
        def typ(g): return [o["t"] for o in json.loads(g.evaluate("()=>JSON.stringify(cp().o)"))]
        def ink(g, x, y, w, hh): return g.evaluate("""([x,y,w,h])=>{const d=devicePixelRatio||1,o=lay(pi),X=Math.round((view.x+(o.x+x)*view.z)*d),Y=Math.round((view.y+(o.y+y)*view.z)*d),a=cv.getContext('2d').getImageData(X,Y,Math.round(w*view.z*d),Math.round(h*view.z*d)).data;let n=0;for(let i=0;i<a.length;i+=4)if(a[i]+a[i+1]+a[i+2]>230)n++;return n}""", [x, y, w, hh])
        def both(name, n=None, area=None):
            for A, B, w in ((h, f, "friend"),):
                r = same([h, f], 6); f.wait_for_timeout(500); c = len(typ(f)); ok(f"10 {name} reaches the friend" + (" and is drawn there" if area else ""), not r and (n is None or c == n) and (not area or ink(f, *area) > 8), (r, typ(h), typ(f), area and ink(f, *area)))
        for k, (pk, x) in enumerate([("cal", 20), ("ink", 190), ("brush", 360), ("pl", 530)]): h.evaluate("k=>{tool='pen';T.pt=k;bar()}", pk); drag(h, x, 30, x + 120, 50); both(f"pen {pk}", k + 1, (x, 15, 140, 50))
        h.evaluate("()=>{tool='hl';bar()}"); drag(h, 20, 80, 160, 80); both("highlighter", 5, (20, 65, 140, 30))
        n = 5
        for k, (sh, x) in enumerate([("line", 190), ("rect", 330), ("ell", 470), ("sq", 610), ("circ", 690)]): h.evaluate("k=>{tool='sh';T.sh.k=k;T.sh.fl=k=='rect'?'#226699':'';T.sh.rd=k=='rect'?30:0;bar()}", sh); drag(h, x, 75, x + 70, 115); n += 1; both(f"shape {sh}", n, (x - 4, 70, 80, 50))
        h.evaluate("()=>{T.sh.fl='';tool='tx';bar()}"); q = at(h, 30, 150); h.mouse.click(*q); h.wait_for_timeout(400); h.keyboard.type("Hello my friend", delay=60); h.wait_for_timeout(1900); t = f.evaluate("()=>(cp().o.find(o=>o.t=='tx')||{}).tx"); ok("10 text shows at the friend while it is still being typed", t == "Hello my friend", t); h.evaluate("()=>commitText()"); n += 1; both("typed text", n, (25, 130, 200, 60))
        q = at(h, 60, 152); h.evaluate("()=>{const o=cp().o.find(o=>o.t=='tx');startText(o,{x:o.x,y:o.y})}"); h.wait_for_timeout(300); h.keyboard.press("Control+End"); h.keyboard.type(" again", delay=30); h.evaluate("()=>commitText()"); r = same([h, f]); t = f.evaluate("()=>cp().o.find(o=>o.t=='tx').tx"); ok("10 changed text reaches the friend", not r and "again" in t, (r, t))
        h.evaluate("()=>{const o=cp().o.find(o=>o.t=='tx');sel=[o];tool='sel';bar();snap();o.b=1;o.c='#ff8800';o.s=30;meas(o);chg();sel=[];draw()}"); both("bold, colour and size of a text", n)
        h.evaluate("()=>{tool='st';bar()}"); q = at(h, 360, 230); h.mouse.click(*q); h.wait_for_timeout(400); h.keyboard.type("Sticky words", delay=30); h.evaluate("()=>commitText()"); n += 1; both("sticky note", n, (300, 170, 150, 100))
        h.evaluate("()=>{tool='cn';bar()}"); drag(h, 365, 118, 365, 165); n += 1; both("connector", n)
        h.evaluate("()=>{tool='pen';bar();tbInsert(2,2)}"); h.wait_for_timeout(300); n += 1; h.evaluate("()=>{const o=cp().o.find(o=>o.t=='tb');snap();o.x=520;o.y=180;o.cl[0][0]='Name';o.cl[1][1]='42';tbLay(o);chg();draw();try{tbEnd&&tbEnd()}catch{}}"); both("table with words in it", n)
        h.evaluate("()=>G.add({t:'xl',id:uid(),q:Date.now(),x:20,y:330,w:300,h:120,cells:{A1:{v:'5'},A2:{v:'=A1*2'},B1:{v:'hi',b:1,fc:'#334455'}},cw:{0:90}})"); n += 1; both("spreadsheet", n, (20, 330, 200, 60))
        h.evaluate("()=>{const o=cp().o.find(o=>o.t=='xl');snap();o.cells.A1={v:'7'};chg();draw()}"); both("a changed cell", n)
        k = h.evaluate("()=>cp().o[1].id"); h.evaluate("k=>{sel=[cp().o.find(o=>o.id==k)];tool='sel';bar();draw()}", k); b0 = h.evaluate("k=>{const b=bb(cp().o.find(o=>o.id==k));return[b.x+b.w/2,b.y+b.h/2]}", k); drag(h, b0[0], b0[1], b0[0] + 30, b0[1] + 220); both("moving something", n)
        h.evaluate("()=>{const l=cp().o.slice(0,3);snap();l.forEach(o=>{for(let i=0;i<o.p.length;i++)o.p[i]*=1.1;o.w*=1.1});cp().o[7].r=.6;l[0].c='#ff0000';chg();draw()}"); both("resize, turn and colour", n)
        ids = lambda g: g.evaluate("()=>cp().o.map(o=>o.id)")
        h.evaluate("()=>{const a=cp().o.find(o=>o.t=='rect'),b=cp().o.find(o=>o.t=='ell');snap();const s=[a],r=cp().o.filter(x=>x!==a);cp().o=[...r,...s];chg();lvOrder()}") if h.evaluate("()=>typeof lvOrder=='function'") else None; f.wait_for_timeout(900); ok("10 bringing something to the front shows at the friend", ids(h) == ids(f), "")
        h.evaluate("()=>undo(0)"); f.wait_for_timeout(900); ok("10 and undoing that too", ids(h) == ids(f), "")
        h.evaluate("()=>{sel=[];tool='er';T.er.w=30;bar()}"); drag(h, 530, 25, 660, 55); r = same([h, f]); c = len(typ(f)); ok("10 the eraser reaches the friend", not r and c < n, (r, c, n)); n = c
        h.evaluate("()=>undo(0)"); r = same([h, f]); ok("10 undo of the eraser reaches the friend", not r and len(typ(f)) == n + 1, r)
        h.evaluate("()=>{tool='lz';bar()}"); a, b2 = at(h, 60, 200), at(h, 260, 260); h.mouse.move(*a); h.mouse.down(); seen = 0
        for i in range(30): h.mouse.move(a[0] + (b2[0] - a[0]) * i / 30, a[1] + (b2[1] - a[1]) * i / 30); h.wait_for_timeout(30); seen = max(seen, f.evaluate("()=>LZ.reduce((m,s)=>Math.max(m,s.p.length),0)"))
        h.mouse.up(); ok("10 the laser shows at the friend", seen > 8, seen)
        h.evaluate("()=>{tool='pen';bar();const o=cp().o[0];o.lk={t:'w',u:'https://example.com/'};chg()}"); r = same([h, f]); ok("10 links on things", not r and f.evaluate("()=>!!cp().o[0].lk"), r)
        h.evaluate("async()=>{const id=uid(),b=new Blob([new Uint8Array(30000)],{type:'audio/webm'});await IS(id,{blob:b,mime:'audio/webm',dur:3,ts:Date.now(),k:'a',name:'Voice'},'a');G.add({t:'vo',id:uid(),q:Date.now(),x:600,y:400,w:44,h:44,name:'Voice',cl:[id]})}"); r = same([h, f]); f.wait_for_timeout(1500); au = f.evaluate("async()=>{const o=cp().o.find(o=>o.t=='vo');const b=o&&await mediaBlob(o.cl[0]);return b?b.size:0}"); ok("10 a voice recording reaches the friend and can be played", not r and au == 30000, (r, au))
        # a voice on a line that is not shared: a friend who moves the line does not take the voice off the host's copy
        h.evaluate("()=>{const o=cp().o[1];o.au=['rec00001'];chg()}"); same([h, f]); h.evaluate("()=>liveApply({mode:'edit',img:true,aud:false,rep:false,keep:false,nz:1,left:0})"); h.wait_for_timeout(1500); k = h.evaluate("()=>cp().o[1].id"); f.evaluate("k=>G.mv(k,5,5)", k); h.wait_for_timeout(1500)
        ok("10 a voice that is not shared stays on the line at the host", h.evaluate("k=>(cp().o.find(o=>o.id==k)||{}).au", k) == ["rec00001"] and not f.evaluate("k=>(cp().o.find(o=>o.id==k)||{}).au", k), (h.evaluate("k=>cp().o.find(o=>o.id==k)", k), f.evaluate("k=>cp().o.find(o=>o.id==k)", k)))
        h.evaluate("()=>liveApply({mode:'edit',img:true,aud:true,rep:true,keep:false,nz:1,left:0})"); r = same([h, f]); ok("10 voices switched on again: everything is there again", not r and f.evaluate("k=>(cp().o.find(o=>o.id==k)||{}).au", k) == ["rec00001"], r)
        # and the other way round
        f.evaluate("()=>{tool='tx';bar()}"); q = at(f, 330, 420); f.mouse.click(*q); f.wait_for_timeout(400); f.keyboard.type("From the friend", delay=30); f.evaluate("()=>commitText()"); r = same([h, f]); h.wait_for_timeout(500); ok("10 the friend's typed text shows at the host", not r and ink(h, 325, 400, 200, 50) > 8 and "From the friend" in h.evaluate("()=>JSON.stringify(cp().o)"), r)
        if len(sys.argv) > 4: h.evaluate("()=>{sel=[];draw()}"); h.wait_for_timeout(300); h.screenshot(path=sys.argv[4] + "/live_host.png"); f.screenshot(path=sys.argv[4] + "/live_friend.png")
        close(h, f)
    # the app's own live engine in one room with the real website (needs a Kotlin compiler: KOTLINC = its folder, ORGJSON = folder with org.json classes)
    if os.environ.get("KOTLINC") and (part(11) or part(12)):
        import appdev; cp = appdev.build(os.environ["KOTLINC"], os.environ["ORGJSON"])
        def stk(x, y, k="cal", n=24): import math; return {"t": "s", "id": appdev.uid(), "q": int(time.time() * 1000), "c": "#ffffff", "w": 2.4, "a": 1, "k": k, "p": [round(v, 1) for i in range(n) for v in (x + i * 3, y + math.sin(i / 3) * 14)], "pr": [60 + i % 20 for i in range(n)]}
        def pid(a, i=0): return a.raw()[i]["id"]
    if os.environ.get("KOTLINC") and part(11):
        ALL = [{"t": "rect", "x1": 10, "y1": 300, "x2": 90, "y2": 360, "w": 3, "c": "#ff0000", "fl": "#00ff00", "rd": 40}, {"t": "ell", "x1": 110, "y1": 300, "x2": 190, "y2": 360, "w": 3, "c": "#ff0000"}, {"t": "line", "x1": 210, "y1": 300, "x2": 290, "y2": 360, "w": 6, "c": "#ff0000", "cp": "butt"}, {"t": "tx", "x": 300, "y": 300, "w": 200, "h": 30, "fw": 200, "al": "c", "tx": "Big ✓ മലയാളം", "c": "#ffffff", "s": 22, "b": 1, "i": 0, "u": 1, "g": 32, "wl": 2, "lh": 32, "hd": 1}, {"t": "st", "x": 20, "y": 20, "w": 150, "h": 100, "tx": "note", "c": "#111111", "f": "#ffee88", "s": 18}, {"t": "tb", "x": 300, "y": 360, "w": 200, "h": 60, "s": 16, "c": "#ffffff", "hd": 1, "cw": [100, 100], "cl": [["a", "b"], ["c", "d"]], "rh": [30, 30]}, {"t": "xl", "x": 20, "y": 400, "w": 200, "h": 100, "cells": {"A1": {"v": "5"}, "B2": {"v": "=A1*2", "b": 1}}, "cw": {"0": 90}}, {"t": "cn", "x1": 1, "y1": 2, "x2": 30, "y2": 40, "w": 2, "c": "#ffffff", "a": None, "b": None, "ar": 1, "st": "s", "sa": None, "ea": None}]
        def more(o): return {**o, "id": appdev.uid(), "q": int(time.time() * 1000)}
        def both(S, h, f, app, web, w):
            r = same([web, app], 12); ok(f"11 {w}: an old note arrives whole", not r and len(state(app)) == 3, (r, count(web), count(app))); web.evaluate("()=>{if(!cur)return openNote(nodes.find(n=>n.live).id)}"); web.wait_for_timeout(500)
            app.do("add", pg=pid(app), l=[stk(60, 60)]); web.evaluate("()=>G.add(G.stroke(300,60))"); r = same([web, app]); ok(f"11 {w}: strokes go both ways", not r, r)
            for o in ALL: app.do("add", pg=pid(app), l=[more(o)])
            r = same([web, app]); ok(f"11 {w}: every kind of thing from the app shows on the site", not r, r)
            web.evaluate("l=>l.forEach(o=>G.add(o))", [more(o) for o in ALL]); r = same([web, app]); ok(f"11 {w}: every kind of thing from the site shows in the app", not r, r)
            t = [o for o in app.raw()[0]["o"] if o["t"] == "tx"][0]["id"]; app.do("mv", pg=pid(app), id=t, dx=20, dy=-30); r = same([web, app]); ok(f"11 {w}: moving goes across", not r, r)
            web.evaluate("k=>{const o=cp().o.find(o=>o.id==k);snap();o.tx='changed on the site';o.c='#ff8800';chg()}", t); r = same([web, app]); ok(f"11 {w}: changed words go across", not r and "changed on the site" in json.dumps(app.raw()), r)
            app.do("rm", pg=pid(app), id=t); r = same([web, app]); ok(f"11 {w}: erasing goes across", not r, r); app.do("undo", pg=pid(app), redo=False); r = same([web, app]); ok(f"11 {w}: undo goes across", not r and t in json.dumps(app.raw()), r)
            ids = lambda: ([o["id"] for o in app.raw()[0]["o"]], web.evaluate("()=>cp().o.map(o=>o.id)")); app.do("front", pg=pid(app), id=ids()[0][0]); web.wait_for_timeout(1200); a, c = ids(); ok(f"11 {w}: bringing to the front goes across", a == c, (a[-3:], c[-3:]))
            app.do("paper", pg=pid(app), bg="#223344"); r = same([web, app]); ok(f"11 {w}: paper goes across", not r, r)
            app.do("addpage", at=1, q={"id": appdev.uid(), "bg": "#101010", "tp": "l", "sp": 32, "rw": 6, "cl": 4, "w": 794, "h": 559, "o": [stk(50, 50)]}); r = same([web, app]); ok(f"11 {w}: a new page from the app goes across", not r and len(state(web)) == 4, (r, len(state(web))))
            k0 = web.evaluate("()=>LIVE.kof.get(cp().id)")
            app.dead = True; [app.do("add", pg=pid(app), l=[stk(20, 100 + i * 20)]) for i in range(3)]; web.evaluate("()=>{for(let i=0;i<3;i++)G.add(G.stroke(400,100+i*20))}"); web.wait_for_timeout(1500); app.dead = False; r = same([web, app]); ok(f"11 {w}: lost internet on the app loses nothing", not r, r)
            app.do("add", pg=pid(app), l=[stk(20, 300)]); app.reload(); web.evaluate("()=>G.add(G.stroke(400,300))"); r = same([web, app]); ok(f"11 {w}: closing and opening the app loses nothing", not r, (r, count(web), count(app)))
            web.evaluate("()=>{live=G.stroke(200,200,'ink',60);liveStrokeNet(live)}"); web.wait_for_timeout(700); ok(f"11 {w}: a line shows in the app while it is still being drawn", app.do("info")["parts"] > 0, app.do("info")); web.evaluate("()=>{live=null}")
            ok(f"11 {w}: the database refused nothing", not S.deny, S.deny[:3]); close(web, app)
        S = fakefire.Server(); h = dev(S, "HOST"); nid = h.evaluate("()=>{const b=[];for(let i=0;i<420;i++)b.push(G.stroke(10+i%20*36,20+Math.floor(i/20)*24,'cal',90));return G.note('Old',[[G.stroke(50,50)],b,[]])}"); code = start(h, [nid]); f = appdev.App(S, "APPF", cp); f.join(code); both(S, h, f, f, h, "site shares, app joins")
        S = fakefire.Server(); f = dev(S, "FRIEND"); h = appdev.App(S, "APPH", cp); h.host_note("ABC234", [[[stk(50, 50)], [stk(10 + i % 20 * 36, 20 + i // 20 * 24, "cal", 90) for i in range(420)], []]]); join(f, "ABC234"); both(S, h, f, h, f, "app shares, site joins")
    if os.environ.get("KOTLINC") and part(12):
        random.seed(12); S = fakefire.Server(); G = [dev(S, "HOST", lat=60), dev(S, "ANNA", lat=140, skew=90000), appdev.App(S, "BEN", cp, lat=250, skew=-240000), appdev.App(S, "CARA", cp, lat=90)]
        nid = G[0].evaluate("()=>{const a=[];for(let i=0;i<30;i++)a.push(G.stroke(20+i%6*100,40+Math.floor(i/6)*60));return G.note('Stress',[a,[]])}"); code = start(G[0], [nid]); join(G[1], code); G[2].join(code); G[3].join(code); G[0].evaluate("id=>openNote(id)", nid); G[0].wait_for_timeout(1500)
        t = time.time(); acts = {}; offs = {}
        while time.time() - t < SECS:
            i = random.randrange(4); g = G[i]; app = hasattr(g, "raw"); a = random.choices(["add", "burst", "mv", "rm", "undo", "text", "page", "off", "dead", "reload"], [30, 10, 14, 9, 9, 6, 5, 3, 3, 2])[0]; acts[a] = acts.get(a, 0) + 1
            for j, u in list(offs.items()):
                if time.time() > u: offs.pop(j); G[j].evaluate("()=>{window.OFFLINE=0;window.DEAD=0}") if not hasattr(G[j], "raw") else setattr(G[j], "dead", False)
            try:
                if app:
                    st = g.raw(); k = random.randrange(len(st)); q = st[k]; pg = q["id"]; o = random.choice(q["o"])["id"] if q["o"] else None
                    if a == "add": g.do("add", pg=pg, l=[stk(random.randrange(600), random.randrange(480), random.choice(["cal", "ink", "brush", "pl"]))])
                    elif a == "burst": g.do("add", pg=pg, l=[stk(random.randrange(400) + z * 8, random.randrange(400)) for z in range(12)])
                    elif a == "mv" and o: g.do("mv", pg=pg, id=o, dx=random.randrange(-30, 30), dy=random.randrange(-30, 30))
                    elif a == "rm" and len(q["o"]) > 10: g.do("rm", pg=pg, id=o)
                    elif a == "undo": g.do("undo", pg=pg, redo=random.random() < .3)
                    elif a == "text": g.do("add", pg=pg, l=[{"t": "tx", "id": appdev.uid(), "q": 1, "x": random.randrange(500), "y": random.randrange(450), "w": 90, "h": 24, "tx": "app " + appdev.uid(), "c": "#ffffff", "s": 18, "b": 0, "i": 0, "u": 0}])
                    elif a in ("off", "dead") and i not in offs: g.dead = True; offs[i] = time.time() + random.uniform(1, 6)
                    elif a == "reload" and i not in offs: g.reload()
                elif a == "add": g.evaluate("([x,y,k])=>G.add(G.stroke(x,y,k))", [random.randrange(600), random.randrange(480), random.choice(["cal", "ink", "brush", "pl"])])
                elif a == "burst": g.evaluate("([x,y])=>{for(let i=0;i<12;i++)G.add(G.stroke(x+i*8,y+i*5))}", [random.randrange(400), random.randrange(400)])
                elif a == "mv": g.evaluate("([r,x,y])=>{const o=cp().o;if(o.length)G.mv(o[Math.floor(r*o.length)].id,x,y)}", [random.random(), random.randrange(-30, 30), random.randrange(-30, 30)])
                elif a == "rm": g.evaluate("r=>{const o=cp().o;if(o.length>10)G.rm(o[Math.floor(r*o.length)].id)}", random.random())
                elif a == "undo": g.evaluate("r=>undo(r)", random.random() < .3)
                elif a == "text": g.evaluate("([x,y])=>G.add({t:'tx',id:uid(),q:Date.now(),x,y,w:90,h:24,tx:'hello '+uid(),c:'#ffffff',s:18,b:0,i:0,u:0})", [random.randrange(500), random.randrange(450)])
                elif a == "page": g.evaluate("i=>go(i)", random.randrange(2))
                elif a in ("off", "dead") and i not in offs: g.evaluate("window.DEAD=1" if a == "dead" else "window.OFFLINE=1"); offs[i] = time.time() + random.uniform(1, 5)
                elif a == "reload" and i not in offs: g.reload(); g.wait_for_timeout(1800); g.evaluate(HELP); g.evaluate("()=>{if(!cur){const n=nodes.find(n=>n.live);if(n)return openNote(n.id)}}")
            except Exception as e: ok("12 random use works: " + a, False, e)
            PG[0].wait_for_timeout(random.choice([0, 20, 60, 150]))
        for g in G: setattr(g, "dead", False) if hasattr(g, "raw") else g.evaluate("()=>{window.OFFLINE=0;window.DEAD=0}")
        r = same(G, 30); print("     did", acts, "strokes now", count(G[0]), "writes", S.w, flush=True); ok(f"12 two on the site and two in the app, {sum(acts.values())} random things in {SECS}s: everybody ends with the same pages", not r, (r, [count(g) for g in G])); ok("12 the database refused nothing", not S.deny, S.deny[:3]); close(*G)
    b.close()
print("live sharing: all good" if not bad else f"live sharing: {len(bad)} FAILED"); sys.exit(1 if bad else 0)
