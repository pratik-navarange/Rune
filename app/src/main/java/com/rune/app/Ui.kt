package com.rune.app

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.foundation.text.ClickableText
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBarsPadding
import kotlinx.coroutines.delay
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Rune never uses Material or Android dynamic colors. All colors below mirror the iOS look. */
object Theme { var appear by mutableIntStateOf(0) }  // 0 System, 1 Light, 2 Dark
val LocalDark = compositionLocalOf { false }
@Composable fun isDark(): Boolean = when (Theme.appear) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
/** Swap for an iOS-like font (for example Inter in res/font) in one place. */
val RuneFont: FontFamily = FontFamily.Default

@Composable fun Ink() = if (LocalDark.current) Color.White else Color(0xFF111111)
@Composable fun Muted() = if (LocalDark.current) Color(0xFF98989F) else Color(0xFF555A6B)
@Composable fun Blue() = if (LocalDark.current) Color(0xFF4DA3FF) else Color(0xFF0A6CE0)
@Composable fun Line() = if (LocalDark.current) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.75f)
@Composable fun green() = if (LocalDark.current) Color(0xFF30D158) else Color(0xFF1F9D55)
@Composable fun red() = if (LocalDark.current) Color(0xFFFF453A) else Color(0xFFD92D20)

/** Animation feel from Settings > Animation (Smooth, Snappy, Off). */
fun <V> motion(): FiniteAnimationSpec<V> = when (Prefs.anim) {
    2 -> snap()
    1 -> spring(0.9f, Spring.StiffnessMedium)
    else -> spring(0.75f, Spring.StiffnessMediumLow)
}

@Composable
fun T(text: String, size: Int = 16, w: FontWeight = FontWeight.Normal, c: Color = Ink(), modifier: Modifier = Modifier, italic: Boolean = false, maxLines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis, style = TextStyle(color = c, fontSize = size.sp, fontWeight = w, fontFamily = RuneFont,
        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal, lineHeight = (size * 1.4f).sp))

/** iOS-like press feedback: spring scale plus an optional haptic tick. */
fun Modifier.tap(onClick: () -> Unit): Modifier = composed {
    val ctx = LocalContext.current
    val cb by rememberUpdatedState(onClick)   // always call the latest lambda (fixes toggles that would not switch off)
    var pressed by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (pressed) 0.96f else 1f, spring(0.6f, 800f), label = "press")
    this
        .graphicsLayer { scaleX = s; scaleY = s }
        .pointerInput(Unit) {
            detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false }, onTap = {
                if (Prefs.haptic) Haptics.tick(ctx)
                cb()
            })
        }
}

fun Modifier.glass(r: Dp = 24.dp): Modifier = composed {
    val d = LocalDark.current
    val s = RoundedCornerShape(r)
    this
        .clip(s)
        .background(Brush.linearGradient(if (d) listOf(Color(0x9E3C3C43), Color(0x801C1C1E)) else listOf(Color.White.copy(alpha = 0.62f), Color.White.copy(alpha = 0.28f))))
        .border(1.dp, if (d) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.85f), s)
}

@Composable
fun RuneSwitch(on: Boolean, onChange: (Boolean) -> Unit) {
    val x by animateDpAsState(if (on) 22.dp else 2.dp, motion(), label = "knob")
    Box(
        Modifier.width(50.dp).height(30.dp).clip(CircleShape)
            .background(if (on) Color(0xFF34C759) else Color(0x4D787880))
            .tap { onChange(!on) }
    ) {
        Box(Modifier.padding(start = x, top = 2.dp).size(26.dp).background(Color.White, CircleShape).border(0.5.dp, Color(0x33000000), CircleShape))
    }
}

@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (LocalDark.current) Color(0x47767680) else Color(0x2E787880)).padding(3.dp)) {
        options.forEachIndexed { i, o ->
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .background(if (i == selected) (if (LocalDark.current) Color(0xFF636366) else Color.White) else Color.Transparent)
                    .tap { onSelect(i) }.padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) { T(o, 14, FontWeight.SemiBold, if (i == selected) Ink() else Muted()) }
        }
    }
}

