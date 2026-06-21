package com.aiearbudmemory.rag

object FtsQueryBuilder {
    fun build(raw: String, maxTokens: Int = 16): String {
        val tokens = SearchText.tokens(raw).take(maxTokens)
        if (tokens.isEmpty()) return ""
        return tokens.joinToString(separator = " OR ") { "$it*" }
    }
}

object SearchText {
    fun document(vararg parts: String): String {
        val joined = parts.joinToString(separator = "\n")
        val tokens = tokens(joined).joinToString(separator = " ")
        return "$joined\n$tokens"
    }

    fun tokens(raw: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()

        fun flushWord() {
            if (current.isNotEmpty()) {
                tokens += current.toString()
                current.clear()
            }
        }

        raw.lowercase().forEach { char ->
            when {
                isCjk(char) -> {
                    flushWord()
                    tokens += char.toString()
                }

                char.isLetterOrDigit() -> current.append(char)
                else -> flushWord()
            }
        }
        flushWord()
        return tokens.distinct()
    }

    private fun isCjk(char: Char): Boolean =
        char in '\u4e00'..'\u9fff' ||
            char in '\u3400'..'\u4dbf' ||
            char in '\uf900'..'\ufaff'
}

