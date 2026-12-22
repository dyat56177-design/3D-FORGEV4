package forge3d.core

/** Executes MCP tool calls against the real [Editor]. Every tool mutates/reads actual scene state. */
class ToolDispatcher(val ed: Editor) {
    companion object {
        val NAMES = listOf(
            "inspect_scene", "list_objects", "select_object", "create_collection", "rename_object", "delete_object",
            "create_primitive", "transform_object", "duplicate_object", "extrude_mesh", "inset_mesh", "bevel_mesh", "loop_cut_mesh", "bisect_mesh", "symmetrize_mesh", "cleanup_mesh", "subdivide_mesh", "mirror_mesh", "boolean_mesh", "join_objects",
            "add_modifier", "apply_modifier",
            "create_material", "modify_material", "assign_material", "change_object_color",
            "import_texture", "assign_texture", "inspect_texture", "modify_texture_settings",
            "unwrap_uv", "transform_uv", "pack_uv_islands",
            "save_project", "inspect_project", "export_project", "undo", "redo"
        ) + AdvancedTools.NAMES
    }

    private val advanced = AdvancedTools(this)

    fun call(name: String, args: JObj): JObj = try {
        val r = if (name in AdvancedTools.NAMES) advanced.call(name, args) else run(name, args)
        val out = LinkedHashMap<String, Any?>(); out["ok"] = true; out.putAll(r); out
    } catch (e: ToolError) {
        mapOf("ok" to false, "error" to (e.message ?: "Tool error"))
    } catch (e: IllegalArgumentException) {
        mapOf("ok" to false, "error" to (e.message ?: "Invalid arguments"))
    } catch (e: Exception) {
        mapOf("ok" to false, "error" to "Internal error: ${e.javaClass.simpleName}: ${e.message}")
    }

    // ---- argument helpers ----
    private fun num(a: JObj, k: String, def: Double, lo: Double = -1e6, hi: Double = 1e6): Double {
        val v = a[k] ?: return def
        if (v !is Number) throw ToolError("'$k' must be a number")
        val d = v.toDouble(); if (d.isNaN() || d < lo || d > hi) throw ToolError("'$k' must be between $lo and $hi")
        return d
    }
    private fun vec(a: JObj, k: String): Vec3? {
        val v = a[k] ?: return null
        val l = v as? List<*> ?: throw ToolError("'$k' must be [x,y,z]")
        if (l.size != 3 || l.any { it !is Number || it.toDouble().isNaN() }) throw ToolError("'$k' must be [x,y,z] numbers")
        return Vec3.of(l)
    }
    private fun str(a: JObj, k: String): String = (a[k] as? String)?.takeIf { it.isNotBlank() } ?: throw ToolError("'$k' is required")
    private fun axis(a: JObj): Int = when ((a["axis"] as? String ?: "x").lowercase()) { "x" -> 0; "y" -> 1; "z" -> 2; else -> throw ToolError("axis must be x, y or z") }
    private fun oid(a: JObj, k: String = "object_id"): String = a[k] as? String ?: ed.selected ?: throw ToolError("'$k' is required (no object selected)")

    private fun summary(o: SceneObject): JObj = linkedMapOf(
        "id" to o.id, "name" to o.name, "kind" to o.kind, "visible" to o.visible, "locked" to o.locked, "parent" to o.parent, "collection" to o.collection,
        "position" to o.transform.position.toList(), "rotation" to o.transform.rotation.toList(), "scale" to o.transform.scale.toList(),
        "vertices" to o.mesh.p.size, "faces" to o.mesh.f.size, "materials" to o.materials, "modifiers" to o.modifiers.map { mapOf("id" to it.id, "type" to it.type, "enabled" to it.enabled, "params" to it.params) },
        "bounds" to o.mesh.bounds()?.let { listOf(it.first.toList(), it.second.toList()) }
    )
    private fun matSummary(m: Material): JObj = linkedMapOf("id" to m.id, "name" to m.name, "base_color" to Colors.hex(m.baseColor), "metallic" to m.metallic.toDouble(),
        "roughness" to m.roughness.toDouble(), "opacity" to m.opacity.toDouble(), "emission_color" to Colors.hex(m.emission), "emission_strength" to m.emissionStrength.toDouble(), "textures" to m.textures)
    private fun texSummary(t: TextureAsset): JObj = linkedMapOf("id" to t.id, "name" to t.name, "width" to t.width, "height" to t.height,
        "scale" to listOf(t.settings.scale.u, t.settings.scale.v), "rotation" to t.settings.rotation, "offset" to listOf(t.settings.offset.u, t.settings.offset.v),
        "tiling" to listOf(t.settings.tiling.u, t.settings.tiling.v), "filter" to t.settings.filter)

