package com.cangvoice.ime.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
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
import com.cangvoice.ime.databinding.ActivitySettingsBinding
import com.cangvoice.ime.update.AppUpdater
import com.cangvoice.ime.update.UpdateRelease
import java.io.File

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: PrefsManager
    private lateinit var updater: AppUpdater
    private var autoCheckedThisSession = false
    private var pendingDownloadedApk: File? = null

    private val currentVersionName: String by lazy {
        try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.2.0"
        } catch (_: Exception) {
            "1.2.0"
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

        // Sizing & position sliders
        syncSizingViews()

        binding.btnResetSizing.setOnClickListener {
            prefs.keyboardHeightPercent = 100
            prefs.keyFontScalePercent = 100
            prefs.keyboardWidthPercent = 100
            prefs.keyboardAlign = 1
            prefs.bottomPaddingDp = 6
            syncSizingViews()
            Toast.makeText(this, "已重設鍵盤大細同高低", Toast.LENGTH_SHORT).show()
        }

        binding.sbHeight.setOnSeekBarChangeListener(simpleSeek { progress, fromUser ->
            val pct = 75 + progress
            binding.tvHeightLabel.text = "鍵盤高度：$pct%"
            if (fromUser) prefs.keyboardHeightPercent = pct
        })

        binding.sbFontScale.setOnSeekBarChangeListener(simpleSeek { progress, fromUser ->
            val pct = 80 + progress
            binding.tvFontScaleLabel.text = "按鍵字體大細：$pct%"
            if (fromUser) prefs.keyFontScalePercent = pct
        })

        binding.sbWidth.setOnSeekBarChangeListener(simpleSeek { progress, fromUser ->
            val pct = 80 + progress
            binding.tvWidthLabel.text = "鍵盤闊度：$pct%"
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

        // Clipboard auto-sync settings
        binding.swClipboardSync.isChecked = prefs.clipboardAutoSync
        binding.swClipboardSync.setOnCheckedChangeListener { _, isChecked ->
            prefs.clipboardAutoSync = isChecked
        }

        binding.swClipboardExpire.isChecked = prefs.clipboardAutoExpire
        binding.swClipboardExpire.setOnCheckedChangeListener { _, isChecked ->
            prefs.clipboardAutoExpire = isChecked
        }

        // Theme selector
        when (prefs.keyboardThemeId) {
            "purple" -> binding.rbThemePurple.isChecked = true
            "oled" -> binding.rbThemeOled.isChecked = true
            "mint" -> binding.rbThemeMint.isChecked = true
            "sakura" -> binding.rbThemeSakura.isChecked = true
            else -> binding.rbThemeSystem.isChecked = true
        }
        binding.rgTheme.setOnCheckedChangeListener { _, checkedId ->
            prefs.keyboardThemeId = when (checkedId) {
                R.id.rbThemePurple -> "purple"
                R.id.rbThemeOled -> "oled"
                R.id.rbThemeMint -> "mint"
                R.id.rbThemeSakura -> "sakura"
                else -> "system"
            }
        }

        // Cangjie keycap layout selector
        when (prefs.keycapLayoutId) {
            "english_primary" -> binding.rbLayoutEnglishPrimary.isChecked = true
            "radical_only" -> binding.rbLayoutRadicalOnly.isChecked = true
            else -> binding.rbLayoutRadicalPrimary.isChecked = true
        }
        binding.rgKeycapLayout.setOnCheckedChangeListener { _, checkedId ->
            prefs.keycapLayoutId = when (checkedId) {
                R.id.rbLayoutEnglishPrimary -> "english_primary"
                R.id.rbLayoutRadicalOnly -> "radical_only"
                else -> "radical_primary"
            }
        }

        // Optional top 1–0 number row
        binding.swNumberRow.isChecked = prefs.showNumberRow
        binding.swNumberRow.setOnCheckedChangeListener { _, isChecked ->
            prefs.showNumberRow = isChecked
        }

        // Cangjie 3 vs 5
        if (prefs.cangjieVersion == 5) {
            binding.rbCj5.isChecked = true
        } else {
            binding.rbCj3.isChecked = true
        }
        binding.rgCangjieVersion.setOnCheckedChangeListener { _, checkedId ->
            prefs.cangjieVersion = if (checkedId == R.id.rbCj5) 5 else 3
        }

        // Haptic slider (0..100)
        binding.sbHaptic.progress = prefs.hapticStrength
        binding.tvHapticLabel.text = "震動強度：${prefs.hapticStrength}%"
        binding.sbHaptic.setOnSeekBarChangeListener(simpleSeek { progress, fromUser ->
            binding.tvHapticLabel.text = "震動強度：$progress%"
            if (fromUser) prefs.hapticStrength = progress
        })

        // Auto-cap English
        binding.swAutoCap.isChecked = prefs.autoCapEnglish
        binding.swAutoCap.setOnCheckedChangeListener { _, isChecked ->
            prefs.autoCapEnglish = isChecked
        }

        binding.cardPunctuationRules.setOnClickListener {
            startActivity(Intent(this, PunctuationRulesActivity::class.java))
        }

        // In-app one-tap updater
        binding.swAutoCheckUpdate.isChecked = prefs.autoCheckUpdates
        binding.swAutoCheckUpdate.setOnCheckedChangeListener { _, isChecked ->
            prefs.autoCheckUpdates = isChecked
        }
        binding.btnCheckUpdate.setOnClickListener {
            performUpdateCheck(silent = false)
        }
        binding.btnConfigUpdateUrl.setOnClickListener {
            showUpdateUrlDialog()
        }
        refreshUpdateStatusLabel()
    }

    override fun onResume() {
        super.onResume()
        refreshSetupStatus()
        syncSizingViews()
        val rules = prefs.getPunctuationRules()
        val activeCount = rules.count { it.enabled }
        binding.tvRulesSummary.text = "目前啟用 $activeCount / ${rules.size} 條規則（撳入去可新增／修改同即場測試）"

        // If user just returned from granting "Install unknown apps", resume installing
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

    private fun refreshUpdateStatusLabel() {
        val url = prefs.updateFeedUrl
        binding.tvUpdateStatus.text = if (url.isBlank()) {
            "目前版本：v$currentVersionName · 尚未設定更新來源網址（按「更新來源」填入）"
        } else {
            "目前版本：v$currentVersionName · 更新來源已設定"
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
            text = "支援 GitHub Releases API（.../releases/latest）或自訂 JSON：\n{\"version\":\"1.3.0\",\"apkUrl\":\"https://...\",\"notes\":\"更新內容\"}"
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
            if (!silent) {
                Toast.makeText(this, "請先按「更新來源」設定網址", Toast.LENGTH_SHORT).show()
                showUpdateUrlDialog()
            }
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
                if (!silent) {
                    Toast.makeText(this@SettingsActivity, "已經係最新版本！", Toast.LENGTH_SHORT).show()
                }
            }

            override fun onError(message: String) {
                binding.btnCheckUpdate.isEnabled = true
                binding.tvUpdateStatus.text = "目前版本：v$currentVersionName · $message"
                if (!silent) {
                    Toast.makeText(this@SettingsActivity, message, Toast.LENGTH_LONG).show()
                }
            }
        })
    }

    private fun showUpdateAvailableDialog(release: UpdateRelease) {
        val sizeMb = if (release.sizeBytes > 0) {
            String.format("（約 %.1f MB）", release.sizeBytes / (1024f * 1024f))
        } else {
            ""
        }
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
                val launched = updater.launchInstaller(apkFile)
                if (!launched) {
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
        binding.sbHeight.progress = prefs.keyboardHeightPercent - 75
        binding.tvHeightLabel.text = "鍵盤高度：${prefs.keyboardHeightPercent}%"

        binding.sbFontScale.progress = prefs.keyFontScalePercent - 80
        binding.tvFontScaleLabel.text = "按鍵字體大細：${prefs.keyFontScalePercent}%"

        binding.sbWidth.progress = prefs.keyboardWidthPercent - 80
        binding.tvWidthLabel.text = "鍵盤闊度：${prefs.keyboardWidthPercent}%"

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

        val e = if (isEnabled) "✅ 已啟用" else "⚠️ 未啟用"
        val s = if (isSelected) "✅ 已設為預設" else "⚠️ 未切換"
        val m = if (hasMic) "✅ 已授權" else "⚠️ 未授權"
        binding.tvSetupStatus.text = "狀態：輸入法 $e · 預設 $s · 麥克風 $m"
        binding.tvSetupStatus.setTextColor(
            ContextCompat.getColor(
                this,
                if (isEnabled && isSelected && hasMic) R.color.status_ok else R.color.status_warn
            )
        )
    }
}
