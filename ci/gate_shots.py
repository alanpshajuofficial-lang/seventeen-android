import subprocess, time, os, sys
OUT = sys.argv[1] if len(sys.argv) > 1 else "/tmp/shots"
os.makedirs(OUT, exist_ok=True)
N = [0]
def sh(c): return subprocess.run(["adb", "shell", c], capture_output=True, text=True).stdout
def shot(name):
    time.sleep(1.2); N[0] += 1
    d = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout
    open(f"{OUT}/{N[0]:02d}_{name}.png", "wb").write(d); print("shot", name, len(d), flush=True)
sh("settings put global hide_error_dialogs 1"); time.sleep(20)
sh("pm clear app.seventeen"); time.sleep(2)
sh("am start -n app.seventeen/.MainActivity"); time.sleep(20)
shot("gate")
sh("input swipe 540 1800 540 600 400"); time.sleep(1); shot("gate_s1")
sh("input swipe 540 1800 540 600 400"); time.sleep(1); shot("gate_s2")
print("done", flush=True)
