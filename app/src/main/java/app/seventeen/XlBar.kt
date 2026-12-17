package app.seventeen

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private val XLine: Color get() = IT.line
private val XPanel: Color get() = IT.dlg
private fun hex(s: String?, d: Color): Color = try { if (s.isNullOrEmpty()) d else Color(android.graphics.Color.parseColor(s)) } catch (e: Exception) { d }

/** the little bar of the sheet: cell name, formula bar, and the formatting buttons, same order and icons as the website */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun XlBar(st: XlState, modifier: Modifier = Modifier) {
    st.rev
    val o = st.o; val q = st.q(); val s = st.sel(); val ed = st.ed
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val bw = minOf(maxOf(380.dp, minOf(620.dp, maxWidth * .8f)), maxWidth - 8.dp)
        Column(Modifier.align(Alignment.TopCenter).padding(top = 6.dp).width(bw).background(XPanel, RoundedCornerShape(14.dp)).border(1.dp, XLine, RoundedCornerShape(14.dp)).padding(horizontal = 8.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.widthIn(min = 58.dp).clip(RoundedCornerShape(8.dp)).background(IT.soft).padding(horizontal = 8.dp, vertical = 6.dp), contentAlignment = Alignment.Center) { Text(st.bar(), style = ix(12f, FontWeight.SemiBold, Plex), maxLines = 1) }
                Text("fx", style = ix(13f, FontWeight.SemiBold, FontFamily.Serif, IT.mut).copy(fontStyle = FontStyle.Italic), modifier = Modifier.padding(horizontal = 2.dp))
                val tv = if (ed != null) st.tfv else androidx.compose.ui.text.input.TextFieldValue(st.formulaText())
                BasicTextField(tv, { st.typed(it) }, singleLine = true, textStyle = ix(13f, FontWeight.Normal, Plex), cursorBrush = SolidColor(InkAccent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { st.commit(intArrayOf(1, 0)) }),
                    modifier = Modifier.weight(1f).semantics { contentDescription = "Formula bar" }.onFocusChanged { if (it.isFocused && st.ed == null) st.edit(null, true) }.clip(RoundedCornerShape(8.dp)).border(1.dp, XLine, RoundedCornerShape(8.dp)).background(IT.soft).padding(horizontal = 9.dp, vertical = 8.dp))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                @Composable fun Bt(k: String, label: String, on: Boolean = false, pad: Int = 6, content: @Composable BoxScope.(Color) -> Unit) {
                    val fg = if (on) Color.White else IT.ink
                    Box(Modifier.defaultMinSize(minWidth = 34.dp).height(34.dp).semantics { contentDescription = label }.clip(RoundedCornerShape(9.dp)).background(if (on || st.pop == k) (if (on) InkAccent else IT.line) else Color.Transparent).clickable { st.btn(k) }.padding(horizontal = pad.dp), contentAlignment = Alignment.Center) { content(fg) }
                }
                @Composable fun BoxScope.Sw(c: Color) { Box(Modifier.matchParentSize().padding(horizontal = 2.dp), contentAlignment = Alignment.BottomCenter) { Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(c)) } }
                val mgd = XlO.mg(o, st.a.r, st.a.c) != null
                Bt("b", "Bold", q?.optInt("b") == 1) { Text("B", style = ix(15f, FontWeight.Bold, color = it)) }
                Bt("fill", "Cell colour") { InkIcon("xfill", 18.dp, it); Sw(hex(q?.optString("fc"), Color.Transparent)) }
                Bt("tc", "Text colour") { Text("A", style = ix(15f, FontWeight.Bold, color = it)); Sw(hex(q?.optString("tc"), Color(0xFF111827))) }
                XSep()
                Bt("al-l", "Align left", q?.optString("al") == "l") { InkIcon("xal", 18.dp, it) }
                Bt("al-c", "Centre", q?.optString("al") == "c") { InkIcon("xac", 18.dp, it) }
                Bt("al-r", "Align right", q?.optString("al") == "r") { InkIcon("xar", 18.dp, it) }
                Bt("wr", "Wrap text", q?.optInt("wr") == 1) { InkIcon("xwr", 18.dp, it) }
                Bt("mg", "Merge or unmerge cells", mgd) { InkIcon("xmg", 18.dp, it) }
                XSep()
                Bt("nf", "Number format") { Text("123", style = ix(12f, FontWeight.Bold, Plex, it)) }
                Bt("fn", "Functions") { InkIcon("xsg", 18.dp, it) }
                Bt("sz", "Sheet size") { InkIcon("xsz", 18.dp, it) }
                Bt("ws", "Mouse wheel scrolls the sheet", XlWs.on) { Text("⇅", style = ix(15f, FontWeight.Bold, color = it)) }
                Box(Modifier.padding(start = 6.dp).height(34.dp).semantics { contentDescription = "Done" }.clip(RoundedCornerShape(9.dp)).background(InkAccent).clickable { st.btn("dn") }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text("Done", style = ix(13f, FontWeight.SemiBold, color = Color.White)) }
            }
            val pop = st.pop
            if (pop != null) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(XLine))
                Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                    when (pop) {
                        "fill", "tc" -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val items = XCOL + ""
                            items.chunked(9).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    row.forEach { c -> Box(Modifier.weight(1f).height(28.dp).clip(RoundedCornerShape(7.dp)).background(if (c.isEmpty()) Color.Transparent else hex(c, Color.White)).border(1.dp, XLine, RoundedCornerShape(7.dp)).semantics { contentDescription = if (c.isEmpty()) "No colour" else c }.clickable { st.pickColour(pop, c) }, contentAlignment = Alignment.Center) { if (c.isEmpty()) Text("×", style = ix(14f, color = Color(0xFF888888))) } }
                                    repeat(9 - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                        "nf" -> NFS.forEach { (k, v) -> XItem(v.first, if (k == "g") "" else XlEngine.fmtNum(1234.5, v.second)) { st.pickFormat(k) } }
                        "sz" -> { XItem("Left half of the page", "") { st.size("l") }; XItem("Top half of the page", "") { st.size("t") }; XItem("Quarter of the page", "") { st.size("q") }; XItem("Whole page", "") { st.size("f") }
                            Text("Or drag the corner of the sheet to any size.", style = ix(12f, color = IT.mut), modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)) }
                        "fn" -> {
                            var fq by remember { mutableStateOf("") }
                            BasicTextField(fq, { fq = it }, singleLine = true, textStyle = ix(13f), cursorBrush = SolidColor(InkAccent),
                                decorationBox = { inner -> Box { if (fq.isEmpty()) Text("Find a function", style = ix(13f, color = IT.mut)); inner() } },
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).border(1.dp, XLine, RoundedCornerShape(8.dp)).background(IT.soft).padding(horizontal = 9.dp, vertical = 8.dp))
                            Spacer(Modifier.height(6.dp))
                            XFN.filter { fq.isBlank() || it.lowercase().contains(fq.trim().lowercase()) }.forEach { f -> XItem(f.substringBefore("("), f.substring(f.indexOf("("))) { st.insertF(f) } }
                        }
                        "ctx" -> {
                            val multi = s.r0 != s.r1 || s.c0 != s.c1; val m = XlO.mg(o, s.r0, s.c0); val isM = m != null && m[0] == s.r0 && m[1] == s.c0 && m[2] == s.r1 && m[3] == s.c1
                            if (isM || multi) XItem(if (isM) "Unmerge cells" else "Merge cells", "") { st.btn("mg") }
                            XItem("Wrap text" + if (q?.optInt("wr") == 1) "  ✓" else "", "") { st.btn("wr") }
                            XItem("Bold" + if (q?.optInt("b") == 1) "  ✓" else "", "") { st.btn("b"); st.pop = null }
                            XItem("Align left", "") { st.btn("al-l"); st.pop = null }; XItem("Align centre", "") { st.btn("al-c"); st.pop = null }; XItem("Align right", "") { st.btn("al-r"); st.pop = null }
                            XItem("Clear contents", "") { st.btn("clr") }
                            XItem("Copy", "") { st.btn("copy") }; XItem("Cut", "") { st.btn("cut") }; XItem("Paste", "") { st.btn("paste") }
                            XItem("Fill down", "") { st.btn("fd") }; XItem("Fill right", "") { st.btn("fr") }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun XSep() { Box(Modifier.padding(horizontal = 3.dp).width(1.dp).height(20.dp).background(XLine)) }
@Composable private fun XItem(a: String, b: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 9.dp, vertical = 7.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
        Text(a, style = ix(13f, FontWeight.SemiBold))
        if (b.isNotEmpty()) Text(b, style = ix(11f, color = IT.mut, family = Plex), textAlign = TextAlign.End, modifier = Modifier.padding(start = 10.dp).weight(1f, false))
    }
}

