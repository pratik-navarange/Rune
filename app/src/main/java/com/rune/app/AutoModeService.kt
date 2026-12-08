package com.rune.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

/**
 * Auto Mode: when you finish selecting text in another app, the Rune popover opens by itself.
 * It only reads the selected text from selection events, ignores passwords and Rune itself,
 * and does nothing unless Settings > Auto Mode is on.
 */
class AutoModeService : AccessibilityService() {
    private val h = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null
    private var last = ""
    private var lastAt = 0L

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (!Prefs.autoMode || e.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) return
        if (e.packageName == packageName || e.isPassword) return
        val full = e.text.firstOrNull()?.toString() ?: return
        val a = minOf(e.fromIndex, e.toIndex)
        val b = maxOf(e.fromIndex, e.toIndex)
        if (a < 0 || b > full.length || b - a < 2) return
        val sel = full.substring(a, b).trim()
        if (sel.length < 2 || sel.length > 300 || sel.none { it.isLetter() }) return
        pending?.let { h.removeCallbacks(it) }       // wait until the selection handles stop moving
        val r = Runnable {
            val now = System.currentTimeMillis()
            if (sel == last && now - lastAt < 3000) return@Runnable
            last = sel
            lastAt = now
            startActivity(
                Intent(this, LookupActivity::class.java).setAction(Intent.ACTION_PROCESS_TEXT)
                    .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, sel).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        pending = r
        h.postDelayed(r, 700)
    }

    override fun onInterrupt() {}
}