/** The Glass Rune app mark, drawn in code so it stays sharp at any size. */
@Composable
fun RuneMark(sz: Dp) {
    Box(
        Modifier.size(sz).clip(RoundedCornerShape(sz * 0.23f))
            .background(Brush.linearGradient(listOf(Color(0xFF0A84FF), Color(0xFF7A5CFF)))),
        contentAlignment = Alignment.Center
    ) {
        val inner = RoundedCornerShape(sz * 0.19f)
        Box(
            Modifier.size(sz * 0.64f).clip(inner).background(Color.White.copy(alpha = 0.25f)).border(1.dp, Color.White.copy(alpha = 0.6f), inner),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.size(sz * 0.34f)) {
                val s = size.width / 24f
                val p = Path().apply {
                    moveTo(8 * s, 3 * s); lineTo(8 * s, 21 * s)
                    moveTo(8 * s, 3 * s); lineTo(16 * s, 8 * s); lineTo(8 * s, 13 * s)
                    moveTo(8 * s, 13 * s); lineTo(16 * s, 21 * s)
                }
                drawPath(p, Color.White, style = Stroke(2.4f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

@Composable
fun SpeakerButton(onClick: () -> Unit) {
    val c = Blue()
    Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0x29787880)).tap(onClick), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(16.dp)) {
            val s = size.width / 24f
            val p = Path().apply {
                moveTo(4 * s, 9 * s); lineTo(4 * s, 15 * s); lineTo(8 * s, 15 * s); lineTo(13 * s, 19 * s); lineTo(13 * s, 5 * s); lineTo(8 * s, 9 * s); close()
            }
            drawPath(p, c, style = Stroke(2.2f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawArc(c, -45f, 90f, false, Offset(11 * s, 7 * s), Size(10 * s, 10 * s), style = Stroke(2.2f * s, cap = StrokeCap.Round))
        }
    }
}

/** Glass used by result windows. `transparency` comes from Settings (0 solid ... 100 very transparent). */
fun Modifier.resultGlass(r: Dp, transparency: Int): Modifier = composed {
    val d = LocalDark.current
    val s = RoundedCornerShape(r)
    // More opaque than before so the page behind does not fight with the text (0 = solid ... 100 = very transparent).
    val top = 0.96f - 0.56f * transparency / 100f
    val bot = (top - 0.04f).coerceAtLeast(0.05f)
    val colors = if (d) listOf(Color(60, 60, 67).copy(alpha = top), Color(28, 28, 30).copy(alpha = bot))
    else listOf(Color(238, 242, 255).copy(alpha = top), Color(184, 196, 238).copy(alpha = bot))
    this.clip(s).background(Brush.linearGradient(colors))
        .border(1.dp, if (d) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.9f), s)
}

/** iOS-style slider (0..100). Tap or drag anywhere on the track. */
@Composable
fun RuneSlider(value: Int, onChange: (Int) -> Unit) {
    var w by remember { mutableFloatStateOf(1f) }
    Box(
        Modifier.fillMaxWidth().height(32.dp).onSizeChanged { w = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) { detectTapGestures { p -> onChange((p.x / w * 100).toInt().coerceIn(0, 100)) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> change.consume(); onChange((change.position.x / w * 100).toInt().coerceIn(0, 100)) } }
    ) {
        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(6.dp).clip(CircleShape).background(Color(0x4D787880)))
        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(value / 100f).height(6.dp).clip(CircleShape).background(Blue()))
        Box(
            Modifier.align(Alignment.CenterStart).offset { IntOffset(((w - 26.dp.toPx()) * value / 100f).toInt(), 0) }
                .size(26.dp).background(Color.White, CircleShape).border(0.5.dp, Color(0x33000000), CircleShape)
        )
    }
}

