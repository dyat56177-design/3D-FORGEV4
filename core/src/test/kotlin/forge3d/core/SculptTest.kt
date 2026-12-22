package forge3d.core

import kotlin.test.*

class SculptTest {
    private fun ball() = Primitives.create("icosphere", mapOf("subdivisions" to 3.0, "radius" to 1.0))
    private val top = Vec3(0.0, 1.0, 0.0)
    @Test fun everyBrushEditsGeometry() {
        for (b in SculptStroke.BRUSHES - "mask") {
            val m = ball(); m.p[0] = m.p[0] * 1.2; val c = m.p[0]; val before = m.p.toList()
            SculptStroke(m, b, 0.6, 1.0).apply { move(c); move(c + Vec3(0.2, 0.1, 0.0)) }
            assertNotEquals(before, m.p.toList(), b); assertTrue(m.isClosed())
        }
    }
    @Test fun maskProtects() {
        val m = ball(); val mask = HashMap<Int, Double>(); val before = m.p.toList()
        SculptStroke(m, "mask", 3.0, 1.0, hardness = 0.99, mask = mask).move(Vec3.ZERO)
        SculptStroke(m, "draw", 0.5, 1.0, mask = mask).move(top)
        assertTrue(m.p.zip(before).all { it.first.dist(it.second) < 1e-3 })
    }
    @Test fun symmetryMirrors() {
        val m = ball(); val before = m.p.toList()
        SculptStroke(m, "draw", 0.4, 1.0, symmetry = setOf(1)).move(top)
        val moved = m.p.indices.filter { m.p[it] != before[it] }
        assertTrue(moved.any { before[it].y > 0.5 } && moved.any { before[it].y < -0.5 })
    }
}
