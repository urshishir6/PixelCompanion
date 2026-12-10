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

class OpenAiProvider(private val okHttpClient: OkHttpClient) : AiProvider {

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
                add(buildJsonObject {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                for (msg in messages) {
                    when (msg.role) {
                        "tool" -> {
                            add(buildJsonObject {
                                put("role", "tool")
                                put("tool_call_id", msg.toolCallId.orEmpty())
                                put("content", msg.content)
                            })
                        }
                        "assistant" -> {
                            add(buildJsonObject {
                                put("role", "assistant")
                                if (msg.content.isNotEmpty()) put("content", msg.content)
                                if (msg.toolCalls.isNotEmpty()) {
                                    put("tool_calls", JsonArray(msg.toolCalls.map { tc ->
                                        buildJsonObject {
                                            put("id", tc.id)
                                            put("type", "function")
                                            put("function", buildJsonObject {
                                                put("name", tc.name)
                                                put("arguments", tc.arguments.toString())
                                            })
                                        }
                                    }))
                                }
                            })
                        }
                        else -> {
                            add(buildJsonObject {
                                put("role", "user")
                                put("content", msg.content)
                            })
                        }
                    }
                }
            }

            val toolsArr = JsonArray(tools.map { spec ->
                buildJsonObject {
                    put("type", "function")
                    put("function", buildJsonObject {
                        put("name", spec.name)
                        put("description", spec.description)
                        put("parameters", spec.parametersSchema)
                    })
                }
            })

            val bodyJson = buildJsonObject {
                put("model", model.ifBlank { "gpt-4o-mini" })
                put("messages", apiMessages)
                put("tools", toolsArr)
                put("tool_choice", "auto")
                put("temperature", 0.75)
                put("max_tokens", 600)
            }.toString()

            val request = Request.Builder()
                .url("https://api.openai.com/v1/chat/completions")
                .addHeader("Authorization", "Bearer $apiKey")
                .post(bodyJson.toRequestBody("application/json".toMediaType()))
                .build()

            okHttpClient.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errMsg = parseError(raw) ?: "OpenAI HTTP ${resp.code}"
                    return@withContext Result.failure(IllegalStateException(errMsg))
                }
                val root = json.parseToJsonElement(raw).jsonObject
                val msgObj = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("message")?.jsonObject
                    ?: return@withContext Result.failure(IllegalStateException("Empty OpenAI response"))

                val contentText = msgObj["content"]?.let {
                    if (it is kotlinx.serialization.json.JsonNull) "" else it.jsonPrimitive.content
                }.orEmpty()

                val parsedToolCalls = msgObj["tool_calls"]?.jsonArray.orEmpty().map { tcElem ->
                    val tcObj = tcElem.jsonObject
                    val fnObj = tcObj["function"]!!.jsonObject
                    val argStr = fnObj["arguments"]?.jsonPrimitive?.content ?: "{}"
                    val argJson = runCatching { json.parseToJsonElement(argStr).jsonObject }
                        .getOrDefault(JsonObject(emptyMap()))
                    AiToolCall(
                        id = tcObj["id"]?.jsonPrimitive?.content.orEmpty(),
                        name = fnObj["name"]?.jsonPrimitive?.content.orEmpty(),
                        arguments = argJson
                    )
                }

                Result.success(AiTurnResult(text = contentText, toolCalls = parsedToolCalls))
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
