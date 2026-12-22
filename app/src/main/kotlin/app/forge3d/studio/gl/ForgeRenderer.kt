package app.forge3d.studio.gl

import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import app.forge3d.studio.ui.EditMode
import app.forge3d.studio.ui.EditorViewModel
import app.forge3d.studio.ui.ShadeMode
import app.forge3d.studio.ui.Tool
import forge3d.core.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

private fun fb(a: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(a).also { it.position(0) }

class GpuMesh(val vbo: Int, val slots: List<IntArray>, val edgeVbo: Int, val edgeVerts: Int, val hash: Long) {
    fun delete() { GLES30.glDeleteBuffers(2, intArrayOf(vbo, edgeVbo), 0) }
    companion object {
        fun upload(rd: RenderData, edges: FloatArray, hash: Long): GpuMesh {
            val n = rd.pos.size / 3; val d = FloatArray(n * 8)
            for (i in 0 until n) {
                System.arraycopy(rd.pos, i * 3, d, i * 8, 3); System.arraycopy(rd.nrm, i * 3, d, i * 8 + 3, 3); System.arraycopy(rd.uv, i * 2, d, i * 8 + 6, 2)
            }
            val ids = IntArray(2); GLES30.glGenBuffers(2, ids, 0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0]); GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, d.size * 4, fb(d), GLES30.GL_STATIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[1]); GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, edges.size * 4, fb(edges), GLES30.GL_STATIC_DRAW)
            return GpuMesh(ids[0], rd.slots, ids[1], edges.size / 3, hash)
        }
    }
}

private class MatSnap(val color: FloatArray, val metal: Float, val rough: Float, val spec: Float, val opacity: Float, val emit: FloatArray, val tex: Map<String, String>)
private class DrawObj(val id: String, val model: FloatArray, val gpu: GpuMesh, val mats: List<MatSnap?>, val selected: Boolean)
private class LightSnap(val type: Int, val pos: FloatArray, val dir: FloatArray, val color: FloatArray, val range: Float, val cosA: Float, val angle: Float, val size: Float)
private class TexInfo(val gl: Int, var filter: String, val stamp: Long)

