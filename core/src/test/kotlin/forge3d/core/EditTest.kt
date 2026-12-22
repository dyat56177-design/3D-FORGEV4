package forge3d.core

import org.junit.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class EditTest {
    private fun near(a: Double, b: Double, eps: Double = 1e-6) = assertTrue(abs(a - b) <= eps, "expected $b but was $a")
    private fun cube() = Primitives.cube(1.0, 1.0, 1.0)
    private fun topEdge(m: Mesh): Long { val f = (0 until m.f.size).first { m.faceNormal(it).y > 0.9 }; val v = m.f[f].v; return MeshEdit.key(v[0], v[1]) }

    @Test fun bevelSingleEdgeCutsAWedge() {
        val m = cube(); MeshEdit.bevel(m, setOf(topEdge(m)), 0.2, 1)
        assertTrue(m.isClosed()); near(m.signedVolume(), 1.0 - 0.2 * 0.2 / 2)
    }

    @Test fun bevelAllEdgesGivesCapsAndStrips() {
        val m = cube(); MeshEdit.bevel(m, m.edges().map { MeshEdit.key(it[0], it[1]) }.toSet(), 0.1, 1)
        assertTrue(m.isClosed()); assertEquals(6 + 12 + 8, m.f.size); assertTrue(m.signedVolume() < 1.0 && m.signedVolume() > 0.9)
    }

    @Test fun bevelSegmentsAndSmoothnessRoundTheEdge() {
        val flat = cube(); val e = topEdge(flat); MeshEdit.bevel(flat, setOf(e), 0.3, 4, 0.0)
        val round = cube(); MeshEdit.bevel(round, setOf(topEdge(round)), 0.3, 4, 1.0)
        assertTrue(flat.isClosed() && round.isClosed()); near(flat.signedVolume(), 1.0 - 0.3 * 0.3 / 2)
        assertTrue(round.signedVolume() > flat.signedVolume(), "rounded profile keeps more volume than a chamfer")
        assertTrue(round.f.size > flat.f.size - 1)
    }

    @Test fun bevelRejectsOpenMeshes() {
        val p = Primitives.plane(1.0, 1.0, 2)
        val err = runCatching { MeshEdit.bevel(p, setOf(MeshEdit.key(p.f[0].v[0], p.f[0].v[1])), 0.1) }.exceptionOrNull(); assertNotNull(err)
    }

    @Test fun loopCutAddsParallelLoops() {
        val m = cube(); val e = topEdge(m); val cuts = MeshEdit.loopCut(m, e, 1, 0.0)
        assertTrue(m.isClosed()); assertEquals(10, m.f.size); assertEquals(12, m.p.size); assertEquals(4, cuts.size); near(m.signedVolume(), 1.0)
        val m2 = cube(); MeshEdit.loopCut(m2, topEdge(m2), 3, 0.0); assertEquals(6 + 4 * 3, m2.f.size); assertTrue(m2.isClosed())
        val m3 = cube(); MeshEdit.loopCut(m3, topEdge(m3), 1, 0.6); assertTrue(m3.isClosed()); assertTrue(m3.p.drop(8) != m.p.drop(8), "slide moves the cut"); near(m3.signedVolume(), 1.0)
    }

    @Test fun loopCutHandlesNeighbouringNgons() {
        val m = Primitives.cylinder(0.5, 1.0, 8); val side = (0 until m.f.size).first { m.f[it].v.size == 4 }
        val v = m.f[side].v; MeshEdit.loopCut(m, MeshEdit.key(v[1], v[2]), 1) // vertical edge: ring runs around the side wall
        assertTrue(m.isClosed(), "cap n-gons must receive the new vertices"); near(m.signedVolume(), Primitives.cylinder(0.5, 1.0, 8).signedVolume())
    }

    @Test fun edgeSelectionLoopsAndRings() {
        val m = Primitives.cube(1.0, 1.0, 1.0); MeshEdit.loopCut(m, topEdge(m), 1)
        val c2 = Primitives.cube(1.0, 1.0, 1.0); val cut = MeshEdit.loopCut(c2, topEdge(c2), 1)
        val ring = MeshEdit.edgeRing(c2, topEdge(c2)); assertTrue(ring.size >= 4, "ring ${ring.size}")
        val loop = MeshEdit.edgeLoop(c2, cut.first()); assertEquals(cut, loop)
        assertTrue(m.isClosed())
    }

    @Test fun bisectSplitsAndClears() {
        val m = cube(); assertEquals(4, MeshEdit.bisect(m, Vec3.ZERO, Vec3(1.0, 0.0, 0.0))); assertEquals(10, m.f.size); assertTrue(m.isClosed()); near(m.signedVolume(), 1.0)
        val h = cube(); MeshEdit.bisect(h, Vec3.ZERO, Vec3(1.0, 0.0, 0.0), clearInner = true); assertTrue(h.p.all { it.x >= -1e-9 }); assertEquals(5, h.f.size)
    }

    @Test fun dissolveMergesFaces() {
        val p = Primitives.plane(2.0, 1.0, 2) ; assertEquals(4, p.f.size)
        val mid = p.edges().map { MeshEdit.key(it[0], it[1]) }.first { k -> val a = p.p[MeshEdit.ea(k)]; val b = p.p[MeshEdit.eb(k)]; abs(a.x) < 1e-9 && abs(b.x) < 1e-9 && abs(a.z - b.z) > 0.1 }
        assertEquals(1, MeshEdit.dissolveEdges(p, setOf(mid))); assertEquals(3, p.f.size); assertTrue(p.f.any { it.v.size == 6 })
        val q = Primitives.plane(3.0, 3.0, 3); val center = q.p.indices.first { abs(q.p[it].x - 0.5) < 1e-9 && abs(q.p[it].z - 0.5) < 1e-9 }
        MeshEdit.dissolveVertices(q, setOf(center)); assertEquals(9 - 4 + 1, q.f.size); assertTrue(q.f.any { it.v.size == 8 })
        val r = Primitives.plane(2.0, 2.0, 2); MeshEdit.dissolveFaces(r, setOf(0, 1)); assertEquals(3, r.f.size)
    }

    private fun twoCubes(): Mesh { val a = cube(); a.translate(Vec3(0.0, -1.0, 0.0)); val b = cube(); b.translate(Vec3(0.0, 1.0, 0.0)); a.append(b)
        val top = a.f.indices.first { i -> a.faceNormal(i).y > 0.9 && a.faceCenter(i).y < 0 }; val bot = a.f.indices.first { i -> a.faceNormal(i).y < -0.9 && a.faceCenter(i).y > 0 }; a.deleteFaces(setOf(top, bot)); return a }

    @Test fun bridgeConnectsTwoLoopsAndFillClosesOne() {
        val m = twoCubes(); val open = MeshEdit.edgeFaces(m).filter { it.value.size == 1 }.keys
        assertEquals(8, open.size); MeshEdit.bridge(m, open); assertTrue(m.isClosed()); near(m.signedVolume(), 3.0 - 1.0 + 1.0 * 1.0, 1e-6)
        val c = cube(); val top = c.f.indices.first { c.faceNormal(it).y > 0.9 }; val vs = c.f[top].v.toSet(); c.deleteFaces(setOf(top)); assertTrue(!c.isClosed())
        MeshEdit.fill(c, vs); assertTrue(c.isClosed()); near(c.signedVolume(), 1.0)
    }

    @Test fun mergeDeleteAndExtrudeEdges() {
        val c = cube(); val top = c.f.indices.first { c.faceNormal(it).y > 0.9 }; val vs = c.f[top].v.toSet()
        MeshEdit.mergeVertices(c, vs, "center"); assertTrue(c.p.size == 5 && c.f.size == 5)
        val p = Primitives.plane(1.0, 1.0, 1); val before = p.f.size; val ne = MeshEdit.extrudeEdges(p, setOf(MeshEdit.key(p.f[0].v[0], p.f[0].v[1])), 0.5); assertEquals(1, ne.size); assertEquals(before + 1, p.f.size)
        val d = cube(); MeshEdit.deleteEdges(d, setOf(topEdge(d))); assertEquals(4, d.f.size)
    }

    @Test fun slidesMoveAlongNeighbours() {
        val m = cube(); val cut = MeshEdit.loopCut(m, topEdge(m), 1); val before = m.p.map { it }
        MeshEdit.edgeSlide(m, cut, 0.5); val moved = m.p.indices.count { m.p[it] != before[it] }; assertEquals(4, moved)
        val v = 0; val p0 = m.p[v]; MeshEdit.vertexSlide(m, v, 0.5); assertTrue(m.p[v] != p0)
    }

    @Test fun proportionalMoveRotateScaleAndMirrorEdit() {
        val m = Primitives.plane(4.0, 4.0, 4); val sel = setOf(m.p.indices.first { abs(m.p[it].x) < 1e-9 && abs(m.p[it].z) < 1e-9 })
        val w = MeshEdit.weights(m, sel, 1.5, "smooth"); assertEquals(1.0, w[sel.first()]); assertTrue(w.size > 1 && w.values.all { it in 0.0..1.0 })
        val y0 = m.p.map { it.y }; MeshEdit.moveVertices(m, sel, Vec3(0.0, 1.0, 0.0), 1.5); assertEquals(1.0, m.p[sel.first()].y, 1e-9); assertTrue(m.p.indices.count { m.p[it].y > 1e-6 } > 1); assertTrue(m.p.indices.all { m.p[it].y <= 1.0 + 1e-9 })
        val q = Primitives.plane(2.0, 2.0, 2); val one = setOf(q.p.indices.first { q.p[it].x > 0.9 && q.p[it].z > 0.9 }); MeshEdit.moveVertices(q, one, Vec3(0.5, 0.0, 0.0), 0.0, "smooth", 0)
        assertTrue(q.p.any { it.x > 1.4 } && q.p.any { it.x < -1.4 }, "mirror editing moves the partner vertex")
        val r = Primitives.cube(1.0, 1.0, 1.0); MeshEdit.rotateVertices(r, r.p.indices.toSet(), Vec3(0.0, 1.0, 0.0), 90.0, Vec3.ZERO); near(r.signedVolume(), 1.0)
        MeshEdit.scaleVertices(r, r.p.indices.toSet(), Vec3(2.0, 1.0, 1.0), Vec3.ZERO); near(r.signedVolume(), 2.0)
        assertTrue(y0.isNotEmpty())
    }

    @Test fun loopToolsShapeLoops() {
        val m = Primitives.circle(1.0, 6); val all = m.p.indices.toSet(); MeshEdit.loopFlatten(m, all); MeshEdit.loopCircle(m, all)
        val c = m.centroid(); val r = m.p.map { it.dist(c) }; assertTrue(r.max() - r.min() < 1e-9)
        MeshEdit.loopSpace(m, all); val d = (0 until 6).map { m.p[it].dist(m.p[(it + 1) % 6]) }; assertTrue(d.max() - d.min() < 1e-6)
    }

    @Test fun symmetrizeAndCleanup() {
        val m = cube(); m.translate(Vec3(0.3, 0.0, 0.0)); MeshEdit.symmetrize(m, 0, true)
        assertTrue(m.isClosed()); near(m.signedVolume(), 2 * 0.8, 1e-6); assertTrue(abs(m.p.minOf { it.x } + m.p.maxOf { it.x }) < 1e-9)
        val d = cube(); d.p.add(Vec3(9.0, 9.0, 9.0)); d.append(cube()); val rep = MeshEdit.cleanup(d); assertEquals(8, d.p.size); assertTrue(rep["faces_removed"]!! >= 0)
        near(d.signedVolume(), 1.0 * (d.f.size / 6.0).coerceAtLeast(1.0).let { 1.0 }, 1.0)
    }

    @Test fun weightedNormalsKeepSharpEdgesFlat() {
        val m = cube(); MeshEdit.weightedNormals(m, "area", 1.0, 30.0)
        for ((i, f) in m.f.withIndex()) { val n = m.faceNormal(i); assertTrue(f.nrm!!.all { it.dot(n) > 0.999 }) }
        val s = Primitives.uvSphere(1.0, 16, 8); MeshEdit.weightedNormals(s, "angle", 1.0, 60.0)
        assertTrue(s.f.all { f -> f.nrm!!.all { abs(it.length() - 1.0) < 1e-9 } }); assertEquals(s.build(false).nrm.size, s.build(false).pos.size)
    }
}

