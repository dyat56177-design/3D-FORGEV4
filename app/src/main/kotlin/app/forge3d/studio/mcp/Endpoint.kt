package app.forge3d.studio.mcp

import app.forge3d.studio.data.AuthMode
import java.net.URI
import java.net.URLEncoder

/** The three ways the token can reach the server. Mirrors the server: header, /t/<token>/mcp, ?token= */
object Endpoint {
    fun build(url: String, token: String, mode: AuthMode, suffix: String = "mcp"): String {
        val u = URI(url.trim().ifBlank { throw IllegalArgumentException("Enter a server URL") })
        val scheme = u.scheme ?: throw IllegalArgumentException("URL must start with http:// or https://")
        val origin = "$scheme://${u.rawAuthority}"
        val path = u.rawPath?.trimEnd('/')?.takeIf { it.isNotEmpty() && !it.startsWith("/t/") }
        return when (mode) {
            AuthMode.HEADER -> origin + (path ?: "/$suffix")
            AuthMode.PATH -> "$origin/t/${URLEncoder.encode(token, "UTF-8")}/$suffix"
            AuthMode.QUERY -> "$origin/$suffix?token=${URLEncoder.encode(token, "UTF-8")}"
        }
    }
}
