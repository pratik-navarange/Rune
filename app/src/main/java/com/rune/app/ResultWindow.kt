package com.rune.app

import android.content.Context
import android.content.Intent
import android.widget.Toast

/** Single entry point to show or remove the result: a bubble when possible, otherwise the fallback card (LookupActivity). */
object ResultWindow {
    /** text == null opens the type-a-word box; otherwise the word or sentence is looked up right away. */
    fun show(ctx: Context, text: String?, source: String?) {
        if (BubbleHelper.canBubble(ctx)) {
            LookupActivity.current?.finish()
            // Posted from a tiny invisible activity so the app counts as foreground (lets Android auto-expand the bubble).
            val b = Intent(ctx, BubbleLauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra("text", text).putExtra("src", source)
            try { ctx.startActivity(b); return } catch (e: Exception) { CrashNote.save(ctx, "bubble launcher", e) }
        } else if (BubbleHelper.supported()) {
            Toast.makeText(ctx.applicationContext, "Bubbles are off for Rune. Turn them on in Rune Settings > Bubble settings.", Toast.LENGTH_LONG).show()
        }
        showCard(ctx, text, source)
    }

    /** The fallback card. */
    fun showCard(ctx: Context, text: String?, source: String?) {
        val i = Intent(ctx, LookupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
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
        BubbleHelper.dismissAny()
    }
}
