package dev.decklite.core.runtime.steam

/**
 * A small reader for Valve's key-values format (VDF), which Wine puts in
 * `loginusers.vdf` and in every `appmanifest_*.acf`.
 *
 * The format is `"key" "value"` pairs and `{ }` blocks. Comments start with `//`. The reader
 * keeps nested blocks as maps and returns the values as strings; it is not a writer.
 */
object Vdf {

    fun parse(text: String): Map<String, Any> = Reader(text).parseAll()

    fun map(value: Any?): Map<String, Any> = when (value) {
        is Map<*, *> -> @Suppress("UNCHECKED_CAST") (value as Map<String, Any>)
        else -> emptyMap()
    }

    fun string(map: Map<String, Any>, key: String): String? =
        (map[key] as? String)?.takeIf { it.isNotBlank() }

    fun long(map: Map<String, Any>, key: String): Long? =
        string(map, key)?.toLongOrNull()

    private class Reader(private val text: String) {
        private var index = 0

        fun parseAll(): Map<String, Any> {
            val root = LinkedHashMap<String, Any>()
            parseInto(root)
            return root
        }

        private fun parseInto(target: MutableMap<String, Any>) {
            while (true) {
                skipSpace()
                if (index >= text.length) return
                when (val token = nextToken()) {
                    null -> return
                    "}" -> return
                    "{" -> continue
                    else -> {
                        skipSpace()
                        if (index < text.length && text[index] == '{') {
                            index++
                            val child = LinkedHashMap<String, Any>()
                            parseInto(child)
                            target[token] = child
                        } else {
                            val value = nextToken() ?: return
                            target[token] = value
                        }
                    }
                }
            }
        }

        private fun skipSpace() {
            while (index < text.length) {
                val c = text[index]
                when {
                    c.isWhitespace() -> index++
                    c == '/' && index + 1 < text.length && text[index + 1] == '/' -> {
                        while (index < text.length && text[index] != '\n') index++
                    }
                    else -> return
                }
            }
        }

        private fun nextToken(): String? {
            skipSpace()
            if (index >= text.length) return null
            val c = text[index]
            if (c == '{' || c == '}') {
                index++
                return c.toString()
            }
            if (c == '"') {
                index++
                val out = StringBuilder()
                while (index < text.length) {
                    val ch = text[index]
                    if (ch == '\\' && index + 1 < text.length) {
                        val escaped = text[index + 1]
                        out.append(
                            when (escaped) {
                                'n' -> '\n'
                                't' -> '\t'
                                '\\' -> '\\'
                                '"' -> '"'
                                else -> escaped
                            },
                        )
                        index += 2
                        continue
                    }
                    if (ch == '"') {
                        index++
                        return out.toString()
                    }
                    out.append(ch)
                    index++
                }
                return out.toString()
            }
            val start = index
            while (index < text.length && !text[index].isWhitespace() &&
                text[index] != '{' && text[index] != '}' && text[index] != '"'
            ) {
                index++
            }
            return text.substring(start, index).ifBlank { null }
        }
    }
}
