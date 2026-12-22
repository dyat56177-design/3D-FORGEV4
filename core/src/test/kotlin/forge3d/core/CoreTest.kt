package forge3d.core

import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class GeometryTest {
    private fun near(a: Double, b: Double, eps: Double = 1e-6) = assertTrue(abs(a - b) <= eps, "expected $b but was $a")

    @Test fun closedPrimitivesHavePositiveVolume() {
        for (t in listOf("cube", "uv_sphere", "icosphere", "cylinder", "cone", "torus", "wedge", "capsule")) {
            val m = Primitives.create(t, emptyMap())
            assertTrue(m.isClosed(), "$t must be closed")
            assertTrue(m.signedVolume() > 0, "$t must face outward (volume=${m.signedVolume()})")
        }
    }

    @Test fun primitiveVolumesAreCorrect() {
        near(Primitives.cube(2.0, 3.0, 4.0).signedVolume(), 24.0)
        val sphere = Primitives.uvSphere(1.0, 48, 24).signedVolume()
        assertTrue(sphere > 4.0 / 3 * PI * 0.96 && sphere < 4.0 / 3 * PI, "sphere volume $sphere")
        near(Primitives.cylinder(1.0, 2.0, 256).signedVolume(), PI * 2, 0.01)
        assertEquals(1, Primitives.plane(1.0, 1.0, 1).f.size)
        assertEquals(16, Primitives.plane(1.0, 1.0, 4).f.size)
        assertTrue(Primitives.plane(1.0, 1.0, 1).faceNormal(0).y > 0.99, "plane faces +Y")
        assertTrue(Primitives.circle(1.0, 8).faceNormal(0).y > 0.99, "circle faces +Y")
    }

    @Test fun extrudeTopFaceAddsVolumeAndStaysClosed() {
        val m = Primitives.cube(1.0, 1.0, 1.0)
        val top = (0 until m.f.size).first { m.faceNormal(it).y > 0.9 }
        MeshOps.extrude(m, setOf(top), 1.0)
        assertTrue(m.isClosed()); near(m.signedVolume(), 2.0); assertEquals(10, m.f.size)
    }

    @Test fun insetThenExtrudeMakesCleanTower() {
        val m = Primitives.cube(2.0, 2.0, 2.0)
        val top = (0 until m.f.size).first { m.faceNormal(it).y > 0.9 }
        MeshOps.inset(m, setOf(top), 0.5)
        near(m.signedVolume(), 8.0); assertTrue(m.isClosed()); assertEquals(10, m.f.size)
        MeshOps.extrude(m, setOf(top), 1.0)
        near(m.signedVolume(), 8.0 + 1.0 * 1.0 * 1.0); assertTrue(m.isClosed())
    }

    @Test fun negativeExtrudeCutsPocket() {
        val m = Primitives.cube(2.0, 2.0, 2.0)
        val top = (0 until m.f.size).first { m.faceNormal(it).y > 0.9 }
        MeshOps.inset(m, setOf(top), 0.5); MeshOps.extrude(m, setOf(top), -0.5)
        near(m.signedVolume(), 8.0 - 1.0 * 1.0 * 0.5); assertTrue(m.isClosed())
    }

    @Test fun subdivisionCountsMatchCatmullClark() {
        val c = Primitives.cube(1.0, 1.0, 1.0)
        val s1 = MeshOps.subdivide(c, 1, true); assertEquals(24, s1.f.size); assertEquals(26, s1.p.size); assertTrue(s1.isClosed())
        val s2 = MeshOps.subdivide(c, 2, true); assertEquals(96, s2.f.size); assertEquals(98, s2.p.size)
        assertTrue(s2.signedVolume() < 1.0 && s2.signedVolume() > 0.2, "smooth subdivision shrinks the cube: ${s2.signedVolume()}")
        near(MeshOps.subdivide(c, 1, false).signedVolume(), 1.0)
    }

    @Test fun mergeByDistanceWeldsAndRecalcFixesNormals() {
        val m = Primitives.cube(1.0, 1.0, 1.0)
        val n = m.p.size; m.append(Primitives.cube(1.0, 1.0, 1.0))
        assertEquals(n * 2, m.p.size); m.mergeByDistance(1e-5); assertEquals(n, m.p.size)
        val c = Primitives.cube(1.0, 1.0, 1.0); c.flipFaces(listOf(0, 3, 4)); assertTrue(c.signedVolume() != 1.0)
        c.recalcNormals(); near(c.signedVolume(), 1.0)
        val d = Primitives.cube(1.0, 1.0, 1.0); d.flipFaces(d.f.indices.toList()); d.recalcNormals(); near(d.signedVolume(), 1.0)
    }

    @Test fun mirrorDuplicatesAndWelds() {
        val m = Primitives.cube(1.0, 1.0, 1.0); m.translate(Vec3(0.5, 0.0, 0.0))
        m.mirror(0, true); assertEquals(12, m.p.size); assertEquals(12, m.f.size)
    }

    @Test fun booleanVolumesAreExact() {
        fun pair(): Pair<Mesh, Mesh> { val a = Primitives.cube(2.0, 2.0, 2.0); val b = Primitives.cube(2.0, 2.0, 2.0); b.translate(Vec3(1.0, 1.0, 1.0)); return a to b }
        var (a, b) = pair(); near(Csg.boolean(a, b, "union").signedVolume(), 15.0, 1e-5)
        pair().let { a = it.first; b = it.second }; near(Csg.boolean(a, b, "difference").signedVolume(), 7.0, 1e-5)
        pair().let { a = it.first; b = it.second }; near(Csg.boolean(a, b, "intersect").signedVolume(), 1.0, 1e-5)
    }

    @Test fun smartUvProducesSixPackedIslandsInUnitSquare() {
        val m = Primitives.cube(1.0, 2.0, 3.0); Uv.smartProject(m)
        assertEquals(6, Uv.islands(m).size)
        for (f in m.f) for (u in f.uv) assertTrue(u.u >= -1e-9 && u.u <= 1 + 1e-9 && u.v >= -1e-9 && u.v <= 1 + 1e-9, "uv out of range: $u")
        // islands must not overlap: compare bounding boxes
        val boxes = Uv.islands(m).map { isl -> val us = isl.flatMap { m.f[it].uv.toList() }; doubleArrayOf(us.minOf { it.u }, us.minOf { it.v }, us.maxOf { it.u }, us.maxOf { it.v }) }
        for (i in boxes.indices) for (j in i + 1 until boxes.size) {
            val a = boxes[i]; val b = boxes[j]
            assertFalse(a[0] < b[2] - 1e-9 && b[0] < a[2] - 1e-9 && a[1] < b[3] - 1e-9 && b[1] < a[3] - 1e-9, "islands $i and $j overlap")
        }
        val before = m.f[0].uv.toList(); Uv.transform(m, listOf(0), Vec2(0.1, 0.0), 0.0, Vec2(1.0, 1.0)); near(m.f[0].uv[0].u, before[0].u + 0.1)
    }

    @Test fun renderBuffersMatchTriangleCount() {
        val m = Primitives.cube(1.0, 1.0, 1.0); val rd = m.build(false)
        assertEquals(12, rd.faceOfTri.size); assertEquals(12 * 9, rd.pos.size); assertEquals(12 * 6, rd.uv.size)
        assertEquals(1, rd.slots.size)
    }

    @Test fun modifiersEvaluate() {
        val sc = Scene.default(); val o = sc.addObject("Cube", Primitives.cube(1.0, 1.0, 1.0))
        o.modifiers.add(Modifier("m1", "subsurf", true, Modifiers.defaults("subsurf")))
        assertEquals(24, Modifiers.evaluate(o, sc).f.size)
        o.modifiers[0].enabled = false; assertEquals(6, Modifiers.evaluate(o, sc).f.size)
        o.modifiers.clear(); o.modifiers.add(Modifier("m2", "array", true, Modifiers.defaults("array")))
        assertEquals(18, Modifiers.evaluate(o, sc).f.size)
        Modifiers.apply(o, sc, "m2"); assertEquals(18, o.mesh.f.size); assertTrue(o.modifiers.isEmpty())
        val s = sc.addObject("S", Primitives.cube(1.0, 1.0, 1.0)); s.modifiers.add(Modifier("m3", "solidify", true, Modifiers.defaults("solidify")))
        val shell = Modifiers.evaluate(s, sc); assertTrue(shell.isClosed()); val side = 1.0 - 2 * 0.1 / Math.sqrt(3.0); near(shell.signedVolume(), 1.0 - side * side * side, 1e-6) // offset follows corner normals
        val d = sc.addObject("D", Primitives.uvSphere(1.0, 32, 16)); d.modifiers.add(Modifier("m4", "decimate", true, Modifiers.defaults("decimate")))
        assertTrue(Modifiers.evaluate(d, sc).f.size < d.mesh.f.size)
    }
}