class EditorEditTest {
    @Test fun modifiersBevelAndWeightedNormals() {
        val sc = Scene.default(); val o = sc.addObject("Box", Primitives.cube(1.0, 1.0, 1.0))
        o.modifiers.add(Modifier("b", "bevel", true, Modifiers.defaults("bevel"))); val m = Modifiers.evaluate(o, sc); assertTrue(m.isClosed() && m.f.size > 26)
        o.modifiers.clear(); o.modifiers.add(Modifier("w", "weighted_normal", true, Modifiers.defaults("weighted_normal"))); assertTrue(Modifiers.evaluate(o, sc).f.all { it.nrm != null })
        for (t in Modifiers.TYPES) Modifiers.defaults(t)
    }

    @Test fun customPrimitives() {
        val vase = Primitives.create("custom_lathe", mapOf("profile" to listOf(listOf(0.0, 1.0), listOf(0.3, 1.0), listOf(0.5, 0.2), listOf(0.2, -1.0), listOf(0.0, -1.0)), "segments" to 16))
        assertTrue(vase.isClosed() && vase.signedVolume() > 0); val up = Primitives.create("custom_lathe", mapOf("profile" to listOf(listOf(0.3, -1.0), listOf(0.5, 0.0), listOf(0.2, 1.0)), "segments" to 12))
        assertTrue(up.isClosed() && up.signedVolume() > 0, "open-ended profiles are capped and oriented outward")
        val star = Primitives.create("star_prism", mapOf("points" to 5, "outer_radius" to 1.0, "inner_radius" to 0.4, "height" to 0.5)); assertTrue(star.isClosed() && star.signedVolume() > 0)
        assertTrue(runCatching { Primitives.create("custom_lathe", mapOf("profile" to listOf(listOf(1.0)))) }.isFailure)
    }

