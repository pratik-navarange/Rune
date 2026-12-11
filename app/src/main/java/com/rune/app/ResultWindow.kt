package com.rune.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * The ONE result card. It is an overlay window (not an activity, so it is never part of the Recents animation, has no task
 * and no "Rune" task header) that is FOCUSABLE. Being focusable is what makes it close reliably: the moment another window
 * takes focus (Home, Recents, screenshot editor, notification shade, another app, screen off) the card is removed.
 * Removing an overlay never touches any task, so the Recents swipe cannot bounce back.
 * Closes on: focus lost, tap outside, Back.
 * Without the "Display over apps" permission it falls back to the old dialog-style activity (LookupActivity).
 */
object ResultWindow {
    private val h = Handler(Looper.getMainLooper())
    private var host: Host? = null
    private var owner: OverlayOwner? = null
    private var wm: WindowManager? = null
    private var hadFocus = false

    /** text == null opens the type-a-word box; otherwise the word or sentence is looked up right away. */
    fun show(ctx: Context, text: String?, source: String?) {
        if (Looper.myLooper() != Looper.getMainLooper()) { h.post { show(ctx, text, source) }; return }
        val app = ctx.applicationContext
        if (!Settings.canDrawOverlays(app)) { openActivity(app, text, source); return }
        try {
            hideNow()
            val w = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val dm = app.resources.displayMetrics
            val d = dm.density
            val typeMode = text == null
            val top = (96 * d).toInt()
            // The keyboard is hidden after a search, so the answer may use the rest of the screen.
            val maxDp = ((dm.heightPixels - top) / d - 24 - (if (typeMode) 70 else 0)).toInt().coerceAtLeast(160)

            val o = OverlayOwner()
            val v = Host(app, { focus(it) }, { hide() }, { hide() })
            v.setViewTreeLifecycleOwner(o)
            v.setViewTreeSavedStateRegistryOwner(o)
            v.setViewTreeViewModelStoreOwner(o)
            val cv = ComposeView(app)
            cv.setViewTreeLifecycleOwner(o)
            cv.setViewTreeSavedStateRegistryOwner(o)
            cv.setViewTreeViewModelStoreOwner(o)
            cv.setContent {
                CompositionLocalProvider(LocalDark provides isDark()) {
                    // Same glass as the scan result sheet.
                    Box(Modifier.fillMaxWidth().resultGlass(26.dp, Prefs.transparency)) {
                        LookupScreen(text, null, source, maxDp) { hide() }
                    }
                }
            }
            v.addView(cv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            // No FLAG_NOT_FOCUSABLE on purpose: the window must be able to lose focus so that we notice Home / Recents / other apps.
            val lp = WindowManager.LayoutParams(
                (dm.widthPixels - 32 * d).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT
            )
            lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            lp.y = top
            lp.softInputMode = (if (typeMode) WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE else WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN) or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            w.addView(v, lp)
            wm = w
            host = v
            owner = o
            hadFocus = false
        } catch (e: Exception) {
            hideNow()
            Toast.makeText(app, "Could not open the Rune window: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
    }

    fun hide() {
        if (Looper.myLooper() != Looper.getMainLooper()) { h.post { hide() }; return }
        hideNow()
        LookupActivity.current?.finish()   // the fallback activity, if it is the one that is open
    }

    private fun openActivity(app: Context, text: String?, source: String?) {
        val i = Intent(app, LookupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (text != null) i.setAction(Intent.ACTION_PROCESS_TEXT).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, text)
        if (source != null) i.putExtra("src", source)
        try {
            app.startActivity(i)
        } catch (e: Exception) {
            Toast.makeText(app, "Could not open the Rune window: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
    }

    private val lost = Runnable {
        val v = host
        if (v != null) {
            if (v.hasWindowFocus()) { v.alpha = 1f } else { hideNow() }
        }
    }

    /** Focus lost = something else is in front (Home, Recents, screenshot editor, another app, screen off). */
    private fun focus(has: Boolean) {
        val v = host ?: return
        if (has) {
            hadFocus = true
            h.removeCallbacks(lost)
            v.animate().cancel()
            v.alpha = 1f
        } else if (hadFocus) {
            // Fade at once, remove after a short check so a focus flicker (the app below resuming) does not close the card.
            v.animate().cancel()
            v.animate().alpha(0f).setDuration(90).start()
            h.removeCallbacks(lost)
            h.postDelayed(lost, 250)
        }
    }

    private fun hideNow() {
        h.removeCallbacks(lost)
        val v = host
        host = null
        hadFocus = false
        if (v != null) {
            try { v.animate().cancel() } catch (e: Exception) { }
            try { wm?.removeViewImmediate(v) } catch (e: Exception) { }
        }
        owner?.destroy()
        owner = null
    }

    /** Root view of the card window: reports focus changes, Back and outside touches. */
    private class Host(
        ctx: Context,
        val onFocus: (Boolean) -> Unit,
        val onBack: () -> Unit,
        val onOutside: () -> Unit
    ) : FrameLayout(ctx) {
        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            onFocus(hasWindowFocus)
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) onBack()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) { onOutside(); return true }
            return super.dispatchTouchEvent(ev)
        }
    }
}

/**
 * Entry of the text-selection menu "Rune" (PROCESS_TEXT). Android needs an activity for that menu item, so this one has no window at all
 * (Theme.NoDisplay): it hands the text to the overlay card and finishes at once.
 */
class SelectActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val t = (intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT_READONLY) ?: intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT))
                ?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ResultWindow.show(this, t, null)
        } finally {
            finish()
            @Suppress("DEPRECATION") overridePendingTransition(0, 0)
        }
    }
}
