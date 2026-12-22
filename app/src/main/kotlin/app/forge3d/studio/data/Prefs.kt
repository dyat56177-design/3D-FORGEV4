package app.forge3d.studio.data

import android.content.Context
import forge3d.core.*

class McpServerConfig(val id: String, var name: String, var url: String, var token: String, var auth: AuthMode)

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("forge3d", Context.MODE_PRIVATE)
    private fun f(k: String, d: Float) = sp.getFloat(k, d)

    var orbitSens: Float get() = f("orbit", 1f); set(v) { sp.edit().putFloat("orbit", v).apply() }
    var panSens: Float get() = f("pan", 1f); set(v) { sp.edit().putFloat("pan", v).apply() }
    var zoomSens: Float get() = f("zoom", 1f); set(v) { sp.edit().putFloat("zoom", v).apply() }
    var renderScale: Float get() = f("rscale", 1f); set(v) { sp.edit().putFloat("rscale", v).apply() }
    var autoQuality: Boolean get() = sp.getBoolean("autoq", true); set(v) { sp.edit().putBoolean("autoq", v).apply() }
    var circleRadius: Float get() = f("circle", 48f); set(v) { sp.edit().putFloat("circle", v).apply() }
    var lastProject: String? get() = sp.getString("last_project", null); set(v) { sp.edit().putString("last_project", v).apply() }

    var bridgeUrl: String get() = sp.getString("bridge_url", "") ?: ""; set(v) { sp.edit().putString("bridge_url", v).apply() }
    var bridgeToken: String get() = sp.getString("bridge_token", "") ?: ""; set(v) { sp.edit().putString("bridge_token", v).apply() }
    var bridgeAuth: AuthMode get() = runCatching { AuthMode.valueOf(sp.getString("bridge_auth", "HEADER")!!) }.getOrDefault(AuthMode.HEADER); set(v) { sp.edit().putString("bridge_auth", v.name).apply() }
    var bridgeAuto: Boolean get() = sp.getBoolean("bridge_auto", false); set(v) { sp.edit().putBoolean("bridge_auto", v).apply() }
    var askBeforeEdit: Boolean get() = sp.getBoolean("ask_edit", false); set(v) { sp.edit().putBoolean("ask_edit", v).apply() }

    /** Tool categories that external AI may use through the bridge. */
    fun allowed(cat: String) = sp.getBoolean("perm_$cat", cat == "read")
    fun setAllowed(cat: String, v: Boolean) { sp.edit().putBoolean("perm_$cat", v).apply() }

    var servers: List<McpServerConfig>
        get() = Json.parse(sp.getString("servers", "[]") ?: "[]").asList().map { it.asObj() }.map {
            McpServerConfig(it["id"].asStr(), it["name"].asStr(), it["url"].asStr(), it["token"].asStr(), runCatching { AuthMode.valueOf(it["auth"].asStr()) }.getOrDefault(AuthMode.HEADER))
        }
        set(v) { sp.edit().putString("servers", Json.stringify(v.map { mapOf("id" to it.id, "name" to it.name, "url" to it.url, "token" to it.token, "auth" to it.auth.name) })).apply() }

    /** Saved custom materials (material library), stored as JSON. */
    var materialLibrary: List<JObj>
        get() = Json.parse(sp.getString("matlib", "[]") ?: "[]").asList().map { it.asObj() }
        set(v) { sp.edit().putString("matlib", Json.stringify(v)).apply() }
}

/** Which tools belong to which permission category. */
object ToolCategories {
    val ALL = listOf("read" to "Read scene", "model" to "Create and edit geometry", "material" to "Materials and textures", "uv" to "UV tools", "project" to "Save and export")
    fun of(tool: String): String = when (tool) {
        "inspect_scene", "list_objects", "inspect_texture", "inspect_project", "select_object" -> "read"
        "create_material", "modify_material", "assign_material", "change_object_color", "import_texture", "assign_texture", "modify_texture_settings" -> "material"
        "unwrap_uv", "transform_uv", "pack_uv_islands" -> "uv"
        "save_project", "export_project" -> "project"
        else -> "model"
    }
}
