package com.aiearbudmemory.websearch

import java.util.Locale

object WebSearchPlanner {
    private val triggerPattern = Regex(
        pattern = "^\\s*(请|帮我)?\\s*(联网搜索|联网查一下|联网查|实时查询|搜索一下|搜一下|查询一下|查一下|查查|搜索|查询|最新的|最新)\\s*[:：，,。\\s]*(.*)$"
    )
    private val inlineTriggerPattern = Regex(
        pattern = "\\s*(请|帮我)?\\s*(联网搜索|联网查一下|联网查|实时查询|搜索一下|搜一下|查询一下|查一下|查查|搜索|查询|最新的|最新)\\s*[:：，,。\\s]*(.*)$"
    )

    private val stopWords = listOf(
        "请",
        "帮我",
        "一下",
        "一个",
        "这个",
        "那个",
        "什么",
        "怎么",
        "如何",
        "为什么",
        "有没有",
        "是否",
        "可以",
        "需要",
        "最新",
        "实时",
        "资料",
        "信息",
        "内容",
        "搜索",
        "查询",
        "联网",
        "查查",
        "帮忙"
    )

    fun plan(text: String): WebSearchPlan? {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return null
        val match = triggerPattern.find(trimmed) ?: inlineTriggerPattern.find(trimmed) ?: return null
        val trigger = match.groupValues.getOrNull(2).orEmpty()
        val extracted = match.groupValues.getOrNull(3)
            ?.trim()
            ?.trim('：', ':', '，', ',', '。', '？', '?', '！', '!')
            ?.ifBlank { null }
        val query = if (trigger.startsWith("最新") && !trigger.endsWith("的")) {
            trimmed
        } else {
            extracted ?: trimmed
        }
        val keywords = extractKeywords(query).ifEmpty { listOf(query.take(24)) }
        return WebSearchPlan(
            originalText = text,
            query = query,
            keywords = keywords
        )
    }

    fun extractKeywords(query: String, limit: Int = 6): List<String> {
        val candidates = linkedSetOf<String>()
        val asciiWords = Regex("[A-Za-z][A-Za-z0-9_+.-]{1,}")
            .findAll(query)
            .map { it.value.lowercase(Locale.US) }
            .filterNot { it in stopWords }
        candidates.addAll(asciiWords)

        Regex("[\\u3400-\\u9fff]{2,}")
            .findAll(query)
            .map { it.value }
            .forEach { phrase ->
                val chunks = splitChinesePhrase(phrase)
                chunks.forEach { chunk ->
                    if (chunk.length in 2..12 && !chunk.isStopWord()) {
                        candidates += chunk
                    }
                    if (chunk.length > 6) {
                        chunk.windowed(size = 4, step = 2, partialWindows = false)
                            .filterNot { it.isStopWord() }
                            .forEach { candidates += it }
                    }
                }
                if (phrase.length in 2..12 && !phrase.isStopWord()) {
                    candidates += phrase
                }
            }

        return candidates
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinct()
            .sortedWith(compareByDescending<String> { it.length }.thenBy { it })
            .take(limit)
    }

    fun supportedPhrases(): List<String> =
        listOf("查一下 X", "搜索一下 X", "联网查 X", "最新的 X")

    private fun splitChinesePhrase(phrase: String): List<String> {
        var marked = phrase
        stopWords.sortedByDescending { it.length }.forEach { word ->
            marked = marked.replace(word, " ")
        }
        return marked
            .split(Regex("\\s+"))
            .map { it.trim() }
            .filter { it.length >= 2 }
    }

    private fun String.isStopWord(): Boolean =
        this in stopWords || stopWords.any { this == it || this.all { char -> char.toString() in stopWords } }
}