class ForgeRenderer(private val vm: EditorViewModel) : GLSurfaceView.Renderer {
    @Volatile var width = 1; @Volatile var height = 1
    private var lit = 0; private var flat = 0; private var outline = 0
    private var cubeVbo = 0; private var gridVbo = 0; private var gridMinor = 0; private var gridMajor = 0
    private var dynVbo = 0
    private val meshes = HashMap<String, GpuMesh>()
    private val textures = HashMap<String, TexInfo>()
    private val texSettings = HashMap<String, TexSettings>()
    private var lastRev = -1
    private var frame: List<DrawObj> = emptyList()
    private var lights: List<LightSnap> = emptyList()
    private var lightMarks = FloatArray(0)
    private var bg = floatArrayOf(0.07f, 0.075f, 0.09f); private var ambient = 0.35f; private var showGrid = true
    private var selOrigin: FloatArray? = null
    private var selModel: FloatArray? = null
    private var selFaceTris = FloatArray(0); private var selFaceEdges = FloatArray(0)
    private var selVertPts = FloatArray(0); private var allVertPts = FloatArray(0); private var selEdgeLines = FloatArray(0)
    private var shadowFbo = 0; private var shadowTex = 0; private var depthProg = 0; private var groundProg = 0; private var groundVbo = 0
    private val shadowSize = 2048
    private var shadowsOn = false; private var shadowIdx = -1; private var sceneCenter = floatArrayOf(0f, 0f, 0f); private var sceneRadius = 3f
    private val lightVP = FloatArray(16)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // The GL context was (re)created: every GPU handle is invalid.
        meshes.clear(); textures.clear(); lastRev = -1
        lit = Shaders.program(Shaders.LIT_VS, Shaders.LIT_FS); flat = Shaders.program(Shaders.FLAT_VS, Shaders.FLAT_FS); outline = Shaders.program(Shaders.LIT_VS, Shaders.FLAT_FS)
        depthProg = Shaders.program(Shaders.DEPTH_VS, Shaders.DEPTH_FS); groundProg = Shaders.program(Shaders.GROUND_VS, Shaders.GROUND_FS)
        val ids = IntArray(4); GLES30.glGenBuffers(4, ids, 0); cubeVbo = ids[0]; gridVbo = ids[1]; dynVbo = ids[2]; groundVbo = ids[3]
        val gq = floatArrayOf(-30f, 0.002f, -30f, 30f, 0.002f, -30f, 30f, 0.002f, 30f, -30f, 0.002f, -30f, 30f, 0.002f, 30f, -30f, 0.002f, 30f)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, groundVbo); GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, gq.size * 4, fb(gq), GLES30.GL_STATIC_DRAW)
        val tx = IntArray(1); GLES30.glGenTextures(1, tx, 0); shadowTex = tx[0]; GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24, shadowSize, shadowSize, 0, GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR); GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE); GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_COMPARE_MODE, GLES30.GL_COMPARE_REF_TO_TEXTURE); GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_COMPARE_FUNC, GLES30.GL_LEQUAL)
        val fo = IntArray(1); GLES30.glGenFramebuffers(1, fo, 0); shadowFbo = fo[0]; GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, shadowTex, 0)
        GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0); GLES30.glReadBuffer(GLES30.GL_NONE); GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        val c = floatArrayOf(-.5f, -.5f, -.5f, .5f, -.5f, -.5f, .5f, .5f, -.5f, -.5f, -.5f, -.5f, .5f, .5f, -.5f, -.5f, .5f, -.5f,
            -.5f, -.5f, .5f, .5f, .5f, .5f, .5f, -.5f, .5f, -.5f, -.5f, .5f, -.5f, .5f, .5f, .5f, .5f, .5f,
            -.5f, -.5f, -.5f, -.5f, .5f, .5f, -.5f, .5f, -.5f, -.5f, -.5f, -.5f, -.5f, .5f, -.5f, .5f, .5f,
            .5f, -.5f, -.5f, .5f, .5f, -.5f, .5f, .5f, .5f, .5f, -.5f, -.5f, .5f, .5f, .5f, .5f, -.5f, .5f,
            -.5f, -.5f, -.5f, .5f, -.5f, .5f, .5f, -.5f, -.5f, -.5f, -.5f, -.5f, -.5f, -.5f, .5f, .5f, -.5f, .5f,
            -.5f, .5f, -.5f, .5f, .5f, -.5f, .5f, .5f, .5f, -.5f, .5f, -.5f, .5f, .5f, .5f, -.5f, .5f, .5f)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, cubeVbo); GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, c.size * 4, fb(c), GLES30.GL_STATIC_DRAW)
        val minor = ArrayList<Float>(); val major = ArrayList<Float>(); val half = 20
        for (i in -half..half) { if (i == 0) continue; val t = if (i % 5 == 0) major else minor
            t.addAll(listOf(i.toFloat(), 0f, -half.toFloat(), i.toFloat(), 0f, half.toFloat(), -half.toFloat(), 0f, i.toFloat(), half.toFloat(), 0f, i.toFloat())) }
        val axes = floatArrayOf(-half.toFloat(), 0f, 0f, half.toFloat(), 0f, 0f, 0f, 0f, -half.toFloat(), 0f, 0f, half.toFloat())
        val all = minor.toFloatArray() + major.toFloatArray() + axes; gridMinor = minor.size / 3; gridMajor = major.size / 3
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gridVbo); GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, all.size * 4, fb(all), GLES30.GL_STATIC_DRAW)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST); GLES30.glDepthFunc(GLES30.GL_LEQUAL)
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) { width = w; height = h; GLES30.glViewport(0, 0, w, h) }

    private fun signature(o: SceneObject, sc: Scene): Long {
        var h = 1469598103934665603L
        fun mix(v: Long) { h = (h xor v) * 1099511628211L }
        mix(o.mesh.p.size.toLong()); mix(o.mesh.f.size.toLong()); mix(if (o.smooth) 1 else 0)
        for (p in o.mesh.p) { mix(p.x.toBits()); mix(p.y.toBits()); mix(p.z.toBits()) }
        for (f in o.mesh.f) { mix(f.mat.toLong()); for (k in f.v.indices) { mix(f.v[k].toLong()); mix(f.uv[k].u.toBits()); mix(f.uv[k].v.toBits()) } }
        for (m in o.modifiers) { mix(m.type.hashCode().toLong()); mix(if (m.enabled) 1 else 0); mix(m.params.toString().hashCode().toLong())
            for (key in listOf("operand", "operand2", "operand3")) sc.findObject(m.params[key].asStr())?.let { it.modifiers.forEach { om -> mix(if (om.enabled) 1 else 0); mix(om.params.toString().hashCode().toLong()) }; it.mesh.p.forEach { q -> mix(q.hashCode().toLong()) }; mix(it.transform.toMatrix().contentHashCode().toLong()) } }
        if (o.modifiers.any { "operand" in it.params }) mix(o.transform.toMatrix().contentHashCode().toLong())
        return h
    }

    private fun effectiveVisible(sc: Scene, o: SceneObject): Boolean {
        var c: SceneObject? = o; var guard = 0
        while (c != null && guard++ < 64) { if (!c.visible || sc.collections[c.collection ?: ""]?.visible == false) return false; c = c.parent?.let { sc.objects[it] } }
        return true
    }

    private fun sync() {
        val rev = vm.glRevision; if (rev == lastRev) return
        synchronized(vm.ed) {
            val ed = vm.ed; val sc = ed.scene; val alive = HashSet<String>(); val out = ArrayList<DrawObj>(); val needTex = HashSet<String>()
            for (o in sc.objects.values) {
                if (o.kind != "mesh" || (o.mesh.f.isEmpty() && o.modifiers.isEmpty()) || !effectiveVisible(sc, o)) continue
                alive.add(o.id); val h = signature(o, sc); var g = meshes[o.id]
                if (g == null || g.hash != h) {
                    g?.delete()
                    val m = try { Modifiers.evaluate(o, sc) } catch (e: Exception) { o.mesh }
                    val ev = m.edges(); val ea = FloatArray(ev.size * 6)
                    for ((i, e) in ev.withIndex()) { val a = m.p[e[0]]; val b = m.p[e[1]]; ea[i * 6] = a.x.toFloat(); ea[i * 6 + 1] = a.y.toFloat(); ea[i * 6 + 2] = a.z.toFloat(); ea[i * 6 + 3] = b.x.toFloat(); ea[i * 6 + 4] = b.y.toFloat(); ea[i * 6 + 5] = b.z.toFloat() }
                    g = GpuMesh.upload(m.build(o.smooth), ea, h); meshes[o.id] = g
                }
                val mats = o.materials.map { id -> sc.materials[id]?.let { m ->
                    m.textures.values.forEach { needTex.add(it) }
                    MatSnap(m.baseColor.copyOf(), m.metallic, m.roughness, m.specular, m.opacity, FloatArray(3) { m.emission[it] * m.emissionStrength }, HashMap(m.textures)) } }
                out.add(DrawObj(o.id, sc.worldMatrix(o), g, mats, o.id == ed.selected))
            }
            for (k in meshes.keys.toList()) if (k !in alive) { meshes.remove(k)?.delete() }
            // free textures that no material uses any more
            for (k in textures.keys.toList()) if (k !in needTex || textures[k]!!.stamp != vm.textureStamp(k)) { GLES30.glDeleteTextures(1, intArrayOf(textures.remove(k)!!.gl), 0) }
            texSettings.clear(); for (id in needTex) sc.textures[id]?.let { texSettings[id] = it.settings.let { s -> TexSettings(s.scale, s.rotation, s.offset, s.tiling, s.filter) } }
            frame = out
            lights = sc.lights.values.filter { it.visible }.take(4).map { l ->
                val rot = Transform(Vec3.ZERO, l.rotation, Vec3.ONE).rotate(Vec3(0.0, 0.0, -1.0)); val k = if (l.type == "directional") Math.PI else Math.PI * 12.0
                LightSnap(when (l.type) { "directional" -> 0; "spot" -> 2; "area" -> 3; else -> 1 }, floatArrayOf(l.position.x.toFloat(), l.position.y.toFloat(), l.position.z.toFloat()),
                    floatArrayOf(rot.x.toFloat(), rot.y.toFloat(), rot.z.toFloat()), FloatArray(3) { (l.color[it] * l.intensity * k).toFloat() }, l.range.toFloat(), cos(Math.toRadians(l.angle / 2)).toFloat(), l.angle.toFloat(), (l.angle / 20.0).toFloat().coerceIn(0.05f, 3f))
            }
            val marks = ArrayList<Float>(); for (l in sc.lights.values) { val p = l.position; val s = 0.18f
                marks.addAll(listOf(p.x.toFloat() - s, p.y.toFloat(), p.z.toFloat(), p.x.toFloat() + s, p.y.toFloat(), p.z.toFloat(), p.x.toFloat(), p.y.toFloat() - s, p.z.toFloat(), p.x.toFloat(), p.y.toFloat() + s, p.z.toFloat(),
                    p.x.toFloat(), p.y.toFloat(), p.z.toFloat() - s, p.x.toFloat(), p.y.toFloat(), p.z.toFloat() + s)) }
            lightMarks = marks.toFloatArray()
            bg = sc.env.background.copyOf(); ambient = sc.env.ambient; showGrid = sc.env.ground
            var bmin = floatArrayOf(1e9f, 1e9f, 1e9f); var bmax = floatArrayOf(-1e9f, -1e9f, -1e9f); var any = false
            for (o in sc.objects.values) if (o.kind == "mesh" && alive.contains(o.id)) ed.worldBounds(o)?.let { (a, b) -> any = true
                bmin = floatArrayOf(minOf(bmin[0], a.x.toFloat()), minOf(bmin[1], a.y.toFloat()), minOf(bmin[2], a.z.toFloat())); bmax = floatArrayOf(maxOf(bmax[0], b.x.toFloat()), maxOf(bmax[1], b.y.toFloat()), maxOf(bmax[2], b.z.toFloat())) }
            if (any) { sceneCenter = floatArrayOf((bmin[0] + bmax[0]) / 2, (bmin[1] + bmax[1]) / 2, (bmin[2] + bmax[2]) / 2); sceneRadius = maxOf(1.5f, 0.5f * Math.sqrt(((bmax[0] - bmin[0]) * (bmax[0] - bmin[0]) + (bmax[1] - bmin[1]) * (bmax[1] - bmin[1]) + (bmax[2] - bmin[2]) * (bmax[2] - bmin[2])).toDouble()).toFloat()) }
            shadowIdx = lights.indexOfFirst { it.type == 0 || it.type == 2 }; shadowsOn = sc.env.shadows && shadowIdx >= 0
            val sel = ed.selectedObject(); selOrigin = null; selModel = null; selFaceTris = FloatArray(0); selFaceEdges = FloatArray(0); selVertPts = FloatArray(0); allVertPts = FloatArray(0); selEdgeLines = FloatArray(0)
            if (sel != null && sel.kind == "mesh") {
                val wm = sc.worldMatrix(sel); selModel = wm; selOrigin = vm.gizmoOrigin()
                if (vm.editMode == EditMode.VERTEX || vm.editMode == EditMode.EDGE) {
                    val m = sel.mesh; if (m.p.size <= 40000) { val a = FloatArray(m.p.size * 3); for ((i, p) in m.p.withIndex()) { a[i * 3] = p.x.toFloat(); a[i * 3 + 1] = p.y.toFloat(); a[i * 3 + 2] = p.z.toFloat() }; allVertPts = a }
                    val vs = ed.vertSel.filter { it < m.p.size }; selVertPts = FloatArray(vs.size * 3).also { for ((i, v) in vs.withIndex()) { it[i * 3] = m.p[v].x.toFloat(); it[i * 3 + 1] = m.p[v].y.toFloat(); it[i * 3 + 2] = m.p[v].z.toFloat() } }
                    val es = ed.edgeSel.filter { MeshEdit.eb(it) < m.p.size }; selEdgeLines = FloatArray(es.size * 6).also { for ((i, e) in es.withIndex()) { val a = m.p[MeshEdit.ea(e)]; val b = m.p[MeshEdit.eb(e)]; it[i * 6] = a.x.toFloat(); it[i * 6 + 1] = a.y.toFloat(); it[i * 6 + 2] = a.z.toFloat(); it[i * 6 + 3] = b.x.toFloat(); it[i * 6 + 4] = b.y.toFloat(); it[i * 6 + 5] = b.z.toFloat() } }
                }
                if (ed.faceSel.isNotEmpty() && vm.editMode == EditMode.FACE) {
                    val tris = ArrayList<Float>(); val edges = ArrayList<Float>()
                    for (fi in ed.faceSel) { val f = sel.mesh.f.getOrNull(fi) ?: continue
                        for (k in 1 until f.v.size - 1) for (c in intArrayOf(0, k, k + 1)) { val p = sel.mesh.p[f.v[c]]; tris.add(p.x.toFloat()); tris.add(p.y.toFloat()); tris.add(p.z.toFloat()) }
                        for (k in f.v.indices) { for (c in intArrayOf(k, (k + 1) % f.v.size)) { val p = sel.mesh.p[f.v[c]]; edges.add(p.x.toFloat()); edges.add(p.y.toFloat()); edges.add(p.z.toFloat()) } } }
                    selFaceTris = tris.toFloatArray(); selFaceEdges = edges.toFloatArray()
                }
            }
        }
        lastRev = rev
    }

    private fun loadTexture(id: String): TexInfo? {
        textures[id]?.let { return it }
        val stamp = vm.textureStamp(id)
        val live = vm.paint.liveBitmap(id)
        val bmp = live ?: run {
            val f = vm.textureFile(id) ?: return null; if (!f.exists()) return null
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.path, o)
            var s = 1; while (o.outWidth / s > 2048 || o.outHeight / s > 2048) s *= 2
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        }
        val ids = IntArray(1); GLES30.glGenTextures(1, ids, 0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0); GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D); bmp.recycle()
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT); GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        return TexInfo(ids[0], "", stamp).also { textures[id] = it }
    }

    private fun applyFilter(t: TexInfo, filter: String) {
        if (t.filter == filter) return; t.filter = filter
        val (mn, mg) = when (filter) { "nearest" -> GLES30.GL_NEAREST to GLES30.GL_NEAREST; "trilinear" -> GLES30.GL_LINEAR_MIPMAP_LINEAR to GLES30.GL_LINEAR; else -> GLES30.GL_LINEAR_MIPMAP_NEAREST to GLES30.GL_LINEAR }
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, mn); GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, mg)
    }

    private fun srgbToLinear(c: FloatArray) = FloatArray(3) { Math.pow(c[it].toDouble(), 2.2).toFloat() }

    private fun drawFlat(vp: FloatArray, model: FloatArray?, vbo: Int, mode: Int, first: Int, count: Int, color: FloatArray, pointSize: Float = 1f) {
        if (count <= 0) return
        val mvp = FloatArray(16); if (model != null) Matrix.multiplyMM(mvp, 0, vp, 0, model, 0) else System.arraycopy(vp, 0, mvp, 0, 16)
        GLES30.glUseProgram(flat); GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(flat, "uMVP"), 1, false, mvp, 0)
        GLES30.glUniform4fv(GLES30.glGetUniformLocation(flat, "uColor"), 1, color, 0); GLES30.glUniform1f(GLES30.glGetUniformLocation(flat, "uPointSize"), pointSize)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo); GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0)
        GLES30.glDrawArrays(mode, first, count)
    }

    private fun drawDynamic(vp: FloatArray, model: FloatArray?, data: FloatArray, mode: Int, color: FloatArray, pointSize: Float = 1f) {
        if (data.isEmpty()) return
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, dynVbo); GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fb(data), GLES30.GL_STREAM_DRAW)
        drawFlat(vp, model, dynVbo, mode, 0, data.size / 3, color, pointSize)
    }

    private fun drawBox(vp: FloatArray, center: FloatArray, size: FloatArray, color: FloatArray) {
        val m = FloatArray(16); Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, center[0], center[1], center[2]); Matrix.scaleM(m, 0, size[0], size[1], size[2])
        drawFlat(vp, m, cubeVbo, GLES30.GL_TRIANGLES, 0, 36, color)
    }

    private fun drawLit(o: DrawObj, vp: FloatArray, eye: FloatArray, clay: Boolean, transparentPass: Boolean) {
        GLES30.glUseProgram(lit); val g = o.gpu
        fun u(n: String) = GLES30.glGetUniformLocation(lit, n)
        GLES30.glUniformMatrix4fv(u("uVP"), 1, false, vp, 0); GLES30.glUniformMatrix4fv(u("uModel"), 1, false, o.model, 0)
        val inv = FloatArray(16); val nm = FloatArray(9)
        if (Matrix.invertM(inv, 0, o.model, 0)) { val t = FloatArray(16); Matrix.transposeM(t, 0, inv, 0); for (r in 0..2) for (c in 0..2) nm[c * 3 + r] = t[c * 4 + r] } else { nm[0] = 1f; nm[4] = 1f; nm[8] = 1f }
        GLES30.glUniformMatrix3fv(u("uNrmM"), 1, false, nm, 0); GLES30.glUniform1f(u("uOutline"), 0f)
        GLES30.glUniform3fv(u("uCam"), 1, eye, 0); GLES30.glUniform1i(u("uClay"), if (clay) 1 else 0)
        val a = ambient * 0.9f; GLES30.glUniform3f(u("uAmb"), a, a, a * 1.1f)
        GLES30.glUniform1i(u("uNL"), lights.size)
        val lp = FloatArray(16); val lc = FloatArray(12); val ld = FloatArray(16); val lr = FloatArray(4)
        lights.forEachIndexed { i, l -> lp[i * 4] = l.pos[0]; lp[i * 4 + 1] = l.pos[1]; lp[i * 4 + 2] = l.pos[2]; lp[i * 4 + 3] = l.type.toFloat()
            lc[i * 3] = l.color[0]; lc[i * 3 + 1] = l.color[1]; lc[i * 3 + 2] = l.color[2]; ld[i * 4] = l.dir[0]; ld[i * 4 + 1] = l.dir[1]; ld[i * 4 + 2] = l.dir[2]; ld[i * 4 + 3] = if (l.type == 3) l.size else l.cosA; lr[i] = l.range }
        GLES30.glUniform4fv(u("uLP"), 4, lp, 0); GLES30.glUniform3fv(u("uLC"), 4, lc, 0); GLES30.glUniform4fv(u("uLD"), 4, ld, 0); GLES30.glUniform1fv(u("uLR"), 4, lr, 0)
        for ((i, n) in listOf("uBase", "uRoughT", "uMetalT", "uNormalT", "uAoT", "uShadow").withIndex()) GLES30.glUniform1i(u(n), i)
        GLES30.glUniform1i(u("uShadowOn"), if (shadowsOn) 1 else 0); GLES30.glUniform1i(u("uShadowIdx"), shadowIdx); GLES30.glUniformMatrix4fv(u("uLightVP"), 1, false, lightVP, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE5); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex); GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, g.vbo)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 32, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 32, 12)
        GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, 32, 24)
        for (slot in g.slots) {
            val m = o.mats.getOrNull(slot[0]); val transparent = !clay && m != null && m.opacity < 0.999f
            if (transparent != transparentPass) continue
            val col = srgbToLinear(m?.color ?: floatArrayOf(0.6f, 0.6f, 0.62f))
            GLES30.glUniform3fv(u("uColor"), 1, col, 0); GLES30.glUniform1f(u("uSpec"), m?.spec ?: 0.5f); GLES30.glUniform1f(u("uMetal"), m?.metal ?: 0f); GLES30.glUniform1f(u("uRough"), m?.rough ?: 0.5f)
            GLES30.glUniform1f(u("uOpacity"), if (clay) 1f else m?.opacity ?: 1f); GLES30.glUniform3fv(u("uEmit"), 1, if (clay) floatArrayOf(0f, 0f, 0f) else m?.emit ?: floatArrayOf(0f, 0f, 0f), 0)
            var has = 0; var uvt = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
            if (!clay && m != null) {
                val chans = listOf("base" to 1, "roughness" to 2, "metallic" to 4, "normal" to 8, "ao" to 16)
                for ((ci, ch) in chans.withIndex()) { val tid = m.tex[ch.first] ?: continue; val t = loadTexture(tid) ?: continue
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + ci); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t.gl); applyFilter(t, texSettings[tid]?.filter ?: "linear"); has = has or ch.second }
                val s = m.tex["base"]?.let { texSettings[it] } ?: m.tex.values.firstNotNullOfOrNull { texSettings[it] }
                if (s != null) { val r = Math.toRadians(s.rotation); val sx = (s.scale.u * s.tiling.u).toFloat(); val sy = (s.scale.v * s.tiling.v).toFloat(); val c = cos(r).toFloat(); val sn = sin(r).toFloat()
                    uvt = floatArrayOf(c * sx, sn * sx, 0f, -sn * sy, c * sy, 0f, s.offset.u.toFloat(), s.offset.v.toFloat(), 1f) }
            }
            GLES30.glUniform1i(u("uHas"), has); GLES30.glUniformMatrix3fv(u("uUvT"), 1, false, uvt, 0)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, slot[1] * 3, slot[2] * 3)
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    private fun drawOutline(o: DrawObj, vp: FloatArray, width: Float) {
        GLES30.glUseProgram(outline); val g = o.gpu; fun u(n: String) = GLES30.glGetUniformLocation(outline, n)
        GLES30.glUniformMatrix4fv(u("uVP"), 1, false, vp, 0); GLES30.glUniformMatrix4fv(u("uModel"), 1, false, o.model, 0)
        val inv = FloatArray(16); val nm = FloatArray(9); Matrix.invertM(inv, 0, o.model, 0); val t = FloatArray(16); Matrix.transposeM(t, 0, inv, 0); for (r in 0..2) for (c in 0..2) nm[c * 3 + r] = t[c * 4 + r]
        GLES30.glUniformMatrix3fv(u("uNrmM"), 1, false, nm, 0); GLES30.glUniform1f(u("uOutline"), width); GLES30.glUniform4f(u("uColor"), 0.55f, 0.36f, 0.96f, 1f)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, g.vbo)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 32, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 32, 12)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glCullFace(GLES30.GL_FRONT); GLES30.glEnable(GLES30.GL_CULL_FACE)
        for (s in g.slots) GLES30.glDrawArrays(GLES30.GL_TRIANGLES, s[1] * 3, s[2] * 3)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
    }

    private fun renderShadowMap() {
        val l = lights.getOrNull(shadowIdx) ?: return
        val up = if (Math.abs(l.dir[1]) > 0.95f) floatArrayOf(1f, 0f, 0f) else floatArrayOf(0f, 1f, 0f)
        val view = FloatArray(16); val proj = FloatArray(16); val r = sceneRadius
        if (l.type == 0) {
            val e = floatArrayOf(sceneCenter[0] - l.dir[0] * r * 2.5f, sceneCenter[1] - l.dir[1] * r * 2.5f, sceneCenter[2] - l.dir[2] * r * 2.5f)
            Matrix.setLookAtM(view, 0, e[0], e[1], e[2], sceneCenter[0], sceneCenter[1], sceneCenter[2], up[0], up[1], up[2]); Matrix.orthoM(proj, 0, -r * 1.1f, r * 1.1f, -r * 1.1f, r * 1.1f, 0.1f, r * 6f)
        } else {
            Matrix.setLookAtM(view, 0, l.pos[0], l.pos[1], l.pos[2], l.pos[0] + l.dir[0], l.pos[1] + l.dir[1], l.pos[2] + l.dir[2], up[0], up[1], up[2]); Matrix.perspectiveM(proj, 0, l.angle.coerceIn(20f, 120f), 1f, 0.2f, maxOf(l.range, r * 4f))
        }
        Matrix.multiplyMM(lightVP, 0, proj, 0, view, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo); GLES30.glViewport(0, 0, shadowSize, shadowSize); GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST); GLES30.glDisable(GLES30.GL_BLEND); GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL); GLES30.glPolygonOffset(2f, 4f)
        GLES30.glUseProgram(depthProg); GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(depthProg, "uLVP"), 1, false, lightVP, 0)
        for (o in frame) { GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(depthProg, "uModel"), 1, false, o.model, 0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, o.gpu.vbo); GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 32, 0)
            for (s in o.gpu.slots) { val mt = o.mats.getOrNull(s[0]); if (mt != null && mt.opacity < 0.3f) continue; GLES30.glDrawArrays(GLES30.GL_TRIANGLES, s[1] * 3, s[2] * 3) } }
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL); GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0); GLES30.glViewport(0, 0, width, height)
    }

    private fun drawGround(vp: FloatArray) {
        GLES30.glUseProgram(groundProg); GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(groundProg, "uVP"), 1, false, vp, 0)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(groundProg, "uLightVP"), 1, false, lightVP, 0); GLES30.glUniform1i(GLES30.glGetUniformLocation(groundProg, "uShadow"), 5)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE5); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex); GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glDepthMask(false); GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, groundVbo); GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6); GLES30.glDepthMask(true)
    }

    private var lastFrame = 0L; private var slow = 0; private var fast = 0
    private fun trackFrameTime() {
        val now = System.nanoTime(); val dt = (now - lastFrame) / 1e6; lastFrame = now
        if (!vm.prefs.autoQuality || dt < 1.0 || dt > 120.0) { slow = 0; fast = 0; return }   // idle gaps are not slow frames
        if (dt > 45) { slow++; fast = 0 } else if (dt < 22) { fast++; slow = 0 } else { slow = 0; fast = 0 }
        if (slow >= 8) { slow = 0; vm.adjustQuality(-0.15f) } else if (fast >= 90) { fast = 0; vm.adjustQuality(0.1f) }
    }

    override fun onDrawFrame(gl: GL10?) {
        trackFrameTime(); sync()
        val cam = vm.camera; val w = width; val h = height
        GLES30.glClearColor(bg[0], bg[1], bg[2], 1f); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT or GLES30.GL_STENCIL_BUFFER_BIT)
        if (shadowsOn) renderShadowMap()
        val vp = cam.vp(w, h); val eye = cam.eye(); val mode = vm.shade
        GLES30.glEnable(GLES30.GL_DEPTH_TEST); GLES30.glDepthMask(true); GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        if (showGrid) {
            drawBox(vp, floatArrayOf(0f, 0f, 0f), floatArrayOf(0.05f * cam.dist / 7f + 0.02f, 0.05f * cam.dist / 7f + 0.02f, 0.05f * cam.dist / 7f + 0.02f), floatArrayOf(1f, 1f, 1f, 0.9f))
            drawFlat(vp, null, gridVbo, GLES30.GL_LINES, 0, gridMinor, floatArrayOf(1f, 1f, 1f, 0.07f)); drawFlat(vp, null, gridVbo, GLES30.GL_LINES, gridMinor, gridMajor, floatArrayOf(1f, 1f, 1f, 0.16f))
            val ax = gridMinor + gridMajor; drawFlat(vp, null, gridVbo, GLES30.GL_LINES, ax, 2, floatArrayOf(0.9f, 0.28f, 0.3f, 0.9f)); drawFlat(vp, null, gridVbo, GLES30.GL_LINES, ax + 2, 2, floatArrayOf(0.23f, 0.51f, 0.96f, 0.9f))
        }
        val objs = frame
        if (shadowsOn && mode != ShadeMode.WIRE && showGrid) drawGround(vp)
        if (mode == ShadeMode.WIRE) {
            for (o in objs) drawFlat(vp, o.model, o.gpu.edgeVbo, GLES30.GL_LINES, 0, o.gpu.edgeVerts, if (o.selected) floatArrayOf(0.55f, 0.36f, 0.96f, 1f) else floatArrayOf(0.8f, 0.83f, 0.9f, 0.85f))
        } else {
            GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL); GLES30.glPolygonOffset(1f, 1f)
            for (o in objs) drawLit(o, vp, eye, mode == ShadeMode.SOLID, false)
            GLES30.glDepthMask(false)
            if (mode == ShadeMode.MATERIAL) for (o in objs) drawLit(o, vp, eye, false, true)
            GLES30.glDepthMask(true); GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
            for (o in objs) if (o.selected) { drawOutline(o, vp, cam.dist * 0.004f); drawFlat(vp, o.model, o.gpu.edgeVbo, GLES30.GL_LINES, 0, o.gpu.edgeVerts, floatArrayOf(0f, 0f, 0f, 0.35f)) }
        }
        val sm = selModel
        if (sm != null && selFaceTris.isNotEmpty()) {
            GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL); GLES30.glPolygonOffset(-2f, -2f)
            drawDynamic(vp, sm, selFaceTris, GLES30.GL_TRIANGLES, floatArrayOf(0.13f, 0.83f, 0.93f, 0.45f)); GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
            drawDynamic(vp, sm, selFaceEdges, GLES30.GL_LINES, floatArrayOf(0.13f, 0.83f, 0.93f, 1f))
        }
        if (sm != null && vm.editMode != EditMode.OBJECT) {
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            if (vm.editMode == EditMode.VERTEX) { drawDynamic(vp, sm, allVertPts, GLES30.GL_POINTS, floatArrayOf(0.8f, 0.83f, 0.95f, 0.8f), 7f); drawDynamic(vp, sm, selVertPts, GLES30.GL_POINTS, floatArrayOf(0.13f, 0.83f, 0.93f, 1f), 13f) }
            if (vm.editMode == EditMode.EDGE) { drawDynamic(vp, sm, selEdgeLines, GLES30.GL_LINES, floatArrayOf(0.13f, 0.83f, 0.93f, 1f)); drawDynamic(vp, sm, allVertPts, GLES30.GL_POINTS, floatArrayOf(0.8f, 0.83f, 0.95f, 0.45f), 4f) }
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        }
        drawDynamic(vp, null, lightMarks, GLES30.GL_LINES, floatArrayOf(1f, 0.85f, 0.4f, 0.9f))
        val so = selOrigin
        if (so != null && vm.tool != Tool.SELECT && vm.tool != Tool.PAINT) {
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            val len = GizmoMath.length(cam); val t = len * 0.03f
            val cols = arrayOf(floatArrayOf(0.9f, 0.28f, 0.3f, 1f), floatArrayOf(0.27f, 0.76f, 0.39f, 1f), floatArrayOf(0.23f, 0.51f, 0.96f, 1f))
            for (a in 0..2) {
                val d = GizmoMath.AXES[a]; val col = if (vm.activeAxis == a) floatArrayOf(1f, 0.92f, 0.3f, 1f) else cols[a]
                val size = FloatArray(3) { if (d[it] != 0f) len else t }
                drawBox(vp, floatArrayOf(so[0] + d[0] * len / 2, so[1] + d[1] * len / 2, so[2] + d[2] * len / 2), size, col)
                val hs = if (vm.tool == Tool.MOVE) t * 3.2f else t * 4.5f
                drawBox(vp, floatArrayOf(so[0] + d[0] * len, so[1] + d[1] * len, so[2] + d[2] * len), floatArrayOf(hs, hs, hs), col)
            }
            drawBox(vp, so, floatArrayOf(t * 3f, t * 3f, t * 3f), if (vm.activeAxis == 3) floatArrayOf(1f, 0.92f, 0.3f, 1f) else floatArrayOf(0.85f, 0.87f, 0.95f, 1f))
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        }
        GLES30.glDisableVertexAttribArray(0); GLES30.glDisableVertexAttribArray(1); GLES30.glDisableVertexAttribArray(2)
    }
}
