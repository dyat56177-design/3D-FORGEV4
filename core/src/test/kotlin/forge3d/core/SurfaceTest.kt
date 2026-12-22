package forge3d.core

import kotlin.test.*

class SurfaceTest {
    private fun solid(m: Mesh) { assertTrue(m.isClosed()); assertTrue(m.signedVolume() > 0) }
    @Test fun generators() { for (t in listOf("stair", "screw", "bolt")) solid(Primitives.create(t, emptyMap())) }
    @Test fun loftAndCustomProfileThroughModifiers() {
        val ed = Editor(); val a = ed.addPrimitive("cable"); val b = ed.addPrimitive("cable", position = Vec3(0.0, 0.0, 1.0))
        val square = ed.addPrimitive("cable")
        square.mesh.p.clear(); square.mesh.p.addAll(listOf(Vec3(0.0, 0.0, 0.0), Vec3(0.0, 0.0, 1.0), Vec3(1.0, 0.0, 1.0), Vec3(1.0, 0.0, 0.0)))
        ed.setModifierParam(a.id, a.modifiers[0].id, "operand", square.id)
        solid(Modifiers.evaluate(a, ed.scene))
        val loft = ed.addModifier(b.id, "loft"); ed.setModifierParam(b.id, loft.id, "operand", a.id)
        val s = Modifiers.evaluate(b, ed.scene)
        assertTrue(s.f.size > 100); assertEquals(1.0, kotlin.math.abs(s.bounds()!!.first.z), 0.6)
    }
}
