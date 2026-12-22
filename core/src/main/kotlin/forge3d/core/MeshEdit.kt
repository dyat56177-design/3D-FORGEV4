package forge3d.core

import kotlin.math.*

/** Topology editing: bevel, loop cut, bisect/knife, dissolve, bridge, fill, slides, proportional transforms, symmetrize, cleanup. */
object MeshEdit {
    fun key(a: Int, b: Int): Long = (min(a, b).toLong() shl 32) or max(a, b).toLong()
    fun ea(k: Long) = (k shr 32).toInt()
    fun eb(k: Long) = (k and 0xffffffffL).toInt()

    fun edgeFaces(m: Mesh): Map<Long, List<Int>> {
        val r = HashMap<Long, MutableList<Int>>()
        for (i in m.f.indices) { val v = m.f[i].v; for (k in v.indices) r.getOrPut(key(v[k], v[(k + 1) % v.size])) { ArrayList() }.add(i) }
        return r
    }
    fun vertFaces(m: Mesh): Map<Int, List<Int>> {
        val r = HashMap<Int, MutableList<Int>>(); for (i in m.f.indices) for (x in m.f[i].v) r.getOrPut(x) { ArrayList() }.add(i); return r
    }
    fun vertsOfFaces(m: Mesh, faces: Collection<Int>): Set<Int> = faces.flatMap { m.f[it].v.toList() }.toSet()
    fun vertsOfEdges(keys: Collection<Long>): Set<Int> = keys.flatMap { listOf(ea(it), eb(it)) }.toSet()
    fun edgesOfFaces(m: Mesh, faces: Collection<Int>): Set<Long> { val s = LinkedHashSet<Long>(); for (i in faces) { val v = m.f[i].v; for (k in v.indices) s.add(key(v[k], v[(k + 1) % v.size])) }; return s }
    fun facesFullyIn(m: Mesh, verts: Set<Int>): Set<Int> = m.f.indices.filter { i -> m.f[i].v.all { it in verts } }.toSet()
    fun edgesIn(m: Mesh, verts: Set<Int>): Set<Long> = m.edges().map { key(it[0], it[1]) }.filter { ea(it) in verts && eb(it) in verts }.toSet()

    /** Edges whose two faces meet at an angle larger than [angleDeg]. */
    fun sharpEdges(m: Mesh, angleDeg: Double): Set<Long> {
        val c = cos(Math.toRadians(angleDeg)); val out = LinkedHashSet<Long>()
        for ((k, fs) in edgeFaces(m)) if (fs.size == 2 && m.faceNormal(fs[0]).dot(m.faceNormal(fs[1])) < c) out.add(k)
        return out
    }

