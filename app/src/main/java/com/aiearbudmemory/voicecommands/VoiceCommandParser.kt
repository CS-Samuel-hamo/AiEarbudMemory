package com.aiearbudmemory.voicecommands

import com.aiearbudmemory.websearch.WebSearchPlanner

object VoiceCommandParser {
    private val commands = mapOf(
        VoiceCommandIntent.StartSession to setOf("开始对话", "开始聊天", "开始语音会话"),
        VoiceCommandIntent.StopSession to setOf("停止对话", "结束对话", "结束聊天", "停止语音会话"),
        VoiceCommandIntent.InterruptReply to setOf("打断", "打断一下", "停一下", "停止朗读", "别说了", "不用说了"),
        VoiceCommandIntent.PauseListening to setOf("暂停"),
        VoiceCommandIntent.ResumeListening to setOf("继续"),
        VoiceCommandIntent.SaveMemory to setOf(
            "记住这个",
            "记住这段",
            "记住刚才",
            "记住刚才这段",
            "记一下这个",
            "帮我记住",
            "记录这个",
            "保存这个",
            "保存这段",
            "保存刚才",
            "保存刚才这段",
            "保存刚才这一段",
            "保存刚才的内容",
            "保存刚才说的",
            "保存刚刚这段",
            "保存上一段"
        ),
        VoiceCommandIntent.SaveConversationMemory to setOf("保存整个对话", "记住整个对话"),
        VoiceCommandIntent.SaveLongTermMemory to setOf("把这段设为长期记忆", "设为长期记忆", "长期记忆"),
        VoiceCommandIntent.DisableMemory to setOf("不要使用历史记忆", "别用历史记忆", "不要用历史记忆", "不要调用历史记忆"),
        VoiceCommandIntent.ClearContext to setOf("清除本轮背景", "清空本轮背景", "清除上下文背景", "清除本轮上下文", "清空背景"),
        VoiceCommandIntent.ShowMemoryContext to setOf("现在用了哪些记忆", "当前用了哪些记忆", "当前背景", "查看当前背景"),
        VoiceCommandIntent.RejectMemory to setOf("不要记住", "别记住", "忘掉这个"),
        VoiceCommandIntent.SearchMemory to setOf("搜索记忆"),
        VoiceCommandIntent.ReadMemory to setOf("读一下记忆"),
        VoiceCommandIntent.OpenSettings to setOf("打开设置"),
        VoiceCommandIntent.SelectBluetoothRoute to setOf("切换到蓝牙耳机"),
        VoiceCommandIntent.SelectPhoneRoute to setOf("使用手机麦克风")
    )

    private val normalizedCommands = commands.flatMap { (intent, phrases) ->
        phrases.map { normalize(it) to intent }
    }.toMap()

    fun parse(text: String): ParsedVoiceCommand? {
        val normalized = normalize(text)
        parseSaveProject(normalized)?.let {
            return ParsedVoiceCommand(
                intent = VoiceCommandIntent.SaveProjectMemory,
                originalText = text,
                argument = it
            )
        }
        parseRecallMemory(normalized)?.let {
            return ParsedVoiceCommand(
                intent = VoiceCommandIntent.RecallMemory,
                originalText = text,
                argument = it
            )
        }
        parseSelectMemoryContext(normalized)?.let {
            return ParsedVoiceCommand(
                intent = VoiceCommandIntent.SelectMemoryContext,
                originalText = text,
                argument = it
            )
        }
        parseSaveToSelectedMemory(normalized)?.let {
            return ParsedVoiceCommand(
                intent = VoiceCommandIntent.SaveToSelectedMemory,
                originalText = text,
                argument = it
            )
        }
        val intent = normalizedCommands[normalized] ?: return null
        return ParsedVoiceCommand(intent = intent, originalText = text)
    }

    fun supportedPhrases(): List<String> =
        commands.values.flatten().distinct() +
            listOf(
                "保存到项目 X",
                "调用关于 X 的记忆",
                "找一下跟 X 有关的记忆",
                "用第 1 条和第 3 条",
                "全部使用",
                "补充到第 2 条"
            ) +
            WebSearchPlanner.supportedPhrases()

    private fun normalize(text: String): String =
        text
            .lowercase()
            .filter { it.isLetterOrDigit() || isCjk(it) }

    private fun parseSaveProject(normalized: String): String? {
        val prefix = "保存到项目"
        return normalized
            .takeIf { it.startsWith(prefix) && it.length > prefix.length }
            ?.removePrefix(prefix)
            ?.ifBlank { null }
    }

    private fun parseRecallMemory(normalized: String): String? {
        val prefixes = listOf(
            "调用上次关于",
            "调用上一次关于",
            "调用关于",
            "使用关于",
            "参考关于",
            "找一下关于",
            "找一下跟",
            "搜索关于"
        )
        val suffix = "的记忆"
        prefixes.forEach { prefix ->
            if (normalized.startsWith(prefix) && normalized.endsWith(suffix)) {
                return normalized
                    .removePrefix(prefix)
                    .removeSuffix(suffix)
                    .ifBlank { null }
            }
        }
        return null
    }

    private fun parseSelectMemoryContext(normalized: String): String? {
        if (normalized in setOf("全部使用", "全部用上", "都用上", "使用全部", "全都使用")) {
            return "all"
        }
        val prefixes = listOf("用第", "使用第", "选择第", "调用第", "选第")
        prefixes.forEach { prefix ->
            if (normalized.startsWith(prefix) && normalized.contains("条")) {
                val numbers = Regex("\\d+")
                    .findAll(normalized)
                    .map { it.value }
                    .joinToString(",")
                if (numbers.isNotBlank()) return numbers
            }
        }
        return null
    }

    private fun parseSaveToSelectedMemory(normalized: String): String? {
        val prefixes = listOf("补充到第", "保存到第", "记到第", "更新第")
        prefixes.forEach { prefix ->
            if (normalized.startsWith(prefix) && normalized.contains("条")) {
                return Regex("\\d+").find(normalized)?.value
            }
        }
        return null
    }
}

private fun isCjk(char: Char): Boolean =
    char in '\u4e00'..'\u9fff' ||
        char in '\u3400'..'\u4dbf' ||
        char in '\uf900'..'\ufaff'

