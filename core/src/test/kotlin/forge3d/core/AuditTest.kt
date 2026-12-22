package forge3d.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AuditTest {
    private val Editor.o get() = scene.objects.values.last()

    @Test fun straightPathAlongTheAxisLeavesTheMeshUnrotated() {
        val src = Primitives.cube(2.0, 0.4, 0.2)
        val out = Extras.curveDeform(src, listOf(Vec3(-1.0, 0.0, 0.0), Vec3(1.0, 0.0, 0.0)), 0)
        for (i in src.p.indices) assertTrue(src.p[i].dist(out.p[i]) < 1e-9, "${src.p[i]} -> ${out.p[i]}")
    }

    @Test fun remeshKeepsOverlappingPartsSolid() {
        val e = Editor(Scene()); e.addPrimitive("joint"); e.remesh(e.o.id, 48)
        // No inner cavity: nothing may sit well inside the ball where the shafts pass through it.
        assertTrue(e.o.mesh.p.none { it.y in 0.14..0.18 && it.x * it.x + it.z * it.z < 0.0036 })
    }

    @Test fun loftBetweenClosedOutlinesHasNoSeam() {
        val e = Editor(Scene()); e.addPrimitive("rounded_rect"); val a = e.o
        e.addPrimitive("rounded_rect", position = Vec3(0.0, 0.0, 1.0)); val b = e.o
        a.modifiers.single().enabled = false
        e.addModifier(a.id, "loft", mapOf("operand" to b.id, "segments" to 2))
        val m = Modifiers.evaluate(a, e.scene)
        assertTrue(Extras.report(m).getValue("boundary_edges") > 0)
        assertTrue(m.p.filter { it.z > 0.01 && it.z < 0.99 }.let { mid -> val use = HashMap<Pair<Int, Int>, Int>()
            m.f.forEach { c -> c.v.indices.forEach { i -> val x = c.v[i]; val y = c.v[(i + 1) % c.v.size]; use.merge(minOf(x, y) to maxOf(x, y), 1, Int::plus) } }
            use.filterValues { it == 1 }.keys.all { (x, y) -> m.p[x] !in mid && m.p[y] !in mid } }, "open seam along the side")
    }

    @Test fun deformFollowsTheBezierShapeThatIsShown() {
        val e = Editor(Scene()); e.addPrimitive("cable"); val path = e.o
        e.addPrimitive("cube"); val cube = e.o
        e.addModifier(cube.id, "curve_deform", mapOf("operand" to path.id))
        val before = Modifiers.evaluate(cube, e.scene).p.toList()
        e.setKnot(path.id, 1, mode = 3); e.setKnot(path.id, 1, out = Vec3(0.0, 3.0, 0.0))
        assertTrue(Modifiers.evaluate(cube, e.scene).p != before)
    }

    @Test fun editingADuplicateLeavesTheOriginalAlone() {
        val e = Editor(Scene()); e.addPrimitive("cable"); val a = e.o
        e.setKnot(a.id, 0, radius = 2.0); val d = e.duplicate(a.id)
        e.setKnot(d.id, 0, radius = 4.0)
        assertEquals(2.0, Curve.knot(a.modifiers.single().params, 0)[0])
    }
}
