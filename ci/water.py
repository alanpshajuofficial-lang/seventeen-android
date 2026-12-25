"""Draws the water in the notification: one animated picture per goal colour (res/drawable/water_*.xml), and the same thing as a web page to look at.
A notification may not run code, but it may show a "busy" bar whose picture the phone animates by itself, so the water moves smoothly and costs the app nothing."""
import math, os, sys
W, H = 420, 34
COL = {"blue": ("#6EA8FF", "#2F66D8", "#BFE0FF"), "violet": ("#B196FF", "#6A46D6", "#E4D8FF"), "orange": ("#FF8F4F", "#C9481A", "#FFD9BF"), "green": ("#7CE0A0", "#1F9C68", "#D6FFE6"), "plain": ("#9DB4FF", "#4A63C8", "#DDE5FF")}
def wave(period, terms, y, amp, crest=False):
    """an uneven surface that repeats every [period]: a few waves of different length on top of each other"""
    f = lambda x: y + amp * sum(a * math.sin(2 * math.pi * k * x / period + p) for k, a, p in terms)
    step = 7; n = int((W + 2 * period) / step) + 1; pts = [(-period + i * step, f(-period + i * step)) for i in range(n)]
    d = f"M{pts[0][0]:.0f},{pts[0][1]:.2f}"
    for i in range(1, n):
        (x0, y0), (x1, y1) = pts[i - 1], pts[i]; s0 = (f(x0 + .1) - f(x0 - .1)) / .2; s1 = (f(x1 + .1) - f(x1 - .1)) / .2
        d += f"C{x0 + step / 3:.1f},{y0 + s0 * step / 3:.2f} {x1 - step / 3:.1f},{y1 - s1 * step / 3:.2f} {x1:.0f},{y1:.2f}"
    return d if crest else d + f"V{H + 6}H{-period}z"
def edge(a, b, c, e):
    """the front of the water: a lump that leans and swells"""
    return f"M-10,-6L{W - 46 + a:.1f},-6C{W - 24 + b:.1f},{1 + e:.1f} {W - 5 + c:.1f},{H * .22:.1f} {W - 4 + c:.1f},{H * .6 + e:.1f}C{W - 3.5 + c:.1f},{H * .86 + e:.1f} {W - 8 + a:.1f},{H + 2} {W - 15 + b:.1f},{H + 6}L-10,{H + 6}z"
LAY = [ # name, period, waves, height, size, seconds, direction, strength
    ("back", 180, [(1, 1, .4), (3, .45, 1.9), (4, .3, 4)], 9.5, 2.9, 5.3, 1, .34),
    ("mid", 260, [(2, .9, 2.2), (3, .5, .3), (5, .28, 5.1)], 11.5, 2.7, 6.1, -1, .55),
    ("front", 210, [(1, .8, 3.3), (2, .55, 1.1), (5, .3, 2.5)], 14, 2.5, 3.9, 1, 1)]
