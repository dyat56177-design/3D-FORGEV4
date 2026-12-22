package forge3d.core

import kotlin.math.*

object Uv {
    fun near(a: Vec2, b: Vec2) = abs(a.u - b.u) < 1e-6 && abs(a.v - b.v) < 1e-6

    /** UV islands: faces connected through shared edges whose UV coordinates also coincide. */
    fun islands(m: Mesh): List<List<Int>> {
        val em = HashMap<Long, MutableList<IntArray>>() // edge -> (face, corner)
        for (i in m.f.indices) { val v = m.f[i].v; for (k in v.indices) em.getOrPut(m.edgeKey(v[k], v[(k + 1) % v.size])) { ArrayList() }.add(intArrayOf(i, k)) }
        val seen = BooleanArray(m.f.size); val out = ArrayList<List<Int>>()
        for (s in m.f.indices) {
            if (seen[s]) continue
            val comp = ArrayList<Int>(); val q = ArrayDeque<Int>(); q.add(s); seen[s] = true
            while (q.isNotEmpty()) {
                val c = q.removeFirst(); comp.add(c); val fc = m.f[c]
                for (k in fc.v.indices) {
                    val k2 = (k + 1) % fc.v.size; val key = m.edgeKey(fc.v[k], fc.v[k2])
                    for (o in em[key] ?: continue) {
                        if (seen[o[0]]) continue
                        val of = m.f[o[0]]; val ok = o[1]; val ok2 = (ok + 1) % of.v.size
                        // match uv by vertex id
                        val ua = if (of.v[ok] == fc.v[k]) of.uv[ok] else of.uv[ok2]; val ub = if (of.v[ok] == fc.v[k]) of.uv[ok2] else of.uv[ok]
                        if (near(ua, fc.uv[k]) && near(ub, fc.uv[k2])) { seen[o[0]] = true; q.add(o[0]) }
                    }
                }
            }
            out.add(comp)
        }
        return out
    }

    /** Box-style smart projection: faces are grouped by dominant axis, connected groups become islands, then packed into 0..1. */
    fun smartProject(m: Mesh, margin: Double = 0.01) = keepPins(m) { smartProjectRaw(m, margin) }

    private fun smartProjectRaw(m: Mesh, margin: Double) {
        val axisOf = IntArray(m.f.size) { i -> val n = m.faceNormal(i); val ax = abs(n.x); val ay = abs(n.y); val az = abs(n.z)
            val a = if (ax >= ay && ax >= az) 0 else if (ay >= az) 1 else 2; if (n.axis(a) >= 0) a else a + 3 }
        val adj = HashMap<Long, MutableList<Int>>()
        for (i in m.f.indices) { val v = m.f[i].v; for (k in v.indices) adj.getOrPut(m.edgeKey(v[k], v[(k + 1) % v.size])) { ArrayList() }.add(i) }
        val seen = BooleanArray(m.f.size); val groups = ArrayList<List<Int>>()
        for (s in m.f.indices) {
            if (seen[s]) continue
            val comp = ArrayList<Int>(); val q = ArrayDeque<Int>(); q.add(s); seen[s] = true
            while (q.isNotEmpty()) {
                val c = q.removeFirst(); comp.add(c); val v = m.f[c].v
                for (k in v.indices) for (o in adj[m.edgeKey(v[k], v[(k + 1) % v.size])] ?: continue) if (!seen[o] && axisOf[o] == axisOf[s]) { seen[o] = true; q.add(o) }
            }
            groups.add(comp)
        }
        for (g in groups) {
            val ax = axisOf[g[0]]
            for (fi in g) { val fc = m.f[fi]
                fc.uv = Array(fc.v.size) { k -> val p = m.p[fc.v[k]]
                    when (ax) { 0 -> Vec2(-p.z, p.y); 3 -> Vec2(p.z, p.y); 1 -> Vec2(p.x, -p.z); 4 -> Vec2(p.x, p.z); 2 -> Vec2(p.x, p.y); else -> Vec2(-p.x, p.y) } } }
        }
        pack(m, groups, margin)
    }

    fun packIslands(m: Mesh, margin: Double = 0.01) = keepPins(m) { pack(m, islands(m), margin) }

    /** Shelf packing keeping relative island sizes; the whole layout is uniformly scaled into [0,1]. */
    private fun pack(m: Mesh, groups: List<List<Int>>, margin: Double) {
        if (groups.isEmpty()) return
        class Box(val faces: List<Int>, val minU: Double, val minV: Double, val w: Double, val h: Double) { var x = 0.0; var y = 0.0 }
        val boxes = groups.map { g ->
            var u0 = 1e18; var v0 = 1e18; var u1 = -1e18; var v1 = -1e18
            for (fi in g) for (c in m.f[fi].uv) { u0 = min(u0, c.u); v0 = min(v0, c.v); u1 = max(u1, c.u); v1 = max(v1, c.v) }
            Box(g, u0, v0, max(u1 - u0, 1e-6), max(v1 - v0, 1e-6))
        }.sortedByDescending { it.h }
        val area = boxes.sumOf { (it.w + margin) * (it.h + margin) }
        val rowW = max(sqrt(area) * 1.15, boxes.maxOf { it.w })
        var x = 0.0; var y = 0.0; var rowH = 0.0; var totalW = 0.0
        for (b in boxes) {
            if (x + b.w > rowW && x > 0) { x = 0.0; y += rowH + margin; rowH = 0.0 }
            b.x = x; b.y = y; x += b.w + margin; rowH = max(rowH, b.h); totalW = max(totalW, x - margin)
        }
        val totalH = y + rowH
        val s = 1.0 / max(totalW, totalH)
        for (b in boxes) for (fi in b.faces) { val fc = m.f[fi]
            fc.uv = Array(fc.uv.size) { k -> Vec2((fc.uv[k].u - b.minU + b.x) * s, (fc.uv[k].v - b.minV + b.y) * s) } }
    }

