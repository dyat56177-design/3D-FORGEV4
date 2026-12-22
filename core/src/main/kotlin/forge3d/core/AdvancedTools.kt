package forge3d.core

/** Curve, surface, sculpt, deform, topology and generator tools. Each call is a single undo step. */
class AdvancedTools(private val d: ToolDispatcher) {
    companion object {
        val NAMES = ("create_bezier_curve edit_curve_points set_curve_handles set_curve_radius draw_curve curve_to_mesh sweep_along_path create_curve_profile " +
            "create_loft_surface create_sweep_surface bridge_surfaces create_nurbs_surface edit_surface_control_points convert_surface_to_mesh " +
            "sculpt_mesh sculpt_brush_settings sculpt_symmetry voxel_remesh smooth_mesh relax_mesh " +
            "bend_mesh twist_mesh taper_mesh lattice_deform curve_deform shear_mesh stretch_mesh " +
            "bridge_edge_loops grid_fill edge_slide vertex_slide inset_faces extrude_region merge_vertices dissolve_edges recalculate_normals repair_mesh " +
            "generate_cable generate_pipe generate_rail generate_spring generate_bolt generate_screw generate_mechanical_joint generate_chain generate_staircase generate_panel_lines " +
            "run_workflow").split(' ')
        private val WORKFLOW_BLOCKED = setOf("run_workflow", "undo", "redo", "save_project", "export_project", "import_texture", "assign_texture", "modify_texture_settings",
            "create_material", "modify_material", "assign_material", "change_object_color", "unwrap_uv", "transform_uv", "pack_uv_islands")
        private const val MAX_VERTS = 200_000
    }
    private val ed get() = d.ed
    private var brush = "draw"; private var radius = 0.3; private var strength = 0.5; private var symmetry = emptySet<Int>()

    fun call(name: String, a: JObj): JObj = ed.atomic(name.replace('_', ' ')) {
        val before = ed.scene.objects.values.sumOf { it.mesh.p.size }
        val r = run(name, a)
        val after = ed.scene.objects.values.sumOf { it.mesh.p.size }
        if (after > before && after > MAX_VERTS * 2 || ed.scene.objects.values.any { it.mesh.p.size > MAX_VERTS && it.mesh.p.size > before }) throw ToolError("Result exceeds the vertex limit; lower the resolution.")
        r
    }

    private fun num(a: JObj, k: String, def: Double, lo: Double, hi: Double) = ((a[k] as? Number)?.toDouble() ?: def).also { if (!(it >= lo && it <= hi)) throw ToolError("'$k' must be between $lo and $hi") }
    private fun int(a: JObj, k: String, def: Int, lo: Int, hi: Int) = num(a, k, def.toDouble(), lo.toDouble(), hi.toDouble()).toInt()
    private fun vec(v: Any?): Vec3 { val l = v as? List<*>; if (l == null || l.size != 3 || l.any { it !is Number || !it.toDouble().isFinite() }) throw ToolError("Expected [x,y,z]"); return Vec3.of(l) }
    private fun points(a: JObj, k: String = "points", min: Int = 2): List<Vec3> { val l = a[k].asList(); if (l.size < min || l.size > 500) throw ToolError("'$k' needs $min to 500 points"); return l.map { vec(it) } }
    private fun obj(a: JObj, k: String = "object_id") = ed.editable(a[k] as? String ?: if (k == "object_id") ed.selected else throw ToolError("'$k' is required"))
    private fun surface(a: JObj) = obj(a).also { if (it.mesh.f.isEmpty()) throw ToolError("'${it.name}' has no faces. Convert it to a mesh first.") }
    private fun curveMod(o: SceneObject) = o.modifiers.firstOrNull { it.type == "curve" } ?: throw ToolError("'${o.name}' is not an editable curve")
    private fun index(o: SceneObject, v: Any?): Int = (v as? Number)?.toInt()?.takeIf { it in o.mesh.p.indices } ?: throw ToolError("Point/vertex index out of range (0..${o.mesh.p.size - 1})")
    private fun verts(o: SceneObject, a: JObj, k: String = "vertices") = a[k].asList().map { index(o, it) }.toSet().ifEmpty { throw ToolError("'$k' is required") }
    private fun edges(o: SceneObject, a: JObj): Set<Long> = a["edges"].asList().map { e -> val l = e.asList(); if (l.size != 2) throw ToolError("Edges are [a,b] pairs"); MeshEdit.key(index(o, l[0]), index(o, l[1])) }.toSet().ifEmpty { throw ToolError("'edges' is required") }
    private fun handleType(v: Any?) = Curve.HANDLES.indexOf(if (v == "automatic") "auto" else v).also { if (it < 0) throw ToolError("Handle type must be auto, aligned, vector or free") }

