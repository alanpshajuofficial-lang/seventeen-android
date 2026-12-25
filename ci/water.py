"""Draws everything that moves in the notification: the water on the line (res/drawable/water_*.xml), the light behind the card (glow_*.xml), a tiny layout for each and the list of them (WaterRes.kt).
`python3 ci/water.py out.html` also writes the whole card as a web page, from the same drawing, to look at.
The line is a horizon at night: water rises out of it, mirrors faintly below it and settles at both ends; the dot is a small moon that sends out rings while the clock runs.
A notification may not run code, but it may show a "busy" bar whose picture the phone animates by itself, so it moves smoothly and costs the app nothing.
There are several lengths, because the water must end softly at the left too: the app takes the longest one that fits in the part that is done, so the water also grows with the time."""
import math, os, sys
H, C, DOT = 40, 26, 16 # height; where the line is; the dot's middle, from the right end
LEN = (32, 60, 90, 130, 185, 250, 330)
COL = {"blue": ("#6EA8FF", "#2F66D8", "#CFE6FF"), "violet": ("#B196FF", "#6A46D6", "#EADFFF"), "orange": ("#FF8F4F", "#C9481A", "#FFE0C8"), "green": ("#7CE0A0", "#1F9C68", "#DDFFE9"), "plain": ("#9DB4FF", "#4A63C8", "#E2E9FF")}
sm = lambda v: math.log(1 + math.exp(3 * v)) / 3
mix = lambda x, p, t: sum(a * math.sin(2 * math.pi * k * x / p + f) for k, a, f in t)
def curve(pts, first="M"):
    d = f"{first}{pts[0][0]:.0f},{pts[0][1]:.1f}"
    for i in range(1, len(pts)):
        a, b = pts[i - 1], pts[i]; s = lambda j: (pts[min(j + 1, len(pts) - 1)][1] - pts[max(j - 1, 0)][1]) / 2; t = (b[0] - a[0]) / 3
        d += f"C{a[0] + t:.1f},{a[1] + s(i - 1) / 3:.1f} {b[0] - t:.1f},{b[1] - s(i) / 3:.1f} {b[0]:.0f},{b[1]:.1f}"
    return d
circ = lambda x, y, r: f"M{x - r:.1f},{y}a{r},{r} 0,1 0,{2 * r} 0a{r},{r} 0,1 0,{-2 * r} 0"
# a wave: length, seconds, direction, breathing seconds, height, the shape and what it slowly turns into, how strong, mirrored?, with a bright edge?
WAVE = [(176, 9.7, -1, 4.3, 15, [(1, .8, .4), (2, .45, 2.2)], [(1, .5, 2.6), (2, .7, .5)], "deep", .8, 0, 0),
        (208, 7.1, 1, 3.7, 12.5, [(1, .9, 3.4), (2, .5, .8), (3, .2, 1)], [(1, .7, 4.6), (2, .6, 2.2), (3, .3, 3)], "mid", .7, 1, 1),
        (134, 5.3, -1, 2.9, 7.5, [(1, .8, 1.7), (2, .5, 4)], [(1, .6, 3.1), (2, .7, .9)], "main", .95, 0, 0)]
def tops(W, p, a, t):
    n = max(8, int((W + 2 * p) / min(13, p / 9))); return [(-p + i * (W + 2 * p) / n, C - .6 - a * sm(mix(-p + i * (W + 2 * p) / n, p, t))) for i in range(n + 1)]
def body(W, p, a, t): q = tops(W, p, a, t); return curve(q) + f"L{q[-1][0]:.0f},{C + 1.5}L{q[0][0]:.0f},{C + 1.5}z"
def crest(W, p, a, t): q = tops(W, p, a, t); return curve([(x, y - .1) for x, y in q]) + curve([(x, y + .95) for x, y in reversed(q)], "L") + "z"
def edge(W, a, b):
    """the water settles into the line at both ends; short water stays low"""
    r = W - DOT; t = min(120, r * .5); h = min(C + 4, 9 + r * .16); k = a * min(1, W / 200); m = b * min(1, W / 200)
    return f"M0,{C - .4}C{t * .3 + m:.1f},{C - 1:.1f} {t * .45 + k:.1f},{C - h:.1f} {t + m:.1f},{C - h:.1f}L{r - t + k:.1f},{C - h:.1f}C{r - t * .45 + m:.1f},{C - h:.1f} {r - t * .3 + k:.1f},{C - 1:.1f} {r},{C - .4}L{r},{C + 1.5}C{r - t * .4:.1f},{C + 2:.1f} {r - t * .5:.1f},{C + h * .5:.1f} {r - t:.1f},{C + h * .5:.1f}L{t:.1f},{C + h * .5:.1f}C{t * .5:.1f},{C + h * .5:.1f} {t * .4:.1f},{C + 2:.1f} 0,{C + 1.5}z"
