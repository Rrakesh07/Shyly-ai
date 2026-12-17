package ai.shyly.assistant.tools

internal interface WebSearchClient {
    data class SearchResult(
        val title: String,
        val description: String,
        val url: String,
        val domain: String,
        val publishedDate: String? = null,
    )

    fun search(query: String, limit: Int = 5): Result<List<SearchResult>>
}

/**
 * Honest placeholder: no search provider/API key is configured.
 * This does NOT fabricate results. Real provider integration requires
 * an approved search backend (no paid key added without authorization).
 */
internal class UnavailableWebSearchClient(
    private val reason: String = "Web search is not configured. A search provider must be configured on the gateway/server before this tool can return real results."
) : WebSearchClient {
    override fun search(query: String, limit: Int): Result<List<WebSearchClient.SearchResult>> =
        Result.failure(IllegalStateException(reason))
}
