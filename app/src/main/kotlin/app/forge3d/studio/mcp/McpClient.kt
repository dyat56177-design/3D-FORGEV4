package app.forge3d.studio.mcp

import app.forge3d.studio.data.AuthMode
import app.forge3d.studio.data.McpServerConfig
import forge3d.core.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.util.concurrent.TimeUnit

class McpTool(val name: String, val description: String, val schema: JObj)

/** Minimal MCP client over Streamable HTTP (initialize, tools/list, tools/call). Blocking: call from a background thread. */
class McpClient(private val cfg: McpServerConfig) {
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build()
    private var session: String? = null
    private var nextId = 1
    var serverName: String = ""; private set

    private fun rpc(method: String, params: JObj?, notify: Boolean = false): JObj {
        val id = if (notify) null else nextId++
        val body = linkedMapOf<String, Any?>("jsonrpc" to "2.0", "method" to method); if (id != null) body["id"] = id; if (params != null) body["params"] = params
        val rb = Request.Builder().url(Endpoint.build(cfg.url, cfg.token, cfg.auth))
            .header("Accept", "application/json, text/event-stream").header("MCP-Protocol-Version", "2025-03-26")
            .post(Json.stringify(body).toRequestBody("application/json".toMediaType()))
        if (cfg.auth == AuthMode.HEADER) rb.header("Authorization", "Bearer ${cfg.token}")
        session?.let { rb.header("Mcp-Session-Id", it) }
        http.newCall(rb.build()).execute().use { r ->
            r.header("Mcp-Session-Id")?.let { session = it }
            val text = r.body?.string() ?: ""
            if (r.code == 401) throw IllegalStateException("Unauthorized (401). Check the token and the token placement.")
            if (r.code == 429) throw IllegalStateException("Rate limited (429). Wait a moment.")
            if (!r.isSuccessful && notify.not()) throw IllegalStateException("HTTP ${r.code}: ${text.take(200)}")
            if (notify) return emptyMap()
            val msg = Sse.messageFor(text, r.header("Content-Type"), id!!)
            msg["error"]?.let { throw IllegalStateException(it.asObj()["message"].asStr("MCP error")) }
            return msg["result"].asObj()
        }
    }

    fun connect() {
        session = null
        val res = rpc("initialize", mapOf("protocolVersion" to "2025-03-26", "capabilities" to emptyMap<String, Any>(), "clientInfo" to mapOf("name" to "Forge3D Studio", "version" to "1.0.0")))
        serverName = res["serverInfo"].asObj()["name"].asStr("MCP server")
        rpc("notifications/initialized", null, notify = true)
    }

    fun listTools(): List<McpTool> = rpc("tools/list", emptyMap()).get("tools").asList().map { it.asObj() }.map { McpTool(it["name"].asStr(), it["description"].asStr(), it["inputSchema"].asObj()) }

    /** Returns the text content of the tool result and whether it was an error. */
    fun callTool(name: String, args: JObj): Pair<String, Boolean> {
        val res = rpc("tools/call", mapOf("name" to name, "arguments" to args))
        return res["content"].asList().joinToString("\n") { it.asObj()["text"].asStr() } to res["isError"].asBool(false)
    }
}
