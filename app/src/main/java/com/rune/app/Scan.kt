package com.rune.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/** Holds the captured screen in memory only. It is never written to disk. */
object ScanStore { var bitmap: Bitmap? = null }

/** Step 1: asks for screen-capture permission (Android shows its own prompt every time). */
class ScanPermissionActivity : ComponentActivity() {
    private val launcher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (r.resultCode == RESULT_OK && data != null) {
            ContextCompat.startForegroundService(this, Intent(this, CaptureService::class.java).putExtra("code", r.resultCode).putExtra("data", data))
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        launcher.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
    }
}

/** Step 2: grabs a single frame of the screen, then opens the crop screen. */
class CaptureService : Service() {
    private var done = false
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("scan", "Text Scan", NotificationManager.IMPORTANCE_MIN))
        val n = Notification.Builder(this, "scan").setSmallIcon(R.drawable.ic_stat).setContentTitle("Scanning the screen").build()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        ServiceCompat.startForeground(this, 2, n, type)   // must be running before getMediaProjection on Android 14+
        val code = intent?.getIntExtra("code", 0) ?: 0
        @Suppress("DEPRECATION")
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra("data", Intent::class.java) else intent?.getParcelableExtra("data")
        if (data == null) { stopSelf(); return START_NOT_STICKY }
        val mp = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
        capture(mp)
        return START_NOT_STICKY
    }

    private fun capture(mp: MediaProjection) {
        val dm = resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels
        val handler = Handler(Looper.getMainLooper())
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        mp.registerCallback(object : MediaProjection.Callback() { override fun onStop() {} }, handler)
        val vd = mp.createVirtualDisplay("rune-scan", w, h, dm.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, handler)
        fun finishUp() { if (done) return; done = true; vd.release(); reader.close(); mp.stop(); stopSelf() }
        reader.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            if (done) { img.close(); return@setOnImageAvailableListener }
            val plane = img.planes[0]
            val rowPad = plane.rowStride - plane.pixelStride * w
            val raw = Bitmap.createBitmap(w + rowPad / plane.pixelStride, h, Bitmap.Config.ARGB_8888)
            raw.copyPixelsFromBuffer(plane.buffer)
            img.close()
            ScanStore.bitmap = Bitmap.createBitmap(raw, 0, 0, w, h)
            startActivity(Intent(this, CropActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finishUp()
        }, handler)
        handler.postDelayed({
            if (!done) { Toast.makeText(this, "Could not capture the screen.", Toast.LENGTH_SHORT).show(); finishUp() }
        }, 4000)
    }

    override fun onDestroy() { done = true; super.onDestroy() }
}

/** Step 3: frozen screenshot, drag a box around the text, Scan, then the result sheet. */
class CropActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val bmp = ScanStore.bitmap
        if (bmp == null) { finish(); return }
        setContent {
            CompositionLocalProvider(LocalDark provides isDark()) {
                CropScreen(bmp, onText = { t ->
                    // Hand the text to the one shared result window, then leave the screenshot.
                    startActivity(
                        Intent(this, LookupActivity::class.java).setAction(Intent.ACTION_PROCESS_TEXT)
                            .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, t).putExtra("src", "scan")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    finish()
                }) { finish() }
            }
        }
    }

    override fun onDestroy() { ScanStore.bitmap = null; super.onDestroy() }
}