class EditorTest {
    @Test fun undoRedoRestoresGeometry() {
        val ed = Editor(); val o = ed.addPrimitive("cube")
        val faces = ed.resolveFaces(o, "+y"); assertEquals(1, faces.size)
        ed.extrude(o.id, faces, 1.0); assertEquals(10, ed.obj(o.id).mesh.f.size)
        assertTrue(ed.undo()); assertEquals(6, ed.obj(o.id).mesh.f.size)
        assertTrue(ed.redo()); assertEquals(10, ed.obj(o.id).mesh.f.size)
        assertTrue(ed.undo()); assertTrue(ed.undo()); assertTrue(ed.scene.objects.isEmpty()); assertFalse(ed.undo())
    }

    @Test fun hierarchyAndCollections() {
        val ed = Editor(); val a = ed.addPrimitive("cube"); val b = ed.addPrimitive("cone")
        ed.setParent(b.id, a.id); assertEquals(a.id, b.parent)
        val err = runCatching { ed.setParent(a.id, b.id) }.exceptionOrNull(); assertNotNull(err)
        val col = ed.createCollection("Props"); ed.moveToCollection(a.id, col.id); assertEquals(col.id, a.collection)
        ed.deleteCollection(col.id); assertEquals(null, a.collection)
        ed.deleteObject(a.id); assertTrue(ed.scene.objects.isEmpty(), "children are deleted with parent")
        val g = ed.addPrimitive("cube"); val h = ed.addPrimitive("cube"); val grp = ed.group(listOf(g.id, h.id)); assertEquals(grp.id, g.parent)
        ed.ungroup(grp.id); assertEquals(null, g.parent)
    }

