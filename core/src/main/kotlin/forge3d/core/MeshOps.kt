package forge3d.core

import kotlin.math.*

object MeshOps {
    private fun dkey(a: Int, b: Int): Long = (a.toLong() shl 32) or (b.toLong() and 0xffffffffL)

    /** Directed boundary edges (a, b, face) of a face selection. */
    private fun boundary(m: Mesh, sel: Set<Int>): List<IntArray> {
        val dir = HashSet<Long>()
        for (fi in sel) { val v = m.f[fi].v; for (k in v.indices) dir.add(dkey(v[k], v[(k + 1) % v.size])) }
        val out = ArrayList<IntArray>()
        for (fi in sel) { val v = m.f[fi].v; for (k in v.indices) { val a = v[k]; val b = v[(k + 1) % v.size]; if (dkey(b, a) !in dir) out.add(intArrayOf(a, b, fi)) } }
        return out
    }

    /** Groups selected faces into edge-connected regions. Returns face -> region id and region normals. */
    private fun regions(m: Mesh, sel: Set<Int>): Pair<Map<Int, Int>, List<Vec3>> {
        val parent = HashMap<Int, Int>(); sel.forEach { parent[it] = it }
        fun find(x: Int): Int { var r = x; while (parent[r] != r) r = parent[r]!!; return r }
        val owner = HashMap<Long, Int>()
        for (fi in sel) { val v = m.f[fi].v; for (k in v.indices) {
            val key = m.edgeKey(v[k], v[(k + 1) % v.size]); val o = owner[key]
            if (o == null) owner[key] = fi else parent[find(fi)] = find(o)
        } }
        val ids = HashMap<Int, Int>(); val faceReg = HashMap<Int, Int>(); val normals = ArrayList<Vec3>()
        for (fi in sel) {
            val r = ids.getOrPut(find(fi)) { normals.add(Vec3.ZERO); normals.size - 1 }
            faceReg[fi] = r; normals[r] = normals[r] + m.faceNormal(fi) * m.faceArea(fi)
        }
        return faceReg to normals.map { it.normalized() }
    }

    private fun uvAt(f: Face, vert: Int): Vec2 { for (k in f.v.indices) if (f.v[k] == vert) return f.uv[k]; return Vec2(0.0, 0.0) }

    /** Extrudes selected faces along their region normal. Selection indices stay valid (they become the new cap). */
    fun extrude(m: Mesh, sel: Set<Int>, dist: Double, dir: Vec3? = null): Set<Int> {
        if (sel.isEmpty()) return sel
        val (faceReg, normals) = regions(m, sel)
        val vReg = HashMap<Int, Int>()
        for (fi in sel) for (x in m.f[fi].v) vReg.putIfAbsent(x, faceReg[fi]!!)
        val dup = HashMap<Int, Int>()
        for (v in vReg.keys.sorted()) { dup[v] = m.p.size; m.p.add(m.p[v] + (dir?.takeIf { it.length() > 1e-9 }?.normalized() ?: normals[vReg[v]!!]) * dist) }
        val bnd = boundary(m, sel)
        for (e in bnd) {
            val src = m.f[e[2]]; val ua = uvAt(src, e[0]); val ub = uvAt(src, e[1]); val dv = Vec2(0.0, 0.1)
            m.f.add(Face(intArrayOf(e[0], e[1], dup[e[1]]!!, dup[e[0]]!!), arrayOf(ua, ub, ub + dv, ua + dv), src.mat))
        }
        for (fi in sel) { val fc = m.f[fi]; fc.v = IntArray(fc.v.size) { dup[fc.v[it]]!! } }
        m.removeUnused()
        return sel
    }

