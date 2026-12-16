package com.rune.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { RuneRoot() }
    }
}

private fun Activity.toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
private fun android.content.Context.openOverlaySettings() =
    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RuneRoot() {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }
    val lo = LocalLifecycleOwner.current
    DisposableEffect(lo) {
        val ob = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        lo.lifecycle.addObserver(ob)
        onDispose { lo.lifecycle.removeObserver(ob) }
    }
    LaunchedEffect(Unit) { if (Prefs.bubbleOn && Settings.canDrawOverlays(ctx)) Bubble.start(ctx) }

    val dark = isDark()
    val view = LocalView.current
    SideEffect {  // status bar icons follow Rune's own Appearance, not the Android theme
        val w = (view.context as Activity).window
        val c = WindowCompat.getInsetsController(w, view)
        c.isAppearanceLightStatusBars = !dark
        c.isAppearanceLightNavigationBars = !dark
    }
    CompositionLocalProvider(LocalDark provides dark, LocalOverscrollConfiguration provides null) {
        Box(Modifier.fillMaxSize().background(if (dark) Color.Black else Color(0xFFEAF0FF))) {
            Blob(-60, 380, 280, Color(0xFF7AB8FF)); Blob(150, 560, 300, Color(0xFFFF9ED2)); Blob(120, 120, 200, Color(0xFFB7F0D1))
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.weight(1f)) {
                    when (tab) {
                        0 -> HomeScreen(tick)
                        1 -> HistoryScreen(tick)
                        2 -> SavedScreen(tick)
                        else -> SettingsScreen(tick)
                    }
                }
                TabBar(tab) { tab = it }
            }
            NoticeHost()
        }
    }
}

@Composable
private fun Blob(x: Int, y: Int, size: Int, c: Color) {
    Box(
        Modifier.offset(x.dp, y.dp).size(size.dp)
            .background(Brush.radialGradient(listOf(c.copy(alpha = if (LocalDark.current) 0.2f else 0.7f), Color.Transparent)), CircleShape)
    )
}

@Composable
private fun TabBar(sel: Int, onSel: (Int) -> Unit) {
    Row(
        Modifier.navigationBarsPadding().padding(bottom = 12.dp, top = 8.dp).fillMaxWidth().height(56.dp).glass(28.dp),
        horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically
    ) {
        listOf("Home", "History", "Saved", "Settings").forEachIndexed { i, n ->
            Box(
                Modifier.clip(RoundedCornerShape(22.dp))
                    .background(if (i == sel) (if (LocalDark.current) Color(0x66767680) else Color.White.copy(alpha = 0.8f)) else Color.Transparent)
                    .tap { onSel(i) }.padding(horizontal = 12.dp, vertical = 9.dp)
            ) { T(n, 12, FontWeight.SemiBold, if (i == sel) Blue() else Muted()) }
        }
    }
}

@Composable private fun Title(t: String) = T(t, 28, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))

@Composable
private fun Label(t: String) = T(t, 12, FontWeight.SemiBold, Muted(), Modifier.padding(start = 6.dp, top = 16.dp, bottom = 8.dp))

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().glass(24.dp), content = content)

@Composable
private fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(Line()))

@Composable
private fun SRow(title: String, sub: String? = null, first: Boolean = false, trailing: @Composable () -> Unit = {}) {
    if (!first) Divider()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = 14.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            T(title, 15, FontWeight.SemiBold)
            if (sub != null) T(sub, 12, c = Muted())
        }
        trailing()
    }
}

@Composable
private fun SwitchRow(title: String, sub: String?, first: Boolean, get: () -> Boolean, set: (Boolean) -> Unit) {
    var v by remember { mutableStateOf(get()) }
    SRow(title, sub, first) { RuneSwitch(v) { v = it; set(it) } }
}

@Composable
private fun SegRow(title: String, first: Boolean, options: List<String>, get: () -> Int, set: (Int) -> Unit) {
    var v by remember { mutableIntStateOf(get()) }
    if (!first) Divider()
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp)) {
        T(title, 15, FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Segmented(options, v) { v = it; set(it) }
    }
}

@Composable private fun Val(t: String, c: Color = Muted()) = T(t, 14, FontWeight.SemiBold, c)

