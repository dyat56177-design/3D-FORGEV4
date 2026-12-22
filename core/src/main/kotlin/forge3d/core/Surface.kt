package forge3d.core

import kotlin.math.*

object Surface {
    /** [n] points spaced evenly by arc length along an open polyline. */
    fun resample(p: List<Vec3>, n: Int): List<Vec3> {
        val d = DoubleArray(p.size); for (i in 1 until p.size) d[i] = d[i - 1] + p[i].dist(p[i - 1])
        var j = 1
        return List(n) { k ->
            val s = d.last() * k / (n - 1)
            while (j < p.lastIndex && d[j] < s) j++
            p[j - 1].lerp(p[j], if (d[j] - d[j - 1] < 1e-12) 0.0 else ((s - d[j - 1]) / (d[j] - d[j - 1])).coerceIn(0.0, 1.0))
        }
    }

    /** Ruled surface between two smoothed curves, subdivided [segments] times across. */
    fun loft(a: List<Vec3>, b: List<Vec3>, segments: Int): Mesh = loft(listOf(a, b).map { Curve.path(it, 12, true, false) }, segments)

    /** Surface through two or more cross-section polylines, in order. */
    fun loft(sections: List<List<Vec3>>, segments: Int, fine: Boolean = false): Mesh {
        val m = Mesh(); val use = sections.filter { it.size >= 2 }; if (use.size < 2) return m
        val n = use.maxOf { it.size }.coerceIn(16, 128)
        val rings = use.map { resample(it, n) }
        val rows = segments.coerceIn(1, 64)
        for (i in 0 until n) m.p.add(rings[0][i])
        for (s in 1 until rings.size) for (r in 1..rows) for (i in 0 until n) m.p.add(rings[s - 1][i].lerp(rings[s][i], r.toDouble() / rows))
        for (r in 0 until rows * (rings.size - 1)) for (i in 0 until n - 1) m.addFace(r * n + i, r * n + i + 1, (r + 1) * n + i + 1, (r + 1) * n + i)
        m.mergeByDistance(1e-6) // closes the seam of closed sections
        return m
    }

    /** Control points of a closed outline, flattened on its two widest axes, max half-size 1, counter-clockwise. */
    fun profile(points: List<Vec3>): List<Pair<Double, Double>>? {
        if (points.size < 3) return null
        val pts = Curve.path(points, 4, true, true)
        val mid = pts.fold(Vec3.ZERO) { s, v -> s + v } / pts.size.toDouble()
        val axes = (0..2).sortedByDescending { a -> pts.maxOf { it.axis(a) } - pts.minOf { it.axis(a) } }
        val flat = pts.map { (it - mid).axis(axes[0]) to (it - mid).axis(axes[1]) }
        val size = flat.maxOf { max(abs(it.first), abs(it.second)) }; if (size < 1e-9) return null
        var area = 0.0
        for (i in flat.indices) { val q = flat[(i + 1) % flat.size]; area += flat[i].first * q.second - q.first * flat[i].second }
        val out = flat.map { it.first / size to it.second / size }
        return if (area < 0) out.reversed() else out
    }

    /** Single closed stair solid with shared vertices (no internal faces). */
    fun stair(steps: Int, width: Double, rise: Double, run: Double): Mesh {
        val m = Mesh(); val n = steps.coerceIn(1, 64); val ids = HashMap<Int, Int>()
        fun v(z: Int, y: Int, side: Int) = ids.getOrPut((z * 100 + y) * 2 + side) { m.p.add(Vec3((side - 0.5) * width, y * rise, z * run)); m.p.lastIndex }
        for (i in 0 until n) {
            m.addFace(v(i, i + 1, 0), v(i + 1, i + 1, 0), v(i + 1, i + 1, 1), v(i, i + 1, 1))
            m.addFace(v(i, i, 0), v(i, i + 1, 0), v(i, i + 1, 1), v(i, i, 1))
            m.addFace(v(i, 0, 0), v(i, 0, 1), v(i + 1, 0, 1), v(i + 1, 0, 0))
            m.addFace(v(n, i, 0), v(n, i, 1), v(n, i + 1, 1), v(n, i + 1, 0))
            for (j in 0..i) {
                m.addFace(v(i, j, 0), v(i + 1, j, 0), v(i + 1, j + 1, 0), v(i, j + 1, 0))
                m.addFace(v(i, j + 1, 1), v(i + 1, j + 1, 1), v(i + 1, j, 1), v(i, j, 1))
            }
        }
        return m
    }

    /** Threaded rod along Y with a real helical ridge. A head adds a separate hex shell (a bolt). */
    fun screw(radius: Double, length: Double, pitch: Double, head: Boolean): Mesh {
        val m = Mesh(); val s = 24; val p = pitch.coerceAtLeast(0.02)
        val n = ceil(length / p * 8).toInt().coerceIn(2, 600)
        for (i in 0..n) for (k in 0 until s) {
            val y = length * i / n; val t = y / p - k.toDouble() / s
            val r = radius * (0.82 + 0.18 * (1 - abs(2 * (t - floor(t)) - 1))); val a = 2 * PI * k / s
            m.p.add(Vec3(r * cos(a), y, r * sin(a)))
        }
        for (i in 0 until n) for (k in 0 until s) { val l = (k + 1) % s; m.addFace(i * s + k, (i + 1) * s + k, (i + 1) * s + l, i * s + l) }
        m.addFace(*IntArray(s) { it }); m.addFace(*IntArray(s) { n * s + s - 1 - it })
        if (head) {
            val h = Primitives.create("cylinder", mapOf("radius" to radius * 1.8, "height" to radius * 1.2, "segments" to 6.0))
            val off = m.p.size; val top = length - h.bounds()!!.first.y
            h.p.forEach { m.p.add(it + Vec3(0.0, top, 0.0)) }
            h.f.forEach { f -> m.f.add(f.copy().also { g -> g.v = IntArray(f.v.size) { off + f.v[it] } }) }
        }
        return m
    }
}
