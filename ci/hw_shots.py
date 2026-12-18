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
tap("New", exact=True, last=True, wait=1.2); shot("new_menu")
tap("New folder", wait=1.2); shot("new_folder")
sh("input text ACCA"); time.sleep(0.8); tap("Create", wait=2); shot("lib_folder")
tap("New", exact=True, last=True, wait=1.2); tapc("New note", 540, 1288); shot("kind")
tapc("Notebook", 310, 1210, exact=False); shot("new_nb")
sh("input keyevent 4"); time.sleep(1)
for _k in range(4):
    sh("am broadcast -a app.seventeen.SHOTNB"); time.sleep(6); shot("editor0")
    if find("Back to library"): break
    ensure()
def stroke(pts):
    for a,b in zip(pts, pts[1:]): pass
    x0,y0=pts[0]; cmd=f"input swipe {x0} {y0} {pts[-1][0]} {pts[-1][1]} 500"; sh(cmd)
stroke([(200,900),(800,1100)]); stroke([(200,1200),(900,1250)]); time.sleep(1); shot("editor_strokes")
def bc(tool=None, panel=None):
    c = "am broadcast -a app.seventeen.SHOT"
    if tool: c += f" --es tool {tool}"
    if panel: c += f" --es panel {panel}"
    sh(c); time.sleep(1.3)
def closeDlg():
    if not find("Back to library"): sh("input keyevent 4"); time.sleep(0.8)



def bc2(panel, q=None):
    c = "am broadcast -a app.seventeen.SHOT --es panel " + panel
    if q: c += " --es q " + q
    sh(c); time.sleep(1.5)
def hwlog():
    return sh("logcat -d -s HWTEST:I")
bc2("hwon")
for k in range(60):
    if "ensure=" in hwlog(): break
    time.sleep(3)
print("ENSURE", hwlog(), flush=True)
FD = "/sdcard/Android/data/app.seventeen/files/"
adb("push", "ci/hwtest.json", FD + "hwtest.json")
adb("push", "ci/hwbatch.json", FD + "hwbatch.json")
bc2("hwload"); time.sleep(2); shot("hw_page")
bc2("hwindex")
for k in range(40):
    if "index changed" in hwlog(): break
    time.sleep(2)
bc2("hwsearch", "depreciation,deprecation,assets,revenue,IFRS,cash_flow,statement,accounting,Alan,liquidity,capitol,working_capital,banana")
time.sleep(2)
bc2("hwfind", "deprec"); time.sleep(2); shot("hw_find")
sh("input keyevent 4"); time.sleep(1)
bc2("w2tload")
for k in range(20):
    if "w2t=" in hwlog(): break
    time.sleep(1)
time.sleep(1.5); shot("hw_w2t")
print("LOG", hwlog(), flush=True)
bc2("hwbatch")
t0 = time.time()
while time.time() - t0 < 900:
    l = hwlog()
    if "batch all done" in l or "batch failed" in l: break
    time.sleep(8)
adb("pull", FD + "hwout.json", OUT + "/hwout.json")
print("BATCH", [x for x in hwlog().splitlines() if "batch" in x][-10:], flush=True)
sh("am broadcast -a app.seventeen.SHOT --es panel none"); time.sleep(1.5)
tap("Back to library", wait=3)
for k in range(5):
    if find("Search notes", exact=False): break
    time.sleep(2)
n = find("Search notes", exact=False)
if n: tap_xy(n[1], n[2]); time.sleep(1); sh("input text liquidity"); time.sleep(4); shot("lib_search")
print("NODES", [x[0] for x in nodes() if x[0]][:40], flush=True)
sh("input keyevent 4"); time.sleep(1)
tap("settings", wait=2)
for k in range(8):
    if find("Read my handwriting", exact=False) or find("Back to library"): break
    sh("input swipe 540 1700 540 900 300"); time.sleep(0.8)
shot("settings_hw")
print("done", flush=True)
