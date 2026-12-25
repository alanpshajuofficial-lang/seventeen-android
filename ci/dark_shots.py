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
def fg():
    return "app.seventeen" in sh("dumpsys window | grep mCurrentFocus")
def ensure():
    if not fg():
        print("RELAUNCH", flush=True); sh("am start -n app.seventeen/.MainActivity"); time.sleep(8)
def prof():
    tap_xy(948, 240); time.sleep(2.5)
time.sleep(6)
prof(); prof() if not find("Tracking and rules") and not find("More Productivity Apps", exact=False) else None
ok = True
print("profile tap", ok, flush=True); time.sleep(2); shot("profile")
tap("More Productivity Apps", exact=False, wait=1.5); shot("apps")
tap("Open", exact=True, wait=3)
for _ in range(3):
    if find("My Notes"): break
    ensure(); prof(); tap("More Productivity Apps", exact=False, wait=1.5); tap("Open", exact=True, wait=3)
shot("lib_empty")
tap("New", exact=True, last=True, wait=1.2); shot("new_menu")
tap("New folder", wait=1.2); shot("new_folder")
sh("input text ACCA"); time.sleep(0.8); tap("Create", wait=2); shot("lib_folder")
tap("New", exact=True, last=True, wait=1.2); tapc("New note", 540, 1288); shot("kind")
tapc("Notebook", 310, 1210, exact=False); 
time.sleep(1); sh("input tap 543 817"); time.sleep(0.6)
n = find("Name"); sh("input tap 660 520"); time.sleep(1); sh("input text Dark"); time.sleep(0.8); shot("new_nb"); sh("input keyevent 111"); time.sleep(0.8)
tap("Create", last=True, wait=4); shot("white_page")
def bc(tool=None, panel=None):
    c = "am broadcast -a app.seventeen.SHOT"
    if tool: c += f" --es tool {tool}"
    if panel: c += f" --es panel {panel}"
    sh(c); time.sleep(1.3)
import math
def pen(pts, up=True):
    c = ["input stylus motionevent DOWN %d %d" % pts[0]] + ["input stylus motionevent MOVE %d %d" % p for p in pts[1:]]
    if up: c.append("input stylus motionevent UP %d %d" % pts[-1])
    sh("; ".join(c)); time.sleep(0.8)
def word(x, y, n=4): return [(int(x + i * 6), int(y - 45 * abs(math.sin(i * .55)))) for i in range(n * 12)]
bc("pen", "pageset"); sh("input tap 660 1352"); time.sleep(0.8); tap("Apply", last=True, wait=2); shot("white_now")
bc("pen");
for i in range(3): pen(word(130 + i * 300, 1180, 3))
pen(word(130, 1350, 3)); shot("light_written")
bc("pen", "pageset"); shot("page_settings"); print([n[0] for n in nodes() if n[0]][:40], flush=True)
for _ in range(3):
    d = find("Dark mode")
    if d: break
    sh("input swipe 540 1500 540 1100 300"); time.sleep(0.6)
if d: sh("input tap 900 %d" % d[2]); time.sleep(1.2); tap("On", last=True, wait=1); shot("dark_on")
tap("Apply", last=True, wait=3); shot("dark_page")
w = word(430, 1350, 3); pen(w, up=False); shot("dark_pen_down"); sh("input stylus motionevent UP %d %d" % w[-1]); time.sleep(1); shot("dark_pen_up")
bc("er"); shot("eraser"); 
for _ in range(6):
    n = find("Scribble to erase") or find("Scribble")
    if n and 0 < n[1] < 1040: sh(f"input tap {n[1]} {n[2]}"); time.sleep(1); shot("scribble_on"); break
    sh("input swipe 900 212 300 212 400"); time.sleep(0.8)
else: print("MISSING the scribble button", [n[0] for n in nodes() if n[0]][:60], flush=True)
bc("er", "scp"); shot("fly_scribble"); print([n[0] for n in nodes() if n[0]][:60], flush=True)
sh("input keyevent 4"); time.sleep(0.6); bc("pen"); shot("before_strike")
z = []
for i in range(9):
    a, b = (400, 690) if i % 2 == 0 else (690, 400)
    z += [(int(a + (b - a) * k / 8), int(1125 + 7 * i + 7 * k / 8)) for k in range(8)]
pen(z); time.sleep(0.8); shot("after_strike")
tap("Undo", wait=1); shot("after_undo")
print("done", flush=True)
