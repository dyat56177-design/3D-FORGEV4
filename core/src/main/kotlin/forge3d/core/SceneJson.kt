package forge3d.core

/** Project (de)serialization. Format is documented in docs/PROJECT_FORMAT.md. */
object SceneJson {
    const val VERSION = 1

    private fun v3(v: Vec3) = listOf(v.x, v.y, v.z)
    private fun f3(a: FloatArray) = a.map { it.toDouble() }

    fun write(s: Scene, selected: String? = null): String = Json.stringify(toMap(s, selected))

    fun toMap(s: Scene, selected: String?): JObj = linkedMapOf(
        "format" to "forge3d-project", "version" to VERSION, "counter" to s.counter, "selected" to selected,
        "environment" to mapOf("background" to f3(s.env.background), "ambient" to s.env.ambient.toDouble(), "ground" to s.env.ground, "shadows" to s.env.shadows),
        "collections" to s.collections.values.map { mapOf("id" to it.id, "name" to it.name, "parent" to it.parent, "expanded" to it.expanded, "visible" to it.visible) },
        "materials" to s.materials.values.map { m ->
            mapOf("id" to m.id, "name" to m.name, "baseColor" to f3(m.baseColor), "metallic" to m.metallic.toDouble(), "roughness" to m.roughness.toDouble(),
                "specular" to m.specular.toDouble(), "opacity" to m.opacity.toDouble(), "emission" to f3(m.emission), "emissionStrength" to m.emissionStrength.toDouble(),
                "textures" to m.textures)
        },
        "textures" to s.textures.values.map { t ->
            mapOf("id" to t.id, "name" to t.name, "file" to t.file, "width" to t.width, "height" to t.height,
                "scale" to listOf(t.settings.scale.u, t.settings.scale.v), "rotation" to t.settings.rotation,
                "offset" to listOf(t.settings.offset.u, t.settings.offset.v), "tiling" to listOf(t.settings.tiling.u, t.settings.tiling.v), "filter" to t.settings.filter)
        },
        "lights" to s.lights.values.map { l ->
            mapOf("id" to l.id, "name" to l.name, "type" to l.type, "color" to f3(l.color), "intensity" to l.intensity, "position" to v3(l.position),
                "rotation" to v3(l.rotation), "range" to l.range, "angle" to l.angle, "visible" to l.visible)
        },
        "objects" to s.objects.values.map { o ->
            mapOf("id" to o.id, "name" to o.name, "kind" to o.kind, "parent" to o.parent, "collection" to o.collection, "visible" to o.visible, "locked" to o.locked,
                "smooth" to o.smooth, "position" to v3(o.transform.position), "rotation" to v3(o.transform.rotation), "scale" to v3(o.transform.scale),
                "materials" to o.materials,
                "modifiers" to o.modifiers.map { m -> mapOf("id" to m.id, "type" to m.type, "enabled" to m.enabled, "params" to m.params) },
                "vertices" to o.mesh.p.flatMap { listOf(it.x, it.y, it.z) },
                "faces" to o.mesh.f.map { fc -> val d = linkedMapOf<String, Any?>("v" to fc.v.toList(), "uv" to fc.uv.flatMap { listOf(it.u, it.v) }, "m" to fc.mat); fc.pin?.let { p -> d["p"] = p.map { if (it) 1 else 0 } }; d })
        }
    )

