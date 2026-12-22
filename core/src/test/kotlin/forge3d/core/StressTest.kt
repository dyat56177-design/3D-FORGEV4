package forge3d.core

import org.junit.Test
import kotlin.test.assertTrue

class StressTest {
    private val types = listOf("cube", "plane", "circle", "torus", "cable", "pipe", "spring", "spiral", "rounded_rect", "rail", "joint", "stair", "bolt")
    private fun ok(m: Mesh) = m.p.all { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() } && m.f.all { c -> c.v.all { it in m.p.indices } }

    @Test fun everyModifierOnEveryPrimitive() {
        val bad = ArrayList<String>()
        for (t in types) for (mod in Modifiers.TYPES) {
            val e = Editor(Scene()); e.addPrimitive(t); val a = e.scene.objects.values.single()
            e.addPrimitive("cable"); val b = e.scene.objects.values.last()
            val r = runCatching { e.addModifier(a.id, mod, mapOf("operand" to b.id)); Modifiers.evaluate(a, e.scene) }
            if (r.isFailure || !ok(r.getOrThrow())) bad.add("$t+$mod ${r.exceptionOrNull()?.message}")
        }
        assertTrue(bad.isEmpty(), bad.joinToString("; "))
    }

    @Test fun remeshEveryPrimitiveOrRefuseCleanly() {
        for (t in types) {
            val e = Editor(Scene()); e.addPrimitive(t); val o = e.scene.objects.values.single()
            val r = runCatching { e.remesh(o.id, 24) }
            assertTrue(r.isSuccess || r.exceptionOrNull() is ToolError, "$t: ${r.exceptionOrNull()}")
            assertTrue(ok(e.scene.objects.values.single().mesh), t)
        }
    }

    @Test fun degenerateCurveInputDoesNotBreak() {
        val e = Editor(Scene()); val line = listOf(Vec3.ZERO, Vec3(1.0, 0.0, 0.0))
        for (stroke in listOf(line.take(1), List(20) { Vec3.ZERO }, line + Vec3.ZERO, line)) {
            val id = e.drawCurve(null, stroke, 0.01) ?: continue
            val o = e.scene.objects.getValue(id)
            for (h in 0..3) e.setKnot(id, 0, mode = h)
            e.setKnot(id, 0, out = Vec3.ZERO, inn = Vec3.ZERO)
            assertTrue(ok(Modifiers.evaluate(o, e.scene)), "$stroke")
        }
    }
}