    /** Insets selected face regions by [thickness] (mitered); optional [depth] moves the inset along the normal. */
    fun inset(m: Mesh, sel: Set<Int>, thickness: Double, depth: Double = 0.0): Set<Int> {
        if (sel.isEmpty()) return sel
        val (faceReg, normals) = regions(m, sel)
        val bnd = boundary(m, sel)
        val inward = HashMap<Int, MutableList<Vec3>>(); val vReg = HashMap<Int, Int>()
        for (e in bnd) {
            val n = m.faceNormal(e[2]); val d = n.cross(m.p[e[1]] - m.p[e[0]]).normalized()
            inward.getOrPut(e[0]) { ArrayList() }.add(d); inward.getOrPut(e[1]) { ArrayList() }.add(d)
            vReg[e[0]] = faceReg[e[2]]!!; vReg[e[1]] = faceReg[e[2]]!!
        }
        val dup = HashMap<Int, Int>()
        for (v in inward.keys.sorted()) {
            val ds = inward[v]!!
            val off = if (ds.size >= 2) { val s = ds[0] + ds[1]; s / (1.0 + ds[0].dot(ds[1])).coerceAtLeast(0.25) } else ds[0]
            dup[v] = m.p.size; m.p.add(m.p[v] + off * thickness + normals[vReg[v]!!] * depth)
        }
        for (e in bnd) {
            val src = m.f[e[2]]; val ua = uvAt(src, e[0]); val ub = uvAt(src, e[1])
            m.f.add(Face(intArrayOf(e[0], e[1], dup[e[1]]!!, dup[e[0]]!!), arrayOf(ua, ub, ub, ua), src.mat))
        }
        for (fi in sel) { val fc = m.f[fi]; fc.v = IntArray(fc.v.size) { dup[fc.v[it]] ?: fc.v[it] } }
        return sel
    }

    /** Catmull-Clark (smooth=true) or plain linear (smooth=false) subdivision. Returns a new quad-dominant mesh. */
    fun subdivide(m: Mesh, levels: Int, smooth: Boolean = true): Mesh {
        var cur = m
        repeat(levels.coerceIn(0, 4)) { cur = subdivideOnce(cur, smooth) }
        return if (cur === m) m.copy() else cur
    }

    private fun subdivideOnce(m: Mesh, smooth: Boolean): Mesh {
        val n = m.p.size; val nf = m.f.size
        val fp = Array(nf) { m.faceCenter(it) }
        val fuv = Array(nf) { i -> var s = Vec2(0.0, 0.0); for (u in m.f[i].uv) s += u; s * (1.0 / m.f[i].uv.size) }
        val eFaces = LinkedHashMap<Long, MutableList<Int>>()
        for (i in 0 until nf) { val v = m.f[i].v; for (k in v.indices) eFaces.getOrPut(m.edgeKey(v[k], v[(k + 1) % v.size])) { ArrayList() }.add(i) }
        val eIdx = HashMap<Long, Int>(); val out = Mesh()
        val vf = Array(n) { ArrayList<Int>() }; val ve = Array(n) { ArrayList<Long>() }
        for (i in 0 until nf) for (x in m.f[i].v) vf[x].add(i)
        for (key in eFaces.keys) { ve[(key shr 32).toInt()].add(key); ve[(key and 0xffffffffL).toInt()].add(key) }
        fun mid(key: Long) = (m.p[(key shr 32).toInt()] + m.p[(key and 0xffffffffL).toInt()]) / 2.0
        for (v in 0 until n) {
            val bEdges = ve[v].filter { eFaces[it]!!.size == 1 }
            var np = m.p[v]
            if (smooth) {
                if (bEdges.size == 2) {
                    var s = m.p[v] * 6.0
                    for (e in bEdges) { val a = (e shr 32).toInt(); val b = (e and 0xffffffffL).toInt(); s += m.p[if (a == v) b else a] }
                    np = s / 8.0
                } else if (bEdges.isEmpty() && vf[v].isNotEmpty()) {
                    val k = ve[v].size.toDouble()
                    var q = Vec3.ZERO; for (f in vf[v]) q += fp[f]; q /= vf[v].size.toDouble()
                    var r = Vec3.ZERO; for (e in ve[v]) r += mid(e); r /= k
                    np = (q + r * 2.0 + m.p[v] * (k - 3.0)) / k
                }
            }
            out.p.add(np)
        }
        for (i in 0 until nf) out.p.add(fp[i])
        for ((key, fs) in eFaces) {
            val e = if (smooth && fs.size == 2) (m.p[(key shr 32).toInt()] + m.p[(key and 0xffffffffL).toInt()] + fp[fs[0]] + fp[fs[1]]) / 4.0 else mid(key)
            eIdx[key] = out.p.size; out.p.add(e)
        }
        for (i in 0 until nf) {
            val fc = m.f[i]; val c = fc.v.size
            for (k in 0 until c) {
                val prev = (k + c - 1) % c; val next = (k + 1) % c
                val en = eIdx[m.edgeKey(fc.v[k], fc.v[next])]!!; val ep = eIdx[m.edgeKey(fc.v[prev], fc.v[k])]!!
                out.f.add(Face(intArrayOf(fc.v[k], en, n + i, ep),
                    arrayOf(fc.uv[k], (fc.uv[k] + fc.uv[next]) * 0.5, fuv[i], (fc.uv[prev] + fc.uv[k]) * 0.5), fc.mat))
            }
        }
        return out
    }

