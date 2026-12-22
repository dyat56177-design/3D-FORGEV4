package forge3d.core

import kotlin.math.*

/** Sweeps a circular profile along the control points (the object's vertices, in order). */
object Curve {
    fun defaults(): MutableMap<String, Any?> = mutableMapOf("radius" to 0.06, "end_scale" to 1.0, "sides" to 12.0,
        "resolution" to 10.0, "smooth" to true, "closed" to false, "caps" to true, "wall" to 0.0, "operand" to "", "bezier" to false)

    /** Centripetal Catmull-Rom through every point, or the raw polyline when not smooth. */
    fun path(input: List<Vec3>, res: Int, smooth: Boolean, closed: Boolean): List<Vec3> {
        val c = input.filterIndexed { i, v -> i == 0 || v.dist(input[i - 1]) > 1e-6 }.toMutableList()
        if (closed && c.size > 1 && c.first().dist(c.last()) < 1e-6) c.removeAt(c.lastIndex)
        val n = c.size
        if (!smooth || n < 3) return c
        fun at(i: Int) = if (closed) c[Math.floorMod(i, n)] else when {
            i < 0 -> c[0] * 2.0 - c[1]; i >= n -> c[n - 1] * 2.0 - c[n - 2]; else -> c[i] }
        val out = ArrayList<Vec3>()
        for (i in 0 until if (closed) n else n - 1) {
            val q = Array(4) { at(i - 1 + it) }
            val t = DoubleArray(4)
            for (k in 1..3) t[k] = t[k - 1] + max(sqrt(q[k].dist(q[k - 1])), 1e-4)
            fun mix(a: Vec3, b: Vec3, ta: Double, tb: Double, x: Double) = a.lerp(b, (x - ta) / (tb - ta))
            for (s in 0 until res) {
                val x = t[1] + (t[2] - t[1]) * s / res
                val a = mix(q[0], q[1], t[0], t[1], x); val b = mix(q[1], q[2], t[1], t[2], x); val d = mix(q[2], q[3], t[2], t[3], x)
                out.add(mix(mix(a, b, t[0], t[2], x), mix(b, d, t[1], t[3], x), t[1], t[2], x))
            }
        }
        if (!closed) out.add(c.last())
        return out
    }

    val HANDLES = listOf("auto", "vector", "aligned", "free")

    /** Per control point: radius factor, handle type, out handle xyz, in handle xyz (offsets from the point). */
    fun knot(params: Map<String, Any?>, i: Int): List<Double> =
        (params["knots"].asList().getOrNull(i) as? List<*>)?.map { it.asDouble() }?.takeIf { it.size == 8 } ?: listOf(1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)

    /** Effective (in, out) handles of point [i]. */
    fun handles(p: List<Vec3>, params: Map<String, Any?>, i: Int, closed: Boolean): Pair<Vec3, Vec3> {
        val n = p.size; val k = knot(params, i)
        val prev = if (i > 0 || closed) p[(i + n - 1) % n] else p[0] * 2.0 - p[1]
        val next = if (i < n - 1 || closed) p[(i + 1) % n] else p[n - 1] * 2.0 - p[n - 2]
        val out = Vec3(k[2], k[3], k[4]); val inn = Vec3(k[5], k[6], k[7])
        return when (k[1].toInt()) {
            1 -> (prev - p[i]) / 3.0 to (next - p[i]) / 3.0
            2 -> out.normalized() * -inn.length() to out
            3 -> inn to out
            else -> ((next - prev) / 6.0).let { it * -1.0 to it }
        }
    }

    private fun bezier(p: List<Vec3>, params: Map<String, Any?>, res: Int, closed: Boolean): List<Vec3> {
        val out = ArrayList<Vec3>(); val n = p.size
        for (i in 0 until if (closed) n else n - 1) {
            val j = (i + 1) % n
            val a = p[i] + handles(p, params, i, closed).second; val b = p[j] + handles(p, params, j, closed).first
            for (s in 0 until res) { val t = s.toDouble() / res; val u = 1 - t
                out.add(p[i] * (u * u * u) + a * (3 * u * u * t) + b * (3 * u * t * t) + p[j] * (t * t * t)) }
        }
        if (!closed) out.add(p.last())
        return out
    }

    /** The line a curve object actually shows (object space); closed curves repeat their first point. */
    fun centerline(o: SceneObject): List<Vec3> {
        val p = o.mesh.p; val params = o.modifiers.firstOrNull { it.type == "curve" }?.params ?: emptyMap<String, Any?>()
        val closed = params["closed"].asBool(false) && p.size > 2
        val pts = if (params["bezier"].asBool(false) && p.size > 1) bezier(p, params, 16, closed) else path(p, 16, params["smooth"].asBool(true), closed)
        return if (closed) pts + pts.first() else pts
    }

    /** Ramer-Douglas-Peucker: turns a finger stroke into a few control points. */
    fun simplify(p: List<Vec3>, tol: Double): List<Vec3> {
        if (p.size < 3) return p
        val a = p.first(); val d = p.last() - a; val l = d.dot(d)
        fun off(v: Vec3) = v.dist(a + d * (if (l < 1e-12) 0.0 else ((v - a).dot(d) / l).coerceIn(0.0, 1.0)))
        val far = (1 until p.lastIndex).maxByOrNull { off(p[it]) }!!
        return if (off(p[far]) <= tol) listOf(a, p.last()) else simplify(p.subList(0, far + 1), tol).dropLast(1) + simplify(p.subList(far, p.size), tol)
    }

