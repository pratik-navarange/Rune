package com.rune.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** Root of the overlay window: handles the Back key. */
private class OverlayHost(ctx: Context, val onBack: () -> Unit) : FrameLayout(ctx) {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) onBack()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

/**
 * Result window as a plain overlay view (Settings > Window for Aa and scan > Overlay).
 * It is not an activity, so Android creates no task for it: nothing shows up in Recents for it, no blank card, no "Rune" header.
 * Price: it is not part of Android's app transitions, so it does not shrink with the app during the Recents swipe and Android
 * does not remove it for you. It closes on a tap outside, on Back, when a scan starts, and when the screen turns off.
 * Needs the same "Display over apps" permission as the pill.
 */
object ResultOverlay {
    private var host: OverlayHost? = null
    private var owner: OverlayOwner? = null
    private var lp: WindowManager.LayoutParams? = null
    private var receiver: BroadcastReceiver? = null
    private var sel by mutableStateOf<String?>(null)
    private var src by mutableStateOf<String?>(null)
    private var rid by mutableIntStateOf(0)
    private var maxDp by mutableIntStateOf(100000)

    fun show(ctx: Context, text: String?, source: String?) {
        try {
            showInternal(ctx, text, source)
        } catch (e: Exception) {
            hide()
            CrashNote.save(ctx.applicationContext, "overlay", e)
            Toast.makeText(ctx.applicationContext, "Could not open the Rune window: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
    }

    private fun showInternal(ctx: Context, text: String?, source: String?) {
        val app = ctx.applicationContext
        if (!Settings.canDrawOverlays(app)) {
            Toast.makeText(app, "Allow \"Display over apps\" for Rune to see results.", Toast.LENGTH_LONG).show()
            app.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + app.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val typeMode = text.isNullOrBlank()
        val dm = app.resources.displayMetrics
        val d = dm.density
        sel = text?.trim()?.takeIf { it.isNotEmpty() }
        src = source
        maxDp = ((dm.heightPixels - 96 * d) / d - 24 - (if (typeMode) 70 else 0)).toInt().coerceAtLeast(160)
        rid++
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val existing = host
        if (existing != null) {
            val p = lp ?: return
            applyMode(p, typeMode)
            wm.updateViewLayout(existing, p)
            return
        }
        val p = WindowManager.LayoutParams(
            (dm.widthPixels - 32 * d).toInt(), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, 0, PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        p.y = (96 * d).toInt()
        applyMode(p, typeMode)
        val o = OverlayOwner()
        val h = OverlayHost(app) { hide() }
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
                    Box(Modifier.fillMaxWidth().resultGlass(26.dp, Prefs.transparency)) {
                        LookupScreen(sel, null, src, maxDp) { hide() }
                    }
                }
            }
        }
        h.addView(cv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        h.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) hide(); false }
        wm.addView(h, p)
        host = h
        owner = o
        lp = p
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { hide() }
        }
        try {
            val f = IntentFilter(Intent.ACTION_SCREEN_OFF)
            f.addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)   // only delivered on older Android versions
            ContextCompat.registerReceiver(app, r, f, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiver = r
        } catch (e: Exception) { }
    }

    fun hide() {
        val h = host ?: return
        host = null
        receiver?.let { try { h.context.unregisterReceiver(it) } catch (e: Exception) { } }
        receiver = null
        try { (h.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(h) } catch (e: Exception) { }
        owner?.destroy()
        owner = null
        lp = null
    }

    /** The type box needs keyboard focus; a result-only window must not steal focus from the app underneath. */
    private fun applyMode(p: WindowManager.LayoutParams, type: Boolean) {
        p.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            (if (type) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        p.softInputMode = (if (type) WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE else WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN) or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
    }
}
