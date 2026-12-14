package com.rune.app

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.provider.Settings
import android.widget.Toast

/** Single entry point to open or close the one result window: the card (LookupActivity) or, if chosen, the overlay. */
object ResultWindow {
    /** text == null opens the type-a-word box; otherwise the word or sentence is looked up right away. */
    fun show(ctx: Context, text: String?, source: String?) {
        // Bubble: posted from a tiny invisible activity so the app counts as foreground (lets Android auto-expand the bubble).
        if (Prefs.cardMode == 2 && BubbleHelper.canBubble(ctx)) {
            LookupActivity.current?.finish()
            ResultOverlay.hide()
            val b = Intent(ctx, BubbleLauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra("text", text).putExtra("src", source)
            try { ctx.startActivity(b); return } catch (e: Exception) { CrashNote.save(ctx, "bubble launcher", e) }
        } else if (Prefs.cardMode == 2) {
            Toast.makeText(ctx.applicationContext, "Bubbles are off for Rune. Turn them on in Rune Settings > Bubble settings.", Toast.LENGTH_LONG).show()
        }
        showCard(ctx, text, source)
    }

    /** The card (or the overlay, if chosen). Also the fallback when a bubble is not possible. */
    fun showCard(ctx: Context, text: String?, source: String?) {
        // Overlay only for Aa (text == null) and scan; select > Rune and Auto Mode always use the card.
        if (Prefs.cardMode == 1 && (text == null || source == "scan") && Settings.canDrawOverlays(ctx)) {
            LookupActivity.current?.finish()
            ResultOverlay.show(ctx, text, source)
            return
        }
        ResultOverlay.hide()
        val dark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val cls: Class<*> = when (Prefs.recentsLook) {
            2 -> LookupBlackActivity::class.java
            1 -> if (dark) LookupBlackActivity::class.java else LookupWhiteActivity::class.java
            else -> LookupWhiteActivity::class.java
        }
        val i = Intent(ctx, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (text != null) i.setAction(Intent.ACTION_PROCESS_TEXT).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, text)
        if (source != null) i.putExtra("src", source)
        try {
            ctx.startActivity(i)
        } catch (e: Exception) {
            Toast.makeText(ctx.applicationContext, "Could not open the Rune window: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
    }

    fun hide() {
        LookupActivity.current?.finish()
        ResultOverlay.hide()
        BubbleHelper.dismissAny()
    }
}
