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
ok = tap("Profile and settings", exact=False) or tap("PROFILE") or tap("ShotTester", exact=False)
print("profile tap", ok, flush=True); time.sleep(2); shot("profile")
tap("More Productivity Apps", exact=False, wait=1.5); shot("apps")
tap("Open", exact=True, wait=3)
for _ in range(3):
    if find("My Notes"): break
    ensure(); tap("Profile and settings", exact=False) or tap("PROFILE") or tap("ShotTester", exact=False); tap("More Productivity Apps", exact=False, wait=1.5); tap("Open", exact=True, wait=3)
shot("lib_empty")

# ---- nothing written may ever be lost: offline note, closing the app at once, Sync, switching to Online, undo, eraser, resizing
def open_note():
    for _ in range(4):
        if find("Back to library"): return True
        n = [x for x in nodes() if "Shot" in x[0] or "Notebook" in x[0] or "fresh" in x[0]]
        print("CARDS", [x[0] for x in nodes() if x[0]][:40], flush=True)
        if n: tap_xy(n[0][1], n[0][2]); time.sleep(3)
        else: time.sleep(2)
    return bool(find("Back to library"))
for _k in range(4):
    sh("am broadcast -a app.seventeen.SHOTNB"); time.sleep(6)
    if find("Back to library"): break
    ensure()
print("MODE", [x[0] for x in nodes() if "Sync" in x[0] or "line" in x[0]], flush=True)
def bc(tool=None, panel=None):
    c = "am broadcast -a app.seventeen.SHOT"
    if tool: c += f" --es tool {tool}"
    if panel: c += f" --es panel {panel}"
    sh(c); time.sleep(1.3)
def stroke(x0, y0, x1, y1, ms=250): sh(f"input swipe {x0} {y0} {x1} {y1} {ms}")
def again(name):
    ensure(); time.sleep(6)
    if not find("Back to library"):
        tap("Profile and settings", exact=False) or tap("PROFILE"); tap("More Productivity Apps", exact=False, wait=1.5); tap("Open", exact=True, wait=4)
    print("open", name, open_note(), flush=True); time.sleep(2); shot(name)
bc("pen")
stroke(250, 1050, 600, 1150); stroke(300, 1200, 650, 1180); stroke(250, 1290, 500, 1330); time.sleep(1); shot("r0")
def drag(a, b, ms=900): sh(f"input swipe {a[0]} {a[1]} {b[0]} {b[1]} {ms}")
bc("sel")
# a loop around the strokes needs a real path: tap one, then drag its bottom-right corner, then move and turn it
sh("input tap 425 1100"); time.sleep(1); shot("r1_selected")
def box():
    """the purple selection frame on the screen: left, top, right, bottom"""
    import struct
    d = adb("exec-out", "screencap", out=True); w, h = struct.unpack("<II", d[:8]); off = len(d) - w * h * 4; X = []; Y = []
    for y in range(300, h - 120, 4):
        for x in range(0, w, 4):
            k = off + (y * w + x) * 4; r, g, b = d[k], d[k + 1], d[k + 2]
            if 150 < r < 185 and 125 < g < 156 and b > 215: X.append(x); Y.append(y)
    return (min(X), min(Y), max(X), max(Y)) if X else None
B = box(); print("BOX", B, flush=True)
p = subprocess.Popen(["adb", "shell", f"input swipe {B[2] - 14} {B[3] - 14} {B[2] + 200} {B[3] + 260} 2500"]); time.sleep(1.2); shot("r2_during_resize"); p.wait(); time.sleep(.8); shot("r3_resized")
B = box(); print("BOX", B, flush=True); cx, cy = (B[0] + B[2]) // 2 + 60, (B[1] + B[3]) // 2 + 40
p = subprocess.Popen(["adb", "shell", f"input swipe {cx} {cy} {cx - 90} {cy + 90} 2500"]); time.sleep(1.2); shot("r4_during_move"); p.wait(); time.sleep(.8); shot("r5_moved"); print("BOX", box(), flush=True)
tap("Undo", wait=.8); shot("r6_undo_move"); tap("Undo", wait=.8); shot("r7_undo_resize"); tap("Redo", wait=.8); shot("r8_redo")
time.sleep(1.5); sh("am force-stop app.seventeen"); time.sleep(1); again("r9_after_kill")
print("done", flush=True)
