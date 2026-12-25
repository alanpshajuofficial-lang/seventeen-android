"""The S of the logo as the notification's small icon. Android paints a light circle behind it and cuts whatever the app draws to the 16dp square in its middle, so the circle cannot be covered:
six ways were tried on a phone (25 Dec 2026: negative insets, layers, a ring, a rotation). In the status bar the S stands alone. Samsung shows the app's own icon instead."""
import os
from fontTools.ttLib import TTFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.pens.boundsPen import BoundsPen
R = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../app/src/main/res/")
f = TTFont(R + "font/syne_800.ttf"); g = f.getGlyphSet(); n = f.getBestCmap()[ord("S")]; b = BoundsPen(g); g[n].draw(b); x0, y0, x1, y1 = b.bounds
k = min(20 / (x1 - x0), 17 / (y1 - y0)); p = SVGPathPen(g, ntos=lambda v: f"{v:.2f}".rstrip("0").rstrip(".")); g[n].draw(TransformPen(p, (k, 0, 0, -k, 12 - k * (x0 + x1) / 2, 12 + k * (y0 + y1) / 2)))
open(R + "drawable/ic_note_logo.xml", "w").write('<!-- written by ci/logo.py -->\n<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24"><path android:fillColor="#FFFFFFFF" android:pathData="' + p.getCommands() + '"/></vector>\n')
