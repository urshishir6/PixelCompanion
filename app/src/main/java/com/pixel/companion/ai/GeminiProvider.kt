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
import java.util.UUID

class GeminiProvider(private val okHttpClient: OkHttpClient) : AiProvider {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun generateReply(
        systemPrompt: String,
        messages: List<AiMessage>,
        tools: List<AiToolSpec>,
        apiKey: String,
        model: String
    ): Result<AiTurnResult> = withContext(Dispatchers.IO) {
        try {
            val contents = buildJsonArray {
                var i = 0
                while (i < messages.size) {
                    val msg = messages[i]
                    when (msg.role) {
                        "tool" -> {
                            val parts = buildJsonArray {
                                while (i < messages.size && messages[i].role == "tool") {
                                    val tm = messages[i]
                                    add(buildJsonObject {
                                        put("functionResponse", buildJsonObject {
                                            put("name", tm.toolName.orEmpty())
                                            put("response", buildJsonObject {
                                                put("result", tm.content)
                                            })
                                        })
                                    })
                                    i++
                                }
                            }
                            add(buildJsonObject {
                                put("role", "user")
                                put("parts", parts)
                            })
                            continue
                        }
                        "assistant" -> {
                            val parts = buildJsonArray {
                                if (msg.content.isNotBlank()) {
                                    add(buildJsonObject { put("text", msg.content) })
                                }
                                for (tc in msg.toolCalls) {
                                    add(buildJsonObject {
                                        put("functionCall", buildJsonObject {
                                            put("name", tc.name)
                                            put("args", tc.arguments)
                                        })
                                    })
                                }
                            }
                            add(buildJsonObject {
                                put("role", "model")
                                put("parts", parts)
                            })
                        }
                        else -> {
                            add(buildJsonObject {
                                put("role", "user")
                                put("parts", buildJsonArray {
                                    add(buildJsonObject { put("text", msg.content) })
                                })
                            })
                        }
                    }
                    i++
                }
            }

            val functionDecls = JsonArray(tools.map { spec ->
                buildJsonObject {
                    put("name", spec.name)
                    put("description", spec.description)
                    put("parameters", spec.parametersSchema)
                }
            })

            val bodyJson = buildJsonObject {
                put("systemInstruction", buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", systemPrompt) })
                    })
                })
                put("contents", contents)
                put("tools", buildJsonArray {
                    add(buildJsonObject {
                        put("functionDeclarations", functionDecls)
                    })
                })
                put("generationConfig", buildJsonObject {
                    put("temperature", 0.75)
                    put("maxOutputTokens", 700)
                })
            }.toString()

            val chosenModel = model.ifBlank { "gemini-2.5-flash" }
            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$chosenModel:generateContent?key=$apiKey")
                .post(bodyJson.toRequestBody("application/json".toMediaType()))
                .build()

            okHttpClient.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = parseError(raw) ?: "Gemini HTTP ${resp.code}"
                    return@withContext Result.failure(IllegalStateException(err))
                }
                val root = json.parseToJsonElement(raw).jsonObject
                val parts = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("content")?.jsonObject?.get("parts")?.jsonArray.orEmpty()

                val textBuilder = StringBuilder()
                val toolCalls = mutableListOf<AiToolCall>()

                for (p in parts) {
                    val pObj = p.jsonObject
                    pObj["text"]?.jsonPrimitive?.content?.let { textBuilder.append(it) }
                    pObj["functionCall"]?.jsonObject?.let { fc ->
                        toolCalls.add(
                            AiToolCall(
                                id = UUID.randomUUID().toString(),
                                name = fc["name"]?.jsonPrimitive?.content.orEmpty(),
                                arguments = fc["args"]?.jsonObject ?: JsonObject(emptyMap())
                            )
                        )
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
