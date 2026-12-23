"""The pen list guard: the calligraphy pen is first and the one you start with, all four pens sit in one line with their names readable, and your own choice stays.
   python3 ci/guard/site_pens.py http://localhost:8765/apps/ink/index.html [folder for pictures]"""
import sys
from playwright.sync_api import sync_playwright
bad = []
def ok(n, c, x=""):
    print(("ok   " if c else "FAIL ") + n, x if not c else "")
    if not c: bad.append(n)
with sync_playwright() as p:
    b = p.chromium.launch(channel="chrome", args=["--no-sandbox"])
    for n, w, h in [("pad", 1200, 750), ("phone", 375, 720), ("small phone", 340, 640)]:
        g = b.new_context(viewport={"width": w, "height": h}, device_scale_factor=2).new_page(); err = []; g.on("pageerror", lambda e: err.append(str(e)))
        g.goto(sys.argv[1]); g.wait_for_timeout(1500); g.get_by_text("New", exact=True).first.click(); g.get_by_text("New note").click(); g.wait_for_timeout(500)
        g.get_by_text("Notebook", exact=False).first.click(); g.wait_for_timeout(700); g.locator("input:focus").fill("Pens"); g.get_by_role("button", name="Create").first.click(); g.wait_for_timeout(1500)
        ok(n + ": starts with the calligraphy pen", g.evaluate("T.pt") == "cal")
        q = g.evaluate("[...T.pen.ps.map(v=>w2v('pen',v)),T.pen.wi,w2v('pen',T.pen.w)]"); ok(n + ": a new account starts with sizes 15, 30, 45, the middle one picked", q == [15, 30, 45, 1, 30], q)
        if n == "pad": g.locator("[data-a=ptype]:visible").first.click()
        else: g.evaluate("tool='pen';flyO='type';bar()")
        g.wait_for_timeout(500)
        r = g.evaluate("[...document.querySelectorAll('.pens .pk')].map(x=>{const r=x.getBoundingClientRect(),s=x.querySelector('span'),q=s.getBoundingClientRect();return[x.innerText.trim(),r.left,r.top,r.right,q.width,q.height,r.width]})")
        ok(n + ": four pens, calligraphy first", [q[0] for q in r] == ["Calligraphy", "Ink pen", "Brush", "Smooth pen"], r)
        ok(n + ": all in one line, on the screen", len({round(q[2]) for q in r}) == 1 and all(q[1] >= 0 and q[3] <= w for q in r), r)
        ok(n + ": every name fits on one line", all(q[5] < 20 and q[4] <= q[6] for q in r), r)
        if len(sys.argv) > 2: g.screenshot(path=f"{sys.argv[2]}/pens_{n.split()[0]}.png")
        if n == "pad":
            g.locator(".pens .pk[data-pk=brush]").click(); g.wait_for_timeout(300); g.reload(); g.wait_for_timeout(1500); ok("your own choice stays", g.evaluate("T.pt") == "brush")
            g.evaluate("(()=>{const o=JSON.parse(localStorage.getItem(KP+'t'));delete o.d4;o.pt='ink';o.pen.ps=[1.5,3,5];o.pen.wi=2;localStorage.setItem(KP+'t',JSON.stringify(o))})()"); g.reload(); g.wait_for_timeout(1500); ok("someone who already has sizes keeps them", g.evaluate("T.pen.ps.join()+'|'+T.pen.w") == "1.5,3,5|5"); ok("someone who used the old pen gets the new default once", g.evaluate("T.pt") == "cal")
        ok(n + ": no errors", not err, err); g.close()
    b.close()
print("pens: all good" if not bad else f"pens: {len(bad)} FAILED"); sys.exit(1 if bad else 0)
