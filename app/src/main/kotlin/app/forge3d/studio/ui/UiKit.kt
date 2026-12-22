package app.forge3d.studio.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.*

object C {
    val Bg = Color(0xFF0D0E12); val P1 = Color(0xFF14161C); val P2 = Color(0xFF1C1F28); val Ln = Color(0xFF2A2E3A)
    val Tx = Color(0xFFDCDFE9); val Dm = Color(0xFF8A90A4); val Violet = Color(0xFF8B5CF6); val Cyan = Color(0xFF22D3EE); val Danger = Color(0xFFE5484D)
}

@Composable fun Forge3DTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(primary = C.Violet, secondary = C.Cyan, background = C.Bg, surface = C.P1, onSurface = C.Tx, onBackground = C.Tx), content = content)
}

private fun icon(name: String, d: String): ImageVector = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
    pathData = PathParser().parsePathString(d).toNodes(), stroke = SolidColor(Color.White), strokeLineWidth = 1.7f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()

/** Hand-drawn vector icons (stroke only, 24 grid). */
object Ic {
    val select by lazy { icon("select", "M5 3l12 8-5.2 1.3L9.5 18z") }
    val move by lazy { icon("move", "M12 3v18M3 12h18M12 3l-2.5 2.5M12 3l2.5 2.5M12 21l-2.5-2.5M12 21l2.5-2.5M3 12l2.5-2.5M3 12l2.5 2.5M21 12l-2.5-2.5M21 12l-2.5 2.5") }
    val rotate by lazy { icon("rotate", "M20 12a8 8 0 1 1-2.5-5.8M20 4v4h-4") }
    val scale by lazy { icon("scale", "M4 20V11h9v9zM13 11l7-7M14 4h6v6") }
    val extrude by lazy { icon("extrude", "M5 15l7 4 7-4M5 15l7-4 7 4M12 3v7M9 6l3-3 3 3") }
    val inset by lazy { icon("inset", "M4 4h16v16H4zM9 9h6v6H9z") }
    val subdivide by lazy { icon("subdivide", "M4 4h16v16H4zM4 12h16M12 4v16") }
    val mirror by lazy { icon("mirror", "M12 3v18M8 7L3 12l5 5zM16 7l5 5-5 5z") }
    val boolean by lazy { icon("boolean", "M4 6h10v10H4zM10 10h10v10H10z") }
    val merge by lazy { icon("merge", "M3 12h7M21 12h-7M10 8l4 4-4 4") }
    val flip by lazy { icon("flip", "M7 4v16M7 4L3 9M7 4l4 5M17 20V4M17 20l-4-5M17 20l4-5") }
    val delete by lazy { icon("delete", "M5 7h14M9 7V4h6v3M7 7l1 13h8l1-13") }
    val duplicate by lazy { icon("duplicate", "M8 8h12v12H8zM4 16V4h12") }
    val join by lazy { icon("join", "M3 8h8v8H3zM13 8h8v8h-8zM11 12h2") }
    val separate by lazy { icon("separate", "M3 8h6v8H3zM15 8h6v8h-6zM11 6l2 12") }
    val add by lazy { icon("add", "M12 5v14M5 12h14") }
    val undo by lazy { icon("undo", "M9 7L4 12l5 5M4 12h10a6 6 0 0 1 6 6") }
    val redo by lazy { icon("redo", "M15 7l5 5-5 5M20 12H10a6 6 0 0 0-6 6") }
    val panel by lazy { icon("panel", "M4 5h16v14H4zM14 5v14") }
    val eye by lazy { icon("eye", "M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12zM12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6z") }
    val eyeOff by lazy { icon("eyeoff", "M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12zM4 4l16 16") }
    val lock by lazy { icon("lock", "M6 11h12v9H6zM8 11V8a4 4 0 0 1 8 0v3") }
    val unlock by lazy { icon("unlock", "M6 11h12v9H6zM8 11V8a4 4 0 0 1 7-2") }
    val folder by lazy { icon("folder", "M3 6h6l2 2h10v11H3z") }
    val save by lazy { icon("save", "M5 4h12l3 3v13H5zM8 4v5h8V4M8 20v-6h8v6") }
    val settings by lazy { icon("settings", "M4 7h10M18 7h2M4 17h2M10 17h10M14 5v4M8 15v4") }
    val focus by lazy { icon("focus", "M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM12 2v3M12 19v3M2 12h3M19 12h3") }
    val views by lazy { icon("views", "M12 3l8 4.5v9L12 21l-8-4.5v-9zM12 12l8-4.5M12 12v9M12 12L4 7.5") }
    val material by lazy { icon("material", "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM7 9a6 6 0 0 1 4-3") }
    val texture by lazy { icon("texture", "M4 4h16v16H4zM4 14l5-5 5 5 2-2 4 4") }
    val uv by lazy { icon("uv", "M4 4h16v16H4zM4 4l16 16M4 12h8V4") }
    val light by lazy { icon("light", "M12 3a5 5 0 0 0-3 9v3h6v-3a5 5 0 0 0-3-9zM9 19h6") }
    val plug by lazy { icon("plug", "M9 3v5M15 3v5M6 8h12v4a6 6 0 0 1-12 0zM12 18v3") }
    val scene by lazy { icon("scene", "M4 5h16M4 12h10M4 19h16M8 8v8") }
    val close by lazy { icon("close", "M6 6l12 12M18 6L6 18") }
    val check by lazy { icon("check", "M5 12l5 5 9-10") }
    val share by lazy { icon("share", "M12 3v12M8 7l4-4 4 4M5 13v7h14v-7") }
    val bevel by lazy { icon("bevel", "M4 20V9l5-5h11v16z") }
    val loop by lazy { icon("loop", "M4 7l8-4 8 4v10l-8 4-8-4zM4 12l8 3 8-3") }
    val knife by lazy { icon("knife", "M3 21L15 9l4 4L7 21zM15 9l4-6 2 2-6 4") }
    val paint by lazy { icon("paint", "M4 20c3 0 4-1 4-3a3 3 0 0 1 3-3l7-7a2 2 0 0 0-3-3l-7 7a3 3 0 0 1-3 3c-2 0-3 1-3 4z") }
    val ops by lazy { icon("ops", "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z") }
    val eyedrop by lazy { icon("eyedrop", "M14 4l6 6-3 1-8 8H5v-4l8-8zM13 7l4 4") }
    val chevron by lazy { icon("chevron", "M9 6l6 6-6 6") }
}

