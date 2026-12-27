// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.ime

import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import gg.neighbor.musedive.R
import gg.neighbor.musedive.museDive

/**
 * MuseDive's own keyboard, for apps that hide their text field from accessibility (WeChat):
 * `phone.type` cannot find a focused node there, and the accessibility input method needs
 * Android 13+. When this keyboard is the current one, Muse's text arrives over the existing
 * gadget link as a normal `phone.type` command and is committed here with commitText, which
 * needs no accessibility node at all.
 *
 * Privacy: this keyboard records nothing. It never reads, stores or uploads what the owner
 * types by hand — it has no letter keys to type with. The only text it commits is the text
 * Muse sends through `phone.type`, and even that is refused while paused, in a never-read
 * app, or in a password field.
 */
class MuseImeService : InputMethodService() {

    private var status: TextView? = null

    /** The last text Muse committed here, only so phone.type's read-back can pass in editors
     *  that hide their text. Cleared whenever a new field starts; never stored or sent. */
    @Volatile
    var lastCommitted: String? = null
        private set

    override fun onCreate() {
        super.onCreate()
        current = this
    }

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val label = TextView(this).apply {
            text = getString(R.string.ime_keyboard_status)
            setPadding(pad, pad, pad, pad / 2)
        }
        status = label
        fun key(textRes: Int, action: () -> Unit) = Button(this).apply {
            text = getString(textRes)
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(key(R.string.ime_key_switch) { getSystemService(InputMethodManager::class.java)?.showInputMethodPicker() })
            addView(key(R.string.ime_key_delete) { deleteOne() })
            addView(key(R.string.ime_key_enter) { sendEnter() })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label)
            addView(row)
        }
    }

    override fun onStartInput(info: EditorInfo?, restarting: Boolean) {
        super.onStartInput(info, restarting)
        if (!restarting) lastCommitted = null
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        status?.text = getString(
            if (refusal() == null) R.string.ime_keyboard_status else R.string.ime_keyboard_blocked,
        )
    }

    /** Why Muse's text must not be committed right now, or null when it may. */
    fun refusal(): String? {
        val info = currentInputEditorInfo ?: return "no_editor"
        if (currentInputConnection == null) return "no_connection"
        val policy = museDive.prefs.policy.value
        if (policy.paused) return "paused"
        val pkg = info.packageName
        if (pkg != null && pkg in policy.blockedPackages) return "blocked_app"
        if (isPassword(info)) return "password_field"
        return null
    }

    private fun isPassword(info: EditorInfo): Boolean {
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        return when (info.inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    /** True while this keyboard owns a live editor, so `phone.type` may skip the node hunt. */
    fun hasEditor(): Boolean = refusal() == null

    /**
     * Commit Muse's text at the caret. With [replaceAll], select the whole field first when
     * the editor lets us read it back; editors that hide their text (the whole point of this
     * keyboard) may not, and then the text is inserted at the caret instead of replacing.
     */
    fun commit(text: String, replaceAll: Boolean): Boolean {
        if (refusal() != null) return false
        val connection = currentInputConnection ?: return false
        if (replaceAll) {
            val extracted = runCatching {
                connection.getExtractedText(ExtractedTextRequest(), 0)
            }.getOrNull()
            val length = extracted?.text?.length ?: 0
            if (length > 0) connection.setSelection(0, length)
        }
        val ok = connection.commitText(text, 1)
        if (ok) lastCommitted = text
        return ok
    }

    /**
     * What the field holds now, for `phone.type`'s read-back check. Null when the editor does
     * not expose its text — the caller then trusts the commit instead of failing the type.
     */
    fun editorText(): String? {
        if (refusal() != null) return null
        val connection = currentInputConnection ?: return null
        val extracted = runCatching {
            connection.getExtractedText(ExtractedTextRequest(), 0)
        }.getOrNull()
        return extracted?.text?.toString() ?: lastCommitted
    }

    private fun deleteOne() {
        val connection = currentInputConnection ?: return
        if (!connection.deleteSurroundingText(1, 0)) {
            connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
            connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
        }
    }

    /** Enter for phone.type / phone.key when this keyboard owns the field. */
    fun sendEnter() {
        val connection = currentInputConnection ?: return
        val action = currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)
            ?: EditorInfo.IME_ACTION_NONE
        if (action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED ||
            !connection.performEditorAction(action)
        ) {
            connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
    }

    companion object {
        @Volatile
        var current: MuseImeService? = null
            private set
    }
}
