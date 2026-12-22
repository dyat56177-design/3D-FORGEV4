package app.forge3d.studio

import app.forge3d.studio.data.AuthMode
import app.forge3d.studio.mcp.Endpoint
import app.forge3d.studio.mcp.Sse
import forge3d.core.asStr
import org.junit.Test
import kotlin.test.assertEquals

class McpClientTest {
    @Test fun endpointPlacesTheTokenAccordingToTheAuthMode() {
        assertEquals("https://h.example:8787/mcp", Endpoint.build("https://h.example:8787", "tok", AuthMode.HEADER))
        assertEquals("https://h.example/t/tok/mcp", Endpoint.build("https://h.example/mcp", "tok", AuthMode.PATH))
        assertEquals("http://192.168.1.5:8787/mcp?token=a%2Bb", Endpoint.build("http://192.168.1.5:8787/", "a+b", AuthMode.QUERY))
        assertEquals("https://h.example/t/tok/bridge", Endpoint.build("https://h.example", "tok", AuthMode.PATH, "bridge"))
    }

    @Test fun parsesPlainJsonAndEventStreamResponses() {
        assertEquals("ok", Sse.messageFor("""{"jsonrpc":"2.0","id":3,"result":{"v":"ok"}}""", "application/json", 3)["result"].let { (it as Map<*, *>)["v"].asStr() })
        val sse = "event: message\ndata: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\"}\n\nevent: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":7,\"result\":{\"v\":\"sse\"}}\n\n"
        assertEquals("sse", Sse.messageFor(sse, "text/event-stream", 7)["result"].let { (it as Map<*, *>)["v"].asStr() })
    }
}
