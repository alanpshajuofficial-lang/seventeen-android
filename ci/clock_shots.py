import subprocess, time, re, os, sys, random, xml.etree.ElementTree as ET
OUT = sys.argv[1] if len(sys.argv) > 1 else "/tmp/shots"
os.makedirs(OUT, exist_ok=True)
N = [0]
def adb(*a, out=False):
    r = subprocess.run(["adb", *a], capture_output=True)
    return r.stdout if out else None
def sh(cmd): return subprocess.run(["adb", "shell", cmd], capture_output=True, text=True).stdout
def dismiss():
    n = find("Wait")
    if n and find("isn't responding", exact=False): tap_xy(n[1], n[2]); time.sleep(1)
def shot(name):
    time.sleep(1.2)
    dismiss()
    N[0] += 1
    data = adb("exec-out", "screencap", "-p", out=True)
    open(f"{OUT}/{N[0]:02d}_{name}.png", "wb").write(data)
    print("shot", name, len(data), flush=True)
def dump():
    for _ in range(6):
        sh("uiautomator dump /sdcard/u.xml")
        x = sh("cat /sdcard/u.xml")
        if "<hierarchy" in x:
            try: return ET.fromstring(x[x.index("<hierarchy"):])
            except Exception: pass
        time.sleep(1)
    return None
