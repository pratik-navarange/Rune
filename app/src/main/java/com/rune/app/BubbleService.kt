package com.rune.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ServiceCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay

/** Lets a ComposeView live inside a Service window. */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val reg = LifecycleRegistry(this)
    private val ssc = SavedStateRegistryController.create(this)
    private val vms = ViewModelStore()
    override val lifecycle: Lifecycle get() = reg
    override val savedStateRegistry: SavedStateRegistry get() = ssc.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = vms
    init {
        ssc.performRestore(null)
        reg.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        reg.handleLifecycleEvent(Lifecycle.Event.ON_START)
        reg.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }
    fun destroy() {
        reg.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        reg.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        reg.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        vms.clear()
    }
}

/**
 * Foreground service that only hosts the floating pill. No polling and no timers while idle.
 * The pill is rebuilt when a related setting changes (side, animation, auto-hide, haptic, snap).
 */
class BubbleService : Service() {
    private lateinit var wm: WindowManager
    private var pill: ComposeView? = null
    private var owner: OverlayOwner? = null
    private var lastY = -1
    private val watched = setOf("side", "anim", "autoHide", "haptic", "snap")
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in watched) { removePill(); addPill() }
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("bubble", "Floating Bubble", NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "bubble").setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Floating Bubble is On").setContentIntent(open).setOngoing(true).build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 1, n, type)
        Prefs.sp.registerOnSharedPreferenceChangeListener(listener)
        addPill()
    }

    private fun addPill() {
        val dm = resources.displayMetrics
        val d = dm.density
        val right = Prefs.side == 1
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or (if (right) Gravity.END else Gravity.START)
        lp.x = 0
        lp.y = if (lastY >= 0) lastY else (dm.heightPixels * 0.38f).toInt()
        val maxY = dm.heightPixels - (160 * d).toInt()
        val o = OverlayOwner().also { owner = it }
        val view = ComposeView(this)
        view.setViewTreeLifecycleOwner(o)
        view.setViewTreeSavedStateRegistryOwner(o)
        view.setViewTreeViewModelStoreOwner(o)
        view.setContent {
            CompositionLocalProvider(LocalDark provides true) {
                PillUi(
                    right = right, autoHide = Prefs.autoHide,
                    onType = { startActivity(Intent(this, LookupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                    onScan = { Toast.makeText(this, "Text scanning isn\u2019t available yet.", Toast.LENGTH_SHORT).show() },
                    onDrag = { dx, dy ->
                        lp.x = lp.x + (if (right) -dx else dx).toInt()
                        lp.y = (lp.y + dy).toInt().coerceIn(0, maxY)
                        lastY = lp.y
                        wm.updateViewLayout(view, lp)
                    },
                    onDragEnd = {
                        if (Prefs.snap) {
                            val half = (23 * d).toInt()
                            val cx = if (right) dm.widthPixels - lp.x - half else lp.x + half
                            val newSide = if (cx > dm.widthPixels / 2) 1 else 0
                            if (newSide != Prefs.side) Prefs.side = newSide
                            else { lp.x = 0; wm.updateViewLayout(view, lp) }
                        }
                    }
                )
            }
        }
        wm.addView(view, lp)
        pill = view
    }

    private fun removePill() {
        pill?.let { wm.removeView(it) }
        pill = null
        owner?.destroy()
        owner = null
    }

    override fun onDestroy() {
        Prefs.sp.unregisterOnSharedPreferenceChangeListener(listener)
        removePill()
        super.onDestroy()
    }
}

/** iPhone volume-HUD style capsule: springs in from the edge, collapses to a thin handle when idle. */
@Composable
private fun PillUi(right: Boolean, autoHide: Boolean, onType: () -> Unit, onScan: () -> Unit, onDrag: (Float, Float) -> Unit, onDragEnd: () -> Unit) {
    val enter = remember { Animatable(0f) }
    var expanded by remember { mutableStateOf(true) }
    var bump by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { enter.animateTo(1f, motion()) }
    LaunchedEffect(expanded, bump) { if (expanded && autoHide) { delay(3500); expanded = false } }
    val w by animateDpAsState(if (expanded) 38.dp else 7.dp, motion(), label = "w")
    val h by animateDpAsState(if (expanded) 88.dp else 62.dp, motion(), label = "h")
    val iconAlpha by animateFloatAsState(if (expanded) 1f else 0f, motion(), label = "a")
    val shape = RoundedCornerShape(19.dp)
    val dir = if (right) 1f else -1f
    Box(
        Modifier
            .graphicsLayer { translationX = dir * (1f - enter.value) * 64.dp.toPx(); alpha = enter.value.coerceIn(0f, 1f) }
            .pointerInput(Unit) { detectDragGestures(onDragStart = { bump++ }, onDragEnd = onDragEnd) { _, drag -> onDrag(drag.x, drag.y) } }
            .then(if (!expanded) Modifier.tap { expanded = true } else Modifier)   // tap area includes the padding below
            .padding(start = if (right && !expanded) 16.dp else 0.dp, end = if (!right && !expanded) 16.dp else 0.dp)
    ) {
        Box(
            Modifier.size(w, h).clip(shape)
                .background(Color(0x9E464655)).border(0.5.dp, Color.White.copy(alpha = 0.35f), shape)
        ) {
            Column(
                Modifier.fillMaxSize().graphicsLayer { alpha = iconAlpha },
                verticalArrangement = Arrangement.SpaceAround, horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.size(30.dp).then(if (expanded) Modifier.tap { bump++; onType() } else Modifier), contentAlignment = Alignment.Center) {
                    T("Aa", 15, FontWeight.Bold, Color.White)
                }
                Box(Modifier.size(30.dp).then(if (expanded) Modifier.tap { bump++; onScan() } else Modifier), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(18.dp)) {
                        val sw = 2.2.dp.toPx()
                        drawCircle(Color.White, radius = size.width * 0.3f, center = Offset(size.width * 0.42f, size.height * 0.42f), style = Stroke(sw, cap = StrokeCap.Round))
                        drawLine(Color.White, Offset(size.width * 0.64f, size.height * 0.64f), Offset(size.width * 0.9f, size.height * 0.9f), sw, StrokeCap.Round)
                    }
                }
            }
        }
    }
}
