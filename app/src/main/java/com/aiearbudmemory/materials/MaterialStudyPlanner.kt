package com.aiearbudmemory.materials

data class MaterialStudyPlan(
    val title: String,
    val markdown: String,
    val openQuestions: List<String>
)

object MaterialStudyPlanner {
    fun buildPlan(
        title: String,
        summary: String,
        content: String,
        keywords: String,
        topics: String
    ): MaterialStudyPlan {
        val cleanTitle = title.trim().ifBlank { "Imported material" }
        val signals = listSignals(topics, keywords, cleanTitle)
        val takeaways = extractTakeaways(content, summary)
        val questions = buildQuestions(signals, takeaways)
        val markdown = buildString {
            appendLine("# 资料摘要：$cleanTitle")
            appendLine()
            appendLine("## 摘要")
            appendLine(summary.trim().ifBlank { takeaways.firstOrNull().orEmpty().ifBlank { "这份资料已导入当前领域，可继续整理和追问。" } })
            appendLine()
            appendLine("## 关键要点")
            takeaways.take(6).ifEmpty { listOf("资料已进入当前领域资料库，等待进一步学习整理。") }
                .forEach { appendLine("- $it") }
            appendLine()
            appendLine("## 关键词与主题")
            signals.take(12).ifEmpty { listOf(cleanTitle) }
                .forEach { appendLine("- $it") }
            appendLine()
            appendLine("## 开放问题")
            questions.forEach { appendLine("- $it") }
            appendLine()
            appendLine("## 来源")
            appendLine("- 导入资料：$cleanTitle")
        }.trim()
        return MaterialStudyPlan(
            title = "资料摘要：$cleanTitle",
            markdown = markdown,
            openQuestions = questions
        )
    }

    fun fromLlmMarkdown(
        fallback: MaterialStudyPlan,
        markdown: String
    ): MaterialStudyPlan? {
        val cleanMarkdown = markdown.trim()
        if (cleanMarkdown.length < 120 || !cleanMarkdown.contains("#")) return null
        val questions = extractOpenQuestions(cleanMarkdown).ifEmpty { fallback.openQuestions }
        val title = cleanMarkdown.lines()
            .firstOrNull { it.trimStart().startsWith("#") }
            ?.trim()
            ?.trimStart('#')
            ?.trim()
            ?.take(100)
            ?.ifBlank { null }
            ?: fallback.title
        return MaterialStudyPlan(
            title = title,
            markdown = cleanMarkdown,
            openQuestions = questions.take(8)
        )
    }

    private fun extractTakeaways(content: String, summary: String): List<String> {
        val summaryLines = summary.lines()
        val contentLines = content.lines()
        return (summaryLines + contentLines)
            .asSequence()
            .map { it.cleanMarkdownLine() }
            .filter { it.length >= 8 }
            .filterNot { it.startsWith("Source file:", ignoreCase = true) }
            .filterNot { it.startsWith("[Import truncated", ignoreCase = true) }
            .distinct()
            .take(8)
            .map { it.take(180) }
            .toList()
    }

    private fun listSignals(vararg values: String): List<String> =
        values
            .flatMap { it.split(',', '，', ';', '；', '\n', '|', '/', ' ') }
            .map { it.cleanMarkdownLine() }
            .filter { it.length >= 2 }
            .distinct()
            .take(16)

    private fun buildQuestions(signals: List<String>, takeaways: List<String>): List<String> {
        val anchor = signals.firstOrNull()
            ?: takeaways.firstOrNull()?.take(24)
            ?: "这份资料"
        val second = signals.drop(1).firstOrNull() ?: anchor
        return listOf(
            "这份资料中“$anchor”的核心机制、边界条件和关键变量是什么？",
            "“$second”在当前领域里带来的机会、风险和约束分别是什么？",
            "这份资料有哪些结论需要用外部资料或后续对话交叉验证？",
            "如果继续深挖这份资料，下一轮最值得问的三个底层问题是什么？",
            "这份资料能转化成哪些行动、研究任务或可输出成果？"
        ).distinct().take(5)
    }

    private fun extractOpenQuestions(markdown: String): List<String> {
        val lines = markdown.lines()
        val start = lines.indexOfFirst { line ->
            val normalized = line.trim().lowercase()
            normalized.startsWith("##") &&
                (normalized.contains("开放问题") ||
                    normalized.contains("open question") ||
                    normalized.contains("questions"))
        }
        if (start < 0) return emptyList()
        return lines.drop(start + 1)
            .takeWhile { !it.trimStart().startsWith("##") }
            .map {
                it.cleanMarkdownLine()
                    .trimStart('1', '2', '3', '4', '5', '6', '7', '8', '.', '、', ')', '）')
                    .trim()
            }
            .filter { it.endsWith("?") || it.endsWith("？") || it.length >= 8 }
            .distinct()
            .take(8)
    }

    private fun String.cleanMarkdownLine(): String =
        trim()
            .trimStart('-', '*', '>', '#', ' ', '\t')
            .replace(Regex("[*_`\\[\\]()]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
