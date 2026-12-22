package forge3d.core

/** Rational B-spline surface; the object's vertices are the U x V control grid (row major). */
object Nurbs {
    fun surface(grid: Mesh, params: Map<String, Any?>): Mesh {
        val u = params["u"].asInt(0); val v = params["v"].asInt(0)
        if (u < 2 || v < 2 || grid.p.size != u * v) return grid
        val res = params["resolution"].asInt(24).coerceIn(2, 128); val w = params["weights"].asList()
        fun basis(n: Int, degree: Int, t: Double): DoubleArray {
            val d = degree.coerceIn(1, n - 1); val knots = DoubleArray(n + d + 1) { ((it - d).coerceIn(0, n - d)).toDouble() / (n - d) }
            val x = t.coerceAtMost(1.0 - 1e-12)
            val b = DoubleArray(n + d) { if (x >= knots[it] && x < knots[it + 1]) 1.0 else 0.0 }
            for (k in 1..d) for (i in 0 until n + d - k) {
                val l = knots[i + k] - knots[i]; val r = knots[i + k + 1] - knots[i + 1]
                b[i] = (if (l > 0) (x - knots[i]) / l * b[i] else 0.0) + (if (r > 0) (knots[i + k + 1] - x) / r * b[i + 1] else 0.0)
            }
            return b.copyOf(n)
        }
        val degree = params["degree"].asInt(3); val m = Mesh()
        for (j in 0..res) { val bv = basis(v, degree, j.toDouble() / res)
            for (i in 0..res) { val bu = basis(u, degree, i.toDouble() / res); var sum = Vec3.ZERO; var total = 0.0
                for (b in 0 until v) for (a in 0 until u) { val k = bu[a] * bv[b] * (w.getOrNull(b * u + a)?.asDouble(1.0) ?: 1.0); sum += grid.p[b * u + a] * k; total += k }
                m.p.add(sum / total) } }
        for (j in 0 until res) for (i in 0 until res) { val a = j * (res + 1) + i; m.addFace(a, a + res + 1, a + res + 2, a + 1) }
        return m
    }
}
