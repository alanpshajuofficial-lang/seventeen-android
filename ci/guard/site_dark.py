"""The dark mode guard: on light and dark pages, dark mode on and off, with every pen: what shows while writing is what shows after the pen lifts, black and white ink can always be read,
and turning dark mode off gives black ink, never grey.   python3 ci/guard/site_dark.py http://localhost:8765/apps/ink/index.html"""
import sys, io
from playwright.sync_api import sync_playwright
from PIL import Image
URL = sys.argv[1]; bad = []
def ok(n, c, x=""):
    print(("ok   " if c else "FAIL ") + n, x if not c else "", flush=True)
    if not c: bad.append(n)
IP = "Mozilla/5.0 (iPad; CPU OS 16_7 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1"
JS = """()=>{cv.setPointerCapture=()=>{};window.ev=(t,x,y)=>cv.dispatchEvent(new PointerEvent(t,{pointerId:9,pointerType:'pen',clientX:x,clientY:y,pressure:t=='pointerup'?0:.6,buttons:t=='pointerup'?0:1,bubbles:true,cancelable:true}))}"""
def lum(p): return (.299 * p[0] + .587 * p[1] + .114 * p[2]) / 255
with sync_playwright() as p:
    for ua, who in ((None, "computer"), (IP, "iPad")):
        b = p.chromium.launch(channel="chrome", args=["--no-sandbox"]); g = b.new_context(viewport={"width": 1000, "height": 760}, device_scale_factor=1, has_touch=True, **({"user_agent": ua} if ua else {})).new_page(); er = []; g.on("pageerror", lambda e: er.append(str(e)))
        g.goto(URL); g.wait_for_timeout(1200); g.get_by_text("New", exact=True).first.click(); g.get_by_text("New note").click(); g.wait_for_timeout(400); g.get_by_text("Notebook", exact=False).first.click(); g.wait_for_timeout(400); g.locator("input:focus").fill("S"); g.get_by_role("button", name="Create").first.click(); g.wait_for_timeout(1200); g.evaluate(JS)
        def px(ink=(300, 400), page=(300, 330)):
            im = Image.open(io.BytesIO(g.screenshot())).convert("RGB"); f = max if lum(im.getpixel(page)) < .5 else min; box = [im.getpixel((x, y)) for x in range(ink[0] - 20, ink[0] + 20) for y in range(ink[1] - 5, ink[1] + 6)]; pg = im.getpixel(page)
            return max(box, key=lambda q: sum(abs(a - b) for a, b in zip(q, pg))), pg
        for bg in ("#ffffff", "#f4ecd6", "#000000"):
            for dk in (0, 1):
                for c, nm in (("#1b1b1b", "black"), ("#ffffff", "white"), ("#000000", "real black"), ("#ff4d4f", "red")):
                    for pen in ("cal", "ink", "pl", "brush"):
                        if pen != "cal" and (c == "#000000" or bg == "#f4ecd6"): continue
                        g.evaluate("([bg,dk,c,pen])=>{cur.dk=dk;const P=cp();P.bg=bg;P.tp='b';P.w=900;P.h=700;P.o=[];view={x:40,y:60,z:1};tool='pen';T.pen.c=c;T.pen.w=9;T.pt=pen;bar();draw()}", [bg, dk, c, pen]); g.wait_for_timeout(90)
                        g.evaluate("()=>{ev('pointerdown',200,400);for(let i=1;i<=30;i++)ev('pointermove',200+i*7,400+(i%3))}"); g.wait_for_timeout(90); a, pg = px()
                        g.evaluate("()=>ev('pointerup',411,401)"); g.wait_for_timeout(200); z, _ = px(); n = f"{who}, page {bg}, dark mode {'on' if dk else 'off'}, {nm}, {pen}"
                        same = max(abs(x - y) for x, y in zip(a, z)) < 40; far = abs(lum(z) - lum(pg)); good = far > .8 if c != "#ff4d4f" and (bg != "#f4ecd6") else far > .15 if c == "#ff4d4f" else far > .7 or (bg == "#f4ecd6")
                        if dk and bg != "#000000" and c != "#ff4d4f": good = good and lum(z) > .95; g.evaluate("()=>{cur.dk=0;draw()}"); g.wait_for_timeout(120); w, _ = px(); good = good and max(w) < 25
                        if not (same and good): ok(n, False, f"writing {a}, after {z}, page {pg}")
        ok(f"{who}: every page, colour and pen", not any(who in x for x in bad))
        r = g.evaluate("""()=>{const o={};for(const dk of[0,1]){cur.dk=dk;const P=cp();P.bg='#ffffff';P.o=[{t:'rect',id:'r',x1:100,y1:100,x2:200,y2:200,w:4,c:'#ff4d4f',fl:'#ffffff'}];tool='sel';sel=[P.o[0]];setColor('#1b1b1b');o[dk]=P.o[0].c}sel=[];return o}"""); ok(f"{who}: a selected thing painted black can be read", r["1"] == "#000000" and r["0"] == "#1b1b1b", r)
        ok(f"{who}: no errors", not er, er[:3]); b.close()
print("dark mode: all good" if not bad else f"dark mode: {len(bad)} FAILED"); sys.exit(bool(bad))
