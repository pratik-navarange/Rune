package com.rune.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

internal class ToolbarActions(
    val onCopy: (() -> Unit)?,
    val onPaste: (() -> Unit)?,
    val onCut: (() -> Unit)?,
    val onSelectAll: (() -> Unit)?
)

internal class RuneTextToolbar : TextToolbar {
    var actions by mutableStateOf<ToolbarActions?>(null)
    override val status: TextToolbarStatus
        get() = if (actions != null) TextToolbarStatus.Shown else TextToolbarStatus.Hidden

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?
    ) {
        if (onCopyRequested == null && onPasteRequested == null && onCutRequested == null && onSelectAllRequested == null) {
            actions = null
        } else {
            actions = ToolbarActions(onCopyRequested, onPasteRequested, onCutRequested, onSelectAllRequested)
        }
    }

    override fun hide() {
        actions = null
    }
}

/**
 * Single entry point to open or close the ONE result window.
 * Uses a focusable TYPE_APPLICATION_OVERLAY window whenever "Display over apps" is allowed,
 * so Android never treats Rune as a foreground Task in Recents (no task-label glitch, no stuck card, no bounce-back).
 * Falls back to LookupActivity only if overlay permission is not granted.
 */
object ResultWindow {
    private val main = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var container: OverlayFrame? = null
    private var owner: OverlayOwner? = null
    private var params: WindowManager.LayoutParams? = null
    private var appCtx: Context? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var appWatcher: AppSwitch.Watcher? = null

    private var selState by mutableStateOf<String?>(null)
    private var srcState by mutableStateOf<String?>(null)
    private var ridState by mutableIntStateOf(0)
    private var maxDpState by mutableIntStateOf(400)
    private var imeBottomPx by mutableIntStateOf(0)
    private var navBottomPx by mutableIntStateOf(0)
    private var navLeftPx by mutableIntStateOf(0)
    private var navRightPx by mutableIntStateOf(0)
    private var hadFocus = false

