package forge3d.core

import kotlin.math.*

/** A polygon: vertex indices (CCW = outward), one UV per corner, and a material slot index. */
class Face(var v: IntArray, var uv: Array<Vec2>, var mat: Int = 0) {
    /** Optional custom corner normals (set by the Weighted Normal modifier). */
    var nrm: Array<Vec3>? = null
    /** Optional per-corner UV pins. */
    var pin: BooleanArray? = null
    fun copy() = Face(v.copyOf(), uv.copyOf(), mat).also { it.nrm = nrm?.copyOf(); it.pin = pin?.copyOf() }
}

class RenderData(
    val pos: FloatArray, val nrm: FloatArray, val uv: FloatArray,
    val faceOfTri: IntArray,
    /** (materialSlot, firstTriangle, triangleCount) */
    val slots: List<IntArray>
)

class Mesh(val p: MutableList<Vec3> = ArrayList(), val f: MutableList<Face> = ArrayList()) {
    fun copy() = Mesh(ArrayList(p), f.mapTo(ArrayList()) { it.copy() })

    fun addFace(vararg idx: Int, mat: Int = 0): Int {
        f.add(Face(idx, Array(idx.size) { Vec2(0.0, 0.0) }, mat)); return f.size - 1
    }

    fun faceNormal(i: Int): Vec3 {
        val v = f[i].v
        var nx = 0.0; var ny = 0.0; var nz = 0.0
        for (k in v.indices) {
            val a = p[v[k]]; val b = p[v[(k + 1) % v.size]]
            nx += (a.y - b.y) * (a.z + b.z); ny += (a.z - b.z) * (a.x + b.x); nz += (a.x - b.x) * (a.y + b.y)
        }
        return Vec3(nx, ny, nz).normalized()
    }

    fun faceArea(i: Int): Double {
        val v = f[i].v; var s = Vec3.ZERO
        for (k in v.indices) s += p[v[k]].cross(p[v[(k + 1) % v.size]])
        return s.length() / 2
    }

    fun faceCenter(i: Int): Vec3 {
        val v = f[i].v; var s = Vec3.ZERO
        for (x in v) s += p[x]
        return s / v.size.toDouble()
    }

    fun bounds(): Pair<Vec3, Vec3>? {
        if (p.isEmpty()) return null
        var mn = p[0]; var mx = p[0]
        for (q in p) { mn = Vec3(min(mn.x, q.x), min(mn.y, q.y), min(mn.z, q.z)); mx = Vec3(max(mx.x, q.x), max(mx.y, q.y), max(mx.z, q.z)) }
        return mn to mx
    }

    fun centroid(): Vec3 { var s = Vec3.ZERO; for (q in p) s += q; return if (p.isEmpty()) s else s / p.size.toDouble() }

    fun edgeKey(a: Int, b: Int): Long = (min(a, b).toLong() shl 32) or max(a, b).toLong()

    fun edges(): List<IntArray> {
        val seen = HashSet<Long>(); val out = ArrayList<IntArray>()
        for (fc in f) for (k in fc.v.indices) {
            val a = fc.v[k]; val b = fc.v[(k + 1) % fc.v.size]
            if (seen.add(edgeKey(a, b))) out.add(intArrayOf(min(a, b), max(a, b)))
        }
        return out
    }

    /** edge -> number of faces using it */
    fun edgeUse(): Map<Long, Int> {
        val m = HashMap<Long, Int>()
        for (fc in f) for (k in fc.v.indices) m.merge(edgeKey(fc.v[k], fc.v[(k + 1) % fc.v.size]), 1, Int::plus)
        return m
    }

    fun isClosed() = f.isNotEmpty() && edgeUse().values.all { it == 2 }

    fun vertexNormals(): Array<Vec3> {
        val acc = Array(p.size) { Vec3.ZERO }
        for (i in f.indices) {
            val n = faceNormal(i) * faceArea(i)
            for (x in f[i].v) acc[x] = acc[x] + n
        }
        return Array(p.size) { acc[it].normalized() }
    }

    fun signedVolume(faces: Collection<Int> = f.indices.toList()): Double {
        var s = 0.0
        for (i in faces) {
            val v = f[i].v; val a = p[v[0]]
            for (k in 1 until v.size - 1) s += a.dot(p[v[k]].cross(p[v[k + 1]])) / 6.0
        }
        return s
    }

