package com.rune.app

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
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
 * THE one result window for everything: selection menu "Rune", Auto Mode, the pill's Aa (word or sentence)
 * and the screen scan. Same wide glass look as the scan result.
 * It is singleTask, so a second request replaces the content instead of stacking another window.
 */
class LookupActivity : ComponentActivity() {
    private var clip by mutableStateOf<String?>(null)
    private var sel by mutableStateOf<String?>(null)
    private var src by mutableStateOf<String?>(null)
    private var rid by mutableIntStateOf(0)
    private var typeMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
        setFinishOnTouchOutside(true)
        setContent {
            CompositionLocalProvider(LocalDark provides isDark()) {
                key(rid) { LookupScreen(sel, clip, src) { finish() } }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent) {
        sel = if (i.action == Intent.ACTION_PROCESS_TEXT)
            (i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT_READONLY) ?: i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT))?.toString()?.trim()
        else null
        src = i.getStringExtra("src")
        typeMode = sel == null
        rid++
        setupWindow(typeMode)
    }

    /** Clipboard can only be read while this window has focus (Android 10+). */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && typeMode && Prefs.paste) {
            val c = getSystemService(ClipboardManager::class.java).primaryClip
            val t = if (c != null && c.itemCount > 0) c.getItemAt(0).text?.toString()?.trim() else null
            clip = t?.takeIf { it.isNotEmpty() && it.length <= 40 }
        }
    }

    private fun setupWindow(typeMode: Boolean) {
        val dm = resources.displayMetrics
        val d = dm.density
        val blur = Build.VERSION.SDK_INT >= 31 && windowManager.isCrossWindowBlurEnabled
        val dark = when (Prefs.appear) {
            1 -> false
            2 -> true
            else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        val top = 0.85f - 0.73f * Prefs.transparency / 100f     // Settings > Result Transparency
        val bot = (top - 0.07f).coerceAtLeast(0.05f)
        val colors = if (dark) intArrayOf(AColor.argb((top * 255).toInt(), 60, 60, 67), AColor.argb((bot * 255).toInt(), 28, 28, 30))
        else intArrayOf(AColor.argb((top * 255).toInt(), 238, 242, 255), AColor.argb((bot * 255).toInt(), 184, 196, 238))
        window.setBackgroundDrawable(GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = 26 * d
            setStroke((1 * d).toInt(), if (dark) AColor.argb(0x30, 255, 255, 255) else AColor.argb(0xE6, 255, 255, 255))
        })
        window.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        window.setLayout((dm.widthPixels - 32 * d).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)   // same width as the scan result
        val lp = window.attributes
        lp.y = (96 * d).toInt()
        lp.dimAmount = 0f
        window.attributes = lp
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        if (blur) window.setBackgroundBlurRadius((40 * d).toInt())
        window.setSoftInputMode(
            if (typeMode) WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            else WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
        )
    }
}

@Composable
fun LookupScreen(initial: String?, clip: String?, source: String? = null, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var shown by remember { mutableStateOf(initial) }
    var text by remember { mutableStateOf("") }
    var clipUsed by remember { mutableStateOf(false) }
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
    LaunchedEffect(Unit) { if (initial == null) focus.requestFocus() }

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
                    keyboardActions = KeyboardActions(onSearch = { if (text.isNotBlank()) shown = text.trim() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                )
            }
            if (clip != null && !clipUsed && text.isEmpty() && shown == null) {
                Box(
                    Modifier.padding(start = 10.dp, bottom = 8.dp).clip(RoundedCornerShape(14.dp))
                        .background(fill)
                        .tap { text = clip; shown = clip; clipUsed = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) { T("Paste \u201C$clip\u201D", 13, FontWeight.SemiBold, Blue()) }
            }
        }
        shown?.let { w ->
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
