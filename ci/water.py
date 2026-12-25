"""Draws the water in the notification: one animated picture per goal colour (res/drawable/water_*.xml), and the same thing as a web page to look at.
A thin line, like a music player's. Water runs along the part that is done: it swells out of the line, weaves over and under it, throws drops, and falls back in.
A notification may not run code, but it may show a "busy" bar whose picture the phone animates by itself, so the water moves smoothly and costs the app nothing."""
import math, os, sys
W, H, C = 560, 40, 20 # C: the height of the line
COL = {"blue": ("#6EA8FF", "#2F66D8", "#BFE0FF"), "violet": ("#B196FF", "#6A46D6", "#E4D8FF"), "orange": ("#FF8F4F", "#C9481A", "#FFD9BF"), "green": ("#7CE0A0", "#1F9C68", "#D6FFE6"), "plain": ("#9DB4FF", "#4A63C8", "#DDE5FF")}
sm = lambda v: math.log(1 + math.exp(3.2 * v)) / 3.2 # only the swells come out of the line, softly
mix = lambda x, p, t: sum(a * math.sin(2 * math.pi * k * x / p + f) for k, a, f in t)
def curve(pts, first="M"):
    d = f"{first}{pts[0][0]:.0f},{pts[0][1]:.1f}"
    for i in range(1, len(pts)):
        a, b = pts[i - 1], pts[i]; s = lambda j: (pts[min(j + 1, len(pts) - 1)][1] - pts[max(j - 1, 0)][1]) / 2; t = (b[0] - a[0]) / 3
        d += f"C{a[0] + t:.1f},{a[1] + s(i - 1) / 3:.1f} {b[0] - t:.1f},{b[1] - s(i) / 3:.1f} {b[0]:.0f},{b[1]:.1f}"
    return d
def shape(p, up, dn):
    n = int((W + 2 * p) / 10); xs = [-p + i * (W + 2 * p) / n for i in range(n + 1)]
    return curve([(x, up(x)) for x in xs]) + curve([(x, dn(x)) for x in reversed(xs)], "L") + "z"
def swell(p, a, t, b, v): return shape(p, lambda x: C - 1.2 - a * sm(mix(x, p, t)), lambda x: C + 1.2 + b * sm(mix(x, p, v)))
def strand(p, a, t, w, v):
    m = lambda x: C + a * mix(x, p, t); h = lambda x: w * (.62 + .38 * mix(x, p, v)); return shape(p, lambda x: m(x) - h(x), lambda x: m(x) + h(x))
# name, period, seconds, direction, strength, colour (0 main, 1 deep, 2 light), breathing seconds, the shape and what it slowly turns into
LAY = [
    ("deep", 300, 7.3, -1, .50, 1, 2.9, swell(300, 8.5, [(1, .7, .3), (2, .6, 2.1), (5, .4, 4)], 7.5, [(1, .6, 3.6), (3, .7, .8), (4, .3, 2)]), swell(300, 6, [(1, .4, 2.3), (2, .8, .6), (5, .5, 1)], 9.5, [(1, .8, 1.2), (3, .4, 3.9), (4, .5, 5)])),
    ("weave", 260, 5.9, -1, .55, 0, 2.3, strand(260, 7, [(1, .7, 1), (2, .55, 3.1), (3, .3, .4)], 1.7, [(2, 1, 0)]), strand(260, 8.5, [(1, .5, 2.4), (2, .7, 1.6), (3, .4, 2.9)], 2.2, [(2, 1, 2)])),
    ("body", 220, 4.1, 1, .95, 0, 3.7, swell(220, 6, [(1, .5, 0), (2, .8, 1.3), (3, .5, 3.7)], 5, [(1, .7, 2.6), (2, .4, 5), (5, .5, 1.9)]), swell(220, 7.5, [(1, .8, 1.5), (2, .4, 3), (3, .6, 5.1)], 4, [(1, .4, .9), (2, .8, 2.7), (5, .4, 4.2)])),
    ("light", 180, 3.3, 1, .85, 2, 1.9, strand(180, 5.5, [(1, .8, 2.2), (2, .5, .5), (4, .22, 3)], .8, [(1, 1, 1)]), strand(180, 7, [(1, .6, .7), (2, .7, 4.1), (4, .3, 1.2)], 1.1, [(1, 1, 4)]))]
