package forge3d.core

import kotlin.math.*

object Extras {
    private fun Mesh.append(o: Mesh, at: Vec3) { val base = p.size; o.p.forEach { p.add(it + at) }; o.f.forEach { c -> addFace(*IntArray(c.v.size) { c.v[it] + base }) } }

    fun spiral(r0: Double, r1: Double, turns: Double) = Mesh().also { m ->
        val n = (turns * 8).toInt().coerceIn(4, 400)
        for (i in 0..n) { val t = i.toDouble() / n; val a = t * turns * 2 * PI; val r = r0 + (r1 - r0) * t; m.p.add(Vec3(cos(a) * r, 0.0, sin(a) * r)) }
    }

    fun roundedRect(w: Double, h: Double, r: Double) = Mesh().also { m ->
        val c = r.coerceIn(0.001, min(w, h) / 2)
        for ((q, s) in listOf(1 to 1, -1 to 1, -1 to -1, 1 to -1).withIndex()) for (i in 0..4) {
            val a = (q + i / 4.0) * PI / 2
            m.p.add(Vec3(s.first * (w / 2 - c) + cos(a) * c, s.second * (h / 2 - c) + sin(a) * c, 0.0))
        }
    }

    fun rail(length: Double, gauge: Double, sleepers: Int) = Mesh().also { m ->
        for (x in listOf(-gauge / 2, gauge / 2)) m.append(Primitives.cube(0.06, 0.1, length), Vec3(x, 0.1, 0.0))
        val n = sleepers.coerceIn(2, 100)
        for (i in 0 until n) m.append(Primitives.cube(gauge * 1.35, 0.05, length / n * 0.45), Vec3(0.0, 0.025, -length / 2 + length * (i + 0.5) / n))
    }

    /** Ball joint: a sphere with a shaft above and below. */
    fun joint(radius: Double, length: Double) = Mesh().also { m ->
        m.append(Primitives.uvSphere(radius, 24, 12), Vec3.ZERO)
        for (s in listOf(-1.0, 1.0)) m.append(Primitives.cylinder(radius * 0.45, length, 24), Vec3(0.0, s * (radius * 0.8 + length / 2), 0.0))
    }

    private fun neighbours(m: Mesh): List<Set<Int>> {
        val n = List(m.p.size) { HashSet<Int>() }
        for (c in m.f) for (i in c.v.indices) { val a = c.v[i]; val b = c.v[(i + 1) % c.v.size]; n[a].add(b); n[b].add(a) }
        return n
    }

    private fun edgeUse(m: Mesh): Map<Pair<Int, Int>, Int> = HashMap<Pair<Int, Int>, Int>().also { use ->
        for (c in m.f) for (i in c.v.indices) { val a = c.v[i]; val b = c.v[(i + 1) % c.v.size]; use.merge(min(a, b) to max(a, b), 1, Int::plus) }
    }

    /** Taubin smoothing: evens out the surface without shrinking it. Open borders stay put. */
    fun relax(m: Mesh, iterations: Int) {
        val nb = neighbours(m); val border = edgeUse(m).filterValues { it == 1 }.keys.flatMap { listOf(it.first, it.second) }.toHashSet()
        repeat(iterations.coerceIn(1, 50)) {
            for (k in listOf(0.5, -0.53)) {
                val old = m.p.toList()
                for (i in old.indices) if (i !in border && nb[i].isNotEmpty()) {
                    val avg = nb[i].fold(Vec3.ZERO) { s, j -> s + old[j] } / nb[i].size.toDouble()
                    m.p[i] = old[i] + (avg - old[i]) * k
                }
            }
        }
    }

    fun report(m: Mesh): Map<String, Int> {
        val use = edgeUse(m); val used = m.f.flatMap { it.v.asList() }.toHashSet()
        return mapOf("boundary_edges" to use.values.count { it == 1 }, "nonmanifold_edges" to use.values.count { it > 2 }, "loose_vertices" to m.p.size - used.size)
    }