@Composable fun Ico(i: ImageVector, tint: Color = C.Tx, size: Int = 20, modifier: Modifier = Modifier) = Icon(i, null, modifier.size(size.dp), tint)

@Composable fun Label(text: String, color: Color = C.Dm, size: Int = 11, weight: FontWeight = FontWeight.Medium, modifier: Modifier = Modifier, align: TextAlign? = null) =
    Text(text, modifier, color = color, fontSize = size.sp, fontWeight = weight, lineHeight = (size + 4).sp, textAlign = align)

@Composable fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().padding(top = 12.dp)) { Label(title.uppercase(), C.Dm, 10, FontWeight.SemiBold, Modifier.padding(bottom = 6.dp)); content() }
}

@Composable fun RailButton(icon: ImageVector, label: String, selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.width(46.dp).height(44.dp).clip(RoundedCornerShape(6.dp)).background(if (selected) C.P2 else Color.Transparent).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        if (selected) Box(Modifier.align(Alignment.CenterStart).width(3.dp).height(22.dp).background(C.Violet, RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp)))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Ico(icon, if (!enabled) C.Ln else if (selected) C.Cyan else C.Dm, 19); Label(label, if (selected) C.Tx else C.Dm, 8)
        }
    }
}

@Composable fun IconBtn(icon: ImageVector, desc: String, enabled: Boolean = true, tint: Color = C.Tx, onClick: () -> Unit) {
    Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xE614161C)).border(1.dp, C.Ln, RoundedCornerShape(8.dp)).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Ico(icon, if (enabled) tint else C.Ln, 17)
    }
}

@Composable fun <T> Seg(options: List<T>, selected: T, label: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    Row(modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xE614161C)).border(1.dp, C.Ln, RoundedCornerShape(8.dp)).padding(2.dp)) {
        for (o in options) {
            val on = o == selected
            Box(Modifier.clip(RoundedCornerShape(6.dp)).background(if (on) C.P2 else Color.Transparent).clickable { onSelect(o) }.padding(horizontal = 9.dp, vertical = 6.dp), contentAlignment = Alignment.BottomCenter) {
                Label(label(o), if (on) C.Tx else C.Dm, 11)
                if (on) Box(Modifier.align(Alignment.BottomCenter).offset(y = 6.dp).width(18.dp).height(2.dp).background(C.Violet))
            }
        }
    }
}

@Composable fun Btn(text: String, primary: Boolean = false, enabled: Boolean = true, modifier: Modifier = Modifier, danger: Boolean = false, onClick: () -> Unit) {
    val bg = when { !enabled -> C.P2; primary -> C.Violet; else -> C.P2 }
    Box(modifier.clip(RoundedCornerShape(7.dp)).background(bg).border(1.dp, if (primary) C.Violet else C.Ln, RoundedCornerShape(7.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
        Label(text, if (!enabled) C.Dm else if (danger) C.Danger else Color.White, 11, FontWeight.SemiBold)
    }
}

@Composable fun Pill(text: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(20.dp)).background(if (on) C.Violet else C.P2).border(1.dp, if (on) C.Violet else C.Ln, RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 5.dp)) {
        Label(text, if (on) Color.White else C.Dm, 11)
    }
}

