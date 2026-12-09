import subprocess, time, re, os, sys, random, xml.etree.ElementTree as ET
OUT = sys.argv[1] if len(sys.argv) > 1 else "/tmp/shots"
os.makedirs(OUT, exist_ok=True)
N = [0]
NAME = ""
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
    global NAME
    nm = NAME = "ShotTester" + "".join(random.choice("abcdefghjkmnpqrstuvwxyz") for _ in range(6))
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

import json, hashlib, urllib.request, urllib.error
KEY = "AIzaSyCACn9H7cAb6FBIz-_bYvd6chcqjOROT7I"
PROJ = "seventeen-progress"
def http(url, body=None, method=None, tok=None):
    req = urllib.request.Request(url, data=(json.dumps(body).encode() if body is not None else None), method=method or ("POST" if body is not None else "GET"))
    req.add_header("Content-Type", "application/json")
    if tok: req.add_header("Authorization", "Bearer " + tok)
    try:
        with urllib.request.urlopen(req, timeout=30) as r: return json.loads(r.read() or b"{}")
    except urllib.error.HTTPError as e:
        print("HTTP", e.code, e.read()[:300], flush=True); return None
norm = " ".join(NAME.strip().lower().split())
slug = "a" + hashlib.sha256(("seventeen:" + norm).encode()).hexdigest()[:32]
auth = http("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=" + KEY, {"email": slug + "@seventeen.app", "password": "ShotPass123", "returnSecureToken": True})
uid, tok = auth["localId"], auth["idToken"]
print("uid", uid, flush=True)
base = f"https://firestore.googleapis.com/v1/projects/{PROJ}/databases/(default)/documents/users/{uid}/"
def pages():
    r = http(base + "ink_pages?pageSize=50", tok=tok) or {}
    out = []
    for d in r.get("documents", []):
        f = d["fields"]; out.append((d["name"].split("/")[-1], json.loads(f["j"]["stringValue"]), f))
    return out
def strokes(pg): return [o for o in pg.get("o", []) if o.get("t") == "s"]
def swipe(x0, y0, x1, y1, ms=350): sh(f"input swipe {x0} {y0} {x1} {y1} {ms}"); time.sleep(0.5)
time.sleep(2)
tap("Pen", wait=0.5)
NSTR = 14
for i in range(NSTR):
    y = 520 + i * 70
    swipe(150, y, 900, y + (40 if i % 2 else -30))
time.sleep(1); shot("own_drawn")
time.sleep(8); shot("own_settled")
pg = pages(); print("pages", [(p[0], len(strokes(p[1]))) for p in pg], flush=True)
total = sum(len(strokes(p[1])) for p in pg)
print("SYNC_RESULT own strokes drawn", NSTR, "reached cloud", total, flush=True)
# another device draws one long red stroke and edits the page
if pg:
    pid, pj, fields = pg[0]
    pts = []
    for k in range(60): pts += [round(200 + k * 10.0, 1), round(1700 + (k % 7) * 6.0, 1)]
    pj.setdefault("o", []).append({"t": "s", "id": "remote1", "c": "#ff3b30", "w": 8, "a": 1, "p": pts, "q": int(time.time() * 1000)})
    pj["ts"] = int(time.time() * 1000) + 5
    body = {"fields": {"j": {"stringValue": json.dumps(pj, separators=(",", ":"))}, "ts": {"integerValue": str(pj["ts"])}, "by": {"stringValue": "othrdevice"}}}
    r = http(base + "ink_pages/" + pid + "?updateMask.fieldPaths=j&updateMask.fieldPaths=ts&updateMask.fieldPaths=by", body, method="PATCH", tok=tok)
    print("remote write", bool(r), flush=True)
    time.sleep(5); shot("after_remote")
    # now draw two more on the device
    swipe(150, 1500, 900, 1560); swipe(150, 1560, 900, 1500); time.sleep(8); shot("after_more")
    pg = pages(); total = sum(len(strokes(p[1])) for p in pg)
    ids = [o.get("id") for p in pg for o in strokes(p[1])]
    print("SYNC_RESULT final in cloud", total, "has remote", "remote1" in ids, "expected", NSTR + 3, flush=True)
print("done", flush=True)
