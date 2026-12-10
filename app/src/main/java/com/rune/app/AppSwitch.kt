package com.rune.app

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings

/**
 * Notices that the user switched to another app (Home, Recents, screenshot editor...) while a result window is open.
 * Uses Android's "Usage access" permission, which the user grants once. It only runs while the result window is visible,
 * checks twice a second, and never looks at anything except which app came to the foreground.
 */
object AppSwitch {
    fun allowed(c: Context): Boolean = try {
        val ops = c.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        else @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        mode == AppOpsManager.MODE_ALLOWED
    } catch (e: Exception) { false }

    fun openSettings(c: Context) {
        try { c.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: Exception) { c.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** The newest app (other than Rune) that came to the foreground in [begin, end]. */
    private fun lastForeground(c: Context, begin: Long, end: Long): String? {
        val usm = c.getSystemService(UsageStatsManager::class.java) ?: return null
        val ev = usm.queryEvents(begin, end) ?: return null
        val e = UsageEvents.Event()
        var pkg: String? = null
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            // 1 = MOVE_TO_FOREGROUND (ACTIVITY_RESUMED on newer Android)
            if (e.eventType == 1 && e.packageName != c.packageName) pkg = e.packageName
        }
        return pkg
    }

    class Watcher(private val app: Context, private val onLeave: () -> Unit) {
        private val h = Handler(Looper.getMainLooper())
        private var base: String? = null
        private var since = 0L
        private var running = false
        private val poll = object : Runnable {
            override fun run() {
                if (!running) return
                try {
                    val now = System.currentTimeMillis()
                    val p = lastForeground(app, since, now)
                    if (p != null) {
                        if (base == null) base = p
                        else if (p != base) { running = false; onLeave(); return }
                    }
                } catch (e: Exception) { }
                h.postDelayed(this, 500)
            }
        }

        fun start() {
            val now = System.currentTimeMillis()
            base = try { lastForeground(app, now - 3 * 3600_000L, now) } catch (e: Exception) { null }
            since = now
            running = true
            h.postDelayed(poll, 500)
        }

        fun stop() { running = false; h.removeCallbacks(poll) }
    }
}
