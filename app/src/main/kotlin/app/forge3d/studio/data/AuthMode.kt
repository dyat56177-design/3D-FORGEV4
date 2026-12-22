package app.forge3d.studio.data

enum class AuthMode(val label: String) { HEADER("Authorization header"), PATH("Token in URL path"), QUERY("Token in URL query") }
