package com.rune.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Free online dictionary (dictionaryapi.dev, no key). Used only for words missing from the offline dictionary. */
object OnlineDict {
    suspend fun lookup(raw: String): Entry? = withContext(Dispatchers.IO) {
        for (v in Store.variants(raw).take(4)) {
            val e = fetch(v)
            if (e != null) return@withContext e
        }
        null
    }

    private fun fetch(w: String): Entry? = try {
        val c = URL("https://api.dictionaryapi.dev/api/v2/entries/en/" + URLEncoder.encode(w, "UTF-8")).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 8000
        if (c.responseCode != 200) null else parse(JSONArray(c.inputStream.bufferedReader().readText()))
    } catch (e: Exception) { null }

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
}
