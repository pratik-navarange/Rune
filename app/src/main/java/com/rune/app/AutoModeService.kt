package com.rune.app

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * Auto Mode: when you finish selecting text in another app, a small "Explain" button appears for a few seconds.
 * Nothing opens by itself, so you can still use Copy or any other option of the selection menu.
 * (Settings > Open Without Asking skips the button and opens the result right away.)
 * It only reads the selected text from selection events, ignores passwords and Rune itself,
 * and does nothing unless Settings > Auto Mode is on.
 */
class AutoModeService : AccessibilityService() {
    private val h = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null
    private var last = ""
    private var lastAt = 0L
    private var chip: ComposeView? = null
    private var chipOwner: OverlayOwner? = null
    private val chipHide = Runnable { hideChip() }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (!Prefs.autoMode || e.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) return
        if (e.packageName == packageName || e.isPassword) return
        val full = e.text.firstOrNull()?.toString() ?: return
        val a = minOf(e.fromIndex, e.toIndex)
        val b = maxOf(e.fromIndex, e.toIndex)
        if (a < 0 || b > full.length || b - a < 2) {
            // Selection was cleared or is too short: forget it and remove the button.
            pending?.let { h.removeCallbacks(it) }
            hideChip()
            return
        }
        val sel = full.substring(a, b).trim()
        if (sel.length < 2 || sel.length > 300 || sel.none { it.isLetter() }) return
        pending?.let { h.removeCallbacks(it) }       // wait until the selection handles stop moving
        val r = Runnable {
            val now = System.currentTimeMillis()
            if (sel == last && now - lastAt < 3000) return@Runnable
            last = sel
            lastAt = now
            if (Prefs.autoDirect) ResultWindow.show(this, sel, null) else showChip(sel)
        }
        pending = r
        h.postDelayed(r, 700)
    }

    /** Small glass "Explain" button at the top of the screen. It disappears by itself after a few seconds. */
    private fun showChip(sel: String) {
        hideChip()
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.y = (72 * resources.displayMetrics.density).toInt()
        val o = OverlayOwner()
        val v = ComposeView(this)
        v.setViewTreeLifecycleOwner(o)
        v.setViewTreeSavedStateRegistryOwner(o)
        v.setViewTreeViewModelStoreOwner(o)
        v.setContent {
            CompositionLocalProvider(LocalDark provides true) {
                Box(
                    Modifier.glass(20.dp)
                        .tap { hideChip(); ResultWindow.show(this@AutoModeService, sel, null) }
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                ) { T("Explain", 14, FontWeight.SemiBold, Blue()) }
            }
        }
        try { wm.addView(v, lp) } catch (ex: Exception) { o.destroy(); return }
        chip = v
        chipOwner = o
        h.postDelayed(chipHide, 5000)
    }

    private fun hideChip() {
        h.removeCallbacks(chipHide)
        chip?.let { try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) } catch (ex: Exception) { } }
        chip = null
        chipOwner?.destroy()
        chipOwner = null
    }

    override fun onInterrupt() { hideChip() }

    override fun onDestroy() {
        pending?.let { h.removeCallbacks(it) }
        hideChip()
        super.onDestroy()
    }
}