    private fun rotate(v: Vec3, axis: Vec3, a: Double) = v * cos(a) + axis.cross(v) * sin(a) + axis * (axis.dot(v) * (1 - cos(a)))
    private fun transport(v: Vec3, from: Vec3, to: Vec3): Vec3 {
        val x = from.cross(to); val s = x.length()
        return if (s < 1e-9) v else rotate(v, x / s, atan2(s, from.dot(to)))
    }

    fun tube(control: List<Vec3>, params: Map<String, Any?>, shape: List<Pair<Double, Double>>? = null): Mesh {
        val closed = params["closed"].asBool(false) && control.size > 2
        val res = params["resolution"].asInt(10).coerceIn(1, 32)
        val bez = params["bezier"].asBool(false) && control.size > 1
        val pts = if (bez) bezier(control, params, res, closed) else path(control, res, params["smooth"].asBool(true), closed)
        val m = Mesh(); val n = pts.size
        if (n < 2) return m
        val r = params["radius"].asDouble(0.06).coerceIn(0.001, 100.0)
        val end = params["end_scale"].asDouble(1.0).coerceIn(0.01, 10.0)
        val sides = shape?.size ?: params["sides"].asInt(12).coerceIn(3, 64)
        val tan = List(n) { i ->
            val a = if (closed) pts[(i + n - 1) % n] else pts[max(i - 1, 0)]
            val b = if (closed) pts[(i + 1) % n] else pts[min(i + 1, n - 1)]
            val d = (b - a).normalized()
            if (d.length() > 0) d else (pts[min(i + 1, n - 1)] - pts[i]).normalized()
        }
        // Radius along the path: taper times the per-point factors, interpolated between neighbours.
        val perSeg = if (bez || (params["smooth"].asBool(true) && control.size > 2)) res else 1
        fun radAt(i: Int): Double {
            val u = i.toDouble() / perSeg; val a = u.toInt(); val f = u - a; val c = control.size
            val k = knot(params, a % c)[0] * (1 - f) + knot(params, (a + 1) % c)[0] * f
            return r * k.coerceIn(0.01, 20.0) * (if (closed) 1.0 else 1.0 + (end - 1.0) * i / (n - 1))
        }
        // Parallel-transport frames: no sudden flips at inflections or vertical segments.
        val up = if (abs(tan[0].y) < 0.9) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)
        val nor = arrayListOf(tan[0].cross(up).normalized())
        for (i in 1 until n) nor.add(transport(nor[i - 1], tan[i - 1], tan[i]))
        var twist = 0.0
        if (closed) { val back = transport(nor[n - 1], tan[n - 1], tan[0]); twist = atan2(back.cross(nor[0]).dot(tan[0]), back.dot(nor[0])) }
        for (i in 0 until n) {
            val u = rotate(nor[i], tan[i], twist * i / n); val w = tan[i].cross(u)
            val rad = radAt(i)
            for (k in 0 until sides) { val a = 2 * PI * k / sides; val (x, y) = shape?.get(k) ?: (cos(a) to sin(a)); m.p.add(pts[i] + u * (x * rad) + w * (y * rad)) }
        }
        var len = 0.0
        for (i in 0 until if (closed) n else n - 1) {
            val j = (i + 1) % n; val next = len + pts[i].dist(pts[j])
            for (k in 0 until sides) {
                val l = (k + 1) % sides
                val f = m.addFace(i * sides + k, i * sides + l, j * sides + l, j * sides + k)
                val u0 = k.toDouble() / sides; val u1 = (k + 1.0) / sides
                m.f[f].uv = arrayOf(Vec2(u0, len), Vec2(u1, len), Vec2(u1, next), Vec2(u0, next))
            }
            len = next
        }
        val wall = params["wall"].asDouble(0.0)
        if (wall > 0) {
            // Pipe: a second, inward-facing shell, joined to the outer one by rings at open ends.
            val off = m.p.size
            for (v in 0 until off) {
                val i = v / sides; val rad = radAt(i)
                m.p.add(pts[i].lerp(m.p[v], max(rad - wall, rad * 0.05) / rad))
            }
            for (f in m.f.toList()) m.f.add(f.copy().also { g -> g.v = IntArray(4) { off + f.v[3 - it] }; g.uv = Array(4) { f.uv[3 - it] } })
            if (!closed) for (k in 0 until sides) {
                val l = (k + 1) % sides; val e = (n - 1) * sides
                m.addFace(l, k, off + k, off + l)
                m.addFace(e + k, e + l, off + e + l, off + e + k)
            }
        } else if (!closed && params["caps"].asBool(true)) {
            m.addFace(*IntArray(sides) { sides - 1 - it })
            m.addFace(*IntArray(sides) { (n - 1) * sides + it })
        }
        return m
    }

    fun cable() = Mesh(mutableListOf(Vec3(-1.0, 0.0, 0.0), Vec3(-0.4, 0.5, 0.3), Vec3(0.3, 0.1, -0.3), Vec3(1.0, 0.4, 0.0)))

    fun spring(radius: Double, height: Double, turns: Double): Mesh {
        val t = turns.coerceIn(0.5, 40.0); val n = ceil(t * 8).toInt()
        return Mesh(MutableList(n + 1) { val a = 2 * PI * t * it / n; Vec3(cos(a) * radius, height * it / n, sin(a) * radius) })
    }
}
