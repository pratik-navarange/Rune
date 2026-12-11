package com.rune.app

import android.content.Context
import android.content.Intent
import android.widget.Toast

/** Single entry point to open or close the one result window (LookupActivity). */
object ResultWindow {
    /** text == null opens the type-a-word box; otherwise the word or sentence is looked up right away. */
    fun show(ctx: Context, text: String?, source: String?) {
        val i = Intent(ctx, LookupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (text != null) i.setAction(Intent.ACTION_PROCESS_TEXT).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, text)
        if (source != null) i.putExtra("src", source)
        try {
            ctx.startActivity(i)
        } catch (e: Exception) {
            Toast.makeText(ctx.applicationContext, "Could not open the Rune window: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
    }

    fun hide() { LookupActivity.current?.finish() }
}