    fun triangleCount() = f.sumOf { it.v.size - 2 }

    /** Flat or smooth shaded triangle buffers, grouped by material slot. Faces are triangulated as fans (convex faces). */
    fun build(smooth: Boolean): RenderData {
        val vn = if (smooth) vertexNormals() else null
        val slots = f.map { it.mat }.distinct().sorted()
        val tris = triangleCount()
        val pos = FloatArray(tris * 9); val nrm = FloatArray(tris * 9); val uv = FloatArray(tris * 6)
        val fot = IntArray(tris); val sl = ArrayList<IntArray>()
        var t = 0
        for (m in slots) {
            val start = t
            for (fi in f.indices) {
                val fc = f[fi]; if (fc.mat != m) continue
                val fn = if (vn == null || fc.nrm != null) faceNormal(fi) else Vec3.ZERO
                for (k in 1 until fc.v.size - 1) {
                    val idx = intArrayOf(0, k, k + 1)
                    for ((j, c) in idx.withIndex()) {
                        val q = p[fc.v[c]]; val n = fc.nrm?.get(c) ?: vn?.get(fc.v[c]) ?: fn; val u = fc.uv[c]
                        val o = t * 9 + j * 3
                        pos[o] = q.x.toFloat(); pos[o + 1] = q.y.toFloat(); pos[o + 2] = q.z.toFloat()
                        nrm[o] = n.x.toFloat(); nrm[o + 1] = n.y.toFloat(); nrm[o + 2] = n.z.toFloat()
                        uv[t * 6 + j * 2] = u.u.toFloat(); uv[t * 6 + j * 2 + 1] = u.v.toFloat()
                    }
                    fot[t] = fi; t++
                }
            }
            sl.add(intArrayOf(m, start, t - start))
        }
        return RenderData(pos, nrm, uv, fot, sl)
    }

    fun removeUnused() {
        val used = BooleanArray(p.size)
        for (fc in f) for (x in fc.v) used[x] = true
        val map = IntArray(p.size) { -1 }; val np = ArrayList<Vec3>()
        for (i in p.indices) if (used[i]) { map[i] = np.size; np.add(p[i]) }
        for (fc in f) for (k in fc.v.indices) fc.v[k] = map[fc.v[k]]
        p.clear(); p.addAll(np)
    }