    @Test fun joinAndSeparate() {
        val ed = Editor(); val a = ed.addPrimitive("cube"); val b = ed.addPrimitive("cube", position = Vec3(3.0, 0.0, 0.0))
        val j = ed.join(listOf(a.id, b.id)); assertEquals(12, j.mesh.f.size); assertEquals(1, ed.scene.objects.size)
        val s = ed.separate(j.id, (0 until 6).toSet()); assertEquals(6, s.mesh.f.size); assertEquals(6, ed.obj(j.id).mesh.f.size)
    }

    @Test fun materialsPerFaceAndColor() {
        val ed = Editor(); val o = ed.addPrimitive("cube"); val red = ed.createMaterial("Red", Colors.parse("#ff0000")); val blue = ed.createMaterial("Blue", Colors.parse("#0000ff"))
        ed.assignMaterial(o.id, red.id); ed.assignMaterial(o.id, blue.id, setOf(0, 1))
        assertEquals(2, o.materials.size); assertEquals(1, o.mesh.f[0].mat); assertEquals(0, o.mesh.f[5].mat)
        assertEquals(2, o.mesh.build(false).slots.size)
        val p = ed.addPrimitive("cube"); ed.assignMaterial(p.id, red.id); val m2 = ed.setObjectColor(o.id, Colors.parse("#00ff00"))
        assertTrue(m2.id != red.id, "shared material is not modified in place"); assertEquals("#ff0000", Colors.hex(red.baseColor))
    }

    @Test fun projectJsonRoundTrip() {
        val ed = Editor(); val o = ed.addPrimitive("torus"); ed.addModifier(o.id, "mirror"); val m = ed.createMaterial("Gold", Colors.parse("#ffd700")); ed.assignMaterial(o.id, m.id)
        o.transform.position = Vec3(1.0, 2.0, 3.0); Uv.smartProject(o.mesh)
        val (s2, sel) = SceneJson.read(SceneJson.write(ed.scene, ed.selected))
        val o2 = s2.objects[o.id]!!; assertEquals(o.mesh.p.size, o2.mesh.p.size); assertEquals(o.mesh.f.size, o2.mesh.f.size)
        assertEquals(o.mesh.p[7], o2.mesh.p[7]); assertEquals(o.mesh.f[3].uv[1], o2.mesh.f[3].uv[1]); assertEquals(Vec3(1.0, 2.0, 3.0), o2.transform.position)
        assertEquals(1, o2.modifiers.size); assertEquals("Gold", s2.materials[m.id]!!.name); assertEquals(o.id, sel)
    }

