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
tap("New note", wait=1.2); shot("kind")
tapc("Notebook", 300, 1000, exact=False); shot("new_nb")
tap_xy(650, 515); time.sleep(0.5); sh("input text BlankTest"); time.sleep(0.8)
sh("input keyevent 4"); time.sleep(1)
if not tap("Create", wait=5): tap_xy(880, 1900); time.sleep(5)
shot("nb_open")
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



import re
def chip():
    n = find("Sync mode", exact=False)
    if not n:
        # the chip sits in the sliding toolbar: slide it left to bring it on screen
        for _ in range(3):
            sh("input swipe 900 105 200 105 300"); time.sleep(0.8)
            n = find("Sync mode", exact=False)
            if n: break
    return n
def mode(want):
    n = chip()
    if not n: print("NO CHIP", flush=True); return
    tap_xy(n[1], n[2]); time.sleep(1.2); shot("mode_menu_"+want)
    tap("Online" if want=="on" else "Offline + Sync", exact=False, last=True, wait=6)
bc("pen"); shot("b_start")
print("chip:", chip() and chip()[0], flush=True)
stroke([(250,1500),(800,1600)]); time.sleep(1)
# 1) start live straight from an Offline note
bc("pen", "livestart"); time.sleep(2); shot("b_livestart")
shot("b_livestart2"); tap("Start", exact=True, last=True, wait=14); shot("b_after_live"); tap("Close", exact=True, wait=1.5)
print("chip after live:", chip() and chip()[0], flush=True)
stroke([(250,1700),(800,1750)]); time.sleep(2); shot("b_draw_live")
# 2) offline / online switching while live
mode("off"); shot("b_off"); stroke([(250,1300),(700,1350)]); time.sleep(1); shot("b_off_draw")
mode("on"); time.sleep(4); shot("b_on"); stroke([(300,1250),(700,1200)]); time.sleep(1); shot("b_on_draw")
mode("off"); time.sleep(2); mode("on"); time.sleep(5); shot("b_on2")
# 3) leave and reopen
sh("input keyevent 4"); time.sleep(3); shot("b_lib")
n = find("BlankTest", exact=False)
if n: tap_xy(n[1], n[2]); time.sleep(6)
shot("b_reopen"); stroke([(250,1100),(800,1150)]); time.sleep(1); shot("b_reopen_draw")
# 4) app restart and reopen
sh("am force-stop app.seventeen"); time.sleep(2); sh("am start -n app.seventeen/.MainActivity"); time.sleep(15); shot("b_restart")
stroke([(250,900),(800,950)]); time.sleep(1); shot("b_restart_draw")
print("done", flush=True)
