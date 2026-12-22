package forge3d.core

typealias JObj = Map<String, Any?>

/** Minimal dependency-free JSON parser/serializer (objects -> Map, arrays -> List, numbers -> Double). */
object Json {
    fun parse(s: String): Any? {
        val p = Parser(s)
        p.ws()
        val v = p.value()
        p.ws()
        require(p.i == s.length) { "Trailing data in JSON at ${p.i}" }
        return v
    }

    fun stringify(v: Any?, pretty: Boolean = false): String {
        val sb = StringBuilder()
        write(sb, v, if (pretty) 0 else -1)
        return sb.toString()
    }

    private fun write(sb: StringBuilder, v: Any?, ind: Int) {
        when (v) {
            null -> sb.append("null")
            is String -> quote(sb, v)
            is Boolean -> sb.append(v)
            is Int, is Long -> sb.append(v.toString())
            is Number -> {
                val d = v.toDouble()
                if (d.isNaN() || d.isInfinite()) sb.append("0")
                else if (d == Math.floor(d) && Math.abs(d) < 1e15) sb.append(d.toLong()) else sb.append(d.toString())
            }
            is FloatArray -> write(sb, v.toList(), ind)
            is DoubleArray -> write(sb, v.toList(), ind)
            is IntArray -> write(sb, v.toList(), ind)
            is Map<*, *> -> {
                if (v.isEmpty()) { sb.append("{}"); return }
                sb.append('{')
                var first = true
                for ((k, x) in v) {
                    if (!first) sb.append(',')
                    first = false
                    nl(sb, ind + 1)
                    quote(sb, k.toString()); sb.append(if (ind >= 0) ": " else ":")
                    write(sb, x, if (ind >= 0) ind + 1 else -1)
                }
                nl(sb, ind); sb.append('}')
            }
            is Iterable<*> -> {
                val l = v.toList()
                if (l.isEmpty()) { sb.append("[]"); return }
                sb.append('[')
                var first = true
                for (x in l) {
                    if (!first) sb.append(',')
                    first = false
                    nl(sb, ind + 1)
                    write(sb, x, if (ind >= 0) ind + 1 else -1)
                }
                nl(sb, ind); sb.append(']')
            }
            else -> quote(sb, v.toString())
        }
    }

    private fun nl(sb: StringBuilder, ind: Int) {
        if (ind < 0) return
        sb.append('\n'); repeat(ind) { sb.append("  ") }
    }

    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) when (c) {
            '"' -> sb.append("\\\""); '\\' -> sb.append("\\\\"); '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r"); '\t' -> sb.append("\\t")
            else -> if (c < ' ') sb.append(String.format(java.util.Locale.ROOT, "\\u%04x", c.code)) else sb.append(c)
        }
        sb.append('"')
    }

    private class Parser(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            ws()
            require(i < s.length) { "Unexpected end of JSON" }
            val c = s[i]
            return when {
                c == '{' -> obj()
                c == '[' -> arr()
                c == '"' -> str()
                s.startsWith("true", i) -> { i += 4; true }
                s.startsWith("false", i) -> { i += 5; false }
                s.startsWith("null", i) -> { i += 4; null }
                c == '-' || c.isDigit() -> num()
                else -> throw IllegalArgumentException("Bad JSON at $i")
            }
        }
        fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++; ws()
            if (s[i] == '}') { i++; return m }
            while (true) {
                ws(); val k = str(); ws()
                require(s[i] == ':') { "Expected ':' at $i" }; i++
                m[k] = value(); ws()
                if (s[i] == ',') { i++; continue }
                require(s[i] == '}') { "Expected '}' at $i" }; i++; return m
            }
        }
        fun arr(): List<Any?> {
            val l = ArrayList<Any?>()
            i++; ws()
            if (s[i] == ']') { i++; return l }
            while (true) {
                l.add(value()); ws()
                if (s[i] == ',') { i++; continue }
                require(s[i] == ']') { "Expected ']' at $i" }; i++; return l
            }
        }
        fun str(): String {
            require(s[i] == '"') { "Expected string at $i" }
            i++
            val sb = StringBuilder()
            while (true) {
                require(i < s.length) { "Unterminated string" }
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        when (val e = s[i++]) {
                            'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000c')
                            'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> sb.append(e)
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }
        fun num(): Double {
            val st = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            return s.substring(st, i).toDouble()
        }
    }
}

fun Any?.asObj(): JObj = (this as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()
fun Any?.asList(): List<Any?> = (this as? List<*>) ?: emptyList()
fun Any?.asDouble(def: Double = 0.0): Double = (this as? Number)?.toDouble() ?: def
fun Any?.asInt(def: Int = 0): Int = (this as? Number)?.toInt() ?: def
fun Any?.asStr(def: String = ""): String = this as? String ?: def
fun Any?.asBool(def: Boolean = false): Boolean = this as? Boolean ?: def
