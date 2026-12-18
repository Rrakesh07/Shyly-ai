package ai.shyly.assistant.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI

internal class WebSearchTool(private val client: WebSearchClient) : AssistantTool {
    override val name = "web_search"
    override val purpose = "Search the web and return grounded results with source URLs"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "query",
                description = "Search query",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 300,
            ),
            ToolParameter(
                name = "limit",
                description = "Maximum number of results (1-5)",
                type = ToolValueType.INTEGER,
                required = false,
            ),
        )
    )
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = ConfirmationRequirement.NONE
    override val riskLevel = ToolRiskLevel.LOW_RISK

    override suspend fun execute(args: ToolArguments): ToolResult {
        val query = args.text("query")?.trim().orEmpty()
        if (query.isBlank()) return ToolResult.Failure("Search query cannot be empty.")
        if (query.length > 300) return ToolResult.Failure("Search query is too long.")
        val limitValue = args.integer("limit") ?: 5L
        val limit = limitValue.coerceIn(1L, 5L).toInt()

        val result = withContext(Dispatchers.IO) { client.search(query, limit) }
        val items = result.getOrElse { err ->
            val msg = err.message?.take(300).orEmpty()
            return ToolResult.Failure(
                when {
                    msg.contains("not configured", ignoreCase = true) -> msg
                    msg.contains("timeout", ignoreCase = true) || msg.contains("timed out", ignoreCase = true) -> "Web search timed out."
                    msg.contains("HTTP") -> "Web search provider error."
                    else -> "Web search failed."
                }
            )
        }

        if (items.isEmpty()) {
            return ToolResult.Success("No web results found for \"$query\".")
        }

        val safe = items.take(limit).mapNotNull { item ->
            val url = validateSourceUrl(item.url) ?: return@mapNotNull null
            val domain = item.domain.ifBlank { hostOf(url).orEmpty() }.take(100)
            WebSearchClient.SearchResult(
                title = item.title.trim().take(160),
                description = item.description.trim().take(300),
                url = url,
                domain = domain,
                publishedDate = item.publishedDate?.trim()?.take(40)?.ifBlank { null },
            )
        }
        if (safe.isEmpty()) {
            return ToolResult.Failure("Web search returned no valid source links.")
        }

        val summary = buildString {
            append("Web search results for \"$query\" (sourced):\n")
            safe.forEachIndexed { i, item ->
                append("${i + 1}. ${item.title}\n")
                if (item.description.isNotBlank()) append("   ${item.description}\n")
                append("   Source: ${item.url}")
                if (item.domain.isNotBlank()) append(" (${item.domain})")
                item.publishedDate?.let { append(" [$it]") }
                append('\n')
            }
        }.trim()
        return ToolResult.Success(summary.take(ToolSchema.MAX_RESULT_CHARS))
    }

    companion object {
        fun validateSourceUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isBlank() || trimmed.length > 2048) return null
            val uri = try { URI(trimmed) } catch (_: Exception) { return null }
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "http" && scheme != "https") return null
            val host = uri.host?.trim().orEmpty()
            if (host.isBlank()) return null
            if (!uri.rawUserInfo.isNullOrBlank()) return null
            return uri.toString()
        }

        fun hostOf(url: String): String? = try { URI(url).host } catch (_: Exception) { null }
    }
}