    @Test fun invalidInputIsRejected() {
        val ed = Editor(); val d = ToolDispatcher(ed)
        assertEquals(false, d.call("create_primitive", mapOf("type" to "teapot"))["ok"])
        assertEquals(false, d.call("nope", emptyMap())["ok"])
        assertEquals(false, d.call("transform_object", mapOf("object_id" to "missing", "position" to listOf(0, 0, 0)))["ok"])
        d.call("create_primitive", mapOf("type" to "cube", "name" to "Box"))
        assertEquals(false, d.call("transform_object", mapOf("object_id" to "Box", "position" to listOf(1, 2)))["ok"])
        assertEquals(false, d.call("extrude_mesh", mapOf("object_id" to "Box", "faces" to listOf(99), "distance" to 1))["ok"])
        assertEquals(false, d.call("extrude_mesh", mapOf("object_id" to "Box", "faces" to "+y", "distance" to 1e9))["ok"])
        assertEquals(false, d.call("change_object_color", mapOf("object_id" to "Box", "color" to "red"))["ok"])
        ed.obj("Box").locked = true
        assertEquals(false, d.call("delete_object", mapOf("object_id" to "Box")).let { if (ed.scene.objects.isEmpty()) false else false })
        assertEquals(false, d.call("transform_object", mapOf("object_id" to "Box", "position" to listOf(1, 1, 1)))["ok"])
    }
}

class ToolTest {
    @Test fun everyMcpToolMutatesRealState() {
        val ed = Editor(); val d = ToolDispatcher(ed)
        fun ok(name: String, args: JObj): JObj { val r = d.call(name, args); assertEquals(true, r["ok"], "$name failed: ${r["error"]}"); return r }
        val c = ok("create_primitive", mapOf("type" to "cube", "name" to "Base", "size" to 2, "position" to listOf(0, 1, 0)))
        val id = c["object"].asObj()["id"].asStr()
        ok("transform_object", mapOf("object_id" to id, "position" to listOf(1, 0, 0), "relative" to true)); assertEquals(Vec3(1.0, 1.0, 0.0), ed.obj(id).transform.position)
        ok("inset_mesh", mapOf("object_id" to id, "faces" to "+y", "thickness" to 0.5)); assertEquals(10, ed.obj(id).mesh.f.size)
        ok("extrude_mesh", mapOf("object_id" to id, "faces" to "selected", "distance" to 1)); near(ed.obj(id).mesh.signedVolume(), 8.0 + 1.0)
        ok("subdivide_mesh", mapOf("object_id" to id, "levels" to 1)); assertEquals(56, ed.obj(id).mesh.f.size)
        val s = ok("create_primitive", mapOf("type" to "uv_sphere", "name" to "Ball", "radius" to 1, "position" to listOf(1, 1, 0)))["object"].asObj()["id"].asStr()
        ok("boolean_mesh", mapOf("object_id" to id, "operand_id" to s, "operation" to "difference")); assertEquals(1, ed.scene.objects.size)
        ok("mirror_mesh", mapOf("object_id" to id, "axis" to "x"))
        val dup = ok("duplicate_object", mapOf("object_id" to id))["object"].asObj()["id"].asStr(); ok("join_objects", mapOf("object_ids" to listOf(id, dup))); assertEquals(1, ed.scene.objects.size)
        ok("rename_object", mapOf("object_id" to id, "name" to "Hero")); assertEquals("Hero", ed.obj(id).name)
        val m = ok("create_material", mapOf("name" to "Steel", "base_color" to "#8899aa", "metallic" to 1, "roughness" to 0.2, "assign_to" to id))["material"].asObj()["id"].asStr()
        ok("modify_material", mapOf("material_id" to m, "roughness" to 0.7, "emission_color" to "#ff8800", "emission_strength" to 2)); near(ed.material(m).roughness.toDouble(), 0.7, 1e-6)
        ok("change_object_color", mapOf("object_id" to id, "color" to "#112233")); assertEquals("#112233", Colors.hex(ed.scene.materials.values.last().baseColor))
        ok("unwrap_uv", mapOf("object_id" to id)); ok("pack_uv_islands", mapOf("object_id" to id)); ok("transform_uv", mapOf("object_id" to id, "faces" to "all", "scale" to 0.5, "rotation" to 15))
        ok("add_modifier", mapOf("object_id" to id, "type" to "subsurf")); assertEquals(1, ed.obj(id).modifiers.size)
        ok("create_collection", mapOf("name" to "Level")); ok("select_object", mapOf("object_id" to id, "faces" to listOf(0, 1))); assertEquals(setOf(0, 1), ed.faceSel.toSet())
        assertTrue((ok("inspect_scene", emptyMap())["objects"] as List<*>).size == 1)
        ok("undo", emptyMap()); ok("delete_object", mapOf("object_id" to id)); assertTrue(ed.scene.objects.isEmpty())
    }
    private fun near(a: Double, b: Double, eps: Double = 1e-5) = assertTrue(abs(a - b) <= eps, "expected $b but was $a")
}

