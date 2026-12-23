"""iPad guard: writes a sentence of quick strokes with a resting palm, once as an iPad and once as an ordinary tablet.
   python3 site_ipad.py http://localhost:8765/apps/ink/index.html"""
import sys, json
from playwright.sync_api import sync_playwright
URL = sys.argv[1]; bad = []
IP = "Mozilla/5.0 (iPad; CPU OS 16_7 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1"
AN = "Mozilla/5.0 (Linux; Android 14; Xiaomi Pad) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0 Safari/537.36"
T = """async()=>{cv.setPointerCapture=()=>{};const W=ms=>new Promise(r=>setTimeout(r,ms)),R={};
const ev=(t,id,pt,x,y,o={})=>cv.dispatchEvent(new PointerEvent(t,{pointerId:id,pointerType:pt,clientX:x,clientY:y,pressure:pt=='pen'&&t!='pointerup'?.4:0,buttons:t=='pointerup'?0:1,bubbles:true,cancelable:true,...o}));
const tch=t=>{const e=new Event(t,{bubbles:true,cancelable:true});cv.dispatchEvent(e);return e.defaultPrevented};
const n=()=>cp().o.length,v=()=>[view.x,view.y,view.z].map(a=>a.toFixed(1)).join();
const st=async(x,y,k=6)=>{ev('pointerdown',9,'pen',x,y);for(let i=1;i<=k;i++){ev('pointermove',9,'pen',x+i*2,y+(i%2?14:0)+i);await W(3)}ev('pointerup',9,'pen',x+k*2+1,y+k)};
tool='pen';T.pt='ink';bar();R.startStopped=tch('touchstart');R.moveStopped=tch('touchmove');
await st(300,300);R.first=n();R.lock=lock;await W(700);
/* the palm lands first and slides, then the pen writes */
let v0=v(),k0=n();ev('pointerdown',20,'touch',700,650);for(let i=1;i<9;i++)ev('pointermove',20,'touch',700+i*3,650+i*6);await W(20);R.palmMovedPage=v()!=v0;
for(let i=0;i<12;i++){await st(320+i*22,360);await W(15)}R.oneFingerPalm=n()-k0;ev('pointerup',20,'touch',724,698);await W(700);
/* two parts of the palm touch down, the pen starts while they rest, and they shift during the writing */
v0=v();k0=n();ev('pointerdown',21,'touch',700,650);ev('pointerdown',22,'touch',760,700);ev('pointermove',21,'touch',690,655);await W(60);for(let i=0;i<10;i++){ev('pointerdown',9,'pen',320+i*22,420);ev('pointermove',9,'pen',326+i*22,430);ev('pointermove',22,'touch',765+i*3,705);ev('pointermove',9,'pen',330+i*22,440);ev('pointerup',9,'pen',331+i*22,441);await W(30)}
R.twoPartPalm=n()-k0;R.palmPinch=v()!=v0;ev('pointerup',21,'touch',690,655);ev('pointerup',22,'touch',795,705);await W(30);
/* the palm taps twice between words */
k0=n();await W(620);for(let j=0;j<2;j++){ev('pointerdown',31,'touch',700,650);ev('pointerdown',32,'touch',760,690);await W(60);ev('pointerup',31,'touch',700,650);ev('pointerup',32,'touch',760,690);await W(120)}R.palmUndid=k0-n();
/* a pen report without its button flag in the middle of a stroke */
k0=n();ev('pointerdown',9,'pen',300,520);for(let i=1;i<20;i++)ev('pointermove',9,'pen',300+i*6,520+(i%3)*8,i==9?{buttons:0}:{});ev('pointerup',9,'pen',420,520);R.pieces=n()-k0;R.points=cp().o[n()-1].p.length;await W(3200);
/* on purpose: two fingers zoom and move, two quick two-finger taps undo */
let z0=view.z;ev('pointerdown',41,'touch',500,400);ev('pointerdown',42,'touch',600,400);for(let i=1;i<=20;i++){ev('pointermove',41,'touch',500-i*5,400);ev('pointermove',42,'touch',600+i*5,400);await W(5)}ev('pointerup',41,'touch',400,400);ev('pointerup',42,'touch',700,400);R.zoomed=(view.z/z0).toFixed(2);await W(100);
v0=v();ev('pointerdown',43,'touch',500,400);ev('pointerdown',44,'touch',600,400);for(let i=1;i<=20;i++){ev('pointermove',43,'touch',500,400-i*6);ev('pointermove',44,'touch',600,400-i*6);await W(5)}ev('pointerup',43,'touch',500,280);ev('pointerup',44,'touch',600,280);R.twoFingerMove=v()!=v0;await W(700);
k0=n();for(let j=0;j<2;j++){ev('pointerdown',51,'touch',500,400);ev('pointerdown',52,'touch',600,400);await W(40);ev('pointerup',51,'touch',500,400);ev('pointerup',52,'touch',600,400);await W(90)}R.undoTap=k0-n();
tool='none';bar();v0=v();ev('pointerdown',61,'touch',500,500);for(let i=1;i<9;i++)ev('pointermove',61,'touch',500,500-i*8);ev('pointerup',61,'touch',500,436);R.handTool=v()!=v0;return R}"""
def run(p, ua):
    b = p.chromium.launch(channel="chrome", args=["--no-sandbox"]); c = b.new_context(viewport={"width": 1024, "height": 768}, device_scale_factor=2, has_touch=True, user_agent=ua); g = c.new_page(); er = []; g.on("pageerror", lambda e: er.append(str(e)))
    g.goto(URL); g.wait_for_timeout(1200); g.get_by_text("New", exact=True).first.click(); g.get_by_text("New note").click(); g.wait_for_timeout(400); g.get_by_text("Notebook", exact=False).first.click(); g.wait_for_timeout(400); g.fill("dialog input[name=name]", "t"); g.get_by_role("button", name="Create").click(); g.wait_for_timeout(1000)
    r = g.evaluate(T); r["ipad"] = g.evaluate("IPAD"); r["errors"] = er; b.close(); return r
with sync_playwright() as p:
    i = run(p, IP); a = run(p, AN); print("iPad    ", json.dumps(i)); print("ordinary", json.dumps(a))
def ok(n, c):
    print(("ok   " if c else "FAIL ") + n)
    if not c: bad.append(n)
ok("the iPad part runs on the iPad and nowhere else", i["ipad"] and not a["ipad"] and not a["moveStopped"] and not a["startStopped"])
ok("the page claims the Pencil (Scribble stays out)", i["startStopped"] and i["moveStopped"])
ok("every quick stroke arrives with a palm resting", i["oneFingerPalm"] == 12 and i["twoPartPalm"] == 10); ok("the palm never moves or zooms the page", not i["palmMovedPage"] and not i["palmPinch"])
ok("the palm never undoes", i["palmUndid"] == 0); ok("a stroke is never cut in pieces", i["pieces"] == 1)
ok("two fingers still zoom, move and undo; the hand tool still moves", float(i["zoomed"]) > 1.8 and i["twoFingerMove"] and i["undoTap"] >= 1 and i["handTool"]); ok("no errors", not i["errors"] and not a["errors"])
print("iPad: all good" if not bad else f"{len(bad)} FAILED"); sys.exit(bool(bad))
