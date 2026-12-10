package com.rune.app

import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AColor
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Entry point for the selection menu item "Rune" (PROCESS_TEXT). It only hands the text to the one shared
 * ResultWindow (an overlay) and closes itself, so results never stack as separate activity windows.
 */
class LookupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val t = (intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT_READONLY) ?: intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT))?.toString()
        ResultWindow.show(this, t, intent.getStringExtra("src"))
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }
}

/**
 * Compose normally shows Cut/Copy/Paste in an Android action mode, which does not exist in an overlay window.
 * This small replacement is drawn inside the result window instead (see LookupScreen).
 */
private class RuneToolbar : TextToolbar {
    var shown by mutableStateOf(false)
    var copy by mutableStateOf<(() -> Unit)?>(null)
    var paste by mutableStateOf<(() -> Unit)?>(null)
    var cut by mutableStateOf<(() -> Unit)?>(null)
    var all by mutableStateOf<(() -> Unit)?>(null)
    override val status: TextToolbarStatus get() = if (shown) TextToolbarStatus.Shown else TextToolbarStatus.Hidden
    override fun showMenu(rect: Rect, onCopyRequested: (() -> Unit)?, onPasteRequested: (() -> Unit)?, onCutRequested: (() -> Unit)?, onSelectAllRequested: (() -> Unit)?) {
        copy = onCopyRequested; paste = onPasteRequested; cut = onCutRequested; all = onSelectAllRequested
        shown = copy != null || paste != null || cut != null || all != null
    }
    override fun hide() { shown = false }
    fun items(): List<Pair<String, () -> Unit>> = listOfNotNull(
        paste?.let { "Paste" to it }, copy?.let { "Copy" to it }, cut?.let { "Cut" to it }, all?.let { "Select all" to it }
    )
}

