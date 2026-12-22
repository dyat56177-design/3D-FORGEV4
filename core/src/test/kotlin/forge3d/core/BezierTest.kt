package forge3d.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BezierTest {
    private fun cable() = Editor(Scene()).also { it.addPrimitive("cable") }
    private val Editor.o get() = scene.objects.values.single()
    private fun Editor.mesh() = Modifiers.evaluate(o, scene)

    @Test fun radiusAndHandlesChangeTheTubeAndSurviveSaveLoad() {
        val e = cable(); val base = e.mesh().p.toList()
        e.setKnot(e.o.id, 1, radius = 3.0); val wide = e.mesh().p.toList()
        assertTrue(wide != base)
        e.setKnot(e.o.id, 2, mode = 3); e.setKnot(e.o.id, 2, out = Vec3(0.0, 1.5, 0.0))
        assertTrue(e.mesh().p != wide)
        val loaded = SceneJson.read(SceneJson.write(e.scene)).first
        assertEquals(e.mesh().p, Modifiers.evaluate(loaded.objects.values.single(), loaded).p)
        e.undo(); e.undo(); e.undo(); assertEquals(base, e.mesh().p)
    }

    @Test fun perPointDataFollowsItsPoint() {
        val e = cable(); e.setKnot(e.o.id, 2, radius = 2.0)
        e.deleteVertices(e.o.id, setOf(0))
        assertEquals(2.0, Curve.knot(e.o.modifiers[0].params, 1)[0])
    }

    @Test fun drawnStrokeBecomesAFewPointsAndOneUndoStep() {
        val e = Editor(Scene()); val stroke = List(50) { Vec3(it * 0.02, 0.0, 0.0) }
        val id = e.drawCurve(null, stroke.take(10), 0.01)
        e.drawCurve(id, stroke + Vec3(1.0, 1.0, 0.0), 0.01)
        assertEquals(3, e.o.mesh.p.size); assertTrue(e.mesh().f.isNotEmpty())
        e.undo(); assertTrue(e.scene.objects.isEmpty())
    }
}
