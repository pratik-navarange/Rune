package com.rune.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Found = a definition. NotFound = the sources answered but have no such word. Failed = a network or server problem. */
sealed class DictResult {
    class Found(val entry: Entry) : DictResult()
    object NotFound : DictResult()
    object Failed : DictResult()
}

/**
 * Free online dictionaries, used only for words missing from the offline dictionary.
 * 1) dictionaryapi.dev  2) Wiktionary (covers rare words and compounds). Spelling variants are asked in parallel,
 * temporary errors (timeout, 429, 5xx) are retried once, and "no such word" is kept apart from "no connection".
 */
object OnlineDict {
    private val inflection = Regex("(?i)^(plural|simple past|past tense|past participle|present participle|third-person singular|comparative|superlative)\\b")

    suspend fun lookup(raw: String): DictResult = withContext(Dispatchers.IO) {
        val vs = Store.variants(raw).take(4)
        if (vs.isEmpty()) return@withContext DictResult.NotFound
        var failed = false

        val a = coroutineScope { vs.map { v -> async { fromDictionaryApi(v) } }.map { it.await() } }
        for (r in a) {
            if (r is DictResult.Found) return@withContext r
            if (r is DictResult.Failed) failed = true
        }

        val b = coroutineScope { vs.map { v -> async { fromWiktionary(v) } }.map { it.await() } }
        var firstFound: DictResult.Found? = null
        for (r in b) {
            if (r is DictResult.Found) {
                // Prefer a real meaning over "plural of ..." when another spelling variant has one.
                if (!inflection.containsMatchIn(r.entry.senses[0].en)) return@withContext r
                if (firstFound == null) firstFound = r
            }
            if (r is DictResult.Failed) failed = true
        }
        if (firstFound != null) return@withContext firstFound
        if (failed) DictResult.Failed else DictResult.NotFound
    }

    private fun enc(w: String) = URLEncoder.encode(w, "UTF-8")

    /** null = network failure (no answer at all). */
    private fun get(url: String): Pair<Int, String>? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 4000
        c.readTimeout = 6000
        c.setRequestProperty("User-Agent", "Rune/1.7.2 (Android dictionary app)")
        c.setRequestProperty("Accept", "application/json")
        val code = c.responseCode
        val body = (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        code to body
    } catch (e: Exception) { null }

    private suspend fun getRetry(url: String): Pair<Int, String>? {
        var r = get(url)
        if (r == null || r.first == 429 || r.first >= 500) { delay(600); r = get(url) }
        return r
    }

    private suspend fun fromDictionaryApi(w: String): DictResult {
        val r = getRetry("https://api.dictionaryapi.dev/api/v2/entries/en/" + enc(w)) ?: return DictResult.Failed
        if (r.first == 404) return DictResult.NotFound
        if (r.first != 200) return DictResult.Failed
        val e = try { parse(JSONArray(r.second)) } catch (ex: Exception) { null }
        return if (e != null) DictResult.Found(e) else DictResult.NotFound
    }

    private suspend fun fromWiktionary(w: String): DictResult {
        val r = getRetry("https://en.wiktionary.org/api/rest_v1/page/definition/" + enc(w)) ?: return DictResult.Failed
        if (r.first == 404) return DictResult.NotFound
        if (r.first != 200) return DictResult.Failed
        val e = try { parseWikt(w, JSONObject(r.second)) } catch (ex: Exception) { null }
        return if (e != null) DictResult.Found(e) else DictResult.NotFound
    }

    private fun parse(arr: JSONArray): Entry? {
        if (arr.length() == 0) return null
        val o = arr.getJSONObject(0)
        val word = o.optString("word")
        var ipa = o.optString("phonetic")
        val ph = o.optJSONArray("phonetics")
        if (ipa.isBlank() && ph != null) {
            for (i in 0 until ph.length()) {
                val t = ph.getJSONObject(i).optString("text")
                if (t.isNotBlank()) { ipa = t; break }
            }
        }
        val senses = ArrayList<Sense>()
        val ms = o.optJSONArray("meanings")
        if (ms != null) {
            for (i in 0 until ms.length()) {
                val m = ms.getJSONObject(i)
                val d = m.optJSONArray("definitions") ?: continue
                if (d.length() == 0) continue
                val first = d.getJSONObject(0)
                senses.add(Sense(m.optString("partOfSpeech"), first.optString("definition"), "", first.optString("example")))
                if (senses.size == 3) break
            }
        }
        return if (word.isBlank() || senses.isEmpty()) null else Entry(word.lowercase(), ipa, senses)
    }

    /** Wiktionary REST format: { "en": [ { partOfSpeech, definitions: [ { definition (html), parsedExamples: [ { example } ] } ] } ], ... } */
    private fun parseWikt(w: String, o: JSONObject): Entry? {
        val arr = o.optJSONArray("en") ?: return null
        val senses = ArrayList<Sense>()
        for (i in 0 until arr.length()) {
            val m = arr.getJSONObject(i)
            val defs = m.optJSONArray("definitions") ?: continue
            for (k in 0 until defs.length()) {
                val d = defs.getJSONObject(k)
                val text = clean(d.optString("definition"))
                if (text.isBlank()) continue
                var ex = ""
                val pe = d.optJSONArray("parsedExamples")
                if (pe != null && pe.length() > 0) ex = clean(pe.getJSONObject(0).optString("example"))
                senses.add(Sense(m.optString("partOfSpeech").lowercase(), text, "", ex))
                break
            }
            if (senses.size == 3) break
        }
        return if (senses.isEmpty()) null else Entry(w.lowercase(), "", senses)
    }

    private fun clean(s: String): String = s.replace(Regex("<[^>]*>"), "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
        .replace(Regex("\\s+"), " ").trim()
}