    /** Merges vertices closer than [d]; drops faces that collapse. Returns number of removed vertices. */
    fun mergeByDistance(d: Double): Int {
        if (f.isEmpty()) return 0 // face-less = curve control points; removeUnused would erase them all
        val cell = max(d, 1e-9)
        val grid = HashMap<Triple<Long, Long, Long>, MutableList<Int>>()
        val rep = IntArray(p.size) { it }
        fun cellOf(v: Vec3) = Triple(floor(v.x / cell).toLong(), floor(v.y / cell).toLong(), floor(v.z / cell).toLong())
        for (i in p.indices) {
            val c = cellOf(p[i]); var found = -1
            loop@ for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) {
                val l = grid[Triple(c.first + dx, c.second + dy, c.third + dz)] ?: continue
                for (j in l) if (p[j].dist(p[i]) <= d) { found = j; break@loop }
            }
            if (found >= 0) rep[i] = rep[found] else grid.getOrPut(c) { ArrayList() }.add(i)
        }
        val before = p.size
        val newF = ArrayList<Face>()
        for (fc in f) {
            val nv = ArrayList<Int>(); val nu = ArrayList<Vec2>()
            for (k in fc.v.indices) {
                val r = rep[fc.v[k]]
                if (nv.isNotEmpty() && nv.last() == r) continue
                nv.add(r); nu.add(fc.uv[k])
            }
            while (nv.size > 1 && nv.first() == nv.last()) { nv.removeAt(nv.size - 1); nu.removeAt(nu.size - 1) }
            if (nv.size >= 3 && nv.toSet().size == nv.size) newF.add(Face(nv.toIntArray(), nu.toTypedArray(), fc.mat))
        }
        f.clear(); f.addAll(newF); removeUnused()
        return before - p.size
    }

    fun flipFaces(sel: Collection<Int>) {
        for (i in sel) { val fc = f[i]; fc.v = fc.v.reversedArray(); fc.uv = fc.uv.reversedArray(); fc.pin = fc.pin?.reversedArray(); fc.nrm = fc.nrm?.let { a -> Array(a.size) { -a[a.size - 1 - it] } } }
    }

    /** Makes face winding consistent per connected piece and points closed pieces outward. */
    fun recalcNormals() {
        val em = HashMap<Long, MutableList<Int>>()
        for (i in f.indices) { val v = f[i].v; for (k in v.indices) em.getOrPut(edgeKey(v[k], v[(k + 1) % v.size])) { ArrayList() }.add(i) }
        val seen = BooleanArray(f.size)
        for (s in f.indices) {
            if (seen[s]) continue
            val comp = ArrayList<Int>(); val q = ArrayDeque<Int>(); q.add(s); seen[s] = true
            while (q.isNotEmpty()) {
                val cur = q.removeFirst(); comp.add(cur)
                val v = f[cur].v
                for (k in v.indices) {
                    val a = v[k]; val b = v[(k + 1) % v.size]
                    for (g in em[edgeKey(a, b)] ?: continue) {
                        if (seen[g]) continue
                        val gv = f[g].v; var same = false
                        for (j in gv.indices) if (gv[j] == a && gv[(j + 1) % gv.size] == b) same = true
                        if (same) flipFaces(listOf(g))
                        seen[g] = true; q.add(g)
                    }
                }
            }
            val closed = comp.all { i -> val v = f[i].v; v.indices.all { k -> (em[edgeKey(v[k], v[(k + 1) % v.size])]?.size ?: 0) == 2 } }
            if (closed && signedVolume(comp) < 0) flipFaces(comp)
        }
    }

    fun deleteFaces(sel: Set<Int>) {
        val keep = f.filterIndexed { i, _ -> i !in sel }
        f.clear(); f.addAll(keep); removeUnused()
    }

    fun deleteVertices(vs: Set<Int>) {
        if (f.isEmpty()) { for (i in vs.filter { it in p.indices }.sortedDescending()) p.removeAt(i); return }
        val keep = f.filter { fc -> fc.v.none { it in vs } }
        f.clear(); f.addAll(keep); removeUnused()
    }

    fun append(o: Mesh, t: Transform? = null) {
        val off = p.size
        for (q in o.p) p.add(if (t != null) t.apply(q) else q)
        for (fc in o.f) f.add(Face(IntArray(fc.v.size) { fc.v[it] + off }, fc.uv.copyOf(), fc.mat))
        if (t != null && t.isMirrored()) flipFaces(((f.size - o.f.size) until f.size).toList())
    }

    fun applyTransform(t: Transform) {
        for (i in p.indices) p[i] = t.apply(p[i])
        if (t.isMirrored()) flipFaces(f.indices.toList())
    }

    /** Mirror across a world axis plane through the origin (0=X,1=Y,2=Z), duplicating geometry. */
    fun mirror(axis: Int, merge: Boolean = true, threshold: Double = 1e-5) {
        val n = p.size; val fc0 = f.size
        for (i in 0 until n) p.add(p[i].withAxis(axis, -p[i].axis(axis)))
        for (i in 0 until fc0) {
            val o = f[i]
            f.add(Face(IntArray(o.v.size) { o.v[o.v.size - 1 - it] + n }, Array(o.uv.size) { o.uv[o.uv.size - 1 - it] }, o.mat))
        }
        if (merge) mergeByDistance(threshold)
    }

    fun separate(sel: Set<Int>): Mesh {
        val out = Mesh(); val map = HashMap<Int, Int>()
        for (i in sel.sorted()) {
            val fc = f[i]
            out.f.add(Face(IntArray(fc.v.size) { k -> map.getOrPut(fc.v[k]) { out.p.add(p[fc.v[k]]); out.p.size - 1 } }, fc.uv.copyOf(), fc.mat))
        }
        deleteFaces(sel)
        return out
    }

    fun translate(d: Vec3) { for (i in p.indices) p[i] = p[i] + d }

    /** Flips faces of a convex solid that point toward its centroid (used for primitive construction). */
    fun orientConvexOutward() {
        val c = centroid()
        for (i in f.indices) if (faceNormal(i).dot(faceCenter(i) - c) < 0) flipFaces(listOf(i))
    }
}
