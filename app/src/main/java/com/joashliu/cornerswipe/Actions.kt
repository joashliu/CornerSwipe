package com.joashliu.cornerswipe

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

object Actions {
    fun run(ctx: Context, slot: Slot) {
        try {
            val intent = when (slot.type) {
                Prefs.TYPE_VOICE -> Intent(Intent.ACTION_VIEW, Uri.parse("ledgerapp://voice"))
                Prefs.TYPE_QUICK -> Intent(Intent.ACTION_VIEW, Uri.parse("ledgerapp://quickadd"))
                Prefs.TYPE_WEB -> {
                    var url = slot.value.trim()
                    if (!url.startsWith("http")) url = "https://$url"
                    Intent(Intent.ACTION_VIEW, Uri.parse(url))
                }
                Prefs.TYPE_SHORTCUT -> Intent(Intent.ACTION_VIEW, Uri.parse(slot.value.trim()))
                Prefs.TYPE_APP -> ctx.packageManager.getLaunchIntentForPackage(slot.value.trim())
                    ?: throw IllegalStateException("搵唔到呢個 App")
                else -> throw IllegalStateException("未知類型")
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(ctx, "開唔到「${slot.label}」：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