@Composable
private fun Action(t: String, c: Color, onClick: () -> Unit) = Box(Modifier.tap(onClick).padding(vertical = 4.dp)) { T(t, 14, FontWeight.SemiBold, c) }

@Composable
private fun RowsCard(rows: List<Item>) {
    Card {
        if (rows.isEmpty()) T("No Items", 14, c = Muted(), modifier = Modifier.padding(16.dp))
        rows.forEachIndexed { i, r ->
            if (i > 0) Divider()
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                T(r.word, 15, FontWeight.SemiBold)
                T(if (Prefs.style == 0 && r.hi.isNotEmpty()) r.hi else r.en.ifEmpty { "No offline definition" }, 12, c = Muted())
            }
        }
    }
}

@Composable
private fun HomeScreen(tick: Int) {
    val ctx = LocalContext.current as Activity
    val canDraw = remember(tick) { Settings.canDrawOverlays(ctx) }
    var on by remember(tick) { mutableStateOf(Prefs.bubbleOn && canDraw) }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (Prefs.bubbleOn) Bubble.start(ctx) }   // start only after the permission dialog is gone
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            RuneMark(48.dp)
            Column(Modifier.padding(start = 12.dp)) { T("Rune", 24, FontWeight.ExtraBold); T("Tap to know", 13, c = Muted()) }
        }
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth().glass(24.dp).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T("Floating Bubble", 17, FontWeight.Bold)
                T(if (on) "Shown over other apps" else if (!canDraw) "Allow Display Over Apps in Settings" else "Off", 12, c = Muted())
            }
            RuneSwitch(on) { want ->
                if (want) {
                    if (!canDraw) ctx.openOverlaySettings()
                    else {
                        Prefs.bubbleOn = true; on = true
                        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                            notif.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else Bubble.start(ctx)
                    }
                } else { Prefs.bubbleOn = false; on = false; Bubble.stop(ctx) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f).glass(20.dp).tap { ResultWindow.show(ctx, null, null) }.padding(12.dp)) {
                T("Aa", 22, FontWeight.Bold, Blue()); T("Type a Word", 14, FontWeight.Bold); T("Type to look up", 12, c = Muted())
            }
            Column(Modifier.weight(1f).glass(20.dp).tap { Notice.show("Open the app you want to scan, then tap the search icon on the bubble.") }.padding(12.dp)) {
                T("Scan", 22, FontWeight.Bold, Blue()); T("Scan Text", 14, FontWeight.Bold); T("Scan images and slides", 12, c = Muted())
            }
        }
        Label("RECENTS")
        RowsCard(remember(tick) { Store.history(4) })
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun HistoryScreen(tick: Int) {
    var n by remember { mutableIntStateOf(0) }
    val rows = remember(tick, n) { Store.history(100) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Title("History")
        RowsCard(rows)
        T("Rune keeps your most recent ${Prefs.historyCap} items. Older items are removed automatically.", 12, c = Muted(), modifier = Modifier.padding(start = 6.dp, top = 8.dp, end = 6.dp))
        Box(Modifier.padding(top = 10.dp).clip(RoundedCornerShape(18.dp)).glass(18.dp).tap { Store.clearHistory(); n++ }.padding(horizontal = 14.dp, vertical = 7.dp)) {
            T("Clear History", 13, FontWeight.SemiBold, red())
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SavedScreen(tick: Int) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Title("Saved")
        RowsCard(remember(tick) { Store.saved() })
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun TransparencyRow() {
    var t by remember { mutableIntStateOf(Prefs.transparency) }
    LaunchedEffect(t) { delay(200); Prefs.transparency = t }
    Column(Modifier.fillMaxWidth().padding(14.dp)) {
        Box(
            Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(16.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF7AB8FF), Color(0xFFFF9ED2), Color(0xFFB7F0D1)))),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.fillMaxWidth(0.7f).height(44.dp).resultGlass(14.dp, t), contentAlignment = Alignment.Center) { T("resilient", 16, FontWeight.Bold) }
        }
        Spacer(Modifier.height(12.dp))
        RuneSlider(t) { t = it }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            T("Solid", 12, c = Muted()); T("Transparent", 12, c = Muted())
        }
    }
}

