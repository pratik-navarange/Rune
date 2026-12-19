package com.rune.app

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Result as an Android Bubble (Settings > Result window > Bubble). Android itself shows the bubble, collapses it on Home / Recents /
 * screenshots and removes it with its own animations, so Rune needs no tricks for any of that.
 * Needs Android 11+, and "Bubbles" allowed for Rune (Settings > Notifications > Bubbles).
 */
object BubbleHelper {
    private const val CHANNEL = "rune_bubble"
    private var lastShortcut: String? = null
    private var counter = 0
    private var lastId = 0
    private var appCtx: Context? = null

    fun supported() = Build.VERSION.SDK_INT >= 30

    fun canBubble(ctx: Context): Boolean {
        if (!supported()) return false
        return try { ctx.getSystemService(NotificationManager::class.java).areBubblesAllowed() } catch (e: Throwable) { false }
    }

    fun openSettings(ctx: Context) {
        try {
            val i = if (Build.VERSION.SDK_INT >= 30)
                Intent(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Throwable) { CrashNote.save(ctx, "open bubble settings", e) }
    }

    fun heightDp(): Int = when (Prefs.bubbleSize) { 0 -> 280; 2 -> 500; else -> 380 }
    fun heightRes(): Int = when (Prefs.bubbleSize) { 0 -> R.dimen.bubble_h_small; 2 -> R.dimen.bubble_h_large; else -> R.dimen.bubble_h_medium }

    /** The bubble icon: an iOS-style blue squircle-gradient with a soft gloss and "Aa". Android masks it into the bubble circle. */
    private fun iconBitmap(): Bitmap {
        val s = 432
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = AndroidCanvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, s.toFloat(), 0xFF5AB0FF.toInt(), 0xFF0A74F5.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s.toFloat(), s.toFloat(), p)
        p.shader = null
        p.color = 0x26FFFFFF
        c.drawOval(RectF(-s * 0.25f, -s * 0.6f, s * 1.25f, s * 0.42f), p)
        val t = Paint(Paint.ANTI_ALIAS_FLAG)
        t.color = 0xFFFFFFFF.toInt()
        t.textSize = s * 0.31f
        t.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        t.textAlign = Paint.Align.CENTER
        c.drawText("Aa", s / 2f, s / 2f - (t.descent() + t.ascent()) / 2f, t)
        return bmp
    }

    @RequiresApi(30)
    fun post(ctx: Context, text: String?, src: String?): Boolean {
        val app = ctx.applicationContext
        appCtx = app
        return try {
            val nm = app.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                val ch = NotificationChannel(CHANNEL, "Rune results", NotificationManager.IMPORTANCE_HIGH)
                ch.setAllowBubbles(true)
                ch.setSound(null, null)
                ch.enableVibration(false)
                nm.createNotificationChannel(ch)
            }
            val icon = Icon.createWithAdaptiveBitmap(iconBitmap())
            val person = Person.Builder().setName("Rune").setIcon(icon).setImportant(true).build()
            nm.cancel(lastId)   // one bubble at a time
            counter++
            val id = 4100 + counter % 500
            lastId = id
            // A new shortcut id for every result: Android keeps one bubble per conversation and would otherwise reuse the old bubble
            // together with its old expanded height, so a changed Bubble size would not show.
            val sid = "rune_result_$id"
            val sm = app.getSystemService(ShortcutManager::class.java)
            val shortcut = ShortcutInfo.Builder(app, sid)
                .setLongLived(true).setShortLabel("Rune").setIcon(icon).setPerson(person)
                .setCategories(setOf("android.shortcut.conversation"))
                .setIntent(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW))
                .build()
            sm.pushDynamicShortcut(shortcut)
            lastShortcut?.let { old ->
                try { sm.removeLongLivedShortcuts(listOf(old)); sm.removeDynamicShortcuts(listOf(old)) } catch (e: Throwable) { }
            }
            lastShortcut = sid
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val bubbleIntent = PendingIntent.getActivity(
                app, id, Intent(app, BubbleActivity::class.java).putExtra("text", text).putExtra("src", src),
                PendingIntent.FLAG_UPDATE_CURRENT or mutable
            )
            val contentIntent = PendingIntent.getActivity(
                app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val meta = Notification.BubbleMetadata.Builder(bubbleIntent, icon)
                .setDesiredHeightResId(heightRes()).setAutoExpandBubble(true).setSuppressNotification(true).build()
            val preview = text?.trim()?.take(80)?.takeIf { it.isNotEmpty() } ?: "Type a word or sentence"
            val style = Notification.MessagingStyle(person)
                .addMessage(Notification.MessagingStyle.Message(preview, System.currentTimeMillis(), person))
            val n = Notification.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat).setContentTitle("Rune").setContentText(preview)
                .setCategory(Notification.CATEGORY_MESSAGE).setShortcutId(sid).addPerson(person)
                .setStyle(style).setBubbleMetadata(meta).setContentIntent(contentIntent)
                .setAutoCancel(true).setOnlyAlertOnce(true).build()
            nm.notify(id, n)
            true
        } catch (e: Throwable) {
            CrashNote.save(app, "bubble", e)
            false
        }
    }

    fun dismiss(ctx: Context) {
        try { ctx.getSystemService(NotificationManager::class.java).cancel(lastId) } catch (e: Throwable) { }
    }

    /** Removes the current bubble, if any (used before a screen scan so it is not in the picture). */
    fun dismissAny() { appCtx?.let { dismiss(it) } }

    /** Opens the result as a bubble. Returns false (and tells why) when that is not possible, so the caller can use the card instead. */
    fun open(ctx: Context, text: String?, src: String?): Boolean {
        if (!supported()) return false
        if (!canBubble(ctx)) {
            Toast.makeText(ctx.applicationContext, "Bubbles are off for Rune. Turn them on in Rune Settings > Bubble settings.", Toast.LENGTH_LONG).show()
            return false
        }
        return post(ctx, text, src)
    }
}

