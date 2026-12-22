package app.forge3d.studio.ui

import androidx.compose.ui.graphics.vector.ImageVector
import forge3d.core.*

class Prm(val key: String, val label: String, val min: Float, val max: Float, val def: Float, val int: Boolean = false, val decimals: Int = 2)
class Cho(val key: String, val label: String, val options: List<String>, val def: String)

/** Execution context for one modelling operation. Runs while the editor lock is held. */
class OpCtx(val vm: EditorViewModel, val ed: Editor, val o: SceneObject, val p: Map<String, Float>, val c: Map<String, String>) {
    val mode: String get() = vm.editMode.key
    fun faces(): Set<Int> {
        val s: Set<Int> = when (vm.editMode) { EditMode.VERTEX -> MeshEdit.facesFullyIn(o.mesh, ed.vertSel.toSet()); EditMode.EDGE -> MeshEdit.facesFullyIn(o.mesh, MeshEdit.vertsOfEdges(ed.edgeSel)); else -> ed.faceSel.toSet() }
        if (s.isEmpty()) throw ToolError("Select faces first (Face mode, or every vertex of a face)."); return s
    }
    fun edges(allowSharp: Boolean = false): Set<Long> {
        val s: Set<Long> = when (vm.editMode) { EditMode.EDGE -> ed.edgeSel.toSet(); EditMode.FACE -> MeshEdit.edgesOfFaces(o.mesh, ed.faceSel); EditMode.VERTEX -> MeshEdit.edgesIn(o.mesh, ed.vertSel.toSet())
            else -> if (allowSharp) MeshEdit.sharpEdges(o.mesh, (p["angle"] ?: 30f).toDouble()) else emptySet() }
        if (s.isEmpty()) throw ToolError(if (allowSharp) "No edges selected, and no sharp edges found in Object mode (lower the angle)." else "Select edges first (Edge mode).")
        return s
    }
    fun verts(): Set<Int> { val s = ed.activeVerts(o, mode); if (s.isEmpty()) throw ToolError("Select vertices, edges or faces first."); return s }
    fun axis(): Int = when (c["axis"]) { "y" -> 1; "z" -> 2; else -> 0 }
    fun f(k: String) = (p[k] ?: 0f).toDouble()
}

class Op(val key: String, val label: String, val icon: ImageVector, val group: String, val prms: List<Prm> = emptyList(), val chos: List<Cho> = emptyList(),
         val interactive: Boolean = false, val special: Boolean = false, val hint: String = "", val run: (OpCtx) -> Unit = {})

object Ops {
    private val axisCho = Cho("axis", "Axis", listOf("x", "y", "z"), "x")
    private val yesNo = { k: String, l: String, d: String -> Cho(k, l, listOf("yes", "no"), d) }