    fun smoothLaplacian(m: Mesh, iterations: Int, factor: Double) {
        val nb = Array(m.p.size) { HashSet<Int>() }
        for (e in m.edges()) { nb[e[0]].add(e[1]); nb[e[1]].add(e[0]) }
        val use = m.edgeUse(); val fixed = BooleanArray(m.p.size)
        for ((k, c) in use) if (c == 1) { fixed[(k shr 32).toInt()] = true; fixed[(k and 0xffffffffL).toInt()] = true }
        repeat(iterations) {
            val np = ArrayList(m.p)
            for (i in m.p.indices) if (!fixed[i] && nb[i].isNotEmpty()) {
                var s = Vec3.ZERO; for (j in nb[i]) s += m.p[j]
                np[i] = m.p[i].lerp(s / nb[i].size.toDouble(), factor)
            }
            for (i in np.indices) m.p[i] = np[i]
        }
    }

    /** Vertex-clustering decimation. ratio in (0,1]: fraction of geometry to keep (approximate). */
    fun decimate(m: Mesh, ratio: Double): Mesh {
        val r = ratio.coerceIn(0.02, 1.0); if (r >= 0.999 || m.p.isEmpty()) return m.copy()
        val (mn, mx) = m.bounds()!!; val ext = mx - mn
        val cells = max(2.0, Math.cbrt(m.p.size * r * 1.5))
        val cs = max(ext.x, max(ext.y, ext.z)) / cells
        if (cs < 1e-9) return m.copy()
        val cl = HashMap<Triple<Long, Long, Long>, MutableList<Int>>()
        for (i in m.p.indices) { val q = m.p[i]; cl.getOrPut(Triple(floor((q.x - mn.x) / cs).toLong(), floor((q.y - mn.y) / cs).toLong(), floor((q.z - mn.z) / cs).toLong())) { ArrayList() }.add(i) }
        val out = Mesh(); val map = IntArray(m.p.size)
        for (l in cl.values) { var s = Vec3.ZERO; for (i in l) s += m.p[i]; out.p.add(s / l.size.toDouble()); for (i in l) map[i] = out.p.size - 1 }
        for (fc in m.f) {
            val nv = ArrayList<Int>(); val nu = ArrayList<Vec2>()
            for (k in fc.v.indices) { val q = map[fc.v[k]]; if (nv.isEmpty() || nv.last() != q) { nv.add(q); nu.add(fc.uv[k]) } }
            while (nv.size > 1 && nv.first() == nv.last()) { nv.removeAt(nv.size - 1); nu.removeAt(nu.size - 1) }
            if (nv.size >= 3 && nv.toSet().size == nv.size) out.f.add(Face(nv.toIntArray(), nu.toTypedArray(), fc.mat))
        }
        out.removeUnused()
        return out
    }

    /** Offsets a shell inward/outward along vertex normals and stitches open boundaries. */
    fun solidify(m: Mesh, thickness: Double, offset: Double = -1.0): Mesh {
        val out = m.copy(); val vn = m.vertexNormals(); val n = m.p.size
        for (i in 0 until n) out.p[i] = m.p[i] + vn[i] * (thickness * (offset + 1.0) / 2.0)
        for (i in 0 until n) out.p.add(m.p[i] + vn[i] * (thickness * (offset - 1.0) / 2.0))
        if (thickness == 0.0) return m.copy()
        for (fc in m.f) out.f.add(Face(IntArray(fc.v.size) { fc.v[fc.v.size - 1 - it] + n }, Array(fc.uv.size) { fc.uv[fc.uv.size - 1 - it] }, fc.mat))
        val use = m.edgeUse()
        for (fc in m.f) for (k in fc.v.indices) {
            val a = fc.v[k]; val b = fc.v[(k + 1) % fc.v.size]
            if (use[m.edgeKey(a, b)] == 1) out.f.add(Face(intArrayOf(b, a, a + n, b + n), arrayOf(Vec2(0.0, 0.0), Vec2(1.0, 0.0), Vec2(1.0, 1.0), Vec2(0.0, 1.0)), fc.mat))
        }
        return out
    }

    fun array(m: Mesh, count: Int, offset: Vec3): Mesh {
        val out = m.copy()
        for (i in 1 until count.coerceIn(1, 64)) { val c = m.copy(); c.translate(offset * i.toDouble()); out.append(c) }
        return out
    }
}
