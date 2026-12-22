package app.forge3d.studio.mcp

import app.forge3d.studio.data.AuthMode
import forge3d.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.*
import java.util.concurrent.TimeUnit

/**
 * Outbound WebSocket to the Forge3D MCP server. External AI calls arrive here as {id, tool, args};
 * [handler] executes them on the real editor and the result goes back as {id, result}.
 */
class BridgeClient(private val scope: CoroutineScope, private val handler: suspend (String, JObj) -> JObj) {
    private val http = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(25, TimeUnit.SECONDS).build()
    private val _status = MutableStateFlow("Disconnected")
    val status: StateFlow<String> = _status
    private var socket: WebSocket? = null
    private var wanted = false
    private var retry = 0
    private var job: Job? = null
    private var params: Triple<String, String, AuthMode>? = null

    fun connect(url: String, token: String, mode: AuthMode) {
        wanted = true; retry = 0; params = Triple(url, token, mode); open()
    }

    fun disconnect() { wanted = false; job?.cancel(); socket?.close(1000, "bye"); socket = null; _status.value = "Disconnected" }

    private fun open() {
        val (url, token, mode) = params ?: return
        val ep = try { Endpoint.build(url, token, mode, "bridge").replaceFirst("http", "ws") } catch (e: Exception) { _status.value = "Invalid URL: ${e.message}"; wanted = false; return }
        _status.value = "Connecting…"
        val rb = Request.Builder().url(ep); if (mode == AuthMode.HEADER) rb.header("Authorization", "Bearer $token")
        socket = http.newWebSocket(rb.build(), object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                retry = 0; _status.value = "Connected"
                ws.send(Json.stringify(mapOf("type" to "hello", "app" to "Forge3D Studio", "version" to "1.0.0")))
            }
            override fun onMessage(ws: WebSocket, text: String) {
                val m = runCatching { Json.parse(text).asObj() }.getOrNull() ?: return
                val tool = m["tool"] as? String ?: return; val id = m["id"] as? String ?: return
                scope.launch(Dispatchers.Default) {
                    val result = try { handler(tool, m["args"].asObj()) } catch (e: Exception) { mapOf("ok" to false, "error" to (e.message ?: "failed")) }
                    ws.send(Json.stringify(mapOf("id" to id, "result" to result)))
                }
            }
            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                _status.value = if (response?.code == 401) "Rejected: wrong token" else "Connection lost: ${t.message ?: "error"}"
                if (response?.code == 401) wanted = false else scheduleRetry()
            }
            override fun onClosed(ws: WebSocket, code: Int, reason: String) { if (code == 4000) { _status.value = "Replaced by another device"; wanted = false } else { _status.value = "Disconnected"; scheduleRetry() } }
        })
    }

    private fun scheduleRetry() {
        if (!wanted) return
        job?.cancel(); job = scope.launch { retry++; val wait = minOf(30_000L, 1000L * (1 shl minOf(retry, 5))); _status.value = "Reconnecting in ${wait / 1000}s…"; delay(wait); if (wanted) open() }
    }
}
