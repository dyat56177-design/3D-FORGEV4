package app.forge3d.studio.gl

import android.opengl.Matrix
import kotlin.math.*

/** Orbit camera around a target. Fields are volatile because the UI and GL threads both touch them. */
class OrbitCamera {
    @Volatile var yaw = -35f
    @Volatile var pitch = 25f
    @Volatile var dist = 7f
    @Volatile var tx = 0f
    @Volatile var ty = 0.6f
    @Volatile var tz = 0f
    @Volatile var ortho = false
    @Volatile var fov = 45f

    fun eye(): FloatArray {
        val y = Math.toRadians(yaw.toDouble()); val p = Math.toRadians(pitch.toDouble())
        return floatArrayOf((tx + dist * cos(p) * sin(y)).toFloat(), (ty + dist * sin(p)).toFloat(), (tz + dist * cos(p) * cos(y)).toFloat())
    }
    fun view(): FloatArray { val e = eye(); val m = FloatArray(16); Matrix.setLookAtM(m, 0, e[0], e[1], e[2], tx, ty, tz, 0f, 1f, 0f); return m }
    fun proj(aspect: Float): FloatArray {
        val m = FloatArray(16)
        if (ortho) { val h = dist * tan(Math.toRadians(fov / 2.0)).toFloat(); Matrix.orthoM(m, 0, -h * aspect, h * aspect, -h, h, -500f, 500f) }
        else Matrix.perspectiveM(m, 0, fov, aspect, 0.05f, 800f)
        return m
    }
    fun vp(w: Int, h: Int): FloatArray { val r = FloatArray(16); Matrix.multiplyMM(r, 0, proj(w.toFloat() / max(1, h)), 0, view(), 0); return r }

    fun orbit(dx: Float, dy: Float) { yaw -= dx; pitch = (pitch + dy).coerceIn(-89f, 89f) }
    fun zoom(factor: Float) { dist = (dist * factor).coerceIn(0.3f, 200f) }
    fun pan(dxPx: Float, dyPx: Float, h: Int) {
        val unitsPerPx = 2f * dist * tan(Math.toRadians(fov / 2.0)).toFloat() / max(1, h)
        val v = view(); val rx = floatArrayOf(v[0], v[4], v[8]); val ry = floatArrayOf(v[1], v[5], v[9])
        tx -= (rx[0] * dxPx - ry[0] * dyPx) * unitsPerPx; ty -= (rx[1] * dxPx - ry[1] * dyPx) * unitsPerPx; tz -= (rx[2] * dxPx - ry[2] * dyPx) * unitsPerPx
    }
    fun preset(name: String) {
        when (name) { "front" -> { yaw = 0f; pitch = 0f }; "back" -> { yaw = 180f; pitch = 0f }; "right" -> { yaw = 90f; pitch = 0f }
            "left" -> { yaw = -90f; pitch = 0f }; "top" -> { yaw = 0f; pitch = 89f }; "bottom" -> { yaw = 0f; pitch = -89f } }
    }
    fun focus(c: FloatArray, radius: Float) { tx = c[0]; ty = c[1]; tz = c[2]; dist = (radius * 2.6f).coerceIn(1f, 100f) }

    /** World-space ray through pixel (px,py). Returns origin and (unnormalized) direction. */
    fun ray(px: Float, py: Float, w: Int, h: Int): Pair<FloatArray, FloatArray>? {
        val inv = FloatArray(16); if (!Matrix.invertM(inv, 0, vp(w, h), 0)) return null
        val nx = 2f * px / w - 1f; val ny = 1f - 2f * py / h
        fun un(z: Float): FloatArray { val o = FloatArray(4); Matrix.multiplyMV(o, 0, inv, 0, floatArrayOf(nx, ny, z, 1f), 0); return floatArrayOf(o[0] / o[3], o[1] / o[3], o[2] / o[3]) }
        val a = un(-1f); val b = un(1f)
        return a to floatArrayOf(b[0] - a[0], b[1] - a[1], b[2] - a[2])
    }

    /** Projects a world point to pixels (y down). Returns null if behind the camera. */
    fun project(p: FloatArray, w: Int, h: Int, vp: FloatArray = vp(w, h)): FloatArray? {
        val o = FloatArray(4); Matrix.multiplyMV(o, 0, vp, 0, floatArrayOf(p[0], p[1], p[2], 1f), 0)
        if (o[3] <= 1e-6f && !ortho) return null
        return floatArrayOf((o[0] / o[3] * 0.5f + 0.5f) * w, (1f - (o[1] / o[3] * 0.5f + 0.5f)) * h, o[2] / o[3])
    }
}

/** Screen-constant move/rotate/scale handles. */
object GizmoMath {
    val AXES = arrayOf(floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, 0f, 1f))
    fun length(cam: OrbitCamera) = cam.dist * 0.2f

    /** Returns axis index (0..2), 3 for the center handle, or -1. */
    fun hit(cam: OrbitCamera, origin: FloatArray, x: Float, y: Float, w: Int, h: Int): Int {
        val vp = cam.vp(w, h); val o = cam.project(origin, w, h, vp) ?: return -1; val len = length(cam)
        if (hypot(x - o[0], y - o[1]) < 26f) return 3
        var best = -1; var bd = 34f
        for (a in 0..2) {
            val e = cam.project(floatArrayOf(origin[0] + AXES[a][0] * len, origin[1] + AXES[a][1] * len, origin[2] + AXES[a][2] * len), w, h, vp) ?: continue
            val dx = e[0] - o[0]; val dy = e[1] - o[1]; val l2 = dx * dx + dy * dy; if (l2 < 1f) continue
            val t = (((x - o[0]) * dx + (y - o[1]) * dy) / l2).coerceIn(0f, 1f)
            val d = hypot(x - (o[0] + dx * t), y - (o[1] + dy * t)); if (d < bd) { bd = d; best = a }
        }
        return best
    }

    /** Pixels on screen covered by one world unit along [axis], as a vector. */
    fun screenAxis(cam: OrbitCamera, origin: FloatArray, axis: Int, w: Int, h: Int): FloatArray? {
        val vp = cam.vp(w, h); val a = cam.project(origin, w, h, vp) ?: return null
        val b = cam.project(floatArrayOf(origin[0] + AXES[axis][0], origin[1] + AXES[axis][1], origin[2] + AXES[axis][2]), w, h, vp) ?: return null
        return floatArrayOf(b[0] - a[0], b[1] - a[1])
    }
}
