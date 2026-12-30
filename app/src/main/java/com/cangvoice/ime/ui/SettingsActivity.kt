package com.cangvoice.ime.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.cangvoice.ime.R
import com.cangvoice.ime.data.PrefsManager
import com.cangvoice.ime.data.SettingsBackupManager
import com.cangvoice.ime.databinding.ActivitySettingsBinding
import com.cangvoice.ime.ime.KeyboardTheme
import com.cangvoice.ime.model.KeycapLayout
import com.cangvoice.ime.model.ToolbarConfigLogic
import com.cangvoice.ime.model.ToolbarItemState
import com.cangvoice.ime.update.AppUpdater
import com.cangvoice.ime.update.UpdateRelease
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: PrefsManager
    private lateinit var updater: AppUpdater
    private var autoCheckedThisSession = false
    private var pendingDownloadedApk: File? = null

    private val currentVersionName: String by lazy {
        try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "2.0.0"
        } catch (_: Exception) {
            "2.0.0"
        }
    }

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            Toast.makeText(this, "麥克風權限已開啟，可以用語音聽寫！", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "未獲得麥克風權限，語音聽寫暫未能使用", Toast.LENGTH_SHORT).show()
        }
        refreshSetupStatus()
    }

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val json = SettingsBackupManager.exportToJson(prefs)
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            Toast.makeText(this, "✅ 已匯出設定、個人學習記憶同標點規則", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "匯出失敗：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val raw = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            }.orEmpty()
            val summary = SettingsBackupManager.importFromJson(prefs, raw)
            syncAllControlsFromPrefs()
            Toast.makeText(
                this,
                "✅ 已還原 ${summary.restoredPrefsCount} 項設定・${summary.restoredNgramPairs} 組配詞・${summary.restoredRulesCount} 條規則",
                Toast.LENGTH_LONG
            ).show()
        } catch (e: Exception) {
            Toast.makeText(this, "匯入失敗：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = PrefsManager(this)
        updater = AppUpdater(this)

        binding.btnEnableIme.setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        binding.btnSelectIme.setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }
        binding.btnGrantMic.setOnClickListener {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }

        // Gboard-style picker rows
        binding.rowCangjieVersion.setOnClickListener { showCangjieVersionDialog() }
        binding.rowKeycapLayout.setOnClickListener { showKeycapLayoutDialog() }
        binding.rowTheme.setOnClickListener { showThemeDialog() }
        binding.rowToolbarOrder.setOnClickListener { showToolbarOrderDialog() }
        binding.rowPersonalLearningStats.setOnClickListener { showPersonalLearningDialog() }
        binding.rowPinnedClips.setOnClickListener { showPinnedClipsDialog() }
        binding.rowVoiceDefaultLang.setOnClickListener { showVoiceDefaultLangDialog() }

        // Sync initial control values BEFORE attaching change listeners so opening Settings never overwrites defaults
        syncAllControlsFromPrefs()

        // Switches
        binding.swAutoCap.setOnCheckedChangeListener { _, isChecked ->
            prefs.autoCapEnglish = isChecked
        }
        binding.swEnglishAutoCorrect.setOnCheckedChangeListener { _, isChecked ->
            prefs.englishAutoCorrect = isChecked
        }
        binding.swDoubleSpacePeriod.setOnCheckedChangeListener { _, isChecked ->
            prefs.doubleSpacePeriod = isChecked
        }
        binding.swEnterSend.setOnCheckedChangeListener { _, isChecked ->
            prefs.enterSendsInMultiline = isChecked
        }
        binding.swPersonalLearning.setOnCheckedChangeListener { _, isChecked ->
            prefs.personalLearningEnabled = isChecked
        }
        binding.swNumberRow.setOnCheckedChangeListener { _, isChecked ->
            prefs.showNumberRow = isChecked
        }
        binding.swClipboardSync.setOnCheckedChangeListener { _, isChecked ->
            prefs.clipboardAutoSync = isChecked
        }
        binding.swClipboardExpire.setOnCheckedChangeListener { _, isChecked ->
            prefs.clipboardAutoExpire = isChecked
        }
        binding.swVoiceLiveStream.setOnCheckedChangeListener { _, isChecked ->
            prefs.voiceLiveStreaming = isChecked
        }
        binding.swVoiceAutoStop.setOnCheckedChangeListener { _, isChecked ->
            prefs.voiceAutoStopOnPause = isChecked
        }
        binding.swVoiceAutoPunct.setOnCheckedChangeListener { _, isChecked ->
            prefs.voiceAutoPunctuation = isChecked
        }

        // Sizing & haptic sliders
        binding.btnResetSizing.setOnClickListener {
            prefs.keyboardHeightPercent = PrefsManager.DEFAULT_HEIGHT_PERCENT
            prefs.keyFontScalePercent = 100
            prefs.keyboardWidthPercent = 100
            prefs.keyboardAlign = 1
            prefs.bottomPaddingDp = 6
            syncSizingViews()
            Toast.makeText(this, "已重設鍵盤大細同高低（預設高度 85%）", Toast.LENGTH_SHORT).show()
        }

        binding.sbHeight.setOnSeekBarChangeListener(simpleSeek { progress, fromUser ->
            val pct = PrefsManager.MIN_HEIGHT_PERCENT + progress
            binding.tvHeightLabel.text = "高度：$pct%"
            if (fromUser) prefs.keyboardHeightPercent = pct
        })
        binding.sbFontScale.setOnSeekBarChangeListener(simpleSeek { progress, fromUser ->
            val pct = 80 + progress
            binding.tvFontScaleLabel.text = "字體大細：$pct%"
            if (fromUser) prefs.keyFontScalePercent = pct
        })
        binding.sbWidth.setOnSeekBarChangeListener(simpleSeek { progress, fromUser ->
            val pct = 80 + progress
            binding.tvWidthLabel.text = "闊度：$pct%"
            if (fromUser) prefs.keyboardWidthPercent = pct
        })
        binding.rgAlign.setOnCheckedChangeListener { _, checkedId ->
            prefs.keyboardAlign = when (checkedId) {
                R.id.rbAlignLeft -> 0
                R.id.rbAlignRight -> 2
                else -> 1
            }
        }
        binding.sbBottomLift.setOnSeekBarChangeListener(simpleSeek { progress, fromUser ->
            binding.tvBottomLiftLabel.text = "底部高低偏移：$progress dp"
            if (fromUser) prefs.bottomPaddingDp = progress
        })
        binding.sbHaptic.setOnSeekBarChangeListener(simpleSeek { progress, fromUser ->
            binding.tvHapticLabel.text = "按鍵震動強度：$progress%"
            if (fromUser) prefs.hapticStrength = progress
        })

        // Voice rules
        binding.cardPunctuationRules.setOnClickListener {
            startActivity(Intent(this, PunctuationRulesActivity::class.java))
        }

        // 1-tap JSON backup & restore
        binding.btnExportBackup.setOnClickListener {
            val dateStr = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
            exportBackupLauncher.launch("CangVoiceIME-backup-$dateStr.json")
        }
        binding.btnImportBackup.setOnClickListener {
            importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }

        // In-app updater
        binding.swAutoCheckUpdate.setOnCheckedChangeListener { _, isChecked ->
            prefs.autoCheckUpdates = isChecked
        }
        binding.btnCheckUpdate.setOnClickListener { performUpdateCheck(silent = false) }
        binding.btnConfigUpdateUrl.setOnClickListener { showUpdateUrlDialog() }
    }

    private fun syncAllControlsFromPrefs() {
        binding.swAutoCap.isChecked = prefs.autoCapEnglish
        binding.swEnglishAutoCorrect.isChecked = prefs.englishAutoCorrect
        binding.swDoubleSpacePeriod.isChecked = prefs.doubleSpacePeriod
        binding.swEnterSend.isChecked = prefs.enterSendsInMultiline
        binding.swPersonalLearning.isChecked = prefs.personalLearningEnabled
        binding.swNumberRow.isChecked = prefs.showNumberRow
        binding.swClipboardSync.isChecked = prefs.clipboardAutoSync
        binding.swClipboardExpire.isChecked = prefs.clipboardAutoExpire
        binding.swVoiceLiveStream.isChecked = prefs.voiceLiveStreaming
        binding.swVoiceAutoStop.isChecked = prefs.voiceAutoStopOnPause
        binding.swVoiceAutoPunct.isChecked = prefs.voiceAutoPunctuation
        binding.swAutoCheckUpdate.isChecked = prefs.autoCheckUpdates
        binding.sbHaptic.progress = prefs.hapticStrength
        binding.tvHapticLabel.text = "按鍵震動強度：${prefs.hapticStrength}%"
        syncSizingViews()
        refreshSummaries()
        refreshUpdateStatusLabel()
    }

    override fun onResume() {
        super.onResume()
        refreshSetupStatus()
        syncSizingViews()
        refreshSummaries()

        val pending = pendingDownloadedApk
        if (pending != null && pending.exists() && packageManager.canRequestPackageInstalls()) {
            pendingDownloadedApk = null
            updater.launchInstaller(pending)
        }

        if (!autoCheckedThisSession && prefs.autoCheckUpdates && prefs.updateFeedUrl.isNotBlank()) {
            autoCheckedThisSession = true
            performUpdateCheck(silent = true)
        }
    }

    private fun refreshSummaries() {
        binding.tvCjVersionSummary.text = if (prefs.cangjieVersion == 5) "倉頡五代" else "倉頡三代（預設）"
        binding.tvKeycapSummary.text = KeycapLayout.fromId(prefs.keycapLayoutId).displayName
        binding.tvThemeSummary.text = KeyboardTheme.fromId(prefs.keyboardThemeId).displayName

        val visibleLabels = prefs.getToolbarItems().filter { it.visible }.map {
            it.label.substringBefore("（")
        }
        binding.tvToolbarSummary.text = if (visibleLabels.isEmpty()) {
            "全部隱藏（只保留右側咪掣）"
        } else {
            visibleLabels.joinToString(" · ")
        }

        val rules = prefs.getPunctuationRules()
        val activeCount = rules.count { it.enabled }
        binding.tvRulesSummary.text = "目前啟用 $activeCount / ${rules.size} 條規則（點擊編輯／即時測試）"

        binding.tvVoiceLangSummary.text = when (prefs.voiceDefaultLang) {
            "yue-Hant-HK" -> "固定廣東話（yue-Hant-HK）"
            "en-US" -> "固定英文（en-US）"
            "cmn-Hant-TW" -> "固定國語（繁體）"
            else -> "跟隨模式（倉頡＝粵語 / EN＝英文）"
        }

        val pinnedCount = prefs.getClipboardItems().count { it.pinned }
        binding.tvPinnedClipsSummary.text = "已釘選 $pinnedCount 項 · 點擊編輯或新增"

        val learner = com.cangvoice.ime.data.PersonalPhraseLearner().apply {
            loadFromJson(prefs.loadPersonalNgramsJson())
        }
        binding.tvPersonalLearningSummary.text =
            "已記住 ${learner.totalPairCount()} 組常用配詞 · 點擊檢視／清除"
    }

    private fun showPinnedClipsDialog() {
        val pinned = prefs.getClipboardItems().filter { it.pinned }
        if (pinned.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("管理已釘選文字")
                .setMessage("暫時未有已釘選嘅剪貼簿文字。\n\n你可以喺鍵盤打開剪貼簿（📋）釘選常用文字，或者直接撳下面「新增釘選」建立。")
                .setPositiveButton("＋ 新增釘選") { _, _ ->
                    startActivity(ClipboardPinEditActivity.createAddIntent(this))
                }
                .setNegativeButton("關閉", null)
                .show()
            return
        }
        val labels = pinned.map { item ->
            val clean = item.text.replace('\n', ' ').trim()
            if (clean.length > 36) "📌 ${clean.take(36)}…" else "📌 $clean"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("點選要編輯嘅已釘選文字")
            .setItems(labels) { _, which ->
                val picked = pinned[which]
                startActivity(ClipboardPinEditActivity.createEditIntent(this, picked.id, picked.text))
            }
            .setPositiveButton("＋ 新增釘選") { _, _ ->
                startActivity(ClipboardPinEditActivity.createAddIntent(this))
            }
            .setNegativeButton("關閉", null)
            .show()
    }

    private fun showPersonalLearningDialog() {
        val learner = com.cangvoice.ime.data.PersonalPhraseLearner().apply {
            loadFromJson(prefs.loadPersonalNgramsJson())
        }
        val pairs = learner.topPairs(20)
        val message = if (pairs.isEmpty()) {
            "暫時未有個人學習紀錄。\n\n平時用倉頡、英文或語音打字後，系統會喺本機自動記低你常用嘅前後配詞（唔會上傳，密碼／電郵欄自動跳過）。"
        } else {
            pairs.joinToString("\n") { p ->
                val tag = if (p.isTrigram) " [語境]" else ""
                "• ${p.context}  →  ${p.next}（×${p.count}）$tag"
            }
        }
        AlertDialog.Builder(this)
            .setTitle("常用配詞記憶（本機離線）")
            .setMessage(message)
            .setPositiveButton("確定", null)
            .setNeutralButton("清除紀錄") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("確定清除個人學習紀錄？")
                    .setMessage("只會清除配詞記憶，唔會影響設定、剪貼簿同標點規則。")
                    .setPositiveButton("清除") { _, _ ->
                        prefs.clearPersonalNgrams()
                        refreshSummaries()
                        Toast.makeText(this, "已清除個人學習紀錄", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
            .show()
    }

    private fun showVoiceDefaultLangDialog() {
        val values = arrayOf("auto", "yue-Hant-HK", "en-US", "cmn-Hant-TW")
        val labels = arrayOf(
            "跟隨模式（倉頡＝粵語 / EN＝英文）",
            "固定廣東話（yue-Hant-HK）",
            "固定英文（en-US）",
            "固定國語（繁體）"
        )
        val checked = values.indexOf(prefs.voiceDefaultLang).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("預設語音語言")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                prefs.voiceDefaultLang = values[which]
                refreshSummaries()
                dialog.dismiss()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showCangjieVersionDialog() {
        val options = arrayOf("倉頡三代（預設）", "倉頡五代")
        val checked = if (prefs.cangjieVersion == 5) 1 else 0
        AlertDialog.Builder(this)
            .setTitle("選擇倉頡版本")
            .setSingleChoiceItems(options, checked) { dialog, which ->
                prefs.cangjieVersion = if (which == 1) 5 else 3
                refreshSummaries()
                dialog.dismiss()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showKeycapLayoutDialog() {
        val layouts = KeycapLayout.values()
        val labels = layouts.map { it.displayName }.toTypedArray()
        val checked = layouts.indexOfFirst { it.id == prefs.keycapLayoutId }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("倉頡字根鍵帽排版")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                prefs.keycapLayoutId = layouts[which].id
                refreshSummaries()
                dialog.dismiss()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showThemeDialog() {
        val themes = KeyboardTheme.values()
        val labels = themes.map { it.displayName }.toTypedArray()
        val checked = themes.indexOfFirst { it.id == prefs.keyboardThemeId }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("選擇主題配色")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                prefs.keyboardThemeId = themes[which].id
                refreshSummaries()
                dialog.dismiss()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showToolbarOrderDialog() {
        var items: List<ToolbarItemState> = prefs.getToolbarItems()
        val d = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16 * d).toInt()
            setPadding(p, (8 * d).toInt(), p, (4 * d).toInt())
        }

        val tip = TextView(this).apply {
            text = "用 ▲ / ▼ 調整左側到右側次序，或用開關控制顯示／隱藏。"
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.brand_text_secondary))
            setPadding(0, 0, 0, (10 * d).toInt())
        }
        val listHolder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun renderList() {
            listHolder.removeAllViews()
            items.forEachIndexed { idx, item ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, (4 * d).toInt(), 0, (4 * d).toInt())
                }
                val tvOrder = TextView(this).apply {
                    text = "${idx + 1}."
                    textSize = 13f
                    setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.brand_primary))
                    width = (24 * d).toInt()
                }
                val tvName = TextView(this).apply {
                    text = item.label
                    textSize = 14.5f
                    setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.brand_text_primary))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val btnUp = TextView(this).apply {
                    text = "▲"
                    textSize = 15f
                    gravity = Gravity.CENTER
                    alpha = if (idx > 0) 1f else 0.25f
                    setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.brand_primary))
                    setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
                    setOnClickListener {
                        if (idx > 0) {
                            items = ToolbarConfigLogic.moveUp(items, idx)
                            prefs.saveToolbarItems(items)
                            refreshSummaries()
                            renderList()
                        }
                    }
                }
                val btnDown = TextView(this).apply {
                    text = "▼"
                    textSize = 15f
                    gravity = Gravity.CENTER
                    alpha = if (idx < items.lastIndex) 1f else 0.25f
                    setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.brand_primary))
                    setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
                    setOnClickListener {
                        if (idx < items.lastIndex) {
                            items = ToolbarConfigLogic.moveDown(items, idx)
                            prefs.saveToolbarItems(items)
                            refreshSummaries()
                            renderList()
                        }
                    }
                }
                val sw = MaterialSwitch(this).apply {
                    isChecked = item.visible
                    setOnCheckedChangeListener { _, _ ->
                        items = ToolbarConfigLogic.toggleVisibility(items, idx)
                        prefs.saveToolbarItems(items)
                        refreshSummaries()
                    }
                }
                row.addView(tvOrder)
                row.addView(tvName)
                row.addView(btnUp)
                row.addView(btnDown)
                row.addView(sw)
                listHolder.addView(row)
            }
        }

        renderList()
        container.addView(tip)
        container.addView(listHolder)

        AlertDialog.Builder(this)
            .setTitle("自訂上方工具列次序")
            .setView(container)
            .setPositiveButton("完成") { _, _ ->
                prefs.saveToolbarItems(items)
                refreshSummaries()
            }
            .setNeutralButton("重設預設") { _, _ ->
                prefs.resetToolbarItems()
                refreshSummaries()
                Toast.makeText(this, "已重設工具列次序", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun refreshUpdateStatusLabel() {
        val url = prefs.updateFeedUrl
        binding.tvUpdateStatus.text = if (url.isBlank()) {
            "目前版本：v$currentVersionName · 尚未設定更新來源"
        } else {
            "目前版本：v$currentVersionName · 已連接 GitHub OTA"
        }
    }

    private fun showUpdateUrlDialog() {
        val d = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (18 * d).toInt()
            setPadding(p, p, p, (4 * d).toInt())
        }
        val hint = TextView(this).apply {
            text = "支援 GitHub Releases API 或自訂 version.json："
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.brand_text_secondary))
        }
        val etUrl = EditText(this).apply {
            this.hint = "https://raw.githubusercontent.com/ccymarcoccy/CangVoiceIME/ota/version.json"
            setText(prefs.updateFeedUrl)
            isSingleLine = false
            maxLines = 3
        }
        container.addView(hint)
        container.addView(etUrl)

        AlertDialog.Builder(this)
            .setTitle("設定更新來源網址")
            .setView(container)
            .setPositiveButton("儲存") { _, _ ->
                prefs.updateFeedUrl = etUrl.text.toString().trim()
                refreshUpdateStatusLabel()
                Toast.makeText(this, "已儲存更新來源", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun performUpdateCheck(silent: Boolean) {
        val feedUrl = prefs.updateFeedUrl
        if (feedUrl.isBlank()) {
            if (!silent) showUpdateUrlDialog()
            return
        }
        binding.btnCheckUpdate.isEnabled = false
        binding.tvUpdateStatus.text = "目前版本：v$currentVersionName · 檢查緊更新…"

        updater.checkForUpdate(currentVersionName, feedUrl, object : AppUpdater.CheckCallback {
            override fun onUpdateAvailable(release: UpdateRelease) {
                binding.btnCheckUpdate.isEnabled = true
                binding.tvUpdateStatus.text = "發現新版本：v${release.version}（目前 v$currentVersionName）"
                showUpdateAvailableDialog(release)
            }

            override fun onUpToDate(currentVersion: String) {
                binding.btnCheckUpdate.isEnabled = true
                binding.tvUpdateStatus.text = "✅ 已係最新版本（v$currentVersion）"
                if (!silent) Toast.makeText(this@SettingsActivity, "已經係最新版本！", Toast.LENGTH_SHORT).show()
            }

            override fun onError(message: String) {
                binding.btnCheckUpdate.isEnabled = true
                binding.tvUpdateStatus.text = "目前版本：v$currentVersionName · $message"
                if (!silent) Toast.makeText(this@SettingsActivity, message, Toast.LENGTH_LONG).show()
            }
        })
    }

    private fun showUpdateAvailableDialog(release: UpdateRelease) {
        val sizeMb = if (release.sizeBytes > 0) {
            String.format("（約 %.1f MB）", release.sizeBytes / (1024f * 1024f))
        } else ""
        AlertDialog.Builder(this)
            .setTitle("發現新版本 v${release.version}$sizeMb")
            .setMessage(release.notes.ifBlank { "包含最新功能同問題修正。" })
            .setPositiveButton("立即下載並安裝") { _, _ -> startDownloadAndInstall(release) }
            .setNegativeButton("遲啲先", null)
            .show()
    }

    private fun startDownloadAndInstall(release: UpdateRelease) {
        val d = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (20 * d).toInt()
            setPadding(p, p, p, p)
        }
        val tvProgress = TextView(this).apply {
            text = "下載中… 0%"
            textSize = 14f
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.brand_text_primary))
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (12 * d).toInt()
            }
        }
        container.addView(tvProgress)
        container.addView(bar)

        val dialog = AlertDialog.Builder(this)
            .setTitle("下載倉語輸入 v${release.version}")
            .setView(container)
            .setCancelable(false)
            .create()
        dialog.show()

        updater.downloadApk(release, object : AppUpdater.DownloadCallback {
            override fun onProgress(percent: Int, downloadedBytes: Long, totalBytes: Long) {
                bar.progress = percent
                val dlMb = downloadedBytes / (1024f * 1024f)
                val totMb = totalBytes / (1024f * 1024f)
                tvProgress.text = String.format("下載中… %d%%（%.1f / %.1f MB）", percent, dlMb, totMb)
            }

            override fun onReadyToInstall(apkFile: File) {
                dialog.dismiss()
                if (!updater.launchInstaller(apkFile)) {
                    pendingDownloadedApk = apkFile
                    Toast.makeText(
                        this@SettingsActivity,
                        "請允許「倉語輸入」安裝未知應用程式，返回後會自動繼續安裝",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }

            override fun onError(message: String) {
                dialog.dismiss()
                Toast.makeText(this@SettingsActivity, message, Toast.LENGTH_LONG).show()
            }
        })
    }

    private fun syncSizingViews() {
        binding.sbHeight.progress = (prefs.keyboardHeightPercent - PrefsManager.MIN_HEIGHT_PERCENT).coerceAtLeast(0)
        binding.tvHeightLabel.text = "高度：${prefs.keyboardHeightPercent}%"

        binding.sbFontScale.progress = prefs.keyFontScalePercent - 80
        binding.tvFontScaleLabel.text = "字體大細：${prefs.keyFontScalePercent}%"

        binding.sbWidth.progress = prefs.keyboardWidthPercent - 80
        binding.tvWidthLabel.text = "闊度：${prefs.keyboardWidthPercent}%"

        when (prefs.keyboardAlign) {
            0 -> binding.rbAlignLeft.isChecked = true
            2 -> binding.rbAlignRight.isChecked = true
            else -> binding.rbAlignCenter.isChecked = true
        }

        binding.sbBottomLift.progress = prefs.bottomPaddingDp
        binding.tvBottomLiftLabel.text = "底部高低偏移：${prefs.bottomPaddingDp} dp"
    }

    private fun simpleSeek(onChange: (Int, Boolean) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
            onChange(progress, fromUser)
        }
        override fun onStartTrackingTouch(seekBar: SeekBar?) {}
        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
    }

    private fun refreshSetupStatus() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val isEnabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val defaultIme = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        val isSelected = defaultIme.startsWith("$packageName/")
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

        val allReady = isEnabled && isSelected && hasMic
        binding.bannerSetup.background = GradientDrawable().apply {
            setColor(ContextCompat.getColor(this@SettingsActivity, if (allReady) R.color.status_ok_bg else R.color.status_warn_bg))
            cornerRadius = 18f * resources.displayMetrics.density
        }
        binding.tvSetupStatus.setTextColor(
            ContextCompat.getColor(this, if (allReady) R.color.status_ok else R.color.status_warn)
        )
        binding.tvSetupStatus.text = if (allReady) {
            "✅ 「倉語輸入」已準備就緒（啟用・預設・麥克風）"
        } else {
            val e = if (isEnabled) "✅ 啟用" else "⚠️ 啟用"
            val s = if (isSelected) "✅ 預設" else "⚠️ 預設"
            val m = if (hasMic) "✅ 麥克風" else "⚠️ 麥克風"
            "待完成設定：$e · $s · $m"
        }
    }
}