@Composable
private fun Shimmer() {
    val a by rememberInfiniteTransition(label = "shimmer").animateFloat(0.25f, 0.6f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "a")
    Column(Modifier.padding(top = 10.dp)) {
        listOf(0.95f, 0.8f, 0.6f).forEach { f ->
            Box(Modifier.padding(bottom = 7.dp).fillMaxWidth(f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF787880).copy(alpha = a)))
        }
    }
}

/**
 * The result card: word + speaker, IPA, meaning chips (1 2), English, Hinglish, example, Save | Copy.
 * For sentences it shows the AI explanation (or a short notice). Sizes match the 260 dp prototype window.
 */
@Composable
fun ResultContent(
    word: String, entry: Entry?, note: String, saved: Boolean,
    onSpeak: () -> Unit, onSave: (Int) -> Unit, onCopy: (Int) -> Unit,
    copied: Boolean = false, sentence: Boolean = false, ai: AiAnswer? = null, loading: Boolean = false,
    forms: String? = null, related: List<Rel> = emptyList(), compare: String? = null,
    canBack: Boolean = false, onBack: () -> Unit = {}, onWord: (String) -> Unit = {}, via: String? = null
) {
    val a = remember { Animatable(0f) }
    var idx by remember(word) { mutableIntStateOf(0) }
    LaunchedEffect(word) { a.snapTo(0f); a.animateTo(1f, motion()) }
    Column(
        Modifier.graphicsLayer {
            val s = 0.92f + 0.08f * a.value
            scaleX = s; scaleY = s; alpha = a.value.coerceIn(0f, 1f); translationY = (1f - a.value) * 24f
        }.background(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (LocalDark.current) 0.07f else 0.5f), Color.Transparent), endY = 260f))
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    if (canBack) T("\u2039", 26, c = Blue(), modifier = Modifier.tap(onBack).padding(end = 10.dp))
                    T(if (entry == null && sentence) "Explain" else (entry?.word ?: word), 19, FontWeight.Bold)
                }
                if (entry != null) SpeakerButton(onSpeak)
                else if (sentence) Box(Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFFD9CCFF)).padding(horizontal = 9.dp, vertical = 3.dp)) {
                    T("AI", 11, FontWeight.Bold, Color(0xFF2A1F8F))
                }
            }
            if (entry != null) {
                val s = entry.senses[idx.coerceIn(0, entry.senses.lastIndex)]
                val head = (if (Prefs.ipa && entry.ipa.isNotEmpty()) entry.ipa + " \u00B7 " else "") + s.pos + (via?.let { " \u00B7 $it" } ?: "")
                T(head, 12, c = Muted(), modifier = Modifier.padding(top = 2.dp))
                if (entry.senses.size > 1) {
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        entry.senses.indices.forEach { j ->
                            Box(
                                Modifier.size(26.dp).clip(CircleShape)
                                    .background(if (j == idx) Blue() else Color(0x2E787880)).tap { idx = j },
                                contentAlignment = Alignment.Center
                            ) { T("${j + 1}", 13, FontWeight.Bold, if (j == idx) Color.White else Muted()) }
                        }
                    }
                }
                if (forms != null && s.pos.contains("verb")) Row(Modifier.padding(top = 6.dp)) {
                    T("Forms ", 13, c = Muted())
                    T(forms, 13)
                }
                if (Prefs.engDef) TapText(s.en, 14, Ink(), Modifier.padding(top = 6.dp), false, onWord)
                if (Prefs.style == 0 && s.hi.isNotBlank()) T(s.hi, 14, c = Blue(), modifier = Modifier.padding(top = 6.dp))
                if (Prefs.example && s.ex.isNotEmpty()) TapText("\u201C${s.ex}\u201D", 13, Muted(), Modifier.padding(top = 6.dp), true, onWord)
                if (canBack && compare != null) Box(Modifier.padding(top = 8.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x29787880)).padding(horizontal = 9.dp, vertical = 6.dp)) {
                    T("Compare: $compare", 12, c = Muted())
                }
                if (related.isNotEmpty()) Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState())) {
                    related.forEach { r -> RelChip(r) { onWord(r.key) } }
                }
            } else if (sentence) {
                T("\u201C$word\u201D", 13, c = Muted(), italic = true, maxLines = 3, modifier = Modifier.padding(top = 4.dp))
                if (loading) Shimmer()
                else if (ai != null) {
                    if (Prefs.engDef) T(ai.en, 14, modifier = Modifier.padding(top = 8.dp))
                    if (Prefs.style == 0 && ai.hi.isNotBlank()) T(ai.hi, 14, c = Blue(), modifier = Modifier.padding(top = 6.dp))
                } else T(note, 13, c = Muted(), modifier = Modifier.padding(top = 8.dp))
            } else {
                if (loading) Shimmer() else T(note, 13, c = Muted(), modifier = Modifier.padding(top = 6.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Line()))
        Row(Modifier.fillMaxWidth().height(44.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight().tap { onSave(idx) }, contentAlignment = Alignment.Center) {
                T(if (saved) "Saved" else "Save", 15, FontWeight.SemiBold, Blue())
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(Line()))
            Box(Modifier.weight(1f).fillMaxHeight().tap { onCopy(idx) }, contentAlignment = Alignment.Center) {
                T(if (copied) "Copied" else "Copy", 15, FontWeight.SemiBold, Ink())
            }
        }
    }
}