fun fmt(v: Double, d: Int = 2): String = String.format(Locale.US, "%.${d}f", v)

@Composable fun NumField(value: Double, modifier: Modifier = Modifier, decimals: Int = 2, onCommit: (Double) -> Unit) {
    var text by remember(value) { mutableStateOf(fmt(value, decimals)) }
    var focused by remember { mutableStateOf(false) }
    fun commit() { text.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }?.let(onCommit) ?: run { text = fmt(value, decimals) } }
    BasicTextField(text, { text = it }, singleLine = true, textStyle = TextStyle(color = C.Tx, fontSize = 12.sp, textAlign = TextAlign.End), cursorBrush = SolidColor(C.Cyan),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = modifier.onFocusChanged { if (focused && !it.isFocused) commit(); focused = it.isFocused }.background(C.P2, RoundedCornerShape(5.dp)).border(1.dp, if (focused) C.Cyan else C.Ln, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 6.dp))
}

@Composable fun TextInput(value: String, modifier: Modifier = Modifier, hint: String = "", password: Boolean = false, onCommit: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    var focused by remember { mutableStateOf(false) }
    BasicTextField(text, { text = it }, singleLine = true, textStyle = TextStyle(color = C.Tx, fontSize = 12.sp), cursorBrush = SolidColor(C.Cyan),
        visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onCommit(text) }),
        modifier = modifier.onFocusChanged { if (focused && !it.isFocused) onCommit(text); focused = it.isFocused }.background(C.P2, RoundedCornerShape(5.dp)).border(1.dp, if (focused) C.Cyan else C.Ln, RoundedCornerShape(5.dp)).padding(horizontal = 8.dp, vertical = 7.dp),
        decorationBox = { inner -> if (text.isEmpty()) Label(hint, C.Dm, 12); inner() })
}

/** Slider with an undo checkpoint at the start of every drag. */
@Composable fun Slide(label: String, value: Float, range: ClosedFloatingPointRange<Float>, decimals: Int = 2, onStart: () -> Unit = {}, onChange: (Float) -> Unit) {
    var started by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(label, C.Dm, 11, modifier = Modifier.width(68.dp))
        Slider(value.coerceIn(range.start, range.endInclusive), { if (!started) { started = true; onStart() }; onChange(it) }, Modifier.weight(1f), valueRange = range, onValueChangeFinished = { started = false },
            colors = SliderDefaults.colors(thumbColor = C.Cyan, activeTrackColor = C.Cyan, inactiveTrackColor = C.Ln))
        Label(fmt(value.toDouble(), decimals), C.Tx, 11, modifier = Modifier.width(40.dp), align = TextAlign.End)
    }
}

@Composable fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Label(label, C.Tx, 12, modifier = Modifier.weight(1f))
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = C.Violet, checkedThumbColor = Color.White, uncheckedTrackColor = C.P2, uncheckedThumbColor = C.Dm, uncheckedBorderColor = C.Ln), modifier = Modifier.height(28.dp))
    }
}

@Composable fun XYZ(label: String, v: Vec3Like, decimals: Int = 2, onCommit: (Int, Double) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(label, C.Dm, 11, modifier = Modifier.width(34.dp))
        for (i in 0..2) NumField(v.get(i), Modifier.weight(1f), decimals) { onCommit(i, it) }
    }
}
class Vec3Like(val x: Double, val y: Double, val z: Double) { fun get(i: Int) = when (i) { 0 -> x; 1 -> y; else -> z } }

fun hsvToRgb(h: Float, s: Float, v: Float): FloatArray { val c = Color.hsv(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)); return floatArrayOf(c.red, c.green, c.blue) }
fun rgbToHsv(c: FloatArray): FloatArray { val hsv = FloatArray(3); android.graphics.Color.RGBToHSV((c[0] * 255).roundToInt(), (c[1] * 255).roundToInt(), (c[2] * 255).roundToInt(), hsv); return hsv }

