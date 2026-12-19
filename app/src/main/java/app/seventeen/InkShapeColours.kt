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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity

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

/** Shapes tool, top bar: one button for thickness, corner radius (rectangles) and line ends, in a small panel under it (instead of the 3 size dots) */
@Composable
fun ShapeThick(ts: ToolState) {
    var open by remember { mutableStateOf(false) }
    val d = LocalDensity.current.density
    Box {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(if (open) IT.line else Color.Transparent).semantics { contentDescription = "Thickness and corners" }.clickable { open = !open }, contentAlignment = Alignment.Center) { InkIcon("line", 20.dp, IT.ink) }
        if (open) Popup(alignment = Alignment.TopCenter, offset = IntOffset(0, (44 * d).toInt()), onDismissRequest = { open = false; ts.change() }, properties = PopupProperties(focusable = true)) {
            var v by remember { mutableStateOf(ToolState.w2v("sh", ts.sh.w).toFloat()) }
            var rd by remember { mutableStateOf(ts.shRd.toFloat()) }
            var cap by remember { mutableStateOf(ts.shCap) }
            Column(Modifier.width(260.dp).shadow(16.dp, RoundedCornerShape(16.dp)).background(Color(0xFF17181D), RoundedCornerShape(16.dp)).border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 14.dp)) {
                val lab = ix(14f, color = Color(0xFFCFCFCF)); val val_ = ix(13f, color = Color(0xFF9A9AA6))
                Text("Thickness", style = lab)
                InkSlider(v, { x -> v = x; val w = ToolState.v2w("sh", x); ts.sh.w = w; if (ts.sh.wi in ts.sh.ps.indices) ts.sh.ps[ts.sh.wi] = w; ts.rev++ }, valueRange = 1f..100f)
                val w = ToolState.v2w("sh", v)
                Text((if (w < 10) String.format("%.2f", w) else w.toInt().toString()) + " px", style = val_, modifier = Modifier.align(Alignment.End))
                Spacer(Modifier.height(8.dp))
                Text("Corner radius (rectangle)", style = lab)
                InkSlider(rd, { x -> rd = x; ts.shRd = x.toInt() }, valueRange = 0f..100f)
                Text(rd.toInt().toString(), style = val_, modifier = Modifier.align(Alignment.End))
                Spacer(Modifier.height(8.dp))
                Text("Line ends", style = lab)
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    for ((k, n) in listOf("round" to "Round", "butt" to "Square")) Row(Modifier.selectable(cap == k) { cap = k; ts.shCap = k }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(cap == k, { cap = k; ts.shCap = k }, colors = RadioButtonDefaults.colors(selectedColor = Color(0xFF4A8BE0), unselectedColor = Color(0xFF888888)))
                        Text(n, style = lab)
                    }
                }
            }
        }
    }
}

/** Eraser, top bar: a list of kinds with ticks; only ticked kinds are erased (unticked ones survive the eraser passing over them) */
@Composable
fun EraserFilter(ts: ToolState) {
    var open by remember { mutableStateOf(false) }
    val d = LocalDensity.current.density
    Box {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(if (open) IT.line else Color.Transparent).semantics { contentDescription = "What the eraser removes" }.clickable { open = !open }, contentAlignment = Alignment.Center) { InkIcon("erf", 20.dp, IT.ink) }
        if (open) Popup(alignment = Alignment.TopCenter, offset = IntOffset(0, (44 * d).toInt()), onDismissRequest = { open = false; ts.change() }, properties = PopupProperties(focusable = true)) {
            var off by remember { mutableStateOf(ts.erf.split(',').filter { it.isNotEmpty() }.toSet()) }
            Column(Modifier.width(210.dp).shadow(16.dp, RoundedCornerShape(14.dp)).background(Color(0xFF17181D), RoundedCornerShape(14.dp)).border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(14.dp)).padding(vertical = 6.dp)) {
                for ((k, n) in listOf("pen" to "Draw", "hl" to "Highlight", "tx" to "Text", "sh" to "Shape", "cn" to "Connector", "im" to "Image", "st" to "Sticky note", "tb" to "Table")) {
                    val on = k !in off
                    fun flip() { off = if (on) off + k else off - k; ts.erf = off.joinToString(",") }
                    Row(Modifier.fillMaxWidth().clickable { flip() }.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(n, style = ix(14f, color = Color(0xFFDDDDDD)), modifier = Modifier.weight(1f))
                        Checkbox(on, { flip() }, colors = CheckboxDefaults.colors(checkedColor = Color(0xFF4A8BE0), uncheckedColor = Color(0xFF888888), checkmarkColor = Color.White))
                    }
                }
            }
        }
    }
}
