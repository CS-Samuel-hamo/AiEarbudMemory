package com.aiearbudmemory.release

import com.aiearbudmemory.license.LicenseState
import com.aiearbudmemory.settings.ProviderSettings

enum class StoreComplianceStatus(val label: String) {
    Ready("已覆盖"),
    ReviewNeeded("需审查"),
    Missing("缺失")
}

data class StoreComplianceItem(
    val id: String,
    val title: String,
    val status: StoreComplianceStatus,
    val detail: String,
    val blocksCommercial: Boolean = true
)

data class StoreComplianceReport(
    val items: List<StoreComplianceItem>
) {
    val requiredCount: Int
        get() = items.count { it.blocksCommercial }

    val readyCount: Int
        get() = items.count { it.blocksCommercial && it.status == StoreComplianceStatus.Ready }

    val blockingCount: Int
        get() = items.count { it.blocksCommercial && it.status != StoreComplianceStatus.Ready }

    val readyForCommercial: Boolean
        get() = blockingCount == 0

    fun summary(): String =
        if (readyForCommercial) {
            "商店合规清单 $readyCount/$requiredCount 已覆盖，可进入最终人工复核。"
        } else {
            "商店合规清单 $readyCount/$requiredCount 已覆盖，仍有 $blockingCount 项需要处理。"
        }

    fun blockingSummary(limit: Int = 3): String =
        items.asSequence()
            .filter { it.blocksCommercial && it.status != StoreComplianceStatus.Ready }
            .take(limit)
            .joinToString("；") { "${it.title}: ${it.status.label}" }
}

object StoreComplianceChecklist {
    fun evaluate(
        providerSettings: ProviderSettings,
        licenseState: LicenseState
    ): StoreComplianceReport =
        StoreComplianceReport(
            listOf(
                StoreComplianceItem(
                    id = "in_app_privacy_disclosure",
                    title = "应用内隐私说明",
                    status = StoreComplianceStatus.Ready,
                    detail = "设置页已说明本地存储、Provider 出站条件、记忆确认、临时联网搜索、导出、诊断和清空数据。"
                ),
                StoreComplianceItem(
                    id = "data_export_delete",
                    title = "数据导出与删除",
                    status = StoreComplianceStatus.Ready,
                    detail = "用户可手动导出本地数据、问题报告和崩溃日志，也可清空本地学习资产。"
                ),
                StoreComplianceItem(
                    id = "secret_storage",
                    title = "密钥保护",
                    status = StoreComplianceStatus.Ready,
                    detail = "Provider API key 通过 SecretStore 保存，Android 生产路径使用 Keystore-backed 本地加密。"
                ),
                StoreComplianceItem(
                    id = "permission_declarations",
                    title = "权限声明",
                    status = StoreComplianceStatus.ReviewNeeded,
                    detail = "Manifest 使用麦克风、蓝牙连接、通知、前台服务、联网和音频路由权限；上架前需填写商店权限用途说明。"
                ),
                StoreComplianceItem(
                    id = "provider_data_disclosure",
                    title = "第三方 Provider 数据披露",
                    status = StoreComplianceStatus.ReviewNeeded,
                    detail = "产品已说明 STT/LLM/TTS/Embedding/Web Search 何时可能离开设备；商店数据安全表和隐私政策仍需人工确认。"
                ),
                StoreComplianceItem(
                    id = "tts_model_license",
                    title = "TTS/模型授权",
                    status = if (providerSettings.usesPrototypePiperTts()) {
                        StoreComplianceStatus.Missing
                    } else {
                        StoreComplianceStatus.ReviewNeeded
                    },
                    detail = if (providerSettings.usesPrototypePiperTts()) {
                        "当前选择 Piper Xiao Ya 原型语音；商业发布前必须替换为可商用模型或取得授权。"
                    } else {
                        "默认 Android 系统 TTS 不打包原型语音，但本地 STT/Embedding 资产和任何可选模型仍需最终授权复核。"
                    }
                ),
                StoreComplianceItem(
                    id = "payment_terms",
                    title = "销售条款与退款说明",
                    status = if (licenseState.isCommercialReleaseLicense) {
                        StoreComplianceStatus.ReviewNeeded
                    } else {
                        StoreComplianceStatus.Missing
                    },
                    detail = if (licenseState.isCommercialReleaseLicense) {
                        "检测到生产级授权来源；仍需明确 Pro 买断、Plus 订阅、无模型额度承诺和退款/取消规则。"
                    } else {
                        "当前没有生产支付或签名授权来源；无法完成正式销售条款。"
                    }
                ),
                StoreComplianceItem(
                    id = "store_listing_assets",
                    title = "应用商店素材",
                    status = StoreComplianceStatus.ReviewNeeded,
                    detail = "发布资料包可生成应用简介、权限说明和数据安全草案；仍需最终截图、图标、隐私 URL、支持入口和人工商店审核。"
                ),
                StoreComplianceItem(
                    id = "support_incident_process",
                    title = "支持与事故处理",
                    status = StoreComplianceStatus.ReviewNeeded,
                    detail = "发布资料包可生成支持与事故处理草案；仍需指定真实负责人、支持入口、响应 SLA 和回滚执行人。"
                )
            )
        )
}
