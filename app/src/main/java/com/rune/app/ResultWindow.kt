package com.rune.app

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager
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
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** Root of the result window: handles the Back key. */
private class ResultHost(ctx: Context, val onBack: () -> Unit) : FrameLayout(ctx) {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) onBack()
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
        val h = ResultHost(app) { hide() }
        h.setViewTreeLifecycleOwner(o)
        h.setViewTreeSavedStateRegistryOwner(o)
        h.setViewTreeViewModelStoreOwner(o)
        val cv = ComposeView(app)
        cv.setViewTreeLifecycleOwner(o)
        cv.setViewTreeSavedStateRegistryOwner(o)
        cv.setViewTreeViewModelStoreOwner(o)
        cv.setContent {
            CompositionLocalProvider(LocalDark provides isDark()) {
                key(rid) {
                    // Same glass as the scan result sheet.
                    Box(Modifier.fillMaxWidth().resultGlass(26.dp, Prefs.transparency)) {
                        LookupScreen(sel, clip, src) { hide() }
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
    }

    fun hide() {
        val h = host ?: return
        host = null
        try { (h.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(h) } catch (e: Exception) { }
        owner?.destroy()
        owner = null
        lp = null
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
