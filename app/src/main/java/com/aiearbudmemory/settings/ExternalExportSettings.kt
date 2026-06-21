package com.aiearbudmemory.settings

import java.net.URI

data class ExternalExportSettings(
    val notionEnabled: Boolean = false,
    val notionApiBaseUrl: String = NOTION_API_BASE_URL,
    val notionApiToken: String = "",
    val notionParentPageId: String = "",
    val notionVersion: String = NOTION_API_VERSION
) {
    fun validationErrors(): List<ProviderConfigError> {
        if (!notionEnabled) return emptyList()
        return buildList {
            val baseUrl = notionApiBaseUrl.trim().ifBlank { NOTION_API_BASE_URL }
            if (!baseUrl.isHttpUrl()) {
                add(ProviderConfigError("NOTION_API_BASE_URL", "Notion API base URL must start with http:// or https://."))
            }
            if (notionApiToken.trim().isBlank()) {
                add(ProviderConfigError("NOTION_API_TOKEN", "Notion API token is required."))
            }
            if (notionParentPageId.normalizedNotionId().isBlank()) {
                add(ProviderConfigError("NOTION_PARENT_PAGE_ID", "Notion parent page ID is required."))
            }
            if (notionVersion.trim().isBlank()) {
                add(ProviderConfigError("NOTION_VERSION", "Notion API version is required."))
            }
        }
    }

    fun requireNotionConfig(): NotionExportConfig {
        val errors = validationErrors()
        if (errors.isNotEmpty()) {
            throw ProviderConfigException(errors.joinToString(separator = " ") { "${it.field}: ${it.message}" })
        }
        return NotionExportConfig(
            apiBaseUrl = notionApiBaseUrl.trim().trimEnd('/').ifBlank { NOTION_API_BASE_URL },
            apiToken = notionApiToken.trim(),
            parentPageId = notionParentPageId.normalizedNotionId(),
            notionVersion = notionVersion.trim().ifBlank { NOTION_API_VERSION }
        )
    }

    override fun toString(): String =
        "ExternalExportSettings(notionEnabled=$notionEnabled, notionApiBaseUrl='$notionApiBaseUrl', " +
            "notionApiToken=<redacted>, notionParentPageId='${notionParentPageId.redactedNotionId()}', " +
            "notionVersion='$notionVersion')"

    companion object {
        const val NOTION_API_BASE_URL = "https://api.notion.com"
        const val NOTION_API_VERSION = "2022-06-28"
    }
}

data class NotionExportConfig(
    val apiBaseUrl: String,
    val apiToken: String,
    val parentPageId: String,
    val notionVersion: String
) {
    override fun toString(): String =
        "NotionExportConfig(apiBaseUrl='$apiBaseUrl', apiToken=<redacted>, " +
            "parentPageId='${parentPageId.redactedNotionId()}', notionVersion='$notionVersion')"
}

fun String.normalizedNotionId(): String =
    trim()
        .substringAfterLast('/')
        .substringBefore('?')
        .replace("-", "")
        .takeIf { it.length == 32 && it.all { ch -> ch.isLetterOrDigit() } }
        ?.chunked(8)
        ?.let { chunks ->
            listOf(
                chunks.getOrNull(0),
                chunks.getOrNull(1)?.take(4),
                chunks.getOrNull(1)?.drop(4),
                chunks.getOrNull(2)?.take(4),
                chunks.getOrNull(2)?.drop(4) + chunks.getOrNull(3).orEmpty()
            ).filterNotNull().joinToString("-")
        }
        .orEmpty()

private fun String.redactedNotionId(): String =
    normalizedNotionId().let { id ->
        if (id.length <= 8) "<not-set>" else "${id.take(4)}...${id.takeLast(4)}"
    }

private fun String.isHttpUrl(): Boolean =
    runCatching {
        val uri = URI(this)
        uri.scheme == "http" || uri.scheme == "https"
    }.getOrDefault(false)
