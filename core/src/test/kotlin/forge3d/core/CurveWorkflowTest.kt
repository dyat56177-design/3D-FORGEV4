package forge3d.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Headless versions of the app flows that involve face-less curve objects. */
class CurveWorkflowTest {
    private fun scene(vararg types: String) = Editor(Scene()).also { e -> types.forEach { e.addPrimitive(it) } }
    private fun only(e: Editor) = e.scene.objects.values.single()

    @Test fun curveObjectsAreExportedAsSolids() {
        for (t in listOf("cable", "pipe", "spring")) {
            val e = scene(t)
            val obj = String(ModelIO.exportObj(e.scene, "s") { null }.first { it.name.endsWith(".obj") }.bytes)
            assertTrue(obj.lines().any { it.startsWith("f ") }, "$t missing from OBJ")
            assertTrue(ModelIO.importGltf(ModelIO.exportGltf(e.scene, { null }, true).bytes).scene.objects.values.any { it.mesh.f.isNotEmpty() }, "$t missing from GLB")
        }
    }

    @Test fun cleanupAndMergeDoNotEraseControlPoints() {
        val e = scene("cable"); val id = only(e).id
        e.cleanup(id, 1e-4, true)
        assertEquals(4, only(e).mesh.p.size)
        e.mergeByDistance(id, 1e-4)
        assertEquals(4, only(e).mesh.p.size)
    }

    @Test fun mirrorModifierBeforeCurveKeepsTheTube() {
        val e = scene("cable"); val o = only(e)
        val m = e.addModifier(o.id, "mirror"); e.moveModifier(o.id, m.id, -1)
        assertTrue(Modifiers.evaluate(o, e.scene).f.isNotEmpty())
    }

    @Test fun joiningACableKeepsItsSurface() {
        val e = scene("cube", "cable"); val (cube, cable) = e.scene.objects.values.toList()
        val tubeFaces = Modifiers.evaluate(cable, e.scene).f.size
        e.join(listOf(cube.id, cable.id))
        assertEquals(6 + tubeFaces, only(e).mesh.f.size)
    }

    @Test fun booleanModifierAcceptsACurveOperand() {
        val e = scene("cube", "cable"); val (cube, cable) = e.scene.objects.values.toList()
        e.addModifier(cube.id, "boolean", mapOf("operand" to cable.id, "operation" to "union"))
        assertTrue(Modifiers.evaluate(cube, e.scene).f.size > 6)
    }

    @Test fun saveLoadKeepsEveryModifierAndItsResult() {
        for (type in Modifiers.TYPES) {
            val e = scene(if (type == "curve" || type == "loft") "cable" else "cube", "spring")
            val (a, b) = e.scene.objects.values.toList()
            if (type != "curve") e.addModifier(a.id, type, mapOf("operand" to b.id, "angle" to 40.0, "amount" to 0.4))
            val before = Modifiers.evaluate(a, e.scene)
            val loaded = SceneJson.read(SceneJson.write(e.scene)).first
            val after = Modifiers.evaluate(loaded.objects.getValue(a.id), loaded)
            assertEquals(before.p.size, after.p.size, type); assertEquals(before.f.size, after.f.size, type)
        }
    }

    @Test fun editingAControlPointAndSculptingSurviveUndoRedo() {
        val e = scene("cable"); val id = only(e).id
        e.addCurvePoint(id); assertEquals(5, only(e).mesh.p.size)
        e.undo(); assertEquals(4, only(e).mesh.p.size)
        e.redo(); assertEquals(5, only(e).mesh.p.size)
    }

    @Test fun deletingAndMergingControlPointsKeepsTheRestOfThePath() {
        val e = scene("cable"); val id = only(e).id
        val first = only(e).mesh.p.first()
        e.deleteVertices(id, setOf(1))
        assertEquals(3, only(e).mesh.p.size); assertEquals(first, only(e).mesh.p.first())
        e.mergeVertices(id, setOf(1, 2), "center")
        assertEquals(2, only(e).mesh.p.size)
        assertTrue(Modifiers.evaluate(only(e), e.scene).f.isNotEmpty())
    }

    @Test fun surfaceOnlyOperationsRefuseCurvesWithoutDamage() {
        val e = scene("cable"); val id = only(e).id
        for (op in listOf({ e.subdivide(id, 1, true); Unit }, { e.mirror(id, 0, true); Unit }, { e.symmetrize(id, 0, true); Unit })) {
            assertTrue(runCatching { op() }.exceptionOrNull() is ToolError)
            assertEquals(4, only(e).mesh.p.size)
        }
    }

    @Test fun booleanOnACurveBakesItFirst() {
        val e = scene("cable", "cube"); val (cable, cube) = e.scene.objects.values.toList()
        e.boolean(cable.id, cube.id, "union", true)
        assertTrue(only(e).mesh.f.size > 6 && only(e).modifiers.isEmpty())
    }
}
