package forge3d.core

import kotlin.math.*

object Primitives {
    val TYPES = listOf("cube", "uv_sphere", "icosphere", "cylinder", "cone", "plane", "torus", "circle", "wedge", "capsule", "custom_lathe", "star_prism")

    fun create(type: String, a: JObj): Mesh = when (type) {
        "pipe" -> Curve.cable()
        "cable" -> Curve.cable()
        "spring" -> Curve.spring(a["coil_radius"].asDouble(0.4), a["height"].asDouble(1.2), a["turns"].asDouble(5.0))
        "spiral" -> Extras.spiral(a["inner_radius"].asDouble(0.1), a["outer_radius"].asDouble(0.8), a["turns"].asDouble(3.0))
        "rounded_rect" -> Extras.roundedRect(a["width"].asDouble(1.0), a["height"].asDouble(0.6), a["corner"].asDouble(0.15))
        "rail" -> Extras.rail(a["length"].asDouble(3.0), a["gauge"].asDouble(0.6), a["sleepers"].asInt(10))
        "joint" -> Extras.joint(a["radius"].asDouble(0.2), a["length"].asDouble(0.6))
        "stair" -> Surface.stair(a["steps"].asInt(8), a["width"].asDouble(1.0), a["rise"].asDouble(0.18), a["run"].asDouble(0.28))
        "screw", "bolt" -> Surface.screw(a["radius"].asDouble(0.1), a["length"].asDouble(0.8), a["pitch"].asDouble(0.08), type == "bolt")
        "cube" -> cube(a["width"].asDouble(a["size"].asDouble(1.0)), a["height"].asDouble(a["size"].asDouble(1.0)), a["depth"].asDouble(a["size"].asDouble(1.0)))
        "uv_sphere" -> uvSphere(a["radius"].asDouble(0.5), a["segments"].asInt(24), a["rings"].asInt(12))
        "icosphere" -> icosphere(a["radius"].asDouble(0.5), a["subdivisions"].asInt(2))
        "cylinder" -> cylinder(a["radius"].asDouble(0.5), a["height"].asDouble(1.0), a["segments"].asInt(24))
        "cone" -> cone(a["radius"].asDouble(0.5), a["height"].asDouble(1.0), a["segments"].asInt(24))
        "plane" -> plane(a["width"].asDouble(a["size"].asDouble(1.0)), a["depth"].asDouble(a["size"].asDouble(1.0)), a["segments"].asInt(1))
        "torus" -> torus(a["major_radius"].asDouble(0.5), a["minor_radius"].asDouble(0.15), a["segments"].asInt(24), a["rings"].asInt(12))
        "circle" -> circle(a["radius"].asDouble(0.5), a["segments"].asInt(24))
        "wedge" -> wedge(a["width"].asDouble(1.0), a["height"].asDouble(1.0), a["depth"].asDouble(1.0))
        "capsule" -> capsule(a["radius"].asDouble(0.25), a["height"].asDouble(1.0), a["segments"].asInt(16), a["rings"].asInt(6))
        "custom_lathe" -> customLathe(a["profile"].asList(), a["segments"].asInt(24))
        "star_prism" -> starPrism(a["points"].asInt(5), a["outer_radius"].asDouble(0.5), a["inner_radius"].asDouble(0.22), a["height"].asDouble(0.3))
        else -> throw IllegalArgumentException("Unknown primitive '$type'. Valid: ${TYPES.joinToString()}")
    }

    private fun quadUv(m: Mesh, idx: IntArray, cu: Int, cv: Int, cols: Int, rows: Int): Int {
        val u0 = cu.toDouble() / cols; val u1 = (cu + 1.0) / cols; val v0 = cv.toDouble() / rows; val v1 = (cv + 1.0) / rows
        val uvs = arrayOf(Vec2(u0, v0), Vec2(u1, v0), Vec2(u1, v1), Vec2(u0, v1))
        m.f.add(Face(idx, uvs)); return m.f.size - 1
    }

    fun cube(w: Double, h: Double, d: Double): Mesh {
        val m = Mesh(); val x = w / 2; val y = h / 2; val z = d / 2
        for (sx in listOf(-x, x)) for (sy in listOf(-y, y)) for (sz in listOf(-z, z)) m.p.add(Vec3(sx, sy, sz))
        // index = (sx?4:0)+(sy?2:0)+(sz?1:0)
        val cells = listOf(intArrayOf(0, 1, 3, 2) to (0 to 1), intArrayOf(4, 6, 7, 5) to (2 to 1), intArrayOf(0, 4, 5, 1) to (1 to 2),
            intArrayOf(2, 3, 7, 6) to (1 to 0), intArrayOf(0, 2, 6, 4) to (3 to 1), intArrayOf(1, 5, 7, 3) to (1 to 1))
        for ((idx, c) in cells) quadUv(m, idx, c.first, c.second, 4, 3)
        m.orientConvexOutward()
        return m
    }