    private fun done(o: SceneObject): JObj { val m = Modifiers.evaluate(o, ed.scene)
        return mapOf("object" to mapOf("id" to o.id, "name" to o.name, "control_points" to if (o.mesh.f.isEmpty()) o.mesh.p.size else 0, "vertices" to m.p.size, "faces" to m.f.size, "modifiers" to o.modifiers.map { it.type })) }

    private fun curve(a: JObj, pts: List<Vec3>, name: String): SceneObject {
        val p = LinkedHashMap<String, Any?>()
        p["radius"] = num(a, "radius", 0.05, 0.001, 100.0); p["sides"] = int(a, "sides", 12, 3, 64).toDouble(); p["resolution"] = int(a, "resolution", 12, 1, 32).toDouble()
        p["closed"] = a["closed"].asBool(false); p["wall"] = num(a, "wall", 0.0, 0.0, 100.0)
        val o = ed.addCurve(a["name"] as? String ?: name, pts, p)
        a["handle"]?.let { h -> val t = handleType(h); if (pts.size > 1) for (i in pts.indices) ed.setKnot(o.id, i, mode = t) }
        return o
    }
    private fun convert(o: SceneObject) { val m = o.modifiers.lastOrNull { it.type == "curve" || it.type == "nurbs" || it.type == "loft" } ?: throw ToolError("'${o.name}' is not a curve or surface")
        ed.applyModifier(o.id, m.id); if (o.mesh.f.isEmpty()) throw ToolError("Conversion produced no faces") }

    private fun create(type: String, a: JObj): JObj = done(ed.addPrimitive(type, a, a["name"] as? String, a["position"]?.let { vec(it) }))

    private fun deform(type: String, a: JObj): JObj {
        val o = obj(a); val s = num(a, "strength", 1.0, 0.0, 1.0)
        val key = if (type == "bend" || type == "twist") "angle" else "amount"
        val axis = when (a["axis"] as? String ?: if (type == "bend") "x" else "y") { "x" -> 0.0; "y" -> 1.0; "z" -> 2.0; else -> throw ToolError("axis must be x, y or z") }
        val out = Deform.run(type, o.mesh, mapOf("axis" to axis, key to num(a, key, 0.0, -3600.0, 3600.0)))
        return place(o, out, s)
    }
    private fun place(o: SceneObject, out: Mesh, s: Double = 1.0): JObj {
        ed.checkpoint("Deform"); for (i in out.p.indices) out.p[i] = o.mesh.p[i].lerp(out.p[i], s); o.mesh = out; return done(o)
    }