# drops: from the right end, size, how high, seconds up, drift
DROP = [(44, 1.0, -13, 1.31, 6), (71, 1.4, -19, 1.67, -8), (103, .9, -15, 1.43, 7), (139, 1.5, -21, 1.79, 9), (176, 1.0, -17, 1.51, -7), (214, 1.3, -20, 1.73, 8), (251, .9, -14, 1.37, -6), (290, 1.4, -19, 1.61, 7)]
# ---- one drawing, written twice (for the phone and for a web page). A part: ("g", children, moves, pivotX, pivotY, clip) or ("p", path, paint, moves). A move: (what, from, to, ms, "loop"|"sway"|"jump")
def scene(k, W):
    m, dk, lt = COL[k]; out = []; w = []
    for p, s, dr, br, a, t0, t1, tone, op, mirror, bright in WAVE:
        if W < 40: break
        z = min(1, .3 + W / 280); p = round(p * z); s *= .55 + .45 * z; a *= min(1.08, .5 + W / 300); A = body(W, p, a, t0), body(W, p, a, t1); B = crest(W, p, a, t0), crest(W, p, a, t1); mo = lambda q: [("pathData", *q, s * 590, "sway")]
        top, low = {"deep": (m, dk), "mid": (lt, m), "main": (m, m)}[tone]; run = [("translateX", 0 if dr > 0 else p, p if dr > 0 else 0, s * 1000, "loop")]; grow = [("scaleY", .72, 1.3, br * 1000, "sway")]
        kids = [("p", A[0], ("v", C - 17, C + 1.5, (top, op * (.8 if tone == "mid" else 1)), (low, op * .75)), mo(A))] + ([("p", B[0], ("c", lt, .9), mo(B))] if bright else [])
        w.append(("g", [("g", kids, run, 0, 0, None)], grow, 0, C, None))
        if mirror: w.append(("g", [("g", [("p", A[0], ("v", C - 20, C + 1.5, (m, 0), (m, .34)), mo(A))], run, 0, 0, None)], [("scaleY", -.4, -.62, br * 1000, "sway")], 0, C + 1.2, None))
    if w: out.append(("g", w, [], 0, 0, (edge(W, -8, 5), edge(W, 9, -7), 2300)))
    for i, (x, r, h, s, dx) in enumerate(DROP):
        if x < W - 14 and W >= 60: out.append(("g", [("g", [("p", circ(W - x, C, r), ("c", lt if i % 2 else m, .95), [])], [("translateY", 0, h, s * 1000, "jump")], 0, 0, None)], [("translateX", -dx, dx, s * 2310, "loop2")], 0, 0, None))
    X = W - DOT # the moon: a soft light around it, and a ring that runs outward and fades
    out.append(("g", [("p", circ(X, C, 10), ("r", X, C, 10, (m, .62), (m, 0)), [])], [("scaleX", .8, 1.25, 1900, "sway"), ("scaleY", .8, 1.25, 1900, "sway")], X, C, None))
    out.append(("g", [("p", circ(X, C, 6), ("s", lt, .75, .9), [("strokeAlpha", .75, 0, 2600, "loop")])], [("scaleX", .8, 2.1, 2600, "loop"), ("scaleY", .8, 2.1, 2600, "loop")], X, C, None))
    return out
GW, GH = 340, 215
def light(k):
    m, dk, lt = COL[k]; o = [] # two lights that drift apart and back together, always the same on the left and on the right
    for s in (-1, 1): o.append(("g", [("p", circ(GW / 2 + s * 34, 104, 92), ("r", GW / 2 + s * 34, 104, 92, (m, .25), (m, 0)), [])], [("translateX", s * -14, s * 26, 6100, "sway"), ("scaleX", 1.08, 1.2, 6100, "sway"), ("scaleY", .92, 1.08, 4700, "sway")], GW / 2 + s * 34, 104, None))
    return o