    fun plane(w: Double, d: Double, seg: Int): Mesh {
        val m = Mesh(); val n = max(1, seg)
        for (j in 0..n) for (i in 0..n) m.p.add(Vec3((i.toDouble() / n - .5) * w, 0.0, (j.toDouble() / n - .5) * d))
        for (j in 0 until n) for (i in 0 until n) {
            val a = j * (n + 1) + i; val b = a + 1; val c = b + n + 1; val e = a + n + 1
            // viewed from +Y: x right, z toward viewer => (a,e,c,b) is CCW
            m.f.add(Face(intArrayOf(a, e, c, b), arrayOf(Vec2(i.toDouble() / n, j.toDouble() / n), Vec2(i.toDouble() / n, (j + 1.0) / n), Vec2((i + 1.0) / n, (j + 1.0) / n), Vec2((i + 1.0) / n, j.toDouble() / n))))
        }
        return m
    }

    fun circle(r: Double, segs: Int): Mesh {
        val m = Mesh(); val n = max(3, segs)
        for (i in 0 until n) { val t = 2 * PI * i / n; m.p.add(Vec3(r * cos(t), 0.0, r * sin(t))) }
        m.f.add(Face(IntArray(n) { n - 1 - it }, Array(n) { val t = 2 * PI * (n - 1 - it) / n; Vec2(.5 + .5 * cos(t), .5 + .5 * sin(t)) }))
        return m
    }

    /** Surface of revolution around Y. profile = (radius, y) from top to bottom; radius 0 makes a pole. */
    fun lathe(profile: List<Pair<Double, Double>>, segs: Int): Mesh {
        val m = Mesh(); val n = max(3, segs)
        val start = IntArray(profile.size); val pole = BooleanArray(profile.size)
        for ((k, pr) in profile.withIndex()) {
            start[k] = m.p.size; pole[k] = pr.first < 1e-9
            if (pole[k]) m.p.add(Vec3(0.0, pr.second, 0.0))
            else for (i in 0 until n) { val t = 2 * PI * i / n; m.p.add(Vec3(pr.first * cos(t), pr.second, pr.first * sin(t))) }
        }
        fun vi(k: Int, i: Int) = if (pole[k]) start[k] else start[k] + (i % n)
        val last = profile.size - 1
        for (k in 0 until last) for (i in 0 until n) {
            val u0 = i.toDouble() / n; val u1 = (i + 1.0) / n; val v0 = k.toDouble() / last; val v1 = (k + 1.0) / last
            if (pole[k]) m.f.add(Face(intArrayOf(vi(k, 0), vi(k + 1, i + 1), vi(k + 1, i)), arrayOf(Vec2((u0 + u1) / 2, v0), Vec2(u1, v1), Vec2(u0, v1))))
            else if (pole[k + 1]) m.f.add(Face(intArrayOf(vi(k, i), vi(k, i + 1), vi(k + 1, 0)), arrayOf(Vec2(u0, v0), Vec2(u1, v0), Vec2((u0 + u1) / 2, v1))))
            else m.f.add(Face(intArrayOf(vi(k, i), vi(k, i + 1), vi(k + 1, i + 1), vi(k + 1, i)), arrayOf(Vec2(u0, v0), Vec2(u1, v0), Vec2(u1, v1), Vec2(u0, v1))))
        }
        return m
    }

    fun uvSphere(r: Double, segs: Int, rings: Int): Mesh {
        val rs = max(2, rings)
        return lathe((0..rs).map { j -> val phi = PI * j / rs; (if (j == 0 || j == rs) 0.0 else r * sin(phi)) to r * cos(phi) }, segs)
    }

    fun capsule(r: Double, h: Double, segs: Int, rings: Int): Mesh {
        val half = max(0.0, h - 2 * r) / 2; val rs = max(2, rings); val prof = ArrayList<Pair<Double, Double>>()
        for (j in 0..rs) { val phi = (PI / 2) * j / rs; prof.add((if (j == 0) 0.0 else r * sin(phi)) to (half + r * cos(phi))) }
        for (j in 0..rs) { val phi = PI / 2 + (PI / 2) * j / rs; prof.add((if (j == rs) 0.0 else r * sin(phi)) to (-half + r * cos(phi))) }
        return lathe(prof, segs)
    }

    private fun capFace(m: Mesh, ring: IntArray, up: Boolean, r: Double): Unit {
        val n = ring.size
        val order = if (up) IntArray(n) { ring[n - 1 - it] } else ring.copyOf()
        m.f.add(Face(order, Array(n) { k -> val i = if (up) n - 1 - k else k; val t = 2 * PI * i / n; Vec2(.5 + .5 * cos(t), .5 + .5 * sin(t)) }))
    }

