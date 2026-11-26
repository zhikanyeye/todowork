package com.yangshizi.todo.data.sync

/** org.json is deliberately lenient; destructive restore must accept complete, strict JSON only. */
internal object BackupJsonSyntax {
    fun isCompleteJson(text: String): Boolean = runCatching {
        Parser(text).parse()
        true
    }.getOrDefault(false)

    private class Parser(private val text: String) {
        private var pos = 0

        fun parse() {
            value(0)
            whitespace()
            require(pos == text.length) { "Trailing JSON content" }
        }

        private fun value(depth: Int) {
            require(depth <= 64) { "JSON nesting limit exceeded" }
            whitespace()
            when (peek()) {
                '{' -> {
                    pos++
                    whitespace()
                    val keys = mutableSetOf<String>()
                    if (consume('}')) return
                    do {
                        whitespace()
                        require(keys.add(string())) { "Duplicate JSON key" }
                        whitespace()
                        require(consume(':'))
                        value(depth + 1)
                        whitespace()
                        if (consume('}')) return
                        require(consume(','))
                    } while (true)
                }
                '[' -> {
                    pos++
                    whitespace()
                    if (consume(']')) return
                    do {
                        value(depth + 1)
                        whitespace()
                        if (consume(']')) return
                        require(consume(','))
                    } while (true)
                }
                '"' -> string()
                't' -> literal("true")
                'f' -> literal("false")
                'n' -> literal("null")
                else -> number()
            }
        }

        private fun string(): String {
            require(consume('"'))
            val result = StringBuilder()
            while (true) {
                val char = peek() ?: error("Unterminated JSON string")
                pos++
                when {
                    char == '"' -> return result.toString()
                    char == '\\' -> {
                        val escaped = peek() ?: error("Unterminated escape")
                        pos++
                        result.append(when (escaped) {
                            '"', '\\', '/' -> escaped
                            'b' -> '\b'
                            'f' -> '\u000c'
                            'n' -> '\n'
                            'r' -> '\r'
                            't' -> '\t'
                            'u' -> {
                                require(pos + 4 <= text.length)
                                val hex = text.substring(pos, pos + 4)
                                require(hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' })
                                pos += 4
                                hex.toInt(16).toChar()
                            }
                            else -> error("Invalid JSON escape")
                        })
                    }
                    char < ' ' -> error("Unescaped control character")
                    else -> result.append(char)
                }
            }
        }

        private fun number() {
            consume('-')
            if (!consume('0')) {
                require(peek() in '1'..'9')
                while (peek() in '0'..'9') pos++
            }
            if (consume('.')) digits()
            if (consume('e') || consume('E')) {
                if (!consume('+')) consume('-')
                digits()
            }
        }

        private fun digits() {
            require(peek() in '0'..'9')
            while (peek() in '0'..'9') pos++
        }

        private fun literal(value: String) {
            require(text.startsWith(value, pos))
            pos += value.length
        }

        private fun whitespace() {
            while (peek() == ' ' || peek() == '\t' || peek() == '\r' || peek() == '\n') pos++
        }

        private fun consume(char: Char): Boolean {
            if (peek() != char) return false
            pos++
            return true
        }

        private fun peek(): Char? = text.getOrNull(pos)
    }
}
