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
ok = tap("PROFILE") or tap("ShotTester", exact=False)
print("profile tap", ok, flush=True); time.sleep(2); shot("profile")
tap("More Productivity Apps", exact=False, wait=1.5); shot("apps")
tap("Open", exact=True, wait=3)
for _ in range(3):
    if find("My Notes"): break
    ensure(); tap("PROFILE") or tap("ShotTester", exact=False); tap("More Productivity Apps", exact=False, wait=1.5); tap("Open", exact=True, wait=3)
shot("lib_empty")
tap("New", exact=True, last=True, wait=1.2); shot("new_menu")
tap("New folder", wait=1.2); shot("new_folder")
sh("input text ACCA"); time.sleep(0.8); tap("Create", wait=2); shot("lib_folder")
tap("New", exact=True, last=True, wait=1.2); tapc("New note", 540, 1288); shot("kind")
tapc("Notebook", 310, 1210, exact=False); shot("new_nb")
shot("new_nb_filled")
tap("Create", last=True, wait=4); shot("editor0")
def stroke(pts):
    for a,b in zip(pts, pts[1:]): pass
    x0,y0=pts[0]; cmd=f"input swipe {x0} {y0} {pts[-1][0]} {pts[-1][1]} 500"; sh(cmd)
stroke([(200,900),(800,1100)]); stroke([(200,1200),(900,1250)]); time.sleep(1); shot("editor_strokes")
tap("Eraser", wait=0.6); tap("Pen", wait=1.2); shot("opt_pen")
tap("Pen type", exact=False, wait=1.0); shot("fly_type")
tap("Brush", exact=False, wait=0.8)
tap("Size ", exact=False, wait=0.6); tap("Size ", exact=False, wait=0.6); tap("Size ", exact=False, wait=1.0); shot("fly_size")
tap_xy(540,1500); time.sleep(1.0); tap_xy(816,198); time.sleep(1.2); shot("opt_shapes")
tap_xy(615,198); time.sleep(1.2); shot("opt_eraser")
tap("Scribble sensitivity", wait=1.0); shot("fly_scribble")
tap_xy(540,1500); time.sleep(1.0); tap_xy(513,198); time.sleep(1.2)
def closeDlg():
    if not find("Back to library"): sh("input keyevent 4"); time.sleep(0.8)
def toolbar_left():
    sh("input swipe 250 198 800 198 250"); sh("input swipe 250 198 800 198 250"); time.sleep(0.5)
def toolbar_right():
    sh("input swipe 800 198 250 198 250"); time.sleep(0.5)
toolbar_right(); tap("More tools", wait=1.2); shot("more_tools")
closeDlg()
toolbar_right(); toolbar_right(); tap("Study tools", wait=1.2); shot("lens")
tap("Add curtain", exact=False, wait=1.2); shot("curtain")
tap("Remove sheet", exact=False, wait=1.0); tap("Study tools", wait=0.8)
tap("Numbered views", wait=1.0); shot("views0"); tap("Add view", wait=1.0); tap("Add view", wait=1.0); shot("views2"); tap("Numbered views", wait=0.8); toolbar_left()
tap("Colour #ffffff", wait=1.2); shot("colours")
closeDlg()
tap("All pages", wait=1.2); shot("all_pages"); closeDlg()
tap("Select", wait=1); sh("input tap 500 1000"); time.sleep(1); shot("selected")
tap("Back to library", wait=3); shot("lib_with_note")
tap("settings", wait=1.5); shot("ink_settings"); sh("input swipe 540 1500 540 500 300"); sh("input swipe 540 1500 540 500 300"); time.sleep(0.6); shot("ink_settings2"); tap("Done", wait=1)
tap("bin", wait=1.5); shot("ink_bin"); tap("Close", wait=1)
tap("storage", wait=1.5); shot("ink_storage"); tap("Done", wait=1)
print("done", flush=True)
