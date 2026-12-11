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
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.widget.Toast
import android.os.Build
import android.os.Bundle
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.MotionEvent
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.view.Gravity
import android.view.View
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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * THE one result window of Rune (a dialog-style activity) for select > Rune, Auto Mode, the pill's Aa and Scan.
 * Because it is a real activity, Android itself removes it when you take a screenshot, press Home, open Recents
 * or switch apps (noHistory). singleInstance plus the `current` check make sure two result windows never exist together.
 */
class LookupActivity : ComponentActivity() {
    companion object { @Volatile var current: LookupActivity? = null }

    private var sel by mutableStateOf<String?>(null)
    private var src by mutableStateOf<String?>(null)
    private var rid by mutableIntStateOf(0)
    private var maxDp by mutableIntStateOf(100000)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val old = current
        current = this
        if (old != null && old !== this) old.finish()
        setFinishOnTouchOutside(true)
        handle(intent)
        ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { _, ins ->
            val up = ins.isVisible(WindowInsetsCompat.Type.ime())
            if (up != imeUp) { imeUp = up; syncEdge() }
            ins
        }
        setContent {
            CompositionLocalProvider(LocalDark provides isDark()) {
                key(rid) {
                    // Same glass as the scan result sheet.
                    Box(Modifier.fillMaxWidth().resultGlass(26.dp, Prefs.transparency)) {
                        LookupScreen(sel, null, src, maxDp) { finish() }
                    }
                }
            }
        }
    }

    // ---- Edge guard -------------------------------------------------------------------------------------------------
    // The Recents / Home swipe starts with a finger on the bottom edge of the screen. A thin invisible window there sees that first
    // touch BEFORE Android starts shrinking the app, so the card can fade out before the animation instead of riding on the shrinking
    // Chrome for a moment. It is only present while the card is visible and the keyboard is down (so it never covers the keyboard).
    private var edge: View? = null
    private var imeUp = false
    private var started = false
    private val restore = Runnable { if (!isFinishing && hadFocus && hasWindowFocus()) showAgain() }

    private fun syncEdge() { if (started && !imeUp && !isFinishing) addEdge() else removeEdge() }

    private fun addEdge() {
        if (edge != null || !Settings.canDrawOverlays(this)) return
        val v = View(this)
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { view.removeCallbacks(restore); hideSoft() }
                // If the swipe was only a tap or got cancelled and the card is still the front window, bring it back.
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.postDelayed(restore, 600)
            }
            true
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, (28 * resources.displayMetrics.density).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.BOTTOM
        try { (getSystemService(WINDOW_SERVICE) as WindowManager).addView(v, lp); edge = v } catch (e: Exception) { }
    }

    private fun removeEdge() {
        edge?.let { it.removeCallbacks(restore); try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) } catch (e: Exception) { } }
        edge = null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        hidden = false
        window.decorView.animate().cancel()
        window.decorView.alpha = 1f
        handle(intent)
    }

    override fun onDestroy() {
        removeEdge()
        if (current === this) current = null
        super.onDestroy()
    }

    private var hidden = false
    private var wasTop = false
    private var hadFocus = false

    // Leaving (Recents swipe, Home, another app, screenshot editor): the card fades out at the first signal, but the activity is NOT
    // finished yet. Finishing the top task while Android is running the Recents animation cancels that animation, which is the
    // "swipe bounces back" you saw. The activity is closed only once it is really stopped (the transition is over). If the swipe is
    // cancelled and focus comes back, the card fades in again.
    private fun hideSoft() {
        if (hidden || isFinishing) return
        hidden = true
        window.decorView.animate().cancel()
        window.decorView.animate().alpha(0f).setDuration(110).start()
    }

    private fun showAgain() {
        if (!hidden || isFinishing) return
        hidden = false
        window.decorView.animate().cancel()
        window.decorView.animate().alpha(1f).setDuration(160).start()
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
        started = true
        showAgain()
        syncEdge()
    }

    override fun onStop() {
        super.onStop()
        started = false
        removeEdge()
        if (!isChangingConfigurations && !isFinishing) {
            finishAndRemoveTask()   // transition is over: now it is safe to remove the task (also removes the "Rune" entry)
            @Suppress("DEPRECATION") overridePendingTransition(0, 0)
        }
    }

    private fun handle(i: Intent) {
        val t = (i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT_READONLY) ?: i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT))
            ?.toString()?.trim()?.takeIf { it.isNotEmpty() }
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
        // The keyboard is hidden after a search, so the answer may use the rest of the screen.
        maxDp = ((dm.heightPixels - lp.y) / d - 24 - (if (typeMode) 70 else 0)).toInt().coerceAtLeast(160)
    }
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
    LaunchedEffect(Unit) { Speaker.warm(ctx) }
    var text by remember { mutableStateOf("") }
    val offline = remember(shown) { shown?.let { Store.lookup(it) } }
    val sentence = shown?.trim()?.contains(' ') == true
    var online by remember(shown) { mutableStateOf<Entry?>(null) }
    var lookingUp by remember(shown) { mutableStateOf(false) }
    var lookupFailed by remember(shown) { mutableStateOf(false) }
    var netFailed by remember(shown) { mutableStateOf(false) }   // true only when a network problem (not "no such word") stopped the lookup
    val entry = online ?: offline
    var saved by remember(shown, entry?.word) { mutableStateOf(shown?.let { Store.isSaved(entry?.word ?: it.lowercase().take(80)) } ?: false) }
    var aiAns by remember(shown) { mutableStateOf<AiAnswer?>(null) }
    var aiLoading by remember(shown) { mutableStateOf(false) }
    var aiFailed by remember(shown) { mutableStateOf(false) }

    // History, plus online dictionary lookup (and a Hinglish line from AI) for words the offline dictionary lacks.
    LaunchedEffect(shown) {
        val w = shown ?: return@LaunchedEffect
        val src = source ?: if (initial != null) "select" else "type"
        if (offline != null || sentence || !Prefs.onlineDict) {
            // Pack words have no Hinglish line yet: ask the AI once, then remember it on the phone.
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
            // No dictionary entry (rare word, or the dictionaries could not be reached): let the AI define it when a key is set.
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
                // Dictionary results are remembered for offline use. AI-made definitions are not, so a wrong guess never sticks.
                withContext(Dispatchers.IO) { if (!fromAi) Store.cache(fin); Store.addHistory(w, fin, src) }
            }
        }
    }
    LaunchedEffect(shown) {
        val w = shown
        if (w != null && sentence && Prefs.ai && Ai.ready) {
            aiLoading = true
            // English and Hinglish are asked at the same time. English appears first, Hinglish fills in when it arrives.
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
                    value = text, onValueChange = { text = it }, singleLine = true,
                    textStyle = TextStyle(color = Ink(), fontSize = 15.sp, fontFamily = RuneFont),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { if (text.isNotBlank()) { shown = text.trim(); dismissKeyboard() } }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                )
            }
            // ONE paste button. It reads the clipboard at the moment you tap it, so it works every time.
            if (Prefs.paste && text.isEmpty()) {
                Box(
                    Modifier.padding(start = 10.dp, bottom = 8.dp).clip(RoundedCornerShape(14.dp))
                        .background(fill)
                        .tap {
                            val c = try { ctx.getSystemService(ClipboardManager::class.java).primaryClip } catch (e: Exception) { null }
                            val t = if (c != null && c.itemCount > 0) c.getItemAt(0).text?.toString()?.trim() else null
                            if (t.isNullOrEmpty()) Toast.makeText(ctx, "Clipboard is empty.", Toast.LENGTH_SHORT).show()
                            else { text = t.take(600); shown = text.trim(); dismissKeyboard() }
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
