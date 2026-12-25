"""The S in the notification with nothing behind it. The phone paints a light circle (24dp) and lays the app's icon on it in the card's own black, 16dp wide.
So the icon is a black plate that covers the whole circle, with the S cut out: only the S is left to see. In the status bar the same picture is a white disc with an S."""
import os
from fontTools.ttLib import TTFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.pens.boundsPen import BoundsPen
R = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../app/src/main/res/")
f = TTFont(R + "font/syne_800.ttf"); g = f.getGlyphSet(); n = f.getBestCmap()[ord("S")]; b = BoundsPen(g); g[n].draw(b); x0, y0, x1, y1 = b.bounds
k = 16.5 / (x1 - x0); p = SVGPathPen(g, ntos=lambda v: f"{v:.2f}".rstrip("0").rstrip(".")); g[n].draw(TransformPen(p, (k, 0, 0, -k, 13 - k * (x0 + x1) / 2, 13 + k * (y0 + y1) / 2)))
open(R + "drawable/ic_note_plate.xml", "w").write('<!-- written by ci/logo.py -->\n<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="26dp" android:height="26dp" android:viewportWidth="26" android:viewportHeight="26"><path android:fillColor="#FFFFFFFF" android:fillType="evenOdd" android:pathData="M0.2,13a12.8,12.8 0,1 1,25.6 0a12.8,12.8 0,1 1,-25.6 0z' + p.getCommands() + '"/></vector>\n')
open(R + "drawable/ic_note_logo.xml", "w").write('<!-- the plate, 5dp wider than its place on every side: see ci/logo.py -->\n<inset xmlns:android="http://schemas.android.com/apk/res/android" android:drawable="@drawable/ic_note_plate" android:inset="-5dp"/>\n')