    fun cylinder(r: Double, h: Double, segs: Int): Mesh {
        val n = max(3, segs); val m = Mesh()
        for (i in 0 until n) { val t = 2 * PI * i / n; m.p.add(Vec3(r * cos(t), h / 2, r * sin(t))) }
        for (i in 0 until n) { val t = 2 * PI * i / n; m.p.add(Vec3(r * cos(t), -h / 2, r * sin(t))) }
        for (i in 0 until n) {
            val j = (i + 1) % n; val u0 = i.toDouble() / n; val u1 = (i + 1.0) / n
            m.f.add(Face(intArrayOf(i, j, n + j, n + i), arrayOf(Vec2(u0, 0.0), Vec2(u1, 0.0), Vec2(u1, 1.0), Vec2(u0, 1.0))))
        }
        capFace(m, IntArray(n) { it }, true, r); capFace(m, IntArray(n) { n + it }, false, r)
        return m
    }

    fun cone(r: Double, h: Double, segs: Int): Mesh {
        val n = max(3, segs); val m = Mesh()
        for (i in 0 until n) { val t = 2 * PI * i / n; m.p.add(Vec3(r * cos(t), -h / 2, r * sin(t))) }
        m.p.add(Vec3(0.0, h / 2, 0.0))
        for (i in 0 until n) {
            val j = (i + 1) % n; val u0 = i.toDouble() / n; val u1 = (i + 1.0) / n
            m.f.add(Face(intArrayOf(n, j, i), arrayOf(Vec2((u0 + u1) / 2, 0.0), Vec2(u1, 1.0), Vec2(u0, 1.0))))
        }
        capFace(m, IntArray(n) { it }, false, r)
        return m
    }

    fun torus(R: Double, r: Double, segs: Int, rings: Int): Mesh {
        val nu = max(3, segs); val nv = max(3, rings); val m = Mesh()
        for (i in 0 until nu) for (j in 0 until nv) {
            val u = 2 * PI * i / nu; val v = 2 * PI * j / nv
            m.p.add(Vec3((R + r * cos(v)) * cos(u), r * sin(v), (R + r * cos(v)) * sin(u)))
        }
        for (i in 0 until nu) for (j in 0 until nv) {
            val i2 = (i + 1) % nu; val j2 = (j + 1) % nv
            val u0 = i.toDouble() / nu; val u1 = (i + 1.0) / nu; val v0 = j.toDouble() / nv; val v1 = (j + 1.0) / nv
            m.f.add(Face(intArrayOf(i * nv + j, i * nv + j2, i2 * nv + j2, i2 * nv + j), arrayOf(Vec2(u0, v0), Vec2(u0, v1), Vec2(u1, v1), Vec2(u1, v0))))
        }
        return m
    }

    fun icosphere(r: Double, subdiv: Int): Mesh {
        val t = (1 + sqrt(5.0)) / 2
        var pts = arrayListOf(Vec3(-1.0, t, 0.0), Vec3(1.0, t, 0.0), Vec3(-1.0, -t, 0.0), Vec3(1.0, -t, 0.0), Vec3(0.0, -1.0, t), Vec3(0.0, 1.0, t),
            Vec3(0.0, -1.0, -t), Vec3(0.0, 1.0, -t), Vec3(t, 0.0, -1.0), Vec3(t, 0.0, 1.0), Vec3(-t, 0.0, -1.0), Vec3(-t, 0.0, 1.0)).map { it.normalized() }.toMutableList()
        var tris = listOf(0, 11, 5, 0, 5, 1, 0, 1, 7, 0, 7, 10, 0, 10, 11, 1, 5, 9, 5, 11, 4, 11, 10, 2, 10, 7, 6, 7, 1, 8,
            3, 9, 4, 3, 4, 2, 3, 2, 6, 3, 6, 8, 3, 8, 9, 4, 9, 5, 2, 4, 11, 6, 2, 10, 8, 6, 7, 9, 8, 1)
        repeat(max(0, min(subdiv, 5))) {
            val cache = HashMap<Long, Int>(); val out = ArrayList<Int>()
            fun mid(a: Int, b: Int): Int = cache.getOrPut(minOf(a, b).toLong() shl 32 or maxOf(a, b).toLong()) {
                pts.add(((pts[a] + pts[b]) / 2.0).normalized()); pts.size - 1
            }
            for (k in tris.indices step 3) {
                val a = tris[k]; val b = tris[k + 1]; val c = tris[k + 2]
                val ab = mid(a, b); val bc = mid(b, c); val ca = mid(c, a)
                out.addAll(listOf(a, ab, ca, b, bc, ab, c, ca, bc, ab, bc, ca))
            }
            tris = out
        }
        val m = Mesh(); for (q in pts) m.p.add(q * r)
        for (k in tris.indices step 3) {
            val idx = intArrayOf(tris[k], tris[k + 1], tris[k + 2])
            val uvs = Array(3) { c -> val q = pts[idx[c]]; Vec2(.5 + atan2(q.z, q.x) / (2 * PI), .5 - asin(q.y.coerceIn(-1.0, 1.0)) / PI) }
            m.f.add(Face(idx, uvs))
        }
        return m
    }

