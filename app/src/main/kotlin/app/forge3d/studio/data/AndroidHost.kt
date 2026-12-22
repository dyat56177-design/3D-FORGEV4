package app.forge3d.studio.data

import android.content.Context
import android.graphics.BitmapFactory
import forge3d.core.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** Implements the platform services needed by the editor core on Android. All methods are blocking: call from a background thread. */
class AndroidHost(private val ctx: Context, private val store: ProjectStore, private val scene: () -> Scene, private val projectId: () -> String) : Host {
    private val http = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
    val exportDir: File get() = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "exports").apply { mkdirs() }

    override fun saveProject(editor: Editor, name: String?): JObj {
        if (!name.isNullOrBlank()) editor.projectName = name.trim()
        store.save(projectId(), editor.projectName, editor); editor.dirty = false
        return mapOf("saved" to true, "id" to projectId(), "name" to editor.projectName)
    }

    override fun projectInfo(editor: Editor): JObj = mapOf(
        "id" to projectId(), "name" to editor.projectName, "unsaved_changes" to editor.dirty, "path" to store.dir(projectId()).absolutePath,
        "objects" to editor.scene.objects.size, "materials" to editor.scene.materials.size, "textures" to editor.scene.textures.size, "undo_steps" to editor.history().size)

    override fun export(editor: Editor, format: String, name: String?): JObj {
        val base = (name ?: editor.projectName).replace(Regex("[^A-Za-z0-9_-]+"), "_").ifBlank { "scene" }
        val out = File(exportDir, base).apply { deleteRecursively(); mkdirs() }
        val tex = { id: String -> textureBytes(id) }
        val files = when (format) {
            "glb" -> listOf(ModelIO.exportGltf(editor.scene, tex, true))
            "gltf" -> listOf(ModelIO.exportGltf(editor.scene, tex, false))
            "obj" -> ModelIO.exportObj(editor.scene, base, tex)
            else -> throw ToolError("format must be glb, gltf or obj")
        }
        val written = files.map { f -> val t = File(out, f.name); t.parentFile?.mkdirs(); t.writeBytes(f.bytes); t.absolutePath }
        return mapOf("format" to format, "folder" to out.absolutePath, "files" to written)
    }

    private fun sniff(b: ByteArray): String? = when {
        b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() -> "png"
        b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "jpg"
        b.size > 12 && String(b, 0, 4) == "RIFF" && String(b, 8, 4) == "WEBP" -> "webp"
        else -> null
    }

    override fun importTexture(editor: Editor, name: String, bytes: ByteArray?, url: String?): TextureAsset {
        val data = bytes ?: run {
            val u = url ?: throw ToolError("No texture data")
            if (!u.startsWith("https://") && !u.startsWith("http://")) throw ToolError("Only http(s) URLs are supported")
            http.newCall(Request.Builder().url(u).build()).execute().use { r ->
                if (!r.isSuccessful) throw ToolError("Download failed: HTTP ${r.code}")
                val body = r.body ?: throw ToolError("Empty download")
                if (body.contentLength() > 20_000_000) throw ToolError("Texture larger than 20 MB")
                body.bytes().also { if (it.size > 20_000_000) throw ToolError("Texture larger than 20 MB") }
            }
        }
        val ext = sniff(data) ?: throw ToolError("Unsupported image. Use PNG, JPG/JPEG or WebP.")
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) throw ToolError("The image could not be decoded")
        val sc = editor.scene; val id = sc.newId("tex")
        val file = "$id.$ext"; File(store.dir(projectId()), "textures").mkdirs(); store.textureFile(projectId(), file).writeBytes(data)
        val t = TextureAsset(id, name.ifBlank { "texture" }, file, o.outWidth, o.outHeight); sc.textures[id] = t; editor.touch()
        return t
    }

    override fun textureBytes(id: String): ByteArray? {
        val t = scene().textures[id] ?: return null
        val f = store.textureFile(projectId(), t.file)
        return if (f.exists()) f.readBytes() else null
    }
}