    /** Voxel remesh of a closed surface: winding-number fill along Z (overlapping parts stay solid), boundary quads, then relax. */
    fun voxelRemesh(src: Mesh, resolution: Int): Mesh {
        if (src.f.isEmpty() || report(src).getValue("boundary_edges") > 0) throw ToolError("Voxel remesh needs a closed surface.")
        val lo = DoubleArray(3) { a -> src.p.minOf { it.axis(a) } }; val hi = DoubleArray(3) { a -> src.p.maxOf { it.axis(a) } }
        val h = (0..2).maxOf { hi[it] - lo[it] } / resolution.coerceIn(8, 96)
        if (h <= 0) throw ToolError("Mesh is flat.")
        val n = IntArray(3) { ceil((hi[it] - lo[it]) / h).toInt().coerceAtLeast(1) }
        val hits = Array(n[0] * n[1]) { ArrayList<Pair<Double, Int>>() }
        // Tiny irrational offsets keep sample rays off shared edges.
        fun sx(i: Int) = lo[0] + (i + 0.5 + 1.3e-5) * h
        fun sy(j: Int) = lo[1] + (j + 0.5 + 2.7e-5) * h
        for (c in src.f) for (t in 1 until c.v.size - 1) {
            val a = src.p[c.v[0]]; val b = src.p[c.v[t]]; val d = src.p[c.v[t + 1]]
            val det = (b.x - a.x) * (d.y - a.y) - (d.x - a.x) * (b.y - a.y); if (abs(det) < 1e-14) continue
            for (i in 0 until n[0]) { val x = sx(i); if (x < minOf(a.x, b.x, d.x) || x > maxOf(a.x, b.x, d.x)) continue
                for (j in 0 until n[1]) { val y = sy(j)
                    val u = ((x - a.x) * (d.y - a.y) - (d.x - a.x) * (y - a.y)) / det
                    val v = ((b.x - a.x) * (y - a.y) - (x - a.x) * (b.y - a.y)) / det
                    if (u >= 0 && v >= 0 && u + v <= 1) hits[i * n[1] + j].add(a.z + u * (b.z - a.z) + v * (d.z - a.z) to if (det > 0) 1 else -1)
                } }
        }
        fun inside(i: Int, j: Int, k: Int) = i in 0 until n[0] && j in 0 until n[1] && k in 0 until n[2] &&
            hits[i * n[1] + j].sumOf { if (it.first < lo[2] + (k + 0.5) * h) it.second else 0 } != 0
        val out = Mesh(); val ids = HashMap<Triple<Int, Int, Int>, Int>()
        fun vert(c: IntArray) = ids.getOrPut(Triple(c[0], c[1], c[2])) { out.p.add(Vec3(lo[0] + c[0] * h, lo[1] + c[1] * h, lo[2] + c[2] * h)); out.p.lastIndex }
        for (i in 0 until n[0]) for (j in 0 until n[1]) for (k in 0 until n[2]) if (inside(i, j, k)) for (a in 0..2) for (s in listOf(-1, 1)) {
            val q = intArrayOf(i, j, k); q[a] += s
            if (inside(q[0], q[1], q[2])) continue
            val u = (a + 1) % 3; val w = (a + 2) % 3
            val quad = listOf(0 to 0, 1 to 0, 1 to 1, 0 to 1).map { (du, dw) -> val c = intArrayOf(i, j, k); if (s > 0) c[a]++; c[u] += du; c[w] += dw; vert(c) }
            out.addFace(*(if (s > 0) quad else quad.reversed()).toIntArray())
        }
        relax(out, 4)
        return out
    }

    /** 2x2x2 lattice over the bounding box; each corner has its own offset. */
    fun lattice(src: Mesh, offset: (Int) -> Vec3): Mesh {
        val m = src.copy(); if (m.p.isEmpty()) return m
        val lo = DoubleArray(3) { a -> m.p.minOf { it.axis(a) } }; val size = DoubleArray(3) { a -> (m.p.maxOf { it.axis(a) } - lo[a]).coerceAtLeast(1e-9) }
        for (i in m.p.indices) {
            val v = m.p[i]; val t = DoubleArray(3) { (v.axis(it) - lo[it]) / size[it] }
            var d = Vec3.ZERO
            for (c in 0..7) { var w = 1.0; for (a in 0..2) w *= if (c shr a and 1 == 1) t[a] else 1 - t[a]; d += offset(c) * w }
            m.p[i] = v + d
        }
        return m
    }

    /** Bends [src] along a path: the chosen axis follows the arc length, the other two ride on the frame. */
    fun curveDeform(src: Mesh, path: List<Vec3>, axis: Int): Mesh {
        val m = src.copy(); if (m.p.isEmpty() || path.size < 2) return m
        val len = DoubleArray(path.size); for (i in 1 until path.size) len[i] = len[i - 1] + path[i].dist(path[i - 1])
        val min = m.p.minOf { it.axis(axis) }; val span = (m.p.maxOf { it.axis(axis) } - min).coerceAtLeast(1e-9)
        // Parallel-transported side vectors, so the mesh does not flip where the path turns.
        val tan = path.indices.map { (path[min(it + 1, path.lastIndex)] - path[max(it - 1, 0)]).normalized() }
        // Start the frame on the next axis, so a straight path along [axis] leaves the mesh unrotated.
        fun unit(a: Int) = Vec3.ZERO.withAxis(a % 3, 1.0)
        var side = unit(axis + 1).let { u -> if (abs(u.dot(tan[0])) < 0.99) u else unit(axis + 2) }
        val sides = tan.map { t -> side = (side - t * side.dot(t)).normalized(); side }
        for (i in m.p.indices) {
            val v = m.p[i]; val s = (v.axis(axis) - min) / span * len.last()
            var k = 1; while (k < path.lastIndex && len[k] < s) k++
            val f = ((s - len[k - 1]) / (len[k] - len[k - 1]).coerceAtLeast(1e-12)).coerceIn(0.0, 1.0)
            val t = tan[k - 1].lerp(tan[k], f).normalized(); val a = sides[k - 1].lerp(sides[k], f).normalized()
            m.p[i] = path[k - 1].lerp(path[k], f) + a * v.axis((axis + 1) % 3) + t.cross(a) * v.axis((axis + 2) % 3)
        }
        return m
    }
}
