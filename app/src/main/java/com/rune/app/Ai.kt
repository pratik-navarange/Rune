package com.rune.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AiAnswer(val en: String, val hi: String)

/**
 * Online AI uses YOUR Anthropic API key (Settings > Dictionary & AI > API Key), stored only on this phone.
 * Only the selected text is sent. Nothing is stored by Rune.
 */
object Ai {
    val ready: Boolean get() = Prefs.aiKey.isNotBlank()

    private suspend fun ask(prompt: String, maxTokens: Int): String? = withContext(Dispatchers.IO) {
        try {
            val c = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 8000
            c.readTimeout = 30000
            c.doOutput = true
            c.setRequestProperty("content-type", "application/json")
            c.setRequestProperty("x-api-key", Prefs.aiKey.trim())
            c.setRequestProperty("anthropic-version", "2023-06-01")
            val body = JSONObject().put("model", Config.MODEL).put("max_tokens", maxTokens)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt))).toString()
            c.outputStream.use { it.write(body.toByteArray()) }
            if (c.responseCode != 200) return@withContext null
            JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("content").getJSONObject(0).getString("text").trim()
        } catch (e: Exception) { null }
    }

    /** Explains a sentence in simple English (and Hinglish when that style is on). */
    suspend fun explain(text: String): AiAnswer? {
        val size = if (Prefs.len == 1) "3 to 4 sentences" else "1 to 2 sentences"
        val hi = if (Prefs.style == 0) "the same explanation in simple Hinglish (Hindi written in Roman letters mixed with English)" else "an empty string"
        val prompt = "Explain the text below for an English learner. Reply with ONLY a JSON object like {\"en\": \"...\", \"hi\": \"...\"}.\n" +
            "\"en\": a simple English explanation in $size.\n\"hi\": $hi.\n\nText: ${text.take(600)}"
        val out = ask(prompt, 450) ?: return null
        val clean = out.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        return try { val j = JSONObject(clean); AiAnswer(j.optString("en"), j.optString("hi")) } catch (e: Exception) { AiAnswer(out, "") }
    }

    /** A short Hinglish meaning for a word that has an English definition. */
    suspend fun hinglish(word: String, definition: String): String? =
        ask("Give the meaning of the English word \"$word\" (definition: $definition) in simple Hinglish (Hindi written in Roman letters mixed with English). Reply with ONLY the Hinglish meaning, under 12 words.", 60)
}