    private fun planarUv(pts: List<Vec3>): Array<Vec2> {
        var n = Vec3.ZERO; for (i in pts.indices) n += pts[i].cross(pts[(i + 1) % pts.size]); n = n.normalized()
        val t1 = (if (abs(n.y) < 0.9) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)).cross(n).normalized(); val t2 = n.cross(t1)
        return Array(pts.size) { Vec2(pts[it].dot(t1), pts[it].dot(t2)) }
    }

    // ------------------------------------------------------------------ fan
    class Fan(val u: IntArray, val f: IntArray)

    /** Ordered one-ring of [v]: f[i] has (u[i-1] -> v -> u[i]). Null when the ring is open or non-manifold. */
    fun fan(m: Mesh, v: Int, vf: List<Int>): Fan? {
        if (vf.size < 2) return null
        fun idx(fc: Int) = m.f[fc].v.indexOf(v)
        fun nextOf(fc: Int): Int { val a = m.f[fc].v; return a[(idx(fc) + 1) % a.size] }
        fun prevOf(fc: Int): Int { val a = m.f[fc].v; return a[(idx(fc) + a.size - 1) % a.size] }
        val k = vf.size; val us = IntArray(k); val fs = IntArray(k); var cur = vf[0]
        for (i in 0 until k) {
            fs[i] = cur; val un = nextOf(cur); us[i] = un
            cur = vf.firstOrNull { it != cur && prevOf(it) == un } ?: return null
        }
        if (cur != vf[0] || fs.toSet().size != k) return null
        return Fan(us, fs)
    }

    // ------------------------------------------------------------------ bevel
    fun bevel(m: Mesh, edges: Set<Long>, width: Double, segments: Int = 1, smooth: Double = 0.0) {
        if (edges.isEmpty()) throw ToolError("No edges to bevel.")
        if (width <= 0) throw ToolError("Bevel width must be positive.")
        val ef = edgeFaces(m)
        for (e in edges) if ((ef[e]?.size ?: 0) != 2) throw ToolError("Bevel needs edges shared by exactly two faces.")
        val n = segments.coerceIn(1, 16); val sm = smooth.coerceIn(0.0, 1.0)
        val vf = vertFaces(m); val oldP = ArrayList(m.p); val oldF = m.f.map { it.copy() }
        class V(val k: Int, val u: IntArray, val f: IntArray, val bev: BooleanArray) {
            val P = IntArray(k) { -1 }; val A = IntArray(k) { -1 }; val B = IntArray(k) { -1 }
            val seq = arrayOfNulls<IntArray>(k)
        }
        val info = HashMap<Int, V>()
        for (v in vertsOfEdges(edges)) {
            val fan = fan(m, v, vf[v] ?: emptyList()) ?: throw ToolError("Bevel needs closed manifold vertices (no open boundary).")
            info[v] = V(fan.u.size, fan.u, fan.f, BooleanArray(fan.u.size) { key(v, fan.u[it]) in edges })
        }
        fun dir(v: Int, u: Int) = (oldP[u] - oldP[v]).normalized()
        for ((v, c) in info) {
            val k = c.k; val pv = oldP[v]
            fun sinAt(i: Int): Double = max(0.05, dir(v, c.u[(i + k - 1) % k]).cross(dir(v, c.u[i])).length()) // corner of F_i
            val need = DoubleArray(k)
            for (j in 0 until k) {
                if (c.bev[(j + k - 1) % k] && !c.bev[j]) need[j] = max(need[j], width / sinAt(j))
                if (!c.bev[j] && c.bev[(j + 1) % k]) need[j] = max(need[j], width / sinAt((j + 1) % k))
            }
            for (j in 0 until k) if (!c.bev[j]) {
                if (need[j] > 0) { val len = pv.dist(oldP[c.u[j]]); c.P[j] = m.p.size; m.p.add(pv + dir(v, c.u[j]) * min(need[j], 0.48 * len)) } else c.P[j] = v
            }
            for (i in 0 until k) {
                val l = (i + k - 1) % k
                if (c.bev[l] && c.bev[i]) {
                    val eL = dir(v, c.u[l]); val eR = dir(v, c.u[i]); var off = (eL + eR) * (width / sinAt(i))
                    val lim = 0.48 * min(pv.dist(oldP[c.u[l]]), pv.dist(oldP[c.u[i]])); if (off.length() > lim) off = off * (lim / off.length())
                    val id = m.p.size; m.p.add(pv + off); c.A[i] = id; c.B[l] = id
                } else if (c.bev[i]) c.A[i] = c.P[l] else if (c.bev[l]) c.B[l] = c.P[i]
            }
            for (i in 0 until k) if (c.bev[i]) {
                val pa = m.p[c.A[i]]; val pb = m.p[c.B[i]]; val s = IntArray(n + 1); s[0] = c.A[i]; s[n] = c.B[i]
                for (q in 1 until n) { val t = q.toDouble() / n; val lin = pa.lerp(pb, t); val bz = pa * ((1 - t) * (1 - t)) + pv * (2 * t * (1 - t)) + pb * (t * t)
                    s[q] = m.p.size; m.p.add(lin.lerp(bz, sm)) }
                c.seq[i] = s
            }
        }
        fun uvAt(face: Face, corner: Int, pt: Vec3): Vec2 {
            val sz = face.v.size; val cur = oldP[face.v[corner]]; val pv = oldP[face.v[(corner + sz - 1) % sz]]; val nx = oldP[face.v[(corner + 1) % sz]]
            val a = pv - cur; val b = nx - cur; val d = pt - cur
            val aa = a.dot(a); val ab = a.dot(b); val bb = b.dot(b); val da = d.dot(a); val db = d.dot(b); val det = aa * bb - ab * ab
            if (abs(det) < 1e-12) return face.uv[corner]
            val s = (da * bb - db * ab) / det; val t = (db * aa - da * ab) / det
            return face.uv[corner] + (face.uv[(corner + sz - 1) % sz] - face.uv[corner]) * s + (face.uv[(corner + 1) % sz] - face.uv[corner]) * t
        }
        val newFaces = ArrayList<Face>()
        for ((fi, of) in oldF.withIndex()) {
            val nv = ArrayList<Int>(); val nu = ArrayList<Vec2>()
            for (c in of.v.indices) {
                val x = of.v[c]; val inf = info[x]
                if (inf == null) { nv.add(x); nu.add(of.uv[c]); continue }
                val i = inf.f.indexOf(fi); val l = (i + inf.k - 1) % inf.k
                val first = if (inf.bev[l]) inf.B[l] else inf.P[l]; val second = if (inf.bev[i]) inf.A[i] else inf.P[i]
                nv.add(first); nu.add(uvAt(of, c, m.p[first])); if (second != first) { nv.add(second); nu.add(uvAt(of, c, m.p[second])) }
            }
            val dv = ArrayList<Int>(); val du = ArrayList<Vec2>()
            for (q in nv.indices) if (dv.isEmpty() || dv.last() != nv[q]) { dv.add(nv[q]); du.add(nu[q]) }
            while (dv.size > 1 && dv.first() == dv.last()) { dv.removeAt(dv.size - 1); du.removeAt(du.size - 1) }
            newFaces.add(Face(dv.toIntArray(), du.toTypedArray(), of.mat))
        }
        for (e in edges) {
            val a = ea(e); val b = eb(e); val ca = info[a]!!; val cb = info[b]!!
            val i = ca.u.indexOf(b); val j = cb.u.indexOf(a); val sa = ca.seq[i]!!; val sb = cb.seq[j]!!
            val mat = oldF[ca.f[i]].mat
            for (q in 0 until n) {
                val ids = intArrayOf(sb[n - q], sa[q], sa[q + 1], sb[n - q - 1]); val pts = ids.map { m.p[it] }
                newFaces.add(Face(ids, planarUv(pts), mat))
            }
        }
        for ((v, c) in info) {
            val ring = ArrayList<Int>()
            for (i in c.k - 1 downTo 0) { if (c.bev[i]) ring.addAll(c.seq[i]!!.reversed()) else ring.add(c.P[i]) }
            val d = ArrayList<Int>(); for (x in ring) if (d.isEmpty() || d.last() != x) d.add(x)
            while (d.size > 1 && d.first() == d.last()) d.removeAt(d.size - 1)
            if (d.size >= 3 && d.toSet().size == d.size) newFaces.add(Face(d.toIntArray(), planarUv(d.map { m.p[it] }), oldF[c.f[0]].mat))
        }
        m.f.clear(); m.f.addAll(newFaces); m.removeUnused()
    }

    // ------------------------------------------------------------------ loop selection / cut
    /** Faces and edges of the quad ring through [seed]. Returns oriented ring edges (edge -> "from" vertex) and the quad faces crossed. */
    private fun ringWalk(m: Mesh, ef: Map<Long, List<Int>>, seed: Long): Pair<LinkedHashMap<Long, Int>, LinkedHashSet<Int>> {
        val from = LinkedHashMap<Long, Int>(); val faces = LinkedHashSet<Int>()
        from[seed] = ea(seed)
        for (start in ef[seed] ?: throw ToolError("Edge not found.")) {
            var face = start; var entry = seed; var fr = from[seed]!!
            while (face !in faces) {
                val q = m.f[face].v; if (q.size != 4) break
                val i = (0 until 4).firstOrNull { key(q[it], q[(it + 1) % 4]) == entry } ?: break
                faces.add(face)
                val exit = key(q[(i + 2) % 4], q[(i + 3) % 4])
                val exitFrom = if (fr == q[i]) q[(i + 3) % 4] else q[(i + 2) % 4]
                from.putIfAbsent(exit, exitFrom)
                face = ef[exit]?.firstOrNull { it != face } ?: break
                entry = exit; fr = exitFrom
            }
        }
        return from to faces
    }

    fun edgeRing(m: Mesh, seed: Long): Set<Long> = ringWalk(m, edgeFaces(m), seed).first.keys

    /** Edge loop through [seed] (continues straight through 4-valent vertices). */
    fun edgeLoop(m: Mesh, seed: Long): Set<Long> {
        val vf = vertFaces(m); val out = LinkedHashSet<Long>(); out.add(seed)
        for (dirStart in listOf(eb(seed) to ea(seed), ea(seed) to eb(seed))) {
            var cur = dirStart.first; var prev = dirStart.second; var guard = 0
            while (guard++ < 100000) {
                val fan = fan(m, cur, vf[cur] ?: break) ?: break
                if (fan.u.size != 4) break
                val i = fan.u.indexOf(prev); if (i < 0) break
                val nxt = fan.u[(i + 2) % 4]; val e = key(cur, nxt)
                if (!out.add(e)) break
                prev = cur; cur = nxt
            }
        }
        return out
    }

    /** Inserts [cuts] parallel edge loops across the quad ring through [seed]. Slide shifts the cuts along the ring (-1..1). Returns the new loop edges. */
    fun loopCut(m: Mesh, seed: Long, cuts: Int, slide: Double = 0.0): Set<Long> {
        val c = cuts.coerceIn(1, 32); val ef = edgeFaces(m)
        val (from, ringFaces) = ringWalk(m, ef, seed)
        if (ringFaces.isEmpty()) throw ToolError("Loop cut needs an edge on quad faces.")
        val frac = DoubleArray(c) { ((it + 1.0) / (c + 1) + slide.coerceIn(-1.0, 1.0) * 0.5 / (c + 1)).coerceIn(0.02, 0.98) }
        val ids = HashMap<Long, IntArray>()
        for ((e, fr) in from) { val other = if (ea(e) == fr) eb(e) else ea(e); ids[e] = IntArray(c) { m.p.size.also { _ -> m.p.add(m.p[fr].lerp(m.p[other], frac[it])) } } }
        fun seqAlong(e: Long, start: Int): IntArray = if (from[e] == start) ids[e]!! else ids[e]!!.reversedArray()
        val newEdges = LinkedHashSet<Long>(); val out = ArrayList<Face>()
        for ((fi, fc) in m.f.withIndex()) {
            val q = fc.v
            val ringI = if (fi in ringFaces) (0 until 4).firstOrNull { key(q[it], q[(it + 1) % 4]) in from } else null
            if (ringI == null) {
                val nv = ArrayList<Int>(); val nu = ArrayList<Vec2>()
                for (k in q.indices) { val a = q[k]; val b = q[(k + 1) % q.size]; nv.add(a); nu.add(fc.uv[k])
                    val e = key(a, b); val s = ids[e]; if (s != null) { val seq = seqAlong(e, a); for (id in seq) { nv.add(id); val t = m.p[a].dist(m.p[id]) / max(1e-12, m.p[a].dist(m.p[b])); nu.add(fc.uv[k].lerp(fc.uv[(k + 1) % q.size], t)) } } }
                out.add(Face(nv.toIntArray(), nu.toTypedArray(), fc.mat).also { it.pin = null }); continue
            }
            val i = ringI; val q0 = q[i]; val q1 = q[(i + 1) % 4]; val q2 = q[(i + 2) % 4]; val q3 = q[(i + 3) % 4]
            val u0 = fc.uv[i]; val u1 = fc.uv[(i + 1) % 4]; val u2 = fc.uv[(i + 2) % 4]; val u3 = fc.uv[(i + 3) % 4]
            val entry = key(q0, q1); val exit = key(q2, q3)
            val A = intArrayOf(q0) + seqAlong(entry, q0) + intArrayOf(q1); val B = intArrayOf(q3) + seqAlong(exit, q3) + intArrayOf(q2)
            fun tOf(a: Int, s: Int, e: Int) = m.p[s].dist(m.p[a]) / max(1e-12, m.p[s].dist(m.p[e]))
            for (k in 0..c) {
                val ta0 = tOf(A[k], q0, q1); val ta1 = tOf(A[k + 1], q0, q1); val tb0 = tOf(B[k], q3, q2); val tb1 = tOf(B[k + 1], q3, q2)
                out.add(Face(intArrayOf(A[k], A[k + 1], B[k + 1], B[k]), arrayOf(u0.lerp(u1, ta0), u0.lerp(u1, ta1), u3.lerp(u2, tb1), u3.lerp(u2, tb0)), fc.mat))
                if (k in 1..c) newEdges.add(key(A[k], B[k]))
            }
        }
        m.f.clear(); m.f.addAll(out)
        return newEdges
    }
    private fun Vec2.lerp(o: Vec2, t: Double) = Vec2(u + (o.u - u) * t, v + (o.v - v) * t)

    // ------------------------------------------------------------------ bisect / knife
    /** Splits faces by a plane. Optionally removes everything on the negative (inner) or positive (outer) side. */
    fun bisect(m: Mesh, point: Vec3, normal: Vec3, clearInner: Boolean = false, clearOuter: Boolean = false, eps: Double = 1e-7): Int {
        val n = normal.normalized(); if (n.length() < 0.5) throw ToolError("Plane normal must not be zero.")
        val d = DoubleArray(m.p.size) { (m.p[it] - point).dot(n) }
        val cut = HashMap<Long, Int>(); val out = ArrayList<Face>(); var splits = 0
        fun cutVertex(a: Int, b: Int): Int = cut.getOrPut(key(a, b)) { val t = d[a] / (d[a] - d[b]); m.p.add(m.p[a].lerp(m.p[b], t)); m.p.size - 1 }
        for (fc in m.f) {
            val pv = ArrayList<Int>(); val pu = ArrayList<Vec2>(); val nvv = ArrayList<Int>(); val nu = ArrayList<Vec2>(); var crossing = false
            for (k in fc.v.indices) {
                val a = fc.v[k]; val b = fc.v[(k + 1) % fc.v.size]
                if (d[a] >= -eps) { pv.add(a); pu.add(fc.uv[k]) }; if (d[a] <= eps) { nvv.add(a); nu.add(fc.uv[k]) }
                if ((d[a] > eps && d[b] < -eps) || (d[a] < -eps && d[b] > eps)) {
                    crossing = true; val c = cutVertex(a, b); val t = d[a] / (d[a] - d[b]); val uvc = fc.uv[k].lerp(fc.uv[(k + 1) % fc.v.size], t)
                    pv.add(c); pu.add(uvc); nvv.add(c); nu.add(uvc)
                }
            }
            if (crossing && pv.size >= 3 && nvv.size >= 3) { out.add(Face(pv.toIntArray(), pu.toTypedArray(), fc.mat)); out.add(Face(nvv.toIntArray(), nu.toTypedArray(), fc.mat)); splits++ } else out.add(fc)
        }
        val d2 = DoubleArray(m.p.size) { (m.p[it] - point).dot(n) }
        m.f.clear(); m.f.addAll(out.filter { f ->
            val c = f.v.sumOf { d2[it] } / f.v.size; !((clearInner && c < -eps) || (clearOuter && c > eps)) })
        m.removeUnused(); return splits
    }

    // ------------------------------------------------------------------ dissolve
    private fun mergeAcross(m: Mesh, a: Int, b: Int, f1: Int, f2: Int): Face? {
        val F1 = m.f[f1]; val F2 = m.f[f2]
        var i1 = -1
        for (k in F1.v.indices) { val x = F1.v[k]; val y = F1.v[(k + 1) % F1.v.size]; if ((x == a && y == b) || (x == b && y == a)) { i1 = k; break } }
        if (i1 < 0) return null
        val x = F1.v[i1]; val y = F1.v[(i1 + 1) % F1.v.size]
        var i2 = -1
        for (k in F2.v.indices) if (F2.v[k] == y && F2.v[(k + 1) % F2.v.size] == x) { i2 = k; break }
        if (i2 < 0) return null
        return mergeCore(F1, i1, F2, i2)
    }
    private fun mergeCore(F1: Face, i1: Int, F2: Face, i2: Int): Face {
        val v = ArrayList<Int>(); val u = ArrayList<Vec2>(); val n1 = F1.v.size; val n2 = F2.v.size
        for (s in 1..n1) { val k = (i1 + s) % n1; v.add(F1.v[k]); u.add(F1.uv[k]) }          // from b around to a
        for (s in 2 until n2) { val k = (i2 + s) % n2; v.add(F2.v[k]); u.add(F2.uv[k]) }       // skip the shared edge ends
        return Face(v.toIntArray(), u.toTypedArray(), F1.mat)
    }

    fun dissolveEdges(m: Mesh, keys: Set<Long>): Int {
        val todo = LinkedHashSet(keys); var merged = 0
        while (todo.isNotEmpty()) {
            val ef = edgeFaces(m); var done = false
            for (e in todo.toList()) {
                val fs = ef[e]; if (fs == null || fs.size != 2 || fs[0] == fs[1]) { todo.remove(e); continue }
                val nf = mergeAcross(m, ea(e), eb(e), fs[0], fs[1]); todo.remove(e)
                if (nf == null) continue
                val keep = m.f.filterIndexed { i, _ -> i != fs[0] && i != fs[1] }; m.f.clear(); m.f.addAll(keep); m.f.add(nf); merged++; done = true; break
            }
            if (!done) break
        }
        m.removeUnused(); return merged
    }

    fun dissolveFaces(m: Mesh, faces: Set<Int>): Int {
        val ef = edgeFaces(m); val inner = ef.filter { (_, fs) -> fs.size == 2 && fs[0] in faces && fs[1] in faces }.keys
        return dissolveEdges(m, inner.toSet())
    }

    fun dissolveVertices(m: Mesh, verts: Set<Int>): Int {
        for (v in verts) {
            val vf = vertFaces(m)[v] ?: continue
            val fan = fan(m, v, vf) ?: throw ToolError("Dissolve vertex needs a closed manifold neighbourhood.")
            if (fan.u.size == 2) {
                for (fi in vf) { val fc = m.f[fi]; val k = fc.v.indexOf(v); fc.v = fc.v.filterIndexed { i, _ -> i != k }.toIntArray(); fc.uv = fc.uv.filterIndexed { i, _ -> i != k }.toTypedArray() }
                continue
            }
            val ring = ArrayList<Int>(); val uvs = ArrayList<Vec2>()
            // walk the fan so each chain starts at the vertex where the previous one ended: F0, F(k-1), F(k-2), ..., F1
            val walk = listOf(0) + (fan.f.size - 1 downTo 1).toList()
            for ((n, i) in walk.withIndex()) {
                val fc = m.f[fan.f[i]]; val k = fc.v.indexOf(v); val sz = fc.v.size
                for (s in 1 until sz) { if (n > 0 && s == 1) continue; val c = (k + s) % sz; ring.add(fc.v[c]); uvs.add(fc.uv[c]) }
            }
            if (ring.size > 1 && ring.first() == ring.last()) { ring.removeAt(ring.size - 1); uvs.removeAt(uvs.size - 1) }
            val drop = fan.f.toSet(); val mat = m.f[fan.f[0]].mat
            val keep = m.f.filterIndexed { i, _ -> i !in drop }; m.f.clear(); m.f.addAll(keep); m.f.add(Face(ring.toIntArray(), uvs.toTypedArray(), mat))
        }
        m.removeUnused(); return verts.size
    }

    fun deleteEdges(m: Mesh, keys: Set<Long>) { val drop = m.f.indices.filter { i -> val v = m.f[i].v; v.indices.any { key(v[it], v[(it + 1) % v.size]) in keys } }.toSet(); m.deleteFaces(drop) }

    // ------------------------------------------------------------------ merge / fill / bridge
    fun mergeVertices(m: Mesh, verts: Set<Int>, mode: String = "center"): Int {
        if (verts.size < 2) throw ToolError("Select at least two vertices to merge.")
        val list = verts.sorted(); val pos = when (mode) { "first" -> m.p[list.first()]; "last" -> m.p[list.last()]; else -> list.fold(Vec3.ZERO) { a, i -> a + m.p[i] } / list.size.toDouble() }
        val target = list.first(); m.p[target] = pos
        if (m.f.isEmpty()) { m.deleteVertices(verts - target); return verts.size - 1 }
        val nf = ArrayList<Face>()
        for (fc in m.f) {
            val nv = ArrayList<Int>(); val nu = ArrayList<Vec2>()
            for (k in fc.v.indices) { val x = if (fc.v[k] in verts) target else fc.v[k]; if (nv.isEmpty() || nv.last() != x) { nv.add(x); nu.add(fc.uv[k]) } }
            while (nv.size > 1 && nv.first() == nv.last()) { nv.removeAt(nv.size - 1); nu.removeAt(nu.size - 1) }
            if (nv.size >= 3 && nv.toSet().size == nv.size) nf.add(Face(nv.toIntArray(), nu.toTypedArray(), fc.mat))
        }
        m.f.clear(); m.f.addAll(nf); m.removeUnused(); return verts.size - 1
    }

    fun orderLoop(m: Mesh, verts: Set<Int>): List<Int>? {
        val adj = HashMap<Int, MutableList<Int>>(); for (e in edgesIn(m, verts)) { adj.getOrPut(ea(e)) { ArrayList() }.add(eb(e)); adj.getOrPut(eb(e)) { ArrayList() }.add(ea(e)) }
        if (adj.size != verts.size || adj.values.any { it.size > 2 }) return null
        val start = adj.entries.firstOrNull { it.value.size == 1 }?.key ?: verts.min()
        val out = arrayListOf(start); var prev = -1; var cur = start
        while (true) { val nx = adj[cur]?.firstOrNull { it != prev && it !in out } ?: break; out.add(nx); prev = cur; cur = nx }
        return if (out.size == verts.size) out else null
    }

    fun fill(m: Mesh, verts: Set<Int>): Int {
        if (verts.size < 3) throw ToolError("Select at least three vertices to fill.")
        var order = orderLoop(m, verts)
        if (order == null) {
            val c = verts.fold(Vec3.ZERO) { a, i -> a + m.p[i] } / verts.size.toDouble(); val l = verts.toList()
            var n = Vec3.ZERO; for (i in 1 until l.size - 1) n += (m.p[l[i]] - m.p[l[0]]).cross(m.p[l[i + 1]] - m.p[l[0]]); n = n.normalized()
            val t1 = (m.p[l[0]] - c).normalized(); val t2 = n.cross(t1)
            order = l.sortedBy { atan2((m.p[it] - c).dot(t2), (m.p[it] - c).dot(t1)) }
        }
        val pts = order.map { m.p[it] }; var nrm = Vec3.ZERO; for (i in pts.indices) nrm += pts[i].cross(pts[(i + 1) % pts.size])
        val center = pts.fold(Vec3.ZERO) { a, b -> a + b } / pts.size.toDouble()
        val out = if (nrm.dot(center - m.centroid()) < 0) order.reversed() else order
        m.f.add(Face(out.toIntArray(), planarUv(out.map { m.p[it] }), 0)); return m.f.size - 1
    }

    /** Connects two edge loops with quads. Loops must have the same number of vertices. */
    fun bridge(m: Mesh, edges: Set<Long>): Int {
        val adj = HashMap<Int, MutableList<Int>>(); for (e in edges) { adj.getOrPut(ea(e)) { ArrayList() }.add(eb(e)); adj.getOrPut(eb(e)) { ArrayList() }.add(ea(e)) }
        if (adj.values.any { it.size > 2 }) throw ToolError("Bridge needs simple edge loops.")
        val seen = HashSet<Int>(); val loops = ArrayList<Pair<List<Int>, Boolean>>()
        for (s in adj.keys.sortedBy { if (adj[it]!!.size == 1) 0 else 1 }) {
            if (s in seen) continue
            val o = arrayListOf(s); seen.add(s); var cur = s; var prev = -1
            while (true) { val nx = adj[cur]!!.firstOrNull { it != prev && it !in seen } ?: break; o.add(nx); seen.add(nx); prev = cur; cur = nx }
            loops.add(o to (adj[s]!!.size == 2 && adj[o.last()]!!.contains(s) && o.size > 2))
        }
        if (loops.size != 2) throw ToolError("Select exactly two edge loops to bridge (found ${loops.size}).")
        val (a, closed) = loops[0]; val (b0, closedB) = loops[1]
        if (a.size != b0.size || closed != closedB) throw ToolError("Both loops need the same number of vertices and the same type (open or closed).")
        val n = a.size; var best: List<Int> = b0; var bestD = Double.MAX_VALUE
        val cands = ArrayList<List<Int>>()
        for (rev in listOf(false, true)) { val base = if (rev) b0.reversed() else b0; if (closed) for (r in 0 until n) cands.add(base.drop(r) + base.take(r)) else cands.add(base) }
        for (c in cands) { val d = (0 until n).sumOf { m.p[a[it]].dist(m.p[c[it]]) }; if (d < bestD) { bestD = d; best = c } }
        val ef = edgeFaces(m); val segs = if (closed) n else n - 1
        for (i in 0 until segs) {
            val i2 = (i + 1) % n; val a0 = a[i]; val a1 = a[i2]; val b1 = best[i2]; val b0v = best[i]
            val fs = ef[key(a0, a1)]; var flip = false
            if (fs != null) { val v = m.f[fs[0]].v; for (k in v.indices) if (v[k] == a0 && v[(k + 1) % v.size] == a1) flip = true }
            val idx = if (flip) intArrayOf(a1, a0, b0v, b1) else intArrayOf(a0, a1, b1, b0v)
            m.f.add(Face(idx, planarUv(idx.map { m.p[it] }), fs?.let { m.f[it[0]].mat } ?: 0))
        }
        m.recalcNormals(); return segs
    }

    /** Extrudes edges: duplicates their vertices along vertex normals by [dist] and bridges with quads. Returns the new edges. */
    fun extrudeEdges(m: Mesh, keys: Set<Long>, dist: Double): Set<Long> {
        val vn = m.vertexNormals(); val ef = edgeFaces(m); val dup = HashMap<Int, Int>()
        for (v in vertsOfEdges(keys).sorted()) { dup[v] = m.p.size; m.p.add(m.p[v] + vn[v] * dist) }
        val res = LinkedHashSet<Long>()
        for (e in keys) {
            val a = ea(e); val b = eb(e); var flip = false
            ef[e]?.firstOrNull()?.let { fi -> val v = m.f[fi].v; for (k in v.indices) if (v[k] == a && v[(k + 1) % v.size] == b) flip = true }
            val idx = if (flip) intArrayOf(b, a, dup[a]!!, dup[b]!!) else intArrayOf(a, b, dup[b]!!, dup[a]!!)
            m.f.add(Face(idx, planarUv(idx.map { m.p[it] }), ef[e]?.firstOrNull()?.let { m.f[it].mat } ?: 0)); res.add(key(dup[a]!!, dup[b]!!))
        }
        return res
    }

    // ------------------------------------------------------------------ slides
    fun edgeSlide(m: Mesh, keys: Set<Long>, factor: Double) {
        val f = factor.coerceIn(-1.0, 1.0); val ef = edgeFaces(m); val orig = ArrayList(m.p)
        val cand = HashMap<Int, MutableSet<Int>>()
        for (e in keys) { val fs = ef[e] ?: continue; if (fs.size != 2) continue
            for (fi in fs) { val v = m.f[fi].v; for (x in listOf(ea(e), eb(e))) { val k = v.indexOf(x); val o = if (x == ea(e)) eb(e) else ea(e)
                val p = v[(k + v.size - 1) % v.size]; val nx = v[(k + 1) % v.size]; val side = if (p == o) nx else if (nx == o) p else continue
                if (side !in vertsOfEdges(keys)) cand.getOrPut(x) { LinkedHashSet() }.add(side) } } }
        var ref: Vec3? = null
        for ((x, sides) in cand.entries.sortedBy { it.key }) {
            val dirs = sides.map { it to (orig[it] - orig[x]) }; if (dirs.isEmpty()) continue
            if (ref == null) ref = dirs[0].second
            val pos = dirs.filter { it.second.dot(ref!!) >= 0 }.minByOrNull { it.second.length() }; val neg = dirs.filter { it.second.dot(ref!!) < 0 }.minByOrNull { it.second.length() }
            val pick = if (f >= 0) pos else neg ?: continue
            if (pick != null) m.p[x] = orig[x].lerp(orig[pick.first], abs(f))
        }
    }

    fun vertexSlide(m: Mesh, v: Int, factor: Double, toward: Int? = null) {
        val nb = m.edges().filter { it[0] == v || it[1] == v }.map { if (it[0] == v) it[1] else it[0] }.sorted(); if (nb.isEmpty()) return
        val t = toward ?: (if (factor >= 0 || nb.size < 2) nb[0] else nb[1])
        m.p[v] = m.p[v].lerp(m.p[t], abs(factor).coerceIn(0.0, 1.0))
    }

    // ------------------------------------------------------------------ transforms with proportional / mirror editing
    private fun falloff(kind: String, t: Double): Double { val x = t.coerceIn(0.0, 1.0); return when (kind) { "linear" -> x; "sharp" -> x * x; "constant" -> 1.0; "root" -> sqrt(x); else -> x * x * (3 - 2 * x) } }

    /** Per-vertex influence: 1 for selected, falloff within [radius] of the selection, 0 elsewhere. */
    fun weights(m: Mesh, sel: Set<Int>, radius: Double, kind: String, mirrorAxis: Int = -1): Map<Int, Double> {
        val w = HashMap<Int, Double>(); for (v in sel) w[v] = 1.0
        if (radius <= 0.0) return w
        val cell = radius; val grid = HashMap<Triple<Long, Long, Long>, MutableList<Int>>()
        fun cellOf(p: Vec3) = Triple(floor(p.x / cell).toLong(), floor(p.y / cell).toLong(), floor(p.z / cell).toLong())
        val centers = ArrayList<Vec3>(); for (v in sel) { centers.add(m.p[v]); if (mirrorAxis >= 0) centers.add(m.p[v].withAxis(mirrorAxis, -m.p[v].axis(mirrorAxis))) }
        for ((i, c) in centers.withIndex()) grid.getOrPut(cellOf(c)) { ArrayList() }.add(i)
        for (v in m.p.indices) { if (v in sel) continue
            val p = m.p[v]; val c = cellOf(p); var best = Double.MAX_VALUE
            for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) grid[Triple(c.first + dx, c.second + dy, c.third + dz)]?.forEach { best = min(best, p.dist(centers[it])) }
            if (best < radius) w[v] = falloff(kind, 1.0 - best / radius)
        }
        return w
    }

    private fun mirrorPartner(m: Mesh, v: Int, axis: Int, eps: Double = 1e-4): Int {
        val p = m.p[v]; val q = p.withAxis(axis, -p.axis(axis))
        return m.p.indices.firstOrNull { it != v && m.p[it].dist(q) < eps } ?: -1
    }

    fun moveVertices(m: Mesh, sel: Set<Int>, delta: Vec3, radius: Double = 0.0, kind: String = "smooth", mirrorAxis: Int = -1) {
        val base = HashMap<Int, Vec3>(); for ((v, w) in weights(m, sel, radius, kind, -1)) base[v] = delta * w
        if (mirrorAxis >= 0) {
            val md = delta.withAxis(mirrorAxis, -delta.axis(mirrorAxis)); val extra = HashMap<Int, Vec3>()
            for (v in sel) { val pr = mirrorPartner(m, v, mirrorAxis); if (pr >= 0 && pr !in sel) extra[pr] = md }
            if (extra.isNotEmpty()) for ((v, w) in weights(m, extra.keys, radius, kind)) if (v !in sel) base[v] = (base[v] ?: Vec3.ZERO) + md * w
        }
        for ((v, d) in base) m.p[v] = m.p[v] + d
    }

    fun rotateVertices(m: Mesh, sel: Set<Int>, axis: Vec3, degrees: Double, center: Vec3, radius: Double = 0.0, kind: String = "smooth") {
        val k = axis.normalized(); for ((v, w) in weights(m, sel, radius, kind)) {
            val a = Math.toRadians(degrees * w); val p = m.p[v] - center
            m.p[v] = center + p * cos(a) + k.cross(p) * sin(a) + k * (k.dot(p) * (1 - cos(a)))
        }
    }

    fun scaleVertices(m: Mesh, sel: Set<Int>, factor: Vec3, center: Vec3, radius: Double = 0.0, kind: String = "smooth") {
        for ((v, w) in weights(m, sel, radius, kind)) { val p = m.p[v] - center
            m.p[v] = center + Vec3(p.x * (1 + (factor.x - 1) * w), p.y * (1 + (factor.y - 1) * w), p.z * (1 + (factor.z - 1) * w)) }
    }

    // ------------------------------------------------------------------ loop tools
    fun loopCircle(m: Mesh, verts: Set<Int>) {
        val order = orderLoop(m, verts) ?: throw ToolError("Select a single connected edge loop for Circle.")
        val c = order.fold(Vec3.ZERO) { a, i -> a + m.p[i] } / order.size.toDouble(); var n = Vec3.ZERO
        for (i in order.indices) n += (m.p[order[i]] - c).cross(m.p[order[(i + 1) % order.size]] - c); n = n.normalized(); if (n.length() < 0.5) throw ToolError("The loop is degenerate.")
        val r = order.sumOf { (m.p[it] - c).length() } / order.size; val t1 = (m.p[order[0]] - c).let { it - n * it.dot(n) }.normalized(); val t2 = n.cross(t1)
        for ((i, v) in order.withIndex()) { val a = 2 * PI * i / order.size; m.p[v] = c + t1 * (cos(a) * r) + t2 * (sin(a) * r) }
    }
    fun loopFlatten(m: Mesh, verts: Set<Int>) {
        if (verts.size < 3) return; val c = verts.fold(Vec3.ZERO) { a, i -> a + m.p[i] } / verts.size.toDouble(); val l = verts.toList(); var n = Vec3.ZERO
        for (i in 1 until l.size - 1) n += (m.p[l[i]] - m.p[l[0]]).cross(m.p[l[i + 1]] - m.p[l[0]]); n = n.normalized(); if (n.length() < 0.5) return
        for (v in verts) m.p[v] = m.p[v] - n * (m.p[v] - c).dot(n)
    }
    fun loopSpace(m: Mesh, verts: Set<Int>) {
        val order = orderLoop(m, verts) ?: throw ToolError("Select a single connected edge loop for Space.")
        val closed = edgesIn(m, verts).size == order.size; val pts = order.map { m.p[it] }.toMutableList(); if (closed) pts.add(pts[0])
        val cum = DoubleArray(pts.size); for (i in 1 until pts.size) cum[i] = cum[i - 1] + pts[i].dist(pts[i - 1]); val total = cum.last(); if (total < 1e-9) return
        for (i in order.indices) { val target = total * i / (if (closed) order.size else order.size - 1); var s = 1; while (s < cum.size - 1 && cum[s] < target) s++
            val t = (target - cum[s - 1]) / max(1e-12, cum[s] - cum[s - 1]); m.p[order[i]] = pts[s - 1].lerp(pts[s], t) }
    }

    // ------------------------------------------------------------------ symmetry / cleanup
    /** Makes the mesh symmetric: keeps the positive (or negative) half along [axis] and mirrors it. */
    fun symmetrize(m: Mesh, axis: Int, keepPositive: Boolean = true) {
        val nrm = Vec3.ZERO.withAxis(axis, 1.0)
        bisect(m, Vec3.ZERO, nrm, clearInner = keepPositive, clearOuter = !keepPositive)
        if (m.f.isEmpty()) throw ToolError("Nothing left on the chosen side.")
        m.mirror(axis, true, 1e-5)
    }

    /** Removes loose vertices, zero-area and duplicate faces, welds close vertices, optionally fixes normals. Returns a short report. */
    fun cleanup(m: Mesh, mergeDist: Double = 1e-5, fixNormals: Boolean = true): Map<String, Int> {
        if (m.f.isEmpty()) return mapOf("vertices_merged" to 0, "faces_removed" to 0, "vertices_removed_total" to 0)
        val before = m.p.size; val merged = m.mergeByDistance(mergeDist); val bf = m.f.size
        val seen = HashSet<List<Int>>(); val keep = ArrayList<Face>()
        for ((i, fc) in m.f.withIndex()) { if (m.faceArea(i) < 1e-12) continue; val k = fc.v.sorted(); if (seen.add(k)) keep.add(fc) }
        m.f.clear(); m.f.addAll(keep); m.removeUnused()
        if (fixNormals) m.recalcNormals()
        return mapOf("vertices_merged" to merged, "faces_removed" to (bf - m.f.size), "vertices_removed_total" to (before - m.p.size))
    }

    // ------------------------------------------------------------------ weighted normals
    /** Computes custom corner normals: faces within [thresholdDeg] of each other are blended, weighted by area^power (or corner angle). */
    fun weightedNormals(m: Mesh, mode: String = "area", power: Double = 1.0, thresholdDeg: Double = 30.0) {
        val vf = vertFaces(m); val c = cos(Math.toRadians(thresholdDeg)); val fn = Array(m.f.size) { m.faceNormal(it) }; val fa = DoubleArray(m.f.size) { m.faceArea(it) }
        for ((fi, fc) in m.f.withIndex()) {
            fc.nrm = Array(fc.v.size) { k ->
                var s = Vec3.ZERO; val v = fc.v[k]
                for (g in vf[v] ?: emptyList()) if (fn[g].dot(fn[fi]) >= c) {
                    val w = if (mode == "angle") { val gv = m.f[g].v; val i = gv.indexOf(v); val a = (m.p[gv[(i + 1) % gv.size]] - m.p[v]).normalized(); val b = (m.p[gv[(i + gv.size - 1) % gv.size]] - m.p[v]).normalized(); acos(a.dot(b).coerceIn(-1.0, 1.0)) } else fa[g].pow(power)
                    s += fn[g] * w }
                s.normalized().let { if (it.length() < 0.5) fn[fi] else it }
            }
        }
    }
}
