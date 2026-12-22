package app.forge3d.studio.ui

import android.app.Application
import android.graphics.RectF
import android.net.Uri
import android.opengl.Matrix
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.forge3d.studio.data.*
import app.forge3d.studio.gl.OrbitCamera
import app.forge3d.studio.mcp.BridgeClient
import app.forge3d.studio.mcp.McpClient
import app.forge3d.studio.mcp.McpTool
import app.forge3d.studio.paint.PaintEngine
import forge3d.core.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import app.forge3d.studio.gl.GizmoMath

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    val store = ProjectStore(app)
    var projectId: String = ""
    val ed = Editor()
    val host = AndroidHost(app, store, { ed.scene }, { projectId })
    private val dispatcher = ToolDispatcher(ed)
    val camera = OrbitCamera()

    // ---- observable UI state ----
    val rev = mutableIntStateOf(0)
    @Volatile var glRevision = 0
    var requestRender: (() -> Unit)? = null
    var applyScale: (() -> Unit)? = null
    /** Adaptive quality: called from the GL thread when frames are consistently slow (or fast). */
    fun adjustQuality(delta: Float) {
        val n = (prefs.renderScale + delta).coerceIn(0.5f, 1f); if (Math.abs(n - prefs.renderScale) < 0.01f) return
        prefs.renderScale = n; viewModelScope.launch(Dispatchers.Main) { applyScale?.invoke() }
    }
    /** Asset library: textures found in the other projects on this device. */
    class AssetTex(val projectId: String, val projectName: String, val name: String, val file: File)
    fun otherProjectTextures(): List<AssetTex> = store.list().filter { it.id != projectId }.flatMap { p ->
        runCatching { Json.parse(File(store.dir(p.id), "project.json").readText()).asObj()["textures"].asList().map { it.asObj() }.mapNotNull { t -> val f = store.textureFile(p.id, t["file"].asStr()); if (f.exists()) AssetTex(p.id, p.name, t["name"].asStr("texture"), f) else null } }.getOrDefault(emptyList())
    }
    fun importAssetTexture(a: AssetTex) {
        viewModelScope.launch(Dispatchers.IO) { try { val bytes = a.file.readBytes(); synchronized(ed) { ed.checkpoint("Import texture"); host.importTexture(ed, a.name, bytes, null) }; withContext(Dispatchers.Main) { bump(); toast("Imported ${a.name}") } } catch (e: Exception) { toast("Import failed: ${e.message}") } }
    }
    var tool by mutableStateOf(Tool.SELECT)
    var shade by mutableStateOf(ShadeMode.MATERIAL)
    var editMode by mutableStateOf(EditMode.OBJECT)
    var selectTool by mutableStateOf(SelectTool.TAP)
    var multiSelect by mutableStateOf(false)
    @Volatile var activeAxis = -1
    var drawerOpen by mutableStateOf(false)
    var tab by mutableStateOf(Tab.SCENE)
    var message by mutableStateOf<String?>(null)
    var selRect by mutableStateOf<RectF?>(null)
    var ctxMenu by mutableStateOf<CtxMenu?>(null)
    var showProjects by mutableStateOf(false)
    var showSettings by mutableStateOf(false)
    var recoveryPending by mutableStateOf(false)
    var pendingApproval by mutableStateOf<Approval?>(null)
    var selectedMaterialId by mutableStateOf<String?>(null)
    var selectedTextureId by mutableStateOf<String?>(null)
    var selectedLightId by mutableStateOf<String?>(null)
    val mcpLog = mutableStateListOf<String>()
    var servers by mutableStateOf(prefs.servers)
    var serverTools by mutableStateOf<Map<String, List<McpTool>>>(emptyMap())
    var serverStatus by mutableStateOf<Map<String, String>>(emptyMap())
    var perms by mutableStateOf(ToolCategories.ALL.associate { it.first to prefs.allowed(it.first) })
    var askBeforeEdit by mutableStateOf(prefs.askBeforeEdit)
    var lastExport by mutableStateOf<List<File>>(emptyList())
    var activeOp by mutableStateOf<String?>(null)
    var showAssets by mutableStateOf(false)
    var snap by mutableStateOf(0f)
    var showPrimitive by mutableStateOf(false)
    var uvMode by mutableStateOf(UvMode.ISLAND)
    var uvCorners by mutableStateOf<Set<Pair<Int, Int>>>(emptySet())
    var propEnabled by mutableStateOf(false)
    var propRadius by mutableFloatStateOf(0.5f)
    var propFalloff by mutableStateOf("smooth")
    var mirrorEdit by mutableIntStateOf(-1)
    val collapsed = mutableStateListOf<String>()
    var eyedropper by mutableStateOf<((FloatArray) -> Unit)?>(null)
    var knifeLine by mutableStateOf<FloatArray?>(null)
    var exportPreview by mutableStateOf<ExportPreviewData?>(null)
    var previewBusy by mutableStateOf(false)
    private var lastPaintUv: Vec2? = null; private var lastPaintFace = -1
    val paint = PaintEngine(viewModelScope, { File(store.dir(projectId), "textures") }) { id, w, h -> onPaintSaved(id, w, h) }

    val bridge = BridgeClient(viewModelScope) { tool, args -> bridgeCall(tool, args) }
    val bridgeStatus get() = bridge.status

    init {
        ed.host = host
        val last = prefs.lastProject?.takeIf { File(store.dir(it), "meta.json").exists() }
        if (last != null) openProject(last) else { projectId = store.create("Untitled"); ed.projectName = "Untitled"; ed.dirty = true; bump() }
        recoveryPending = store.hasRecovery(projectId)
        if (prefs.bridgeAuto && prefs.bridgeUrl.isNotBlank()) bridge.connect(prefs.bridgeUrl, prefs.bridgeToken, prefs.bridgeAuth)
        viewModelScope.launch(Dispatchers.IO) { while (true) { delay(20_000); autosaveNow() } }
    }

    // ---- state plumbing ----
    fun bump() { rev.intValue++; glRevision++; requestRender?.invoke() }
    fun toast(m: String) { message = m }

    /** Read editor state for composition (subscribes to changes). */
    fun <T> read(block: Editor.() -> T): T { rev.intValue; return synchronized(ed) { ed.block() } }

    /** Mutate the editor under the lock; user-visible errors become a message. */
    fun <T> edit(block: Editor.() -> T): T? = try { val r = synchronized(ed) { ed.block() }; bump(); r }
        catch (e: ToolError) { toast(e.message ?: "Action failed"); null }
        catch (e: Exception) { toast("Error: ${e.message}"); null }

    fun autosaveNow() { if (!ed.dirty) return; val json = synchronized(ed) { SceneJson.write(ed.scene, ed.selected) }; store.autosave(projectId, json) }

    fun textureStamp(id: String): Long = if (paint.texId == id) paint.version else (textureFile(id)?.lastModified() ?: 0L)
    private fun onPaintSaved(id: String, w: Int, h: Int) {
        synchronized(ed) { val t = ed.scene.textures[id] ?: return; if (t.file != "$id.png" || t.width != w || t.height != h) { ed.scene.textures[id] = TextureAsset(id, t.name, "$id.png", w, h, t.settings) }; ed.dirty = true; ed.touch() }
        viewModelScope.launch(Dispatchers.Main) { bump() }
    }
    fun textureFile(id: String): File? = synchronized(ed) { ed.scene.textures[id]?.let { store.textureFile(projectId, it.file) } }

    // ---- camera ----
    fun focusSelected() {
        val b = synchronized(ed) { val o = ed.selectedObject() ?: return@synchronized null; worldBounds(o) } ?: run { camera.focus(floatArrayOf(0f, 0.6f, 0f), 2f); requestRender?.invoke(); return }
        camera.focus(b.first, b.second); requestRender?.invoke()
    }
    private fun worldBounds(o: SceneObject): Pair<FloatArray, Float>? {
        val bb = o.mesh.bounds() ?: return null; val wm = ed.scene.worldMatrix(o); var mn = Vec3(1e18, 1e18, 1e18); var mx = Vec3(-1e18, -1e18, -1e18)
        for (x in listOf(bb.first.x, bb.second.x)) for (y in listOf(bb.first.y, bb.second.y)) for (z in listOf(bb.first.z, bb.second.z)) {
            val p = Mat.point(wm, Vec3(x, y, z)); mn = Vec3(minOf(mn.x, p.x), minOf(mn.y, p.y), minOf(mn.z, p.z)); mx = Vec3(maxOf(mx.x, p.x), maxOf(mx.y, p.y), maxOf(mx.z, p.z)) }
        val c = (mn + mx) / 2.0; return floatArrayOf(c.x.toFloat(), c.y.toFloat(), c.z.toFloat()) to (mx - mn).length().toFloat().div(2f).coerceAtLeast(0.25f)
    }

    // ---- picking and selection ----
    fun pick(px: Float, py: Float, w: Int, h: Int): Pick? = synchronized(ed) {
        val (o, d) = camera.ray(px, py, w, h) ?: return@synchronized null
        var best: Pick? = null; val sc = ed.scene
        for (ob in sc.objects.values) {
            if (ob.kind != "mesh" || !ob.visible) continue
            val m = if (ob.mesh.f.isEmpty()) Modifiers.evaluate(ob, sc) else ob.mesh
            if (m.f.isEmpty()) continue
            val inv = FloatArray(16); if (!Matrix.invertM(inv, 0, sc.worldMatrix(ob), 0)) continue
            val lo = Mat.point(inv, Vec3(o[0].toDouble(), o[1].toDouble(), o[2].toDouble()))
            val ld0 = Mat.point(inv, Vec3((o[0] + d[0]).toDouble(), (o[1] + d[1]).toDouble(), (o[2] + d[2]).toDouble())); val ld = ld0 - lo
            for (fi in m.f.indices) { val f = m.f[fi]; val v = f.v
                for (k in 1 until v.size - 1) { val r = rayTri(lo, ld, m.p[v[0]], m.p[v[k]], m.p[v[k + 1]]); if (r != null && r[0] > 0 && (best == null || r[0] < best.t)) best = Pick(ob.id, fi, r[0], f.uv[0] * (1 - r[1] - r[2]) + f.uv[k] * r[1] + f.uv[k + 1] * r[2]) } }
        }
        best
    }

    private fun rayTri(o: Vec3, d: Vec3, a: Vec3, b: Vec3, c: Vec3): DoubleArray? {
        val e1 = b - a; val e2 = c - a; val p = d.cross(e2); val det = e1.dot(p); if (abs(det) < 1e-12) return null
        val inv = 1.0 / det; val t0 = o - a; val u = t0.dot(p) * inv; if (u < 0 || u > 1) return null
        val q = t0.cross(e1); val v = d.dot(q) * inv; if (v < 0 || u + v > 1) return null
        return doubleArrayOf(e2.dot(q) * inv, u, v)
    }

    /** Colour under a hit: material base colour multiplied by the base texture when available. */
    fun sampleColor(hit: Pick): FloatArray? = synchronized(ed) {
        val o = ed.scene.objects[hit.objectId] ?: return null; val slot = o.mesh.f.getOrNull(hit.face)?.mat ?: 0
        val m = o.materials.getOrNull(slot)?.let { ed.scene.materials[it] }; val base = m?.baseColor ?: floatArrayOf(0.6f, 0.6f, 0.62f)
        val tid = m?.textures?.get("base"); val uv = hit.uv
        if (tid != null && uv != null) {
            var px: Int? = if (paint.texId == tid) paint.sample(uv.u.toFloat(), uv.v.toFloat()) else null
            if (px == null) textureFile(tid)?.takeIf { it.exists() }?.let { f -> val bm = android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 })
                if (bm != null) { px = bm.getPixel(((uv.u % 1.0 + 1.0) % 1.0 * bm.width).toInt().coerceIn(0, bm.width - 1), ((1.0 - (uv.v % 1.0 + 1.0) % 1.0) * bm.height).toInt().coerceIn(0, bm.height - 1)); bm.recycle() } }
            if (px != null) { val c = px!!; return floatArrayOf(base[0] * (c shr 16 and 255) / 255f, base[1] * (c shr 8 and 255) / 255f, base[2] * (c and 255) / 255f) }
        }
        base
    }

    private fun xray() = shade == ShadeMode.WIRE

    /** Screen positions (px, py, ok) of every vertex of the selected object, honouring back-face rejection unless in wire mode. */
    private fun screenVerts(o: SceneObject, w: Int, h: Int): Array<FloatArray?> {
        val vp = camera.vp(w, h); val wm = ed.scene.worldMatrix(o); val eye = camera.eye(); val vn = if (xray()) null else o.mesh.vertexNormals()
        return Array(o.mesh.p.size) { i ->
            val wp = Mat.point(wm, o.mesh.p[i])
            if (vn != null && !camera.ortho) { val n = Mat.point(wm, o.mesh.p[i] + vn[i]) - wp; if (n.dot(Vec3(eye[0] - wp.x, eye[1] - wp.y, eye[2] - wp.z)) < 0) return@Array null }
            camera.project(floatArrayOf(wp.x.toFloat(), wp.y.toFloat(), wp.z.toFloat()), w, h, vp)
        }
    }

    private fun distToSeg(px: Float, py: Float, a: FloatArray, b: FloatArray): Float {
        val dx = b[0] - a[0]; val dy = b[1] - a[1]; val l2 = dx * dx + dy * dy; val t = if (l2 < 1e-6f) 0f else (((px - a[0]) * dx + (py - a[1]) * dy) / l2).coerceIn(0f, 1f)
        return hypot(px - (a[0] + dx * t), py - (a[1] + dy * t))
    }

    fun tapSelect(px: Float, py: Float, w: Int, h: Int) {
        val hit = pick(px, py, w, h)
        eyedropper?.let { cb -> val c = hit?.let { sampleColor(it) }; eyedropper = null; if (c != null) { cb(c); toast("Color picked") } else toast("Tap on an object to pick its color"); return }
        synchronized(ed) {
            val o = ed.selectedObject()
            if (o != null && editMode != EditMode.OBJECT && editMode != EditMode.FACE && o.kind == "mesh") {
                val sv = screenVerts(o, w, h)
                if (editMode == EditMode.VERTEX) {
                    var best = -1; var bd = 40f
                    for (i in sv.indices) { val s = sv[i] ?: continue; val d = hypot(s[0] - px, s[1] - py); if (d < bd) { bd = d; best = i } }
                    if (best >= 0) { if (!multiSelect) ed.vertSel.clear(); if (!ed.vertSel.add(best) && multiSelect) ed.vertSel.remove(best) }
                    else if (hit != null && hit.objectId != o.id) ed.select(hit.objectId) else if (!multiSelect) ed.vertSel.clear()
                } else {
                    var best = 0L; var bd = 28f; var found = false
                    for (e in o.mesh.edges()) { val a = sv[e[0]] ?: continue; val b = sv[e[1]] ?: continue; val d = distToSeg(px, py, a, b); if (d < bd) { bd = d; best = MeshEdit.key(e[0], e[1]); found = true } }
                    if (found) { if (!multiSelect) ed.edgeSel.clear(); if (!ed.edgeSel.add(best) && multiSelect) ed.edgeSel.remove(best) }
                    else if (hit != null && hit.objectId != o.id) ed.select(hit.objectId) else if (!multiSelect) ed.edgeSel.clear()
                }
            } else if (hit == null) { if (!multiSelect || editMode == EditMode.OBJECT) ed.select(null) }
            else if (editMode == EditMode.FACE && hit.objectId == ed.selected) {
                if (multiSelect) { if (!ed.faceSel.add(hit.face)) ed.faceSel.remove(hit.face) } else { ed.faceSel.clear(); ed.faceSel.add(hit.face) }
            } else ed.select(hit.objectId, if (editMode == EditMode.FACE) listOf(hit.face) else null)
        }
        bump()
    }

    private fun faceScreen(o: SceneObject, fi: Int, w: Int, h: Int, vp: FloatArray, wm: FloatArray): FloatArray? {
        val c = o.mesh.faceCenter(fi); val n = o.mesh.faceNormal(fi); val wc = Mat.point(wm, c)
        val e = camera.eye(); val nw = Mat.point(wm, c + n) - wc
        if (!camera.ortho && nw.dot(Vec3(e[0] - wc.x, e[1] - wc.y, e[2] - wc.z)) < 0) return null // back-facing
        return camera.project(floatArrayOf(wc.x.toFloat(), wc.y.toFloat(), wc.z.toFloat()), w, h, vp)
    }

    fun selectFacesInRect(r: RectF, w: Int, h: Int, add: Boolean) {
        synchronized(ed) {
            val o = ed.selectedObject() ?: return; val vp = camera.vp(w, h); val wm = ed.scene.worldMatrix(o)
            if (!add) ed.clearSelection()
            when (editMode) {
                EditMode.VERTEX -> screenVerts(o, w, h).forEachIndexed { i, s -> if (s != null && r.contains(s[0], s[1])) ed.vertSel.add(i) }
                EditMode.EDGE -> { val sv = screenVerts(o, w, h); for (e in o.mesh.edges()) { val a = sv[e[0]] ?: continue; val b = sv[e[1]] ?: continue; if (r.contains((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)) ed.edgeSel.add(MeshEdit.key(e[0], e[1])) } }
                else -> for (fi in o.mesh.f.indices) { val s = faceScreen(o, fi, w, h, vp, wm) ?: continue; if (r.contains(s[0], s[1])) ed.faceSel.add(fi) }
            }
        }
        bump()
    }

    fun paintFaces(x: Float, y: Float, radius: Float, w: Int, h: Int) {
        synchronized(ed) {
            val o = ed.selectedObject() ?: return; val vp = camera.vp(w, h); val wm = ed.scene.worldMatrix(o)
            when (editMode) {
                EditMode.VERTEX -> screenVerts(o, w, h).forEachIndexed { i, s -> if (s != null && hypot(s[0] - x, s[1] - y) <= radius) ed.vertSel.add(i) }
                EditMode.EDGE -> { val sv = screenVerts(o, w, h); for (e in o.mesh.edges()) { val a = sv[e[0]] ?: continue; val b = sv[e[1]] ?: continue; if (hypot((a[0] + b[0]) / 2 - x, (a[1] + b[1]) / 2 - y) <= radius) ed.edgeSel.add(MeshEdit.key(e[0], e[1])) } }
                else -> for (fi in o.mesh.f.indices) { val s = faceScreen(o, fi, w, h, vp, wm) ?: continue; if (hypot(s[0] - x, s[1] - y) <= radius) ed.faceSel.add(fi) }
            }
        }
        bump()
    }

    fun switchEditMode(m: EditMode) {
        synchronized(ed) { val o = ed.selectedObject(); if (o != null && editMode != EditMode.OBJECT && m != EditMode.OBJECT) ed.convertSelection(o, editMode.key, m.key) }
        editMode = m; bump()
    }

    fun selectAllFaces() { synchronized(ed) { val o = ed.selectedObject() ?: return; ed.clearSelection()
        when (editMode) { EditMode.VERTEX -> ed.vertSel.addAll(o.mesh.p.indices); EditMode.EDGE -> o.mesh.edges().forEach { ed.edgeSel.add(MeshEdit.key(it[0], it[1])) }; else -> ed.faceSel.addAll(o.mesh.f.indices) } }; bump() }
    fun deselectAll() { synchronized(ed) { ed.clearSelection() }; bump() }
    fun invertFaces() { synchronized(ed) { val o = ed.selectedObject() ?: return
        when (editMode) {
            EditMode.VERTEX -> { val cur = ed.vertSel.toSet(); ed.vertSel.clear(); ed.vertSel.addAll(o.mesh.p.indices.filter { it !in cur }) }
            EditMode.EDGE -> { val cur = ed.edgeSel.toSet(); ed.edgeSel.clear(); o.mesh.edges().map { MeshEdit.key(it[0], it[1]) }.filter { it !in cur }.forEach { ed.edgeSel.add(it) } }
            else -> { val cur = ed.faceSel.toSet(); ed.faceSel.clear(); ed.faceSel.addAll(o.mesh.f.indices.filter { it !in cur }) } } }; bump() }
    fun selectLoop(ring: Boolean) { edit { selectedObject()?.let { selectLoop(it, ring) } } }

    // ---- gizmo dragging (one undo step per drag) ----
    fun beginTransformDrag() { synchronized(ed) { ed.checkpoint("Transform") } }
    private fun hasEditSelection(o: SceneObject) = editMode != EditMode.OBJECT && ed.activeVerts(o, editMode.key).isNotEmpty()

    fun dragTransform(axis: Int, tool: Tool, amount: Float) {
        synchronized(ed) {
            val o = ed.selectedObject() ?: return; if (o.locked) return; val t = o.transform
            if (hasEditSelection(o)) {
                val mode = editMode.key; val rad = if (propEnabled) propRadius.toDouble() else 0.0
                fun nz(v: Double) = if (Math.abs(v) < 1e-9) 1e-9 else v
                val wa = if (axis in 0..2) GizmoMath.AXES[axis].let { Vec3(it[0].toDouble(), it[1].toDouble(), it[2].toDouble()) } else Vec3.ZERO
                when (tool) {
                    Tool.MOVE -> if (axis in 0..2) { val l = t.unrotate(wa * amount.toDouble()); ed.moveSelection(o, mode, Vec3(l.x / nz(t.scale.x), l.y / nz(t.scale.y), l.z / nz(t.scale.z)), rad, propFalloff, mirrorEdit) }
                    Tool.ROTATE -> if (axis in 0..2) ed.rotateSelection(o, mode, t.unrotate(wa).normalized(), amount.toDouble(), rad, propFalloff)
                    Tool.SCALE -> { val f = Math.exp(amount.toDouble()); val al = if (axis in 0..2) t.unrotate(wa) else Vec3.ZERO
                        ed.scaleSelection(o, mode, if (axis == 3) Vec3(f, f, f) else Vec3(1 + (f - 1) * Math.abs(al.x), 1 + (f - 1) * Math.abs(al.y), 1 + (f - 1) * Math.abs(al.z)), rad, propFalloff) }
                    else -> {}
                }
            } else {
                when (tool) {
                    Tool.MOVE -> if (axis in 0..2) t.position = t.position.withAxis(axis, t.position.axis(axis) + amount)
                    Tool.ROTATE -> if (axis in 0..2) t.rotation = t.rotation.withAxis(axis, t.rotation.axis(axis) + amount)
                    Tool.SCALE -> { val f = kotlin.math.exp(amount.toDouble()); t.scale = if (axis == 3) Vec3(t.scale.x * f, t.scale.y * f, t.scale.z * f) else t.scale.withAxis(axis, t.scale.axis(axis) * f) }
                    else -> {}
                }
                if (snap > 0f && axis in 0..2) { val q = snap.toDouble(); fun r(v: Double) = Math.round(v / q) * q
                    when (tool) { Tool.MOVE -> t.position = t.position.withAxis(axis, r(t.position.axis(axis))); Tool.ROTATE -> t.rotation = t.rotation.withAxis(axis, r(t.rotation.axis(axis))); else -> {} } }
                ed.touch()
            }
        }
        bump()
    }

    /** World position of the gizmo: the selection centre in edit modes, the object origin otherwise. Safe to call under or outside the lock. */
    fun gizmoOrigin(): FloatArray? = synchronized(ed) {
        val o = ed.selectedObject() ?: return null; val wm = ed.scene.worldMatrix(o)
        if (editMode != EditMode.OBJECT && o.kind == "mesh") { val vs = ed.activeVerts(o, editMode.key); if (vs.isNotEmpty()) { val c = Mat.point(wm, ed.selectionCenter(o, vs)); return floatArrayOf(c.x.toFloat(), c.y.toFloat(), c.z.toFloat()) } }
        floatArrayOf(wm[12], wm[13], wm[14])
    }
    fun selectedOrigin(): FloatArray? = gizmoOrigin()

    // ---- knife: the drawn line plus the camera forms a plane that cuts the mesh ----
    fun applyKnife(x0: Float, y0: Float, x1: Float, y1: Float, w: Int, h: Int) {
        val r0 = camera.ray(x0, y0, w, h) ?: return; val r1 = camera.ray(x1, y1, w, h) ?: return
        edit {
            val o = selectedObject() ?: throw ToolError("Select an object to cut"); val inv = FloatArray(16); if (!Matrix.invertM(inv, 0, scene.worldMatrix(o), 0)) throw ToolError("Object transform is not invertible")
            fun l(v: FloatArray) = Mat.point(inv, Vec3(v[0].toDouble(), v[1].toDouble(), v[2].toDouble()))
            val n0 = l(r0.first); val f0 = l(floatArrayOf(r0.first[0] + r0.second[0], r0.first[1] + r0.second[1], r0.first[2] + r0.second[2])); val n1 = l(r1.first)
            val normal = (f0 - n0).cross(n1 - n0); if (normal.length() < 1e-9) throw ToolError("Draw a longer line")
            val n = bisect(o.id, n0, normal, false, false); vm_toast("Knife cut $n face${if (n == 1) "" else "s"}")
        }
    }
    private fun vm_toast(m: String) { message = m }

    // ---- texture painting ----
    fun paintTargetTexture(): String? = synchronized(ed) { ed.selectedObject()?.let { o -> o.materials.firstOrNull()?.let { ed.scene.materials[it] }?.textures?.get("base") } }
    fun startPainting() {
        val id = paintTargetTexture() ?: run { toast("The selected object has no base color texture. Create a paint texture first."); return }
        viewModelScope.launch(Dispatchers.IO) { paint.open(id, textureFile(id)); withContext(Dispatchers.Main) { if (paint.isOpen) { tool = Tool.PAINT; bump() } else toast("Could not open that texture for painting") } }
    }
    fun stopPainting() { viewModelScope.launch(Dispatchers.IO) { paint.saveNow(); withContext(Dispatchers.Main) { paint.close(); if (tool == Tool.PAINT) tool = Tool.SELECT; bump() } } }
    fun openPaintFor(id: String) { viewModelScope.launch(Dispatchers.IO) { paint.open(id, textureFile(id)); withContext(Dispatchers.Main) { if (paint.isOpen) { tool = Tool.PAINT; tab = Tab.PAINT; bump() } else toast("Could not open that texture for painting") } } }
    fun createPaintTexture(px: Int, fill: Int) {
        val id = edit {
            val o = selectedObject() ?: throw ToolError("Select an object first"); val m = setObjectColor(o.id, floatArrayOf(1f, 1f, 1f))
            val tid = scene.newId("tex"); scene.textures[tid] = TextureAsset(tid, "Paint ${o.name}", "$tid.png", px, px); m.textures["base"] = tid; tid }
        if (id != null) { File(store.dir(projectId), "textures").mkdirs(); viewModelScope.launch(Dispatchers.IO) { paint.openNew(id, px, fill); withContext(Dispatchers.Main) { tool = Tool.PAINT; bump() } } }
    }
    var sculptBrush by mutableStateOf<String?>(null)
    var sculptRadius by mutableStateOf(0.25)
    var sculptStrength by mutableStateOf(0.5)
    var sculptHardness by mutableStateOf(0.0)
    var sculptInvert by mutableStateOf(false)
    var sculptSymmetry by mutableStateOf(setOf<Int>())
    val sculptMasks = HashMap<String, HashMap<Int, Double>>()
    private var stroke: SculptStroke? = null
    private var strokeDepth = 0.0

    private fun localRay(o: SceneObject, x: Float, y: Float, w: Int, h: Int): Pair<Vec3, Vec3>? {
        val (from, dir) = camera.ray(x, y, w, h) ?: return null
        val inv = FloatArray(16); if (!Matrix.invertM(inv, 0, ed.scene.worldMatrix(o), 0)) return null
        val a = Mat.point(inv, Vec3(from[0].toDouble(), from[1].toDouble(), from[2].toDouble()))
        val b = Mat.point(inv, Vec3((from[0] + dir[0]).toDouble(), (from[1] + dir[1]).toDouble(), (from[2] + dir[2]).toDouble()))
        return a to (b - a)
    }

    /** True when a stroke could start here: brush on, finger on the selected, unlocked surface. Changes nothing. */
    fun sculptHit(x: Float, y: Float, w: Int, h: Int): Boolean {
        if (sculptBrush == null) return false
        val hit = pick(x, y, w, h) ?: return false
        return synchronized(ed) { ed.scene.findObject(hit.objectId)?.let { it.id == ed.selected && it.mesh.f.isNotEmpty() && !it.locked } == true }
    }
    var drawMode by mutableStateOf(false)
    private val drawn = ArrayList<Vec3>()
    private var drawnId: String? = null
    fun drawBegin() { drawn.clear(); drawnId = null }
    /** Projects the finger onto the plane through the orbit target that faces the camera. */
    fun drawTo(x: Float, y: Float, w: Int, h: Int) {
        val (o, d) = camera.ray(x, y, w, h) ?: return
        val eye = camera.eye(); val t = Vec3(camera.tx.toDouble(), camera.ty.toDouble(), camera.tz.toDouble())
        val nrm = Vec3(eye[0].toDouble(), eye[1].toDouble(), eye[2].toDouble()) - t
        val from = Vec3(o[0].toDouble(), o[1].toDouble(), o[2].toDouble()); val dir = Vec3(d[0].toDouble(), d[1].toDouble(), d[2].toDouble())
        val den = dir.dot(nrm); if (abs(den) < 1e-9) return
        drawn.add(from + dir * ((t - from).dot(nrm) / den))
        edit { drawnId = drawCurve(drawnId, drawn, nrm.length() * 0.006) }
    }
    fun drawCancel() { if (drawnId != null) edit { undo() }; drawBegin() }
    private fun resetSculpt() { drawMode = false; stroke = null; sculptBrush = null; sculptMasks.clear() }

    /** False when not sculpting or the touch misses the selected mesh, so the camera still works. */
    fun sculptBegin(x: Float, y: Float, w: Int, h: Int): Boolean {
        val brush = sculptBrush ?: return false
        val hit = pick(x, y, w, h) ?: return false
        synchronized(ed) {
            val o = ed.scene.findObject(hit.objectId) ?: return false
            if (o.id != ed.selected || o.mesh.f.isEmpty() || o.locked) return false
            val (a, d) = localRay(o, x, y, w, h) ?: return false
            ed.checkpoint("Sculpt $brush")
            strokeDepth = hit.t
            stroke = SculptStroke(o.mesh, brush, sculptRadius, sculptStrength, sculptHardness, sculptSymmetry,
                sculptMasks.getOrPut(o.id) { HashMap() }, sculptInvert).also { it.move(a + d * hit.t) }
        }
        bump(); return true
    }

    fun sculptMove(x: Float, y: Float, w: Int, h: Int) {
        val s = stroke ?: return
        val hit = if (sculptBrush == "grab") null else pick(x, y, w, h)
        synchronized(ed) {
            val o = ed.scene.findObject(ed.selected ?: return) ?: return
            if (sculptBrush != "grab" && hit?.objectId != o.id) return
            val (a, d) = localRay(o, x, y, w, h) ?: return
            s.move(a + d * (hit?.t ?: strokeDepth))
        }
        bump()
    }

    fun sculptEnd() { stroke = null }

    fun paintBegin() { paint.beginStroke(); lastPaintUv = null; lastPaintFace = -1 }
    fun paintMove(x: Float, y: Float, w: Int, h: Int) {
        if (!paint.isOpen) return
        val hit = pick(x, y, w, h); val uv = hit?.uv; if (hit == null || uv == null || hit.objectId != ed.selected) { lastPaintUv = null; return }
        val bmpW = paint.layers.firstOrNull()?.bmp?.width ?: return; val prev = lastPaintUv
        if (prev != null && lastPaintFace == hit.face) {
            val dist = hypot((uv.u - prev.u) * bmpW, (uv.v - prev.v) * bmpW); val step = max(1f, paint.size * 0.25f); val n = (dist / step).toInt().coerceAtMost(400)
            for (i in 1..max(1, n)) { val t = i.toFloat() / max(1, n); paint.dab((prev.u + (uv.u - prev.u) * t).toFloat(), (prev.v + (uv.v - prev.v) * t).toFloat()) }
        } else paint.dab(uv.u.toFloat(), uv.v.toFloat())
        lastPaintUv = uv; lastPaintFace = hit.face; bump()
    }
    fun paintEnd() { paint.endStroke(); lastPaintUv = null; ed.dirty = true }

    // ---- export preview ----
    fun prepareExportPreview(format: String) {
        previewBusy = true
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val data = synchronized(ed) {
                    val sc = ed.scene; val tex = { id: String -> host.textureBytes(id) }
                    val files: List<ExportFile> = when (format) { "glb" -> listOf(ModelIO.exportGltf(sc, tex, true)); "gltf" -> listOf(ModelIO.exportGltf(sc, tex, false)); else -> ModelIO.exportObj(sc, "scene", tex) }
                    val imported: Scene = when (format) { "obj" -> ModelIO.importObj(String(files.first { it.name.endsWith(".obj") }.bytes), String(files.first { it.name.endsWith(".mtl") }.bytes)); else -> ModelIO.importGltf(files[0].bytes).scene }
                    val lines = ArrayList<Float>(); var verts = 0; var tris = 0
                    for (o in imported.objects.values) { if (o.mesh.f.isEmpty()) continue; val wm = imported.worldMatrix(o); verts += o.mesh.p.size; tris += o.mesh.triangleCount()
                        for (e in o.mesh.edges()) { val a = Mat.point(wm, o.mesh.p[e[0]]); val b = Mat.point(wm, o.mesh.p[e[1]]); lines.addAll(listOf(a.x.toFloat(), a.y.toFloat(), a.z.toFloat(), b.x.toFloat(), b.y.toFloat(), b.z.toFloat())) } }
                    var mn = floatArrayOf(1e9f, 1e9f, 1e9f); var mx = floatArrayOf(-1e9f, -1e9f, -1e9f)
                    for (i in lines.indices step 3) for (k in 0..2) { mn[k] = minOf(mn[k], lines[i + k]); mx[k] = maxOf(mx[k], lines[i + k]) }
                    val c = FloatArray(3) { (mn[it] + mx[it]) / 2 }; val sz = maxOf(mx[0] - mn[0], mx[1] - mn[1], mx[2] - mn[2], 1e-6f)
                    for (i in lines.indices step 3) for (k in 0..2) lines[i + k] = (lines[i + k] - c[k]) / sz * 2f
                    val notes = ArrayList<String>(); notes.add("Modifiers are applied in the exported geometry.")
                    when (format) { "obj" -> { notes.add("OBJ keeps geometry, UVs, normals and material colour; it has no object hierarchy and no metallic/roughness."); notes.add("Texture images are copied next to the file (base color and normal maps).") }
                        else -> { notes.add("glTF keeps geometry, UVs, normals, PBR materials, texture images and the object hierarchy."); notes.add("Texture scale/offset/tiling/rotation are written as KHR_texture_transform for texture slots.") } }
                    if (sc.lights.isNotEmpty()) notes.add("Lights and the environment are not exported.")
                    ExportPreviewData(format, files.map { it.name to it.bytes.size }, verts, tris, sc.materials.size, sc.textures.size, lines.toFloatArray(), notes)
                }
                withContext(Dispatchers.Main) { exportPreview = data; previewBusy = false }
            } catch (e: Exception) { withContext(Dispatchers.Main) { previewBusy = false; toast("Preview failed: ${e.message}") } }
        }
    }

    // ---- projects ----
    fun openProject(id: String, recovery: Boolean = false) {
        try {
            val (sc, sel) = store.load(id, recovery)
            synchronized(ed) { projectId = id; ed.load(sc, sel); resetSculpt(); ed.projectName = store.name(id); ed.dirty = recovery }
            prefs.lastProject = id; selectedMaterialId = null; selectedTextureId = null; bump(); camera.focus(floatArrayOf(0f, 0.6f, 0f), 2f)
        } catch (e: Exception) { toast("Could not open project: ${e.message}") }
    }
    fun newProject(name: String) { autosaveNow(); projectId = store.create(name.ifBlank { "Untitled" }); synchronized(ed) { ed.load(Scene.default(), null); resetSculpt(); ed.projectName = name.ifBlank { "Untitled" }; ed.dirty = true }; prefs.lastProject = projectId; bump() }
    fun saveProject() { viewModelScope.launch(Dispatchers.IO) { try { synchronized(ed) { host.saveProject(ed, null) }; withContext(Dispatchers.Main) { bump(); toast("Saved") } } catch (e: Exception) { toast("Save failed: ${e.message}") } } }
    fun saveAs(name: String) { viewModelScope.launch(Dispatchers.IO) { try {
        val newId = store.create(name); val old = projectId
        File(store.dir(old), "textures").takeIf { it.exists() }?.copyRecursively(File(store.dir(newId), "textures"), true)
        synchronized(ed) { projectId = newId; host.saveProject(ed, name) }; prefs.lastProject = newId; withContext(Dispatchers.Main) { bump(); toast("Saved as $name") } } catch (e: Exception) { toast("Save failed: ${e.message}") } } }
    fun renameProject(id: String, name: String) { store.rename(id, name); if (id == projectId) { ed.projectName = name; bump() }; bump() }
    fun duplicateProject(id: String) { store.duplicate(id); bump() }
    fun deleteProject(id: String) { store.delete(id); if (id == projectId) newProject("Untitled"); bump() }
    fun restoreRecovery() { openProject(projectId, recovery = true); recoveryPending = false }
    fun discardRecovery() { File(store.dir(projectId), "autosave.json").delete(); recoveryPending = false }

    // ---- import / export ----
    fun importModel(uri: Uri, fileName: String) {
        viewModelScope.launch(Dispatchers.IO) { try {
            val bytes = getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            val ext = fileName.substringAfterLast('.', "").lowercase()
            synchronized(ed) {
                when (ext) {
                    "glb", "gltf" -> { val imp = ModelIO.importGltf(bytes); val before = ed.scene.materials.keys.toSet(); val map = ed.mergeScene(imp.scene)
                        for ((oldMat, imgIdx) in imp.baseColorImage) { val nm = map[oldMat] ?: continue; val img = imp.images[imgIdx]
                            if (img.bytes.isNotEmpty()) runCatching { val t = host.importTexture(ed, img.name, img.bytes, null); ed.scene.materials[nm]?.textures?.set("base", t.id) } }
                        check(before.size <= ed.scene.materials.size) }
                    "obj" -> { val text = String(bytes); ed.mergeScene(ModelIO.importObj(text, null, fileName.substringBeforeLast('.'))) }
                    else -> throw ToolError("Unsupported model format .$ext (use .glb, .gltf or .obj)")
                }
            }
            withContext(Dispatchers.Main) { bump(); toast("Imported $fileName") }
        } catch (e: ToolError) { toast(e.message ?: "Import failed") } catch (e: Exception) { toast("Import failed: ${e.message}") } }
    }

    fun importTexture(uri: Uri, name: String) {
        viewModelScope.launch(Dispatchers.IO) { try {
            val bytes = getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            if (bytes.size > 20_000_000) throw ToolError("Texture larger than 20 MB")
            val t = synchronized(ed) { ed.checkpoint("Import texture"); host.importTexture(ed, name.substringBeforeLast('.'), bytes, null) }
            selectedTextureId = t.id; withContext(Dispatchers.Main) { bump() }
        } catch (e: ToolError) { toast(e.message ?: "Import failed") } catch (e: Exception) { toast("Import failed: ${e.message}") } }
    }

    fun export(format: String) {
        viewModelScope.launch(Dispatchers.IO) { try {
            val r = synchronized(ed) { host.export(ed, format, null) }
            lastExport = r["files"].asList().map { File(it.asStr()) }
            withContext(Dispatchers.Main) { toast("Exported ${lastExport.size} file(s) to ${r["folder"]}") }
        } catch (e: Exception) { toast("Export failed: ${e.message}") } }
    }

    fun replaceTexture(id: String, uri: Uri, name: String) {
        viewModelScope.launch(Dispatchers.IO) { try {
            val bytes = getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            synchronized(ed) { ed.checkpoint("Replace texture"); val old = ed.texture(id); val n = host.importTexture(ed, name, bytes, null)
                ed.scene.textures.remove(n.id); ed.scene.textures[id] = TextureAsset(id, old.name, n.file, n.width, n.height, old.settings) }
            withContext(Dispatchers.Main) { bump() }
        } catch (e: Exception) { toast("Replace failed: ${e.message}") } }
    }
    fun deleteTexture(id: String) { val f = textureFile(id); edit { removeTexture(id) }; f?.delete(); if (selectedTextureId == id) selectedTextureId = null }

    // ---- material library ----
    fun saveToLibrary(matId: String) { val m = ed.scene.materials[matId] ?: return
        prefs.materialLibrary = prefs.materialLibrary.filter { it["name"] != m.name } + mapOf("name" to m.name, "color" to Colors.hex(m.baseColor), "metallic" to m.metallic.toDouble(), "roughness" to m.roughness.toDouble(),
            "opacity" to m.opacity.toDouble(), "emission" to Colors.hex(m.emission), "emissionStrength" to m.emissionStrength.toDouble()); toast("Saved to library") }
    fun addFromLibrary(e: JObj) { edit { val m = createMaterial(e["name"].asStr("Material"), Colors.parse(e["color"])); m.metallic = e["metallic"].asDouble().toFloat(); m.roughness = e["roughness"].asDouble(0.5).toFloat()
        m.opacity = e["opacity"].asDouble(1.0).toFloat(); m.emission = Colors.parse(e["emission"]); m.emissionStrength = e["emissionStrength"].asDouble().toFloat(); selectedMaterialId = m.id } }

    // ---- MCP ----
    fun saveServers(l: List<McpServerConfig>) { prefs.servers = l; servers = l }
    fun connectServer(s: McpServerConfig) {
        serverStatus = serverStatus + (s.id to "Connecting…")
        viewModelScope.launch(Dispatchers.IO) {
            try { val c = McpClient(s); c.connect(); val t = c.listTools()
                withContext(Dispatchers.Main) { serverTools = serverTools + (s.id to t); serverStatus = serverStatus + (s.id to "Connected to ${c.serverName} (${t.size} tools)") }
            } catch (e: Exception) { withContext(Dispatchers.Main) { serverStatus = serverStatus + (s.id to "Error: ${e.message}") } }
        }
    }
    fun disconnectServer(s: McpServerConfig) { serverTools = serverTools - s.id; serverStatus = serverStatus + (s.id to "Disconnected") }
    suspend fun executeRemoteTool(s: McpServerConfig, tool: String, argsJson: String): String = withContext(Dispatchers.IO) {
        try { val args = Json.parse(argsJson.ifBlank { "{}" }).asObj(); val c = McpClient(s); c.connect(); val (text, err) = c.callTool(tool, args); (if (err) "Error: " else "") + text } catch (e: Exception) { "Error: ${e.message}" }
    }
    fun setPerm(cat: String, v: Boolean) { prefs.setAllowed(cat, v); perms = perms + (cat to v) }
    fun setAsk(v: Boolean) { prefs.askBeforeEdit = v; askBeforeEdit = v }
    fun connectBridge(url: String, token: String, mode: AuthMode) { prefs.bridgeUrl = url; prefs.bridgeToken = token; prefs.bridgeAuth = mode; prefs.bridgeAuto = true; bridge.connect(url, token, mode) }
    fun disconnectBridge() { prefs.bridgeAuto = false; bridge.disconnect() }

    private fun log(m: String) { viewModelScope.launch(Dispatchers.Main) { mcpLog.add(0, m); while (mcpLog.size > 60) mcpLog.removeAt(mcpLog.size - 1) } }

    private suspend fun bridgeCall(tool: String, args: JObj): JObj {
        if (tool !in ToolDispatcher.NAMES) { log("✗ $tool (unknown)"); return mapOf("ok" to false, "error" to "Unknown tool '$tool'") }
        val cat = ToolCategories.of(tool)
        if (!prefs.allowed(cat)) { log("✗ $tool blocked (permission: $cat)"); return mapOf("ok" to false, "error" to "Blocked: the user has not allowed '$cat' tools for external AI. Enable it in Forge3D Studio > MCP > Permissions.") }
        if (cat != "read" && prefs.askBeforeEdit) {
            val d = CompletableDeferred<Boolean>()
            withContext(Dispatchers.Main) { pendingApproval = Approval(tool, Json.stringify(args).take(300), d) }
            val ok = withTimeoutOrNull(60_000) { d.await() } ?: false
            withContext(Dispatchers.Main) { pendingApproval = null }
            if (!ok) { log("✗ $tool declined"); return mapOf("ok" to false, "error" to "The user declined this action.") }
        }
        val r = synchronized(ed) { dispatcher.call(tool, args) }
        withContext(Dispatchers.Main) { bump() }
        log((if (r["ok"] == true) "✓ " else "✗ ") + tool)
        return r
    }

    override fun onCleared() { bridge.disconnect(); autosaveNow() }
}

