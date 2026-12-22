package forge3d.core

import kotlin.math.*

data class Vec2(val u: Double, val v: Double) {
    operator fun plus(o: Vec2) = Vec2(u + o.u, v + o.v)
    operator fun minus(o: Vec2) = Vec2(u - o.u, v - o.v)
    operator fun times(s: Double) = Vec2(u * s, v * s)
}

data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Double) = Vec3(x * s, y * s, z * s)
    operator fun div(s: Double) = Vec3(x / s, y / s, z / s)
    operator fun unaryMinus() = Vec3(-x, -y, -z)
    fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun length() = sqrt(x * x + y * y + z * z)
    fun dist(o: Vec3) = (this - o).length()
    fun normalized(): Vec3 { val l = length(); return if (l < 1e-12) ZERO else this / l }
    fun lerp(o: Vec3, t: Double) = this + (o - this) * t
    fun axis(i: Int) = when (i) { 0 -> x; 1 -> y; else -> z }
    fun withAxis(i: Int, v: Double) = when (i) { 0 -> Vec3(v, y, z); 1 -> Vec3(x, v, z); else -> Vec3(x, y, v) }
    fun toList() = listOf(x, y, z)
    companion object {
        val ZERO = Vec3(0.0, 0.0, 0.0)
        val ONE = Vec3(1.0, 1.0, 1.0)
        fun of(l: List<Any?>, def: Vec3 = ZERO) =
            if (l.size >= 3) Vec3(l[0].asDouble(), l[1].asDouble(), l[2].asDouble()) else def
    }
}

/** TRS transform. Rotation is Euler XYZ in degrees (X applied first, then Y, then Z). */
class Transform(
    var position: Vec3 = Vec3.ZERO,
    var rotation: Vec3 = Vec3.ZERO,
    var scale: Vec3 = Vec3.ONE
) {
    fun copy() = Transform(position, rotation, scale)

    private fun rx(v: Vec3, a: Double): Vec3 { val c = cos(a); val s = sin(a); return Vec3(v.x, v.y * c - v.z * s, v.y * s + v.z * c) }
    private fun ry(v: Vec3, a: Double): Vec3 { val c = cos(a); val s = sin(a); return Vec3(v.x * c + v.z * s, v.y, -v.x * s + v.z * c) }
    private fun rz(v: Vec3, a: Double): Vec3 { val c = cos(a); val s = sin(a); return Vec3(v.x * c - v.y * s, v.x * s + v.y * c, v.z) }
    private fun rad(d: Double) = Math.toRadians(d)

    fun rotate(v: Vec3): Vec3 = rz(ry(rx(v, rad(rotation.x)), rad(rotation.y)), rad(rotation.z))
    fun unrotate(v: Vec3): Vec3 = rx(ry(rz(v, -rad(rotation.z)), -rad(rotation.y)), -rad(rotation.x))
    fun apply(p: Vec3): Vec3 = position + rotate(Vec3(p.x * scale.x, p.y * scale.y, p.z * scale.z))
    fun applyDir(d: Vec3): Vec3 = rotate(Vec3(d.x * scale.x, d.y * scale.y, d.z * scale.z))
    fun inverseApply(p: Vec3): Vec3 {
        val q = unrotate(p - position)
        return Vec3(q.x / nz(scale.x), q.y / nz(scale.y), q.z / nz(scale.z))
    }
    private fun nz(v: Double) = if (abs(v) < 1e-9) 1e-9 else v

    /** Column-major 4x4 (OpenGL layout). */
    fun toMatrix(): FloatArray {
        val c0 = rotate(Vec3(scale.x, 0.0, 0.0)); val c1 = rotate(Vec3(0.0, scale.y, 0.0)); val c2 = rotate(Vec3(0.0, 0.0, scale.z))
        return floatArrayOf(
            c0.x.toFloat(), c0.y.toFloat(), c0.z.toFloat(), 0f,
            c1.x.toFloat(), c1.y.toFloat(), c1.z.toFloat(), 0f,
            c2.x.toFloat(), c2.y.toFloat(), c2.z.toFloat(), 0f,
            position.x.toFloat(), position.y.toFloat(), position.z.toFloat(), 1f
        )
    }

    fun isMirrored() = scale.x * scale.y * scale.z < 0
}

object Mat {
    fun identity() = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
    fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(16)
        for (c in 0..3) for (rr in 0..3) {
            var s = 0f
            for (k in 0..3) s += a[k * 4 + rr] * b[c * 4 + k]
            r[c * 4 + rr] = s
        }
        return r
    }
    fun point(m: FloatArray, p: Vec3) = Vec3(
        m[0] * p.x + m[4] * p.y + m[8] * p.z + m[12],
        m[1] * p.x + m[5] * p.y + m[9] * p.z + m[13],
        m[2] * p.x + m[6] * p.y + m[10] * p.z + m[14]
    )

    /** Euler XYZ degrees (R = Rz*Ry*Rx) -> quaternion [x,y,z,w]. */
    fun eulerToQuat(r: Vec3): DoubleArray {
        val hx = Math.toRadians(r.x) / 2; val hy = Math.toRadians(r.y) / 2; val hz = Math.toRadians(r.z) / 2
        val qx = doubleArrayOf(sin(hx), 0.0, 0.0, cos(hx)); val qy = doubleArrayOf(0.0, sin(hy), 0.0, cos(hy)); val qz = doubleArrayOf(0.0, 0.0, sin(hz), cos(hz))
        return qmul(qz, qmul(qy, qx))
    }
    private fun qmul(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
        a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
        a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
        a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
        a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]
    )
    fun quatToEuler(q: DoubleArray): Vec3 {
        val x = q[0]; val y = q[1]; val z = q[2]; val w = q[3]
        val r00 = 1 - 2 * (y * y + z * z); val r10 = 2 * (x * y + z * w)
        val r20 = 2 * (x * z - y * w); val r21 = 2 * (y * z + x * w); val r22 = 1 - 2 * (x * x + y * y)
        val b = asin((-r20).coerceIn(-1.0, 1.0))
        return Vec3(Math.toDegrees(atan2(r21, r22)), Math.toDegrees(b), Math.toDegrees(atan2(r10, r00)))
    }
}
