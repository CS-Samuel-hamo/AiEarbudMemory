package com.aiearbudmemory.ui

internal data class ArtifactTemplatePreset(
    val type: String,
    val label: String,
    val shortLabel: String,
    val description: String,
    val outputValue: String
)

internal object ArtifactTemplateCatalog {
    const val DEFAULT_TYPE = "study_note"

    val presets: List<ArtifactTemplatePreset> = listOf(
        ArtifactTemplatePreset(
            type = "study_note",
            label = "学习笔记",
            shortLabel = "笔记",
            description = "把当前学习过程整理成可阅读、可复习、可导出的 Markdown。",
            outputValue = "复习、沉淀、外部笔记"
        ),
        ArtifactTemplatePreset(
            type = "question_tree",
            label = "问题树",
            shortLabel = "问题树",
            description = "把领域问题从表层到关键变量重新组织，适合继续深挖。",
            outputValue = "研究路径、追问入口"
        ),
        ArtifactTemplatePreset(
            type = "weekly_review",
            label = "周复盘",
            shortLabel = "复盘",
            description = "汇总当前领域最近进展、收获、未解问题、风险和下周行动。",
            outputValue = "持续学习、周期复盘"
        ),
        ArtifactTemplatePreset(
            type = "industry_map",
            label = "行业地图",
            shortLabel = "地图",
            description = "整理产业链、玩家、变量、约束和待验证假设，适合行业学习。",
            outputValue = "行业框架、研究底稿"
        ),
        ArtifactTemplatePreset(
            type = "decision_memo",
            label = "决策备忘录",
            shortLabel = "决策",
            description = "比较选项、收益、风险、反方观点、退出成本和最小试错。",
            outputValue = "判断、选择、复盘"
        ),
        ArtifactTemplatePreset(
            type = "action_plan",
            label = "行动计划",
            shortLabel = "行动",
            description = "把讨论转成下一步任务、优先级、验证方式和复盘节点。",
            outputValue = "执行、跟进、复盘"
        ),
        ArtifactTemplatePreset(
            type = "article_draft",
            label = "文章草稿",
            shortLabel = "草稿",
            description = "把领域学习整理成可继续编辑的文章或报告初稿。",
            outputValue = "写作、发布、报告"
        )
    )

    fun find(type: String?): ArtifactTemplatePreset =
        presets.firstOrNull { it.type == type } ?: presets.first()

    fun isKnown(type: String?): Boolean =
        presets.any { it.type == type }
}
