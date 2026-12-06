package com.rune.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AiAnswer(val en: String, val hi: String)

/** Sends only the selected text to your own server. Nothing is stored on the phone or the server. */
object Ai {
    val ready: Boolean get() = Config.AI_URL.isNotBlank()

    suspend fun explain(text: String): AiAnswer? = withContext(Dispatchers.IO) {
        try {
            val c = URL(Config.AI_URL).openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 8000
            c.readTimeout = 25000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("X-Rune-Key", Config.AI_KEY)
            val body = JSONObject().put("text", text.take(600))
                .put("length", if (Prefs.len == 1) "detailed" else "short")
                .put("hinglish", Prefs.style == 0).toString()
            c.outputStream.use { it.write(body.toByteArray()) }
            if (c.responseCode != 200) return@withContext null
            val j = JSONObject(c.inputStream.bufferedReader().readText())
            AiAnswer(j.optString("en"), j.optString("hi"))
        } catch (e: Exception) { null }
    }
}