    private fun run(name: String, a: JObj): JObj {
        val s = ed.scene
        when (name) {
            "inspect_scene" -> return linkedMapOf("project" to ed.projectName, "selected" to ed.selected, "selected_faces" to ed.faceSel.toList(),
                "objects" to s.objects.values.map { summary(it) }, "materials" to s.materials.values.map { matSummary(it) }, "textures" to s.textures.values.map { texSummary(it) },
                "collections" to s.collections.values.map { mapOf("id" to it.id, "name" to it.name, "parent" to it.parent) },
                "lights" to s.lights.values.map { mapOf("id" to it.id, "name" to it.name, "type" to it.type, "intensity" to it.intensity) },
                "can_undo" to ed.canUndo(), "can_redo" to ed.canRedo())
            "list_objects" -> return mapOf("objects" to s.objects.values.map { mapOf("id" to it.id, "name" to it.name, "kind" to it.kind, "parent" to it.parent) })
            "select_object" -> {
                val id = a["object_id"] as? String
                if (id == null) { ed.select(null); return mapOf("selected" to null) }
                val o = ed.obj(id); val faces = if (a.containsKey("faces")) ed.resolveFaces(o, a["faces"]) else null
                ed.select(o.id, faces); return mapOf("selected" to o.id, "selected_faces" to ed.faceSel.toList())
            }
            "create_collection" -> { val c = ed.createCollection(str(a, "name"), a["parent_id"] as? String); return mapOf("id" to c.id, "name" to c.name) }
            "rename_object" -> { ed.rename(oid(a), str(a, "name")); return mapOf("name" to ed.obj(oid(a)).name) }
            "delete_object" -> { ed.deleteObject(oid(a)); return mapOf("remaining" to ed.scene.objects.size) }
            "create_primitive" -> {
                val o = ed.addPrimitive(str(a, "type"), a, a["name"] as? String, vec(a, "position"))
                return mapOf("object" to summary(o))
            }
            "transform_object" -> {
                ed.setTransform(oid(a), vec(a, "position"), vec(a, "rotation"), vec(a, "scale"), a["relative"].asBool(false))
                return mapOf("object" to summary(ed.obj(oid(a))))
            }
            "duplicate_object" -> return mapOf("object" to summary(ed.duplicate(oid(a), vec(a, "offset") ?: Vec3(0.5, 0.0, 0.5))))
            "extrude_mesh" -> {
                val o = ed.obj(oid(a)); ed.extrude(o.id, ed.resolveFaces(o, a["faces"]), num(a, "distance", 0.5, -100.0, 100.0)); return mapOf("object" to summary(o))
            }
            "inset_mesh" -> {
                val o = ed.obj(oid(a)); ed.inset(o.id, ed.resolveFaces(o, a["faces"]), num(a, "thickness", 0.1, 0.0, 100.0), num(a, "depth", 0.0, -100.0, 100.0)); return mapOf("object" to summary(o))
            }
            "bevel_mesh" -> {
                val o = ed.obj(oid(a)); val sel = a["edges"] ?: "sharp"
                val edges: Set<Long> = when (sel) {
                    is String -> when (sel) {
                        "sharp" -> MeshEdit.sharpEdges(o.mesh, num(a, "angle", 30.0, 0.0, 180.0)); "all" -> o.mesh.edges().map { MeshEdit.key(it[0], it[1]) }.toSet(); "selected" -> ed.edgeSel.toSet()
                        else -> throw ToolError("edges must be 'sharp', 'all', 'selected' or a list of [vertexA, vertexB] pairs")
                    }
                    is List<*> -> sel.map { p -> val l = p as? List<*>; if (l == null || l.size != 2) throw ToolError("Each edge must be [vertexA, vertexB]"); MeshEdit.key(l[0].asInt(-1), l[1].asInt(-1)) }.toSet()
                    else -> throw ToolError("Invalid edges value")
                }
                for (e in edges) if (MeshEdit.ea(e) < 0 || MeshEdit.eb(e) >= o.mesh.p.size) throw ToolError("Vertex index out of range (mesh has ${o.mesh.p.size} vertices).")
                if (edges.isEmpty()) throw ToolError("No edges matched. Lower 'angle' or pass explicit edges.")
                ed.bevel(o.id, edges, num(a, "width", 0.05, 1e-4, 100.0), num(a, "segments", 1.0, 1.0, 16.0).toInt(), num(a, "smooth", 0.0, 0.0, 1.0)); return mapOf("object" to summary(o))
            }
            "loop_cut_mesh" -> {
                val o = ed.obj(oid(a)); val e = (a["edge"] as? List<*>)?.takeIf { it.size == 2 } ?: throw ToolError("'edge' must be [vertexA, vertexB]")
                val va = e[0].asInt(-1); val vb = e[1].asInt(-1); if (va < 0 || vb < 0 || va >= o.mesh.p.size || vb >= o.mesh.p.size) throw ToolError("Vertex index out of range.")
                ed.loopCut(o.id, MeshEdit.key(va, vb), num(a, "cuts", 1.0, 1.0, 32.0).toInt(), num(a, "slide", 0.0, -1.0, 1.0)); return mapOf("object" to summary(o))
            }
            "bisect_mesh" -> {
                val o = ed.obj(oid(a)); val clear = a["clear"].asStr("none"); if (clear !in listOf("none", "inner", "outer")) throw ToolError("clear must be none, inner or outer")
                val n = ed.bisect(o.id, vec(a, "point") ?: Vec3.ZERO, vec(a, "normal") ?: throw ToolError("'normal' is required"), clear == "inner", clear == "outer"); return mapOf("faces_split" to n, "object" to summary(o))
            }
            "symmetrize_mesh" -> { val o = ed.symmetrize(oid(a), axis(a), a["direction"].asStr("positive") != "negative"); return mapOf("object" to summary(o)) }
            "cleanup_mesh" -> return mapOf("report" to ed.cleanup(oid(a), num(a, "merge_distance", 1e-5, 0.0, 1.0), a["fix_normals"].asBool(true)), "object" to summary(ed.obj(oid(a))))
            "subdivide_mesh" -> { val o = ed.subdivide(oid(a), num(a, "levels", 1.0, 1.0, 4.0).toInt(), a["smooth"].asBool(true)); return mapOf("object" to summary(o)) }
            "mirror_mesh" -> { val o = ed.mirror(oid(a), axis(a), a["merge"].asBool(true)); return mapOf("object" to summary(o)) }
            "boolean_mesh" -> {
                val o = ed.boolean(oid(a), str(a, "operand_id"), a["operation"].asStr("difference"), a["delete_operand"].asBool(true)); return mapOf("object" to summary(o))
            }
            "join_objects" -> {
                val ids = (a["object_ids"] as? List<*>)?.map { it.asStr() } ?: throw ToolError("'object_ids' must be an array")
                return mapOf("object" to summary(ed.join(ids)))
            }
            "add_modifier" -> { val m = ed.addModifier(oid(a), str(a, "type"), a["params"].asObj()); return mapOf("modifier" to mapOf("id" to m.id, "type" to m.type, "params" to m.params)) }
            "apply_modifier" -> { ed.applyModifier(oid(a), str(a, "modifier_id")); return mapOf("object" to summary(ed.obj(oid(a)))) }
            "create_material" -> {
                val m = ed.createMaterial(a["name"].asStr("Material"), a["base_color"]?.let { Colors.parse(it) })
                applyMat(m, a)
                (a["assign_to"] as? String)?.let { ed.assignMaterial(it, m.id) }
                return mapOf("material" to matSummary(m))
            }
            "modify_material" -> { val m = ed.material(str(a, "material_id")); ed.checkpoint("Modify material"); applyMat(m, a); a["name"]?.let { m.name = it.asStr(m.name) }; return mapOf("material" to matSummary(m)) }
            "assign_material" -> {
                val o = ed.obj(oid(a)); val faces = if (a.containsKey("faces")) ed.resolveFaces(o, a["faces"]) else null
                ed.assignMaterial(o.id, str(a, "material_id"), faces); return mapOf("object" to summary(o))
            }
            "change_object_color" -> { val m = ed.setObjectColor(oid(a), Colors.parse(a["color"])); return mapOf("material" to matSummary(m)) }
            "import_texture" -> {
                val b64 = a["data_base64"] as? String; val url = a["url"] as? String
                if (b64 == null && url == null) throw ToolError("Provide 'data_base64' or 'url'")
                val bytes = b64?.let { try { java.util.Base64.getDecoder().decode(it.substringAfter("base64,")) } catch (e: IllegalArgumentException) { throw ToolError("'data_base64' is not valid base64") } }
                if (bytes != null && bytes.size > 20_000_000) throw ToolError("Texture larger than 20 MB")
                ed.checkpoint("Import texture")
                return mapOf("texture" to texSummary(ed.host.importTexture(ed, a["name"].asStr("texture"), bytes, url)))
            }
            "assign_texture" -> { ed.assignTexture(str(a, "material_id"), str(a, "channel"), a["texture_id"] as? String); return mapOf("material" to matSummary(ed.material(str(a, "material_id")))) }
            "inspect_texture" -> return mapOf("texture" to texSummary(ed.texture(str(a, "texture_id"))))
            "modify_texture_settings" -> {
                val t = ed.texture(str(a, "texture_id")); ed.checkpoint("Texture settings")
                a["scale"]?.let { t.settings.scale = pair(it, "scale") }; a["offset"]?.let { t.settings.offset = pair(it, "offset") }; a["tiling"]?.let { t.settings.tiling = pair(it, "tiling") }
                if (a.containsKey("rotation")) t.settings.rotation = num(a, "rotation", 0.0, -3600.0, 3600.0)
                (a["filter"] as? String)?.let { if (it !in listOf("nearest", "linear", "trilinear")) throw ToolError("filter must be nearest, linear or trilinear"); t.settings.filter = it }
                return mapOf("texture" to texSummary(t))
            }
            "unwrap_uv" -> { val o = ed.unwrap(oid(a), num(a, "margin", 0.01, 0.0, 0.2)); return mapOf("object" to summary(o), "islands" to Uv.islands(o.mesh).size) }
            "transform_uv" -> {
                val o = ed.obj(oid(a)); val sc = a["scale"]
                val scale = if (sc is Number) Vec2(sc.toDouble(), sc.toDouble()) else if (sc != null) pair(sc, "scale") else Vec2(1.0, 1.0)
                ed.transformUv(o.id, ed.resolveFaces(o, a["faces"]), a["offset"]?.let { pair(it, "offset") } ?: Vec2(0.0, 0.0), num(a, "rotation", 0.0, -3600.0, 3600.0), scale)
                return mapOf("object" to summary(o))
            }
            "pack_uv_islands" -> { val o = ed.packUv(oid(a), num(a, "margin", 0.01, 0.0, 0.2)); return mapOf("islands" to Uv.islands(o.mesh).size) }
            "save_project" -> return ed.host.saveProject(ed, a["name"] as? String)
            "inspect_project" -> return ed.host.projectInfo(ed)
            "export_project" -> return ed.host.export(ed, str(a, "format").lowercase(), a["name"] as? String)
            "undo" -> return mapOf("undone" to ed.undo())
            "redo" -> return mapOf("redone" to ed.redo())
            else -> throw ToolError("Unknown tool '$name'")
        }
    }

    private fun pair(v: Any?, k: String): Vec2 {
        val l = v as? List<*>; if (l == null || l.size != 2 || l.any { it !is Number }) throw ToolError("'$k' must be [u,v]")
        return Vec2(l[0].asDouble(), l[1].asDouble())
    }

    private fun applyMat(m: Material, a: JObj) {
        a["base_color"]?.let { m.baseColor = Colors.parse(it) }
        if (a.containsKey("metallic")) m.metallic = num(a, "metallic", 0.0, 0.0, 1.0).toFloat()
        if (a.containsKey("roughness")) m.roughness = num(a, "roughness", 0.5, 0.0, 1.0).toFloat()
        if (a.containsKey("specular")) m.specular = num(a, "specular", 0.5, 0.0, 1.0).toFloat()
        if (a.containsKey("opacity")) m.opacity = num(a, "opacity", 1.0, 0.0, 1.0).toFloat()
        a["emission_color"]?.let { m.emission = Colors.parse(it) }
        if (a.containsKey("emission_strength")) m.emissionStrength = num(a, "emission_strength", 0.0, 0.0, 100.0).toFloat()
    }
}
