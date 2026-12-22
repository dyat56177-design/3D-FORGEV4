package forge3d.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

class ExportFile(val name: String, val bytes: ByteArray)

object ModelIO {
    private fun worldMesh(sc: Scene, o: SceneObject): Mesh {
        val m = Modifiers.evaluate(o, sc).copy()
        val w = sc.worldMatrix(o); for (i in m.p.indices) m.p[i] = Mat.point(w, m.p[i])
        return m
    }

    // ---------------- OBJ ----------------
    fun exportObj(sc: Scene, base: String, tex: (String) -> ByteArray?): List<ExportFile> {
        val obj = StringBuilder("# Forge3D Studio\nmtllib $base.mtl\n"); val mtl = StringBuilder(); val files = ArrayList<ExportFile>()
        var vo = 1; var to = 1; var no = 1
        val usedMats = LinkedHashSet<String>()
        for (o in sc.objects.values) {
            if (o.kind != "mesh" || !o.visible) continue
            val m = worldMesh(sc, o); if (m.f.isEmpty()) continue; val vn = if (o.smooth) m.vertexNormals() else null
            obj.append("o ${o.name.replace(' ', '_')}\n")
            for (p in m.p) obj.append("v ${p.x} ${p.y} ${p.z}\n")
            val uvStart = to; val nStart = no
            for (f in m.f) for (u in f.uv) { obj.append("vt ${u.u} ${u.v}\n"); to++ }
            if (vn != null) for (n in vn) { obj.append("vn ${n.x} ${n.y} ${n.z}\n"); no++ }
            else for (i in m.f.indices) { val n = m.faceNormal(i); obj.append("vn ${n.x} ${n.y} ${n.z}\n"); no++ }
            var ut = uvStart
            for ((fi, f) in m.f.withIndex()) {
                val mid = o.materials.getOrNull(f.mat)?.takeIf { it.isNotEmpty() }
                if (mid != null) { obj.append("usemtl ${sc.materials[mid]?.name?.replace(' ', '_') ?: mid}\n"); usedMats.add(mid) }
                obj.append("f ")
                for (k in f.v.indices) { val ni = if (vn != null) nStart + f.v[k] else nStart + fi; obj.append("${vo + f.v[k]}/${ut + k}/$ni ") }
                obj.append("\n"); ut += f.v.size
            }
            vo += m.p.size
        }
        for (id in usedMats) {
            val mt = sc.materials[id] ?: continue
            mtl.append("newmtl ${mt.name.replace(' ', '_')}\nKd ${mt.baseColor[0]} ${mt.baseColor[1]} ${mt.baseColor[2]}\nKe ${mt.emission[0] * mt.emissionStrength} ${mt.emission[1] * mt.emissionStrength} ${mt.emission[2] * mt.emissionStrength}\n")
            mtl.append("Ns ${(1 - mt.roughness) * 1000}\nd ${mt.opacity}\nillum 2\n")
            mt.textures["base"]?.let { tid -> sc.textures[tid]?.let { t -> tex(tid)?.let { files.add(ExportFile("textures/${t.file.substringAfterLast('/')}", it)); mtl.append("map_Kd textures/${t.file.substringAfterLast('/')}\n") } } }
            mt.textures["normal"]?.let { tid -> sc.textures[tid]?.let { t -> tex(tid)?.let { files.add(ExportFile("textures/${t.file.substringAfterLast('/')}", it)); mtl.append("map_Bump textures/${t.file.substringAfterLast('/')}\n") } } }
            mtl.append("\n")
        }
        return listOf(ExportFile("$base.obj", obj.toString().toByteArray()), ExportFile("$base.mtl", mtl.toString().toByteArray())) + files.distinctBy { it.name }
    }

