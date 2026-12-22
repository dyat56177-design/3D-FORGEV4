package forge3d.core

import kotlin.math.*

/** Non-destructive deformations along [axis] (0=X, 1=Y, 2=Z). Zero amount leaves the mesh unchanged. */
object Deform {
    val TYPES = listOf("bend", "twist", "taper", "shear", "stretch")
    fun defaults(type: String): MutableMap<String, Any?> = mutableMapOf("axis" to if (type == "bend") 0.0 else 1.0,
        (if (type == "bend" || type == "twist") "angle" else "amount") to 0.0)

    fun run(type: String, src: Mesh, params: Map<String, Any?>): Mesh {
        val m = src.copy(); val (lo, hi) = m.bounds() ?: return m
        val a = params["axis"].asInt(1).coerceIn(0, 2); val b = (a + 1) % 3; val c = (a + 2) % 3
        val len = hi.axis(a) - lo.axis(a); if (len < 1e-9) return m
        val mid = (lo + hi) / 2.0
        val angle = Math.toRadians(params["angle"].asDouble(0.0)); val amount = params["amount"].asDouble(0.0)
        for (i in m.p.indices) {
            val d = m.p[i] - mid
            var x = d.axis(a); var y = d.axis(b); var z = d.axis(c)
            val t = x / len + 0.5
            when (type) {
                "bend" -> if (abs(angle) > 1e-6) { val r = len / angle; val phi = x / r; val k = r - y; x = sin(phi) * k; y = r - cos(phi) * k }
                "twist" -> { val q = angle * (t - 0.5); val u = y; y = u * cos(q) - z * sin(q); z = u * sin(q) + z * cos(q) }
                "taper" -> { val s = max(0.0, 1.0 + amount * t); y *= s; z *= s }
                "shear" -> y += amount * x
                "stretch" -> { val k = max(0.05, 1.0 + amount); x *= k; y /= sqrt(k); z /= sqrt(k) }
            }
            m.p[i] = mid.withAxis(a, mid.axis(a) + x).withAxis(b, mid.axis(b) + y).withAxis(c, mid.axis(c) + z)
        }
        for (f in m.f) f.nrm = null
        return m
    }
}
