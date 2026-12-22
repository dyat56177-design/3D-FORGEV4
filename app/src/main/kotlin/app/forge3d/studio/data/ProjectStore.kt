package app.forge3d.studio.data

import android.content.Context
import forge3d.core.*
import java.io.File
import java.util.UUID

class ProjectMeta(val id: String, val name: String, val modified: Long)

/** Project folder: filesDir/projects/<id>/{project.json, meta.json, autosave.json, textures/}. See docs/PROJECT_FORMAT.md */
class ProjectStore(ctx: Context) {
    private val root = File(ctx.filesDir, "projects").apply { mkdirs() }
    fun dir(id: String) = File(root, id)
    private fun atomicWrite(f: File, text: String) {
        f.parentFile?.mkdirs(); val tmp = File(f.path + ".tmp"); tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    fun list(): List<ProjectMeta> = (root.listFiles() ?: emptyArray()).filter { File(it, "meta.json").exists() }.mapNotNull { d ->
        runCatching { val m = Json.parse(File(d, "meta.json").readText()).asObj(); ProjectMeta(d.name, m["name"].asStr(d.name), File(d, "project.json").lastModified().takeIf { it > 0 } ?: d.lastModified()) }.getOrNull()
    }.sortedByDescending { it.modified }

    fun create(name: String): String { val id = UUID.randomUUID().toString().take(8); dir(id).mkdirs(); writeMeta(id, name); return id }
    private fun writeMeta(id: String, name: String) = atomicWrite(File(dir(id), "meta.json"), Json.stringify(mapOf("name" to name)))

    fun save(id: String, name: String, ed: Editor) {
        val json = SceneJson.write(ed.scene, ed.selected)
        writeMeta(id, name); atomicWrite(File(dir(id), "project.json"), json); File(dir(id), "autosave.json").delete()
    }
    fun autosave(id: String, json: String) { if (!File(dir(id), "meta.json").exists()) return; atomicWrite(File(dir(id), "autosave.json"), json) }
    fun hasRecovery(id: String): Boolean { val a = File(dir(id), "autosave.json"); val p = File(dir(id), "project.json"); return a.exists() && (!p.exists() || a.lastModified() > p.lastModified()) }
    fun load(id: String, recovery: Boolean = false): Pair<Scene, String?> {
        val f = if (recovery) File(dir(id), "autosave.json") else File(dir(id), "project.json")
        return if (f.exists()) SceneJson.read(f.readText()) else Scene.default() to null
    }
    fun name(id: String) = runCatching { Json.parse(File(dir(id), "meta.json").readText()).asObj()["name"].asStr("Untitled") }.getOrDefault("Untitled")
    fun rename(id: String, name: String) = writeMeta(id, name)
    fun duplicate(id: String): String { val n = UUID.randomUUID().toString().take(8); dir(id).copyRecursively(dir(n), true); writeMeta(n, name(id) + " copy"); File(dir(n), "autosave.json").delete(); return n }
    fun delete(id: String) { dir(id).deleteRecursively() }
    fun textureFile(id: String, file: String) = File(dir(id), "textures/$file")
}