    fun importObj(text: String, mtlText: String? = null, fileName: String = "Imported"): Scene {
        val sc = Scene()
        val mats = HashMap<String, Material>()
        mtlText?.let { t ->
            var cur: Material? = null
            for (raw in t.lines()) { val l = raw.trim().split(Regex("\\s+")); if (l.isEmpty()) continue
                when (l[0]) {
                    "newmtl" -> { cur = sc.addMaterial(l.drop(1).joinToString(" ")); mats[l.drop(1).joinToString(" ")] = cur }
                    "Kd" -> if (l.size >= 4) cur?.baseColor = floatArrayOf(l[1].toFloat(), l[2].toFloat(), l[3].toFloat())
                    "d" -> if (l.size >= 2) cur?.opacity = l[1].toFloat()
                    "Ns" -> if (l.size >= 2) cur?.roughness = (1f - l[1].toFloat() / 1000f).coerceIn(0f, 1f)
                } }
        }
        val pos = ArrayList<Vec3>(); val uvs = ArrayList<Vec2>()
        var cur: SceneObject? = null; var map = HashMap<Int, Int>(); var slot = 0
        fun ensure(): SceneObject { if (cur == null) { cur = sc.addObject(fileName, Mesh()); map = HashMap() }; return cur!! }
        for (raw in text.lines()) {
            val l = raw.trim().split(Regex("\\s+")); if (l.isEmpty() || l[0].startsWith("#")) continue
            when (l[0]) {
                "v" -> pos.add(Vec3(l[1].toDouble(), l[2].toDouble(), l[3].toDouble()))
                "vt" -> uvs.add(Vec2(l[1].toDouble(), if (l.size > 2) l[2].toDouble() else 0.0))
                "o", "g" -> { if (cur == null || cur!!.mesh.f.isNotEmpty()) { cur = sc.addObject(l.drop(1).joinToString(" ").ifEmpty { fileName }, Mesh()); map = HashMap() } }
                "usemtl" -> { val o = ensure(); val m = mats[l.drop(1).joinToString(" ")]; if (m != null) { var i = o.materials.indexOf(m.id); if (i < 0) { o.materials.add(m.id); i = o.materials.size - 1 }; slot = i } }
                "f" -> {
                    val o = ensure(); val idx = IntArray(l.size - 1); val uv = Array(l.size - 1) { Vec2(0.0, 0.0) }
                    for (k in 1 until l.size) {
                        val parts = l[k].split("/"); var vi = parts[0].toInt(); if (vi < 0) vi += pos.size + 1
                        idx[k - 1] = map.getOrPut(vi) { o.mesh.p.add(pos[vi - 1]); o.mesh.p.size - 1 }
                        if (parts.size > 1 && parts[1].isNotEmpty()) { var ti = parts[1].toInt(); if (ti < 0) ti += uvs.size + 1; uv[k - 1] = uvs.getOrElse(ti - 1) { Vec2(0.0, 0.0) } }
                    }
                    if (idx.size >= 3) o.mesh.f.add(Face(idx, uv, slot))
                }
            }
        }
        sc.objects.values.removeAll { it.mesh.f.isEmpty() }
        return sc
    }

    // ---------------- glTF / GLB ----------------
    private class Bin { val out = ByteArrayOutputStream()
        fun align() { while (out.size() % 4 != 0) out.write(0) }
        fun add(b: ByteArray): Int { align(); val o = out.size(); out.write(b); return o } }