@Composable
fun CropScreen(bmp: Bitmap, onText: (String) -> Unit, onClose: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf("Drag the box over the text, then tap Scan") }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        var rect by remember(wPx, hPx) { mutableStateOf(Rect(wPx * 0.08f, hPx * 0.36f, wPx * 0.92f, hPx * 0.5f)) }
        Image(bitmap = bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) {
                var mode = 0   // 1 move, 2 TL, 3 TR, 4 BL, 5 BR
                detectDragGestures(onDragStart = { p ->
                    val r = rect
                    val t = 48.dp.toPx()
                    mode = when {
                        (p - r.topLeft).getDistance() < t -> 2
                        (p - r.topRight).getDistance() < t -> 3
                        (p - r.bottomLeft).getDistance() < t -> 4
                        (p - r.bottomRight).getDistance() < t -> 5
                        r.contains(p) -> 1
                        else -> 0
                    }
                }) { change, d ->
                    change.consume()
                    val r = rect
                    val min = 80.dp.toPx()
                    rect = when (mode) {
                        1 -> {
                            val dx = d.x.coerceIn(-r.left, wPx - r.right)
                            val dy = d.y.coerceIn(-r.top, hPx - r.bottom)
                            Rect(r.left + dx, r.top + dy, r.right + dx, r.bottom + dy)
                        }
                        2 -> Rect((r.left + d.x).coerceIn(0f, r.right - min), (r.top + d.y).coerceIn(0f, r.bottom - min), r.right, r.bottom)
                        3 -> Rect(r.left, (r.top + d.y).coerceIn(0f, r.bottom - min), (r.right + d.x).coerceIn(r.left + min, wPx), r.bottom)
                        4 -> Rect((r.left + d.x).coerceIn(0f, r.right - min), r.top, r.right, (r.bottom + d.y).coerceIn(r.top + min, hPx))
                        5 -> Rect(r.left, r.top, (r.right + d.x).coerceIn(r.left + min, wPx), (r.bottom + d.y).coerceIn(r.top + min, hPx))
                        else -> r
                    }
                }
            }
        ) {
            val r = rect
            val dim = Color(0x73141428)
            drawRect(dim, Offset.Zero, Size(size.width, r.top))
            drawRect(dim, Offset(0f, r.bottom), Size(size.width, size.height - r.bottom))
            drawRect(dim, Offset(0f, r.top), Size(r.left, r.height))
            drawRect(dim, Offset(r.right, r.top), Size(size.width - r.right, r.height))
            val blue = Color(0xFF0A84FF)
            drawRoundRect(blue, r.topLeft, r.size, CornerRadius(14.dp.toPx()), style = Stroke(2.dp.toPx()))
            listOf(r.topLeft, r.topRight, r.bottomLeft, r.bottomRight).forEach { drawCircle(blue, 7.dp.toPx(), it) }
        }
        Box(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 12.dp).glass(18.dp).padding(horizontal = 16.dp, vertical = 8.dp)) {
            T(if (busy) "Scanning…" else hint, 13, FontWeight.SemiBold)
        }
        run {
            Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.glass(22.dp).tap(onClose).padding(horizontal = 24.dp, vertical = 12.dp)) { T("Cancel", 15, FontWeight.SemiBold) }
                Box(Modifier.glass(22.dp).tap {
                    if (busy) return@tap
                    busy = true
                    val r = rect
                    val sx = bmp.width / wPx
                    val sy = bmp.height / hPx
                    val x = (r.left * sx).toInt().coerceIn(0, bmp.width - 1)
                    val y = (r.top * sy).toInt().coerceIn(0, bmp.height - 1)
                    val cw = (r.width * sx).toInt().coerceIn(1, bmp.width - x)
                    val ch = (r.height * sy).toInt().coerceIn(1, bmp.height - y)
                    val crop = Bitmap.createBitmap(bmp, x, y, cw, ch)
                    TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(InputImage.fromBitmap(crop, 0))
                        .addOnSuccessListener { t ->
                            busy = false
                            val s = t.text.replace("\n", " ").trim()
                            if (s.isEmpty()) hint = "No text found. Adjust the box and try again." else onText(s)
                        }
                        .addOnFailureListener { busy = false; hint = "Scanning failed. Try again." }
                }.padding(horizontal = 28.dp, vertical = 12.dp)) { T("Scan", 15, FontWeight.SemiBold, Blue()) }
            }
        }
    }
}
