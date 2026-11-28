package com.formatunlock.app.unlock

/**
 * 极简 JSON 解析器（仅 NCM 元数据所需）：对象/数组/字符串/数字/布尔/null。
 * 数字统一为 Long（整数字面量）或 Double。
 */
object MiniJson {
    fun parse(text: String): Any? = Parser(text).run {
        val v = parseValue()
        skipWs()
        require(pos >= text.length) { "trailing garbage at $pos" }
        v
    }

    private class Parser(val s: String) {
        var pos = 0

        fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        fun parseValue(): Any? {
            skipWs()
            require(pos < s.length) { "unexpected end" }
            return when (s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLit("true", true)
                'f' -> parseLit("false", false)
                'n' -> parseLit("null", null)
                else -> parseNumber()
            }
        }

        fun parseObject(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            pos++ // {
            skipWs()
            if (pos < s.length && s[pos] == '}') { pos++; return out }
            while (true) {
                skipWs()
                val k = parseString()
                skipWs()
                require(pos < s.length && s[pos] == ':') { "expected ':' at $pos" }
                pos++
                out[k] = parseValue()
                skipWs()
                require(pos < s.length) { "unterminated object" }
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return out }
                    else -> throw IllegalArgumentException("expected ',' or '}' at $pos")
                }
            }
        }

        fun parseArray(): List<Any?> {
            val out = ArrayList<Any?>()
            pos++ // [
            skipWs()
            if (pos < s.length && s[pos] == ']') { pos++; return out }
            while (true) {
                out.add(parseValue())
                skipWs()
                require(pos < s.length) { "unterminated array" }
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return out }
                    else -> throw IllegalArgumentException("expected ',' or ']' at $pos")
                }
            }
        }

        fun parseString(): String {
            require(pos < s.length && s[pos] == '"') { "expected string at $pos" }
            pos++
            val sb = StringBuilder()
            while (true) {
                require(pos < s.length) { "unterminated string" }
                when (val c = s[pos++]) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(pos < s.length) { "bad escape" }
                        when (val e = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(pos + 4 <= s.length) { "bad \\u escape" }
                                sb.append(s.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("bad escape \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        fun parseNumber(): Any {
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] in "-+.eE")) pos++
            val lit = s.substring(start, pos)
            require(lit.isNotEmpty()) { "bad number" }
            return if (lit.any { it in ".eE" }) lit.toDouble()
            else lit.toLongOrNull() ?: lit.toDouble()
        }

        fun parseLit(lit: String, value: Any?): Any? {
            require(s.regionMatches(pos, lit, 0, lit.length)) { "bad literal at $pos" }
            pos += lit.length
            return value
        }
    }
}
