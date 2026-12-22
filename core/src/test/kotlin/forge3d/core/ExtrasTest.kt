package forge3d.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExtrasTest {
    private val Editor.o get() = scene.objects.values.last()

    @Test fun newGeneratorsProduceVisibleGeometry() {
        for (t in listOf("spiral", "rounded_rect", "rail", "joint")) {
            val e = Editor(Scene()); e.addPrimitive(t)
            assertTrue(Modifiers.evaluate(e.o, e.scene).f.isNotEmpty(), t)
        }
    }

    @Test fun remeshGivesAClosedMeshOfSimilarSize() {
        val e = Editor(Scene()); e.addPrimitive("uv_sphere"); e.remesh(e.o.id, 24)
        assertEquals(0, e.meshReport(e.o.id)["boundary_edges"])
        assertTrue(e.o.mesh.p.maxOf { it.x } in 0.4..0.56)
        e.relax(e.o.id, 3); e.undo(); e.undo()
    }

    @Test fun reportFindsOpenEdges() {
        val e = Editor(Scene()); e.addPrimitive("plane")
        assertEquals(4, e.meshReport(e.o.id)["boundary_edges"])
    }

    @Test fun latticeCurveDeformAndMultiLoftChangeShape() {
        val e = Editor(Scene()); e.addPrimitive("spiral"); val path = e.o
        e.addPrimitive("cube"); val cube = e.o
        val lat = e.addModifier(cube.id, "lattice")
        e.setModifierParam(cube.id, lat.id, "corner +++ x", 1.0)
        assertEquals(1.5, Modifiers.evaluate(cube, e.scene).p.maxOf { it.x }, 1e-9)
        e.addModifier(cube.id, "curve_deform", mapOf("operand" to path.id))
        assertTrue(Modifiers.evaluate(cube, e.scene).p != cube.mesh.p)
        val line = listOf(Vec3.ZERO, Vec3(1.0, 0.0, 0.0))
        val m = Surface.loft(listOf(line, line.map { it + Vec3(0.0, 1.0, 0.0) }, line.map { it + Vec3(0.0, 2.0, 0.0) }), 2)
        assertEquals(2.0, m.p.maxOf { it.y }, 1e-9); assertEquals(5 * 16, m.p.size) // 16 samples per ring
    }
}