    private fun run(name: String, a: JObj): JObj = when (name) {
        "create_bezier_curve" -> done(curve(a, points(a), "Curve").also { ed.setModifierParam(it.id, curveMod(it).id, "bezier", true) })
        "draw_curve" -> { val stroke = points(a); val id = ed.drawCurve(null, stroke, num(a, "tolerance", 0.02, 0.0001, 10.0)) ?: throw ToolError("Stroke is too short")
            val o = ed.obj(id); ed.setModifierParam(id, curveMod(o).id, "radius", num(a, "radius", 0.05, 0.001, 100.0)); done(o) }
        "edit_curve_points" -> { val o = obj(a); curveMod(o); ed.checkpoint("Edit points")
            for (e in a["set"].asList()) { val m = e.asObj(); o.mesh.p[index(o, m["index"])] = vec(m["position"]) }
            a["delete"]?.let { ed.deleteVertices(o.id, verts(o, a, "delete")) }
            a["insert"]?.asObj()?.let { m -> val after = index(o, m["after"]); ed.select(o.id); ed.vertSel.add(after); ed.addCurvePoint(o.id); o.mesh.p[ed.vertSel.single()] = vec(m["position"]) }
            done(o) }
        "set_curve_handles" -> { val o = obj(a); val i = index(o, a["index"])
            ed.setKnot(o.id, i, mode = handleType(a["type"])); ed.setKnot(o.id, i, out = a["out"]?.let { vec(it) }, inn = a["in"]?.let { vec(it) }); done(o) }
        "set_curve_radius" -> { val o = obj(a); val mod = curveMod(o)
            if (a["radius"] != null) ed.setModifierParam(o.id, mod.id, "radius", num(a, "radius", 0.05, 0.001, 100.0))
            if (a["end_scale"] != null) ed.setModifierParam(o.id, mod.id, "end_scale", num(a, "end_scale", 1.0, 0.01, 10.0))
            a["radii"]?.asList()?.let { l -> if (l.size != o.mesh.p.size) throw ToolError("'radii' needs one factor per control point (${o.mesh.p.size})")
                l.forEachIndexed { i, v -> ed.setKnot(o.id, i, radius = (v as? Number)?.toDouble() ?: throw ToolError("'radii' must be numbers")) } }
            done(o) }
        "curve_to_mesh", "convert_surface_to_mesh" -> { val o = obj(a); convert(o); done(o) }
        "create_curve_profile" -> { val w = num(a, "width", 0.2, 0.001, 100.0); val h = num(a, "height", w, 0.001, 100.0)
            fun ring(n: Int) = List(n) { val t = it * 2 * Math.PI / n; Vec3(Math.cos(t) * w / 2, Math.sin(t) * h / 2, 0.0) }
            val pts = when (a["shape"] ?: "circle") { "circle" -> ring(16); "polygon" -> ring(int(a, "sides", 6, 3, 32))
                "rectangle" -> Extras.roundedRect(w, h, 0.001).p.toList(); "rounded_rectangle" -> Extras.roundedRect(w, h, num(a, "corner", w / 5, 0.001, 50.0)).p.toList()
                "custom" -> points(a, min = 3); else -> throw ToolError("shape must be circle, polygon, rectangle, rounded_rectangle or custom") }
            done(curve(mapOf("name" to a["name"], "radius" to 0.005, "closed" to true), pts, "Profile")) }
        "sweep_along_path" -> { val o = obj(a); val mod = curveMod(o)
            a["profile_id"]?.let { ed.setModifierParam(o.id, mod.id, "operand", obj(a, "profile_id").id) }
            if (a["radius"] != null) ed.setModifierParam(o.id, mod.id, "radius", num(a, "radius", 0.05, 0.001, 100.0))
            if (a["convert"].asBool(false)) convert(o); done(o) }
        "create_sweep_surface" -> { val profile = a["profile_id"]?.let { obj(a, "profile_id").id }
            val o = curve(a, points(a), "Sweep"); if (profile != null) ed.setModifierParam(o.id, curveMod(o).id, "operand", profile); convert(o); done(o) }
        "create_loft_surface" -> { val ids = a["section_ids"].asList(); if (ids.size !in 2..16) throw ToolError("'section_ids' needs 2 to 16 curves")
            val sections = ids.map { val s = ed.obj(it as? String); Curve.centerline(s).map { p -> s.transform.apply(p) } }
            val m = Surface.loft(sections, int(a, "segments", 8, 1, 64), true); if (m.f.isEmpty()) throw ToolError("Sections are too short to loft")
            ed.checkpoint("Loft"); val o = ed.scene.addObject(a["name"] as? String ?: "Loft", m); ed.select(o.id); done(o) }
        "bridge_surfaces" -> { val o = surface(a); val t = obj(a, "target_id"); if (t.id == o.id) throw ToolError("Pick two different surfaces")
            ed.join(listOf(o.id, t.id))
            val use = HashMap<Long, Int>(); o.mesh.f.forEach { c -> c.v.indices.forEach { i -> use.merge(MeshEdit.key(c.v[i], c.v[(i + 1) % c.v.size]), 1, Int::plus) } }
            ed.bridge(o.id, use.filterValues { it == 1 }.keys.toSet()); done(o) }
        "create_nurbs_surface" -> { val u = int(a, "u_count", 4, 2, 16); val v = int(a, "v_count", 4, 2, 16)
            val w = num(a, "width", 2.0, 0.01, 1000.0); val dp = num(a, "depth", 2.0, 0.01, 1000.0)
            val grid = if (a["points"] != null) points(a, min = 4).also { if (it.size != u * v) throw ToolError("'points' needs u_count*v_count entries") }
                else List(u * v) { Vec3((it % u) * w / (u - 1) - w / 2, 0.0, (it / u) * dp / (v - 1) - dp / 2) }
            ed.checkpoint("NURBS"); val o = ed.scene.addObject(a["name"] as? String ?: "NURBS", Mesh()); o.mesh.p.addAll(grid)
            o.modifiers.add(Modifier(ed.scene.newId("mod"), "nurbs", true, linkedMapOf("u" to u.toDouble(), "v" to v.toDouble(), "degree" to int(a, "degree", 3, 1, 5).toDouble(), "resolution" to int(a, "resolution", 24, 2, 128).toDouble(), "weights" to List(u * v) { 1.0 })))
            ed.select(o.id); done(o) }
        "edit_surface_control_points" -> { val o = obj(a); val mod = o.modifiers.firstOrNull { it.type == "nurbs" } ?: throw ToolError("Not a NURBS surface")
            val u = mod.params["u"].asInt(0); val w = mod.params["weights"].asList().toMutableList(); ed.checkpoint("Control points")
            for (e in a["points"].asList()) { val m = e.asObj(); val col = int(m, "u", -1, 0, u - 1); val i = index(o, int(m, "v", -1, 0, 15) * u + col)
                m["position"]?.let { o.mesh.p[i] = vec(it) }; if (m["weight"] != null) w[i] = num(m, "weight", 1.0, 0.01, 100.0) }
            mod.params["weights"] = w; done(o) }
        "sculpt_brush_settings" -> { a["brush"]?.let { if (it !in SculptStroke.BRUSHES) throw ToolError("Unknown brush. Valid: ${SculptStroke.BRUSHES}"); brush = it as String }
            radius = num(a, "radius", radius, 0.001, 100.0); strength = num(a, "strength", strength, 0.01, 1.0)
            mapOf("brush" to brush, "radius" to radius, "strength" to strength) }
        "sculpt_symmetry" -> { symmetry = listOf("x", "y", "z").withIndex().filter { a[it.value].asBool(false) }.map { it.index }.toSet(); mapOf("axes" to symmetry.map { "xyz"[it].toString() }) }
        "sculpt_mesh" -> { run("sculpt_brush_settings", a); val o = surface(a); val before = o.mesh.p.toList()
            ed.checkpoint("Sculpt"); val s = SculptStroke(o.mesh, brush, radius, strength, 0.0, symmetry, HashMap(), a["invert"].asBool(false), 0.0)
            points(a, "stroke", 1).forEach { s.move(it) }
            val moved = before.indices.count { before[it] != o.mesh.p[it] }
            if (moved == 0) throw ToolError("No vertex changed. Stroke points are object-local and must be within 'radius' of the surface ('grab' needs two or more points).")
            done(o) + ("moved_vertices" to moved) }
        "voxel_remesh" -> { val o = surface(a); ed.remesh(o.id, int(a, "resolution", 32, 8, 96)); done(o) }
        "smooth_mesh" -> { val o = surface(a); val m = ed.addModifier(o.id, "smooth", mapOf("iterations" to int(a, "iterations", 2, 1, 50).toDouble(), "factor" to num(a, "factor", 0.5, 0.0, 1.0))); ed.applyModifier(o.id, m.id); done(o) }
        "relax_mesh" -> { val o = surface(a); ed.relax(o.id, int(a, "iterations", 5, 1, 50)); done(o) }
        "bend_mesh", "twist_mesh", "taper_mesh", "shear_mesh", "stretch_mesh" -> deform(name.substringBefore('_'), a)
        "lattice_deform" -> { val o = obj(a); val off = a["offsets"].asList(); if (off.size != 8) throw ToolError("'offsets' needs 8 [x,y,z] corner offsets (bit0=+X, bit1=+Y, bit2=+Z)")
            val v = off.map { vec(it) }; place(o, Extras.lattice(o.mesh) { v[it] }) }
        "curve_deform" -> { val o = obj(a); val c = obj(a, "curve_id"); if (c.id == o.id || c.mesh.p.size < 2) throw ToolError("Need a different curve with 2+ points")
            place(o, Extras.curveDeform(o.mesh, Curve.centerline(c).map { o.transform.inverseApply(c.transform.apply(it)) }, int(a, "axis", 0, 0, 2))) }
        "bridge_edge_loops" -> { val o = surface(a); ed.bridge(o.id, edges(o, a)); done(o) }
        "grid_fill" -> { val o = surface(a); gridFill(o, verts(o, a)); done(o) }
        "edge_slide" -> { val o = surface(a); ed.edgeSlide(o.id, edges(o, a), num(a, "factor", 0.0, -1.0, 1.0)); done(o) }
        "vertex_slide" -> { val o = surface(a); ed.vertexSlide(o.id, index(o, a["vertex"]), num(a, "factor", 0.0, -1.0, 1.0)); done(o) }
        "inset_faces" -> { val o = surface(a); ed.inset(o.id, ed.resolveFaces(o, a["faces"]), num(a, "thickness", 0.1, 0.0, 100.0), num(a, "depth", 0.0, -100.0, 100.0)); done(o) }
        "extrude_region" -> { val o = surface(a); ed.extrude(o.id, ed.resolveFaces(o, a["faces"]), num(a, "distance", 0.5, -100.0, 100.0)); done(o) }
        "merge_vertices" -> { val o = obj(a); ed.mergeVertices(o.id, verts(o, a), a["mode"] as? String ?: "center"); done(o) }
        "dissolve_edges" -> { val o = surface(a); val e = edges(o, a); ed.checkpoint("Dissolve"); if (MeshEdit.dissolveEdges(o.mesh, e) == 0) throw ToolError("No dissolvable edge"); done(o) }
        "recalculate_normals" -> { val o = surface(a); ed.recalcNormals(o.id); done(o) }
        "repair_mesh" -> { val o = surface(a); val before = ed.meshReport(o.id); val fixed = ed.cleanup(o.id, num(a, "merge_distance", 0.0001, 0.0, 1.0), true)
            done(o) + mapOf("before" to before, "after" to ed.meshReport(o.id), "fixed" to fixed) }
        "generate_cable" -> { val s = vec(a["start"]); val e = vec(a["end"]); val sag = Vec3(0.0, -num(a, "sag", 0.3, -100.0, 100.0), 0.0)
            done(curve(a, listOf(s, s.lerp(e, 0.33) + sag * 0.9, s.lerp(e, 0.67) + sag * 0.9, e), "Cable")) }
        "generate_pipe" -> done(curve(mapOf("radius" to 0.1, "wall" to 0.02) + a, points(a), "Pipe"))
        "generate_rail" -> create("rail", a)
        "generate_spring" -> create("spring", a)
        "generate_bolt" -> create("bolt", a)
        "generate_screw" -> create("screw", a)
        "generate_mechanical_joint" -> create("joint", a)
        "generate_staircase" -> create("stair", a)
        "generate_chain" -> { val n = int(a, "links", 10, 2, 100); val r = num(a, "radius", 0.2, 0.01, 10.0); val t = num(a, "thickness", r / 5, 0.002, r / 2.5)
            val link = Primitives.create("torus", mapOf("major_radius" to r, "minor_radius" to t)); val m = Mesh()
            for (i in 0 until n) { val base = m.p.size; link.p.forEach { v -> val q = if (i % 2 == 0) v else Vec3(v.x, -v.z, v.y); m.p.add(q + Vec3(i * (2 * r - 3 * t), 0.0, 0.0)) }
                link.f.forEach { c -> m.addFace(*IntArray(c.v.size) { c.v[it] + base }) } }
            ed.checkpoint("Chain"); val o = ed.scene.addObject(a["name"] as? String ?: "Chain", m); a["position"]?.let { o.transform.position = vec(it) }; ed.select(o.id); done(o) }
        "generate_panel_lines" -> { val o = surface(a); val faces = ed.resolveFaces(o, a["faces"]); if (faces.isEmpty() || faces.size > 2000) throw ToolError("Select 1 to 2000 faces")
            val width = num(a, "width", 0.02, 0.001, 10.0); val depth = num(a, "depth", 0.02, 0.001, 10.0)
            ed.inset(o.id, faces, num(a, "margin", 0.1, 0.0, 100.0), 0.0); ed.inset(o.id, ed.faceSel.toSet(), width / 2, -depth); ed.inset(o.id, ed.faceSel.toSet(), width / 2, depth); done(o) }
        "run_workflow" -> workflow(a)
        else -> throw ToolError("Unknown tool '$name'")
    }

