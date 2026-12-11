package com.rune.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color as AColor
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Selection-menu entry (ACTION_PROCESS_TEXT) and fallback window when "Display over apps" is not granted.
 * When overlay permission IS granted, forwards straight to ResultWindow (overlay) and removes its own task
 * immediately before drawing a frame, so Recents never sees a Rune task.
 */
class LookupActivity : ComponentActivity() {
    companion object { @Volatile var current: LookupActivity? = null }

    private var sel by mutableStateOf<String?>(null)
    private var src by mutableStateOf<String?>(null)
    private var rid by mutableIntStateOf(0)
    private var maxDp by mutableIntStateOf(100000)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Settings.canDrawOverlays(this)) {
            val t = extractText(intent)
            val s = intent.getStringExtra("src") ?: "select"
            finishAndRemoveTask()
            @Suppress("DEPRECATION") overridePendingTransition(0, 0)
            if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
            Handler(Looper.getMainLooper()).postDelayed({ ResultWindow.show(applicationContext, t, s) }, 40)
            return
        }

        val old = current
        current = this
        if (old != null && old !== this) old.finish()
        setFinishOnTouchOutside(true)
        if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        handle(intent)
        setContent {
            CompositionLocalProvider(LocalDark provides isDark()) {
                key(rid) {
                    Box(Modifier.fillMaxWidth().resultGlass(26.dp, Prefs.transparency)) {
                        LookupScreen(sel, null, src, maxDp) { finish() }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        hidden = false
        window.decorView.animate().cancel()
        window.decorView.visibility = View.VISIBLE
        window.decorView.alpha = 1f
        handle(intent)
    }

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }

    private var hidden = false
    private var wasTop = false
    private var hadFocus = false

    private fun hideSoft() {
        if (hidden || isFinishing) return
        hidden = true
        window.decorView.animate().cancel()
        window.decorView.alpha = 0f
        window.decorView.visibility = View.INVISIBLE
    }

    private fun showAgain() {
        if (!hidden || isFinishing) return
        hidden = false
        window.decorView.animate().cancel()
        window.decorView.visibility = View.VISIBLE
        window.decorView.alpha = 1f
    }

    override fun onUserLeaveHint() { super.onUserLeaveHint(); hideSoft() }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (isTopResumedActivity) { wasTop = true; showAgain() } else if (wasTop) hideSoft()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) { hadFocus = true; showAgain() } else if (hadFocus) hideSoft()
    }

    override fun onPause() {
        super.onPause()
        if (!isChangingConfigurations) hideSoft()
    }

    override fun onResume() {
        super.onResume()
        showAgain()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !isFinishing) {
            finishAndRemoveTask()
            @Suppress("DEPRECATION") overridePendingTransition(0, 0)
        }
    }

    private fun extractText(i: Intent): String? =
        (i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT_READONLY) ?: i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT))
            ?.toString()?.trim()?.takeIf { it.isNotEmpty() }

    private fun handle(i: Intent) {
        val t = extractText(i)
        sel = t
        src = i.getStringExtra("src")
        rid++
        setupWindow(t == null)
    }

    private fun setupWindow(typeMode: Boolean) {
        val dm = resources.displayMetrics
        val d = dm.density
        window.setBackgroundDrawable(ColorDrawable(AColor.TRANSPARENT))
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setLayout((dm.widthPixels - 32 * d).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        window.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        val lp = window.attributes
        lp.y = (96 * d).toInt()
        lp.softInputMode = (if (typeMode) WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE else WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN) or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        window.attributes = lp
        maxDp = ((dm.heightPixels - lp.y) / d - 48 - (if (typeMode) 70 else 0)).toInt().coerceAtLeast(160)
    }
}