argb = lambda c, o: f"#{int(round(o * 255)):02X}{c[1:]}"
def avd(S, w, h):
    n = [0]; t = []
    def move(name, l):
        if l: t.append(f'<target android:name="{name}"><aapt:attr name="android:animation"><set>' + "".join(f'<objectAnimator android:propertyName="{p}" android:duration="{int(ms)}" android:valueFrom="{a}" android:valueTo="{b}" android:valueType="{"pathType" if p == "pathData" else "floatType"}" android:repeatCount="infinite" android:repeatMode="{"restart" if how == "loop" else "reverse"}" android:interpolator="@android:anim/{dict(loop="linear", loop2="linear", sway="accelerate_decelerate", jump="decelerate")[how]}_interpolator"/>' for p, a, b, ms, how in l) + "</set></aapt:attr></target>")
    def fill(q):
        if q[0] == "c": return f' android:fillColor="{argb(q[1], q[2])}"', ""
        if q[0] == "s": return f' android:strokeColor="{q[1]}" android:strokeAlpha="{q[2]}" android:strokeWidth="{q[3]}"', ""
        g = f'<gradient android:type="linear" android:startX="0" android:endX="0" android:startY="{q[1]}" android:endY="{q[2]}"' if q[0] == "v" else f'<gradient android:type="radial" android:centerX="{q[1]}" android:centerY="{q[2]}" android:gradientRadius="{q[3]}"'
        return "", f'<aapt:attr name="android:fillColor">{g} android:startColor="{argb(*q[-2])}" android:endColor="{argb(*q[-1])}"/></aapt:attr>'
    def put(x):
        n[0] += 1; me = f"n{n[0]}"
        if x[0] == "p": f, g = fill(x[2]); move(me, x[3]); nm = f' android:name="{me}"' if x[3] else ""; return f'<path{nm} android:pathData="{x[1]}"{f}' + (f">{g}</path>" if g else "/>")
        move(me, x[2]); c = ""
        if x[5]: c = f'<clip-path android:name="{me}c" android:pathData="{x[5][0]}"/>'; move(me + "c", [("pathData", x[5][0], x[5][1], x[5][2], "sway")])
        return f'<group android:name="{me}" android:pivotX="{x[3]}" android:pivotY="{x[4]}">{c}{"".join(map(put, x[1]))}</group>'
    v = "".join(map(put, S)); return f'<animated-vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"><aapt:attr name="android:drawable"><vector android:width="{w}dp" android:height="{h}dp" android:viewportWidth="{w}" android:viewportHeight="{h}">{v}</vector></aapt:attr>{"".join(t)}</animated-vector>\n'
