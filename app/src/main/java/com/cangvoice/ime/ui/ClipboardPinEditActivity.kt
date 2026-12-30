package com.cangvoice.ime.ui

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.cangvoice.ime.R
import com.cangvoice.ime.data.ClipboardStoreLogic
import com.cangvoice.ime.data.PrefsManager
import com.google.android.material.button.MaterialButton

/**
 * Lightweight floating Material 3 dialog Activity for editing (or creating) a pinned
 * clipboard snippet while keeping the user's real keyboard (倉語輸入) active underneath.
 */
class ClipboardPinEditActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private var clipId: String? = null
    private lateinit var editText: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PrefsManager(this)
        clipId = intent.getStringExtra(EXTRA_CLIP_ID)
        val initialText = intent.getStringExtra(EXTRA_CLIP_TEXT).orEmpty()
        val isNew = clipId.isNullOrBlank()

        val d = resources.displayMetrics.density
        val root = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            val padH = (20 * d).toInt()
            val padV = (16 * d).toInt()
            setPadding(padH, padV, padH, padV)
            setOnClickListener { finish() }
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@ClipboardPinEditActivity, R.color.brand_card))
                cornerRadius = 22f * d
            }
            elevation = 10f * d
            val p = (18 * d).toInt()
            setPadding(p, p, p, (14 * d).toInt())
            isClickable = true
            isFocusable = true
        }

        val title = TextView(this).apply {
            text = if (isNew) "📌 新增釘選文字" else "📌 編輯已釘選文字"
            textSize = 17f
            paint.isFakeBoldText = true
            setTextColor(ContextCompat.getColor(this@ClipboardPinEditActivity, R.color.brand_text_primary))
        }
        card.addView(title, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = (12 * d).toInt()
        })

        editText = EditText(this).apply {
            setText(initialText)
            setSelection(text.length)
            hint = "輸入常用文字、地址、電郵或回覆範本…"
            textSize = 15.5f
            gravity = Gravity.TOP or Gravity.START
            minLines = 3
            maxLines = 7
            setTextColor(ContextCompat.getColor(this@ClipboardPinEditActivity, R.color.brand_text_primary))
            setHintTextColor(ContextCompat.getColor(this@ClipboardPinEditActivity, R.color.brand_text_secondary))
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@ClipboardPinEditActivity, R.color.brand_surface))
                cornerRadius = 14f * d
                setStroke(
                    (1.2f * d).toInt().coerceAtLeast(1),
                    ContextCompat.getColor(this@ClipboardPinEditActivity, R.color.brand_divider)
                )
            }
            val ep = (12 * d).toInt()
            setPadding(ep, ep, ep, ep)
        }
        card.addView(editText, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = (14 * d).toInt()
        })

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }

        val btnCancel = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "取消"
            setOnClickListener { finish() }
        }
        btnRow.addView(btnCancel, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            marginEnd = (10 * d).toInt()
        })

        val btnSave = MaterialButton(this).apply {
            text = "儲存"
            setOnClickListener { saveAndClose() }
        }
        btnRow.addView(btnSave, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        card.addView(btnRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        root.addView(card, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ))
        setContentView(root)

        editText.requestFocus()
        editText.postDelayed({
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(editText, InputMethodManager.SHOW_IMPLICIT)
        }, 120L)
    }

    private fun saveAndClose() {
        val updatedText = editText.text.toString().trim()
        if (updatedText.isEmpty()) {
            Toast.makeText(this, "內容唔可以留空", Toast.LENGTH_SHORT).show()
            return
        }
        val existing = prefs.getClipboardItems()
        val id = clipId
        val nextList = if (id.isNullOrBlank()) {
            ClipboardStoreLogic.addPinnedClip(existing, updatedText)
        } else {
            ClipboardStoreLogic.updateClipText(existing, id, updatedText)
        }
        prefs.saveClipboardItems(nextList)
        Toast.makeText(
            this,
            if (id.isNullOrBlank()) "✅ 已新增釘選文字" else "✅ 已儲存編輯",
            Toast.LENGTH_SHORT
        ).show()
        finish()
    }

    companion object {
        private const val EXTRA_CLIP_ID = "clip_id"
        private const val EXTRA_CLIP_TEXT = "clip_text"

        fun createEditIntent(context: Context, clipId: String, currentText: String): Intent =
            Intent(context, ClipboardPinEditActivity::class.java).apply {
                putExtra(EXTRA_CLIP_ID, clipId)
                putExtra(EXTRA_CLIP_TEXT, currentText)
            }

        fun createAddIntent(context: Context): Intent =
            Intent(context, ClipboardPinEditActivity::class.java)
    }
}