def edge(a, b, h):
    """the front: the water narrows into the end of the line"""
    return f"M-10,-8L{W - 150 + a:.1f},-8C{W - 92 + b:.1f},{C - h:.1f} {W - 62 + a:.1f},{C - 2.2:.1f} {W - 16},{C - 1.5}L{W - 16},{C + 1.5}C{W - 64 + b:.1f},{C + 2.2:.1f} {W - 96 + a:.1f},{C + h:.1f} {W - 156 + b:.1f},{H + 8}L-10,{H + 8}z"
EDGE = (edge(-14, 6, 15), edge(18, -10, 10))
# drops: where, size, how high (minus: under the line), seconds up, drift
DROP = [(531, 1.5, -11, .83, 9), (508, 1.1, 10, 1.07, -7), (484, 2.0, -14, 1.19, 12), (452, 1.2, 12, .91, 8), (421, 1.7, -12, 1.01, -10), (389, 1.0, -15, 1.31, 7), (352, 1.9, 11, 1.13, 11), (318, 1.3, -13, .97, -8), (281, 1.6, 13, 1.23, -9), (243, 1.1, -11, .89, 10), (204, 1.9, -14, 1.27, -12), (166, 1.2, 12, 1.03, 9), (127, 1.5, -12, 1.11, 8), (88, 1.1, 11, .93, -7), (47, 1.7, -13, 1.17, 9), (18, 1.1, 10, .99, 6)]
circ = lambda x, y, r: f"M{x - r:.1f},{y}a{r},{r} 0,1 0,{2 * r} 0a{r},{r} 0,1 0,{-2 * r} 0"
LINE = f"M-10,{C - 1.5}H{W - 16}v3H-10z"
def avd(k):
    m, dk, lt = COL[k]; a = lambda c, o: f"#{int(o * 255):02X}{c[1:]}"; v = []; t = []
    def anim(name, *sets): t.append(f'<target android:name="{name}"><aapt:attr name="android:animation"><set>' + "".join(sets) + "</set></aapt:attr></target>")
    def oa(prop, x, y, ms, mode="reverse", ip="accelerate_decelerate", ty="floatType"): return f'<objectAnimator android:propertyName="{prop}" android:duration="{int(ms)}" android:valueFrom="{x}" android:valueTo="{y}" android:valueType="{ty}" android:repeatCount="infinite" android:repeatMode="{mode}" android:interpolator="@android:anim/{ip}_interpolator"/>'
    w = []
    for n, p, s, dr, op, c, br, s0, s1 in LAY:
        w.append(f'<group android:name="{n}b" android:pivotY="{C}"><group android:name="{n}"><path android:name="{n}p" android:fillColor="{a((m, dk, lt)[c], op)}" android:pathData="{s0}"/></group></group>')
        anim(n, oa("translateX", 0 if dr > 0 else p, p if dr > 0 else 0, s * 1000, "restart", "linear")); anim(n + "b", oa("scaleY", .7, 1.42, br * 1000)); anim(n + "p", oa("pathData", s0, s1, s * 613, ty="pathType"))
    v.append(f'<group android:name="all"><clip-path android:name="edge" android:pathData="{EDGE[0]}"/>' + "".join(w) + "</group>"); anim("edge", oa("pathData", *EDGE, 1730, ty="pathType"))
    v.append(f'<path android:fillColor="{m}" android:pathData="{LINE}"/>')
    for i, (x, r, h, s, dx) in enumerate(DROP):
        v.append(f'<group android:name="x{i}"><group android:name="y{i}"><path android:fillColor="{a(lt if i % 2 else m, .95)}" android:pathData="{circ(x, C, r)}"/></group></group>')
        anim(f"y{i}", oa("translateY", 0 if h < 0 else 0, h, s * 1000, ip="decelerate")); anim(f"x{i}", oa("translateX", -dx, dx, s * 2310, ip="linear"))
    v.append(f'<group android:name="knobg" android:pivotX="{W - 16}" android:pivotY="{C}"><path android:fillColor="{a(m, .28)}" android:pathData="{circ(W - 16, C, 9)}"/></group><path android:fillColor="{lt}" android:pathData="{circ(W - 16, C, 5)}"/>'); anim("knobg", oa("scaleX", .7, 1.15, 1310), oa("scaleY", .7, 1.15, 1310))
    return f'<animated-vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"><aapt:attr name="android:drawable"><vector android:width="{W}dp" android:height="{H}dp" android:viewportWidth="{W}" android:viewportHeight="{H}">' + "".join(v) + "</vector></aapt:attr>" + "".join(t) + "</animated-vector>\n"
