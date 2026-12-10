package com.rune.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AiAnswer(val en: String, val hi: String)

/** kind: 0 = Anthropic Messages API, 1 = Google Gemini generateContent, 2 = OpenAI-compatible chat completions. */
class Provider(val name: String, val kind: Int, val base: String, val model: String)

object Providers {
    /** Order matters: Prefs.aiProvider stores index + 1 (0 means Auto). */
    val all = listOf(
        Provider("Claude", 0, "https://api.anthropic.com/v1", Config.MODEL),
        Provider("Gemini", 1, "https://generativelanguage.googleapis.com/v1beta", "gemini-flash-lite-latest"),
        Provider("Grok", 2, "https://api.x.ai/v1", "grok-4-1-fast-non-reasoning"),
        Provider("OpenAI", 2, "https://api.openai.com/v1", "gpt-5-mini"),
        Provider("Groq", 2, "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
        Provider("OpenRouter", 2, "https://openrouter.ai/api/v1", "openrouter/auto"),
        Provider("DeepSeek", 2, "https://api.deepseek.com/v1", "deepseek-chat"),
        Provider("Mistral", 2, "https://api.mistral.ai/v1", "mistral-small-latest")
    )

    /** Guess the provider from the key's prefix. Keys without a known prefix need a manual choice in Settings. */
    fun detect(key: String): Provider? {
        val k = key.trim()
        return when {
            k.startsWith("sk-ant-") -> all[0]
            k.startsWith("AIza") -> all[1]
            k.startsWith("xai-") -> all[2]
            k.startsWith("gsk_") -> all[4]
            k.startsWith("sk-or-") -> all[5]
            k.startsWith("sk-") -> all[3]
            else -> null
        }
    }

    fun current(): Provider? {
        val i = Prefs.aiProvider
        return if (i in 1..all.size) all[i - 1] else detect(Prefs.aiKey)
    }
}

/**
 * Online AI uses YOUR own API key (Settings > Dictionary & AI > API Key), stored only on this phone.
 * Works with Claude, Gemini, Grok, OpenAI, Groq, OpenRouter, DeepSeek and Mistral keys.
 * Only the selected text is sent. Nothing is stored by Rune.
 */
object Ai {
    val ready: Boolean get() = Prefs.aiKey.isNotBlank()

    /** Short reason of the last failed request, shown in the result window. */
    @Volatile var lastError: String = ""

    /** Models picked automatically when the default name is rejected by the provider (kept until the app restarts). */
    private val auto = HashMap<String, String>()

    fun label(): String = if (!ready) "Not set" else Providers.current()?.name ?: "Unknown"

    private fun http(url: String, method: String, headers: Map<String, String>, body: String?): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 8000
        c.readTimeout = 30000
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
        val code = c.responseCode
        val s = (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.readText() ?: ""
        return code to s
    }

    private fun authHeaders(p: Provider, key: String): Map<String, String> = when (p.kind) {
        0 -> mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01")
        1 -> mapOf("x-goog-api-key" to key)
        else -> mapOf("Authorization" to "Bearer $key")
    }

