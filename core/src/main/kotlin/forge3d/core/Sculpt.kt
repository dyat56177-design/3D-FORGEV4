package forge3d.core

import kotlin.math.*

/** One sculpt stroke in object space. Feed hit points to [move]; the mesh is edited in place. */
class SculptStroke(
    private val mesh: Mesh, private val brush: String, private val radius: Double, private val strength: Double,
    private val hardness: Double = 0.0, symmetry: Set<Int> = emptySet(),
    private val mask: MutableMap<Int, Double> = HashMap(), private val invert: Boolean = false, private val smoothing: Double = 0.3
) {
    companion object { val BRUSHES = listOf("draw", "clay", "grab", "smooth", "inflate", "pinch", "crease", "flatten", "scrape", "mask", "clay_strips", "blob") }
    private val passes = symmetry.fold(listOf(emptyList<Int>())) { acc, a -> acc + acc.map { it + a } }
    private var last: Vec3? = null
    private var grab: List<Map<Int, Double>>? = null
    private val near by lazy {
        val n = Array(mesh.p.size) { HashSet<Int>() }
        for (e in mesh.edges()) { n[e[0]].add(e[1]); n[e[1]].add(e[0]) }
        n
    }

    private fun mirror(v: Vec3, axes: List<Int>) = axes.fold(v) { q, a -> q.withAxis(a, -q.axis(a)) }

    private fun weights(c: Vec3): Map<Int, Double> {
        val out = HashMap<Int, Double>(); val h = hardness.coerceIn(0.0, 0.99)
        for (i in mesh.p.indices) {
            val d = mesh.p[i].dist(c) / radius
            if (d >= 1) continue
            val x = max(0.0, (d - h) / (1 - h))
            val w = (1 - x * x).pow(2) * (if (brush == "mask") 1.0 else 1 - (mask[i] ?: 0.0))
            if (w > 0) out[i] = w
        }
        return out
    }

    fun move(target: Vec3) {
        val prev = last
        if (brush == "grab") {
            if (prev == null) grab = passes.map { weights(mirror(target, it)) }
            else passes.forEachIndexed { k, axes ->
                val d = mirror(target - prev, axes)
                for ((i, w) in grab!![k]) mesh.p[i] = mesh.p[i] + d * w
            }
            last = target
        } else {
            val to = prev?.lerp(target, 1 - smoothing.coerceIn(0.0, 0.9)) ?: target
            val steps = if (prev == null) 1 else max(1, ceil(prev.dist(to) / (radius * 0.25)).toInt()).coerceAtMost(32)
            if (prev != null && prev.dist(to) < radius * 0.05) return
            for (s in 1..steps) { val c = prev?.lerp(to, s.toDouble() / steps) ?: to; for (axes in passes) dab(mirror(c, axes)) }
            last = to
        }
        for (f in mesh.f) f.nrm = null
    }

    private fun dab(c: Vec3) {
        val w = weights(c); if (w.isEmpty()) return
        if (brush == "mask") { for ((i, v) in w) mask[i] = if (invert) max(0.0, (mask[i] ?: 0.0) - v) else max(mask[i] ?: 0.0, v); return }
        val vn = mesh.vertexNormals(); val sum = w.values.sum()
        val n = w.entries.fold(Vec3.ZERO) { a, e -> a + vn[e.key] * e.value }.normalized()
        val avg = w.entries.fold(Vec3.ZERO) { a, e -> a + mesh.p[e.key] * e.value } / sum
        val sign = if (invert) -1.0 else 1.0
        val step = radius * 0.1 * strength * sign
        val old = mesh.p.toList()
        for ((i, k) in w) {
            var p = old[i]
            val toCenter = (c - p) - n * (c - p).dot(n)
            when (brush) {
                "draw" -> p += n * (step * k)
                "inflate" -> p += vn[i] * (step * k)
                "clay" -> { val h = (p - (avg + n * (radius * 0.2 * sign))).dot(n) * sign; if (h < 0) p -= n * (h * sign * k * strength * 0.5) }
                "smooth" -> if (near[i].isNotEmpty()) p = p.lerp(near[i].fold(Vec3.ZERO) { a, j -> a + old[j] } / near[i].size.toDouble(), k * strength)
                "clay_strips" -> { val h = (p - (avg + n * (radius * 0.15 * sign))).dot(n) * sign; if (h < 0) p -= n * (h * sign * strength * 0.5 * min(1.0, k * 3)) }
                "blob" -> p += vn[i] * (step * k) - toCenter * (k * strength * 0.15 * sign)
                "pinch" -> p += toCenter * (k * strength * 0.2 * sign)
                "crease" -> p += toCenter * (k * strength * 0.15) - n * (step * k)
                "flatten" -> p -= n * ((p - avg).dot(n) * k * strength)
                "scrape" -> { val h = (p - avg).dot(n); if (h > 0) p -= n * (h * k * strength) }
            }
            mesh.p[i] = p
        }
    }
}
