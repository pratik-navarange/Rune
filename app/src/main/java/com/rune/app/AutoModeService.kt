package com.rune.app

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The text you just selected in another app, shared with the floating pill.
 * While it is not null the pill expands and its Aa button lights up; tapping Aa then opens the result for this text.
 */
object AutoSignal {
    var sel by mutableStateOf<String?>(null)
    fun take(): String? { val t = sel; sel = null; return t }
}

/**
 * Auto Mode: when you finish selecting text in another app, the floating pill expands and its Aa button lights up
 * for a few seconds. Nothing opens by itself, so you can still use Copy or any other option of the selection menu.
 * (Settings > Open Without Asking opens the result right away instead.)
 * It only reads the selected text from selection events, ignores passwords and Rune itself,
 * and does nothing unless Settings > Auto Mode is on.
 */
class AutoModeService : AccessibilityService() {
    private val h = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null
    private var last = ""
    private var lastAt = 0L
    private val clear = Runnable { AutoSignal.sel = null }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) return
        if (!Prefs.autoMode) { last = ""; AutoSignal.sel = null; return }
        if (e.packageName == packageName || e.isPassword) return
        val full = e.text.firstOrNull()?.toString() ?: return
        val a = minOf(e.fromIndex, e.toIndex)
        val b = maxOf(e.fromIndex, e.toIndex)
        if (a < 0 || b > full.length || b - a < 2) {
            // Selection was cleared or is too short: forget it and switch the highlight off.
            pending?.let { h.removeCallbacks(it) }
            h.removeCallbacks(clear)
            AutoSignal.sel = null
            last = ""
            return
        }
        val sel = full.substring(a, b).trim()
        if (sel.length < 2 || sel.length > 300 || sel.none { it.isLetter() }) return
        pending?.let { h.removeCallbacks(it) }       // wait until the selection handles stop moving
        val r = Runnable {
            val now = System.currentTimeMillis()
            if (sel == last && now - lastAt < 1000) return@Runnable
            last = sel
            lastAt = now
            if (Prefs.autoDirect) ResultWindow.show(this, sel, null)
            else {
                AutoSignal.sel = sel
                h.removeCallbacks(clear)
                h.postDelayed(clear, 6000)
            }
        }
        pending = r
        h.postDelayed(r, 700)
    }

    override fun onInterrupt() { AutoSignal.sel = null }

    override fun onDestroy() {
        pending?.let { h.removeCallbacks(it) }
        h.removeCallbacks(clear)
        AutoSignal.sel = null
        super.onDestroy()
    }
}