    /** text == null opens the type-a-word box; otherwise the word or sentence is looked up right away. */
    fun show(ctx: Context, text: String?, source: String?) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { show(ctx, text, source) }
            return
        }
        val clean = text?.trim()?.takeIf { it.isNotEmpty() }
        if (!Settings.canDrawOverlays(ctx)) {
            openFallbackActivity(ctx, clean, source)
            return
        }
        showOverlay(ctx.applicationContext, clean, source)
    }

    private fun openFallbackActivity(ctx: Context, text: String?, source: String?) {
        val i = Intent(ctx, LookupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (text != null) i.setAction(Intent.ACTION_PROCESS_TEXT).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, text)
        if (source != null) i.putExtra("src", source)
        try {
            ctx.startActivity(i)
        } catch (e: Exception) {
            Toast.makeText(
                ctx.applicationContext,
                "Could not open the Rune window: " + (e.message ?: e.javaClass.simpleName),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun showOverlay(app: Context, clean: String?, source: String?) {
        appCtx = app
        val manager = wm ?: (app.getSystemService(Context.WINDOW_SERVICE) as WindowManager).also { wm = it }
        val dm = app.resources.displayMetrics
        val d = dm.density
        val yOffset = (96 * d).toInt()
        val typeMode = clean == null

        selState = clean
        srcState = source
        ridState++

        val existing = container
        val existingParams = params
        if (existing != null && existingParams != null) {
            val mode = softInputMode(typeMode)
            if (existingParams.softInputMode != mode) {
                existingParams.softInputMode = mode
                try { manager.updateViewLayout(existing, existingParams) } catch (_: Exception) { }
            }
            if (!typeMode) {
                try {
                    app.getSystemService(InputMethodManager::class.java)
                        ?.hideSoftInputFromWindow(existing.windowToken, 0)
                } catch (_: Exception) { }
            }
            updateMaxDp(dm, yOffset, typeMode)
            return
        }

        hadFocus = false
        imeBottomPx = 0
        navBottomPx = 0
        navLeftPx = 0
        navRightPx = 0
        updateMaxDp(dm, yOffset, typeMode)

        val lp = WindowManager.LayoutParams(
            (dm.widthPixels - 32 * d).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = yOffset
            windowAnimations = 0
            softInputMode = softInputMode(typeMode)
        }
        params = lp

        val o = OverlayOwner().also { owner = it }
        val frame = OverlayFrame(app) { hide() }
        ViewCompat.setOnApplyWindowInsetsListener(frame) { _, insets ->
            imeBottomPx = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            navBottomPx = nav.bottom
            navLeftPx = nav.left
            navRightPx = nav.right
            params?.let { updateMaxDp(app.resources.displayMetrics, it.y, selState == null) }
            insets
        }

        val compose = ComposeView(app).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setViewTreeViewModelStoreOwner(o)
            setContent {
                val toolbar = remember { RuneTextToolbar() }
                CompositionLocalProvider(
                    LocalDark provides isDark(),
                    LocalTextToolbar provides toolbar
                ) {
                    key(ridState) {
                        Box(Modifier.fillMaxWidth().resultGlass(26.dp, Prefs.transparency)) {
                            LookupScreen(
                                initial = selState,
                                clip = null,
                                source = srcState,
                                maxResultDp = maxDpState,
                                overlayToolbar = toolbar,
                                onFieldFocus = { focused -> frame.imeLikelyOpen = focused },
                                onClose = { hide() }
                            )
                        }
                    }
                }
            }
        }
        frame.addView(
            compose,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        )

        try {
            manager.addView(frame, lp)
            container = frame
            registerGuards(app)
        } catch (e: Exception) {
            compose.disposeComposition()
            o.destroy()
            owner = null
            params = null
            container = null
            Toast.makeText(
                app,
                "Could not open the Rune window: " + (e.message ?: e.javaClass.simpleName),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun softInputMode(typeMode: Boolean): Int =
        (if (typeMode) WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        else WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN) or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING

    private fun updateMaxDp(dm: DisplayMetrics, yOffset: Int, typeMode: Boolean) {
        val d = dm.density
        val bottomPad = maxOf(imeBottomPx, navBottomPx, (48 * d).toInt())
        val extraInput = if (typeMode) (70 * d).toInt() else 0
        maxDpState = ((dm.heightPixels - yOffset - bottomPad - extraInput) / d).toInt().coerceAtLeast(160)
    }

    private fun registerGuards(app: Context) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { hide() }
        }
        screenReceiver = r
        try {
            ContextCompat.registerReceiver(
                app,
                r,
                IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (_: Exception) { }

        if (AppSwitch.allowed(app)) {
            appWatcher = AppSwitch.Watcher(app) { main.post { hide() } }.also { it.start() }
        }
    }

    fun hide() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { hide() }
            return
        }
        LookupActivity.current?.finish()
        val v = container ?: return
        container = null
        hadFocus = false
        imeBottomPx = 0
        navBottomPx = 0
        navLeftPx = 0
        navRightPx = 0
        params = null

        try {
            appCtx?.getSystemService(InputMethodManager::class.java)
                ?.hideSoftInputFromWindow(v.windowToken, 0)
        } catch (_: Exception) { }

        screenReceiver?.let { r ->
            try { appCtx?.unregisterReceiver(r) } catch (_: Exception) { }
        }
        screenReceiver = null
        appWatcher?.stop()
        appWatcher = null

        try { v.visibility = View.GONE } catch (_: Exception) { }
        try {
            wm?.removeViewImmediate(v)
        } catch (_: Exception) {
            try { wm?.removeView(v) } catch (_: Exception) { }
        }
        (v.getChildAt(0) as? ComposeView)?.disposeComposition()
        owner?.destroy()
        owner = null
    }

    private class OverlayFrame(context: Context, private val onDismiss: () -> Unit) : FrameLayout(context) {
        var imeLikelyOpen = false
        private val loc = IntArray(2)
        private var backCb: Any? = null

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (Build.VERSION.SDK_INT >= 33) {
                val cb = android.window.OnBackInvokedCallback { onDismiss() }
                backCb = cb
                findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    cb
                )
            }
        }

        override fun onDetachedFromWindow() {
            if (Build.VERSION.SDK_INT >= 33) {
                val cb = backCb as? android.window.OnBackInvokedCallback
                if (cb != null) findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(cb)
                backCb = null
            }
            super.onDetachedFromWindow()
        }

        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            if (hasWindowFocus) hadFocus = true
            else if (hadFocus) onDismiss()
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                onDismiss()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                if (!isKeyboardTap(ev)) onDismiss()
                return false
            }
            return super.dispatchTouchEvent(ev)
        }

        private fun isKeyboardTap(ev: MotionEvent): Boolean {
            getLocationOnScreen(loc)
            val screenX = loc[0] + ev.x
            val screenY = loc[1] + ev.y
            val dm = resources.displayMetrics
            val w = dm.widthPixels
            val h = dm.heightPixels
            val d = dm.density
            val gestureBottom = maxOf(navBottomPx, (28 * d).toInt())

            if (screenY >= h - gestureBottom) return false
            if (navLeftPx > 0 && screenX < navLeftPx) return false
            if (navRightPx > 0 && screenX >= w - navRightPx) return false

            if (imeBottomPx > navBottomPx) {
                return screenY >= h - imeBottomPx - (12 * d)
            }
            return imeLikelyOpen && screenY >= h * 0.48f
        }
    }
}