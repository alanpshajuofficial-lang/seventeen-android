"""The dead-link guard: the internet works, but the database link is dead (as after a laptop slept). The site must get back by itself and lose nothing.
   python3 site_reconnect.py http://localhost:8765/index.html"""
import json, sys, time, os
from playwright.sync_api import sync_playwright
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "site_two_devices.py")).read(); ns = {}
exec(src[src.index("import json"):src.index("M = 60000")].replace("URL = sys.argv[1]; ", ""), ns); D, op = ns["D"], ns["op"]; URL = sys.argv[1]; bad = []
# DEAD=1: every call fails until the link is made new. DEAD=2: only a new page helps. DEAD=3: calls never answer until the link is made new
X = """(()=>{const f=window.firebase.firestore(),run=f.runTransaction,no=()=>Promise.reject({code:'unavailable'});window.DEAD=0;window.NEW=0;
f.runTransaction=g=>window.DEAD==3?new Promise(()=>{}):window.DEAD?no():run(g);f.disableNetwork=async()=>{window.NEW++;if(window.DEAD!=2)window.DEAD=0};f.enableNetwork=async()=>{};window.firebase.auth().currentUser.getIdToken=async()=>'x';})();"""
def ok(n, c, x=""):
    print(("ok   " if c else "FAIL ") + n, x, flush=True)
    if not c: bad.append(n)
now = int(time.time() * 1000)
D["users/U1"] = {"v": 3, "name": "Tester", "created": now, "setupDone": True, "ncDefault": False, "timers": [], "cfg": {"v": 1, "catMode": "custom", "chk": 40, "cats": [{"id": "study", "name": "Study", "hours": 8, "weight": 1}], "waste": {"on": False}, "idle": {"on": False}}, "sw": {"base": 0, "running": False, "t0": 0, "cat": "study", "mark": 0, "rs": 0, "rv": 0, "laps": [], "lastLap": 0, "dev": ""}}
run = lambda: D["users/U1"]["sw"]["running"]
with sync_playwright() as p:
    b = p.chromium.launch(channel="chrome", args=["--no-sandbox"]); c = b.new_context(viewport={"width": 1200, "height": 900}); c.expose_function("pyop", op); c.add_init_script(ns["MOCK"]); c.add_init_script(X); c.route("**/gstatic.com/**", lambda r: r.fulfill(body="", content_type="text/javascript"))
    g = c.new_page(); er = []; g.on("pageerror", lambda e: er.append(str(e))); loads = [0]; g.on("load", lambda: loads.__setitem__(0, loads[0] + 1)); g.goto(URL); g.wait_for_timeout(3500)
    def wait(f, s):
        t = time.time()
        while time.time() - t < s:
            if f(): return round(time.time() - t, 1)
            g.wait_for_timeout(250)
        return None
    g.evaluate("window.DEAD=1"); g.click("#swGo"); t = wait(run, 30); ok("a dead link heals by itself", t is not None and loads[0] == 1, f"after {t} s, {g.evaluate('window.NEW')} new link")
    g.evaluate("window.DEAD=1"); g.click("#swGo"); g.wait_for_timeout(3000); g.evaluate("document.querySelector('#whoBtn')?.click()"); g.wait_for_timeout(600)
    txt = g.evaluate("(document.getElementById('syncStatus')||{}).textContent||''"); print("     Profile says:", txt)
    ok("it does not blame the internet", "No connection" not in txt); t = wait(lambda: not run(), 30); ok("the pause arrives too", t is not None, f"after {t} s")
    # only a new page helps; Try again does it, and what was waiting is not lost
    g.evaluate("document.getElementById('tabToday').click()"); g.wait_for_timeout(500); g.evaluate("window.DEAD=2"); n = loads[0]; g.click("#swGo"); g.wait_for_timeout(2500); g.evaluate("document.querySelector('#whoBtn')?.click()"); g.wait_for_timeout(600)
    btn = g.locator("#syncBtn"); ok("Try again is there", btn.count() > 0)
    if btn.count(): btn.first.click()
    t = wait(lambda: loads[0] > n and run(), 60); ok("Try again brings it back, nothing lost, no logout", t is not None, f"after {t} s, page loads {loads[0] - n}")
    # calls that never answer
    g.wait_for_timeout(3000); g.evaluate("document.getElementById('tabToday').click()"); g.wait_for_timeout(400); g.evaluate("window.DEAD=3"); g.click("#swGo"); t = wait(lambda: not run(), 110); ok("a save that never answers does not block for ever", t is not None, f"after {t} s")
    ok("no errors", not er, er[:2]); b.close()
print("reconnect: all good" if not bad else f"{len(bad)} FAILED"); sys.exit(bool(bad))
