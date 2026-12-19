package com.rune.app

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Handler
import android.os.Looper
import kotlin.reflect.KProperty

/** Handled (non-fatal) problems are stored like crashes, so Settings > About > Last Error can show them. */
object CrashNote {
    fun save(ctx: android.content.Context, what: String, e: Throwable) {
        try {
            ctx.getSharedPreferences("rune_crash", android.content.Context.MODE_PRIVATE).edit()
                .putString("last", "Handled: " + what + " at " + java.util.Date() + "\n" + android.util.Log.getStackTraceString(e).take(2500)).apply()
        } catch (x: Throwable) { }
    }
}

class RuneApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Remember the last crash so Settings > About can show it (there is no adb on the phone).
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                getSharedPreferences("rune_crash", MODE_PRIVATE).edit()
                    .putString("last", java.util.Date().toString() + " in " + t.name + "\n" + android.util.Log.getStackTraceString(e).take(3500)).commit()
            } catch (x: Throwable) { }
            previous?.uncaughtException(t, e)
        }
        Prefs.init(this)
        Store.init(this)
        Theme.appear = Prefs.appear
        Pack.refresh()
        Handler(Looper.getMainLooper()).post { Speaker.warm(this) }
    }
}

private class BoolPref(val k: String, val d: Boolean) {
    operator fun getValue(t: Any?, p: KProperty<*>) = Prefs.sp.getBoolean(k, d)
    operator fun setValue(t: Any?, p: KProperty<*>, v: Boolean) { Prefs.sp.edit().putBoolean(k, v).apply() }
}
private class IntPref(val k: String, val d: Int) {
    operator fun getValue(t: Any?, p: KProperty<*>) = Prefs.sp.getInt(k, d)
    operator fun setValue(t: Any?, p: KProperty<*>, v: Int) { Prefs.sp.edit().putInt(k, v).apply() }
}

private class StrPref(val k: String, val d: String) {
    operator fun getValue(t: Any?, p: KProperty<*>) = Prefs.sp.getString(k, d) ?: d
    operator fun setValue(t: Any?, p: KProperty<*>, v: String) { Prefs.sp.edit().putString(k, v).apply() }
}

/** Every user setting lives here (same names as the Settings screen). */
object Prefs {
    lateinit var sp: SharedPreferences
    fun init(c: Context) { sp = c.getSharedPreferences("rune", Context.MODE_PRIVATE) }

    var bubbleOn by BoolPref("bubbleOn", false)
    var appear by IntPref("appear", 0)        // 0 System, 1 Light, 2 Dark
    var snap by BoolPref("snap", true)        // Snap to Edge
    var autoHide by BoolPref("autoHide", true)
    var side by IntPref("side", 0)            // 0 Left, 1 Right
    var anim by IntPref("anim", 0)            // 0 Smooth, 1 Snappy, 2 Off
    var style by IntPref("style", 0)          // 0 Hinglish, 1 English Only
    var engDef by BoolPref("engDef", true)    // English Definition
    var example by BoolPref("example", true)  // Example Sentence
    var ai by BoolPref("ai", true)            // Online AI
    var len by IntPref("len", 0)              // 0 Short, 1 Detailed
    var accent by IntPref("accent", 0)        // 0 US, 1 UK
    var ipa by BoolPref("ipa", true)          // Show Phonetics
    var haptic by BoolPref("haptic", true)
    var boot by BoolPref("boot", false)       // Start at Boot
    var paste by BoolPref("paste", true)      // Paste Suggestion
    var bubbleSize by IntPref("bubbleSize", 1)   // expanded bubble height: 0 small, 1 medium, 2 large
    var autoDirect by BoolPref("autoDirect", false)   // Auto Mode: open the result without showing the Explain button
    var saveHistory by BoolPref("saveHistory", true)
    var historyCap by IntPref("historyCap", 500)
    var transparency by IntPref("transparency", 20)   // 0 solid frosted ... 100 very transparent (result windows)
    var autoMode by BoolPref("autoMode", false)       // Auto Mode switch (also needs the Accessibility service enabled)
    var onlineDict by BoolPref("onlineDict", true)    // look up words missing from the offline dictionary
    var aiKey by StrPref("aiKey", "")                 // your own AI API key (any supported provider), stored only on this phone
    var aiProvider by IntPref("aiProvider", 0)        // 0 Auto-detect from the key, otherwise Providers.all index + 1
    var aiModel by StrPref("aiModel", "")             // optional model name override
    var speakIpa by BoolPref("speakIpa", false)             // speaker reads the IPA (needs a speech engine that supports it)
    var packVer by IntPref("packVer", 0)              // format of the installed Dictionary Pack
    var textScale by IntPref("textScale", 1)          // result text size: 0 small, 1 default, 2 large, 3 extra
}