    fun wedge(w: Double, h: Double, d: Double): Mesh {
        val m = Mesh(); val x = w / 2; val y = h / 2; val z = d / 2
        // right-triangle prism: slope rises toward -X
        m.p.addAll(listOf(Vec3(-x, -y, -z), Vec3(x, -y, -z), Vec3(-x, y, -z), Vec3(-x, -y, z), Vec3(x, -y, z), Vec3(-x, y, z)))
        val faces = listOf(intArrayOf(0, 2, 1), intArrayOf(3, 4, 5), intArrayOf(0, 1, 4, 3), intArrayOf(0, 3, 5, 2), intArrayOf(1, 2, 5, 4))
        for (fi in faces) {
            val uv = if (fi.size == 3) arrayOf(Vec2(0.0, 0.0), Vec2(1.0, 0.0), Vec2(0.0, 1.0)) else arrayOf(Vec2(0.0, 0.0), Vec2(1.0, 0.0), Vec2(1.0, 1.0), Vec2(0.0, 1.0))
            m.f.add(Face(fi, uv))
        }
        m.orientConvexOutward()
        return m
    }

    /** User-defined solid of revolution. [profile] is a list of [radius, y] points; radius 0 at an end makes a pole, otherwise the end is capped. */
    fun customLathe(profile: List<Any?>, segs: Int): Mesh {
        var pts = profile.map { it.asList() }.map { require(it.size >= 2) { "Each profile point needs [radius, y]" }; it[0].asDouble().also { r -> require(r >= 0 && r.isFinite()) { "Profile radius must be >= 0" } } to it[1].asDouble() }
        require(pts.size >= 2 && pts.size <= 128) { "Profile needs 2 to 128 points" }
        if (pts.first().second < pts.last().second) pts = pts.reversed()
        val m = lathe(pts.map { (if (it.first < 1e-9) 0.0 else it.first) to it.second }, segs); val n = max(3, segs)
        fun ringStart(k: Int): Int { var s = 0; for (i in 0 until k) s += if (pts[i].first < 1e-9) 1 else n; return s }
        if (pts.first().first >= 1e-9) capFace(m, IntArray(n) { ringStart(0) + it }, true, pts.first().first)
        if (pts.last().first >= 1e-9) capFace(m, IntArray(n) { ringStart(pts.size - 1) + it }, false, pts.last().first)
        if (m.isClosed() && m.signedVolume() < 0) m.flipFaces(m.f.indices.toList())
        return m
    }

    /** Star-shaped prism (gear/star), caps are triangle fans so concave stars render correctly. */
    fun starPrism(points: Int, outer: Double, inner: Double, h: Double): Mesh {
        val n = points.coerceIn(3, 64); val m = Mesh(); val cnt = n * 2
        fun ring(y: Double) { for (i in 0 until cnt) { val a = PI * i / n; val r = if (i % 2 == 0) outer else inner; m.p.add(Vec3(r * cos(a), y, r * sin(a))) } }
        ring(h / 2); ring(-h / 2); val topC = m.p.size; m.p.add(Vec3(0.0, h / 2, 0.0)); val botC = m.p.size; m.p.add(Vec3(0.0, -h / 2, 0.0))
        for (i in 0 until cnt) {
            val j = (i + 1) % cnt; val u0 = i.toDouble() / cnt; val u1 = (i + 1.0) / cnt
            m.f.add(Face(intArrayOf(i, j, cnt + j, cnt + i), arrayOf(Vec2(u0, 0.0), Vec2(u1, 0.0), Vec2(u1, 1.0), Vec2(u0, 1.0))))
            m.f.add(Face(intArrayOf(topC, j, i), arrayOf(Vec2(.5, .5), Vec2(.5 + .5 * cos(PI * j / n), .5 + .5 * sin(PI * j / n)), Vec2(.5 + .5 * cos(PI * i / n), .5 + .5 * sin(PI * i / n)))))
            m.f.add(Face(intArrayOf(botC, cnt + i, cnt + j), arrayOf(Vec2(.5, .5), Vec2(.5 + .5 * cos(PI * i / n), .5 + .5 * sin(PI * i / n)), Vec2(.5 + .5 * cos(PI * j / n), .5 + .5 * sin(PI * j / n)))))
        }
        if (m.signedVolume() < 0) m.flipFaces(m.f.indices.toList())
        return m
    }
}
