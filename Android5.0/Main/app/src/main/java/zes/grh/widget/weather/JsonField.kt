package zes.grh.widget.weather

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Scalar JSONPath selection. Dot and bracket members, array indices (including
 * negative indices), wildcards and descendant axes. A multi-match query returns
 * the first scalar in traversal order. No scripts or evaluation of expressions.
 */
internal object JsonField {
    fun select(root: Any, path: String): Any? {
        val p = path.trim()
        if (p.isEmpty()) return null
        var i = if (p[0] == '$') 1 else 0
        var nodes = listOf(root)
        var remaining = 20000
        require(p.length <= 512)
        while (i < p.length) {
            val deep = p.startsWith("..", i)
            if (deep) i += 2 else if (p[i] == '.') i++ else require(p[i] == '[' || i == 0)
            require(i < p.length)
            val key: String
            var quoted = false
            if (p[i] == '[') {
                i++
                require(i < p.length)
                val quote = p[i]
                quoted = quote == '\'' || quote == '"'
                if (quoted) {
                    i++
                    val text = StringBuilder()
                    while (i < p.length && p[i] != quote) {
                        if (p[i] == '\\') i++
                        require(i < p.length)
                        text.append(p[i++])
                    }
                    key = text.toString()
                    i++
                } else {
                    val end = p.indexOf(']', i)
                    require(end > i)
                    key = p.substring(i, end).trim()
                    require(key == "*" || key.toIntOrNull() != null)
                    i = end
                }
                require(i < p.length && p[i++] == ']')
            } else {
                val start = i
                while (i < p.length && p[i] != '[' && p[i] != '.') i++
                require(i > start)
                key = p.substring(start, i)
            }
            val next = ArrayList<Any>()
            val wildcard = !quoted && key == "*"
            fun visit(node: Any?, depth: Int) {
                require(depth <= 64 && --remaining >= 0)
                fun child(value: Any?, matches: Boolean) {
                    if (value == null || value === JSONObject.NULL) return
                    if (matches) next.add(value)
                    if (deep) visit(value, depth + 1)
                }
                when (node) {
                    is JSONObject -> if (!deep && !wildcard) child(node.opt(key), true)
                    else for (name in node.keys()) child(node.opt(name), wildcard || name == key)
                    is JSONArray -> {
                        val idx = if (quoted) null else key.toIntOrNull()?.let { if (it < 0) node.length() + it else it }
                        if (wildcard || deep) for (n in 0 until node.length()) child(node.opt(n), wildcard || n == idx)
                        else if (idx != null) child(node.opt(idx), true)
                    }
                }
                require(next.size <= 20000)
            }
            nodes.forEach { visit(it, 0) }
            nodes = next
        }
        return nodes.firstOrNull { it !is JSONObject && it !is JSONArray && it !== JSONObject.NULL }
    }

    fun parse(input: String, place: String, paths: List<String>): Report {
        val root = requireNotNull(JSONTokener(input).nextValue())
        val values = paths.map { select(root, it) }
        val raw = values[1]?.toString()?.trim()?.take(70).orEmpty()
        val code = raw.toIntOrNull()
        val sky = if (code != null) Sky.wmo(code) else Sky.symbol(raw)
        return Report(place, requireNotNull(values[0].numeric()), sky, values[2].numeric(),
            values[3].numeric(), values[4].numeric(), description = if (code == null || sky == Sky.UNKNOWN) raw else "",
            precipProbability = probability(values.getOrNull(5)),
            windSpeed = windKmh(values.getOrNull(6)))
    }
}
