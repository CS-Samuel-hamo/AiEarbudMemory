package com.aiearbudmemory

import com.aiearbudmemory.voicecommands.VoiceCommandIntent
import com.aiearbudmemory.voicecommands.VoiceCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceCommandParserTest {
    @Test
    fun parsesSpecCommandsWithPunctuation() {
        assertEquals(VoiceCommandIntent.StartSession, VoiceCommandParser.parse("开始对话。")?.intent)
        assertEquals(VoiceCommandIntent.StartSession, VoiceCommandParser.parse("开始聊天")?.intent)
        assertEquals(VoiceCommandIntent.StopSession, VoiceCommandParser.parse("停止对话")?.intent)
        assertEquals(VoiceCommandIntent.StopSession, VoiceCommandParser.parse("结束对话")?.intent)
        assertEquals(VoiceCommandIntent.InterruptReply, VoiceCommandParser.parse("停一下")?.intent)
        assertEquals(VoiceCommandIntent.InterruptReply, VoiceCommandParser.parse("停止朗读")?.intent)
        assertEquals(VoiceCommandIntent.PauseListening, VoiceCommandParser.parse("暂停")?.intent)
        assertEquals(VoiceCommandIntent.ResumeListening, VoiceCommandParser.parse("继续")?.intent)
        assertEquals(VoiceCommandIntent.SaveMemory, VoiceCommandParser.parse("记住这个")?.intent)
        assertEquals(VoiceCommandIntent.SaveMemory, VoiceCommandParser.parse("保存刚才这段")?.intent)
        assertEquals(VoiceCommandIntent.SaveMemory, VoiceCommandParser.parse("保存刚才的内容")?.intent)
        assertEquals(VoiceCommandIntent.SaveMemory, VoiceCommandParser.parse("记住刚才这段")?.intent)
        assertEquals(VoiceCommandIntent.SaveMemory, VoiceCommandParser.parse("保存刚才这一段")?.intent)
        assertEquals(VoiceCommandIntent.SaveMemory, VoiceCommandParser.parse("记一下这个")?.intent)
        assertEquals(VoiceCommandIntent.SaveConversationMemory, VoiceCommandParser.parse("保存整个对话")?.intent)
        assertEquals(VoiceCommandIntent.SaveLongTermMemory, VoiceCommandParser.parse("把这段设为长期记忆")?.intent)
        assertEquals(VoiceCommandIntent.DisableMemory, VoiceCommandParser.parse("不要使用历史记忆")?.intent)
        assertEquals(VoiceCommandIntent.ClearContext, VoiceCommandParser.parse("清除本轮背景")?.intent)
        assertEquals(VoiceCommandIntent.RejectMemory, VoiceCommandParser.parse("不要记住")?.intent)
        assertEquals(VoiceCommandIntent.RejectMemory, VoiceCommandParser.parse("忘掉这个")?.intent)
        assertEquals(VoiceCommandIntent.SearchMemory, VoiceCommandParser.parse("搜索记忆")?.intent)
        assertEquals(VoiceCommandIntent.ReadMemory, VoiceCommandParser.parse("读一下记忆")?.intent)
        assertEquals(VoiceCommandIntent.OpenSettings, VoiceCommandParser.parse("打开设置")?.intent)
        assertEquals(VoiceCommandIntent.SelectBluetoothRoute, VoiceCommandParser.parse("切换到蓝牙耳机")?.intent)
        assertEquals(VoiceCommandIntent.SelectPhoneRoute, VoiceCommandParser.parse("使用手机麦克风")?.intent)
    }

    @Test
    fun parsesCommandsWithArguments() {
        val saveProject = VoiceCommandParser.parse("保存到项目 蓝牙耳机助手")
        assertEquals(VoiceCommandIntent.SaveProjectMemory, saveProject?.intent)
        assertEquals("蓝牙耳机助手", saveProject?.argument)

        val recall = VoiceCommandParser.parse("调用上次关于 蓝牙耳机 的记忆")
        assertEquals(VoiceCommandIntent.RecallMemory, recall?.intent)
        assertEquals("蓝牙耳机", recall?.argument)

        val fuzzyRecall = VoiceCommandParser.parse("调用上一次关于蓝牙耳机的记忆")
        assertEquals(VoiceCommandIntent.RecallMemory, fuzzyRecall?.intent)
        assertEquals("蓝牙耳机", fuzzyRecall?.argument)

        val searchRecall = VoiceCommandParser.parse("找一下跟 DeepSeek API 配置有关的记忆")
        assertEquals(VoiceCommandIntent.RecallMemory, searchRecall?.intent)
        assertEquals("deepseekapi配置有关", searchRecall?.argument)

        val select = VoiceCommandParser.parse("用第 1 条和第 3 条")
        assertEquals(VoiceCommandIntent.SelectMemoryContext, select?.intent)
        assertEquals("1,3", select?.argument)

        val selectAll = VoiceCommandParser.parse("全部使用")
        assertEquals(VoiceCommandIntent.SelectMemoryContext, selectAll?.intent)
        assertEquals("all", selectAll?.argument)

        val saveTarget = VoiceCommandParser.parse("补充到第 2 条")
        assertEquals(VoiceCommandIntent.SaveToSelectedMemory, saveTarget?.intent)
        assertEquals("2", saveTarget?.argument)
    }

    @Test
    fun returnsNullForNonCommandText() {
        assertNull(VoiceCommandParser.parse("帮我总结今天的计划"))
    }
}