def nodes():
    r = dump(); res = []
    if r is None: return res
    for n in r.iter("node"):
        b = re.findall(r"\d+", n.get("bounds", ""))
        if len(b) == 4:
            x1, y1, x2, y2 = map(int, b)
            res.append((n.get("text", "") or n.get("content-desc", ""), (x1 + x2) // 2, (y1 + y2) // 2, x1, y1, x2, y2, n.get("class", "")))
    return res
def find(text, exact=True, last=False):
    m = [n for n in nodes() if (n[0] == text if exact else text.lower() in n[0].lower()) and n[0]]
    if not m: return None
    return m[-1] if last else m[0]
def tap_xy(x, y): sh(f"input tap {x} {y}")
def tap(text, exact=True, last=False, wait=1.0):
    n = None
    for _ in range(3):
        n = find(text, exact, last)
        if n: break
        time.sleep(2)
    if not n: print("MISSING", text, flush=True); return False
    tap_xy(n[1], n[2]); time.sleep(wait); return True
def tapc(text, x, y, wait=1.2, **kw):
    if tap(text, wait=wait, **kw): return True
    print("NODES", [n[0] for n in nodes() if n[0]][:40], flush=True)
    tap_xy(x, y); time.sleep(wait); return False
def swipe_up(frac=0.6):
    sh(f"input swipe 540 {int(2000*0.8)} 540 {int(2000*(0.8-frac))} 400"); time.sleep(0.8)
def swipe_down(): sh("input swipe 540 700 540 1900 300"); time.sleep(0.8)
def typ(text):
    for ch in text.replace(" ", "%s").replace("%s", "\n").split("\n")[0:0]: pass
    sh("input text " + text.replace(" ", "%s"))
def back(): sh("input keyevent 4"); time.sleep(1)
def top(): 
    for _ in range(6): swipe_down()
def scroll_shots(name, n=6):
    top(); shot(name + "_a")

sh("settings put global hide_error_dialogs 1"); time.sleep(20)
def fg():
    return "app.seventeen" in sh("dumpsys window | grep mCurrentFocus")
def launch():
    global nm
    nm = "ShotTester" + "".join(random.choice("abcdefghjkmnpqrstuvwxyz") for _ in range(6))
    sh("input keyevent 4"); sh("input keyevent 3"); time.sleep(1)
    sh("am force-stop app.seventeen"); time.sleep(1)
    sh("am start -n app.seventeen/.MainActivity --es shot_name %s --es shot_pass ShotPass123 --ez shot_create true" % nm)
    time.sleep(18)
for attempt in range(5):
    launch()
    if fg() and tap("Today", wait=0.5):
        print("app up on attempt", attempt, flush=True); break
    print("app not up, retry", attempt, flush=True)

# ---- the stopwatch on the live website and in the app, same account; the phone's own clock is set 5 seconds wrong on purpose
import threading
print(subprocess.run("pip3 install --break-system-packages playwright 2>&1 | tail -1", shell=True, capture_output=True, text=True).stdout, flush=True)
import site, importlib; sys.path.append(site.getusersitepackages()); importlib.invalidate_caches()
print(subprocess.run("for i in 1 2 3; do date -u; curl -sI 'https://progress-seventeen.netlify.app/version.json?t='$RANDOM | grep -iE '^(HTTP|date|age|cache)'; sleep 2; done", shell=True, capture_output=True, text=True).stdout, flush=True)
from playwright.sync_api import sync_playwright
def app_time():
    """the running stopwatch as the phone shows it, with the moment it was read"""
    t = time.time(); x = nodes(); t2 = time.time()
    c = [n[0] for n in x if re.fullmatch(r"\d\d:\d\d:\d\d", n[0].strip())]
    return c, round(t2 - t, 1)
def ocr_shot(name): shot(name)
with sync_playwright() as p:
    b = p.chromium.launch(channel="chrome"); pg = b.new_page(viewport={"width": 1200, "height": 900})
    pg.goto("https://progress-seventeen.netlify.app/"); pg.wait_for_timeout(4000)
    pg.fill("#uName", nm); pg.fill("#uPass", "ShotPass123"); pg.click("#authSubmit"); pg.wait_for_timeout(8000)
    print("site in:", pg.evaluate("!document.getElementById('app').hidden"), pg.inner_text("#authError")[:120], flush=True)
    pg.screenshot(path=f"{OUT}/site_1.png")
    st = lambda: pg.inner_text("#swMain").replace("\n", "")
    if pg.evaluate("document.getElementById('app').hidden"):
        print("SETUP", pg.inner_text("body")[:400], flush=True)
    # A: start on the website
    pg.evaluate("document.getElementById('swGo').click()"); pg.wait_for_timeout(4000)
    print("A site running:", st(), "button", pg.inner_text("#swGo"), "| app:", app_time(), flush=True)
    def both(tag):
        # the website is read right before and right after the phone's picture
        a = st(); shot("app_" + tag); c = st(); pg.screenshot(path=f"{OUT}/site_{tag}.png"); print(tag, "site before/after the phone picture:", a, c, flush=True)
    both("A_run")
    # B: stop in the app, site must stop too
    print("B pause in the app", tap("Pause", wait=3), "site button:", pg.inner_text("#swGo"), st(), flush=True); both("B_paused")
    # C: start in the app, site must run the same one
    print("C start in the app", tap("Start", wait=3) or tap("Resume", wait=3), "site button:", pg.inner_text("#swGo"), st(), flush=True); both("C_run")
    # D: the phone's clock is 5 s ahead; the app is opened again (cold), and Stop/Start is tapped straight away
    subprocess.run("adb root; sleep 3; adb shell settings put global auto_time 0; adb shell date @$(( $(date +%s) + 5 ))", shell=True)
    print("phone clock", sh("date +%s").strip(), "real", int(time.time()), flush=True)
    sh("am force-stop app.seventeen"); time.sleep(1); sh("am start -n app.seventeen/.MainActivity"); time.sleep(16)
    both("D_skew"); time.sleep(4); both("D_skew2")
    # E: closed app, started on the site meanwhile, first tap right after opening
    pg.evaluate("document.getElementById('swGo').click()"); pg.wait_for_timeout(2500); print("E site paused", st(), flush=True)
    sh("am force-stop app.seventeen"); time.sleep(1); pg.evaluate("document.getElementById('swGo').click()"); pg.wait_for_timeout(9000); print("E site runs", st(), flush=True)
    sh("am start -n app.seventeen/.MainActivity"); time.sleep(9); both("E_open"); print("E site button", pg.inner_text("#swGo"), st(), flush=True)
    b.close()
print("done", flush=True)
