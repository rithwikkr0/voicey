package com.voicey.voicey

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** A separate Android package with native editors for checking the real system IME. */
class EditorProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(6, 25, 6, 0)
        }
        fun editor(hint: String, type: Int, options: Int = EditorInfo.IME_ACTION_NONE) =
            EditText(this).apply {
                this.hint = hint
                minHeight = (44 * resources.displayMetrics.density).toInt()
                inputType = type
                imeOptions = options
                fields.addView(this, LinearLayout.LayoutParams(-1, -2))
            }

        val plain = editor("Voicey test editor", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        editor("Password field", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        editor("PIN field", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        editor("Private field", InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        val send = editor("Send field", InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEND)
        val status = TextView(this).apply { text = "No editor action" }
        fields.addView(status)
        send.setOnEditorActionListener { _, _, _ ->
            status.text = "An editor action was invoked"
            true
        }
        setContentView(fields)
        plain.requestFocus()
        plain.postDelayed({
            if (Build.VERSION.SDK_INT >= 30) plain.windowInsetsController?.show(WindowInsets.Type.ime())
            else getSystemService(InputMethodManager::class.java).showSoftInput(plain, InputMethodManager.SHOW_IMPLICIT)
        }, 450)
    }
}