/**
 * Posts the bubble from a visible (foreground) activity, because Android only auto-expands a bubble that is posted while the app is
 * in the foreground. It shows nothing and closes at once.
 */
class BubbleLauncherActivity : Activity() {
    private var done = false
    override fun onResume() {
        super.onResume()
        if (done) return
        done = true
        val ok = if (Build.VERSION.SDK_INT >= 30) BubbleHelper.post(this, intent.getStringExtra("text"), intent.getStringExtra("src")) else false
        if (!ok) ResultWindow.showCard(this, intent.getStringExtra("text"), intent.getStringExtra("src"))
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }
}

/** What the bubble shows when it is expanded: the same lookup screen, painted in Rune's own colours (not Android's theme). */
class BubbleActivity : ComponentActivity() {
    private var sel by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sel = intent.getStringExtra("text")?.trim()?.takeIf { it.isNotEmpty() }
        val src = intent.getStringExtra("src")
        window.setSoftInputMode(
            (if (sel == null) WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE else WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN) or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        setContent {
            CompositionLocalProvider(LocalDark provides isDark()) {
                val dark = LocalDark.current
                // The same colours and diagonal gradient as the result card, but fully opaque so the system's own bubble colours
                // never show through (a bubble cannot be see-through to the page behind it).
                val colors = if (dark) listOf(Color(60, 60, 67), Color(28, 28, 30)) else listOf(Color(238, 242, 255), Color(184, 196, 238))
                // This phone's bubble window ignores the requested height (the video shows the same window for every size). So the size is
                // applied here: the card is exactly the chosen height (or the room that is left, e.g. above the keyboard) and the part of
                // the window below it stays transparent. Where Android does respect the height, the card simply fills the window.
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val cardH = maxHeight   // fill the whole window: Realme's own grey container would otherwise show below a shorter card
                    val shape = RoundedCornerShape(16.dp)
                    // Glass look (faux): the opaque gradient plus a soft white gloss that fades out from the top and a thin light edge.
                    Box(
                        Modifier.fillMaxWidth().height(cardH).clip(shape)
                            .background(Brush.linearGradient(colors))
                            .background(Brush.verticalGradient(0f to Color.White.copy(alpha = if (dark) 0.10f else 0.45f), 0.5f to Color.Transparent, 1f to Color.Transparent))
                            .border(1.dp, Color.White.copy(alpha = if (dark) 0.18f else 0.85f), shape)
                    ) {
                        // No inner height limit: whatever does not fit scrolls (before, a limit of "size minus 110" cut the text and left blank space).
                        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            LookupScreen(sel, null, src, 100000) { BubbleHelper.dismiss(this@BubbleActivity); finish() }
                        }
                    }
                }
            }
        }
    }
}