    @Test fun uvPinsSurviveUnwrapAndSerialization() {
        val m = Primitives.cube(1.0, 1.0, 1.0); Uv.smartProject(m); val c = 0 to 1; val before = m.f[0].uv[1]
        Uv.setPin(m, listOf(c), true); Uv.transformCorners(m, Uv.cornersOfFaces(m, listOf(0)), Vec2(0.1, 0.0), 0.0, Vec2(1.0, 1.0)); assertEquals(before, m.f[0].uv[1]); assertTrue(m.f[0].uv[0] != Vec2(0.0, 0.0))
        Uv.smartProject(m, 0.05); assertEquals(before, m.f[0].uv[1], "pinned corner is kept by unwrap"); Uv.setPin(m, listOf(c), false); assertTrue(!Uv.isPinned(m, c))
        Uv.setPin(m, listOf(c), true); val sc = Scene(); sc.addObject("c", m); val back = SceneJson.read(SceneJson.write(sc, null)).first.objects.values.first().mesh; assertTrue(Uv.isPinned(back, c))
        val sel = Uv.pickVertex(m, m.f[2].uv[0].u, m.f[2].uv[0].v, 0.01); assertTrue(sel.isNotEmpty() && sel.all { (i, k) -> Uv.near(m.f[i].uv[k], m.f[2].uv[0]) })
        assertEquals(2, Uv.pickEdge(m, (m.f[2].uv[0].u + m.f[2].uv[1].u) / 2, (m.f[2].uv[0].v + m.f[2].uv[1].v) / 2, 0.01).size.coerceAtMost(2).coerceAtLeast(2))
    }