data class Sense(val pos: String, val en: String, val hi: String, val ex: String)
data class Entry(val word: String, val ipa: String, val senses: List<Sense>)
data class Item(val word: String, val en: String, val hi: String)
data class Rel(val key: String, val tag: String)

private class Db(private val ctx: Context) : SQLiteOpenHelper(ctx, "rune2.db", null, 4) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE dict(word TEXT PRIMARY KEY, ipa TEXT, senses TEXT) WITHOUT ROWID")
        db.execSQL("CREATE TABLE history(id INTEGER PRIMARY KEY AUTOINCREMENT, word TEXT, en TEXT, hi TEXT, src TEXT, ts INTEGER)")
        db.execSQL("CREATE TABLE packdict(word TEXT PRIMARY KEY, ipa TEXT, senses TEXT) WITHOUT ROWID")
        db.execSQL("CREATE TABLE saved(word TEXT PRIMARY KEY, en TEXT, hi TEXT, ts INTEGER)")
        db.execSQL("CREATE TABLE webdict(word TEXT PRIMARY KEY, ipa TEXT, senses TEXT) WITHOUT ROWID")
        db.execSQL("CREATE TABLE forms(w TEXT PRIMARY KEY, base TEXT, f TEXT) WITHOUT ROWID")
        db.beginTransaction()
        try {
            // dict.tsv: word <TAB> ipa <TAB> pos|english|hinglish|example [<TAB> more senses...]
            ctx.assets.open("dict.tsv").bufferedReader().useLines { lines ->
                lines.forEach { l ->
                    val p = l.split('\t')
                    if (p.size >= 3) {
                        val cv = ContentValues()
                        cv.put("word", p[0].lowercase()); cv.put("ipa", p[1])
                        cv.put("senses", p.drop(2).joinToString("\u001f"))
                        db.insert("dict", null, cv)
                    }
                }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {
        db.execSQL("CREATE TABLE IF NOT EXISTS packdict(word TEXT PRIMARY KEY, ipa TEXT, senses TEXT) WITHOUT ROWID")
        db.execSQL("CREATE TABLE IF NOT EXISTS webdict(word TEXT PRIMARY KEY, ipa TEXT, senses TEXT) WITHOUT ROWID")
        db.execSQL("CREATE TABLE IF NOT EXISTS forms(w TEXT PRIMARY KEY, base TEXT, f TEXT) WITHOUT ROWID")
    }
}

object Store {
    private lateinit var helper: Db
    private var appCtx: Context? = null
    fun init(c: Context) { appCtx = c.applicationContext; helper = Db(c.applicationContext) }
    private fun note(what: String, e: Throwable) { appCtx?.let { CrashNote.save(it, what, e) } }
    private val db get() = helper.writableDatabase

    /** Single words only. Sentences return null (Online AI comes later). */
    /** Spelling variants to try: the word itself, then simple plural / past / -ing forms. */
    fun variants(raw: String): List<String> {
        val w = raw.trim().trim { !it.isLetter() }.lowercase()
        if (w.isEmpty() || w.any { it.isWhitespace() }) return emptyList()
        return linkedSetOf(w, w.removeSuffix("s"), w.removeSuffix("es"), w.removeSuffix("ed"), w.removeSuffix("d"),
            w.removeSuffix("ing"), w.removeSuffix("ing") + "e", w.removeSuffix("ly"), w.removeSuffix("ies") + "y").filter { it.length > 1 }
    }

    /** Remember a word found online so it works offline next time. */
    fun cache(e: Entry) {
        val str = e.senses.joinToString("\u001f") { se ->
            listOf(se.pos, se.en, se.hi, se.ex).joinToString("|") { f -> f.replace("|", "/").replace("\t", " ").replace("\n", " ") }
        }
        val cv = ContentValues()
        cv.put("word", e.word); cv.put("ipa", e.ipa); cv.put("senses", str)
        db.insertWithOnConflict("webdict", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun fetch(c: String): Entry? {
        db.rawQuery("SELECT word,ipa,senses FROM dict WHERE word=? UNION ALL SELECT word,ipa,senses FROM webdict WHERE word=? UNION ALL SELECT word,ipa,senses FROM packdict WHERE word=? LIMIT 1", arrayOf(c, c, c)).use {
            if (it.moveToFirst()) {
                val senses = it.getString(2).split('\u001f').map { s ->
                    val f = s.split('|')
                    Sense(f.getOrElse(0) { "" }, f.getOrElse(1) { "" }, f.getOrElse(2) { "" }, f.getOrElse(3) { "" })
                }
                return Entry(it.getString(0), it.getString(1), senses)
            }
        }
        return null
    }

    /** Single words only. Sentences return null. */
    fun lookup(raw: String): Entry? {
        for (c in variants(raw)) fetch(c)?.let { return it }
        return null
    }

    /** A known phrasal verb or idiom looked up as a whole ("give up"). */
    fun lookupPhrase(raw: String): Entry? = try { lookupPhraseUnsafe(raw) } catch (e: Exception) { note("Store.lookupPhrase", e); null }

    private fun lookupPhraseUnsafe(raw: String): Entry? {
        val w = raw.trim().trim { !it.isLetter() }.lowercase().replace(Regex("\\s+"), " ")
        if (!w.contains(' ') || w.split(' ').size > 5) return null
        return fetch(w)
    }

    fun has(w: String): Boolean = db.rawQuery("SELECT 1 FROM dict WHERE word=? UNION ALL SELECT 1 FROM webdict WHERE word=? UNION ALL SELECT 1 FROM packdict WHERE word=? LIMIT 1", arrayOf(w, w, w)).use { it.moveToFirst() }

    /** "ran" -> "run". Words that are not an irregular form come back unchanged. */
    fun lemma(w: String): String = try {
        db.rawQuery("SELECT base FROM forms WHERE w=?", arrayOf(w.lowercase())).use { if (it.moveToFirst()) it.getString(0) else w.lowercase() }
    } catch (e: Exception) { note("Store.lemma", e); w.lowercase() }

    /** Irregular forms of a base verb ("broke", "broken"). Empty for regular verbs. */
    fun irregular(base: String): List<String> = try {
        db.rawQuery("SELECT f FROM forms WHERE w=? AND base=w", arrayOf(base)).use {
            if (it.moveToFirst()) it.getString(0).split(',').filter { s -> s.isNotBlank() } else emptyList()
        }
    } catch (e: Exception) { note("Store.irregular", e); emptyList() }

    /** Phrasal verbs and idioms that start with this word, plus its commonly confused partner. */
    fun related(word: String): List<Rel> = try { relatedUnsafe(word) } catch (e: Exception) { note("Store.related", e); emptyList() }

    private fun relatedUnsafe(word: String): List<Rel> {
        val b = lemma(word)
        val out = ArrayList<Rel>()
        db.rawQuery("SELECT word, senses FROM packdict WHERE word >= ? AND word < ? LIMIT 40", arrayOf("$b ", "$b!")).use {
            val ph = ArrayList<Rel>()
            val id = ArrayList<Rel>()
            while (it.moveToNext()) {
                val pos = it.getString(1).substringBefore('|')
                if (pos == "phrasal verb") ph.add(Rel(it.getString(0), "phrasal")) else if (pos == "idiom") id.add(Rel(it.getString(0), "idiom"))
            }
            out.addAll(ph.take(2))
            out.addAll(id.take(2))
        }
        Confused.partner(b)?.let { out.add(Rel(it, "confused")) }
        return out
    }

    /** As you type: phrasal verbs and idioms that start with what is typed. */
    fun suggest(q: String): List<Rel> = try { suggestUnsafe(q) } catch (e: Exception) { note("Store.suggest", e); emptyList() }

    private fun suggestUnsafe(q: String): List<Rel> {
        val p = q.trim().lowercase()
        if (p.length < 2 || p.length > 30 || !p.all { it.isLetter() || it == ' ' || it == '-' || it == '\'' }) return emptyList()
        val ph = ArrayList<Rel>()
        val id = ArrayList<Rel>()
        db.rawQuery("SELECT word, senses FROM packdict WHERE word >= ? AND word < ? AND instr(word, ' ') > 0 LIMIT 30", arrayOf(p, p + "\uffff")).use {
            while (it.moveToNext()) {
                val w = it.getString(0)
                if (w == p) continue
                val pos = it.getString(1).substringBefore('|')
                if (pos == "phrasal verb") ph.add(Rel(w, "phrasal")) else if (pos == "idiom") id.add(Rel(w, "idiom"))
            }
        }
        return (ph.take(3) + id.take(2)).take(4)
    }

    fun webCount(): Int = db.rawQuery("SELECT COUNT(*) FROM webdict", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    fun webClear() { db.execSQL("DELETE FROM webdict") }

    fun addHistory(word: String, e: Entry?, src: String) {
        if (!Prefs.saveHistory) return
        val s = e?.senses?.firstOrNull()
        val cv = ContentValues()
        cv.put("word", e?.word ?: word); cv.put("en", s?.en ?: ""); cv.put("hi", s?.hi ?: "")
        cv.put("src", src); cv.put("ts", System.currentTimeMillis())
        db.insert("history", null, cv)
        db.execSQL("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY id DESC LIMIT ?)", arrayOf<Any>(Prefs.historyCap))
    }

    fun history(limit: Int): List<Item> {
        val out = ArrayList<Item>()
        db.rawQuery("SELECT word,en,hi FROM history ORDER BY id DESC LIMIT ?", arrayOf(limit.toString())).use {
            while (it.moveToNext()) out.add(Item(it.getString(0), it.getString(1), it.getString(2)))
        }
        return out
    }

    fun clearHistory() { db.execSQL("DELETE FROM history") }

    fun isSaved(word: String): Boolean =
        db.rawQuery("SELECT 1 FROM saved WHERE word=?", arrayOf(word)).use { it.moveToFirst() }

    /** Returns true if the word is saved after the call. */
    fun toggleSaved(word: String, en: String, hi: String): Boolean {
        if (isSaved(word)) { db.execSQL("DELETE FROM saved WHERE word=?", arrayOf<Any>(word)); return false }
        val cv = ContentValues()
        cv.put("word", word); cv.put("en", en); cv.put("hi", hi); cv.put("ts", System.currentTimeMillis())
        db.insert("saved", null, cv)
        return true
    }

    fun saved(): List<Item> {
        val out = ArrayList<Item>()
        db.rawQuery("SELECT word,en,hi FROM saved ORDER BY word", null).use {
            while (it.moveToNext()) out.add(Item(it.getString(0), it.getString(1), it.getString(2)))
        }
        return out
    }

    // ---- Dictionary Pack (a bigger word list downloaded once, kept in its own table) ----
    fun packCount(): Int = db.rawQuery("SELECT COUNT(*) FROM packdict", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    fun packClear() { db.execSQL("DELETE FROM packdict"); db.execSQL("DELETE FROM forms") }
    fun packImport(lines: Sequence<String>) {
        val d = db
        d.beginTransaction()
        try {
            val st = d.compileStatement("INSERT OR REPLACE INTO packdict(word, ipa, senses) VALUES (?,?,?)")
            val fs = d.compileStatement("INSERT OR REPLACE INTO forms(w, base, f) VALUES (?,?,?)")
            lines.forEach { l ->
                val p = l.split('\t')
                if (p[0] == "@F" && p.size >= 4) {
                    fs.clearBindings()
                    fs.bindString(1, p[1]); fs.bindString(2, p[2]); fs.bindString(3, p[3])
                    fs.executeInsert()
                } else if (p.size >= 3) {
                    st.clearBindings()
                    st.bindString(1, p[0]); st.bindString(2, p[1]); st.bindString(3, p.drop(2).joinToString("\u001f"))
                    st.executeInsert()
                }
            }
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
    }
}
