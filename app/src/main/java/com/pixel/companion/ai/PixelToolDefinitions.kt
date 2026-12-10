package com.pixel.companion.ai

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

object PixelToolDefinitions {

    private fun objSchema(
        properties: Map<String, JsonObject>,
        required: List<String> = emptyList()
    ): JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", JsonObject(properties))
        if (required.isNotEmpty()) {
            put("required", JsonArray(required.map { JsonPrimitive(it) }))
        }
    }

    private fun strProp(desc: String) = buildJsonObject {
        put("type", "string")
        put("description", desc)
    }

    private fun intProp(desc: String) = buildJsonObject {
        put("type", "integer")
        put("description", desc)
    }

    private fun enumProp(desc: String, values: List<String>) = buildJsonObject {
        put("type", "string")
        put("description", desc)
        put("enum", JsonArray(values.map { JsonPrimitive(it) }))
    }

    val allTools: List<AiToolSpec> = listOf(
        AiToolSpec(
            name = "get_current_time_date",
            description = "Get the current local time, date, day of week, and timezone.",
            parametersSchema = objSchema(emptyMap())
        ),
        AiToolSpec(
            name = "get_weather",
            description = "Get current weather and forecast from Open-Meteo. Omit city to use user's configured location.",
            parametersSchema = objSchema(
                mapOf("city" to strProp("Optional city name, e.g. Seoul, Tokyo, New York"))
            )
        ),
        AiToolSpec(
            name = "search_web",
            description = "Search the internet for current facts, general info, product releases, sports, or topics.",
            parametersSchema = objSchema(
                mapOf("query" to strProp("Search query")),
                required = listOf("query")
            )
        ),
        AiToolSpec(
            name = "get_tech_ai_news",
            description = "Fetch latest AI and technology news headlines.",
            parametersSchema = objSchema(
                mapOf("topic" to strProp("Optional topic filter such as AI, Android, robotics, semiconductors"))
            )
        ),
        AiToolSpec(
            name = "set_reminder",
            description = "Create a scheduled reminder or alarm for the user.",
            parametersSchema = objSchema(
                mapOf(
                    "title" to strProp("What to remind the user about"),
                    "minutes_from_now" to intProp("Delay in minutes from now (if relative time like 'in 20 minutes')"),
                    "time_24h" to strProp("Optional HH:mm 24-hour time today or tomorrow, e.g. '20:00' for 8 PM"),
                    "is_alarm" to enumProp("Whether this should behave as an alarm or reminder", listOf("false", "true"))
                ),
                required = listOf("title")
            )
        ),
        AiToolSpec(
            name = "set_timer",
            description = "Start a live countdown timer in seconds or minutes.",
            parametersSchema = objSchema(
                mapOf(
                    "seconds" to intProp("Total timer duration in seconds"),
                    "label" to strProp("Short label for the timer, e.g. Pasta or Study")
                ),
                required = listOf("seconds")
            )
        ),
        AiToolSpec(
            name = "manage_todo_or_note",
            description = "Add or list items on the user's to-do list or notes.",
            parametersSchema = objSchema(
                mapOf(
                    "action" to enumProp("Action to perform", listOf("add_todo", "add_note", "list_todos", "list_notes")),
                    "content" to strProp("Text for add_todo or add_note")
                ),
                required = listOf("action")
            )
        ),
        AiToolSpec(
            name = "save_memory",
            description = "Remember an important user preference, fact, or routine across future sessions.",
            parametersSchema = objSchema(
                mapOf(
                    "category" to enumProp("Memory category", listOf("preference", "fact", "person", "routine")),
                    "content" to strProp("Concise fact to remember about the user"),
                    "importance" to intProp("Importance 1 to 5")
                ),
                required = listOf("category", "content")
            )
        ),
        AiToolSpec(
            name = "recall_memories",
            description = "Search stored user memories and notes.",
            parametersSchema = objSchema(
                mapOf("query" to strProp("Keyword or topic to recall"))
            )
        ),
        AiToolSpec(
            name = "control_tablet",
            description = "Control safe allowlisted tablet functions (volume, mute, media playback, brightness, open app, go home, lock screen).",
            parametersSchema = objSchema(
                mapOf(
                    "command" to enumProp(
                        "Control action",
                        listOf(
                            "volume_up", "volume_down", "volume_set", "mute", "unmute",
                            "media_play", "media_pause", "media_next", "media_previous",
                            "brightness_up", "brightness_down", "brightness_set",
                            "open_app", "go_home", "lock_screen"
                        )
                    ),
                    "value" to strProp("Optional value: app name for open_app (youtube, chrome, spotify, clock, calendar, maps, calculator, gmail, settings), or 0-100 percentage for volume_set/brightness_set")
                ),
                required = listOf("command")
            )
        ),
        AiToolSpec(
            name = "get_calendar_events",
            description = "Read upcoming calendar events for the next 24 hours if calendar permission is granted.",
            parametersSchema = objSchema(emptyMap())
        ),
        AiToolSpec(
            name = "set_pixel_expression",
            description = "Explicitly update Pixel's facial expression when reacting emotionally.",
            parametersSchema = objSchema(
                mapOf(
                    "emotion" to enumProp(
                        "Emotion name",
                        listOf(
                            "HAPPY", "SAD", "ANGRY", "SLEEPY", "EXCITED",
                            "SURPRISED", "CONFUSED", "CURIOUS", "EMBARRASSED",
                            "PLAYFUL", "ANNOYED"
                        )
                    )
                ),
                required = listOf("emotion")
            )
        )
    )
}
