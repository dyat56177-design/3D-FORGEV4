package app.forge3d.studio.mcp

import forge3d.core.*

/** Picks the JSON-RPC message with the given id out of a Streamable HTTP response (plain JSON or an SSE stream). */
object Sse {
    fun messageFor(body: String, contentType: String?, id: Int): JObj {
        if (contentType?.contains("text/event-stream") != true) return pick(Json.parse(body), id) ?: throw IllegalStateException("No response for request $id")
        val events = ArrayList<String>(); val cur = StringBuilder()
        for (line in body.lines()) {
            if (line.startsWith("data:")) { if (cur.isNotEmpty()) cur.append('\n'); cur.append(line.removePrefix("data:").trimStart()) }
            else if (line.isBlank() && cur.isNotEmpty()) { events.add(cur.toString()); cur.setLength(0) }
        }
        if (cur.isNotEmpty()) events.add(cur.toString())
        for (e in events) { val m = runCatching { pick(Json.parse(e), id) }.getOrNull(); if (m != null) return m }
        throw IllegalStateException("No response for request $id in event stream")
    }

    private fun pick(v: Any?, id: Int): JObj? {
        if (v is List<*>) return v.firstNotNullOfOrNull { pick(it, id) }
        val o = v.asObj(); return if (o["id"] is Number && o["id"].asInt(-1) == id) o else null
    }
}