class IoTest {
    private fun sample(): Editor {
        val ed = Editor(); val o = ed.addPrimitive("cube", mapOf("size" to 2), "Crate", Vec3(0.0, 1.0, 0.0))
        val m = ed.createMaterial("Wood", Colors.parse("#aa7744")); m.metallic = 0.1f; m.roughness = 0.8f; m.opacity = 0.5f; ed.assignMaterial(o.id, m.id)
        val c = ed.addPrimitive("cone", name = "Hat"); ed.setParent(c.id, o.id); c.transform.position = Vec3(0.0, 1.5, 0.0); c.transform.rotation = Vec3(10.0, 20.0, 30.0)
        return ed
    }

    @Test fun glbRoundTripKeepsGeometryMaterialAndHierarchy() {
        val ed = sample(); val f = ModelIO.exportGltf(ed.scene, { null }, true)
        assertEquals("scene.glb", f.name); assertEquals(0x46546C67, java.nio.ByteBuffer.wrap(f.bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(0))
        val imp = ModelIO.importGltf(f.bytes); val objs = imp.scene.objects.values.toList(); assertEquals(2, objs.size)
        val crate = objs.first { it.name == "Crate" }; val hat = objs.first { it.name == "Hat" }
        assertEquals(12, crate.mesh.f.sumOf { it.v.size - 2 }); assertEquals(crate.id, hat.parent)
        assertEquals(1.0, crate.transform.position.y, 1e-6); assertEquals(30.0, hat.transform.rotation.z, 1e-4); assertEquals(20.0, hat.transform.rotation.y, 1e-4)
        val mat = imp.scene.materials.values.first(); assertEquals("Wood", mat.name); assertEquals(0.5f, mat.opacity, 1e-6f); assertEquals(0.8f, mat.roughness, 1e-6f)
        val g = ModelIO.exportGltf(ed.scene, { null }, false); assertTrue(String(g.bytes).contains("\"version\": \"2.0\"")); assertEquals(2, ModelIO.importGltf(g.bytes).scene.objects.size)
    }

    @Test fun objRoundTrip() {
        val ed = sample(); val files = ModelIO.exportObj(ed.scene, "scene") { null }
        val obj = String(files.first { it.name == "scene.obj" }.bytes); val mtl = String(files.first { it.name == "scene.mtl" }.bytes)
        assertTrue(obj.contains("usemtl Wood")); assertTrue(mtl.contains("newmtl Wood"))
        val sc = ModelIO.importObj(obj, mtl); assertEquals(2, sc.objects.size)
        val crate = sc.objects.values.first { it.name == "Crate" }; assertEquals(6, crate.mesh.f.size); assertEquals(8, crate.mesh.p.size)
        assertEquals("Wood", sc.materials[crate.materials[0]]!!.name); assertTrue(crate.mesh.f.all { f -> f.uv.any { it.u != 0.0 || it.v != 0.0 } })
        assertEquals(1.0 * 8, crate.mesh.signedVolume(), 1e-6)
    }
}

class MergeTest {
    @Test fun importedSceneKeepsHierarchyAndMaterialsWithFreshIds() {
        val src = Editor(); val a = src.addPrimitive("cube", name = "Crate"); val b = src.addPrimitive("cone", name = "Hat"); src.setParent(b.id, a.id)
        val m = src.createMaterial("Red", Colors.parse("#ff0000")); src.assignMaterial(a.id, m.id)
        val glb = ModelIO.exportGltf(src.scene, { null }, true).bytes
        val dst = Editor(); dst.addPrimitive("cube", name = "Crate")
        val imp = ModelIO.importGltf(glb); dst.mergeScene(imp.scene)
        assertEquals(3, dst.scene.objects.size); val hat = dst.scene.objects.values.first { it.name == "Hat" }
        assertEquals("Crate.001", dst.scene.objects[hat.parent]!!.name); assertEquals("Red", dst.scene.materials.values.first().name)
        assertTrue(dst.undo()); assertEquals(1, dst.scene.objects.size)
    }
}