EDGE = [None, edge(-9, -6, 3, 4), edge(8, 7, -4, -3)]
BUB = [(388, 1.5, 2.9), (352, 1.0, 3.7), (301, 1.8, 4.6), (262, 1.1, 3.1), (214, 1.5, 5.3), (171, .9, 4.1), (118, 1.6, 3.4), (66, 1.1, 4.9), (24, 1.4, 3.9)]
circ = lambda x, y, r: f"M{x - r},{y}a{r},{r} 0,1 0,{2 * r} 0a{r},{r} 0,1 0,{-2 * r} 0"
def avd(k):
    m, dk, lt = COL[k]; a = lambda c, o: f"#{int(o * 255):02X}{c[1:]}"; v = []; t = []
    def anim(name, *sets): t.append(f'<target android:name="{name}"><aapt:attr name="android:animation"><set>' + "".join(sets) + "</set></aapt:attr></target>")
    def oa(prop, x, y, ms, mode="restart", ip="linear", ty="floatType"): return f'<objectAnimator android:propertyName="{prop}" android:duration="{ms}" android:valueFrom="{x}" android:valueTo="{y}" android:valueType="{ty}" android:repeatCount="infinite" android:repeatMode="{mode}" android:interpolator="@android:anim/{ip}_interpolator"/>'
    for n, p, w, y, am, s, dr, op in LAY:
        g = f'<aapt:attr name="android:fillColor"><gradient android:type="linear" android:startX="0" android:startY="6" android:endX="0" android:endY="{H}"><item android:offset="0" android:color="{a(lt if n == "front" else m, op)}"/><item android:offset="0.3" android:color="{a(m, op)}"/><item android:offset="1" android:color="{a(dk, op)}"/></gradient></aapt:attr>'
        v.append(f'<group android:name="{n}b"><group android:name="{n}"><path android:pathData="{wave(p, w, y, am)}">{g}</path></group></group>')
        anim(n, oa("translateX", 0 if dr > 0 else p, p if dr > 0 else 0, int(s * 1000))); anim(n + "b", oa("translateY", -1.5, 1.7, int(s * 437 + 900), "reverse", "accelerate_decelerate"))
    n, p, w, y, am, s, dr, op = LAY[2]
    v.append(f'<group android:name="crestb"><group android:name="crest"><path android:pathData="{wave(p, w, y, am, True)}" android:strokeColor="#8CFFFFFF" android:strokeWidth="1"/></group></group>'); anim("crest", oa("translateX", 0, p, int(s * 1000))); anim("crestb", oa("translateY", -1.5, 1.7, int(s * 437 + 900), "reverse", "accelerate_decelerate"))
    for i, (x, r, s) in enumerate(BUB):
        v.append(f'<group android:name="u{i}"><path android:name="b{i}" android:fillColor="#FFFFFFFF" android:fillAlpha="0" android:pathData="{circ(x, H + 1, r)}"/></group>'); ms = int(s * 1000)
        anim(f"u{i}", oa("translateY", 0, -(H - 15), ms), oa("translateX", -1.4, 1.6, int(ms * .37), "reverse", "accelerate_decelerate")); anim(f"b{i}", oa("fillAlpha", .62, 0, ms))
    v = f'<group android:name="lean"><clip-path android:name="edge" android:pathData="{EDGE[1]}"/>' + "".join(v) + "</group>"
    anim("edge", oa("pathData", EDGE[1], EDGE[2], 1730, "reverse", "accelerate_decelerate", "pathType")); anim("lean", oa("translateX", -2.4, 0, 2570, "reverse", "accelerate_decelerate"))
    return f'<animated-vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"><aapt:attr name="android:drawable"><vector android:width="{W}dp" android:height="{H}dp" android:viewportWidth="{W}" android:viewportHeight="{H}">{v}</vector></aapt:attr>' + "".join(t) + "</animated-vector>\n"
def svg(k, f):
    m, dk, lt = COL[k]; o = f'<svg width="311" height="{H}" viewBox="0 0 311 {H}" style="border-radius:17px;background:#12151d;display:block"><defs>'; b = ""
    mv = lambda x, y, s, body, spl=False, ax="x": f'<g><animateTransform attributeName="transform" type="translate" dur="{s}s" repeatCount="indefinite" ' + (f'values="{x};{y};{x}" calcMode="spline" keyTimes="0;.5;1" keySplines=".45 0 .55 1;.45 0 .55 1"' if spl else f'from="{x}" to="{y}"') + f'/>{body}</g>'
    for n, p, w, y, am, s, dr, op in LAY:
        o += f'<linearGradient id="{k}{n}" gradientUnits="userSpaceOnUse" x1="0" x2="0" y1="6" y2="{H}"><stop offset="0" stop-color="{lt if n == "front" else m}" stop-opacity="{op}"/><stop offset=".3" stop-color="{m}" stop-opacity="{op}"/><stop offset="1" stop-color="{dk}" stop-opacity="{op}"/></linearGradient>'
        body = f'<path d="{wave(p, w, y, am)}" fill="url(#{k}{n})"/>' + (f'<path d="{wave(p, w, y, am, True)}" fill="none" stroke="#fff" stroke-opacity=".55"/>' if n == "front" else "")
        b += mv("0 -1.5", "0 1.7", (s * .437 + .9) * 2, mv("0 0" if dr > 0 else f"{p} 0", f"{p} 0" if dr > 0 else "0 0", s, body), True)
    for x, r, s in BUB: b += mv("0 0", f"0 {-(H - 15)}", s, f'<circle cx="{x}" cy="{H + 1}" r="{r}" fill="#fff"><animate attributeName="opacity" from=".62" to="0" dur="{s}s" repeatCount="indefinite"/></circle>')
    o += f'<clipPath id="{k}c"><path d="{EDGE[1]}"><animate attributeName="d" values="{EDGE[1]};{EDGE[2]};{EDGE[1]}" dur="3.46s" repeatCount="indefinite"/></path></clipPath></defs>'
    return o + f'<g transform="translate({311 * f - W} 0)"><g clip-path="url(#{k}c)">{b}</g></g></svg>'
if __name__ == "__main__":
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../app/src/main/res/drawable")
    for k in COL: open(f"{out}/water_{k}.xml", "w").write(avd(k))
    if len(sys.argv) > 1: open(sys.argv[1], "w").write('<body style="background:#08090c;margin:20px">' + "".join(f'<div style="margin:0 0 16px">{svg(k, f)}</div>' for k, f in zip(COL, (.62, .35, .8, .1, 1))))
