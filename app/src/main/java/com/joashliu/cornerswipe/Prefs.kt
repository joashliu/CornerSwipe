package com.joashliu.cornerswipe

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 一格 pie 功能：label 顯示名，type 類型，value 目標（URL / package / deep link） */
data class Slot(var label: String, var type: String, var value: String, var icon: String = "")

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
    fun sensitivity(ctx: Context): Int = prefs(ctx).getInt("sensitivity", 40) // dp，滑幾遠觸發
    fun zoneWidth(ctx: Context): Int = prefs(ctx).getInt("zoneWidth", 36)
    fun setZoneWidth(ctx: Context, v: Int) = prefs(ctx).edit().putInt("zoneWidth", v).apply()
    fun zoneHeight(ctx: Context): Int = prefs(ctx).getInt("zoneHeight", 200)
    fun setZoneHeight(ctx: Context, v: Int) = prefs(ctx).edit().putInt("zoneHeight", v).apply()
    fun pieRadius(ctx: Context): Int = prefs(ctx).getInt("pieRadius", 168)
    fun setPieRadius(ctx: Context, v: Int) = prefs(ctx).edit().putInt("pieRadius", v).apply()
    fun circleSize(ctx: Context): Int = prefs(ctx).getInt("circleSize", 32)
    fun layerCount(ctx: Context): Int = prefs(ctx).getInt("layerCount", 1)
    fun setLayerCount(ctx: Context, v: Int) = prefs(ctx).edit().putInt("layerCount", v).apply()
    fun perLayer(ctx: Context): Int = prefs(ctx).getInt("perLayer", 5)
    fun setPerLayer(ctx: Context, v: Int) = prefs(ctx).edit().putInt("perLayer", v).apply()
    fun setCircleSize(ctx: Context, v: Int) = prefs(ctx).edit().putInt("circleSize", v).apply()
    fun haptic(ctx: Context): Boolean = prefs(ctx).getBoolean("haptic", true)
    fun setHaptic(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("haptic", v).apply()
    fun theme(ctx: Context): Int = prefs(ctx).getInt("theme", 0) // 0跟隨系統 1亮色 2暗色
    fun setTheme(ctx: Context, v: Int) = prefs(ctx).edit().putInt("theme", v).apply()
    fun anyDirection(ctx: Context): Boolean = prefs(ctx).getBoolean("anyDir", true)
    fun setAnyDirection(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("anyDir", v).apply()
    fun angleTolerance(ctx: Context): Int = prefs(ctx).getInt("angleTol", 35) // 百分比，斜滑寬容度
    fun setAngleTolerance(ctx: Context, v: Int) = prefs(ctx).edit().putInt("angleTol", v).apply()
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
                Slot(o.optString("label"), o.optString("type", TYPE_WEB), o.optString("value"), o.optString("icon"))
            }
        } catch (e: Exception) { defaultSlots() }
    }

    fun saveSlots(ctx: Context, slots: List<Slot>) {
        val arr = JSONArray()
        slots.forEach { arr.put(JSONObject().put("label", it.label).put("type", it.type).put("value", it.value).put("icon", it.icon)) }
        prefs(ctx).edit().putString("slots", arr.toString()).apply()
    }
}