private fun LazyListScope.section(label: String, content: @Composable ColumnScope.() -> Unit) {
    item { Column { Label(label); Card(content) } }
}

@Composable
private fun SettingsScreen(tick: Int) {
    val ctx = LocalContext.current as Activity
    val canDraw = remember(tick) { Settings.canDrawOverlays(ctx) }
    val version = remember { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" }
    var showKey by remember { mutableStateOf(false) }
    var showAuto by remember { mutableStateOf(false) }
    var autoOn by remember(tick) { mutableStateOf(Prefs.autoMode && AutoMode.enabled(ctx)) }
    var hasKey by remember { mutableStateOf(Prefs.aiKey.isNotBlank()) }
    var providerLabel by remember { mutableStateOf(Ai.label()) }
    var crash by remember { mutableStateOf(ctx.getSharedPreferences("rune_crash", 0).getString("last", null)) }
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize()) {
        item { Title("Settings") }
        section("APPEARANCE") { Box(Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) { Segmented(listOf("System", "Light", "Dark"), Theme.appear) { Theme.appear = it; Prefs.appear = it } } }
        section("RESULT TRANSPARENCY") { TransparencyRow() }
        section("TEXT SIZE") { SegRow("Result Text", true, listOf("Small", "Default", "Large", "Extra"), { Prefs.textScale }, { Prefs.textScale = it }) }
        section("RESULT BUBBLE") {
            SegRow("Bubble size", true, listOf("Small", "Medium", "Large"), { Prefs.bubbleSize }, { Prefs.bubbleSize = it })
            SRow("Bubble settings", "Bubbles must be allowed for Rune (needed once)") { Action("Open", Blue()) { BubbleHelper.openSettings(ctx) } }
        }
        section("BUBBLE & MOTION") {
            SwitchRow("Snap to Edge", "Keeps the bubble attached to the screen edge", true, { Prefs.snap }, { Prefs.snap = it })
            SwitchRow("Auto-Hide", "Collapses to a slim handle when idle", false, { Prefs.autoHide }, { Prefs.autoHide = it })
            SegRow("Side", false, listOf("Left", "Right"), { Prefs.side }, { Prefs.side = it })
            SegRow("Animation", false, listOf("Smooth", "Snappy", "Off"), { Prefs.anim }, { Prefs.anim = it })
        }
        section("LANGUAGE") {
            SegRow("Explanation Style", true, listOf("Hinglish", "English Only"), { Prefs.style }, { Prefs.style = it })
            SwitchRow("English Definition", "Shown in results", false, { Prefs.engDef }, { Prefs.engDef = it })
            SwitchRow("Example Sentence", "Shown below the definition", false, { Prefs.example }, { Prefs.example = it })
        }
        section("DICTIONARY & AI") {
            SRow("Single Words", "Offline dictionary first", true) { Val("Offline", green()) }
            SwitchRow("Online Lookup", "Finds words missing from the offline dictionary", false, { Prefs.onlineDict }, { Prefs.onlineDict = it })
            SwitchRow("Online AI", "Explains sentences and adds Hinglish meanings", false, { Prefs.ai }, { Prefs.ai = it })
            SRow("API Key", if (hasKey) "Using $providerLabel. Stored only on this phone." else "Claude, Gemini, Grok, OpenAI and more. Stored only on this phone.") {
                Action(if (hasKey) "Change" else "Set", Blue()) { showKey = true }
            }
            SegRow("Answer Length", false, listOf("Short", "Detailed"), { Prefs.len }, { Prefs.len = it })
            SRow("Privacy", "Only selected text is sent. Never stored.") {
                Action("Info", Muted()) { Notice.show("Only the text you select is sent to AI. Nothing is stored.") }
            }
        }
        section("PRONUNCIATION") {
            SegRow("Accent", true, listOf("US", "UK"), { Prefs.accent }, { Prefs.accent = it })
            SwitchRow("Show Phonetics", "IPA below the word", false, { Prefs.ipa }, { Prefs.ipa = it })
            SwitchRow("Speak from IPA", "Experimental, US accent only. Needs a speech engine that understands IPA", false, { Prefs.speakIpa }, { Prefs.speakIpa = it })
            SRow("Test IPA Speech", "Plays: read, read (IPA), bass, bass (IPA). If the 2nd and 4th sound different, your phone supports it") {
                Action("Play", Blue()) { Speaker.test(ctx) }
            }
        }
        section("DICTIONARY PACK") {
            SRow("Base Dictionary", "Installed with the app", true) { Val("On", green()) }
            when (Pack.state) {
                1 -> SRow("Full Dictionary", "Downloading to your phone") { Val("${Pack.percent}%") }
                2 -> SRow("Full Dictionary", "${Pack.count} words installed (WordNet)") { Action("Remove", red()) { Pack.remove() } }
                else -> SRow("Full Dictionary", if (Pack.state == 3) "Download failed: ${Pack.error}" else "About 85,000 words, works offline (about 10 MB download)") {
                    Action(if (Pack.state == 3) "Retry" else "Download", Blue()) { Pack.start(ctx) }
                }
            }
            var webN by remember { mutableIntStateOf(Store.webCount()) }
            SRow("Cached Online Words", "$webN words saved from online lookups") { Action("Clear", red()) { Store.webClear(); webN = 0 } }
            if (Pack.state == 2) {
                val stale = Prefs.packVer < Pack.VER
                SRow("Dictionary Update", if (stale) "New data available: phrases, idioms, IPA and word forms" else "Up to date") {
                    if (stale) Action("Update", Blue()) { Pack.start(ctx) }
                }
            }
        }
        section("GENERAL") {
            SwitchRow("Haptic Feedback", null, true, { Prefs.haptic }, { Prefs.haptic = it })
            SwitchRow("Start at Boot", "Start the bubble after restart", false, { Prefs.boot }, { Prefs.boot = it })
            SwitchRow("Paste Suggestion", "Offer copied text in the type box", false, { Prefs.paste }, { Prefs.paste = it })
            SwitchRow("Save History", null, false, { Prefs.saveHistory }, { Prefs.saveHistory = it })
            SegRow("History Limit", false, listOf("100", "500", "1000"), { listOf(100, 500, 1000).indexOf(Prefs.historyCap).coerceAtLeast(1) }, { Prefs.historyCap = listOf(100, 500, 1000)[it] })
            SRow("Quick Settings Tile", "Toggle the bubble from the shade") {
                Action("Add", Blue()) { Notice.show("Open Quick Settings, tap the pencil, and drag Rune into your tiles.") }
            }
            SRow("Clear History") { Action("Clear", red()) { Store.clearHistory(); Notice.show("History Cleared") } }
        }
        section("PERMISSIONS") {
            SRow("Display Over Apps", null, true) {
                if (canDraw) Val("Allowed", green()) else Action("Allow", Blue()) { ctx.openOverlaySettings() }
            }
            SRow("Selection Menu") { Val("On", green()) }
            SRow("Screen Scan") { Val("Ask Each Time") }
            SRow("Auto Mode", "Lights up the bubble\u2019s Aa when you select text") {
                RuneSwitch(autoOn) { want ->
                    if (!want) { Prefs.autoMode = false; autoOn = false }
                    else { Prefs.autoMode = true; if (AutoMode.enabled(ctx)) autoOn = true else showAuto = true }
                }
            }
            SwitchRow("Open Without Asking", "Auto Mode opens the result right away instead of lighting up Aa", false, { Prefs.autoDirect }, { Prefs.autoDirect = it })
        }
        section("ABOUT") {
            SRow("Version", null, true) { Val(version) }
            if (crash != null) SRow("Last Error", "Tap Copy, then paste the text to the developer") {
                Action("Copy", Blue()) {
                    ctx.getSystemService(android.content.ClipboardManager::class.java)
                        .setPrimaryClip(android.content.ClipData.newPlainText("Rune crash", crash ?: ""))
                    ctx.getSharedPreferences("rune_crash", 0).edit().remove("last").apply()
                    crash = null
                    ctx.toast("Crash text copied")
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
    if (showAuto) AutoDialog(onDismiss = { showAuto = false; Prefs.autoMode = false }) {
        showAuto = false
        ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }
    if (showKey) KeyDialog(
        onDismiss = { showKey = false },
        onRemove = { Prefs.aiKey = ""; hasKey = false; providerLabel = Ai.label(); showKey = false; Notice.show("API key removed.") }
    ) { k, pv, m ->
        if (k.isNotBlank()) Prefs.aiKey = k.trim()
        Prefs.aiProvider = pv
        Prefs.aiModel = m.trim()
        hasKey = Prefs.aiKey.isNotBlank()
        providerLabel = Ai.label()
        showKey = false
        Notice.show(when {
            !hasKey -> "Add an API key first."
            Providers.current() == null -> "Key saved. Now choose its provider."
            else -> "API key saved on this phone."
        })
    }
    }
}

@Composable
private fun KeyDialog(onDismiss: () -> Unit, onRemove: () -> Unit, onSave: (String, Int, String) -> Unit) {
    var v by remember { mutableStateOf("") }
    var prov by remember { mutableIntStateOf(Prefs.aiProvider) }
    var model by remember { mutableStateOf(Prefs.aiModel) }
    val hasKey = Prefs.aiKey.isNotBlank()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(24.dp).fillMaxWidth().resultGlass(24.dp, 5).padding(18.dp)) {
            T("AI API Key", 17, FontWeight.Bold)
            T("Works with Claude, Gemini, Grok, OpenAI, Groq, OpenRouter, DeepSeek and Mistral keys. Stored only on this phone and used for sentence explanations and Hinglish meanings.", 12, c = Muted(), modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x2E787880)).padding(12.dp)) {
                if (v.isEmpty()) T(if (hasKey) "Paste a new key to replace the saved one" else "Paste your API key", 15, c = Muted())
                BasicTextField(value = v, onValueChange = { v = it }, singleLine = true, textStyle = TextStyle(color = Ink(), fontSize = 15.sp), modifier = Modifier.fillMaxWidth())
            }
            T("Provider", 13, FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
            Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (listOf("Auto") + Providers.all.map { it.name }).forEachIndexed { i, n ->
                    Box(Modifier.clip(RoundedCornerShape(14.dp)).background(if (i == prov) Blue() else Color(0x2E787880)).tap { prov = i }.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        T(n, 13, FontWeight.SemiBold, if (i == prov) Color.White else Muted())
                    }
                }
            }
            T("Auto detects the provider from the key. Pick one manually if your key has no recognizable start.", 11, c = Muted(), modifier = Modifier.padding(top = 6.dp))
            T("Model (optional)", 13, FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
            Box(Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x2E787880)).padding(12.dp)) {
                if (model.isEmpty()) T("Leave empty for the default model", 15, c = Muted())
                BasicTextField(value = model, onValueChange = { model = it }, singleLine = true, textStyle = TextStyle(color = Ink(), fontSize = 15.sp), modifier = Modifier.fillMaxWidth())
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.End) {
                if (hasKey) { Action("Remove Key", red(), onRemove); Spacer(Modifier.width(18.dp)) }
                Action("Cancel", Muted(), onDismiss)
                Spacer(Modifier.width(18.dp))
                Action("Save", Blue()) { onSave(v, prov, model) }
            }
        }
    }
}

@Composable
private fun AutoDialog(onDismiss: () -> Unit, onOpen: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(24.dp).fillMaxWidth().resultGlass(24.dp, 5).padding(18.dp)) {
            T("Turn on Auto Mode", 17, FontWeight.Bold)
            T("Auto Mode uses Android\u2019s Accessibility service to notice when you select text in other apps, so the floating bubble expands and its Aa lights up when you select text. Nothing opens until you tap Aa. Needs the Floating Bubble to be on.", 13, c = Muted(), modifier = Modifier.padding(top = 6.dp))
            T("Rune reads only the text you select. It ignores password fields, never stores anything, and sends nothing unless Online AI is on.", 13, c = Muted(), modifier = Modifier.padding(top = 8.dp))
            T("Next: open Accessibility, choose Rune Auto Mode, and switch it on. Then come back here.", 13, c = Muted(), modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.End) {
                Action("Cancel", Muted(), onDismiss)
                Spacer(Modifier.width(18.dp))
                Action("Open Settings", Blue(), onOpen)
            }
        }
    }
}
