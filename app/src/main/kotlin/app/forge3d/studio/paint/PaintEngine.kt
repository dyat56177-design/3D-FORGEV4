package app.forge3d.studio.paint

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import androidx.compose.runtime.*
import forge3d.core.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min

class PaintLayer(var name: String, var bmp: Bitmap, visible: Boolean = true, opacity: Float = 1f) {
    var visible by mutableStateOf(visible)
    var opacity by mutableFloatStateOf(opacity)
}

/**
 * CPU texture painting. The edited texture is a stack of ARGB layers composited into one bitmap that the renderer
 * reads live. Strokes have their own undo/redo (snapshots of the active layer). Results are saved as PNG plus a
 * layers folder so layers survive between sessions.
 */
class PaintEngine(private val scope: CoroutineScope, private val texDir: () -> File, private val onSaved: (String, Int, Int) -> Unit) {
    var texId by mutableStateOf<String?>(null); private set
    val layers = mutableStateListOf<PaintLayer>()
    var active by mutableIntStateOf(0)
    var color by mutableIntStateOf(0xFF8B5CF6.toInt())
    var size by mutableFloatStateOf(28f)
    var strength by mutableFloatStateOf(1f)
    var hardness by mutableFloatStateOf(0.6f)
    var eraser by mutableStateOf(false)
    var undoCount by mutableIntStateOf(0); private set
    var redoCount by mutableIntStateOf(0); private set
    @Volatile var version = 0L; private set

    private val lock = Any()
    private var composite: Bitmap? = null
    private class Snap(val layer: Int, val bmp: Bitmap)
    private val undo = ArrayDeque<Snap>(); private val redo = ArrayDeque<Snap>()
    private var saveJob: Job? = null
    val isOpen get() = texId != null && layers.isNotEmpty()

    /** A private copy for the GL thread, or null when [id] is not being painted. */
    fun liveBitmap(id: String): Bitmap? = synchronized(lock) { if (id == texId) composite?.copy(Bitmap.Config.ARGB_8888, false) else null }

    fun sample(u: Float, v: Float): Int? = synchronized(lock) {
        val c = composite ?: return null; val x = (u * c.width).toInt().coerceIn(0, c.width - 1); val y = ((1f - v) * c.height).toInt().coerceIn(0, c.height - 1); c.getPixel(x, y)
    }

    private fun newBitmap(w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)