@Composable
internal fun LookupScreen(
    initial: String?,
    clip: String?,
    source: String? = null,
    maxResultDp: Int = 100000,
    overlayToolbar: RuneTextToolbar? = null,
    onFieldFocus: ((Boolean) -> Unit)? = null,
    onClose: () -> Unit
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val focusManager = LocalFocusManager.current
    val dismissKeyboard = {
        focusManager.clearFocus()
        onFieldFocus?.invoke(false)
        try { ctx.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0) } catch (_: Exception) { }
    }
    var shown by remember { mutableStateOf(initial) }
    LaunchedEffect(Unit) { Speaker.warm(ctx) }
    var text by remember { mutableStateOf("") }
    val offline = remember(shown) { shown?.let { Store.lookup(it) } }
    val sentence = shown?.trim()?.contains(' ') == true
    var online by remember(shown) { mutableStateOf<Entry?>(null) }
    var lookingUp by remember(shown) { mutableStateOf(false) }
    var lookupFailed by remember(shown) { mutableStateOf(false) }
    var netFailed by remember(shown) { mutableStateOf(false) }
    val entry = online ?: offline
    var saved by remember(shown, entry?.word) { mutableStateOf(shown?.let { Store.isSaved(entry?.word ?: it.lowercase().take(80)) } ?: false) }
    var aiAns by remember(shown) { mutableStateOf<AiAnswer?>(null) }
    var aiLoading by remember(shown) { mutableStateOf(false) }
    var aiFailed by remember(shown) { mutableStateOf(false) }

    LaunchedEffect(shown) {
        val w = shown ?: return@LaunchedEffect
        val src = source ?: if (initial != null) "select" else "type"
        if (offline != null || sentence || !Prefs.onlineDict) {
            var shownEntry = offline
            if (offline != null && !sentence && Prefs.style == 0 && Prefs.ai && Ai.ready && offline.senses[0].hi.isBlank()) {
                val hi = Ai.hinglish(offline.word, offline.senses[0].en)
                if (!hi.isNullOrBlank()) {
                    val fin = Entry(offline.word, offline.ipa, listOf(offline.senses[0].copy(hi = hi)) + offline.senses.drop(1))
                    online = fin
                    shownEntry = fin
                    withContext(Dispatchers.IO) { Store.cache(fin) }
                }
            }
            withContext(Dispatchers.IO) { Store.addHistory(w, shownEntry, src) }
        } else {
            lookingUp = true
            val res = OnlineDict.lookup(w)
            var r: Entry? = (res as? DictResult.Found)?.entry
            val fromAi = r == null
            if (r == null && Prefs.ai && Ai.ready) r = Ai.define(w)
            lookingUp = false
            if (r == null) {
                netFailed = res is DictResult.Failed
                lookupFailed = true
                withContext(Dispatchers.IO) { Store.addHistory(w, null, src) }
            } else {
                online = r
                var fin: Entry = r
                if (Prefs.style == 0 && Prefs.ai && Ai.ready && r.senses[0].hi.isBlank()) {
                    val hi = Ai.hinglish(r.word, r.senses[0].en)
                    if (!hi.isNullOrBlank()) {
                        fin = Entry(r.word, r.ipa, listOf(r.senses[0].copy(hi = hi)) + r.senses.drop(1))
                        online = fin
                    }
                }
                withContext(Dispatchers.IO) { if (!fromAi) Store.cache(fin); Store.addHistory(w, fin, src) }
            }
        }
    }
    LaunchedEffect(shown) {
        val w = shown
        if (w != null && sentence && Prefs.ai && Ai.ready) {
            aiLoading = true
            coroutineScope {
                val hiJob = if (Prefs.style == 0) async { Ai.explainHi(w) } else null
                val en = Ai.explainEn(w)
                if (en.isNullOrBlank()) {
                    hiJob?.cancel()
                    aiLoading = false
                    aiFailed = true
                } else {
                    aiAns = AiAnswer(en, "")
                    aiLoading = false
                    val hi = hiJob?.await()
                    if (!hi.isNullOrBlank()) aiAns = AiAnswer(en, hi)
                }
            }
        }
    }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(550); onClose() } }
    val focus = remember { FocusRequester() }
    val scroll = remember(shown) { ScrollState(0) }
    LaunchedEffect(Unit) { if (initial == null) { delay(150); focus.requestFocus() } }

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
                    value = text,
                    onValueChange = { text = it; overlayToolbar?.hide() },
                    singleLine = true,
                    textStyle = TextStyle(color = Ink(), fontSize = 15.sp, fontFamily = RuneFont),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        if (text.isNotBlank()) {
                            overlayToolbar?.hide()
                            shown = text.trim()
                            dismissKeyboard()
                        }
                    }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged {
                        onFieldFocus?.invoke(it.isFocused)
                        if (!it.isFocused) overlayToolbar?.hide()
                    }
                )
            }
            val menu = overlayToolbar?.actions
            if (menu != null) {
                Row(
                    Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    @Composable
                    fun chip(label: String, act: (() -> Unit)?) {
                        if (act != null) {
                            Box(
                                Modifier.clip(RoundedCornerShape(14.dp)).background(fill)
                                    .tap { act(); overlayToolbar.hide() }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) { T(label, 13, FontWeight.SemiBold, Blue()) }
                        }
                    }
                    chip("Cut", menu.onCut)
                    chip("Copy", menu.onCopy)
                    chip("Paste", menu.onPaste)
                    chip("Select All", menu.onSelectAll)
                }
            } else if (Prefs.paste && text.isEmpty()) {
                Box(
                    Modifier.padding(start = 10.dp, bottom = 8.dp).clip(RoundedCornerShape(14.dp))
                        .background(fill)
                        .tap {
                            val c = try { ctx.getSystemService(ClipboardManager::class.java).primaryClip } catch (_: Exception) { null }
                            val tClip = if (c != null && c.itemCount > 0) c.getItemAt(0).text?.toString()?.trim() else null
                            if (tClip.isNullOrEmpty()) Toast.makeText(ctx, "Clipboard is empty.", Toast.LENGTH_SHORT).show()
                            else { text = tClip.take(600); shown = text.trim(); dismissKeyboard() }
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) { T("Paste", 13, FontWeight.SemiBold, Blue()) }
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
                    lookupFailed && netFailed -> "Could not reach the dictionary. Check your internet connection and try again."
                    lookupFailed -> "No definition found for \u201C" + w.trim() + "\u201D." +
                        (if (!Ai.ready) " Add an API key in Settings to look up rare words with AI." else if (Ai.lastError.isNotBlank()) " " + Ai.lastError else "")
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
                        val tOut = when {
                            entry != null && s != null -> "${entry.word}: ${s.en} ${s.hi}".trim()
                            a != null -> "$w\n${a.en}\n${a.hi}".trim()
                            else -> w
                        }
                        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Rune", tOut))
                        copied = true
                    },
                    copied = copied, sentence = sentence, ai = a, loading = if (sentence) aiLoading else lookingUp
                )
            }
        }
    }
}