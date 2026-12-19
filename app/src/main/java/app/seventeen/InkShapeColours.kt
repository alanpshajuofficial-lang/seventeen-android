package app.seventeen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Shapes tool, top bar: an outline colour button (brush) and a fill colour button (bucket), each with a strip of its colour; each opens the colour wheel */
@Composable
fun ShapeColours(ts: ToolState) {
    var pick by remember { mutableStateOf(0) }
    @Composable fun Btn(icon: String, label: String, col: String, onClick: () -> Unit) {
        Row(Modifier.height(34.dp).clip(RoundedCornerShape(10.dp)).semantics { contentDescription = label }.clickable(onClick = onClick).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            InkIcon(icon, 20.dp, IT.ink)
            Box(Modifier.width(5.dp).height(22.dp).clip(RoundedCornerShape(3.dp)).background(if (col.isEmpty()) Color(0x33888888) else Color(InkDraw.col(col, android.graphics.Color.WHITE))).border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(3.dp)))
        }
    }
    Btn("brush", "Outline colour", ts.sh.c) { pick = 1 }
    if (ts.shK != "line") Btn("bucket", "Fill colour", ts.shFill) { pick = 2 }
    if (pick != 0) {
        val init = if (pick == 2) ts.shFill.ifEmpty { ts.sh.c } else ts.sh.c
        InkColourPicker(init, ts.pal, { c -> if (pick == 2) ts.shFill = c else ts.sh.c = c; ts.rev++ }) { pick = 0; ts.change() }
    }
}