@Composable
fun LookupScreen(initial: String?, clip: String?, source: String? = null, maxResultDp: Int = 100000, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val focusManager = LocalFocusManager.current
    // Hide the keyboard once a search starts so a long answer is never covered by it.
    val dismissKeyboard = {
        focusManager.clearFocus()
        try { ctx.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0) } catch (e: Exception) { }
    }
    var shown by remember { mutableStateOf(initial) }
    var text by remember { mutableStateOf("") }
    var clipUsed by remember { mutableStateOf(false) }
    val tb = remember { RuneToolbar() }
    // The clipboard can only be read while this window has focus, so try again whenever focus arrives and for a moment after opening.
    var clipText by remember { mutableStateOf(clip) }
    fun readClip() {
        if (initial != null || clipText != null || !Prefs.paste) return
        try {
            val c = ctx.getSystemService(ClipboardManager::class.java).primaryClip
            val t = if (c != null && c.itemCount > 0) c.getItemAt(0).text?.toString()?.trim() else null
            if (!t.isNullOrEmpty() && t.length <= 200) clipText = t
        } catch (e: Exception) { }
    }
    if (initial == null && Prefs.paste) {
        DisposableEffect(view) {
            val l = ViewTreeObserver.OnWindowFocusChangeListener { f -> if (f) readClip() }
            view.viewTreeObserver.addOnWindowFocusChangeListener(l)
            onDispose { try { view.viewTreeObserver.removeOnWindowFocusChangeListener(l) } catch (e: Exception) { } }
        }
        LaunchedEffect(Unit) {
            repeat(12) { readClip(); if (clipText != null) return@LaunchedEffect; delay(250) }
        }
    }
    val offline = remember(shown) { shown?.let { Store.lookup(it) } }
    val sentence = shown?.trim()?.contains(' ') == true
    var online by remember(shown) { mutableStateOf<Entry?>(null) }
    var lookingUp by remember(shown) { mutableStateOf(false) }
    var lookupFailed by remember(shown) { mutableStateOf(false) }
    val entry = offline ?: online
    var saved by remember(shown, entry?.word) { mutableStateOf(shown?.let { Store.isSaved(entry?.word ?: it.lowercase().take(80)) } ?: false) }
    var aiAns by remember(shown) { mutableStateOf<AiAnswer?>(null) }
    var aiLoading by remember(shown) { mutableStateOf(false) }
    var aiFailed by remember(shown) { mutableStateOf(false) }

    // History, plus online dictionary lookup (and a Hinglish line from AI) for words the offline dictionary lacks.
    LaunchedEffect(shown) {
        val w = shown ?: return@LaunchedEffect
        val src = source ?: if (initial != null) "select" else "type"
        if (offline != null || sentence || !Prefs.onlineDict) {
            withContext(Dispatchers.IO) { Store.addHistory(w, offline, src) }
        } else {
            lookingUp = true
            val r = OnlineDict.lookup(w)
            lookingUp = false
            if (r == null) {
                lookupFailed = true
                withContext(Dispatchers.IO) { Store.addHistory(w, null, src) }
            } else {
                online = r
                var fin = r
                if (Prefs.style == 0 && Prefs.ai && Ai.ready) {
                    val hi = Ai.hinglish(r.word, r.senses[0].en)
                    if (!hi.isNullOrBlank()) {
                        fin = Entry(r.word, r.ipa, listOf(r.senses[0].copy(hi = hi)) + r.senses.drop(1))
                        online = fin
                    }
                }
                withContext(Dispatchers.IO) { Store.cache(fin); Store.addHistory(w, fin, src) }
            }
        }
    }
    LaunchedEffect(shown) {
        val w = shown
        if (w != null && sentence && Prefs.ai && Ai.ready) {
            aiLoading = true
            val r = Ai.explain(w)
            aiLoading = false
            if (r == null || r.en.isBlank()) aiFailed = true else aiAns = r
        }
    }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(550); onClose() } }
    val focus = remember { FocusRequester() }
    val scroll = remember(shown) { ScrollState(0) }
    LaunchedEffect(Unit) { if (initial == null) { delay(150); focus.requestFocus() } }

    CompositionLocalProvider(LocalTextToolbar provides tb) {
    Column(Modifier.fillMaxWidth()) {
        if (initial == null) {
            val t = Prefs.transparency / 100f
            val fill = if (LocalDark.current) Color(0x3D767680) else Color.White.copy(alpha = 0.55f - 0.35f * t)
            Box(
                Modifier.fillMaxWidth().padding(10.dp).clip(RoundedCornerShape(21.dp))
                    .background(fill)
                    .border(1.dp, Color.White.copy(alpha = if (LocalDark.current) 0.1f else 0.7f), RoundedCornerShape(21.dp))
                    .padding(horizontal = 14.dp, vertical = 11.dp)
            ) {
                if (text.isEmpty()) T("Word or Sentence", 15, c = Muted())
                BasicTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    textStyle = TextStyle(color = Ink(), fontSize = 15.sp, fontFamily = RuneFont),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { if (text.isNotBlank()) { shown = text.trim(); dismissKeyboard() } }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                )
            }
            if (tb.shown) {
                Row(Modifier.padding(start = 10.dp, bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(fill)) {
                    tb.items().forEach { (label, act) ->
                        Box(Modifier.tap { act(); tb.hide() }.padding(horizontal = 12.dp, vertical = 6.dp)) { T(label, 13, FontWeight.SemiBold, Blue()) }
                    }
                }
            }
            val cl = clipText
            if (cl != null && !clipUsed && text.isEmpty() && shown == null) {
                Box(
                    Modifier.padding(start = 10.dp, bottom = 8.dp).clip(RoundedCornerShape(14.dp))
                        .background(fill)
                        .tap { text = cl; shown = cl; clipUsed = true; dismissKeyboard() }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) { T("Paste \u201C${if (cl.length > 32) cl.take(32) + "\u2026" else cl}\u201D", 13, FontWeight.SemiBold, Blue()) }
            }
        }
        shown?.let { w ->
          Box(Modifier.heightIn(max = maxResultDp.dp).verticalScroll(scroll)) {
            val note = when {
                sentence && !Prefs.ai -> "Online AI is turned off. You can turn it on in Settings."
                sentence && !Ai.ready -> "Add your API key in Settings to explain sentences."
                sentence && aiFailed -> Ai.lastError.ifBlank { "Could not reach the AI service. Check your internet connection and API key." }
                sentence -> ""
                !Prefs.onlineDict -> "No offline definition found."
                lookupFailed -> "No definition found. Check your internet connection."
                else -> ""
            }
            val a = aiAns
            ResultContent(
                word = w, entry = entry, note = note, saved = saved,
                onSpeak = { Speaker.say(ctx, entry?.word ?: w) },
                onSave = { i ->
                    val s = entry?.senses?.getOrNull(i)
                    saved = Store.toggleSaved(entry?.word ?: w.lowercase().take(80), s?.en ?: a?.en ?: "", s?.hi ?: a?.hi ?: "")
                },
                onCopy = { i ->
                    val s = entry?.senses?.getOrNull(i)
                    val t = when {
                        entry != null && s != null -> "${entry.word}: ${s.en} ${s.hi}".trim()
                        a != null -> "$w\n${a.en}\n${a.hi}".trim()
                        else -> w
                    }
                    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Rune", t))
                    copied = true
                },
                copied = copied, sentence = sentence, ai = a, loading = if (sentence) aiLoading else lookingUp
            )
          }
        }
    }
    }
}