    val all: List<Op> = listOf(
        Op("extrude", "Extrude", Ic.extrude, "Mesh", listOf(Prm("distance", "Distance", -3f, 3f, 0.5f)), listOf(Cho("direction", "Direction", listOf("normal", "x", "y", "z"), "normal")), hint = "Faces (or edges in Edge mode) move along their normal or a chosen axis.") { x ->
            if (x.vm.editMode == EditMode.EDGE) { if (x.ed.edgeSel.isEmpty()) throw ToolError("Select edges first (Edge mode)."); x.ed.extrudeEdges(x.o.id, x.ed.edgeSel.toSet(), x.f("distance")) }
            else x.ed.extrude(x.o.id, x.faces(), x.f("distance"), when (x.c["direction"]) { "x" -> Vec3(1.0, 0.0, 0.0); "y" -> Vec3(0.0, 1.0, 0.0); "z" -> Vec3(0.0, 0.0, 1.0); else -> null }) },
        Op("inset", "Inset", Ic.inset, "Mesh", listOf(Prm("thickness", "Thickness", 0f, 1f, 0.15f), Prm("depth", "Depth", -1f, 1f, 0f))) { x -> x.ed.inset(x.o.id, x.faces(), x.f("thickness"), x.f("depth")) },
        Op("bevel", "Bevel", Ic.bevel, "Mesh", listOf(Prm("width", "Width", 0.005f, 1f, 0.1f, decimals = 3), Prm("segments", "Segments", 1f, 8f, 2f, true, 0), Prm("smooth", "Smoothness", 0f, 1f, 0.6f), Prm("angle", "Sharp angle", 5f, 90f, 30f, true, 0)),
            hint = "Bevels selected edges; in Object mode it bevels all edges sharper than the angle.") { x -> x.ed.bevel(x.o.id, x.edges(true), x.f("width"), x.p["segments"]?.toInt() ?: 1, x.f("smooth")) },
        Op("loopcut", "Loop cut", Ic.loop, "Mesh", listOf(Prm("cuts", "Cuts", 1f, 8f, 1f, true, 0), Prm("slide", "Slide", -1f, 1f, 0f)), hint = "Select one edge (Edge mode) on the ring you want to cut.") { x ->
            val e = x.ed.edgeSel.firstOrNull() ?: throw ToolError("Select an edge first (Edge mode)."); x.ed.loopCut(x.o.id, e, x.p["cuts"]?.toInt() ?: 1, x.f("slide")) },
        Op("knife", "Knife", Ic.knife, "Mesh", interactive = true, hint = "Drag a line across the viewport. The cut passes through the whole mesh along your view direction."),
        Op("bisect", "Bisect", Ic.knife, "Mesh", listOf(Prm("offset", "Offset", -3f, 3f, 0f)), listOf(axisCho, Cho("clear", "Remove", listOf("none", "inner", "outer"), "none"))) { x ->
            val n = Vec3.ZERO.withAxis(x.axis(), 1.0); x.ed.bisect(x.o.id, n * x.f("offset"), n, x.c["clear"] == "inner", x.c["clear"] == "outer") },
        Op("subdivide", "Subdivide", Ic.subdivide, "Mesh", listOf(Prm("levels", "Levels", 1f, 3f, 1f, true, 0)), listOf(yesNo("smooth", "Smooth", "yes"))) { x -> x.ed.subdivide(x.o.id, x.p["levels"]?.toInt() ?: 1, x.c["smooth"] != "no") },
        Op("mirror", "Mirror", Ic.mirror, "Mesh", chos = listOf(axisCho, yesNo("weld", "Weld seam", "yes"))) { x -> x.ed.mirror(x.o.id, x.axis(), x.c["weld"] != "no") },
        Op("symmetrize", "Symmetrize", Ic.mirror, "Mesh", chos = listOf(axisCho, Cho("direction", "Keep", listOf("positive", "negative"), "positive"))) { x -> x.ed.symmetrize(x.o.id, x.axis(), x.c["direction"] != "negative") },
        Op("merge", "Merge", Ic.merge, "Mesh", listOf(Prm("distance", "Distance", 0.0001f, 0.5f, 0.001f, decimals = 4)), listOf(Cho("at", "Merge at", listOf("center", "first", "last", "distance"), "center")),
            hint = "'distance' welds the whole mesh; the others merge the selected vertices.") { x -> if (x.c["at"] == "distance") x.ed.mergeByDistance(x.o.id, x.f("distance")) else x.ed.mergeVertices(x.o.id, x.verts(), x.c["at"] ?: "center") },
        Op("dissolve", "Dissolve", Ic.merge, "Mesh", hint = "Removes the selected vertices, edges or faces while keeping the surface closed.") { x ->
            if (x.vm.editMode == EditMode.OBJECT) throw ToolError("Switch to Vertex, Edge or Face mode."); x.ed.dissolve(x.o.id, x.mode) },
        Op("delete", "Delete", Ic.delete, "Mesh", hint = "Deletes the selected vertices, edges or faces.") { x -> when (x.vm.editMode) {
            EditMode.VERTEX -> x.ed.deleteVertices(x.o.id, x.verts()); EditMode.EDGE -> x.ed.deleteEdges(x.o.id, x.edges()); EditMode.FACE -> x.ed.deleteFaces(x.o.id, x.faces()); else -> throw ToolError("Switch to Vertex, Edge or Face mode.") } },
        Op("fill", "Fill", Ic.inset, "Mesh", hint = "Creates a face from the selected vertices or edge loop.") { x -> x.ed.fill(x.o.id, x.verts()) },
        Op("bridge", "Bridge loops", Ic.join, "Mesh", hint = "Select exactly two edge loops with the same number of vertices.") { x -> x.ed.bridge(x.o.id, x.edges()) },
        Op("edgeslide", "Edge slide", Ic.move, "Slide", listOf(Prm("factor", "Factor", -1f, 1f, 0.3f)), hint = "Slides the selected edges along their neighbouring faces.") { x ->
            if (x.ed.edgeSel.isEmpty()) throw ToolError("Select edges first (Edge mode)."); x.ed.edgeSlide(x.o.id, x.ed.edgeSel.toSet(), x.f("factor")) },
        Op("vertexslide", "Vertex slide", Ic.move, "Slide", listOf(Prm("factor", "Factor", -1f, 1f, 0.3f)), hint = "Slides each selected vertex along one of its edges.") { x ->
            if (x.ed.vertSel.isEmpty()) throw ToolError("Select vertices first (Vertex mode)."); for (v in x.ed.vertSel.toList()) x.ed.vertexSlide(x.o.id, v, x.f("factor")) },
        Op("looptools", "Loop tools", Ic.rotate, "Slide", chos = listOf(Cho("tool", "Tool", listOf("circle", "flatten", "space"), "circle")), hint = "Circle and Space need a single connected edge loop.") { x -> x.ed.loopTool(x.o.id, x.c["tool"] ?: "circle", x.verts()) },
        Op("flip", "Flip normals", Ic.flip, "Shading") { x -> x.ed.flipNormals(x.o.id, if (x.ed.faceSel.isEmpty()) x.o.mesh.f.indices.toSet() else x.ed.faceSel.toSet()) },
        Op("recalc", "Recalc normals", Ic.flip, "Shading") { x -> x.ed.recalcNormals(x.o.id) },
        Op("weighted", "Weighted normals", Ic.material, "Shading", chos = listOf(Cho("state", "Weighted normals", listOf("on", "off"), "on")), hint = "Adds or removes the Weighted Normal modifier.") { x -> x.ed.setWeightedNormals(x.o.id, x.c["state"] != "off") },
        Op("cleanup", "Mesh cleanup", Ic.delete, "Shading", listOf(Prm("distance", "Merge dist", 0f, 0.05f, 0.00001f, decimals = 5)), listOf(yesNo("normals", "Fix normals", "yes")),
            hint = "Removes loose vertices, degenerate and duplicate faces, welds close vertices.") { x -> val r = x.ed.cleanup(x.o.id, x.f("distance"), x.c["normals"] != "no"); x.vm.toast("Cleanup: ${r["vertices_removed_total"]} vertices and ${r["faces_removed"]} faces removed") },
        Op("relax", "Relax", Ic.material, "Shading", listOf(Prm("n", "Iterations", 1f, 20f, 3f, decimals = 0))) { x -> x.ed.relax(x.o.id, x.f("n").toInt()) },
        Op("remesh", "Voxel remesh", Ic.material, "Object", listOf(Prm("res", "Resolution", 8f, 96f, 32f, decimals = 0)), hint = "Rebuilds a closed mesh with even quads.") { x -> x.ed.remesh(x.o.id, x.f("res").toInt()) },
        Op("check", "Check mesh", Ic.select, "Object", hint = "Counts open, non-manifold and loose elements.") { x -> val r = x.ed.meshReport(x.o.id); x.vm.toast("Open edges ${r["boundary_edges"]}, non-manifold ${r["nonmanifold_edges"]}, loose vertices ${r["loose_vertices"]}") },
        Op("separate", "Separate", Ic.separate, "Object") { x -> x.ed.separate(x.o.id, x.faces()) },
        Op("join", "Join", Ic.join, "Object", special = true),
        Op("boolean", "Boolean", Ic.boolean, "Object", special = true),
        Op("selloop", "Select loop", Ic.select, "Select", hint = "Expands the selected edges into edge loops.") { x -> x.ed.selectLoop(x.o, false) },
        Op("selring", "Select ring", Ic.select, "Select", hint = "Expands the selected edges into edge rings.") { x -> x.ed.selectLoop(x.o, true) }
    )
    val byKey: Map<String, Op> = all.associateBy { it.key }
    val groups = listOf("Mesh", "Slide", "Shading", "Object", "Select")
}