def svg(k, f):
    m, dk, lt = COL[k]; E = ".42 0 .58 1"; Z = "0 .5 .5 1"
    an = lambda at, a, b, s: f'<animate attributeName="{at}" values="{a};{b};{a}" dur="{2 * s:.2f}s" repeatCount="indefinite" calcMode="spline" keyTimes="0;.5;1" keySplines="{E};{E}"/>'
    def mv(a, b, s, body, mode="lin", ty="translate"):
        if mode == "one": q = f'from="{a}" to="{b}" dur="{s}s"'
        else: q = f'values="{a};{b};{a}" dur="{2 * s:.2f}s" keyTimes="0;.5;1" calcMode="spline" keySplines="' + {"lin": "0 0 1 1;0 0 1 1", "ease": f"{E};{E}", "jump": f"{Z};.5 0 1 .5"}[mode] + '"'
        return f'<g><animateTransform attributeName="transform" type="{ty}" {q} repeatCount="indefinite"/>{body}</g>'
    b = "".join(f'<g transform="translate(0 {C})">' + mv("1 .7", "1 1.42", br, f'<g transform="translate(0 {-C})">' + mv("0 0" if dr > 0 else f"{p} 0", f"{p} 0" if dr > 0 else "0 0", s, f'<path fill="{(m, dk, lt)[c]}" fill-opacity="{op}" d="{s0}">{an("d", s0, s1, s * .613)}</path>', "one") + "</g>", "ease", "scale") + "</g>" for n, p, s, dr, op, c, br, s0, s1 in LAY)
    d = "".join(mv(f"{-dx} 0", f"{dx} 0", s * 2.31, mv("0 0", f"0 {h}", s, f'<circle cx="{x}" cy="{C}" r="{r}" fill="{lt if i % 2 else m}"/>', "jump")) for i, (x, r, h, s, dx) in enumerate(DROP))
    return f'<svg width="311" height="{H}" viewBox="0 0 311 {H}" style="display:block"><rect x="0" y="{C - 1.5}" width="311" height="3" rx="1.5" fill="#fff" fill-opacity=".16"/><g transform="translate({311 * f - W + 16} 0)"><clipPath id="{k}c"><path d="{EDGE[0]}">{an("d", *EDGE, 1.73)}</path></clipPath><g clip-path="url(#{k}c)">{b}</g><path d="{LINE}" fill="{m}"/>{d}<circle cx="{W - 16}" cy="{C}" r="8" fill="{m}" fill-opacity=".28"/><circle cx="{W - 16}" cy="{C}" r="5" fill="{lt}"/></g></svg>'
if __name__ == "__main__":
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../app/src/main/res/drawable")
    for k in COL: open(f"{out}/water_{k}.xml", "w").write(avd(k))
    if len(sys.argv) > 1: open(sys.argv[1], "w").write('<body style="background:#08090c;margin:20px">' + "".join(f'<div style="margin:0 0 16px">{svg(k, f)}</div>' for k, f in zip(COL, (.62, .35, .8, .1, .96))))
