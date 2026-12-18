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
    const val VER = 2   // 2 = phrases, idioms, IPA and word forms
    var state by mutableIntStateOf(0)     // 0 not installed, 1 downloading, 2 installed, 3 failed
    var percent by mutableIntStateOf(0)
    var count by mutableIntStateOf(0)
    var error by mutableStateOf("")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val WORDNET_URLS = listOf(
        "https://raw.githubusercontent.com/nltk/nltk_data/gh-pages/packages/corpora/wordnet.zip",
        "https://github.com/nltk/nltk_data/raw/gh-pages/packages/corpora/wordnet.zip"
    )

    private val CMU_URLS = listOf("https://raw.githubusercontent.com/cmusphinx/cmudict/master/cmudict.dict")
    private val PARTICLES = setOf("up", "down", "out", "in", "off", "on", "over", "away", "back", "through", "along", "around", "about",
        "apart", "forward", "aside", "by", "across", "ahead", "at", "for", "into", "after", "with", "to")

    private fun phraseKind(p: String, w: String): String {
        val x = w.split(' ')
        return if (p == "verb" && ((x.size == 2 && x[1] in PARTICLES) || (x.size == 3 && x[1] in PARTICLES && x[2] in PARTICLES))) "phrasal verb" else "idiom"
    }

    private val ARPA = mapOf("AA" to "ɑ", "AE" to "æ", "AH" to "ə", "AO" to "ɔ", "AW" to "aʊ", "AY" to "aɪ", "B" to "b", "CH" to "tʃ", "D" to "d",
        "DH" to "ð", "EH" to "ɛ", "ER" to "ɝ", "EY" to "eɪ", "F" to "f", "G" to "ɡ", "HH" to "h", "IH" to "ɪ", "IY" to "i", "JH" to "dʒ", "K" to "k",
        "L" to "l", "M" to "m", "N" to "n", "NG" to "ŋ", "OW" to "oʊ", "OY" to "ɔɪ", "P" to "p", "R" to "ɹ", "S" to "s", "SH" to "ʃ", "T" to "t",
        "TH" to "θ", "UH" to "ʊ", "UW" to "u", "V" to "v", "W" to "w", "Y" to "j", "Z" to "z", "ZH" to "ʒ")
    private val VOWELS = setOf("AA", "AE", "AH", "AO", "AW", "AY", "EH", "ER", "EY", "IH", "IY", "OW", "OY", "UH", "UW")

    /** ARPAbet (CMUdict) to IPA. The stress mark goes before the consonants that start the stressed syllable. */
    private fun toIpa(ph: List<String>): String {
        val base = ph.map { it.trimEnd('0', '1', '2') }
        val st = ph.map { it.last() }
        val seg = base.indices.map { i ->
            val b = base[i]
            when {
                b == "AH" && st[i] == '0' -> "ə"
                b == "AH" -> "ʌ"
                b == "ER" && st[i] == '0' -> "ɚ"
                else -> ARPA[b]!!
            }
        }
        val mark = arrayOfNulls<String>(ph.size)
        for (i in ph.indices) {
            if (base[i] in VOWELS && (st[i] == '1' || st[i] == '2')) {
                var j = i
                while (j > 0 && base[j - 1] !in VOWELS && i - j < 3) j--
                if (mark[j] == null) mark[j] = if (st[i] == '1') "ˈ" else "ˌ"
            }
        }
        return seg.indices.joinToString("") { (mark[it] ?: "") + seg[it] }
    }

    private fun loadCmu(f: File): HashMap<String, String> {
        val m = HashMap<String, String>(140000)
        if (!f.exists()) return m
        f.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (line.isEmpty() || line.startsWith(";")) continue
                val t = line.substringBefore(" #").trim().split(' ')
                if (t.size < 2) continue
                val w = t[0]
                if (w.contains('(') || m.containsKey(w) || !w.all { it.isLetter() || it == '\'' }) continue
                try { m[w] = toIpa(t.drop(1)) } catch (e: Exception) { }
            }
        }
        return m
    }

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
                Prefs.packVer = VER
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
            try { download(CMU_URLS, File(work, "cmu.dict"), 56, 60) } catch (e: Exception) { }   // IPA is optional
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
        val per = HashMap<String, ArrayList<List<String>>>()
        val ipa = loadCmu(File(dir, "cmu.dict"))       // word -> one list of meanings per part of speech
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
                    val raw = t[0]
                    val multi = raw.contains('_')
                    if (multi) {
                        // phrasal verbs and idioms: multi-word verbs and adverbs only
                        if ((p != "verb" && p != "adv") || raw.count { it == '_' } > 3 || !raw.all { it.isLetter() || it == '_' || it == '-' || it == '\'' }) continue
                    } else if (!raw.all { it.isLetter() || it == '-' || it == '\'' }) continue
                    val word = raw.replace('_', ' ')
                    val label = if (multi) phraseKind(p, word) else p
                    val cnt = t[2].toIntOrNull() ?: continue
                    val ptr = t[3].toIntOrNull() ?: continue
                    val start = 4 + ptr + 2
                    val senses = ArrayList<String>()
                    for (i in start until minOf(t.size, start + cnt)) {
                        glosses[t[i]]?.let { senses.add(if (multi) it.replaceFirst("$p|", "$label|") else it) }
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
        val irreg = HashMap<String, ArrayList<String>>()
        val lemmas = ArrayList<String>()
        // Irregular forms (ran, mice, better ...) point to the same meanings as their base word.
        for (n in listOf("noun.exc", "verb.exc", "adj.exc", "adv.exc")) {
            val f = File(dir, n)
            if (!f.exists()) continue
            f.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val t = line.trim().split(' ')
                    if (t.size < 2) continue
                    val infl = t[0]
                    if (n == "verb.exc" && infl.all { it.isLetter() }) irreg.getOrPut(t[1]) { ArrayList() }.add(infl)
                    if (done.containsKey(infl) || !infl.all { it.isLetter() }) continue
                    val bn = t.drop(1).firstOrNull { done.containsKey(it) } ?: continue
                    done[infl] = done[bn]!!
                    lemmas.add("@F\t$infl\t$bn\t")
                }
            }
        }
        val formRows = ArrayList<String>()
        for ((b, l) in irreg) {
            if (!done.containsKey(b)) continue
            val f = l.filter { !it.endsWith("s") && !it.endsWith("ing") }.distinct().take(2)
            if (f.isNotEmpty()) formRows.add("@F\t$b\t$b\t" + f.joinToString(","))
        }
        val words = done.entries.asSequence().map { (w, s) -> w + "\t" + (ipa[w]?.let { "/$it/" } ?: "") + "\t" + s.joinToString("\t") }
        return words + lemmas.asSequence() + formRows.asSequence()
    }
}