_id = [0]
def svg(S, w, h, style=""):
    defs = []; E = ".42 0 .58 1"
    def times(how, a, b, ms):
        if how == "loop": return f'values="{a};{b}" dur="{ms / 1000:.2f}s" repeatCount="indefinite"'
        q = {"loop2": "0 0 1 1;0 0 1 1", "sway": f"{E};{E}", "jump": "0 .5 .5 1;.5 0 1 .5"}[how]; return f'values="{a};{b};{a}" dur="{ms / 500:.2f}s" repeatCount="indefinite" calcMode="spline" keyTimes="0;.5;1" keySplines="{q}"'
    def fill(q):
        if q[0] == "c": return f'fill="{q[1]}" fill-opacity="{q[2]}"'
        if q[0] == "s": return f'fill="none" stroke="{q[1]}" stroke-opacity="{q[2]}" stroke-width="{q[3]}"'
        _id[0] += 1; i = f"q{_id[0]}"; st = "".join(f'<stop offset="{o}" stop-color="{c}" stop-opacity="{a}"/>' for o, (c, a) in enumerate(q[-2:]))
        defs.append(f'<linearGradient id="{i}" gradientUnits="userSpaceOnUse" x1="0" x2="0" y1="{q[1]}" y2="{q[2]}">{st}</linearGradient>' if q[0] == "v" else f'<radialGradient id="{i}" gradientUnits="userSpaceOnUse" cx="{q[1]}" cy="{q[2]}" r="{q[3]}">{st}</radialGradient>'); return f'fill="url(#{i})"'
    def put(x):
        if x[0] == "p": return f'<path d="{x[1]}" {fill(x[2])}>' + "".join(f'<animate attributeName="{"d" if p == "pathData" else "stroke-opacity"}" {times(how, a, b, ms)}/>' for p, a, b, ms, how in x[3]) + "</path>"
        b = "".join(map(put, x[1])); mv = {p: (a, z, ms, how) for p, a, z, ms, how in x[2]}
        if x[5]: _id[0] += 1; i = f"q{_id[0]}"; defs.append(f'<clipPath id="{i}"><path d="{x[5][0]}"><animate attributeName="d" {times("sway", *x[5][:2], x[5][2])}/></path></clipPath>'); b = f'<g clip-path="url(#{i})">{b}</g>'
        tr = lambda ty, a, z, ms, how, b: f'<g><animateTransform attributeName="transform" type="{ty}" {times(how, a, z, ms)}/>{b}</g>'
        if "scaleX" in mv or "scaleY" in mv:
            b = f'<g transform="translate({-x[3]} {-x[4]})">{b}</g>'
            for p in ("scaleX", "scaleY"):
                if p in mv: a, z, ms, how = mv[p]; b = tr("scale", *(f"{v} 1" if p == "scaleX" else f"1 {v}" for v in (a, z)), ms, how, b)
            b = f'<g transform="translate({x[3]} {x[4]})">{b}</g>'
        for p in ("translateY", "translateX"):
            if p in mv: a, z, ms, how = mv[p]; b = tr("translate", *(f"{v} 0" if p == "translateX" else f"0 {v}" for v in (a, z)), ms, how, b)
        return b
    b = "".join(map(put, S)); return f'<svg width="{w}" height="{h}" viewBox="0 0 {w} {h}" style="{style}"><defs>{"".join(defs)}</defs>{b}</svg>'