    private fun call(p: Provider, key: String, model: String, prompt: String, maxTokens: Int): Pair<Int, String> {
        val h = authHeaders(p, key) + ("content-type" to "application/json")
        return when (p.kind) {
            0 -> http(p.base + "/messages", "POST", h, JSONObject().put("model", model).put("max_tokens", maxTokens)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt))).toString())
            1 -> http(p.base + "/models/$model:generateContent", "POST", h, JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                .put("generationConfig", JSONObject().put("maxOutputTokens", maxOf(maxTokens, 1500))).toString())
            // No token limit field on purpose: its name differs between providers and models. The prompt asks for short answers.
            else -> http(p.base + "/chat/completions", "POST", h, JSONObject().put("model", model)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt))).toString())
        }
    }

    private fun parse(p: Provider, body: String): String? = try {
        val j = JSONObject(body)
        when (p.kind) {
            0 -> j.getJSONArray("content").getJSONObject(0).getString("text")
            1 -> {
                val parts = j.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }
            }
            else -> j.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
        }.trim().ifEmpty { null }
    } catch (e: Exception) { null }

    private fun describe(p: Provider, r: Pair<Int, String>): String {
        val msg = try {
            val e = JSONObject(r.second).opt("error")
            if (e is JSONObject) e.optString("message") else (e?.toString() ?: "")
        } catch (e: Exception) { r.second }
        return "${p.name} error ${r.first}: ${msg.replace('\n', ' ').take(110)}".trim()
    }

    /** Asks the provider which models the key can use and picks a fast text model. Only used when the default name is rejected. */
    private fun pickModel(p: Provider, key: String): String? {
        val r = try { http(if (p.kind == 1) p.base + "/models?pageSize=200" else p.base + "/models", "GET", authHeaders(p, key), null) } catch (e: Exception) { return null }
        if (r.first != 200) return null
        val ids = ArrayList<String>()
        try {
            val j = JSONObject(r.second)
            val arr = if (p.kind == 1) j.getJSONArray("models") else j.getJSONArray("data")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (p.kind == 1) {
                    val m = o.optJSONArray("supportedGenerationMethods") ?: continue
                    if ((0 until m.length()).any { m.getString(it) == "generateContent" }) ids.add(o.optString("name").removePrefix("models/"))
                } else ids.add(o.optString("id"))
            }
        } catch (e: Exception) { return null }
        val junk = Regex("embed|image|imagine|audio|tts|whisper|realtime|moderation|transcribe|search|vision|video|guard|live|robotics|computer|dall|ocr|gemma|learnlm|aqa")
        var good = ids.filter { it.isNotBlank() && !junk.containsMatchIn(it.lowercase()) }
        val stable = good.filter { !Regex("preview|exp").containsMatchIn(it.lowercase()) }
        if (stable.isNotEmpty()) good = stable
        val fast = good.filter { Regex("mini|fast|flash|lite|small|instant|haiku|nano").containsMatchIn(it.lowercase()) }
        return (fast.ifEmpty { good }).sortedDescending().firstOrNull()
    }

    private suspend fun ask(prompt: String, maxTokens: Int): String? = withContext(Dispatchers.IO) {
        lastError = ""
        val key = Prefs.aiKey.trim()
        val p = Providers.current()
        if (p == null) { lastError = "Choose your AI provider in Settings > API Key."; return@withContext null }
        try {
            val override = Prefs.aiModel.trim()
            var model = override.ifEmpty { auto[p.name] ?: p.model }
            var r = call(p, key, model, prompt, maxTokens)
            if (r.first != 200 && override.isEmpty() && (r.first == 404 || r.first == 400) && r.second.contains("model", ignoreCase = true)) {
                val alt = pickModel(p, key)
                if (alt != null && alt != model) { auto[p.name] = alt; model = alt; r = call(p, key, model, prompt, maxTokens) }
            }
            if (r.first != 200) { lastError = describe(p, r); return@withContext null }
            parse(p, r.second) ?: run { lastError = "${p.name} sent an empty reply."; null }
        } catch (e: Exception) {
            lastError = "No connection to ${p.name}."
            null
        }
    }

    /** Explains a sentence in simple English (and Hinglish when that style is on). */
    suspend fun explain(text: String): AiAnswer? {
        val size = if (Prefs.len == 1) "3 to 4 sentences" else "1 to 2 sentences"
        val hi = if (Prefs.style == 0) "the same explanation in simple Hinglish (Hindi written in Roman letters mixed with English)" else "an empty string"
        val prompt = "Explain the text below for an English learner. Reply with ONLY a JSON object like {\"en\": \"...\", \"hi\": \"...\"}.\n" +
            "\"en\": a simple English explanation in $size.\n\"hi\": $hi.\n\nText: ${text.take(600)}"
        val out = ask(prompt, 450) ?: return null
        val s = out.indexOf('{')
        val e = out.lastIndexOf('}')
        val clean = if (s >= 0 && e > s) out.substring(s, e + 1) else out
        return try { val j = JSONObject(clean); AiAnswer(j.optString("en"), j.optString("hi")) } catch (ex: Exception) { AiAnswer(out, "") }
    }

    /** A short Hinglish meaning for a word that has an English definition. */
    suspend fun hinglish(word: String, definition: String): String? =
        ask("Give the meaning of the English word \"$word\" (definition: $definition) in simple Hinglish (Hindi written in Roman letters mixed with English). Reply with ONLY the Hinglish meaning, under 12 words.", 60)
}
