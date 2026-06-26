package com.aiearbudmemory.voicecommands

enum class VoiceCommandIntent(val displayName: String) {
    StartSession("开始对话"),
    StopSession("停止对话"),
    InterruptReply("打断回复"),
    PauseListening("暂停"),
    ResumeListening("继续"),
    SaveMemory("记住这个"),
    SaveConversationMemory("保存整个对话"),
    SaveProjectMemory("保存到项目"),
    SaveLongTermMemory("长期记忆"),
    RecallMemory("调用记忆"),
    SelectMemoryContext("选择记忆背景"),
    ShowMemoryContext("查看当前背景"),
    SaveToSelectedMemory("补充到指定记忆"),
    DisableMemory("不要使用历史记忆"),
    ClearContext("清除本轮背景"),
    RejectMemory("不要记住"),
    SearchMemory("搜索记忆"),
    ReadMemory("读一下记忆"),
    OpenSettings("打开设置"),
    SelectBluetoothRoute("切换到蓝牙耳机"),
    SelectPhoneRoute("使用手机麦克风")
}

data class ParsedVoiceCommand(
    val intent: VoiceCommandIntent,
    val originalText: String,
    val argument: String? = null
)

