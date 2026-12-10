package com.rune.app

import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.graphics.PixelFormat
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * Root of the result window: handles Back and closes the window when it loses focus (type mode only), so it can never
 * stay on top of the screenshot editor or another app after the user has left it.
 */
private class ResultHost(ctx: Context, val onBack: () -> Unit, val onFocusLost: () -> Unit) : FrameLayout(ctx) {
    var closeOnFocusLoss = false
    private var hadFocus = false
    fun resetFocus() { hadFocus = false }

    fun hideKeyboard() {
        try { context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0) } catch (e: Exception) { }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) hadFocus = true
        else if (hadFocus && closeOnFocusLoss) onFocusLost()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) {
                // First Back only hides the keyboard (the result stays); Back with no keyboard closes the window.
                val kb = ViewCompat.getRootWindowInsets(this)?.isVisible(WindowInsetsCompat.Type.ime()) == true
                if (kb) hideKeyboard() else onBack()
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

/**
 * THE one result window of Rune. It is a single overlay view (like the pill), so there is never a second copy:
 * select > Rune, Auto Mode, the pill's Aa and the screen scan all call show(), and a new call replaces the content.
 * Needs the "Display over apps" permission (the same one the pill uses).
 */
object ResultWindow {
    private var host: ResultHost? = null
    private var owner: OverlayOwner? = null
    private var lp: WindowManager.LayoutParams? = null
    private var sel by mutableStateOf<String?>(null)
    private var src by mutableStateOf<String?>(null)
    private var clip by mutableStateOf<String?>(null)
    private var rid by mutableIntStateOf(0)
    private var typeMode = false
    private var cv: ComposeView? = null
    private var leaveReceiver: BroadcastReceiver? = null
    private var shotObserver: ContentObserver? = null
    private var appWatcher: AppSwitch.Watcher? = null
    private var graceUntil = 0L
    private var imeH by mutableIntStateOf(0)

    /** text == null opens the type-a-word box; otherwise the word or sentence is looked up right away. */
    fun show(ctx: Context, text: String?, source: String?) {
        try {
            showInternal(ctx, text, source)
        } catch (e: Exception) {
            hide()
            Toast.makeText(ctx.applicationContext, "Could not open the Rune window: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
    }

    private fun showInternal(ctx: Context, text: String?, source: String?) {
        val app = ctx.applicationContext
        if (!Settings.canDrawOverlays(app)) {
            Toast.makeText(app, "Allow \"Display over apps\" for Rune to see results.", Toast.LENGTH_LONG).show()
            app.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + app.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        sel = text?.trim()?.takeIf { it.isNotEmpty() }
        src = source
        clip = null
        typeMode = sel == null
        rid++
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val existing = host
        if (existing != null) {
            val p = lp ?: return
            applyMode(p, typeMode)
            existing.resetFocus()
            graceUntil = SystemClock.uptimeMillis() + 1500
            existing.closeOnFocusLoss = typeMode
            wm.updateViewLayout(existing, p)
            return
        }
        val dm = app.resources.displayMetrics
        val d = dm.density
        val p = WindowManager.LayoutParams(
            (dm.widthPixels - 32 * d).toInt(), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, 0, PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        p.y = (96 * d).toInt()
        applyMode(p, typeMode)
        val o = OverlayOwner()
        val h = ResultHost(app, { hide() }, { hide() })
        h.closeOnFocusLoss = typeMode
        ViewCompat.setOnApplyWindowInsetsListener(h) { _, ins -> imeH = ins.getInsets(WindowInsetsCompat.Type.ime()).bottom; ins }
        h.setViewTreeLifecycleOwner(o)
        h.setViewTreeSavedStateRegistryOwner(o)
        h.setViewTreeViewModelStoreOwner(o)
        val cv = ComposeView(app)
        cv.setViewTreeLifecycleOwner(o)
        cv.setViewTreeSavedStateRegistryOwner(o)
        cv.setViewTreeViewModelStoreOwner(o)
        this.cv = cv
        cv.setContent {
            CompositionLocalProvider(LocalDark provides isDark()) {
                key(rid) {
                    // Room left above the keyboard (or the screen bottom): long answers scroll inside it.
                    val room = dm.heightPixels - p.y - imeH - (24 * d).toInt()
                    val maxResultDp = (room / d - (if (typeMode) 64 else 0)).toInt().coerceAtLeast(120)
                    // Same glass as the scan result sheet.
                    Box(Modifier.fillMaxWidth().resultGlass(26.dp, Prefs.transparency)) {
                        LookupScreen(sel, clip, src, maxResultDp) { hide() }
                    }
                }
            }
        }
        h.addView(cv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        h.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) hide(); false }
        wm.addView(h, p)
        // The clipboard can only be read while this window has focus (Android 10+).
        h.viewTreeObserver.addOnWindowFocusChangeListener { focus -> if (focus && typeMode && Prefs.paste) readClip(app) }
        host = h
        owner = o
        lp = p
        graceUntil = SystemClock.uptimeMillis() + 1500
        watchForLeaving(app)
    }

    /**
     * The window is an overlay, so Android keeps it above Recents, Home and the screenshot editor. These signals close it
     * as soon as the user leaves: Home/Recents, screen off, and a new image saved (a screenshot).
     */
    @Suppress("DEPRECATION")
    private fun watchForLeaving(app: Context) {
        unwatch(app)
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action == Intent.ACTION_SCREEN_OFF) { hide(); return }
                val why = i.getStringExtra("reason")
                if (why == "homekey" || why == "recentapps" || why == "assist" || why == "lock") hide()
            }
        }
        try {
            val f = IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
            f.addAction(Intent.ACTION_SCREEN_OFF)
            ContextCompat.registerReceiver(app, r, f, ContextCompat.RECEIVER_NOT_EXPORTED)
            leaveReceiver = r
        } catch (e: Exception) { }
        if (AppSwitch.allowed(app)) {
            val w = AppSwitch.Watcher(app) { hide() }
            w.start()
            appWatcher = w
        }
        try {
            val ob = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { if (SystemClock.uptimeMillis() > graceUntil) hide() }
            }
            app.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, ob)
            shotObserver = ob
        } catch (e: Exception) { }
    }

    private fun unwatch(app: Context) {
        leaveReceiver?.let { try { app.unregisterReceiver(it) } catch (e: Exception) { } }
        shotObserver?.let { try { app.contentResolver.unregisterContentObserver(it) } catch (e: Exception) { } }
        leaveReceiver = null
        shotObserver = null
        appWatcher?.stop()
        appWatcher = null
    }

    fun hide() {
        val h = host ?: return
        host = null
        imeH = 0
        unwatch(h.context.applicationContext)
        h.hideKeyboard()
        h.visibility = View.GONE // nothing may stay drawn, even for one more frame
        val wm = h.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        try { wm.removeViewImmediate(h) } catch (e: Exception) { try { wm.removeView(h) } catch (e2: Exception) { } }
        try { cv?.disposeComposition() } catch (e: Exception) { }
        cv = null
        owner?.destroy()
        owner = null
        lp = null
        sel = null
        src = null
        clip = null
    }

    /** The type box needs keyboard focus; result-only mode must not steal focus from the app underneath. */
    private fun applyMode(p: WindowManager.LayoutParams, type: Boolean) {
        p.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            (if (type) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        p.softInputMode = if (type) WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        else WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
    }

    private fun readClip(c: Context) {
        val cl = c.getSystemService(ClipboardManager::class.java).primaryClip
        val t = if (cl != null && cl.itemCount > 0) cl.getItemAt(0).text?.toString()?.trim() else null
        clip = t?.takeIf { it.isNotEmpty() && it.length <= 40 }
    }
}