/** Meaning text where the harder words (the ones the dictionary knows) are highlighted and open their own meaning when tapped. */
@Composable
fun TapText(text: String, size: Int, color: Color, modifier: Modifier, italic: Boolean, onWord: (String) -> Unit) {
    val hl = Blue().copy(alpha = 0.14f)
    val ann = remember(text, hl) {
        buildAnnotatedString {
            var last = 0
            for (m in Regex("[A-Za-z']{6,}").findAll(text)) {
                append(text.substring(last, m.range.first))
                val w = m.value.lowercase()
                if (Store.has(w)) {
                    pushStringAnnotation("w", w)
                    withStyle(SpanStyle(background = hl)) { append(m.value) }
                    pop()
                } else append(m.value)
                last = m.range.last + 1
            }
            append(text.substring(last))
        }
    }
    ClickableText(
        text = ann, modifier = modifier,
        style = TextStyle(color = color, fontSize = size.sp, fontFamily = RuneFont,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal, lineHeight = (size * 1.4f).sp),
        onClick = { off -> ann.getStringAnnotations("w", off, off).firstOrNull()?.let { onWord(it.item) } }
    )
}

/** A related phrase, idiom or confused word, with a small type tag. */
@Composable
fun RelChip(r: Rel, onClick: () -> Unit) {
    Row(
        Modifier.padding(end = 6.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x29787880)).tap(onClick)
            .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        T(r.key, 13, FontWeight.SemiBold, Blue())
        Box(Modifier.padding(start = 6.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x33787880)).padding(horizontal = 6.dp, vertical = 2.dp)) {
            T(r.tag, 10, FontWeight.SemiBold, Muted())
        }
    }
}

/** In-app glass notice (replaces the plain Android toast). */
object Notice { var msg by mutableStateOf<String?>(null); fun show(m: String) { msg = m } }

@Composable
fun NoticeHost() {
    val m = Notice.msg
    var last by remember { mutableStateOf("") }
    LaunchedEffect(m) { if (m != null) { last = m; delay(2200); if (Notice.msg == m) Notice.msg = null } }
    val y by animateDpAsState(if (m != null) 10.dp else (-140).dp, motion(), label = "notice")
    Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.offset(y = y).padding(horizontal = 24.dp).glass(20.dp).padding(horizontal = 16.dp, vertical = 12.dp)) {
            T(last, 14, FontWeight.SemiBold)
        }
    }
}
