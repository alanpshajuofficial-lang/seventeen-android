"""How fast Inknotes opens: the same phone, one build after the other, turn by turn."""
import re, subprocess, sys, time, statistics as st, os
def sh(*a): return subprocess.run(["adb", *a], capture_output=True, text=True).stdout
R = {a: [] for a in sys.argv[1:]}
sh("shell", "cmd connectivity airplane-mode enable")
for turn in range(3):
    for a in sys.argv[1:]:
        sh("uninstall", "app.inknotes"); print(a, os.path.getsize(a) // 1024, "KB", sh("install", a).strip()); time.sleep(3)
        for i in range(6):
            sh("shell", "am force-stop app.inknotes"); time.sleep(1.5); o = sh("shell", "am start -W -n app.inknotes/app.seventeen.MainActivity"); m = re.search(r"TotalTime: (\d+)", o); time.sleep(1.5)
            if i and m: R[a].append(int(m[1]))
for a, v in R.items(): print(a, "opens in", st.median(v), "ms", v)