/** Color wheel (hue ring + saturation/value square) with HEX, RGB and HSV inputs. */
@Composable fun ColorPicker(rgb: FloatArray, onStart: () -> Unit, onEyedropper: (() -> Unit)? = null, onChange: (FloatArray) -> Unit) {
    var hsv by remember(rgb.toList()) { mutableStateOf(rgbToHsv(rgb).let { if (it[1] < 0.001f || it[2] < 0.001f) floatArrayOf(lastHue, it[1], it[2]) else it }) }
    fun push(h: FloatArray) { hsv = h; lastHue = h[0]; onChange(hsvToRgb(h[0], h[1], h[2])) }
    var started by remember { mutableStateOf(false) }
    val size = 132.dp
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        val handle = { p: Offset, w: Float ->
            val c = w / 2; val dx = p.x - c; val dy = p.y - c; val r = hypot(dx, dy)
            if (r > w * 0.34f) push(floatArrayOf(((Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble())) + 360) % 360).toFloat(), hsv[1], hsv[2]))
            else { val half = w * 0.24f; push(floatArrayOf(hsv[0], ((p.x - (c - half)) / (2 * half)).coerceIn(0f, 1f), 1f - ((p.y - (c - half)) / (2 * half)).coerceIn(0f, 1f))) }
        }
        Canvas(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { if (!started) onStart(); handle(it, this.size.width.toFloat()) } }.pointerInput(Unit) {
            detectDragGestures(onDragStart = { onStart(); handle(it, this.size.width.toFloat()) }, onDrag = { ch, _ -> handle(ch.position, this.size.width.toFloat()) }) }) {
            val w = this.size.width; val c = Offset(w / 2, w / 2); val ringW = w * 0.14f
            drawCircle(Brush.sweepGradient((0..6).map { Color.hsv(it * 60f, 0.85f, 1f) }, c), radius = w / 2 - ringW / 2, center = c, style = Stroke(ringW))
            val half = w * 0.24f; val tl = Offset(c.x - half, c.y - half); val sq = Size(half * 2, half * 2)
            drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hsv[0], 1f, 1f)), tl.x, tl.x + sq.width), tl, sq)
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), tl.y, tl.y + sq.height), tl, sq)
            val a = Math.toRadians(hsv[0].toDouble()); val rr = w / 2 - ringW / 2
            val hp = Offset(c.x + (sin(a) * rr).toFloat(), c.y - (cos(a) * rr).toFloat()); drawCircle(Color.White, ringW * 0.45f, hp, style = Stroke(2.5f)); drawCircle(Color.Black, ringW * 0.45f + 1.5f, hp, style = Stroke(1f))
            val sp = Offset(tl.x + hsv[1] * sq.width, tl.y + (1f - hsv[2]) * sq.height); drawCircle(Color.White, 6f, sp, style = Stroke(2.5f)); drawCircle(Color.Black, 7.5f, sp, style = Stroke(1f))
        }
    }
    Spacer(Modifier.height(6.dp))
    val hex = HexUtil.hexOf(rgb)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(26.dp).background(Color(rgb[0], rgb[1], rgb[2]), RoundedCornerShape(6.dp)).border(1.dp, C.Ln, RoundedCornerShape(6.dp)))
        TextInput(hex.uppercase(), Modifier.weight(1f), "#RRGGBB") { t -> runCatching { forge3d.core.Colors.parse(t) }.getOrNull()?.let { onStart(); onChange(it) } }
        if (onEyedropper != null) Box(Modifier.size(32.dp).clip(RoundedCornerShape(7.dp)).background(C.P2).border(1.dp, C.Ln, RoundedCornerShape(7.dp)).clickable { onEyedropper() }, contentAlignment = Alignment.Center) { Ico(Ic.eyedrop, C.Cyan, 17) }
    }
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Label("RGB", C.Dm, 10, modifier = Modifier.width(26.dp))
        for (i in 0..2) NumField((rgb[i] * 255).roundToInt().toDouble(), Modifier.weight(1f), 0) { v -> onStart(); val n = rgb.copyOf(); n[i] = (v / 255.0).toFloat().coerceIn(0f, 1f); onChange(n) }
    }
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Label("HSV", C.Dm, 10, modifier = Modifier.width(26.dp))
        NumField(hsv[0].toDouble(), Modifier.weight(1f), 0) { v -> onStart(); push(floatArrayOf(v.toFloat().coerceIn(0f, 360f), hsv[1], hsv[2])) }
        NumField(hsv[1] * 100.0, Modifier.weight(1f), 0) { v -> onStart(); push(floatArrayOf(hsv[0], (v / 100).toFloat().coerceIn(0f, 1f), hsv[2])) }
        NumField(hsv[2] * 100.0, Modifier.weight(1f), 0) { v -> onStart(); push(floatArrayOf(hsv[0], hsv[1], (v / 100).toFloat().coerceIn(0f, 1f))) }
    }
}
private var lastHue = 262f
private object HexUtil { fun hexOf(c: FloatArray) = forge3d.core.Colors.hex(c) }
