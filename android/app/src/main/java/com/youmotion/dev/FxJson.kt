package com.youmotion.dev

/**
 * Parser JSON minimal (objek/array/string/angka/bool/null) untuk pack efek.
 * Menghindari org.json Android yang tidak bisa dipakai di unit test JVM,
 * dan tidak menambah dependensi baru.
 */
internal object FxJson {
    fun parse(text: String): Any? {
        val p = Parser(text)
        p.ws()
        val v = p.value()
        p.ws()
        return v
    }

    private class Parser(private val s: String) {
        private var i = 0
        fun ws() { while (i < s.length && s[i] <= ' ') i++ }
        private fun peek(): Char = if (i < s.length) s[i] else '\u0000'

        fun value(): Any? {
            ws()
            return when (peek()) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> num()
            }
        }

        private fun expect(word: String) {
            require(s.startsWith(word, i)) { "JSON tidak valid di $i" }
            i += word.length
        }

        private fun obj(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            i++ // {
            ws()
            if (peek() == '}') { i++; return out }
            while (true) {
                ws()
                val key = str()
                ws()
                require(peek() == ':') { "JSON: ':' diharapkan di $i" }
                i++
                out[key] = value()
                ws()
                when (peek()) {
                    ',' -> i++
                    '}' -> { i++; return out }
                    else -> throw IllegalArgumentException("JSON tidak valid di $i")
                }
            }
        }

        private fun arr(): List<Any?> {
            val out = ArrayList<Any?>()
            i++ // [
            ws()
            if (peek() == ']') { i++; return out }
            while (true) {
                out += value()
                ws()
                when (peek()) {
                    ',' -> i++
                    ']' -> { i++; return out }
                    else -> throw IllegalArgumentException("JSON tidak valid di $i")
                }
            }
        }

        private fun str(): String {
            require(peek() == '"') { "JSON: string diharapkan di $i" }
            i++
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= s.length) break
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = s.substring(i, minOf(i + 4, s.length))
                                sb.append(hex.toIntOrNull(16)?.toChar() ?: '?')
                                i += hex.length
                            }
                            else -> sb.append(e)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("JSON: string tidak tertutup")
        }

        private fun num(): Double {
            val start = i
            while (i < s.length && s[i] in "-+0123456789.eE") i++
            return s.substring(start, i).toDoubleOrNull()
                ?: throw IllegalArgumentException("JSON: angka tidak valid di $start")
        }
    }
}