    fun read(text: String): Pair<Scene, String?> {
        val root = Json.parse(text).asObj()
        require(root["format"] == "forge3d-project") { "Not a Forge3D project file" }
        val s = Scene(); s.counter = root["counter"].asInt()
        val env = root["environment"].asObj()
        env["background"].asList().takeIf { it.size >= 3 }?.let { s.env.background = floatArrayOf(it[0].asDouble().toFloat(), it[1].asDouble().toFloat(), it[2].asDouble().toFloat()) }
        s.env.ambient = env["ambient"].asDouble(0.35).toFloat(); s.env.ground = env["ground"].asBool(true); s.env.shadows = env["shadows"].asBool(true)
        fun f3(l: List<Any?>, d: FloatArray) = if (l.size >= 3) floatArrayOf(l[0].asDouble().toFloat(), l[1].asDouble().toFloat(), l[2].asDouble().toFloat()) else d
        for (c in root["collections"].asList()) { val o = c.asObj(); s.collections[o["id"].asStr()] = SceneCollection(o["id"].asStr(), o["name"].asStr(), o["parent"] as? String, o["expanded"].asBool(true), o["visible"].asBool(true)) }
        for (mj in root["materials"].asList()) {
            val o = mj.asObj(); val m = Material(o["id"].asStr(), o["name"].asStr())
            m.baseColor = f3(o["baseColor"].asList(), m.baseColor); m.metallic = o["metallic"].asDouble().toFloat(); m.roughness = o["roughness"].asDouble(0.5).toFloat()
            m.specular = o["specular"].asDouble(0.5).toFloat(); m.opacity = o["opacity"].asDouble(1.0).toFloat(); m.emission = f3(o["emission"].asList(), m.emission)
            m.emissionStrength = o["emissionStrength"].asDouble().toFloat()
            for ((k, v) in o["textures"].asObj()) m.textures[k] = v.asStr()
            s.materials[m.id] = m
        }
        for (tj in root["textures"].asList()) {
            val o = tj.asObj(); val st = TexSettings(
                Vec2(o["scale"].asList().getOrNull(0).asDouble(1.0), o["scale"].asList().getOrNull(1).asDouble(1.0)), o["rotation"].asDouble(),
                Vec2(o["offset"].asList().getOrNull(0).asDouble(), o["offset"].asList().getOrNull(1).asDouble()),
                Vec2(o["tiling"].asList().getOrNull(0).asDouble(1.0), o["tiling"].asList().getOrNull(1).asDouble(1.0)), o["filter"].asStr("linear"))
            s.textures[o["id"].asStr()] = TextureAsset(o["id"].asStr(), o["name"].asStr(), o["file"].asStr(), o["width"].asInt(), o["height"].asInt(), st)
        }
        for (lj in root["lights"].asList()) {
            val o = lj.asObj(); val l = Light(o["id"].asStr(), o["name"].asStr(), o["type"].asStr("point"))
            l.color = f3(o["color"].asList(), l.color); l.intensity = o["intensity"].asDouble(1.0); l.position = Vec3.of(o["position"].asList(), l.position)
            l.rotation = Vec3.of(o["rotation"].asList(), l.rotation); l.range = o["range"].asDouble(20.0); l.angle = o["angle"].asDouble(45.0); l.visible = o["visible"].asBool(true)
            s.lights[l.id] = l
        }
        for (oj in root["objects"].asList()) {
            val o = oj.asObj(); val ob = SceneObject(o["id"].asStr(), o["name"].asStr(), o["kind"].asStr("mesh"))
            ob.parent = o["parent"] as? String; ob.collection = o["collection"] as? String; ob.visible = o["visible"].asBool(true); ob.locked = o["locked"].asBool(); ob.smooth = o["smooth"].asBool()
            ob.transform.position = Vec3.of(o["position"].asList()); ob.transform.rotation = Vec3.of(o["rotation"].asList()); ob.transform.scale = Vec3.of(o["scale"].asList(), Vec3.ONE)
            o["materials"].asList().forEach { ob.materials.add(it.asStr()) }
            for (mj in o["modifiers"].asList()) { val m = mj.asObj(); ob.modifiers.add(Modifier(m["id"].asStr(), m["type"].asStr(), m["enabled"].asBool(true), LinkedHashMap(m["params"].asObj()))) }
            val vs = o["vertices"].asList(); for (i in 0 until vs.size / 3) ob.mesh.p.add(Vec3(vs[i * 3].asDouble(), vs[i * 3 + 1].asDouble(), vs[i * 3 + 2].asDouble()))
            for (fj in o["faces"].asList()) {
                val f = fj.asObj(); val idx = f["v"].asList().map { it.asInt() }.toIntArray(); val uvl = f["uv"].asList()
                ob.mesh.f.add(Face(idx, Array(idx.size) { Vec2(uvl.getOrNull(it * 2).asDouble(), uvl.getOrNull(it * 2 + 1).asDouble()) }, f["m"].asInt()).also { face -> f["p"]?.asList()?.takeIf { it.size == idx.size }?.let { l -> face.pin = BooleanArray(idx.size) { l[it].asInt() == 1 } } })
            }
            s.objects[ob.id] = ob
        }
        return s to (root["selected"] as? String)
    }
}
