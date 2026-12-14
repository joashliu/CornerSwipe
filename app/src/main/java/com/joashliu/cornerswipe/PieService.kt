package com.joashliu.cornerswipe

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class PieService : Service() {
    private lateinit var wm: WindowManager
    private val zones = mutableListOf<View>()
    private var previewOn = false
    private var pieView: PieView? = null
    private var activeCorner = "right" // 觸發嗰邊
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var watchdog: Runnable? = null
    private var previewExpiry: Runnable? = null
    private val iconCache = mutableMapOf<String, android.graphics.Bitmap?>()

    private fun slotIcon(slot: Slot, onReady: () -> Unit): android.graphics.Bitmap? {
        val key = slot.type + "|" + slot.value + "|" + slot.icon
        if (iconCache.containsKey(key)) return iconCache[key]
        iconCache[key] = null
        Thread {
            val bmp = try {
                if (slot.icon.startsWith("file:")) {
                    android.graphics.BitmapFactory.decodeFile(slot.icon.removePrefix("file:"))
                } else if (slot.icon.startsWith("app:")) {
                    drawableToBitmap(packageManager.getApplicationIcon(slot.icon.removePrefix("app:")))
                } else when (slot.type) {
                    Prefs.TYPE_APP -> drawableToBitmap(
                        packageManager.getApplicationIcon(slot.value))
                    Prefs.TYPE_VOICE, Prefs.TYPE_QUICK -> try {
                        drawableToBitmap(packageManager.getApplicationIcon("com.example.hello"))
                    } catch (e: Exception) { null }
                    Prefs.TYPE_WEB -> fetchWebIcon(slot.value)
                    else -> null
                }
            } catch (e: Exception) { null }
            iconCache[key] = bmp?.let { opaque(it) }
            handler.post { onReady() }
        }.start()
        return null
    }


    // 逐像素強制 alpha=255，icon 唔會有半透明感
    private fun opaque(src: android.graphics.Bitmap): android.graphics.Bitmap {
        val out = android.graphics.Bitmap.createBitmap(src.width, src.height,
            android.graphics.Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        c.drawBitmap(src, 0f, 0f, Paint().apply { alpha = 255 })
        out.setHasAlpha(false)
        return out
    }

    private fun fetchWebIcon(raw: String): android.graphics.Bitmap? {
        val baseUrl = if (raw.startsWith("http")) raw else "https://" + raw
        val uri = android.net.Uri.parse(baseUrl)
        val origin = uri.scheme + "://" + uri.host
        val candidates = mutableListOf<String>()
        try {
            val conn = java.net.URL(baseUrl).openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 4000; conn.readTimeout = 4000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) Chrome/120 Mobile")
            val html = conn.inputStream.bufferedReader().use { it.readText() }.take(200000)
            val linkRe = Regex("<link[^>]+rel=[\"'][^\"']*(?:apple-touch-icon|icon)[^\"']*[\"'][^>]*>", RegexOption.IGNORE_CASE)
            val hrefRe = Regex("href=[\"']([^\"']+)[\"']")
            linkRe.findAll(html).forEach { m ->
                hrefRe.find(m.value)?.groupValues?.get(1)?.let { href ->
                    candidates.add(when {
                        href.startsWith("http") -> href
                        href.startsWith("//") -> "https:" + href
                        href.startsWith("/") -> origin + href
                        else -> origin + "/" + href
                    })
                }
            }
        } catch (e: Exception) {}
        candidates.add(origin + "/favicon.ico")
        candidates.add("https://www.google.com/s2/favicons?domain=" + uri.host + "&sz=128")
        candidates.add("https://icons.duckduckgo.com/ip3/" + uri.host + ".ico")
        for (c in candidates) {
            try {
                val conn = java.net.URL(c).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 4000; conn.readTimeout = 4000
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) Chrome/120 Mobile")
                val bmp = android.graphics.BitmapFactory.decodeStream(conn.inputStream)
                if (bmp != null && bmp.width >= 16) return bmp
            } catch (e: Exception) {}
        }
        return null
    }

    private fun drawableToBitmap(d: android.graphics.drawable.Drawable): android.graphics.Bitmap {
        val size = dp(96)
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE) // 底色填實，icon 唔會有透明感
        d.setBounds(0, 0, size, size); d.draw(c)
        return bmp
    }
    private fun armWatchdog() {
        watchdog?.let { handler.removeCallbacks(it) }
        val r = Runnable { hidePie() } // 2.5 秒冇郁／收唔到放手事件就強制消失，永不卡住
        watchdog = r
        handler.postDelayed(r, 2500)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        startForeground(1, notification())
        registerReceiver(previewReceiver,
            android.content.IntentFilter("com.joashliu.cornerswipe.PREVIEW"),
            RECEIVER_NOT_EXPORTED)
        addZones()
        startKeepAlive()
    }

    // 保活：每 5 秒檢查感應區仲喺唔喺度，冇咗就自動加返，唔使人手重開服務
    private var keepAlive: Runnable? = null
    private fun startKeepAlive() {
        keepAlive?.let { handler.removeCallbacks(it) }
        val r = object : Runnable {
            override fun run() {
                try {
                    if (zones.isEmpty() || zones.any { !it.isAttachedToWindow }) {
                        removeZones(); addZones()
                    }
                } catch (e: Exception) {
                    try { removeZones(); addZones() } catch (e2: Exception) {}
                }
                handler.postDelayed(this, 3000)
            }
        }
        keepAlive = r
        handler.postDelayed(r, 3000)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        removeZones(); addZones()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 感應區仲喺度就唔重建，避免重建期間滑動冇反應
        if (intent?.getBooleanExtra("rebuild", false) == true || zones.isEmpty() || zones.any { !it.isAttachedToWindow }) {
            removeZones(); addZones()
        }
        return START_STICKY
    }

    private val previewReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            // 預覽已改喺設定畫面入面畫，服務唔再理預覽訊號，唔重建感應區
            if (previewOn) { previewOn = false; removeZones(); addZones() }
        }
    }

    override fun onDestroy() {
        keepAlive?.let { handler.removeCallbacks(it) }
        try { unregisterReceiver(previewReceiver) } catch (e: Exception) {}
        removeZones(); hidePie()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("pie", "快捷側滑", NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(this, "pie")
            .setContentTitle("快捷側滑運行中")
            .setContentText("由螢幕角落斜滑入嚟開 pie 選單")
            .setSmallIcon(android.R.drawable.ic_dialog_dialer)
            .build()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private var imeDetector: android.view.View? = null
    private var keyboardOpen = false

    // 鍵盤開住就暫停感應區，唔好阻住㩒 keyboard 掣；收起鍵盤自動恢復
    private fun addImeDetector() {
        if (imeDetector != null) return
        val view = android.view.View(this)
        view.setOnApplyWindowInsetsListener { _, insets ->
            val imeBottom = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(android.view.WindowInsets.Type.ime()).bottom
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetBottom
            }
            val open = imeBottom > dp(80)
            if (open != keyboardOpen) {
                keyboardOpen = open
                zones.forEach { it.visibility = if (open) android.view.View.GONE else android.view.View.VISIBLE }
                if (open) hidePie()
            }
            insets
        }
        val params = WindowManager.LayoutParams(
            1, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.START or Gravity.TOP
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        try { wm.addView(view, params); imeDetector = view } catch (e: Exception) {}
    }

    private fun addZones() {
        addImeDetector()
        val corner = Prefs.corner(this)
        if (corner == "left" || corner == "both") addZone("left")
        if (corner == "right" || corner == "both") addZone("right")
    }

    private fun removeZones() {
        zones.forEach { try { wm.removeView(it) } catch (e: Exception) {} }
        zones.clear()
    }

    /** 角落透明感應區：只認斜滑入嚟，普通撳掣唔做嘢 */
    private fun addZone(side: String) {
        val zone = android.widget.TextView(this).apply {
            if (previewOn) {
                text = "觸發\n區域"
                textSize = 12f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.argb(150, 0, 122, 255))
                    setStroke(dp(2), Color.argb(255, 0, 122, 255))
                }
            }
        }
        var downX = 0f; var downY = 0f; var triggered = false
        zone.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = ev.rawX; downY = ev.rawY; triggered = false; true }
                MotionEvent.ACTION_MOVE -> {
                    if (!triggered) {
                        val dx = ev.rawX - downX
                        val dy = ev.rawY - downY
                        val inward = if (side == "right") -dx else dx
                        val threshold = dp(Prefs.sensitivity(this)).toFloat()
                        // 斜滑入：向內 + 向上都要夠，唔好同系統返回手勢（純橫滑）撞
                        val tol = Prefs.angleTolerance(this) / 100f
                        val diag = inward > threshold * tol && -dy > threshold * tol &&
                            hypot(inward, -dy) > threshold
                        val flat = Prefs.anyDirection(this) &&
                            (inward > threshold || -dy > threshold)
                        if (diag || flat) {
                            triggered = true
                            activeCorner = side
                            showPie(ev.rawX, ev.rawY)
                        }
                    } else {
                        pieView?.updateTouch(ev.rawX, ev.rawY); armWatchdog()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_OUTSIDE -> {
                    if (triggered) {
                        val slot = pieView?.selectedSlot()
                        hidePie()
                        if (slot != null && ev.actionMasked == MotionEvent.ACTION_UP) {
                            vibrate()
                            Actions.run(this, slot)
                        }
                    }
                    true
                }
                else -> true
            }
        }
        val params = WindowManager.LayoutParams(
            dp(Prefs.zoneWidth(this)), dp(Prefs.zoneHeight(this)),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.BOTTOM or if (side == "right") Gravity.END else Gravity.START
        // 觸發區內排除系統返回手勢，優先俾呢個 App
        if (Build.VERSION.SDK_INT >= 29) {
            val applyExclusion = {
                zone.systemGestureExclusionRects = listOf(
                    android.graphics.Rect(0, 0, zone.width, zone.height))
            }
            zone.post { applyExclusion() }
            zone.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: android.view.View) { v.post { applyExclusion() } }
                override fun onViewDetachedFromWindow(v: android.view.View) {}
            })
        }
        if (keyboardOpen) zone.visibility = android.view.View.GONE
        try { wm.addView(zone, params); zones.add(zone) } catch (e: Exception) {}
    }

    private fun showPie(x: Float, y: Float) {
        hidePie()
        vibrate()
        val view = PieView(this, activeCorner, Prefs.slots(this))
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        params.alpha = 1f
        view.alpha = 1f
        pieView = view
        try { wm.addView(view, params) } catch (e: Exception) {}
        armWatchdog()
        view.updateTouch(x, y)
    }

    private fun hidePie() {
        watchdog?.let { handler.removeCallbacks(it) }; watchdog = null
        pieView?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        pieView = null
    }

    private fun vibrate() { if (!Prefs.haptic(this)) return
        try {
            val v = getSystemService(Vibrator::class.java)
            if (Build.VERSION.SDK_INT >= 26)
                v.vibrate(VibrationEffect.createOneShot(18, VibrationEffect.DEFAULT_AMPLITUDE))
            else @Suppress("DEPRECATION") v.vibrate(18)
        } catch (e: Exception) {}
    }

    /** 扇形 pie：一格格圓圈排喺角落弧線上，手指滑去邊格高亮邊格 */
    inner class PieView(ctx: Context, private val side: String, private val slots: List<Slot>) : View(ctx) {
        private var touchX = 0f; private var touchY = 0f
        private var selected = -1
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.TRANSPARENT }
        private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textAlign = Paint.Align.CENTER
            textSize = dp(13).toFloat(); isFakeBoldText = true
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = dp(15).toFloat(); isFakeBoldText = true
            setShadowLayer(6f, 0f, 2f, Color.BLACK)
        }

        private fun centers(): List<Pair<Float, Float>> {
            val cx = if (side == "right") width.toFloat() else 0f
            val cy = height.toFloat()
            val baseRadius = dp(Prefs.pieRadius(context) + 28).toFloat()
            val perLayer = Prefs.perLayer(context).coerceAtLeast(1)
            val layers = Prefs.layerCount(context).coerceAtLeast(1)
            val layerGap = dp(Prefs.circleSize(context) * 2 + 18).toFloat()
            val start = Math.toRadians(20.0)
            val end = Math.toRadians(84.0)
            return slots.indices.map { i ->
                val layer = (i / perLayer).coerceAtMost(layers - 1)
                val idxInLayer = i % perLayer
                val countInLayer = minOf(perLayer, slots.size - layer * perLayer).coerceAtLeast(1)
                val t = if (countInLayer == 1) 0.5 else idxInLayer.toDouble() / (countInLayer - 1)
                val ang = start + (end - start) * t
                val radius = baseRadius + layer * layerGap
                val x = cx + (if (side == "right") -1 else 1) * (cos(ang) * radius).toFloat()
                val y = cy - (sin(ang) * radius).toFloat()
                x to y
            }
        }

        fun updateTouch(x: Float, y: Float) {
            touchX = x; touchY = y
            val cs = centers()
            var best = -1; var bestDist = Float.MAX_VALUE
            cs.forEachIndexed { i, (cx, cy) ->
                val d = hypot(x - cx, y - cy)
                if (d < bestDist) { bestDist = d; best = i }
            }
            // 手指要離開角落夠遠先算揀中，滑返角落 = 取消
            val cornerX = if (side == "right") width.toFloat() else 0f
            val fromCorner = hypot(x - cornerX, y - height.toFloat())
            selected = if (fromCorner > dp(72) && bestDist < dp(96)) best else -1
            invalidate()
        }

        fun selectedSlot(): Slot? = slots.getOrNull(selected)

        override fun onDraw(canvas: Canvas) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
            val cs = centers()
            cs.forEachIndexed { i, (cx, cy) ->
                val isSel = i == selected
                val base = Prefs.circleSize(context); val r = dp(if (isSel) base + 8 else base).toFloat()
                circlePaint.alpha = 255
                circlePaint.color = if (isSel) Color.rgb(0, 122, 255) else Color.BLACK
                canvas.drawCircle(cx, cy, r, circlePaint)
                circlePaint.color = Color.WHITE
                circlePaint.style = Paint.Style.STROKE; circlePaint.strokeWidth = dp(2).toFloat()
                canvas.drawCircle(cx, cy, r, circlePaint)
                circlePaint.style = Paint.Style.FILL
                val icon = slotIcon(slots[i]) { invalidate() }
                if (icon != null) {
                    val ir = r * 0.58f
                    circlePaint.color = Color.WHITE
                    canvas.drawRoundRect(android.graphics.RectF(cx - ir, cy - ir, cx + ir, cy + ir),
                        dp(10).toFloat(), dp(10).toFloat(), circlePaint)
                    canvas.drawBitmap(icon, null,
                        android.graphics.RectF(cx - ir, cy - ir, cx + ir, cy + ir),
                        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = 255 })
                } else {
                    // 未載入到 icon 先用符號頂住，唔顯示文字
                    val glyph = if (slots[i].icon.startsWith("emoji:"))
                        slots[i].icon.removePrefix("emoji:")
                    else when (slots[i].type) {
                        Prefs.TYPE_VOICE -> "🎙"
                        Prefs.TYPE_QUICK -> "⌨"
                        Prefs.TYPE_WEB -> "🌐"
                        Prefs.TYPE_APP -> "▦"
                        else -> "⚡"
                    }
                    canvas.drawText(glyph, cx, cy + textPaint.textSize / 3, textPaint)
                }
            }
            // 手指停喺 icon 上面，附近顯示項目名稱
            if (selected >= 0) {
                val (cx, cy) = cs[selected]
                val name = slots[selected].label
                val tw = labelPaint.measureText(name)
                val pad = dp(14).toFloat()
                val ly = cy - dp(Prefs.circleSize(context) + 8) - dp(26)
                val lx = cx.coerceIn(tw / 2 + pad, width - tw / 2 - pad)
                circlePaint.color = Color.argb(230, 28, 28, 32)
                canvas.drawRoundRect(
                    android.graphics.RectF(lx - tw / 2 - pad, ly - dp(20), lx + tw / 2 + pad, ly + dp(12)),
                    dp(16).toFloat(), dp(16).toFloat(), circlePaint)
                canvas.drawText(name, lx, ly, labelPaint)
            }
        }
    }
}
