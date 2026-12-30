package com.cangvoice.ime.ui

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cangvoice.ime.R
import com.cangvoice.ime.data.PrefsManager
import com.cangvoice.ime.databinding.ActivityPunctuationBinding
import com.cangvoice.ime.model.PunctuationRule
import com.cangvoice.ime.voice.SpokenPunctuationConverter
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch

class PunctuationRulesActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPunctuationBinding
    private lateinit var prefs: PrefsManager
    private lateinit var converter: SpokenPunctuationConverter
    private val rules = mutableListOf<PunctuationRule>()
    private val adapter = RulesAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPunctuationBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        rules.addAll(prefs.getPunctuationRules())
        converter = SpokenPunctuationConverter(rules)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnResetRules.setOnClickListener { confirmReset() }
        binding.btnAddRule.setOnClickListener { showRuleDialog(existing = null, position = -1) }

        binding.rvRules.layoutManager = LinearLayoutManager(this)
        binding.rvRules.adapter = adapter

        binding.etTestInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                updatePreview(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun updatePreview(input: String) {
        if (input.isEmpty()) {
            binding.tvTestOutput.text = "轉換結果會即時顯示喺呢度"
            return
        }
        converter.updateRules(rules)
        val res = converter.convert(input)
        val cmdNote = if (res.commands.isNotEmpty()) "  [指令: ${res.commands.joinToString()}]" else ""
        val display = res.convertedText.replace("\n", "↵\n")
        binding.tvTestOutput.text = "結果：$display$cmdNote"
    }

    private fun saveAndRefresh() {
        prefs.savePunctuationRules(rules)
        converter.updateRules(rules)
        adapter.notifyDataSetChanged()
        updatePreview(binding.etTestInput.text?.toString().orEmpty())
    }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle("重設為預設詞表？")
            .setMessage("會還原全部廣東話同英文標點詞表，自訂項目會被覆蓋。")
            .setPositiveButton("重設") { _, _ ->
                prefs.resetPunctuationRules()
                rules.clear()
                rules.addAll(PunctuationRule.defaultRules())
                saveAndRefresh()
                Toast.makeText(this, "已重設為預設詞表", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showRuleDialog(existing: PunctuationRule?, position: Int) {
        val d = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (18 * d).toInt()
            setPadding(p, p, p, (4 * d).toInt())
        }
        val etSpoken = EditText(this).apply {
            hint = "口語詞（例：逗號 / 飛下一行 / comma）"
            setText(existing?.spoken.orEmpty())
        }
        val etOutput = EditText(this).apply {
            hint = "輸出符號（換行請輸入 \\n，分段 \\n\\n）"
            setText(existing?.output?.replace("\n", "\\n").orEmpty())
            isEnabled = existing?.command == null
        }
        val cbEnglish = CheckBox(this).apply {
            text = "英文詞彙（使用單字邊界比對，避免誤傷）"
            isChecked = existing?.isEnglish ?: false
        }
        container.addView(etSpoken)
        container.addView(etOutput)
        container.addView(cbEnglish)

        val builder = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "新增規則" else "編輯規則")
            .setView(container)
            .setPositiveButton("儲存") { _, _ ->
                val spoken = etSpoken.text.toString().trim()
                val rawOut = etOutput.text.toString().replace("\\n", "\n")
                if (spoken.isEmpty()) {
                    Toast.makeText(this, "請輸入口語詞", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (existing == null) {
                    rules.add(
                        0,
                        PunctuationRule(
                            id = "custom_${System.currentTimeMillis()}",
                            spoken = spoken,
                            output = rawOut,
                            enabled = true,
                            isEnglish = cbEnglish.isChecked
                        )
                    )
                } else {
                    rules[position] = existing.copy(
                        spoken = spoken,
                        output = if (existing.command != null) "" else rawOut,
                        isEnglish = cbEnglish.isChecked
                    )
                }
                saveAndRefresh()
            }
            .setNegativeButton("取消", null)

        if (existing != null) {
            builder.setNeutralButton("刪除") { _, _ ->
                rules.removeAt(position)
                saveAndRefresh()
            }
        }
        builder.show()
    }

    private inner class RulesAdapter : RecyclerView.Adapter<RulesAdapter.VH>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val d = parent.resources.displayMetrics.density
            val card = MaterialCardView(parent.context).apply {
                radius = 12f * d
                cardElevation = 0.5f * d
                setCardBackgroundColor(ContextCompat.getColor(parent.context, R.color.brand_card))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (8 * d).toInt()
                }
            }
            val row = LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((14 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            }
            val textCol = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tvTitle = TextView(parent.context).apply {
                textSize = 15f
                setTextColor(ContextCompat.getColor(parent.context, R.color.brand_text_primary))
            }
            val tvSub = TextView(parent.context).apply {
                textSize = 12.5f
                setTextColor(ContextCompat.getColor(parent.context, R.color.brand_text_secondary))
            }
            val sw = MaterialSwitch(parent.context)
            textCol.addView(tvTitle)
            textCol.addView(tvSub)
            row.addView(textCol)
            row.addView(sw)
            card.addView(row)
            return VH(card, tvTitle, tvSub, sw)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val rule = rules[position]
            val targetLabel = when (rule.command) {
                PunctuationRule.CMD_DELETE_LAST_SENTENCE -> "[指令] 刪除上一句"
                PunctuationRule.CMD_DELETE_LAST_CHAR -> "[指令] 刪除上一個字"
                PunctuationRule.CMD_CLEAR_SESSION -> "[指令] 全部刪除"
                PunctuationRule.CMD_UNDO_PUNCT -> "[指令] 還原標點為原字"
                PunctuationRule.CMD_SUBMIT_ENTER -> "[指令] 觸發傳送／Enter"
                else -> when (rule.output) {
                    "\n" -> "換行 (↵)"
                    "\n\n" -> "分段 (↵↵)"
                    " " -> "空格 (␣)"
                    else -> "「${rule.output}」"
                }
            }
            holder.tvTitle.text = "「${rule.spoken}」  →  $targetLabel"
            holder.tvSub.text = if (rule.isEnglish) "英文詞彙 · 點擊編輯或刪除" else "廣東話／中文 · 點擊編輯或刪除"
            holder.sw.setOnCheckedChangeListener(null)
            holder.sw.isChecked = rule.enabled
            holder.sw.setOnCheckedChangeListener { _, isChecked ->
                val idx = holder.bindingAdapterPosition
                if (idx != RecyclerView.NO_POSITION) {
                    rules[idx] = rules[idx].copy(enabled = isChecked)
                    saveAndRefresh()
                }
            }
            holder.card.setOnClickListener {
                val idx = holder.bindingAdapterPosition
                if (idx != RecyclerView.NO_POSITION) {
                    showRuleDialog(rules[idx], idx)
                }
            }
        }

        override fun getItemCount(): Int = rules.size

        inner class VH(
            val card: MaterialCardView,
            val tvTitle: TextView,
            val tvSub: TextView,
            val sw: MaterialSwitch
        ) : RecyclerView.ViewHolder(card)
    }
}
