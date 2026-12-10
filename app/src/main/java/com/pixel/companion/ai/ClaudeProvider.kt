package com.pixel.companion.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class ClaudeProvider(private val okHttpClient: OkHttpClient) : AiProvider {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun generateReply(
        systemPrompt: String,
        messages: List<AiMessage>,
        tools: List<AiToolSpec>,
        apiKey: String,
        model: String
    ): Result<AiTurnResult> = withContext(Dispatchers.IO) {
        try {
            val apiMessages = buildJsonArray {
                var i = 0
                while (i < messages.size) {
                    val msg = messages[i]
                    when (msg.role) {
                        "tool" -> {
                            // Group consecutive tool results into a single user message per Anthropic API spec
                            val toolResults = mutableListOf<JsonObject>()
                            while (i < messages.size && messages[i].role == "tool") {
                                val tm = messages[i]
                                toolResults.add(buildJsonObject {
                                    put("type", "tool_result")
                                    put("tool_use_id", tm.toolCallId.orEmpty())
                                    put("content", tm.content)
                                })
                                i++
                            }
                            add(buildJsonObject {
                                put("role", "user")
                                put("content", JsonArray(toolResults))
                            })
                            continue
                        }
                        "assistant" -> {
                            if (msg.toolCalls.isEmpty()) {
                                add(buildJsonObject {
                                    put("role", "assistant")
                                    put("content", msg.content)
                                })
                            } else {
                                val blocks = buildJsonArray {
                                    if (msg.content.isNotBlank()) {
                                        add(buildJsonObject {
                                            put("type", "text")
                                            put("text", msg.content)
                                        })
                                    }
                                    for (tc in msg.toolCalls) {
                                        add(buildJsonObject {
                                            put("type", "tool_use")
                                            put("id", tc.id)
                                            put("name", tc.name)
                                            put("input", tc.arguments)
                                        })
                                    }
                                }
                                add(buildJsonObject {
                                    put("role", "assistant")
                                    put("content", blocks)
                                })
                            }
                        }
                        else -> {
                            add(buildJsonObject {
                                put("role", "user")
                                put("content", msg.content)
                            })
                        }
                    }
                    i++
                }
            }

            val toolsArr = JsonArray(tools.map { spec ->
                buildJsonObject {
                    put("name", spec.name)
                    put("description", spec.description)
                    put("input_schema", spec.parametersSchema)
                }
            })

            val bodyJson = buildJsonObject {
                put("model", model.ifBlank { "claude-3-5-haiku-latest" })
                put("max_tokens", 768)
                put("system", systemPrompt)
                put("messages", apiMessages)
                put("tools", toolsArr)
            }.toString()

            val request = Request.Builder()
                .url("https://api.anthropic.com/v1/messages")
                .addHeader("x-api-key", apiKey)
                .addHeader("anthropic-version", "2023-06-01")
                .post(bodyJson.toRequestBody("application/json".toMediaType()))
                .build()

            okHttpClient.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = parseError(raw) ?: "Claude HTTP ${resp.code}"
                    return@withContext Result.failure(IllegalStateException(err))
                }
                val root = json.parseToJsonElement(raw).jsonObject
                val blocks = root["content"]?.jsonArray.orEmpty()
                val textBuilder = StringBuilder()
                val toolCalls = mutableListOf<AiToolCall>()

                for (block in blocks) {
                    val bObj = block.jsonObject
                    when (bObj["type"]?.jsonPrimitive?.content) {
                        "text" -> textBuilder.append(bObj["text"]?.jsonPrimitive?.content.orEmpty())
                        "tool_use" -> {
                            toolCalls.add(
                                AiToolCall(
                                    id = bObj["id"]?.jsonPrimitive?.content.orEmpty(),
                                    name = bObj["name"]?.jsonPrimitive?.content.orEmpty(),
                                    arguments = bObj["input"]?.jsonObject ?: JsonObject(emptyMap())
                                )
                            )
                        }
                    }
                }
                Result.success(AiTurnResult(text = textBuilder.toString(), toolCalls = toolCalls))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseError(raw: String): String? {
        return try {
            json.parseToJsonElement(raw).jsonObject["error"]?.jsonObject
                ?.get("message")?.jsonPrimitive?.content
        } catch (_: Exception) {
            null
        }
    }
}