def size(room): return max([l for l in LEN if l <= room] or LEN[:1])
def card(k, f, name, sub, clock, a, b, w):
    """the whole card as a web page"""
    m, dk, lt = COL[k]; R = w - 104; d = 10 + (R - 10) * f; n = size(d + 6); ic = {"r": '<path d="M5.3 12.5a6.8 6.8 0 1 0 2.2-5M5.1 4.7v4h4" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round"/>', "p": '<path d="M7.6 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1h-2a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM14.4 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1h-2a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z" fill="#08090c"/>', "n": '<path d="M4.9 6.6v10.8a1 1 0 0 0 1.53.85l8.5-5.4a1 1 0 0 0 0-1.7l-8.5-5.4A1 1 0 0 0 4.9 6.6z" fill="currentColor"/><path d="M18 6v12" stroke="currentColor" stroke-width="2.1" stroke-linecap="round"/>'}
    btn = lambda i, s, big: f'<span style="width:{s}px;height:{s}px;border-radius:50%;display:grid;place-items:center;color:{lt};' + (f'background:linear-gradient({lt},{m} 55%);box-shadow:0 0 16px {m}66' if big else f'background:linear-gradient({m}3d,{m}14);box-shadow:inset 0 0 0 1px {m}59') + f'"><svg width="{s * .46}" height="{s * .46}" viewBox="0 0 24 24">{ic[i]}</svg></span>'
    return f'''<div style="position:relative;width:{w}px;background:#0b0c10;border-radius:28px;margin:0 0 18px;overflow:hidden;font-family:Roboto,Inter,sans-serif">{svg(light(k), GW, GH, f"position:absolute;left:52px;width:{R}px;top:54px;height:172px")}
<div style="position:absolute;left:16px;right:16px;top:16px;height:24px;display:flex;align-items:center;color:#fff;font-size:12px"><i style="width:24px;height:24px;border-radius:50%;background:#fff;display:grid;place-items:center;font:800 14px Syne;color:#08090c">S</i><span style="margin-left:12px;flex:1">Seventeen</span><i style="width:24px;height:24px;border-radius:50%;background:#333"></i></div>
<div style="position:relative;padding:54px 52px 20px"><div style="display:flex;align-items:center"><div style="flex:1"><div style="font:700 18px/24px Syne;color:#f4f5fa">{name}</div><div style="font-size:12.5px;color:#fff9;margin-top:3px">{sub}</div></div><div style="font-size:38px;line-height:42px;font-weight:500;letter-spacing:-.02em;font-variant-numeric:tabular-nums;color:{m}">{clock}</div></div>
<div style="position:relative;height:54px;margin-top:4px"><b style="position:absolute;left:0;right:0;top:{C - 1.5}px;height:3px;border-radius:2px;background:#fff3"></b>{svg(scene(k, n), n, H, f"position:absolute;top:0;left:{d - 5 + DOT - n}px") if n else ""}<b style="position:absolute;left:0;width:{d - 5}px;top:{C - 1.5}px;height:3px;border-radius:2px;background:{m}"></b><b style="position:absolute;left:{d - 10}px;width:10px;height:10px;top:{C - 5}px;border-radius:50%;background:{lt}"></b><span style="position:absolute;left:0;bottom:0;font-size:11px;color:#fff9">{a}</span><span style="position:absolute;right:0;bottom:0;font-size:11px;color:#fff9">{b}</span></div>
<div style="display:flex;gap:22px;justify-content:center;align-items:center;margin-top:8px">{btn("r", 44, 0)}{btn("p", 54, 1)}{btn("n", 44, 0)}</div></div></div>'''
if __name__ == "__main__":
    app = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../app/src/main"); res = app + "/res/"
    import glob
    for f in glob.glob(res + "drawable/water_*") + glob.glob(res + "drawable/glow_*") + glob.glob(res + "layout/water_*") + glob.glob(res + "layout/glow_*"): os.remove(f)
    bar = lambda d, w, h, g: f'<ProgressBar xmlns:android="http://schemas.android.com/apk/res/android" android:layout_width="{w}dp" android:layout_height="{h}dp" android:layout_gravity="{g}" android:importantForAccessibility="no" android:indeterminateDrawable="@drawable/{d}" android:indeterminateOnly="true"/>\n'
    for k in COL:
        open(res + f"drawable/glow_{k}.xml", "w").write(avd(light(k), GW, GH)); open(res + f"layout/glow_{k}.xml", "w").write(bar(f"glow_{k}", GW, GH, "center").replace(f'"{GW}dp"', '"match_parent"').replace(f'"{GH}dp"', '"match_parent"'))
        for w in LEN:
            open(res + f"drawable/water_{k}_{w}.xml", "w").write(avd(scene(k, w), w, H))
            for s, z in (("", 1), ("_s", .5)): open(res + f"layout/water_{k}_{w}{s}.xml", "w").write(bar(f"water_{k}_{w}", f"{w * z:g}", f"{H * z:g}", "end"))
    L = lambda s: ",\n        ".join("intArrayOf(" + ", ".join(f"R.layout.water_{k}_{w}{s}" for w in LEN) + ")" for k in COL)
    open(app + "/java/app/seventeen/WaterRes.kt", "w").write(f'''package app.seventeen

/** Written by ci/water.py: the moving pictures of the notification, by colour ({", ".join(COL)}) and length. */
internal object WaterRes {{
    val LEN = intArrayOf({", ".join(map(str, LEN))})
    val GLOW = intArrayOf({", ".join(f"R.layout.glow_{k}" for k in COL)})
    val BIG = arrayOf({L("")})
    val SMALL = arrayOf({L("_s")})
}}
''')
    if len(sys.argv) > 1:
        font = os.path.abspath(res + "font/syne_700.ttf")
        open(sys.argv[1], "w").write(f'<style>@font-face{{font-family:Syne;src:url("file://{font}")}}body{{background:#24262c;margin:18px;display:grid;grid-template-columns:379px 379px;gap:0 18px}}body>div{{break-inside:avoid}}i{{font-style:normal}}</style>' + card("blue", .62, "Timer", "Counting toward Study", "22:48", "37:12", "1:00:00", 379) + card("violet", .35, "Productive", "Stopwatch", "00:31", "2h 06m today", "4h goal", 379) + card("orange", .9, "Wasted", "Stopwatch", "12:09", "54m today", "1h free", 379) + card("blue", 28 / 3600, "Timer", "Counting toward Study", "59:32", "00:28", "1:00:00", 379) + card("green", .13, "Reading", "Stopwatch", "08:40", "24m today", "3h goal", 379) + card("violet", 1, "Focus is done", "Counted toward Productive", "", "25:00", "25:00", 379))