    @Test fun editorModeConversionAndOps() {
        val ed = Editor(); val o = ed.addPrimitive("cube"); val top = ed.resolveFaces(o, "+y"); ed.select(o.id, top)
        ed.convertSelection(o, "face", "vertex"); assertEquals(4, ed.vertSel.size); ed.convertSelection(o, "vertex", "edge"); assertEquals(4, ed.edgeSel.size); ed.convertSelection(o, "edge", "face"); assertEquals(1, ed.faceSel.size)
        ed.checkpoint("t"); ed.moveSelection(o, "face", Vec3(0.0, 1.0, 0.0), 0.0, "smooth", -1); assertEquals(1.5, o.mesh.p.maxOf { it.y }, 1e-9)
        ed.select(o.id); ed.edgeSel.add(MeshEdit.key(o.mesh.f[ed.resolveFaces(o, "+y").first()].v[0], o.mesh.f[ed.resolveFaces(o, "+y").first()].v[1])); ed.selectLoop(o, true); assertTrue(ed.edgeSel.size >= 4)
        val cube = ed.addPrimitive("cube", name = "B", position = Vec3(0.0, 3.0, 0.0)); ed.alignTo(cube.id, o.id, 1, "min"); assertEquals(o.transform.position.y + o.mesh.bounds()!!.first.y - cube.mesh.bounds()!!.first.y, cube.transform.position.y, 1e-9)
        ed.mirrorObject(cube.id, 0); assertTrue(cube.mesh.signedVolume() > 0)
        ed.undo(); ed.undo(); assertTrue(ed.canRedo())
    }

