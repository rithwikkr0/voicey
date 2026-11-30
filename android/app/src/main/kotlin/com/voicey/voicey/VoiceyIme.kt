package com.voicey.voicey

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.icu.text.BreakIterator
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.content.ClipDescription
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.widget.ScrollView
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputContentInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class VoiceyIme : InputMethodService() {
    private lateinit var container: LinearLayout
    private lateinit var store: VoiceStore
    private lateinit var recognizer: AndroidSpeech
    private var draft: String? = null
    private var raw: String? = null
    private val undo = ArrayDeque<Pair<String, Int>>()
    private var cursor = 0
    private var draftView: TextView? = null
    private var phase = ""
    private var message = ""
    private var beforeSpeech: Pair<String?, Int>? = null
    private var speechBase = ""
    private var lastSpeechText = ""
    private var speechCursor = 0
    private var expression: String? = null
    private var uncertain = false
    private var shift = false
    private var selecting = false
    private var selectionAnchor: Int? = null
    private var selectionStart = -1
    private var selectionEnd = -1
    private var panel = KeyPanel.LETTERS
    private var capsLock = false
    private var shiftedAt = 0L
    private var field = FieldPolicy.forEditor(null)
    private var layout = KeyLayout.ENGLISH
    private val words = EditorWords()
    private var wordStrip: LinearLayout? = null
    private var shareItem: MediaItem? = null
    private val privateField get() = field.restricted

    private var targetGeneration = 0
    private var composing = false
    private var correctionPreview: String? = null
    private var emojiCategory = "My set"
    private var emojiSearching = false
    private var emojiQuery = ""
    private var emojiResults: LinearLayout? = null
    private var emojiQueryView: TextView? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var heldDelete: Runnable? = null
    private val landscape get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private val rowHeight get() = if (landscape) {
        when (store.keyboardHeight) { "compact" -> 31; "tall" -> 40; else -> 35 }
    } else {
        when (store.keyboardHeight) { "compact" -> 40; "tall" -> 53; else -> 46 }
    }
    private val toolbarHeight get() = if (landscape) 34 else 42
    private val reduceMotion get() = !android.animation.ValueAnimator.areAnimatorsEnabled()
    private val dark get() = when (store.keyboardTheme) {
        "dark" -> true
        "light" -> false
        else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
    private val surface get() = Color.parseColor(if (dark) "#172321" else "#E8F0ED")
    private val tile get() = Color.parseColor(if (dark) "#293A36" else "#FAFCFB")
    private val ink get() = Color.parseColor(if (dark) "#F1F8F5" else "#152922")
    private val accent get() = Color.parseColor(if (dark) "#ACDFCD" else "#BFE5D7")

    override fun onCreate() {
        super.onCreate()
        store = VoiceStore(this)
        recognizer = AndroidSpeech(this, ::speechEvent)
    }

    override fun onCreateInputView(): View {
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(5), dp(4), dp(5), dp(if (landscape) 12 else 16))
            setBackgroundColor(surface)
        }
        render()
        return object : ScrollView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val available = MeasureSpec.getSize(heightMeasureSpec)
                val cap = (resources.displayMetrics.heightPixels * if (landscape) .78f else .72f).toInt()
                val height = if (available > 0) minOf(available, cap) else cap
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST))
            }
        }.apply {
            isFillViewport = false
            addView(container, android.widget.FrameLayout.LayoutParams(-1, -2))
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        field = FieldPolicy.forEditor(attribute)
        reset()
        selectionStart = attribute?.initialSelStart ?: -1
        selectionEnd = attribute?.initialSelEnd ?: -1
        if (canPredict()) words.reset(selectionStart, selectionEnd)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val requested = if (field.email || field.rawKeys) KeyLayout.ENGLISH else store.keyLayout
        if (layout != requested) {
            layout = requested
            words.clear()
        }
        if (canPredict()) words.reset(info?.initialSelStart ?: -1, info?.initialSelEnd ?: -1)
        if (!privateField) MicPermissionFeedback.take()?.let { message = it }
        render(animate = true)
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        selectionStart = newSelStart
        selectionEnd = newSelEnd
        if (!canPredict() || (oldSelStart == newSelStart && oldSelEnd == newSelEnd)) return
        val fragment = words.fragment
        val correction = words.correction
        words.selectionChanged(newSelStart, newSelEnd)
        if (fragment != words.fragment || correction != words.correction) {
            finishComposition()
            renderWordStrip()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::container.isInitialized && isInputViewShown) {
            container.setPadding(dp(5), dp(4), dp(5), dp(if (landscape) 12 else 16))
            render()
        }
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onFinishInputView(finishingInput: Boolean) { finishComposition(); reset(); super.onFinishInputView(finishingInput) }
    override fun onFinishInput() { finishComposition(); reset(); super.onFinishInput() }
    override fun onWindowHidden() { finishComposition(); reset(); super.onWindowHidden() }
    override fun onDestroy() { stopRepeatingDelete(); recognizer.cancel(); super.onDestroy() }

    private fun reset() {
        targetGeneration++
        stopRepeatingDelete()
        composing = false
        correctionPreview = null
        emojiSearching = false
        emojiCategory = "My set"
        emojiQuery = ""
        recognizer.cancel()
        phase = ""
        message = ""
        beforeSpeech = null
        speechBase = ""
        speechCursor = 0
        lastSpeechText = ""
        expression = null
        uncertain = false
        draft = null
        raw = null
        undo.clear()
        cursor = 0
        shift = false
        selecting = false
        selectionAnchor = null
        selectionStart = -1
        selectionEnd = -1
        capsLock = false
        shiftedAt = 0L
        words.reset()
        shareItem = null
        layout = if (field.email || field.rawKeys) KeyLayout.ENGLISH else store.keyLayout
        panel = if (field.keypad) KeyPanel.KEYPAD else KeyPanel.LETTERS
    }

    private fun render(animate: Boolean = false) {
        if (!::container.isInitialized) return
        stopRepeatingDelete()
        container.removeAllViews()
        container.setBackgroundColor(surface)
        if (animate && !reduceMotion) {
            container.animate().cancel()
            container.alpha = .9f
            container.translationY = dp(4).toFloat()
            container.animate().alpha(1f).translationY(0f).setDuration(145L).start()
        }
        draftView = null
        wordStrip = null
        val header = scrollRow()
        emojiResults = null
        emojiQueryView = null
        if (!privateField && phase.isEmpty()) {
            action(header, "Mic", "Start dictation", true, ::startSpeech)
            action(header, if (draft == null) "Draft" else "Clear", if (draft == null) "Open private draft" else "Discard draft") {
                if (draft == null) { finishComposition(); words.clear(); draft = ""; cursor = 0; message = ""; panel = KeyPanel.LETTERS } else reset()
                render()
            }
        }
        if (!field.keypad && !field.email && !field.rawKeys && phase.isEmpty()) {
            action(header, layout.shortName, "Change typing language, ${layout.label}") {
                layout = if (layout == KeyLayout.ENGLISH) KeyLayout.HINDI else KeyLayout.ENGLISH
                if (!privateField) store.keyLayout = layout
                capsLock = false
                words.clear()
                switchPanel(KeyPanel.LETTERS)
            }
        }
        if (!privateField && phase.isEmpty()) {
            action(header, "⚙", "Voicey settings") {
                finishComposition()
                openCompanion("com.voicey.voicey.KEYBOARD_SETTINGS")
            }
        }
        action(header, "Switch", "Switch keyboard") { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        message.takeIf(String::isNotEmpty)?.let { label(it) }
        shareItem?.takeIf { !privateField && panel == KeyPanel.MEDIA }?.let { item ->
            action(scrollRow(), "Share image", "Open Android share sheet") {
                runCatching { MediaLibrary(this).share(item) }.onFailure { toast("Could not open the share sheet.") }
            }
        }

        if (phase.isNotEmpty()) {
            label(phase)
            val row = row()
            if (phase != "Processing…") key(row, "Stop", marked = true) {
                recognizer.stop()
                phase = "Processing…"
                render()
            }
            key(row, "Cancel") {
                recognizer.cancel()
                beforeSpeech?.let { (text, position) -> draft = text; cursor = position }
                beforeSpeech = null
                speechBase = ""
                phase = ""
                message = "Dictation canceled."
                render()
            }
        }
        if (draft != null && !privateField) {
            draftView = TextView(this).apply {
                textSize = 16f
                setTextColor(ink)
                setPadding(dp(9), dp(4), dp(9), dp(4))
                maxLines = if (landscape) 1 else 3
                ellipsize = android.text.TextUtils.TruncateAt.START
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            container.addView(draftView)
            updateDraftView()
            if (phase.isEmpty()) {
                val edit = scrollRow()
                action(edit, "Insert", "Insert reviewed text", true, ::commitDraft)
                action(edit, "Tidy", "Apply local text cleanup") { change(Corrections.provider.correct(draft.orEmpty(), store.language)); render() }
                action(edit, "Undo", "Undo draft edit") {
                    undo.removeLastOrNull()?.let { (text, position) -> draft = text; cursor = position }
                    render()
                }
                if (raw != null) action(edit, "Raw", "Restore raw transcript") { raw?.let { change(it) }; render() }
                action(edit, "Reminder", "Review possible reminder", onClick = ::reminder)
                if (store.expressions) {
                    expression?.let { suggestion ->
                        val choice = scrollRow()
                        action(choice, "May sound ${suggestion.lowercase()} · add emoji", "Accept experimental tone suggestion") {
                            put(if (suggestion == "Energetic") " ✨" else " 🙂")
                            expression = null
                            render()
                        }
                        action(choice, "Change", "Choose a different emoji") { expression = null; switchPanel(KeyPanel.EMOJI) }
                        action(choice, "Dismiss", "Dismiss tone suggestion") { expression = null; render() }
                    }
                }
            }
        }
        if (phase.isNotEmpty()) return
        if (canPredict() && draft == null && (store.wordSuggestions || store.autoCorrect)) {
            wordStrip = scrollRow()
            renderWordStrip()
        }
        when (panel) {
            KeyPanel.EMOJI -> renderEmojiPicker()
            KeyPanel.MEDIA -> renderMedia()
            KeyPanel.KEYPAD -> field.numberRows().forEach { values ->
                val line = row()
                values.forEach { value -> key(line, value) { put(value) } }
            }
            else -> renderCharacters()
        }
        if (!emojiSearching) renderBottom()
    }

    private fun renderBottom() {
        val bottom = row()
        if (!field.keypad) {
            val letters = panel == KeyPanel.LETTERS || panel == KeyPanel.MARKS
            val label = if (letters) "123" else if (layout == KeyLayout.HINDI) "अ" else "ABC"
            key(bottom, label, weight = 1.23f, description = "Letters or symbols") {
                switchPanel(if (letters) KeyPanel.SYMBOLS else KeyPanel.LETTERS)
            }
            when {
                panel == KeyPanel.SYMBOLS || panel == KeyPanel.MORE_SYMBOLS -> {
                    key(bottom, if (panel == KeyPanel.SYMBOLS) "#+=" else "1/2", description = "Switch symbol page") {
                        switchPanel(if (panel == KeyPanel.SYMBOLS) KeyPanel.MORE_SYMBOLS else KeyPanel.SYMBOLS)
                    }
                }
                layout == KeyLayout.HINDI && letters -> {
                    key(bottom, if (panel == KeyPanel.LETTERS) "अ" else "क", description = "Hindi vowels or consonants") {
                        switchPanel(if (panel == KeyPanel.LETTERS) KeyPanel.MARKS else KeyPanel.LETTERS)
                    }
                }
            }
            if (!privateField && panel in setOf(KeyPanel.LETTERS, KeyPanel.EMOJI, KeyPanel.MEDIA)) {
                key(bottom, "☺", description = "Emoji") {
                    switchPanel(if (panel == KeyPanel.EMOJI) KeyPanel.LETTERS else KeyPanel.EMOJI)
                }
                if (draft == null) key(bottom, "▧", description = "Personal images") {
                    switchPanel(if (panel == KeyPanel.MEDIA) KeyPanel.LETTERS else KeyPanel.MEDIA)
                }
            }
        }
        key(bottom, "←", description = "Move cursor left") { move(false) }
        if (!field.keypad) key(bottom, "Space", weight = 2.5f) { put(" ") }
        key(bottom, "→", description = "Move cursor right") { move(true) }
        if (draft == null && panel == KeyPanel.LETTERS && !field.rawKeys) {
            key(bottom, if (resources.configuration.screenWidthDp < 310) "↔" else "Sel",
                description = "Toggle selection with arrow keys", marked = selecting) {
                selecting = !selecting
                selectionAnchor = null
                words.clear()
                render()
            }
        }
        if (panel == KeyPanel.LETTERS && layout == KeyLayout.ENGLISH) {
            if (field.email) key(bottom, "@") { put("@") }
            key(bottom, ".", description = "Period") { put(".") }
        }
        if (panel in setOf(KeyPanel.EMOJI, KeyPanel.MEDIA, KeyPanel.KEYPAD)) {
            key(bottom, "⌫", description = "Delete", onClick = ::delete)
        }
        val enter = when {
            draft != null || field.multiline || field.rawKeys -> "↵"
            else -> field.actionLabel ?: "Hide"
        }
        key(bottom, enter, weight = 1.55f, description = if (enter == "↵") "New line" else enter, onClick = ::enter)
    }

    private fun switchPanel(target: KeyPanel) {
        finishComposition()
        panel = target
        emojiSearching = false
        emojiQuery = ""
        shift = false
        shiftedAt = 0L
        if (target != KeyPanel.MEDIA) {
            shareItem = null
            if (message.startsWith("This field didn’t accept the image")) message = ""
        }
        // Punctuation on the symbol pages can finish the current word.
        if (target in setOf(KeyPanel.MEDIA, KeyPanel.EMOJI, KeyPanel.MARKS)) words.clear()
        render(animate = true)
    }

    private fun renderCharacters() {
        val rows = when (panel) {
            KeyPanel.SYMBOLS -> KeyRows.symbols
            KeyPanel.MORE_SYMBOLS -> KeyRows.moreSymbols
            KeyPanel.MARKS -> KeyRows.hindiMarks
            else -> if (layout == KeyLayout.HINDI) KeyRows.hindi else KeyRows.english
        }
        val latin = panel == KeyPanel.LETTERS && layout == KeyLayout.ENGLISH
        rows.forEachIndexed { index, values ->
            val line = row()
            if (index == rows.lastIndex && latin) key(line, "⇧", 1.4f, "Shift", shift || capsLock, ::shift)
            values.forEach { value ->
                val text = if (latin && (shift || capsLock)) value.uppercase() else value
                key(line, text) {
                    put(text)
                    if (shift && !capsLock) { shift = false; shiftedAt = 0L; render() }
                }
            }
            if (index == rows.lastIndex) key(line, "⌫", 1.4f, "Delete", onClick = ::delete)
        }
    }

    private fun shift() {
        val now = android.os.SystemClock.uptimeMillis()
        when {
            capsLock -> { capsLock = false; shift = false; shiftedAt = 0L }
            shiftedAt != 0L && now - shiftedAt < 420L -> { capsLock = true; shift = false; shiftedAt = 0L }
            else -> { shift = !shift; shiftedAt = now }
        }
        render()
    }

    private fun enter() {
        finishComposition()
        when {
            draft != null || field.multiline -> put("\n")
            field.rawKeys -> send(KeyEvent.KEYCODE_ENTER)
            field.actionLabel != null -> {
                words.clear()
                renderWordStrip()
                if (currentInputConnection?.performEditorAction(field.enterAction) != true) requestHideSelf(0)
            }
            else -> requestHideSelf(0)
        }
    }

    private fun canPredict() = Build.VERSION.SDK_INT >= 31 && field.allowWords && layout == KeyLayout.ENGLISH

    private fun renderWordStrip() {
        val line = wordStrip ?: return
        line.removeAllViews()
        correctionPreview = null
        line.visibility = View.GONE
        if (!canPredict() || draft != null || phase.isNotEmpty()) return
        if (words.correction != null) {
            line.visibility = View.VISIBLE
            action(line, "Undo correction", "Undo autocorrection", true, ::undoCorrection)
            return
        }
        val original = words.fragment
        val correction = EnglishWords.correction(original)
        val candidates = if (store.wordSuggestions) EnglishWords.candidates(original)
            else if (store.autoCorrect && correction != null) listOf(correction) else emptyList()
        for (candidate in candidates) {
            if (candidate == correction) correctionPreview = original
            action(line, if (candidate == correction) "→ $candidate" else candidate, "Suggest $candidate") {
                finishComposition()
                if (words.fragment != original || !replaceTypedSuffix(currentInputConnection, original, "$candidate ")) {
                    words.clear()
                    toast("The editor changed. Keep typing to see suggestions.")
                } else {
                    words.replaced(original, "$candidate ",
                        if (candidate == EnglishWords.correction(original)) EditorWords.Correction(original, candidate, " ") else null)
                }
                renderWordStrip()
            }
        }
        if (line.childCount > 0) line.visibility = View.VISIBLE
    }

    private fun undoCorrection() {
        val recent = words.correction ?: return
        val corrected = recent.replacement + recent.separator
        val original = recent.original + recent.separator
        if (canPredict() && replaceTypedSuffix(currentInputConnection, corrected, original, wholeWord = false)) {
            words.replaced(corrected, original)
        } else {
            words.clear()
            toast("The editor changed and the correction couldn’t be undone.")
        }
        renderWordStrip()
    }

    private fun beginDraftEdit() {
        val text = draft ?: return
        if (undo.size == 30) undo.removeFirst()
        undo.addLast(text to cursor)
    }
    private fun change(text: String, position: Int = text.length) {
        if (text == draft) return
        beginDraftEdit()
        draft = text
        cursor = position
        updateDraftView()
    }
    private fun updateDraftView() {
        val text = draft.orEmpty()
        val position = cursor.coerceIn(0, text.length)
        draftView?.text = if (text.isBlank()) "Draft · use the keys to edit" else
            (if (uncertain) "Review · " else "") + text.substring(0, position) + "│" + text.substring(position)
        draftView?.contentDescription = if (text.isBlank()) "Empty draft" else "Draft. $text"
    }
    private fun finishComposition() {
        if (!composing) return
        composing = false
        currentInputConnection?.finishComposingText()
    }

    private fun put(text: String) {
        val current = draft
        if (current != null) {
            change(current.substring(0, cursor) + text + current.substring(cursor), cursor + text.length)
            return
        }
        val connection = currentInputConnection ?: return
        val predict = canPredict() && (store.wordSuggestions || store.autoCorrect)
        val wordKey = text.length == 1 && text[0].let { it in 'a'..'z' || it in 'A'..'Z' }
        if (predict && wordKey && words.fragment.length < 32 && (composing || words.fragment.isEmpty())) {
            val previous = if (composing) words.fragment else ""
            if (connection.setComposingText(previous + text, 1)) {
                composing = true
                words.committed(text, true)
                renderWordStrip()
                return
            }
        }
        finishComposition()
        if (predict && store.autoCorrect && correctionPreview == words.fragment &&
            text in listOf(" ", ".", ",", "?", "!")) {
            val original = words.fragment
            val replacement = EnglishWords.correction(original)
            if (replacement != null && replaceTypedSuffix(connection, original, replacement + text)) {
                words.replaced(original, replacement + text, EditorWords.Correction(original, replacement, text))
                renderWordStrip()
                return
            }
        }
        if (field.rawKeys) {
            val keys = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(text.toCharArray())
            if (keys != null) keys.forEach { connection.sendKeyEvent(it) }
            else if (!connection.commitText(text, 1)) toast("This field did not accept text.")
            return
        }
        if (connection.commitText(text, 1)) {
            if (predict) words.committed(text, true)
        } else {
            words.clear()
            toast("This field did not accept text.")
        }
        renderWordStrip()
    }

    private fun boundary(text: String, position: Int, forward: Boolean): Int {
        val iterator = BreakIterator.getCharacterInstance().apply { setText(text) }
        val next = if (forward) iterator.following(position) else iterator.preceding(position)
        return if (next == BreakIterator.DONE) position else next
    }
    private fun move(forward: Boolean) {
        finishComposition()
        val text = draft
        if (text == null) {
            words.clear()
            renderWordStrip()
            if (!moveEditorCursor(forward)) {
                send(if (forward) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT, selecting)
            }
        }
        else { cursor = boundary(text, cursor, forward); updateDraftView() }
    }
    private fun moveEditorCursor(forward: Boolean): Boolean {
        if (privateField || Build.VERSION.SDK_INT < 31 || selectionStart < 0 || selectionEnd < 0 ||
            kotlin.math.abs(selectionStart - selectionEnd) > 64) return false
        val connection = currentInputConnection ?: return false
        return runCatching {
            val window = 24
            val around = connection.getSurroundingText(window, window, 0) ?: return false
            val text = around.text.toString()
            val from = minOf(around.selectionStart, around.selectionEnd)
            val to = maxOf(around.selectionStart, around.selectionEnd)
            if (around.offset < 0 || from !in 0..text.length || to !in from..text.length || to - from > 64) return false
            val anchor = selectionAnchor?.minus(around.offset)?.takeIf { it == from || it == to } ?: from
            val caret = if (selecting && anchor == to) from else to
            val next = if (!selecting && from != to) {
                if (forward) to else from
            } else {
                boundary(text, caret, forward)
            }
            if (from == to && next == caret) return false
            if (next == 0 && around.offset > 0 || next == text.length && text.length - to == window) return false
            val absolute = around.offset + next
            val fixed = if (selecting) around.offset + anchor else absolute
            if (!connection.setSelection(fixed, absolute)) return false
            selectionAnchor = fixed.takeIf { selecting }
            true
        }.getOrDefault(false)
    }

    private fun delete() {
        finishComposition()
        val text = draft
        if (text == null) {
            if (words.correction != null && canPredict()) {
                undoCorrection()
                return
            }
            words.clear()
            renderWordStrip()
            if (!send(KeyEvent.KEYCODE_DEL) && !field.rawKeys && selectionStart >= 0) {
                if (selectionStart == selectionEnd) currentInputConnection?.deleteSurroundingTextInCodePoints(1, 0)
                else currentInputConnection?.commitText("", 1)
            }
        }
        else if (cursor > 0) {
            val start = boundary(text, cursor, false)
            change(text.removeRange(start, cursor), start)
        }
    }
    private fun send(code: Int, select: Boolean = false): Boolean {
        val connection = currentInputConnection ?: return false
        val now = android.os.SystemClock.uptimeMillis()
        val meta = if (select) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
        val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        val handled = connection.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags))
        connection.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags))
        return handled
    }

    private fun commitDraft() {
        val text = draft?.takeIf { it.isNotBlank() } ?: return
        if (!isInputViewShown || privateField || currentInputConnection?.commitText(text, 1) != true) {
            toast("The current field did not accept the draft.")
            return
        }
        reset()
        render()
    }

    private fun startSpeech() {
        if (privateField) return
        if (!MainActivity.hasMic(this)) {
            runCatching {
                startActivity(Intent(this, MicPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure {
                message = "Allow microphone access for Voicey in Android app settings."
                render()
            }
            return
        }
        finishComposition()
        words.clear()
        beforeSpeech = draft to cursor
        speechBase = draft.orEmpty()
        lastSpeechText = ""
        speechCursor = cursor
        message = ""
        expression = null
        uncertain = false
        phase = "Starting microphone…"
        render(animate = true)
        recognizer.start(store.language, store.expressions)
    }

    private fun speechEvent(event: Map<String, Any?>) {
        if (privateField || phase.isEmpty()) return
        val previousPhase = phase
        val hadDraft = draft != null
        when (event["type"]) {
            "listening" -> if (phase != "Processing…") phase = "● Listening…"
            "processing" -> phase = "Processing…"
            "partial", "result", "error" -> {
                val final = event["type"] != "partial"
                val text = event["text"] as? String
                if (!text.isNullOrBlank()) {
                    val left = speechBase.substring(0, speechCursor)
                    val right = speechBase.substring(speechCursor)
                    val insert = (if (left.lastOrNull()?.isWhitespace() == false) " " else "") + text
                    draft = left + insert + (if (right.firstOrNull()?.isWhitespace() == false) " " else "") + right
                    cursor = left.length + insert.length
                    lastSpeechText = text
                }
                if (final) {
                    beforeSpeech?.let { (previous, position) ->
                        if (draft != previous && draft != null) {
                            if (undo.size == 30) undo.removeFirst()
                            undo.addLast(previous.orEmpty() to position)
                            if (lastSpeechText.isNotBlank()) raw = lastSpeechText
                        }
                    }
                    beforeSpeech = null
                    speechBase = ""
                    phase = ""
                    uncertain = event["uncertain"] == true || event["type"] == "error" && draft != null
                    expression = event["tone"] as? String
                    message = event["message"] as? String ?: if (uncertain) "Review the transcript before inserting." else ""
                }
            }
        }
        if (event["type"] == "partial" && hadDraft && draftView != null) updateDraftView()
        else render(animate = previousPhase != phase)
    }

    private fun openCompanion(action: String) {
        runCatching {
            startActivity(Intent(this, MainActivity::class.java).setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }.onFailure { toast("Open Voicey from your launcher.") }
    }

    private fun reminder() {
        if (privateField) return
        val proposal = ReminderParser.propose(draft.orEmpty())
        if (proposal == null) { toast("No clear first-person commitment in this draft."); return }
        ImeHandoff.offer(proposal)
        try {
            startActivity(Intent(this, MainActivity::class.java).setAction("com.voicey.voicey.PROPOSE_REMINDER")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (_: RuntimeException) { ImeHandoff.clear(); toast("Open Voicey to create a reminder.") }
    }

    private fun renderEmojiPicker() {
        val controls = scrollRow()
        if (emojiSearching) {
            action(controls, "Done", "Close emoji search") {
                emojiSearching = false
                emojiQuery = ""
                render(animate = true)
            }
            action(controls, "⌫", "Delete emoji search character") { changeEmojiQuery(emojiQuery.dropLast(1)) }
            emojiQueryView = TextView(this).apply {
                setTextColor(ink)
                textSize = 15f
                setPadding(dp(8), 0, dp(8), 0)
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                maxLines = 1
            }
            controls.addView(emojiQueryView)
        } else {
            action(controls, "Search", "Search emoji") {
                emojiSearching = true
                emojiQuery = ""
                render(animate = true)
            }
            for (category in listOf("My set", "Recent") + EmojiCatalog.categories) {
                action(controls, category, "Emoji category $category", category == emojiCategory) {
                    emojiCategory = category
                    renderEmojiResults()
                    for (i in 1 until controls.childCount) {
                        val view = controls.getChildAt(i)
                        if (view !is Button) continue
                        val active = view.text == emojiCategory
                        view.setTextColor(if (active) Color.parseColor("#173C31") else ink)
                        view.background = keyBackground(active)
                    }
                }
            }
        }

        val scroll = ScrollView(this).apply { isFillViewport = false }
        emojiResults = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(emojiResults)
        val emojiHeight = if (landscape && emojiSearching) 42 else if (landscape) 78 else 132
        container.addView(scroll, LinearLayout.LayoutParams(-1, dp(emojiHeight)))
        renderEmojiResults()
        if (emojiSearching) {
            for (values in KeyRows.english) {
                val line = row()
                for (value in values) key(line, value, description = "Emoji search $value") {
                    changeEmojiQuery(emojiQuery + value)
                }
            }
            key(row(), "Space", description = "Emoji search space") { changeEmojiQuery(emojiQuery + " ") }
        }
    }

    private fun changeEmojiQuery(value: String) {
        emojiQuery = value.take(32)
        renderEmojiResults()
    }

    private fun renderEmojiResults() {
        val results = emojiResults ?: return
        results.removeAllViews()
        emojiQueryView?.text = emojiQuery.ifEmpty { "Search emoji names" }
        val symbols = when {
            emojiSearching -> EmojiCatalog.search(emojiQuery).map { it.symbol }
            emojiCategory == "My set" -> store.selectedEmoji
            emojiCategory == "Recent" -> store.recentEmoji
            else -> EmojiCatalog.entries.filter { it.category == emojiCategory }.map { it.symbol }
        }
        if (symbols.isEmpty()) {
            results.addView(TextView(this).apply {
                text = when {
                    emojiSearching -> "No matching emoji"
                    emojiCategory == "Recent" -> "Recently selected emoji appear here"
                    else -> "Manage your emoji set in Voicey settings"
                }
                setTextColor(ink)
                setPadding(dp(8), dp(8), dp(8), dp(8))
            })
        }
        if (!emojiSearching && emojiCategory == "Recent" && symbols.isNotEmpty()) {
            val controls = LinearLayout(this)
            results.addView(controls)
            action(controls, "Clear recents", "Clear recent emoji") {
                store.clearEmojiRecents()
                renderEmojiResults()
            }
        }
        for (group in symbols.chunked(7)) {
            val line = LinearLayout(this)
            results.addView(line)
            for (symbol in group) key(line, symbol, description = "Emoji ${EmojiCatalog.name(symbol)}") {
                if (!privateField) {
                    put(symbol)
                    store.rememberEmoji(symbol)
                    if (emojiSearching) switchPanel(KeyPanel.LETTERS)
                }
            }
            repeat(7 - group.size) {
                line.addView(View(this), LinearLayout.LayoutParams(0, dp(rowHeight), 1f)
                    .apply { setMargins(dp(2), 0, dp(2), 0) })
            }
        }
    }

    private fun stopRepeatingDelete() {
        heldDelete?.let(handler::removeCallbacks)
        heldDelete = null
    }

    private fun enableRepeatDelete(button: Button) {
        button.setOnLongClickListener {
            if (store.haptics) button.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            delete()
            val repeat = object : Runnable {
                override fun run() {
                    if (!button.isAttachedToWindow || !button.isPressed || !isInputViewShown) {
                        stopRepeatingDelete()
                        return
                    }
                    delete()
                    if (heldDelete === this) handler.postDelayed(this, 75L)
                }
            }
            heldDelete = repeat
            handler.postDelayed(repeat, 125L)
            true
        }
        button.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                stopRepeatingDelete()
            }
            false
        }
    }

    private fun renderMedia() {
        val library = MediaLibrary(this)
        val items = library.list()
        if (items.isEmpty()) { label("Add personal images in the Voicey app."); return }
        val row = scrollRow()
        val generation = targetGeneration
        for (item in items) {
            action(row, item.label.take(25), item.kind + ": " + item.label) {
                if (generation != targetGeneration || !isInputViewShown || privateField) return@action
                val supports = currentInputEditorInfo?.contentMimeTypes?.any {
                    ClipDescription.compareMimeTypes(item.mime, it)
                } == true
                val accepted = Build.VERSION.SDK_INT >= 25 && supports && runCatching {
                    currentInputConnection?.commitContent(InputContentInfo(library.uri(item.id),
                        ClipDescription(item.label, arrayOf(item.mime)), null),
                        android.view.inputmethod.InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, Bundle()) == true
                }.getOrDefault(false)
                if (accepted) toast("Image handed to the editor. Review it there.")
                else {
                    shareItem = item
                    message = "This field didn’t accept the image. Use Share to choose another app."
                    render()
                }
            }
        }
    }

    private fun scrollRow(): LinearLayout {
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            scroll.addView(this)
            container.addView(scroll)
        }
    }
    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER; container.addView(this) }
    private fun label(value: String) {
        container.addView(TextView(this).apply {
            text = value
            setTextColor(ink)
            setPadding(dp(8), dp(2), dp(8), dp(4))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        })
    }
    private fun keyBackground(marked: Boolean) = android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(if (dark) 0x30FFFFFF else 0x30226B5B),
        GradientDrawable().apply {
            cornerRadius = dp(9).toFloat()
            setColor(if (marked) accent else tile)
        },
        null
    )

    private fun newButton(text: String, description: String, marked: Boolean, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            contentDescription = description
            isAllCaps = false
            setSingleLine(true)
            ellipsize = android.text.TextUtils.TruncateAt.END
            textSize = if (text in EmojiCatalog.symbols) (if (landscape) 17f else 20f) else 13f
            minWidth = 0
            minimumWidth = 0
            includeFontPadding = false
            setPadding(dp(2), 0, dp(2), 0)
            setTextColor(if (marked) Color.parseColor("#173C31") else ink)
            background = keyBackground(marked)
            setOnClickListener {
                if (store.haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
        }
    private fun key(line: LinearLayout, title: String, weight: Float = 1f, description: String = title,
        marked: Boolean = false, onClick: () -> Unit) {
        val button = newButton(title, description, marked, onClick)
        if (description == "Delete") enableRepeatDelete(button)
        if (description == "Shift") button.setOnLongClickListener {
            if (store.haptics) button.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            capsLock = !capsLock
            shift = false
            shiftedAt = 0L
            render()
            true
        }
        line.addView(button, LinearLayout.LayoutParams(0, dp(rowHeight), weight)
            .apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
    }
    private fun action(line: LinearLayout, title: String, description: String, marked: Boolean = false, onClick: () -> Unit) {
        line.addView(newButton(title, description, marked, onClick).apply { setPadding(dp(10), 0, dp(10), 0) },
            LinearLayout.LayoutParams(-2, dp(toolbarHeight)).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
    }
    private fun dp(value: Int): Int = (resources.displayMetrics.density * value + .5f).toInt()
    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_SHORT).show()
}