    fun reset(m: Mesh) = smartProject(m)

    /** Moves/rotates/scales UVs of [faces] around their UV centroid. rotation in degrees. */
    fun transform(m: Mesh, faces: Collection<Int>, offset: Vec2, rotation: Double, scale: Vec2) {
        if (faces.isEmpty()) return
        var cu = 0.0; var cv = 0.0; var n = 0
        for (fi in faces) for (c in m.f[fi].uv) { cu += c.u; cv += c.v; n++ }
        cu /= n; cv /= n
        val r = Math.toRadians(rotation); val co = cos(r); val si = sin(r)
        for (fi in faces) { val fc = m.f[fi]
            fc.uv = Array(fc.uv.size) { k -> if (fc.pin?.getOrNull(k) == true) fc.uv[k] else { val du = (fc.uv[k].u - cu) * scale.u; val dv = (fc.uv[k].v - cv) * scale.v
                Vec2(cu + du * co - dv * si + offset.u, cv + du * si + dv * co + offset.v) } } }
    }

    private fun <T> keepPins(m: Mesh, block: () -> T): T {
        val saved = ArrayList<Triple<Int, Int, Vec2>>()
        for ((i, f) in m.f.withIndex()) f.pin?.forEachIndexed { k, p -> if (p && k < f.uv.size) saved.add(Triple(i, k, f.uv[k])) }
        val r = block()
        for ((i, k, uv) in saved) if (i < m.f.size && k < m.f[i].uv.size) m.f[i].uv[k] = uv
        return r
    }

    /** A UV corner is (face index, corner index). */
    fun cornersOfFaces(m: Mesh, faces: Collection<Int>): Set<Pair<Int, Int>> = faces.flatMap { i -> m.f[i].v.indices.map { i to it } }.toSet()

    fun setPin(m: Mesh, corners: Collection<Pair<Int, Int>>, pinned: Boolean) {
        for ((i, k) in corners) { val f = m.f[i]; if (f.pin == null) { if (!pinned) continue; f.pin = BooleanArray(f.v.size) }; f.pin!![k] = pinned }
    }
    fun isPinned(m: Mesh, c: Pair<Int, Int>) = m.f.getOrNull(c.first)?.pin?.getOrNull(c.second) == true

    /** All corners that share the mesh vertex and the UV position of the corner nearest to (u,v) within [radius]. */
    fun pickVertex(m: Mesh, u: Double, v: Double, radius: Double): Set<Pair<Int, Int>> {
        var best: Pair<Int, Int>? = null; var bd = radius
        for ((i, f) in m.f.withIndex()) for (k in f.v.indices) { val d = hypot(f.uv[k].u - u, f.uv[k].v - v); if (d < bd) { bd = d; best = i to k } }
        val b = best ?: return emptySet(); val bf = m.f[b.first]; val bv = bf.v[b.second]; val buv = bf.uv[b.second]
        return cornersWhere(m) { vi, uv -> vi == bv && near(uv, buv) }
    }
    private fun cornersWhere(m: Mesh, pred: (Int, Vec2) -> Boolean): Set<Pair<Int, Int>> { val s = LinkedHashSet<Pair<Int, Int>>(); for ((i, f) in m.f.withIndex()) for (k in f.v.indices) if (pred(f.v[k], f.uv[k])) s.add(i to k); return s }

    /** Nearest UV edge to (u,v) within [radius]; returns the corners of both end points. */
    fun pickEdge(m: Mesh, u: Double, v: Double, radius: Double): Set<Pair<Int, Int>> {
        var best: Triple<Int, Int, Int>? = null; var bd = radius
        for ((i, f) in m.f.withIndex()) for (k in f.v.indices) {
            val a = f.uv[k]; val b = f.uv[(k + 1) % f.v.size]; val dx = b.u - a.u; val dy = b.v - a.v; val l2 = dx * dx + dy * dy
            val t = if (l2 < 1e-18) 0.0 else (((u - a.u) * dx + (v - a.v) * dy) / l2).coerceIn(0.0, 1.0)
            val d = hypot(u - (a.u + dx * t), v - (a.v + dy * t)); if (d < bd) { bd = d; best = Triple(i, k, (k + 1) % f.v.size) }
        }
        val b = best ?: return emptySet(); val f = m.f[b.first]
        val v1 = f.v[b.second]; val u1 = f.uv[b.second]; val v2 = f.v[b.third]; val u2 = f.uv[b.third]
        return cornersWhere(m) { vi, uv -> (vi == v1 && near(uv, u1)) || (vi == v2 && near(uv, u2)) }
    }

    /** Moves/rotates/scales the selected corners around their centroid; pinned corners stay put. */
    fun transformCorners(m: Mesh, corners: Collection<Pair<Int, Int>>, offset: Vec2, rotation: Double, scale: Vec2) {
        if (corners.isEmpty()) return
        val cu = corners.sumOf { m.f[it.first].uv[it.second].u } / corners.size; val cv = corners.sumOf { m.f[it.first].uv[it.second].v } / corners.size
        val r = Math.toRadians(rotation); val co = cos(r); val si = sin(r)
        for ((i, k) in corners) { if (isPinned(m, i to k)) continue; val c = m.f[i].uv[k]; val du = (c.u - cu) * scale.u; val dv = (c.v - cv) * scale.v
            m.f[i].uv[k] = Vec2(cu + du * co - dv * si + offset.u, cv + du * si + dv * co + offset.v) }
    }
}
