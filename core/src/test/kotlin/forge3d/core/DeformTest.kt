package forge3d.core

import kotlin.test.*

class DeformTest {
    @Test fun controlPointsEditSaveLoadUndo() {
        val ed = Editor(); val o = ed.addPrimitive("cable"); val start = o.mesh.p.toList()
        ed.vertSel.add(1); ed.moveSelection(o, "vertex", Vec3(0.0, 1.0, 0.0), 0.0, "smooth", -1)
        assertNotEquals(start[1], o.mesh.p[1])
        ed.addCurvePoint(o.id); assertEquals(5, o.mesh.p.size)
        val back = SceneJson.read(SceneJson.write(ed.scene)).first.findObject(o.id)!!
        assertEquals(o.mesh.p.size, back.mesh.p.size); assertEquals("curve", back.modifiers[0].type)
        assertTrue(ed.undo()); assertEquals(4, ed.scene.findObject(o.id)!!.mesh.p.size)
    }
    @Test fun pipeIsClosedAndHollow() {
        val path = Curve.cable().p
        val solid = Curve.tube(path, Curve.defaults()); val pipe = Curve.tube(path, Curve.defaults().also { it["wall"] = 0.02 })
        assertTrue(pipe.isClosed()); assertTrue(pipe.signedVolume() > 0 && pipe.signedVolume() < solid.signedVolume())
    }
    @Test fun deformsAreRealAndZeroIsIdentity() {
        val src = Curve.tube(Curve.cable().p, Curve.defaults())
        for (t in Deform.TYPES) {
            val d = Deform.defaults(t)
            assertTrue(Deform.run(t, src, d).p.zip(src.p).all { it.first.dist(it.second) < 1e-9 }, t)
            d[if ("angle" in d) "angle" else "amount"] = if ("angle" in d) 90.0 else 0.5
            val out = Deform.run(t, src, d)
            assertTrue(out.isClosed()); assertTrue(out.p.zip(src.p).any { it.first.dist(it.second) > 0.01 }, t)
        }
    }
}
