package forge3d.core

class TexSettings(
    var scale: Vec2 = Vec2(1.0, 1.0), var rotation: Double = 0.0, var offset: Vec2 = Vec2(0.0, 0.0),
    var tiling: Vec2 = Vec2(1.0, 1.0), var filter: String = "linear"
)

/** Texture asset metadata. Pixel data lives in the project's textures/ folder under [file]. */
class TextureAsset(val id: String, var name: String, val file: String, val width: Int, val height: Int, val settings: TexSettings = TexSettings())

class Material(val id: String, var name: String) {
    var baseColor = floatArrayOf(0.8f, 0.8f, 0.8f)
    var metallic = 0f
    var roughness = 0.5f
    var specular = 0.5f
    var opacity = 1f
    var emission = floatArrayOf(0f, 0f, 0f)
    var emissionStrength = 0f
    /** channel (base, roughness, metallic, normal, ao) -> texture id */
    val textures = LinkedHashMap<String, String>()
    fun copy(newId: String, newName: String): Material {
        val m = Material(newId, newName)
        m.baseColor = baseColor.copyOf(); m.metallic = metallic; m.roughness = roughness; m.specular = specular; m.opacity = opacity
        m.emission = emission.copyOf(); m.emissionStrength = emissionStrength; m.textures.putAll(textures)
        return m
    }
}

class Modifier(val id: String, val type: String, var enabled: Boolean = true, val params: MutableMap<String, Any?> = LinkedHashMap())

class SceneObject(val id: String, var name: String, var kind: String = "mesh") {
    var mesh = Mesh()
    val transform = Transform()
    /** material ids per slot (face.mat indexes into this list) */
    val materials = ArrayList<String>()
    var parent: String? = null
    var collection: String? = null
    var visible = true
    var locked = false
    var smooth = false
    val modifiers = ArrayList<Modifier>()
}

class Light(val id: String, var name: String, var type: String = "point") {
    var color = floatArrayOf(1f, 1f, 1f)
    var intensity = 1.0
    var position = Vec3(2.0, 3.0, 2.0)
    var rotation = Vec3(-45.0, 30.0, 0.0)
    var range = 20.0
    var angle = 45.0
    var visible = true
}

class SceneCollection(val id: String, var name: String, var parent: String? = null, var expanded: Boolean = true, var visible: Boolean = true)

class Environment {
    var background = floatArrayOf(0.07f, 0.075f, 0.09f)
    var ambient = 0.35f
    var ground = true
    var shadows = true
}

class Scene {
    val objects = LinkedHashMap<String, SceneObject>()
    val materials = LinkedHashMap<String, Material>()
    val textures = LinkedHashMap<String, TextureAsset>()
    val lights = LinkedHashMap<String, Light>()
    val collections = LinkedHashMap<String, SceneCollection>()
    val env = Environment()
    var counter = 0

    fun newId(prefix: String): String { counter++; return "${prefix}_$counter" }

    fun uniqueName(base: String, taken: Collection<String>): String {
        if (base !in taken) return base
        var i = 1
        while ("$base.${i.toString().padStart(3, '0')}" in taken) i++
        return "$base.${i.toString().padStart(3, '0')}"
    }

    fun findObject(ref: String): SceneObject? = objects[ref] ?: objects.values.firstOrNull { it.name == ref }
    fun findMaterial(ref: String): Material? = materials[ref] ?: materials.values.firstOrNull { it.name == ref }

    fun addObject(name: String, mesh: Mesh, kind: String = "mesh"): SceneObject {
        val o = SceneObject(newId("obj"), uniqueName(name, objects.values.map { it.name }), kind)
        o.mesh = mesh; objects[o.id] = o; return o
    }

    fun addMaterial(name: String): Material {
        val m = Material(newId("mat"), uniqueName(name, materials.values.map { it.name })); materials[m.id] = m; return m
    }

    fun children(id: String) = objects.values.filter { it.parent == id }

    fun descendants(id: String): List<SceneObject> = children(id).flatMap { listOf(it) + descendants(it.id) }

    /** Column-major world matrix including parents. */
    fun worldMatrix(o: SceneObject): FloatArray {
        var m = o.transform.toMatrix(); var p = o.parent?.let { objects[it] }; var guard = 0
        while (p != null && guard++ < 64) { m = Mat.mul(p.transform.toMatrix(), m); p = p.parent?.let { objects[it] } }
        return m
    }

    fun deleteObject(id: String) {
        val victims = listOf(id) + descendants(id).map { it.id }
        for (v in victims) objects.remove(v)
    }

    fun wouldCycle(child: String, newParent: String?): Boolean {
        var p = newParent; var guard = 0
        while (p != null && guard++ < 64) { if (p == child) return true; p = objects[p]?.parent }
        return false
    }

    fun deleteCollection(id: String) {
        val parent = collections[id]?.parent
        collections.remove(id)
        collections.values.filter { it.parent == id }.forEach { it.parent = parent }
        objects.values.filter { it.collection == id }.forEach { it.collection = parent }
    }

    companion object {
        fun default(): Scene {
            val s = Scene()
            val l = Light(s.newId("light"), "Key Light", "directional"); l.intensity = 2.5; l.rotation = Vec3(-50.0, 35.0, 0.0); s.lights[l.id] = l
            val f = Light(s.newId("light"), "Fill Light", "point"); f.intensity = 0.6; f.position = Vec3(-3.0, 2.0, -2.0); f.color = floatArrayOf(0.6f, 0.7f, 1f); s.lights[f.id] = f
            return s
        }
    }
}
