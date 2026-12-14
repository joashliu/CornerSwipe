package com.joashliu.cornerswipe

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 一格 pie 功能：label 顯示名，type 類型，value 目標（URL / package / deep link） */
data class Slot(var label: String, var type: String, var value: String)

object Prefs {
    const val TYPE_WEB = "web"          // 開網頁，value = URL
    const val TYPE_APP = "app"          // 開 App，value = package name
    const val TYPE_SHORTCUT = "shortcut"// 開 App shortcut / deep link，value = URI
    const val TYPE_VOICE = "voice"      // 語音記賬 ledgerapp://voice
    const val TYPE_QUICK = "quick"      // 快速記賬鍵盤 ledgerapp://quickadd

    val TYPE_NAMES = mapOf(
        TYPE_WEB to "開啟網頁",
        TYPE_APP to "開啟 App",
        TYPE_SHORTCUT to "開啟 App Shortcut／Deep Link",
        TYPE_VOICE to "語音記賬",
        TYPE_QUICK to "快速記賬鍵盤"
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("cornerswipe", Context.MODE_PRIVATE)

    fun corner(ctx: Context): String = prefs(ctx).getString("corner", "right") ?: "right" // left/right/both
    fun setCorner(ctx: Context, v: String) = prefs(ctx).edit().putString("corner", v).apply()
    fun enabled(ctx: Context): Boolean = prefs(ctx).getBoolean("enabled", false)
    fun setEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("enabled", v).apply()
    fun sensitivity(ctx: Context): Int = prefs(ctx).getInt("sensitivity", 56) // dp，滑幾遠觸發
    fun setSensitivity(ctx: Context, v: Int) = prefs(ctx).edit().putInt("sensitivity", v).apply()

    fun defaultSlots() = mutableListOf(
        Slot("語音記賬", TYPE_VOICE, ""),
        Slot("快速記賬", TYPE_QUICK, ""),
        Slot("Google", TYPE_WEB, "https://www.google.com"),
        Slot("YouTube", TYPE_WEB, "https://www.youtube.com"),
        Slot("設定", TYPE_APP, "com.android.settings")
    )

    fun slots(ctx: Context): MutableList<Slot> {
        val raw = prefs(ctx).getString("slots", null) ?: return defaultSlots()
        return try {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                Slot(o.optString("label"), o.optString("type", TYPE_WEB), o.optString("value"))
            }
        } catch (e: Exception) { defaultSlots() }
    }

    fun saveSlots(ctx: Context, slots: List<Slot>) {
        val arr = JSONArray()
        slots.forEach { arr.put(JSONObject().put("label", it.label).put("type", it.type).put("value", it.value)) }
        prefs(ctx).edit().putString("slots", arr.toString()).apply()
    }
}
