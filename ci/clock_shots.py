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

# ---- the stopwatch on the live website and in the app, same account; later the phone's own clock is set 5 seconds wrong on purpose
print(subprocess.run("pip3 install --break-system-packages playwright 2>&1 | tail -1", shell=True, capture_output=True, text=True).stdout, flush=True)
import site, importlib; sys.path.append(site.getusersitepackages()); importlib.invalidate_caches()
from playwright.sync_api import sync_playwright
def seek():
    """scroll the phone until the stopwatch buttons are on the screen"""
    for _ in range(9):
        x = nodes(); n = [k for k in x if k[0] in ("Lap", "Reset")]
        if n and n[0][2] < 2000: return [k[0] for k in x if k[0] in ("Start", "Pause", "Resume", "Lap", "Reset", "Stopwatch")]
        sh("input swipe 540 1700 540 900 300"); time.sleep(.8)
    return None
with sync_playwright() as p:
    b = p.chromium.launch(channel="chrome"); pg = b.new_page(viewport={"width": 1200, "height": 900})
    pg.goto("https://progress-seventeen.netlify.app/"); pg.wait_for_timeout(4000)
    pg.fill("#uName", nm); pg.fill("#uPass", "ShotPass123"); pg.click("#authSubmit"); pg.wait_for_timeout(8000)
    def el():
        """the website's stopwatch in seconds, with the moment it was read"""
        t = time.time(); v = pg.evaluate("document.getElementById('swMain').textContent + document.getElementById('swCs').textContent"); t2 = time.time()
        m = re.findall(r"\d+", v); return int(m[0]) * 3600 + int(m[1]) * 60 + int(m[2]) + int(m[3]) / 100, (t + t2) / 2, pg.inner_text("#swGo")
    def cmp(tag):
        e, t, go = el(); a = time.time(); data = adb("exec-out", "screencap", "-p", out=True); z = time.time(); open(f"{OUT}/{tag}.png", "wb").write(data)
        r = go == "Pause"; print(f"{tag}: website says {go!r}; on the phone picture it should read {e + (a - t if r else 0):.1f} to {e + (z - t if r else 0):.1f}", flush=True)
    print("phone at", seek(), flush=True)
    pg.evaluate("document.getElementById('swGo').click()"); pg.wait_for_timeout(1500); cmp("A_1s_after_site_start"); pg.wait_for_timeout(4000); cmp("A_later")
    n = find("Pause"); print("pause", n, flush=True)
    if n: tap_xy(n[1], n[2]); time.sleep(2); print("B site after phone Pause:", el(), flush=True); cmp("B_phone_paused")
    n = find("Start") or find("Resume"); print("start", n, flush=True)
    if n: tap_xy(n[1], n[2]); time.sleep(2); print("C site after phone Start:", el(), flush=True); cmp("C_phone_started")
    subprocess.run("adb root; sleep 3; adb shell settings put global auto_time 0; adb shell date @$(( $(date +%s) + 5 ))", shell=True)
    print("phone clock ahead by", int(sh("date +%s").strip()) - int(time.time()), "s", flush=True)
    sh("am force-stop app.seventeen"); time.sleep(1); sh("am start -n app.seventeen/.MainActivity"); time.sleep(18); print("phone at", seek(), flush=True); cmp("D_wrong_clock"); time.sleep(3); cmp("D_wrong_clock2")
    # paused on the website and started again while the app is closed; the app is opened and Pause is tapped at once
    sh("am force-stop app.seventeen"); pg.evaluate("document.getElementById('swGo').click()"); pg.wait_for_timeout(1500); print("E site", el(), flush=True)
    pg.evaluate("document.getElementById('swGo').click()"); pg.wait_for_timeout(1500); sh("am start -n app.seventeen/.MainActivity"); time.sleep(9); print("phone at", seek(), flush=True); cmp("E_opened")
    b.close()
print("done", flush=True)
