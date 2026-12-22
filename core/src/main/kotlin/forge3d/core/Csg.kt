package forge3d.core

import kotlin.math.abs

/** Boolean operations through BSP trees (port of the classic csg.js algorithm). Works best on closed, manifold meshes. */
object Csg {
    private const val EPS = 1e-6

    private class Plane(val n: Vec3, val w: Double) {
        fun flipped() = Plane(-n, -w)
        fun split(poly: Poly, cf: MutableList<Poly>, cb: MutableList<Poly>, front: MutableList<Poly>, back: MutableList<Poly>) {
            var type = 0; val types = IntArray(poly.v.size)
            for (i in poly.v.indices) {
                val t = n.dot(poly.v[i]) - w
                val ty = if (t < -EPS) 2 else if (t > EPS) 1 else 0
                type = type or ty; types[i] = ty
            }
            when (type) {
                0 -> if (n.dot(poly.plane.n) > 0) cf.add(poly) else cb.add(poly)
                1 -> front.add(poly)
                2 -> back.add(poly)
                else -> {
                    val f = ArrayList<Vec3>(); val b = ArrayList<Vec3>()
                    for (i in poly.v.indices) {
                        val j = (i + 1) % poly.v.size; val ti = types[i]; val tj = types[j]
                        val vi = poly.v[i]; val vj = poly.v[j]
                        if (ti != 2) f.add(vi)
                        if (ti != 1) b.add(vi)
                        if ((ti or tj) == 3) {
                            val t = (w - n.dot(vi)) / n.dot(vj - vi); val v = vi.lerp(vj, t)
                            f.add(v); b.add(v)
                        }
                    }
                    if (f.size >= 3) front.add(Poly(f, poly.mat))
                    if (b.size >= 3) back.add(Poly(b, poly.mat))
                }
            }
        }
    }

    private class Poly(val v: List<Vec3>, val mat: Int) {
        val plane: Plane = run {
            val n = (v[1] - v[0]).cross(v[2] - v[0]).normalized(); Plane(n, n.dot(v[0]))
        }
        fun flipped() = Poly(v.reversed(), mat)
    }

    private class Node(polys: List<Poly>? = null) {
        var plane: Plane? = null; var front: Node? = null; var back: Node? = null
        val polygons = ArrayList<Poly>()
        init { if (polys != null) build(polys) }

        fun invert() {
            for (i in polygons.indices) polygons[i] = polygons[i].flipped()
            plane = plane?.flipped()
            front?.invert(); back?.invert()
            val t = front; front = back; back = t
        }

        fun clip(list: List<Poly>): List<Poly> {
            val pl = plane ?: return list
            val f = ArrayList<Poly>(); val b = ArrayList<Poly>()
            for (p in list) pl.split(p, f, b, f, b)
            val rf = front?.clip(f) ?: f
            val rb = back?.clip(b) ?: ArrayList()
            return rf + rb
        }

        fun clipTo(o: Node) {
            val c = o.clip(polygons); polygons.clear(); polygons.addAll(c)
            front?.clipTo(o); back?.clipTo(o)
        }

        fun all(): List<Poly> = polygons + (front?.all() ?: emptyList()) + (back?.all() ?: emptyList())

        fun build(list: List<Poly>) {
            if (list.isEmpty()) return
            if (plane == null) plane = list[0].plane
            val f = ArrayList<Poly>(); val b = ArrayList<Poly>()
            for (p in list) plane!!.split(p, polygons, polygons, f, b)
            if (f.isNotEmpty()) { if (front == null) front = Node(); front!!.build(f) }
            if (b.isNotEmpty()) { if (back == null) back = Node(); back!!.build(b) }
        }
    }

    private fun toPolys(m: Mesh): List<Poly> {
        val out = ArrayList<Poly>()
        for (fc in m.f) for (k in 1 until fc.v.size - 1) {
            val a = m.p[fc.v[0]]; val b = m.p[fc.v[k]]; val c = m.p[fc.v[k + 1]]
            if ((b - a).cross(c - a).length() > 1e-12) out.add(Poly(listOf(a, b, c), fc.mat))
        }
        return out
    }

    fun boolean(a: Mesh, b: Mesh, op: String): Mesh {
        val na = Node(toPolys(a)); val nb = Node(toPolys(b))
        when (op) {
            "union" -> { na.clipTo(nb); nb.clipTo(na); nb.invert(); nb.clipTo(na); nb.invert(); na.build(nb.all()) }
            "difference" -> { na.invert(); na.clipTo(nb); nb.clipTo(na); nb.invert(); nb.clipTo(na); nb.invert(); na.build(nb.all()); na.invert() }
            "intersect" -> { na.invert(); nb.clipTo(na); nb.invert(); na.clipTo(nb); nb.clipTo(na); na.build(nb.all()); na.invert() }
            else -> throw IllegalArgumentException("Unknown boolean operation '$op' (union, difference, intersect)")
        }
        val out = Mesh()
        for (p in na.all()) {
            val base = out.p.size; out.p.addAll(p.v)
            out.f.add(Face(IntArray(p.v.size) { base + it }, Array(p.v.size) { Vec2(0.0, 0.0) }, p.mat))
        }
        out.mergeByDistance(1e-5)
        Uv.smartProject(out)
        return out
    }
}
