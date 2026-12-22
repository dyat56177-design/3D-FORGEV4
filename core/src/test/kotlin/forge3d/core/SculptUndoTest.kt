package forge3d.core

import kotlin.test.*

class SculptUndoTest {
    @Test fun undoAndRedoRestoreSculpt() {
        val ed = Editor(); val o = ed.addPrimitive("icosphere"); val before = o.mesh.p.toList()
        ed.checkpoint("Sculpt"); SculptStroke(o.mesh, "draw", 0.4, 1.0).move(before[0])
        val after = o.mesh.p.toList(); assertNotEquals(before, after)
        assertTrue(ed.undo()); assertEquals(before, ed.scene.findObject(o.id)!!.mesh.p.toList())
        assertTrue(ed.redo()); assertEquals(after.size, ed.scene.findObject(o.id)!!.mesh.p.size)
    }
}
