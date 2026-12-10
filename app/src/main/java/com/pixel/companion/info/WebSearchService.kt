package com.pixel.companion.info

import com.pixel.companion.core.NetworkMonitor
import com.pixel.companion.core.SearchResultItem
import com.pixel.companion.security.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder

/**
 * Provides live web search and AI/tech news without requiring paid APIs out of the box
 * (Hacker News Algolia + DuckDuckGo Instant Answer + Wikipedia REST), plus optional
 * Tavily Search API enrichment when configured in Settings.
 */
class WebSearchService(
    private val settingsRepository: SettingsRepository,
    private val networkMonitor: NetworkMonitor,
    private val okHttpClient: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun searchWeb(query: String, maxResults: Int = 5): Result<List<SearchResultItem>> =
        withContext(Dispatchers.IO) {
            if (!networkMonitor.checkCurrentConnectivity()) {
                return@withContext Result.failure(
                    IllegalStateException("Internet is unavailable right now, so I can't search the web.")
                )
            }

            val tavilyKey = settingsRepository.current.webSearchApiKey
            if (tavilyKey.isNotBlank()) {
                val tavilyResults = searchTavily(query, tavilyKey, maxResults)
                if (tavilyResults.isNotEmpty()) {
                    return@withContext Result.success(tavilyResults)
                }
            }

            val combined = mutableListOf<SearchResultItem>()
            combined += searchDuckDuckGoInstant(query)
            combined += searchWikipedia(query)
            combined += searchHackerNews(query, limit = 3)

            Result.success(combined.distinctBy { it.title }.take(maxResults))
        }

    suspend fun fetchAiAndTechNews(topic: String = "AI technology", limit: Int = 5): Result<List<SearchResultItem>> =
        withContext(Dispatchers.IO) {
            if (!networkMonitor.checkCurrentConnectivity()) {
                return@withContext Result.failure(
                    IllegalStateException("Internet is unavailable, so I can't fetch live AI or tech news.")
                )
            }

            val stories = searchHackerNews(topic, limit = limit)
            if (stories.isNotEmpty()) {
                Result.success(stories)
            } else {
                val frontPage = fetchHackerNewsFrontPage(limit)
                if (frontPage.isNotEmpty()) Result.success(frontPage)
                else Result.failure(IllegalStateException("No news items returned"))
            }
        }

    private fun searchTavily(query: String, apiKey: String, maxResults: Int): List<SearchResultItem> {
        return try {
            val payload = buildJsonObject {
                put("api_key", apiKey)
                put("query", query)
                put("max_results", maxResults)
                put("search_depth", "basic")
            }.toString()

            val req = Request.Builder()
                .url("https://api.tavily.com/search")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()

            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                root["results"]?.jsonArray.orEmpty().map { elem ->
                    val o = elem.jsonObject
                    SearchResultItem(
                        title = o["title"]?.jsonPrimitive?.content.orEmpty(),
                        snippet = o["content"]?.jsonPrimitive?.content.orEmpty().take(350),
                        url = o["url"]?.jsonPrimitive?.content.orEmpty(),
                        source = "Tavily Web Search"
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun searchDuckDuckGoInstant(query: String): List<SearchResultItem> {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder()
                .url("https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val items = mutableListOf<SearchResultItem>()
                val absText = root["AbstractText"]?.jsonPrimitive?.content.orEmpty()
                val heading = root["Heading"]?.jsonPrimitive?.content.orEmpty()
                val absUrl = root["AbstractURL"]?.jsonPrimitive?.content.orEmpty()
                if (absText.isNotBlank()) {
                    items.add(
                        SearchResultItem(
                            title = heading.ifBlank { query },
                            snippet = absText.take(400),
                            url = absUrl,
                            source = "DuckDuckGo"
                        )
                    )
                }
                val related = root["RelatedTopics"]?.jsonArray.orEmpty()
                for (r in related.take(3)) {
                    val obj = r.jsonObject
                    val txt = obj["Text"]?.jsonPrimitive?.content.orEmpty()
                    val firstUrl = obj["FirstURL"]?.jsonPrimitive?.content.orEmpty()
                    if (txt.isNotBlank()) {
                        items.add(
                            SearchResultItem(
                                title = txt.substringBefore(" - ").take(80),
                                snippet = txt.take(300),
                                url = firstUrl,
                                source = "DuckDuckGo"
                            )
                        )
                    }
                }
                items
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun searchWikipedia(query: String): List<SearchResultItem> {
        return try {
            val encoded = URLEncoder.encode(query.trim().replace(" ", "_"), "UTF-8")
            val req = Request.Builder()
                .url("https://en.wikipedia.org/api/rest_v1/page/summary/$encoded")
                .addHeader("User-Agent", "PixelCompanionAndroid/1.0")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val title = root["title"]?.jsonPrimitive?.content.orEmpty()
                val extract = root["extract"]?.jsonPrimitive?.content.orEmpty()
                if (extract.isBlank()) emptyList()
                else listOf(
                    SearchResultItem(
                        title = title,
                        snippet = extract.take(420),
                        source = "Wikipedia"
                    )
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun searchHackerNews(query: String, limit: Int): List<SearchResultItem> {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder()
                .url("https://hn.algolia.com/api/v1/search_by_date?query=$encoded&tags=story&hitsPerPage=$limit")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                root["hits"]?.jsonArray.orEmpty().mapNotNull { hit ->
                    val o = hit.jsonObject
                    val title = o["title"]?.jsonPrimitive?.content.orEmpty()
                    if (title.isBlank()) return@mapNotNull null
                    val url = o["url"]?.jsonPrimitive?.content.orEmpty()
                    val points = o["points"]?.jsonPrimitive?.content ?: "0"
                    SearchResultItem(
                        title = title,
                        snippet = "Tech discussion ($points points)",
                        url = url,
                        source = "Hacker News"
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun fetchHackerNewsFrontPage(limit: Int): List<SearchResultItem> {
        return try {
            val req = Request.Builder()
                .url("https://hn.algolia.com/api/v1/search?tags=front_page&hitsPerPage=$limit")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                root["hits"]?.jsonArray.orEmpty().mapNotNull { hit ->
                    val o = hit.jsonObject
                    val title = o["title"]?.jsonPrimitive?.content.orEmpty()
                    if (title.isBlank()) return@mapNotNull null
                    SearchResultItem(
                        title = title,
                        snippet = "Trending tech story",
                        url = o["url"]?.jsonPrimitive?.content.orEmpty(),
                        source = "Hacker News"
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
