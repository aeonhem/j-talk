package com.trevornk.ramblr

import org.json.JSONArray
import org.json.JSONException

internal fun resolveTinyAsrLanguage(code: String?, supported: List<String>): String =
    supported.firstOrNull { it.isNotBlank() && it.equals(code?.trim(), ignoreCase = true) }
        ?: supported.firstOrNull { it == "en" }
        ?: supported.firstOrNull { it.isNotBlank() }
        ?: "en"

internal object TinyAsrJsonParser {
    data class Event(val type: String, val text: String)

    private fun parse(json: String?): JSONArray? = try {
        json?.trim()?.takeIf { it.startsWith("[") && it.endsWith("]") }?.let { JSONArray(it) }
    } catch (_: JSONException) {
        null
    }

    private fun StringBuilder.words(array: JSONArray?) {
        if (array == null) return
        for (i in 0 until array.length()) {
            val word = array.optJSONObject(i) ?: continue
            val token = word.opt("text") as? String ?: continue
            if (token.isEmpty()) continue
            if (isNotEmpty() && !last().isWhitespace() && !word.optBoolean("join")) append(' ')
            append(token)
        }
    }

    fun text(json: String?): String = buildString { words(parse(json)) }.trim()

    fun events(json: String?): List<Event> {
        val array = parse(json) ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val event = array.optJSONObject(i) ?: continue
                val type = event.optString("type")
                val text = when (type) {
                    "commit", "replace" -> buildString { words(event.optJSONArray("words")) }
                    "partial" -> buildString {
                        words(event.optJSONArray("open"))
                        words(event.optJSONArray("tail"))
                    }
                    else -> continue
                }
                add(Event(type, text))
            }
        }
    }
}
