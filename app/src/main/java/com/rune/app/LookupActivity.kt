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
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.border
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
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

/**
 * Flow 1: selection menu item "Rune" (ACTION_PROCESS_TEXT) shows the meaning.
 * Flow 3: the pill's Aa button opens this window to type a word (with a Paste suggestion).
 * A small floating window with real glass blur on Android 12+. Tapping outside closes it.
 */
class LookupActivity : ComponentActivity() {
    private var clip by mutableStateOf<String?>(null)
    private var typeMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sel: String? = if (intent.action == Intent.ACTION_PROCESS_TEXT)
            (intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT_READONLY)
                ?: intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT))?.toString()?.trim()
        else null
        typeMode = sel == null
        setupWindow(typeMode)
        setFinishOnTouchOutside(true)
        setContent { CompositionLocalProvider(LocalDark provides isDark()) { LookupScreen(sel, clip) { finish() } } }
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
        val top = 0.92f - 0.8f * Prefs.transparency / 100f     // Settings > Result Transparency
        val bot = (top - 0.15f).coerceAtLeast(0.06f)
        val colors = if (dark) intArrayOf(AColor.argb((top * 255).toInt(), 60, 60, 67), AColor.argb((bot * 255).toInt(), 28, 28, 30))
        else intArrayOf(AColor.argb((top * 255).toInt(), 255, 255, 255), AColor.argb((bot * 255).toInt(), 205, 220, 255))
        window.setBackgroundDrawable(GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = 22 * d
            setStroke((1 * d).toInt(), if (dark) AColor.argb(0x30, 255, 255, 255) else AColor.argb(0xE6, 255, 255, 255))
        })
        window.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        window.setLayout(minOf((dm.widthPixels - 32 * d).toInt(), (260 * d).toInt()), ViewGroup.LayoutParams.WRAP_CONTENT)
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
fun LookupScreen(initial: String?, clip: String?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var shown by remember { mutableStateOf(initial) }
    var text by remember { mutableStateOf("") }
    var clipUsed by remember { mutableStateOf(false) }
    val entry = remember(shown) { shown?.let { Store.lookup(it) } }
    val sentence = shown?.trim()?.contains(' ') == true
    var saved by remember(shown) { mutableStateOf(shown?.let { Store.isSaved(entry?.word ?: it.lowercase().take(80)) } ?: false) }
    var aiAns by remember(shown) { mutableStateOf<AiAnswer?>(null) }
    var aiLoading by remember(shown) { mutableStateOf(false) }
    var aiFailed by remember(shown) { mutableStateOf(false) }
    LaunchedEffect(shown) { shown?.let { w -> withContext(Dispatchers.IO) { Store.addHistory(w, entry, if (initial != null) "select" else "type") } } }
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
            Box(
                Modifier.fillMaxWidth().padding(10.dp).clip(RoundedCornerShape(21.dp))
                    .background(if (LocalDark.current) Color(0x3D767680) else Color.White.copy(alpha = 0.3f))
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
                        .background(if (LocalDark.current) Color(0x3D767680) else Color.White.copy(alpha = 0.55f))
                        .tap { text = clip; shown = clip; clipUsed = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) { T("Paste \u201C$clip\u201D", 13, FontWeight.SemiBold, Blue()) }
            }
        }
        shown?.let { w ->
            val note = when {
                !sentence -> "No offline definition found."
                !Prefs.ai -> "Online AI is turned off. You can turn it on in Settings."
                !Ai.ready -> "Online AI is not set up yet."
                aiFailed -> "Could not reach the AI service. Check your internet and try again."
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
                copied = copied, sentence = sentence, ai = a, loading = aiLoading
            )
        }
    }
}
