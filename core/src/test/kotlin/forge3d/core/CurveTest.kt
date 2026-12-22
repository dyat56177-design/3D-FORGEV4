package forge3d.core

import kotlin.test.*

class CurveTest {
    @Test fun tubesAreClosedSolidsAndEditable() {
        val ed = Editor()
        for (type in listOf("cable", "spring")) {
            val o = ed.addPrimitive(type)
            val control = o.mesh.p.toList()
            val thin = Modifiers.evaluate(o, ed.scene)
            assertTrue(thin.isClosed()); assertTrue(thin.signedVolume() > 0)
            ed.setModifierParam(o.id, o.modifiers[0].id, "radius", 0.1)
            assertTrue(Modifiers.evaluate(o, ed.scene).signedVolume() > thin.signedVolume() * 2)
            assertEquals(control, o.mesh.p.toList())
        }
    }
    @Test fun closedLoopAndBadInput() {
        val square = listOf(Vec3(0.0, 0.0, 0.0), Vec3(1.0, 0.0, 0.0), Vec3(1.0, 1.0, 0.4), Vec3(0.0, 1.0, 0.0))
        val loop = Curve.tube(square, Curve.defaults().also { it["closed"] = true })
        assertTrue(loop.isClosed()); assertTrue(loop.signedVolume() > 0)
        assertTrue(Curve.tube(listOf(Vec3.ZERO, Vec3.ZERO), Curve.defaults()).f.isEmpty())
    }
}
