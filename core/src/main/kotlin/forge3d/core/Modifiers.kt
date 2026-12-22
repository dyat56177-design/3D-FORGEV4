package forge3d.core

object Modifiers {
    val TYPES = listOf("mirror", "subsurf", "solidify", "array", "boolean", "decimate", "smooth", "bevel", "weighted_normal", "curve", "loft", "lattice", "curve_deform") + Deform.TYPES

    private fun corner(c: Int, a: Int) = "corner " + (0..2).joinToString("") { if (c shr it and 1 == 1) "+" else "-" } + " " + "xyz"[a]

    fun defaults(type: String): MutableMap<String, Any?> = when (type) {
        in Deform.TYPES -> Deform.defaults(type)
        "loft" -> mutableMapOf("operand" to "", "operand2" to "", "operand3" to "", "segments" to 8.0)
        "lattice" -> LinkedHashMap<String, Any?>().also { d -> for (c in 0..7) for (a in 0..2) d[corner(c, a)] = 0.0 }
        "curve_deform" -> mutableMapOf("operand" to "", "axis" to 0.0)
        "curve" -> Curve.defaults()
        "mirror" -> mutableMapOf("axis" to 0.0, "merge" to true, "threshold" to 0.001)
        "subsurf" -> mutableMapOf("levels" to 1.0, "smooth" to true)
        "solidify" -> mutableMapOf("thickness" to 0.1, "offset" to -1.0)
        "array" -> mutableMapOf("count" to 3.0, "offset_x" to 1.2, "offset_y" to 0.0, "offset_z" to 0.0)
        "boolean" -> mutableMapOf("operation" to "difference", "operand" to "")
        "decimate" -> mutableMapOf("ratio" to 0.5)
        "smooth" -> mutableMapOf("iterations" to 1.0, "factor" to 0.5)
        "bevel" -> mutableMapOf("width" to 0.05, "segments" to 2.0, "angle" to 30.0, "smooth" to 1.0)
        "weighted_normal" -> mutableMapOf("mode" to "area", "power" to 1.0, "threshold" to 30.0)
        else -> throw IllegalArgumentException("Unknown modifier '$type'. Valid: ${TYPES.joinToString()}")
    }

    /** Modifiers that need faces: they leave a curve untouched instead of destroying its control points. */
    private val SURFACE_ONLY = setOf("mirror", "subsurf", "solidify", "array", "boolean", "decimate", "bevel", "weighted_normal")

    /** The surface another object contributes as an operand: curves are swept first. Booleans are skipped to avoid cycles. */
    fun solid(o: SceneObject, scene: Scene): Mesh {
        var m = o.mesh
        if (m.f.isEmpty()) for (mod in o.modifiers) if (mod.enabled && mod.type != "boolean") m = try { run(mod, m, scene, o) } catch (e: Exception) { m }
        return m
    }

    /** Runs a single modifier on [src] (object-local space). */
    fun run(mod: Modifier, src: Mesh, scene: Scene, owner: SceneObject): Mesh {
        val p = mod.params
        if (src.f.isEmpty() && mod.type in SURFACE_ONLY) return src
        return when (mod.type) {
            in Deform.TYPES -> Deform.run(mod.type, src, p)
            "curve" -> if (src.f.isNotEmpty()) src else Curve.tube(src.p, p, scene.findObject(p["operand"].asStr())?.takeIf { it.id != owner.id }?.let { Surface.profile(it.mesh.p) })
            "loft" -> {
                fun section(key: String) = scene.findObject(p[key].asStr())?.takeIf { it.id != owner.id }?.let { o -> Curve.centerline(o).map { owner.transform.inverseApply(o.transform.apply(it)) } }
                val others = listOf("operand", "operand2", "operand3").mapNotNull { section(it) }
                if (others.isEmpty() || owner.mesh.f.isNotEmpty()) src else Surface.loft(listOf(Curve.centerline(owner)) + others, p["segments"].asInt(8))
            }
            "lattice" -> Extras.lattice(src) { c -> Vec3(p[corner(c, 0)].asDouble(), p[corner(c, 1)].asDouble(), p[corner(c, 2)].asDouble()) }
            "curve_deform" -> {
                val o = scene.findObject(p["operand"].asStr())?.takeIf { it.id != owner.id }
                if (o == null || o.mesh.p.size < 2) src else Extras.curveDeform(src, Curve.centerline(o).map { owner.transform.inverseApply(o.transform.apply(it)) }, p["axis"].asInt(0).coerceIn(0, 2))
            }
            "nurbs" -> Nurbs.surface(src, p)
            "mirror" -> { val m = src.copy(); m.mirror(p["axis"].asInt(0).coerceIn(0, 2), p["merge"].asBool(true), p["threshold"].asDouble(0.001)); m }
            "subsurf" -> MeshOps.subdivide(src, p["levels"].asInt(1), p["smooth"].asBool(true))
            "solidify" -> MeshOps.solidify(src, p["thickness"].asDouble(0.1), p["offset"].asDouble(-1.0))
            "array" -> MeshOps.array(src, p["count"].asInt(2), Vec3(p["offset_x"].asDouble(1.0), p["offset_y"].asDouble(), p["offset_z"].asDouble()))
            "decimate" -> MeshOps.decimate(src, p["ratio"].asDouble(0.5))
            "smooth" -> { val m = src.copy(); MeshOps.smoothLaplacian(m, p["iterations"].asInt(1), p["factor"].asDouble(0.5)); m }
            "bevel" -> { val m = src.copy(); val edges = MeshEdit.sharpEdges(m, p["angle"].asDouble(30.0)); if (edges.isEmpty()) m else { MeshEdit.bevel(m, edges, p["width"].asDouble(0.05), p["segments"].asInt(2), p["smooth"].asDouble(1.0)); m } }
            "weighted_normal" -> { val m = src.copy(); MeshEdit.weightedNormals(m, p["mode"].asStr("area"), p["power"].asDouble(1.0), p["threshold"].asDouble(30.0)); m }
            "boolean" -> {
                val other = scene.findObject(p["operand"].asStr()) ?: return src
                if (other.id == owner.id) return src
                val b = solid(other, scene).copy()
                for (i in b.p.indices) b.p[i] = owner.transform.inverseApply(other.transform.apply(b.p[i]))
                Csg.boolean(src, b, p["operation"].asStr("difference"))
            }
            else -> src
        }
    }

    /** Final evaluated mesh (all enabled modifiers). Failures in one modifier never crash rendering. */
    fun evaluate(o: SceneObject, scene: Scene): Mesh {
        var m = o.mesh
        for (mod in o.modifiers) if (mod.enabled) m = try { run(mod, m, scene, o) } catch (e: Exception) { m }
        return m
    }

    fun apply(o: SceneObject, scene: Scene, modId: String) {
        val idx = o.modifiers.indexOfFirst { it.id == modId }
        require(idx >= 0) { "Modifier not found: $modId" }
        var m = o.mesh
        for (i in 0..idx) if (o.modifiers[i].enabled) m = run(o.modifiers[i], m, scene, o)
        o.mesh = m.copy()
        repeat(idx + 1) { o.modifiers.removeAt(0) }
    }
}