/** the box you type a cell in, sitting exactly over the cell */
@Composable
fun XlCellEditor(st: XlState, view: InkView?) {
    st.rev
    val rc = st.editBox() ?: return; val v = view ?: return
    val vs = v.viewState(); val z = vs[2]; val ed = st.ed ?: return
    val q = XlO.cell(st.o, ed.r, ed.c); val d = LocalDensity.current
    val fr = remember { FocusRequester() }
    LaunchedEffect(st.focusReq, ed) { if (st.focusReq > 0) try { fr.requestFocus() } catch (e: Exception) {} }
    val x = vs[0] + rc.left * z; val y = vs[1] + rc.top * z; val w = rc.width() * z; val h = rc.height() * z
    val al = when (q?.optString("al")) { "c" -> TextAlign.Center; "r" -> TextAlign.End; else -> TextAlign.Start }
    BasicTextField(st.tfv, { st.typed(it) }, textStyle = TextStyle(color = Color(0xFF111827), fontFamily = ISans, fontWeight = if (q?.optInt("b") == 1) FontWeight.Bold else FontWeight.Normal, fontSize = with(d) { (XD.fs * z).toSp() }, lineHeight = with(d) { ((XD.fs + 4) * z).toSp() }, textAlign = al),
        cursorBrush = SolidColor(Color(0xFF111827)), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { st.commit(intArrayOf(1, 0)) }),
        modifier = Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.size(with(d) { w.toDp() }, with(d) { h.toDp() }).focusRequester(fr).background(Color.White).border(2.dp, InkAccent, RoundedCornerShape(2.dp)).padding(horizontal = 5.dp, vertical = 3.dp).semantics { contentDescription = "Cell" })
}
