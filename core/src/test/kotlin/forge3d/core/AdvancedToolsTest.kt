package forge3d.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AdvancedToolsTest {
    private val ed = Editor(Scene())
    private val d = ToolDispatcher(ed)
    private val covered = HashSet<String>()
    private fun v(x: Double, y: Double = 0.0, z: Double = 0.0) = listOf(x, y, z)
    private fun state() = SceneJson.write(ed.scene, null)
    /** Calls a tool, checks it succeeded, changed the scene and can be undone and redone exactly. */
    private fun run(tool: String, vararg args: Pair<String, Any?>, changes: Boolean = true): String {
        val before = state(); val r = d.call(tool, Json.parse(Json.stringify(mapOf(*args))).asObj()); covered.add(tool) // same JSON path as the bridge
        assertEquals(true, r["ok"], "$tool: ${r["error"]}")
        if (changes) { val after = state(); assertTrue(after != before, "$tool changed nothing"); ed.undo(); assertEquals(before, state(), "$tool undo"); ed.redo(); assertEquals(after, state(), "$tool redo") }
        return (r["object"] as? Map<*, *>)?.get("id") as? String ?: ""
    }
    private fun fails(tool: String, vararg args: Pair<String, Any?>) {
        val before = state(); assertEquals(false, d.call(tool, mapOf(*args))["ok"], "$tool should fail"); assertEquals(before, state(), "$tool left changes")
    }
    private fun cube() = run("create_primitive", "type" to "cube")
    private fun sphere() = run("create_primitive", "type" to "uv_sphere", "segments" to 32, "rings" to 16)

    @Test fun everyAdvancedToolWorksThroughTheDispatcher() {
        val pts = listOf(v(0.0), v(1.0, 1.0), v(2.0))
        val c = run("create_bezier_curve", "points" to pts, "handle" to "auto")
        run("edit_curve_points", "object_id" to c, "set" to listOf(mapOf("index" to 1, "position" to v(1.0, 2.0))))
        run("edit_curve_points", "object_id" to c, "insert" to mapOf("after" to 1, "position" to v(1.5, 1.0)))
        run("set_curve_handles", "object_id" to c, "index" to 1, "type" to "free", "out" to v(0.5, 0.5))
        run("set_curve_radius", "object_id" to c, "radii" to listOf(1.0, 2.0, 1.0, 0.5))
        val prof = run("create_curve_profile", "shape" to "rounded_rectangle", "width" to 0.2, "height" to 0.1)
        run("sweep_along_path", "object_id" to c, "profile_id" to prof)
        run("curve_to_mesh", "object_id" to c)
        run("draw_curve", "points" to List(30) { v(it * 0.1, 3.0) } + listOf(v(3.0, 4.0)))
        run("create_sweep_surface", "points" to pts, "profile_id" to prof)
        val s1 = run("create_curve_profile", "shape" to "circle", "width" to 1.0)
        val s2 = run("create_curve_profile", "shape" to "polygon", "width" to 0.6)
        run("transform_object", "object_id" to s2, "position" to v(0.0, 0.0, 1.0))
        val loft = run("create_loft_surface", "section_ids" to listOf(s1, s2))
        val loft2 = run("create_loft_surface", "section_ids" to listOf(s1, s2))
        run("transform_object", "object_id" to loft2, "position" to v(0.0, 0.0, 3.0))
        fails("bridge_surfaces", "object_id" to loft, "target_id" to loft) // same object
        val g1 = run("create_primitive", "type" to "plane"); val g2 = run("create_primitive", "type" to "plane", "position" to v(0.0, 2.0))
        run("bridge_surfaces", "object_id" to g1, "target_id" to g2)
        val n = run("create_nurbs_surface", "u_count" to 4, "v_count" to 4)
        run("edit_surface_control_points", "object_id" to n, "points" to listOf(mapOf("u" to 1, "v" to 1, "position" to v(0.0, 2.0), "weight" to 3.0)))
        run("convert_surface_to_mesh", "object_id" to n)

        val s = sphere()
        run("sculpt_brush_settings", "brush" to "blob", "radius" to 0.3, changes = false)
        run("sculpt_symmetry", "x" to true, changes = false)
        for (b in SculptStroke.BRUSHES - "mask") run("sculpt_mesh", "object_id" to s, "brush" to b, "stroke" to listOf(v(0.0, 0.5), v(0.2, 0.46)))
        run("smooth_mesh", "object_id" to s); run("relax_mesh", "object_id" to s); run("voxel_remesh", "object_id" to s, "resolution" to 16)
        run("recalculate_normals", "object_id" to s, changes = false); run("repair_mesh", "object_id" to s, changes = false)

        for (t in listOf("bend_mesh", "twist_mesh")) run(t, "object_id" to sphere(), "angle" to 60.0)
        for (t in listOf("taper_mesh", "shear_mesh", "stretch_mesh")) run(t, "object_id" to sphere(), "amount" to 0.5)
        run("lattice_deform", "object_id" to cube(), "offsets" to List(8) { if (it > 3) v(0.5) else v(0.0) })
        val path = run("create_bezier_curve", "points" to listOf(v(0.0), v(1.0, 1.0)))
        run("curve_deform", "object_id" to sphere(), "curve_id" to path)

        val k = cube(); val top = { id: String -> ed.resolveFaces(ed.obj(id), "+y") }
        run("inset_faces", "object_id" to k, "faces" to "+y"); run("extrude_region", "object_id" to k, "faces" to top(k).toList())
        run("generate_panel_lines", "object_id" to cube(), "faces" to "+y")
        fun face(id: String) = ed.obj(id).mesh.f[0].v.toList()
        val e = cube(); val f = face(e)
        run("vertex_slide", "object_id" to e, "vertex" to f[0], "factor" to 0.3)
        run("edge_slide", "object_id" to e, "edges" to listOf(listOf(f[0], f[1])), "factor" to 0.3)
        run("merge_vertices", "object_id" to e, "vertices" to listOf(f[0], f[1]))
        val x = cube(); run("dissolve_edges", "object_id" to x, "edges" to listOf(face(x).take(2)))
        val loops = run("create_primitive", "type" to "plane"); run("create_primitive", "type" to "plane", "position" to v(0.0, 1.0))
        val other = ed.selected!!; run("join_objects", "object_ids" to listOf(loops, other))
        val ring = ed.obj(loops).mesh.f.flatMap { c2 -> c2.v.indices.map { listOf(c2.v[it], c2.v[(it + 1) % c2.v.size]) } }
        run("bridge_edge_loops", "object_id" to loops, "edges" to ring)
        val h = cube(); val hole = face(h); ed.deleteFaces(h, setOf(0))
        run("grid_fill", "object_id" to h, "vertices" to hole)
        assertEquals(0, ed.meshReport(h)["boundary_edges"])

        run("generate_cable", "start" to v(0.0), "end" to v(2.0)); run("generate_pipe", "points" to pts)
        for (g in listOf("rail", "spring", "bolt", "screw", "mechanical_joint", "staircase", "chain")) run("generate_$g")
        run("run_workflow", "steps" to listOf(mapOf("tool" to "generate_cable", "args" to mapOf("start" to v(0.0), "end" to v(1.0))),
            mapOf("tool" to "curve_to_mesh", "args" to mapOf("object_id" to "$1"))))
        assertEquals(emptySet(), AdvancedTools.NAMES.toSet() - covered)
    }

    @Test fun badInputIsRejectedAndLeavesNoTrace() {
        val s = sphere()
        fails("create_bezier_curve", "points" to listOf(v(0.0)))
        fails("voxel_remesh", "object_id" to s, "resolution" to 5000)
        fails("sculpt_mesh", "object_id" to s, "stroke" to listOf(v(9.0, 9.0, 9.0)))
        fails("bend_mesh", "object_id" to "nope", "angle" to 10.0)
        fails("vertex_slide", "object_id" to s, "vertex" to 999999)
        fails("run_workflow", "steps" to listOf(mapOf("tool" to "generate_bolt"), mapOf("tool" to "voxel_remesh", "args" to mapOf("object_id" to "nope"))))
        fails("run_workflow", "steps" to listOf(mapOf("tool" to "export_project")))
        ed.setLocked(s, true); fails("twist_mesh", "object_id" to s, "angle" to 10.0)
    }

    @Test fun denseMeshStaysResponsive() {
        val s = sphere(); run("voxel_remesh", "object_id" to s, "resolution" to 64)
        val t = System.currentTimeMillis()
        run("sculpt_mesh", "object_id" to s, "brush" to "draw", "radius" to 0.2, "stroke" to listOf(v(0.0, 0.5), v(0.3, 0.4)))
        run("twist_mesh", "object_id" to s, "angle" to 45.0)
        println("dense ops ${System.currentTimeMillis() - t} ms, ${ed.obj(s).mesh.p.size} vertices")
    }
}
