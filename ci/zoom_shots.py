"""Pinch-zoom check: films the Ink page while a real two-finger pinch zooms in, holds, and zooms out.
Frames every 0.2 s are taken from the video afterwards. Results: zoom_light.mp4, zoom_heavy.mp4 (+ screens)."""
import os, sys, time, subprocess
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "review_shots.py")).read()
exec(src[:src.index("# ---------- sign in")])  # the shared helpers (sh, shot, tap, seek, nodes, ...)

NAME = "ZoomTester" + str(int(time.time()) % 100000)
sh("am start -n app.seventeen/.MainActivity --es shot_name %s --es shot_pass ShotPass123 --ez shot_create true" % NAME)
time.sleep(22)
tap("Profile and settings", wait=2.5)
seek("More Productivity Apps"); tap("Open", wait=3)
shot("ink_library")
sh("am broadcast -a app.seventeen.SHOTNB"); time.sleep(5)
shot("ink_note")

def strokes(n):
    for i in range(n):
        y = int(H * (0.25 + 0.5 * (i % 12) / 12))
        x0 = int(W * (0.12 + 0.03 * (i % 5))); x1 = int(W * (0.88 - 0.03 * (i % 4)))
        sh(f"input swipe {x0} {y} {x1} {y + (40 if i % 2 else -40)} 260")
    time.sleep(1.5)

def film(name, secs=7, panel="zoom"):
    sh("rm -f /sdcard/z.mp4")
    rec = subprocess.Popen(["adb", "shell", f"screenrecord --time-limit {secs} --bit-rate 8000000 /sdcard/z.mp4"])
    time.sleep(1.0)
    sh("am broadcast -a app.seventeen.SHOT --es panel " + panel)
    rec.wait()
    time.sleep(1.5)
    subprocess.run(["adb", "pull", "/sdcard/z.mp4", f"{OUT}/{name}.mp4"])
    print("filmed", name, os.path.getsize(f"{OUT}/{name}.mp4") if os.path.exists(f"{OUT}/{name}.mp4") else 0, flush=True)

strokes(14); shot("ink_light")
film("zoom_light")
time.sleep(2); film("zoom_light_old", panel="zoomold")
time.sleep(2); shot("after_light")
strokes(60); shot("ink_heavy")
film("zoom_heavy")
time.sleep(2); film("zoom_heavy_old", panel="zoomold")
time.sleep(2); film("zoom_heavy_fallback", panel="zoomfb")
time.sleep(2); shot("after_heavy")
subprocess.run(f"adb logcat -d | grep -iE 'seventeen|AndroidRuntime' | tail -300 > {OUT}/log.txt", shell=True)
print("done", flush=True)
