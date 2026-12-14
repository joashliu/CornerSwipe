package com.joashliu.cornerswipe

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity

class MainActivity : Activity() {
    private var dark = true
    private fun bg() = if (dark) Color.rgb(18,18,22) else Color.rgb(232,236,242)
    private fun cardBg() = if (dark) Color.rgb(32,32,40) else Color.rgb(248,250,252)
    private fun fg() = if (dark) Color.WHITE else Color.rgb(24,28,36)
    private fun sub() = if (dark) Color.rgb(170,170,180) else Color.rgb(96,104,118)
    private fun btnBg() = if (dark) Color.rgb(52,52,64) else Color.rgb(220,227,238)
    private lateinit var root: LinearLayout
    private lateinit var previewView: TextView
    private var photoCallback: ((String) -> Unit)? = null

    @Deprecated("deprecated")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 777 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                val file = java.io.File(filesDir, "icon_" + System.currentTimeMillis() + ".png")
                contentResolver.openInputStream(uri)?.use { input ->
                    file.outputStream().use { input.copyTo(it) }
                }
                photoCallback?.invoke("file:" + file.absolutePath)
            } catch (e: Exception) {
                Toast.makeText(this, "讀唔到相片", Toast.LENGTH_SHORT).show()
            }
        }
        photoCallback = null
    }
    private var slots = mutableListOf<Slot>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        slots = Prefs.slots(this)
        val scroll = ScrollView(this).apply { setBackgroundColor(bg()) }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val statusH = resources.getIdentifier("status_bar_height", "dimen", "android")
                .let { if (it > 0) resources.getDimensionPixelSize(it) else 72 }
            setPadding(48, statusH + 48, 48, 96)
        }
        scroll.addView(root)
        val frame = android.widget.FrameLayout(this)
        frame.addView(scroll)
        previewView = TextView(this).apply {
            text = "觸發\n區域"; textSize = 12f; setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.argb(150, 0, 122, 255))
                setStroke(dp(2), Color.argb(255, 0, 122, 255))
            }
        }
        frame.addView(previewView)
        setContentView(frame)
        updatePreviewSize()
        render()
    }

    override fun onResume() { super.onResume(); render() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun title(text: String, size: Float = 26f) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(fg()); isFakeBoldTextSafe()
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
    }

    private fun TextView.isFakeBoldTextSafe() { paint.isFakeBoldText = true }

    private fun note(text: String) = TextView(this).apply {
        this.text = text; textSize = 14f; setTextColor(sub())
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) }
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat(); setColor(cardBg())
        }
        setPadding(dp(18), dp(16), dp(18), dp(16))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
    }

    private fun styledButton(text: String, primary: Boolean = false): Button = Button(this).apply {
        this.text = text; textSize = 15f; isAllCaps = false
        setTextColor(if (primary) Color.WHITE else fg())
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(if (primary) Color.rgb(0,122,255) else btnBg())
        }
        layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(8) }
    }

    private fun sliderRow(label: String, min: Int, max: Int, value: Int, unit: String,
                          onChange: (Int) -> Unit): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tv = TextView(this).apply {
            text = "$label：$value$unit"; textSize = 15f; setTextColor(fg())
        }
        box.addView(tv)
        box.addView(SeekBar(this).apply {
            this.max = max - min; progress = value - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    tv.text = "$label：${p + min}$unit"; onChange(p + min)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) { restartService(); showPreview() }
            })
        })
        return box
    }

    private var previewHide: Runnable? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    private fun restartService() {
        if (Prefs.enabled(this)) startForegroundService(Intent(this, PieService::class.java).putExtra("rebuild", true))
    }

    // 預覽畫喺設定 App 自己個畫面入面，物理上唔可能顯示喺其他 App
    private fun showPreview() { updatePreviewSize() }

    private fun updatePreviewSize() {
        if (!::previewView.isInitialized) return
        val corner = Prefs.corner(this)
        val lp = android.widget.FrameLayout.LayoutParams(
            dp(Prefs.zoneWidth(this)), dp(Prefs.zoneHeight(this)))
        lp.gravity = Gravity.BOTTOM or if (corner == "left") Gravity.START else Gravity.END
        previewView.layoutParams = lp
        previewView.visibility = android.view.View.VISIBLE
        // 確保服務嗰邊嘅舊預覽熄咗
        sendBroadcast(Intent("com.joashliu.cornerswipe.PREVIEW")
            .setPackage(packageName).putExtra("preview", false))
    }

    private fun render() {
        dark = when (Prefs.theme(this)) {
            1 -> false
            2 -> true
            else -> (resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        (root.parent as? ScrollView)?.setBackgroundColor(bg())
        root.removeAllViews()
        root.addView(title("快捷側滑"))
        root.addView(note("由螢幕角落向斜上方滑入，彈出 pie 選單，滑去想開嘅功能放手即執行；滑返角落放手取消。"))

        // 權限
        val hasOverlay = Settings.canDrawOverlays(this)
        root.addView(title("1. 懸浮窗權限", 18f))
        root.addView(styledButton("").apply {
            text = if (hasOverlay) "已授權 ✓" else "去授權「顯示喺其他 App 上層」"
            isEnabled = !hasOverlay
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")))
            }
        })

        // 開關
        root.addView(title("2. 服務開關", 18f))
        root.addView(Switch(this).apply {
            text = "啟用角落側滑"
            textSize = 16f; setTextColor(fg())
            isChecked = Prefs.enabled(this@MainActivity)
            setOnCheckedChangeListener { _, on ->
                if (on && !Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "要先授權懸浮窗", Toast.LENGTH_SHORT).show()
                    isChecked = false; return@setOnCheckedChangeListener
                }
                Prefs.setEnabled(this@MainActivity, on)
                if (on) startForegroundService(Intent(this@MainActivity, PieService::class.java))
                else stopService(Intent(this@MainActivity, PieService::class.java))
            }
        })

        // 觸發角
        root.addView(title("3. 觸發角", 18f))
        val corners = listOf("right" to "右下角向左上滑", "left" to "左下角向右上滑", "both" to "兩邊都得")
        corners.forEach { (value, label) ->
            root.addView(styledButton("").apply {
                text = (if (Prefs.corner(this@MainActivity) == value) "● " else "○ ") + label
                setOnClickListener {
                    Prefs.setCorner(this@MainActivity, value)
                    if (Prefs.enabled(this@MainActivity))
                        startForegroundService(Intent(this@MainActivity, PieService::class.java))
                    render()
                }
            })
        }

        // 靈敏度
        root.addView(title("4. 靈敏度（滑幾遠觸發）", 18f))
        val sensLabel = note("而家：${Prefs.sensitivity(this)}dp（細啲靈敏啲，大啲冇咁易誤觸）")
        root.addView(SeekBar(this).apply {
            max = 76; progress = Prefs.sensitivity(this@MainActivity) - 24
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    Prefs.setSensitivity(this@MainActivity, p + 24)
                    sensLabel.text = "而家：${p + 24}dp（細啲靈敏啲，大啲冇咁易誤觸）"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })
        root.addView(sensLabel)

        // 感應區同 pie 外觀
        root.addView(title("5. 感應區同 Pie 設定", 18f))
        val cardBox = card()
        val themeNames = listOf("跟隨系統", "亮色", "暗色")
        cardBox.addView(styledButton("外觀模式：${themeNames[Prefs.theme(this)]}").apply {
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity).setTitle("外觀模式")
                    .setItems(themeNames.toTypedArray()) { _, i ->
                        Prefs.setTheme(this@MainActivity, i); render()
                    }.show()
            }
        })
        cardBox.addView(sliderRow("感應區闊度", 16, 72, Prefs.zoneWidth(this), "dp") { Prefs.setZoneWidth(this, it); updatePreviewSize() })
        cardBox.addView(sliderRow("感應區高度", 80, 360, Prefs.zoneHeight(this), "dp") { Prefs.setZoneHeight(this, it); updatePreviewSize() })
        cardBox.addView(sliderRow("斜滑寬容度", 10, 70, Prefs.angleTolerance(this), "%") { Prefs.setAngleTolerance(this, it) })
        cardBox.addView(sliderRow("Pie 半徑", 120, 240, Prefs.pieRadius(this), "dp") { Prefs.setPieRadius(this, it) })
        cardBox.addView(sliderRow("圓圈大細", 24, 48, Prefs.circleSize(this), "dp") { Prefs.setCircleSize(this, it) })
        cardBox.addView(sliderRow("Pie 層數", 1, 3, Prefs.layerCount(this), "層") { Prefs.setLayerCount(this, it) })
        cardBox.addView(sliderRow("每層數量", 2, 8, Prefs.perLayer(this), "個") { Prefs.setPerLayer(this, it) })
        cardBox.addView(styledButton("顯示觸發區域預覽").apply {
            setOnClickListener {
showPreview()
            }
        })
        cardBox.addView(Switch(this).apply {
            text = "平滑都觸發（唔使斜滑，向內或向上滑都得）"; textSize = 15f; setTextColor(fg())
            isChecked = Prefs.anyDirection(this@MainActivity)
            setOnCheckedChangeListener { _, on -> Prefs.setAnyDirection(this@MainActivity, on); restartService() }
        })
        cardBox.addView(Switch(this).apply {
            text = "觸發震動"; textSize = 15f; setTextColor(fg())
            isChecked = Prefs.haptic(this@MainActivity)
            setOnCheckedChangeListener { _, on -> Prefs.setHaptic(this@MainActivity, on) }
        })
        root.addView(cardBox)
        root.addView(note("滑唔出嚟就：感應區闊度／高度調大、靈敏度調細、斜滑寬容度調細。"))

        // Pie 格設定
        root.addView(title("6. Pie 功能格（撳入去改）", 18f))
        slots.forEachIndexed { i, slot ->
            root.addView(styledButton("").apply {
                text = "第 ${i + 1} 格：${slot.label}（${Prefs.TYPE_NAMES[slot.type] ?: slot.type}）"
                setOnClickListener { editSlot(i) }
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }
            })
        }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(styledButton("").apply {
                text = "＋ 加一格"
                setOnClickListener {
                    if (slots.size >= Prefs.layerCount(this@MainActivity) * Prefs.perLayer(this@MainActivity)) Toast.makeText(this@MainActivity, "已達層數×每層數量上限", Toast.LENGTH_SHORT).show()
                    else { slots.add(Slot("新功能", Prefs.TYPE_WEB, "https://")); saveAndRender() }
                }
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            addView(styledButton("").apply {
                text = "－ 減一格"
                setOnClickListener {
                    if (slots.size <= 2) Toast.makeText(this@MainActivity, "最少 2 格", Toast.LENGTH_SHORT).show()
                    else { slots.removeAt(slots.lastIndex); saveAndRender() }
                }
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
        })
        root.addView(note("提示：開啟 App 嗰格，撳「揀 App」可以直接揀；Shortcut 格填 deep link，例如 ledgerapp://voice。"))
    }

    private fun saveAndRender() { Prefs.saveSlots(this, slots); render() }

    private fun editSlot(index: Int) {
        val slot = slots[index]
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat(); setColor(cardBg())
            }
        }
        // Icon 預覽：圓圈入面顯示而家揀咗嘅 icon
        val iconPreview = android.widget.ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(84)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(6)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (dark) Color.rgb(44,44,48) else Color.rgb(220,227,238))
            }
            setPadding(dp(16), dp(16), dp(16), dp(16))
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        }
        val iconEmoji = TextView(this).apply {
            textSize = 40f; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(84)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(6)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (dark) Color.rgb(44,44,48) else Color.rgb(220,227,238))
            }
        }
        fun refreshIconPreview(icon: String, type: String, value: String) {
            val pkg = when {
                icon.startsWith("app:") -> icon.removePrefix("app:")
                icon.isBlank() && type == Prefs.TYPE_APP -> value
                icon.isBlank() && (type == Prefs.TYPE_VOICE || type == Prefs.TYPE_QUICK) -> "com.example.hello"
                else -> null
            }
            val emoji = when {
                icon.startsWith("emoji:") -> icon.removePrefix("emoji:")
                icon.isBlank() && type == Prefs.TYPE_WEB -> "🌐"
                else -> null
            }
            if (icon.startsWith("file:")) {
                val bmp = android.graphics.BitmapFactory.decodeFile(icon.removePrefix("file:"))
                if (bmp != null) {
                    iconPreview.setImageBitmap(bmp)
                    iconPreview.visibility = android.view.View.VISIBLE
                    iconEmoji.visibility = android.view.View.GONE
                    return
                }
            }
            if (pkg != null) {
                try {
                    iconPreview.setImageDrawable(packageManager.getApplicationIcon(pkg))
                    iconPreview.visibility = android.view.View.VISIBLE
                    iconEmoji.visibility = android.view.View.GONE
                    return
                } catch (e: Exception) {}
            }
            iconEmoji.text = emoji ?: "⚡"
            iconEmoji.visibility = android.view.View.VISIBLE
            iconPreview.visibility = android.view.View.GONE
        }
        layout.addView(iconPreview)
        layout.addView(iconEmoji)
        val labelInput = EditText(this).apply { setText(slot.label); hint = "顯示名"; setTextColor(fg()); setHintTextColor(sub()) }
        val types = Prefs.TYPE_NAMES.keys.toList()
        val typeSpinner = Spinner(this).apply {
            adapter = object : ArrayAdapter<String>(this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item, types.map { Prefs.TYPE_NAMES[it] ?: it }) {
                override fun getView(pos: Int, cv: android.view.View?, parent: android.view.ViewGroup) =
                    (super.getView(pos, cv, parent) as TextView).apply { setTextColor(fg()) }
                override fun getDropDownView(pos: Int, cv: android.view.View?, parent: android.view.ViewGroup) =
                    (super.getDropDownView(pos, cv, parent) as TextView).apply {
                        setTextColor(Color.rgb(24,28,36)); setBackgroundColor(Color.WHITE)
                    }
            }
            setSelection(types.indexOf(slot.type).coerceAtLeast(0))
        }
        val valueInput = EditText(this).apply {
            setText(slot.value); hint = "網址 / App package / deep link"; setTextColor(fg()); setHintTextColor(sub())
        }
        layout.addView(TextView(this).apply { text = "顯示名"; setTextColor(fg()) })
        layout.addView(labelInput)
        layout.addView(TextView(this).apply { text = "功能類型"; setTextColor(fg()) })
        layout.addView(typeSpinner)
        layout.addView(TextView(this).apply { text = "目標"; setTextColor(fg()) })
        layout.addView(valueInput)
        var chosenIcon = slot.icon
        val iconBtn = styledButton("").apply {
            text = "圖標：" + when {
                chosenIcon.isBlank() -> "自動（App icon／網頁 icon）"
                chosenIcon.startsWith("app:") -> "用 App icon"
                chosenIcon.startsWith("file:") -> "相簿相片"
                else -> chosenIcon.removePrefix("emoji:")
            }
            setOnClickListener {
                val emojis = listOf("🌐","🎙","⌨","⚡","⭐","❤️","🎵","📷","🛒","💬","🗺️","📰","🎮","🍔","✈️","💰")
                val opts = listOf("自動（App icon／網頁 icon）", "揀一個 App 嘅 icon", "揀相簿相片") + emojis
                AlertDialog.Builder(this@MainActivity).setTitle("揀圖標")
                    .setItems(opts.toTypedArray()) { _, which ->
                        when (which) {
                            0 -> { chosenIcon = ""; text = "圖標：自動（App icon／網頁 icon）"; refreshIconPreview(chosenIcon, types[typeSpinner.selectedItemPosition], valueInput.text.toString()) }
                            1 -> pickApp { pkg, name -> chosenIcon = "app:" + pkg; text = "圖標：" + name; refreshIconPreview(chosenIcon, slot.type, slot.value) }
                            2 -> {
                                photoCallback = { path ->
                                    chosenIcon = path; text = "圖標：相簿相片"
                                    refreshIconPreview(chosenIcon, slot.type, slot.value)
                                }
                                @Suppress("DEPRECATION")
                                startActivityForResult(
                                    Intent(Intent.ACTION_PICK,
                                        android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI), 777)
                            }
                            else -> { chosenIcon = "emoji:" + emojis[which - 3]; text = "圖標：" + emojis[which - 3]; refreshIconPreview(chosenIcon, slot.type, slot.value) }
                        }
                    }.show()
            }
        }
        refreshIconPreview(chosenIcon, slot.type, slot.value)
        layout.addView(iconBtn)
        layout.addView(styledButton("").apply {
            text = "揀 App（自動填 package）"
            setOnClickListener { pickApp { pkg, name ->
                valueInput.setText(pkg)
                if (labelInput.text.isBlank()) labelInput.setText(name)
                typeSpinner.setSelection(types.indexOf(Prefs.TYPE_APP))
            } }
        })

        // 成個彈窗自訂現代設計，唔用舊 AlertDialog 外框
        val dialog = android.app.Dialog(this)
        val titleTv = TextView(this).apply {
            text = "第 ${index + 1} 格"; textSize = 20f; setTextColor(fg())
            paint.isFakeBoldText = true; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
        layout.addView(titleTv, 0)
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) }
        }
        fun dialogBtn(label: String, primary: Boolean, action: () -> Unit) = Button(this).apply {
            text = label; textSize = 15f; isAllCaps = false
            setTextColor(if (primary) Color.WHITE else fg())
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(if (primary) Color.rgb(0,122,255) else btnBg())
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(50), 1f).apply {
                marginEnd = dp(6); marginStart = dp(6)
            }
            setOnClickListener { action() }
        }
        btnRow.addView(dialogBtn("取消", false) { dialog.dismiss() })
        btnRow.addView(dialogBtn("試下開", false) {
            Actions.run(this, Slot(labelInput.text.toString(),
                types[typeSpinner.selectedItemPosition], valueInput.text.toString().trim()))
        })
        btnRow.addView(dialogBtn("儲存", true) {
            slot.label = labelInput.text.toString().ifBlank { "功能" }
            slot.type = types[typeSpinner.selectedItemPosition]
            slot.value = valueInput.text.toString().trim()
            slot.icon = chosenIcon
            saveAndRender()
            Toast.makeText(this, "已儲存", Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        })
        layout.addView(btnRow)
        dialog.setContentView(layout)
        dialog.window?.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92).toInt(),
            android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun pickApp(onPick: (String, String) -> Unit) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .distinctBy { it.first }.sortedBy { it.second }
        AlertDialog.Builder(this)
            .setTitle("揀 App")
            .setItems(apps.map { it.second }.toTypedArray()) { _, which ->
                onPick(apps[which].first, apps[which].second)
            }
            .show()
    }
}