    fun exportGltf(sc: Scene, tex: (String) -> ByteArray?, binary: Boolean): ExportFile {
        val bin = Bin(); val views = ArrayList<JObj>(); val accs = ArrayList<JObj>(); val meshes = ArrayList<JObj>(); val nodes = ArrayList<MutableMap<String, Any?>>()
        val images = ArrayList<JObj>(); val textures = ArrayList<JObj>(); val materials = ArrayList<JObj>(); val gl = ArrayList<Any?>(); var usesTT = false
        val texIdx = HashMap<String, Int>(); val matIdx = HashMap<String, Int>()
        fun view(bytes: ByteArray, target: Int?): Int { val off = bin.add(bytes); views.add(linkedMapOf("buffer" to 0, "byteOffset" to off, "byteLength" to bytes.size).also { if (target != null) it["target"] = target }); return views.size - 1 }
        fun texture(id: String): Int? = texIdx[id] ?: run {
            val t = sc.textures[id] ?: return null; val b = tex(id) ?: return null
            val mime = if (t.file.lowercase().endsWith("png")) "image/png" else if (t.file.lowercase().endsWith("webp")) "image/webp" else "image/jpeg"
            images.add(mapOf("bufferView" to view(b, null), "mimeType" to mime, "name" to t.name))
            textures.add(mapOf("source" to images.size - 1, "sampler" to 0)); texIdx[id] = textures.size - 1; texIdx[id]
        }
        fun texInfo(id: String): JObj? {
            val i = texture(id) ?: return null; val s = sc.textures[id]!!.settings
            val info = linkedMapOf<String, Any?>("index" to i)
            if (s.offset != Vec2(0.0, 0.0) || s.rotation != 0.0 || s.tiling != Vec2(1.0, 1.0) || s.scale != Vec2(1.0, 1.0)) {
                usesTT = true; info["extensions"] = mapOf("KHR_texture_transform" to mapOf("offset" to listOf(s.offset.u, s.offset.v), "rotation" to Math.toRadians(s.rotation), "scale" to listOf(s.scale.u * s.tiling.u, s.scale.v * s.tiling.v)))
            }
            return info
        }
        fun material(id: String): Int? = matIdx[id] ?: run {
            val m = sc.materials[id] ?: return null
            val pbr = linkedMapOf<String, Any?>("baseColorFactor" to listOf(m.baseColor[0], m.baseColor[1], m.baseColor[2], m.opacity), "metallicFactor" to m.metallic, "roughnessFactor" to m.roughness)
            val mat = linkedMapOf<String, Any?>("name" to m.name, "pbrMetallicRoughness" to pbr)
            m.textures["base"]?.let { texInfo(it)?.let { i -> pbr["baseColorTexture"] = i } }
            m.textures["normal"]?.let { texInfo(it)?.let { i -> mat["normalTexture"] = i } }
            m.textures["ao"]?.let { texInfo(it)?.let { i -> mat["occlusionTexture"] = i } }
            if (m.emissionStrength > 0f) mat["emissiveFactor"] = listOf(m.emission[0] * minOf(1f, m.emissionStrength), m.emission[1] * minOf(1f, m.emissionStrength), m.emission[2] * minOf(1f, m.emissionStrength))
            if (m.opacity < 0.999f) mat["alphaMode"] = "BLEND"
            materials.add(mat); matIdx[id] = materials.size - 1; matIdx[id]
        }
        fun acc(bytes: ByteArray, comp: Int, count: Int, type: String, target: Int, minmax: Pair<List<Double>, List<Double>>? = null): Int {
            val a = linkedMapOf<String, Any?>("bufferView" to view(bytes, target), "componentType" to comp, "count" to count, "type" to type)
            if (minmax != null) { a["min"] = minmax.first; a["max"] = minmax.second }
            accs.add(a); return accs.size - 1
        }
        val nodeIndex = HashMap<String, Int>(); val order = sc.objects.values.toList()
        for (o in order) {
            var meshI: Int? = null
            val m = if (o.kind == "mesh") Modifiers.evaluate(o, sc) else o.mesh
            if (o.kind == "mesh" && m.f.isNotEmpty()) {
                val rd = m.build(o.smooth); val prims = ArrayList<JObj>()
                for (slot in rd.slots) {
                    val first = slot[1]; val cnt = slot[2]
                    val pb = ByteBuffer.allocate(cnt * 9 * 4).order(ByteOrder.LITTLE_ENDIAN); val nb = ByteBuffer.allocate(cnt * 9 * 4).order(ByteOrder.LITTLE_ENDIAN)
                    val ub = ByteBuffer.allocate(cnt * 6 * 4).order(ByteOrder.LITTLE_ENDIAN); val ib = ByteBuffer.allocate(cnt * 3 * 4).order(ByteOrder.LITTLE_ENDIAN)
                    val mn = doubleArrayOf(1e18, 1e18, 1e18); val mx = doubleArrayOf(-1e18, -1e18, -1e18)
                    for (i in 0 until cnt * 9) { val v = rd.pos[first * 9 + i]; pb.putFloat(v); val c = i % 3; mn[c] = minOf(mn[c], v.toDouble()); mx[c] = maxOf(mx[c], v.toDouble()); nb.putFloat(rd.nrm[first * 9 + i]) }
                    for (i in 0 until cnt * 6) ub.putFloat(if (i % 2 == 1) 1f - rd.uv[first * 6 + i] else rd.uv[first * 6 + i])
                    for (i in 0 until cnt * 3) ib.putInt(i)
                    val attrs = linkedMapOf<String, Any?>("POSITION" to acc(pb.array(), 5126, cnt * 3, "VEC3", 34962, mn.toList() to mx.toList()), "NORMAL" to acc(nb.array(), 5126, cnt * 3, "VEC3", 34962), "TEXCOORD_0" to acc(ub.array(), 5126, cnt * 3, "VEC2", 34962))
                    val prim = linkedMapOf<String, Any?>("attributes" to attrs, "indices" to acc(ib.array(), 5125, cnt * 3, "SCALAR", 34963), "mode" to 4)
                    o.materials.getOrNull(slot[0])?.takeIf { it.isNotEmpty() }?.let { id -> material(id)?.let { prim["material"] = it } }
                    prims.add(prim)
                }
                meshes.add(mapOf("name" to o.name, "primitives" to prims)); meshI = meshes.size - 1
            }
            val t = o.transform; val q = Mat.eulerToQuat(t.rotation)
            val node = linkedMapOf<String, Any?>("name" to o.name, "translation" to t.position.toList(), "rotation" to q.toList(), "scale" to t.scale.toList())
            if (meshI != null) node["mesh"] = meshI
            nodes.add(node); nodeIndex[o.id] = nodes.size - 1
        }
        val roots = ArrayList<Int>()
        for (o in order) { val p = o.parent?.let { nodeIndex[it] }; if (p == null) roots.add(nodeIndex[o.id]!!) else {
            @Suppress("UNCHECKED_CAST") val ch = (nodes[p].getOrPut("children") { ArrayList<Int>() }) as MutableList<Int>; ch.add(nodeIndex[o.id]!!) } }
        val ext = if (usesTT) listOf("KHR_texture_transform") else null
        bin.align()
        val root = linkedMapOf<String, Any?>("asset" to mapOf("version" to "2.0", "generator" to "Forge3D Studio"), "scene" to 0, "scenes" to listOf(mapOf("nodes" to roots)), "nodes" to nodes)
        if (meshes.isNotEmpty()) root["meshes"] = meshes
        if (materials.isNotEmpty()) root["materials"] = materials
        if (textures.isNotEmpty()) { root["textures"] = textures; root["images"] = images; root["samplers"] = listOf(mapOf("magFilter" to 9729, "minFilter" to 9987, "wrapS" to 10497, "wrapT" to 10497)) }
        if (accs.isNotEmpty()) { root["accessors"] = accs; root["bufferViews"] = views }
        if (ext != null) root["extensionsUsed"] = ext
        val data = bin.out.toByteArray()
        if (!binary) {
            root["buffers"] = listOf(mapOf("byteLength" to data.size, "uri" to "data:application/octet-stream;base64," + Base64.getEncoder().encodeToString(data)))
            return ExportFile("scene.gltf", Json.stringify(root, true).toByteArray())
        }
        root["buffers"] = listOf(mapOf("byteLength" to data.size))
        var json = Json.stringify(root).toByteArray(); val pad = (4 - json.size % 4) % 4; json += ByteArray(pad) { 0x20 }
        val total = 12 + 8 + json.size + 8 + data.size
        val bb = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0x46546C67).putInt(2).putInt(total).putInt(json.size).putInt(0x4E4F534A).put(json).putInt(data.size).putInt(0x004E4942).put(data)
        return ExportFile("scene.glb", bb.array())
    }

    class ImportedImage(val name: String, val bytes: ByteArray)
    class GltfImport(val scene: Scene, val images: List<ImportedImage>, /** material id -> image index for base color */ val baseColorImage: Map<String, Int>)

    fun importGltf(data: ByteArray): GltfImport {
        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        var jsonText: String; var glb: ByteArray? = null
        if (data.size > 12 && bb.getInt(0) == 0x46546C67) {
            var off = 12; var js = ""
            while (off + 8 <= data.size) {
                val len = bb.getInt(off); val type = bb.getInt(off + 4)
                if (type == 0x4E4F534A) js = String(data, off + 8, len) else if (type == 0x004E4942) glb = data.copyOfRange(off + 8, off + 8 + len)
                off += 8 + len
            }
            jsonText = js
        } else jsonText = String(data)
        val root = Json.parse(jsonText).asObj()
        val buffers = root["buffers"].asList().map { b ->
            val uri = b.asObj()["uri"] as? String
            when { uri == null -> glb ?: ByteArray(0); uri.startsWith("data:") -> Base64.getDecoder().decode(uri.substringAfter("base64,")); else -> throw IllegalArgumentException("External buffers are not supported; import a .glb or an embedded .gltf") }
        }
        val views = root["bufferViews"].asList().map { it.asObj() }; val accs = root["accessors"].asList().map { it.asObj() }
        fun viewBytes(i: Int): ByteBuffer { val v = views[i]; val b = buffers[v["buffer"].asInt()]; return ByteBuffer.wrap(b, v["byteOffset"].asInt(), v["byteLength"].asInt()).slice().order(ByteOrder.LITTLE_ENDIAN) }
        fun readAcc(i: Int): Pair<DoubleArray, Int> {
            val a = accs[i]; val comps = when (a["type"].asStr()) { "SCALAR" -> 1; "VEC2" -> 2; "VEC3" -> 3; "VEC4" -> 4; else -> 1 }
            val count = a["count"].asInt(); val ct = a["componentType"].asInt(); val csz = when (ct) { 5126, 5125 -> 4; 5123, 5122 -> 2; else -> 1 }
            val view = a["bufferView"]?.let { views[it.asInt()] }; val stride = (view?.get("byteStride")).asInt(0).let { if (it == 0) comps * csz else it }
            val bytes = viewBytes(a["bufferView"].asInt()); val base = a["byteOffset"].asInt(); val out = DoubleArray(count * comps)
            for (n in 0 until count) for (c in 0 until comps) { val p = base + n * stride + c * csz
                out[n * comps + c] = when (ct) { 5126 -> bytes.getFloat(p).toDouble(); 5125 -> (bytes.getInt(p).toLong() and 0xffffffffL).toDouble(); 5123 -> (bytes.getShort(p).toInt() and 0xffff).toDouble(); 5122 -> bytes.getShort(p).toDouble(); 5121 -> (bytes.get(p).toInt() and 255).toDouble(); else -> bytes.get(p).toDouble() } }
            return out to comps
        }
        val sc = Scene(); val images = ArrayList<ImportedImage>(); val bcImg = HashMap<String, Int>()
        val imgMap = HashMap<Int, Int>()
        fun imageOf(texI: Int): Int? { val t = root["textures"].asList().getOrNull(texI).asObj(); val si = t["source"]?.asInt() ?: return null
            return imgMap.getOrPut(si) { val im = root["images"].asList()[si].asObj(); val bytes = if (im["bufferView"] != null) { val bv = viewBytes(im["bufferView"].asInt()); ByteArray(bv.remaining()).also { bv.get(it) } }
                else (im["uri"] as? String)?.takeIf { it.startsWith("data:") }?.let { Base64.getDecoder().decode(it.substringAfter("base64,")) } ?: ByteArray(0)
                images.add(ImportedImage(im["name"].asStr("image$si"), bytes)); images.size - 1 } }
        val matIds = root["materials"].asList().map { mj ->
            val o = mj.asObj(); val m = sc.addMaterial(o["name"].asStr("Material")); val pbr = o["pbrMetallicRoughness"].asObj()
            pbr["baseColorFactor"].asList().takeIf { it.size >= 3 }?.let { m.baseColor = floatArrayOf(it[0].asDouble().toFloat(), it[1].asDouble().toFloat(), it[2].asDouble().toFloat()); if (it.size > 3) m.opacity = it[3].asDouble(1.0).toFloat() }
            m.metallic = pbr["metallicFactor"].asDouble(1.0).toFloat(); m.roughness = pbr["roughnessFactor"].asDouble(1.0).toFloat()
            o["emissiveFactor"].asList().takeIf { it.size >= 3 }?.let { m.emission = floatArrayOf(it[0].asDouble().toFloat(), it[1].asDouble().toFloat(), it[2].asDouble().toFloat()); m.emissionStrength = 1f }
            pbr["baseColorTexture"]?.asObj()?.get("index")?.let { ti -> imageOf(ti.asInt())?.let { bcImg[m.id] = it } }
            m.id
        }
        val nodeObjs = HashMap<Int, SceneObject>(); val nodesJ = root["nodes"].asList().map { it.asObj() }
        for ((ni, n) in nodesJ.withIndex()) {
            val o = sc.addObject(n["name"].asStr("Node $ni"), Mesh(), if (n["mesh"] != null) "mesh" else "empty")
            if (n["matrix"] != null) { val mm = n["matrix"].asList().map { it.asDouble() }; if (mm.size == 16) {
                o.transform.position = Vec3(mm[12], mm[13], mm[14]); val sx = Vec3(mm[0], mm[1], mm[2]).length(); val sy = Vec3(mm[4], mm[5], mm[6]).length(); val sz = Vec3(mm[8], mm[9], mm[10]).length()
                o.transform.scale = Vec3(sx, sy, sz)
                val r00 = mm[0] / sx; val r10 = mm[1] / sx; val r20 = mm[2] / sx; val r21 = mm[6] / sy; val r22 = mm[10] / sz
                o.transform.rotation = Vec3(Math.toDegrees(Math.atan2(r21, r22)), Math.toDegrees(Math.asin((-r20).coerceIn(-1.0, 1.0))), Math.toDegrees(Math.atan2(r10, r00))) } }
            n["translation"].asList().takeIf { it.size == 3 }?.let { o.transform.position = Vec3.of(it) }
            n["scale"].asList().takeIf { it.size == 3 }?.let { o.transform.scale = Vec3.of(it) }
            n["rotation"].asList().takeIf { it.size == 4 }?.let { o.transform.rotation = Mat.quatToEuler(doubleArrayOf(it[0].asDouble(), it[1].asDouble(), it[2].asDouble(), it[3].asDouble())) }
            nodeObjs[ni] = o
            n["mesh"]?.let { mi ->
                val mesh = root["meshes"].asList()[mi.asInt()].asObj()
                for ((pi, pj) in mesh["primitives"].asList().withIndex()) {
                    val p = pj.asObj(); if (p["mode"].asInt(4) != 4) continue
                    val at = p["attributes"].asObj(); val (pos, _) = readAcc(at["POSITION"].asInt())
                    val nrm = at["NORMAL"]?.let { readAcc(it.asInt()).first }; val uv = at["TEXCOORD_0"]?.let { readAcc(it.asInt()).first }
                    val idx = p["indices"]?.let { readAcc(it.asInt()).first.map { d -> d.toInt() } } ?: (0 until pos.size / 3).toList()
                    val slot = p["material"]?.asInt()?.let { mid -> val id = matIds[mid]; var i = o.materials.indexOf(id); if (i < 0) { o.materials.add(id); i = o.materials.size - 1 }; i } ?: 0
                    val base = o.mesh.p.size
                    for (i in 0 until pos.size / 3) o.mesh.p.add(Vec3(pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2]))
                    for (t in 0 until idx.size / 3) { val ids = intArrayOf(idx[t * 3] + base, idx[t * 3 + 1] + base, idx[t * 3 + 2] + base)
                        o.mesh.f.add(Face(ids, Array(3) { k -> val vi = idx[t * 3 + k]; if (uv != null) Vec2(uv[vi * 2], 1.0 - uv[vi * 2 + 1]) else Vec2(0.0, 0.0) }, slot)) }
                    if (nrm != null) o.smooth = true
                }
                o.mesh.mergeByDistance(1e-7)
            }
        }
        for ((ni, n) in nodesJ.withIndex()) for (c in n["children"].asList()) nodeObjs[c.asInt()]?.parent = nodeObjs[ni]!!.id
        return GltfImport(sc, images, bcImg)
    }
}
