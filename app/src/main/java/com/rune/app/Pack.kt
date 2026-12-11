package com.rune.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * The full offline dictionary. No laptop and no hosting needed: the phone downloads Princeton WordNet (about 10 MB, free)
 * from the public NLTK data repository and builds the dictionary itself (about 85,000 single words with definitions and examples).
 * If Config.PACK_URL is set, that file is used instead (see tools/README.md).
 * WordNet 3.0 (c) Princeton University, https://wordnet.princeton.edu/license-and-commercial-use
 */
object Pack {
    var state by mutableIntStateOf(0)     // 0 not installed, 1 downloading, 2 installed, 3 failed
    var percent by mutableIntStateOf(0)
    var count by mutableIntStateOf(0)
    var error by mutableStateOf("")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val WORDNET_URLS = listOf(
        "https://raw.githubusercontent.com/nltk/nltk_data/gh-pages/packages/corpora/wordnet.zip",
        "https://github.com/nltk/nltk_data/raw/gh-pages/packages/corpora/wordnet.zip"
    )

    fun refresh() { count = Store.packCount(); state = if (count > 0) 2 else 0 }
    fun remove() { Store.packClear(); refresh() }

    fun start(ctx: Context) {
        if (state == 1) return
        val dir = ctx.applicationContext.cacheDir
        state = 1
        percent = 0
        error = ""
        scope.launch {
            try {
                if (Config.PACK_URL.isNotBlank()) fromPackUrl(dir) else fromWordNet(dir)
                refresh()
                if (count == 0) throw IllegalStateException("the dictionary file had no words")
            } catch (e: Exception) {
                error = (e.message ?: e.javaClass.simpleName).take(90)
                state = 3
            }
        }
    }

    /** Tries each link (twice each). Throws with the last reason when none works. */
    private fun download(urls: List<String>, dest: File, lo: Int, hi: Int) {
        var last = "no link"
        for (u in urls) {
            for (attempt in 1..2) {
                try {
                    val c = URL(u).openConnection() as HttpURLConnection
                    c.connectTimeout = 15000
                    c.readTimeout = 30000
                    c.setRequestProperty("User-Agent", "Rune/1.7.3 (Android dictionary app)")
                    if (c.responseCode != 200) { last = "HTTP " + c.responseCode; c.disconnect(); break }
                    val total = c.contentLengthLong
                    c.inputStream.use { ins ->
                        dest.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = ins.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (total > 0) percent = lo + (done * (hi - lo) / total).toInt()
                            }
                        }
                    }
                    c.disconnect()
                    return
                } catch (e: Exception) {
                    last = e.message ?: e.javaClass.simpleName
                    try { Thread.sleep(800) } catch (ie: InterruptedException) { }
                }
            }
        }
        throw IllegalStateException(last)
    }

    private fun fromPackUrl(dir: File) {
        val tmp = File(dir, "pack.tsv.gz")
        try {
            download(listOf(Config.PACK_URL), tmp, 0, 90)
            percent = 92
            GZIPInputStream(tmp.inputStream()).bufferedReader().useLines { Store.packImport(it) }
        } finally { tmp.delete() }
    }

    private fun fromWordNet(dir: File) {
        val zip = File(dir, "wordnet.zip")
        val work = File(dir, "wn")
        work.deleteRecursively()
        work.mkdirs()
        try {
            download(WORDNET_URLS, zip, 0, 55)
            val want = setOf("data.noun", "data.verb", "data.adj", "data.adv", "index.noun", "index.verb", "index.adj", "index.adv",
                "noun.exc", "verb.exc", "adj.exc", "adv.exc")
            ZipInputStream(zip.inputStream().buffered()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val n = e.name.substringAfterLast('/')
                    if (!e.isDirectory && n in want) File(work, n).outputStream().use { o -> z.copyTo(o) }
                }
            }
            percent = 60
            val rows = buildRows(work)
            percent = 85
            Store.packImport(rows)
            percent = 99
        } finally {
            zip.delete()
            work.deleteRecursively()
        }
    }

    private fun fix(s: String) = s.replace("|", "/").replace("\t", " ").replace("\n", " ")

    /**
     * WordNet files: data.<pos> has one line per meaning ("offset ... | definition; "example""),
     * index.<pos> lists, per word, the meanings of that word from most to least common. Rows are "word TAB ipa TAB pos|en|hi|example ...".
     */
    private fun buildRows(dir: File): Sequence<String> {
        val parts = listOf("noun", "verb", "adj", "adv")
        val per = HashMap<String, ArrayList<List<String>>>()       // word -> one list of meanings per part of speech
        for (p in parts) {
            val glosses = HashMap<String, String>(130000)
            File(dir, "data.$p").bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.isEmpty() || line[0] == ' ') continue
                    val bar = line.indexOf(" | ")
                    if (bar < 0) continue
                    val off = line.substring(0, bar).substringBefore(' ')
                    val gloss = line.substring(bar + 3).trim()
                    val q = gloss.indexOf("; \"")
                    val def = (if (q < 0) gloss else gloss.substring(0, q)).trim()
                    val ex = if (q < 0) "" else gloss.substring(q + 3).substringBefore('"')
                    if (def.isEmpty()) continue
                    glosses[off] = p + "|" + fix(def.replaceFirstChar { it.uppercase() }) + "||" + fix(ex)
                }
            }
            File(dir, "index.$p").bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.isEmpty() || line[0] == ' ') continue
                    val t = line.trimEnd().split(' ')
                    if (t.size < 7) continue
                    val word = t[0]
                    if (!word.all { it.isLetter() || it == '-' || it == '\'' }) continue      // single words only
                    val cnt = t[2].toIntOrNull() ?: continue
                    val ptr = t[3].toIntOrNull() ?: continue
                    val start = 4 + ptr + 2
                    val senses = ArrayList<String>()
                    for (i in start until minOf(t.size, start + cnt)) {
                        glosses[t[i]]?.let { senses.add(it) }
                        if (senses.size == 3) break
                    }
                    if (senses.isNotEmpty()) per.getOrPut(word) { ArrayList() }.add(senses)
                }
            }
        }
        // Up to 3 meanings per word: the commonest meaning of each part of speech first, then more of the first one.
        val done = HashMap<String, List<String>>(per.size * 2)
        for ((word, groups) in per) {
            val s = ArrayList<String>()
            for (g in groups) if (s.size < 3) s.add(g[0])
            for (g in groups) for (k in 1 until g.size) if (s.size < 3) s.add(g[k])
            done[word] = s
        }
        // Irregular forms (ran, mice, better ...) point to the same meanings as their base word.
        for (n in listOf("noun.exc", "verb.exc", "adj.exc", "adv.exc")) {
            val f = File(dir, n)
            if (!f.exists()) continue
            f.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val t = line.trim().split(' ')
                    if (t.size < 2) continue
                    val infl = t[0]
                    if (done.containsKey(infl) || !infl.all { it.isLetter() }) continue
                    val bs = t.drop(1).firstNotNullOfOrNull { done[it] } ?: continue
                    done[infl] = bs
                }
            }
        }
        return done.entries.asSequence().map { (w, s) -> w + "\t\t" + s.joinToString("\t") }
    }
}