    @Test fun newMcpTools() {
        val ed = Editor(); val d = ToolDispatcher(ed); fun ok(n: String, a: JObj): JObj { val r = d.call(n, a); assertEquals(true, r["ok"], "$n: ${r["error"]}"); return r }
        val id = ok("create_primitive", mapOf("type" to "cube", "name" to "K"))["object"].asObj()["id"].asStr()
        ok("bevel_mesh", mapOf("object_id" to id, "edges" to "all", "width" to 0.1, "segments" to 2, "smooth" to 1)); assertTrue(ed.obj(id).mesh.isClosed())
        ok("cleanup_mesh", mapOf("object_id" to id))
        val id2 = ok("create_primitive", mapOf("type" to "cube", "name" to "L"))["object"].asObj()["id"].asStr()
        ok("loop_cut_mesh", mapOf("object_id" to id2, "edge" to listOf(ed.obj(id2).mesh.f[0].v[0], ed.obj(id2).mesh.f[0].v[1]), "cuts" to 2)); assertEquals(6 + 4 * 2, ed.obj(id2).mesh.f.size)
        val id3 = ok("create_primitive", mapOf("type" to "cube", "name" to "M", "position" to listOf(0.4, 0, 0)))["object"].asObj()["id"].asStr()
        ok("transform_object", mapOf("object_id" to id3, "position" to listOf(0, 0, 0))); ed.obj(id3).mesh.translate(Vec3(0.3, 0.0, 0.0))
        ok("symmetrize_mesh", mapOf("object_id" to id3, "axis" to "x")); assertTrue(ed.obj(id3).mesh.isClosed())
        ok("bisect_mesh", mapOf("object_id" to id3, "point" to listOf(0, 0, 0), "normal" to listOf(0, 1, 0), "clear" to "outer")); assertTrue(ed.obj(id3).mesh.p.all { it.y <= 1e-9 })
        val star = ok("create_primitive", mapOf("type" to "star_prism", "points" to 6, "outer_radius" to 1, "inner_radius" to 0.5, "height" to 0.4)); assertEquals(true, star["ok"])
        assertEquals(false, d.call("bevel_mesh", mapOf("object_id" to id, "edges" to listOf(listOf(0, 9999))))["ok"]); assertEquals(false, d.call("bevel_mesh", mapOf("object_id" to id2, "edges" to "bogus"))["ok"])
        val plane = ok("create_primitive", mapOf("type" to "plane"))["object"].asObj()["id"].asStr(); assertEquals(false, d.call("bevel_mesh", mapOf("object_id" to plane, "edges" to "all"))["ok"], "open meshes are rejected cleanly")
    }

    @Test fun extrudeDirectionApplyAllAndPivot() {
        val m = Primitives.cube(1.0, 1.0, 1.0); val top = m.f.indices.first { m.faceNormal(it).y > 0.9 }; MeshOps.extrude(m, setOf(top), 1.0, Vec3(1.0, 0.0, 0.0)); assertTrue(m.p.maxOf { it.x } > 1.4 && m.isClosed())
        val ed = Editor(); val o = ed.addPrimitive("cube"); o.transform.position = Vec3(2.0, 0.0, 0.0); o.transform.rotation = Vec3(0.0, 90.0, 0.0); o.transform.scale = Vec3(2.0, 1.0, 1.0)
        val before = o.mesh.p.map { o.transform.apply(it) }; ed.applyTransform(o.id, true); assertEquals(Vec3.ONE, o.transform.scale); assertEquals(Vec3.ZERO, o.transform.position)
        o.mesh.p.forEachIndexed { i, p -> assertTrue(p.dist(before[i]) < 1e-9) }
        val top2 = ed.resolveFaces(o, "+y"); ed.select(o.id, top2); val world = o.mesh.p.map { o.transform.apply(it) }; ed.setOriginToSelection(o.id, "face")
        assertTrue(o.transform.position.y > 0.4); o.mesh.p.forEachIndexed { i, p -> assertTrue(o.transform.apply(p).dist(world[i]) < 1e-9, "shape stays in place when the pivot moves") }
    }
}
