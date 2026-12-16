package com.rune.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import java.util.Locale

/** One place to start and stop the floating pill. */
object Bubble {
    fun start(c: Context) { ContextCompat.startForegroundService(c, Intent(c, BubbleService::class.java)) }
    fun stop(c: Context) { c.stopService(Intent(c, BubbleService::class.java)) }
}

/** Pronunciation: Android text-to-speech with the accent chosen in Settings (US or UK). The engine is started early (warm) so a tap speaks at once. */
object Speaker {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null
    private var lang = -1          // accent already set on the engine (0 US, 1 UK)
    private var app: Context? = null

    /** Starts the speech engine in the background. Called when the app process starts and when a result window opens. */
    fun warm(c: Context) {
        if (tts != null) return
        val ctx = c.applicationContext
        app = ctx
        tts = TextToSpeech(ctx) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) { applyLang(); pending?.let { speak(it) }; pending = null }
            else { tts = null }    // engine failed to start: the next tap creates a new one
        }
    }

    /** With "Speak from IPA" on, a word that has US IPA is sent as SSML so the engine reads the IPA, not the spelling. */
    fun say(c: Context, word: String, ipa: String = "") {
        val p = ipa.trim().trim('/').replace("\"", "").replace("<", "").replace(">", "")
        val text = if (Prefs.speakIpa && Prefs.accent == 0 && p.isNotEmpty() && !word.contains(' ') && word.all { it.isLetter() || it == '-' || it == '\'' })
            "<speak><phoneme alphabet=\"ipa\" ph=\"$p\">$word</phoneme></speak>" else word
        if (tts == null) { pending = text; warm(c); return }
        if (ready) speak(text) else pending = text
    }

    /** Plays read, read (IPA rɛd), bass, bass (IPA beɪs). If the IPA versions sound different, the engine supports IPA. */
    fun test(c: Context) {
        warm(c)
        val t = tts ?: return
        if (!ready) return
        applyLang()
        fun ph(w: String, i: String) = "<speak><phoneme alphabet=\"ipa\" ph=\"$i\">$w</phoneme></speak>"
        t.speak("read", TextToSpeech.QUEUE_FLUSH, null, "t1")
        t.speak(ph("read", "rɛd"), TextToSpeech.QUEUE_ADD, null, "t2")
        t.speak("bass", TextToSpeech.QUEUE_ADD, null, "t3")
        t.speak(ph("bass", "beɪs"), TextToSpeech.QUEUE_ADD, null, "t4")
    }

    private fun applyLang() {
        val a = Prefs.accent
        if (a == lang) return
        tts?.language = if (a == 1) Locale.UK else Locale.US
        lang = a
    }

    private fun speak(word: String) {
        applyLang()
        val r = tts?.speak(word, TextToSpeech.QUEUE_FLUSH, null, "rune")
        if (r == TextToSpeech.ERROR) {
            // The engine died in the background: restart it and say the word as soon as it is back.
            try { tts?.shutdown() } catch (e: Exception) { }
            tts = null; ready = false; lang = -1; pending = word
            app?.let { warm(it) }
        }
    }
}

/** Start at Boot: restores the bubble after a restart when the setting is on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED && Prefs.boot && Prefs.bubbleOn && Settings.canDrawOverlays(c)) Bubble.start(c)
    }
}

/** Quick Settings tile that turns the bubble on or off from the notification shade. */
class RuneTileService : TileService() {
    override fun onStartListening() { refresh() }

    override fun onClick() {
        if (!Settings.canDrawOverlays(this)) {
            val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
            else { @Suppress("DEPRECATION") startActivityAndCollapse(i) }
            return
        }
        val on = !Prefs.bubbleOn
        Prefs.bubbleOn = on
        if (on) Bubble.start(this) else Bubble.stop(this)
        refresh()
    }

    private fun refresh() {
        val t = qsTile ?: return
        t.state = if (Prefs.bubbleOn && Settings.canDrawOverlays(this)) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "Rune"
        t.updateTile()
    }
}

/** Haptic tick through the vibrator (works on phones where view haptics are muted). */
object Haptics {
    @Suppress("DEPRECATION")
    fun tick(c: Context) {
        try {
            val v: Vibrator = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(VibratorManager::class.java).defaultVibrator
            else c.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (!v.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= 29) v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            else v.vibrate(VibrationEffect.createOneShot(12, 80))
        } catch (e: Exception) { }
    }
}

object AutoMode {
    /** True when the Rune Auto Mode accessibility service is switched on in Android settings. */
    fun enabled(c: Context): Boolean {
        val s = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return s.contains(c.packageName + "/")
    }
}