    /** Coons patch of quads inside one closed loop with an even number of vertices. */
    private fun gridFill(o: SceneObject, set: Set<Int>) {
        val m = o.mesh; val l = MeshEdit.orderLoop(m, set) ?: throw ToolError("Vertices must form one closed edge loop")
        val n = l.size; if (n < 4 || n % 2 != 0 || n > 256) throw ToolError("Grid fill needs an even loop of 4 to 256 vertices")
        val w = maxOf(1, n / 4); val h = n / 2 - w
        // Neighbouring faces must traverse shared edges the opposite way.
        val flip = m.f.any { c -> c.v.indices.any { c.v[it] == l[0] && c.v[(it + 1) % c.v.size] == l[1] } }
        ed.checkpoint("Grid fill")
        fun p(i: Int) = m.p[l[i % n]]
        val grid = Array(w + 1) { IntArray(h + 1) }
        for (i in 0..w) for (j in 0..h) grid[i][j] = when {
            j == 0 -> l[i]; i == w -> l[w + j]; j == h -> l[w + h + (w - i)]; i == 0 -> l[(n - j) % n]
            else -> { val u = i.toDouble() / w; val v = j.toDouble() / h
                val q = p(i) * (1 - v) + p(2 * w + h - i) * v + p(n - j) * (1 - u) + p(w + j) * u -
                    (p(0) * ((1 - u) * (1 - v)) + p(w) * (u * (1 - v)) + p(w + h) * (u * v) + p(2 * w + h) * ((1 - u) * v))
                m.p.add(q); m.p.lastIndex }
        }
        for (i in 0 until w) for (j in 0 until h) { val q = intArrayOf(grid[i][j], grid[i + 1][j], grid[i + 1][j + 1], grid[i][j + 1]); m.addFace(*(if (flip) q.reversedArray() else q)) }
    }