    fun open(id: String, file: File?) {
        close()
        val dir = File(texDir(), "$id.layers"); val meta = File(dir, "layers.json")
        synchronized(lock) {
            val loaded = ArrayList<PaintLayer>()
            if (meta.exists()) runCatching {
                for (l in Json.parse(meta.readText()).asObj()["layers"].asList()) { val o = l.asObj(); val f = File(dir, o["file"].asStr())
                    BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inMutable = true })?.let { loaded.add(PaintLayer(o["name"].asStr("Layer"), it, o["visible"].asBool(true), o["opacity"].asDouble(1.0).toFloat())) } }
            }
            if (loaded.isEmpty() && file != null && file.exists()) {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(file.path, o)
                var s = 1; while (o.outWidth / s > 2048 || o.outHeight / s > 2048) s *= 2
                val src = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = s })
                if (src != null) { val b = newBitmap(src.width, src.height); Canvas(b).drawBitmap(src, 0f, 0f, null); src.recycle(); loaded.add(PaintLayer("Background", b)); loaded.add(PaintLayer("Layer 1", newBitmap(b.width, b.height))) }
            }
            layers.clear(); layers.addAll(loaded); active = layers.size - 1; texId = if (loaded.isEmpty()) null else id
            if (loaded.isNotEmpty()) { composite = newBitmap(loaded[0].bmp.width, loaded[0].bmp.height); recomposite(null) }
        }
        version++
    }

    fun openNew(id: String, px: Int, fill: Int) {
        close()
        synchronized(lock) {
            val bg = newBitmap(px, px); bg.eraseColor(fill); layers.clear(); layers.add(PaintLayer("Background", bg)); layers.add(PaintLayer("Layer 1", newBitmap(px, px)))
            active = 1; texId = id; composite = newBitmap(px, px); recomposite(null)
        }
        version++; saveNow()
    }

    fun close() { synchronized(lock) { saveJob?.cancel(); layers.forEach { it.bmp.recycle() }; layers.clear(); undo.clear(); redo.clear(); composite?.recycle(); composite = null; texId = null }; undoCount = 0; redoCount = 0; version++ }

    private fun recomposite(r: Rect?) {
        val c = composite ?: return; val cv = Canvas(c); val clear = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
        val rect = r ?: Rect(0, 0, c.width, c.height)
        cv.save(); cv.clipRect(rect); cv.drawRect(rect, clear)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        for (l in layers) if (l.visible) { p.alpha = (l.opacity.coerceIn(0f, 1f) * 255).toInt(); cv.drawBitmap(l.bmp, rect, rect, p) }
        cv.restore()
    }

    fun beginStroke() { synchronized(lock) { val l = layers.getOrNull(active) ?: return; undo.addLast(Snap(active, l.bmp.copy(Bitmap.Config.ARGB_8888, true))); while (undo.size > 8) undo.removeFirst().bmp.recycle(); redo.clear(); undoCount = undo.size; redoCount = 0 } }

    fun dab(u: Float, v: Float) {
        synchronized(lock) {
            val l = layers.getOrNull(active) ?: return; if (!l.visible) return; val bmp = l.bmp; val w = bmp.width; val h = bmp.height
            val cx = u * w; val cy = (1f - v) * h; val r = size.coerceIn(1f, 600f)
            val x0 = floor(cx - r).toInt().coerceIn(0, w - 1); val y0 = floor(cy - r).toInt().coerceIn(0, h - 1)
            val x1 = floor(cx + r).toInt().coerceIn(0, w - 1); val y1 = floor(cy + r).toInt().coerceIn(0, h - 1)
            if (x1 < x0 || y1 < y0 || cx < -r || cy < -r || cx > w + r || cy > h + r) return
            val bw = x1 - x0 + 1; val bh = y1 - y0 + 1; val px = IntArray(bw * bh); bmp.getPixels(px, 0, bw, x0, y0, bw, bh)
            val sr = (color shr 16 and 255) / 255f; val sg = (color shr 8 and 255) / 255f; val sb = (color and 255) / 255f; val hard = hardness.coerceIn(0f, 0.99f)
            for (yy in 0 until bh) for (xx in 0 until bw) {
                val d = hypot(x0 + xx + 0.5f - cx, y0 + yy + 0.5f - cy); if (d > r) continue
                val f = min(1f, (1f - d / r) / (1f - hard)); val a = (strength * f).coerceIn(0f, 1f); if (a <= 0f) continue
                val i = yy * bw + xx; val p = px[i]; val da = (p ushr 24) / 255f
                if (eraser) { px[i] = (((da * (1f - a)) * 255f + 0.5f).toInt() shl 24) or (p and 0xFFFFFF) }
                else {
                    val na = a + da * (1f - a); if (na <= 0f) continue
                    val dr = (p shr 16 and 255) / 255f; val dg = (p shr 8 and 255) / 255f; val db = (p and 255) / 255f
                    val nr = (sr * a + dr * da * (1f - a)) / na; val ng = (sg * a + dg * da * (1f - a)) / na; val nb = (sb * a + db * da * (1f - a)) / na
                    px[i] = ((na * 255f + 0.5f).toInt() shl 24) or ((nr * 255f + 0.5f).toInt() shl 16) or ((ng * 255f + 0.5f).toInt() shl 8) or (nb * 255f + 0.5f).toInt()
                }
            }
            bmp.setPixels(px, 0, bw, x0, y0, bw, bh); recomposite(Rect(x0, y0, x1 + 1, y1 + 1))
        }
        version++
    }

    fun endStroke() { scheduleSave() }

    fun undoStroke() = swap(undo, redo)
    fun redoStroke() = swap(redo, undo)
    private fun swap(from: ArrayDeque<Snap>, to: ArrayDeque<Snap>) {
        synchronized(lock) {
            val s = from.removeLastOrNull() ?: return; val l = layers.getOrNull(s.layer) ?: return
            to.addLast(Snap(s.layer, l.bmp.copy(Bitmap.Config.ARGB_8888, true))); Canvas(l.bmp).apply { drawColor(0, PorterDuff.Mode.CLEAR); drawBitmap(s.bmp, 0f, 0f, null) }; s.bmp.recycle(); recomposite(null)
            undoCount = undo.size; redoCount = redo.size
        }
        version++; scheduleSave()
    }

    // ---- layers ----
    fun addLayer() { synchronized(lock) { val b = layers.firstOrNull()?.bmp ?: return; layers.add(PaintLayer("Layer ${layers.size}", newBitmap(b.width, b.height))); active = layers.size - 1 }; version++; scheduleSave() }
    fun deleteLayer(i: Int) { synchronized(lock) { if (layers.size <= 1 || i !in layers.indices) return; layers.removeAt(i).bmp.recycle(); undo.clear(); redo.clear(); undoCount = 0; redoCount = 0; active = active.coerceIn(0, layers.size - 1); recomposite(null) }; version++; scheduleSave() }
    fun moveLayer(i: Int, d: Int) { synchronized(lock) { val j = i + d; if (i !in layers.indices || j !in layers.indices) return; val l = layers.removeAt(i); layers.add(j, l); if (active == i) active = j; undo.clear(); redo.clear(); undoCount = 0; redoCount = 0; recomposite(null) }; version++; scheduleSave() }
    fun layerChanged() { synchronized(lock) { recomposite(null) }; version++; scheduleSave() }

    // ---- persistence ----
    private fun scheduleSave() { saveJob?.cancel(); saveJob = scope.launch(Dispatchers.IO) { delay(600); saveNow() } }

    fun saveNow() {
        val id: String; val comp: Bitmap; val copies: List<Triple<String, Bitmap, PaintLayer>>
        synchronized(lock) { id = texId ?: return; comp = composite?.copy(Bitmap.Config.ARGB_8888, false) ?: return; copies = layers.mapIndexed { i, l -> Triple("L$i.png", l.bmp.copy(Bitmap.Config.ARGB_8888, false), l) } }
        val dir = texDir().apply { mkdirs() }; val ld = File(dir, "$id.layers").apply { deleteRecursively(); mkdirs() }
        File(dir, "$id.png").outputStream().use { comp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val meta = ArrayList<JObj>(); for ((f, b, l) in copies) { File(ld, f).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; meta.add(mapOf("file" to f, "name" to l.name, "visible" to l.visible, "opacity" to l.opacity.toDouble())); b.recycle() }
        File(ld, "layers.json").writeText(Json.stringify(mapOf("layers" to meta)))
        val w = comp.width; val h = comp.height; comp.recycle(); onSaved(id, w, h)
    }
}