    /** All steps succeed or none are kept. "$1" in a later step means the object made or edited by step 1. */
    private fun workflow(a: JObj): JObj {
        val steps = a["steps"].asList(); if (steps.size !in 1..30) throw ToolError("'steps' needs 1 to 30 entries")
        val ids = ArrayList<String?>()
        fun resolve(v: Any?): Any? = when { v is String && v.startsWith("$") -> ids.getOrNull((v.drop(1).toIntOrNull() ?: 0) - 1) ?: throw ToolError("Unknown reference $v")
            v is List<*> -> v.map { resolve(it) }; v is Map<*, *> -> v.entries.associate { it.key as String to resolve(it.value) }; else -> v }
        steps.forEachIndexed { i, s -> val m = s.asObj(); val tool = m["tool"] as? String ?: throw ToolError("Step ${i + 1}: 'tool' is required")
            if (tool in WORKFLOW_BLOCKED) throw ToolError("Step ${i + 1}: '$tool' is not allowed inside a workflow")
            @Suppress("UNCHECKED_CAST") val args = resolve(m["args"].asObj()) as JObj
            val r = d.call(tool, args); if (r["ok"] != true) throw ToolError("Step ${i + 1} ($tool): ${r["error"]}. Nothing was changed.")
            ids.add((r["object"] as? Map<*, *>)?.get("id") as? String) }
        return mapOf("steps_done" to steps.size, "object_ids" to ids.filterNotNull().distinct())
    }
}
