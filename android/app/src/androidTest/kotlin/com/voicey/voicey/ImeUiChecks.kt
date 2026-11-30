package com.voicey.voicey

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Instrumentation
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/** Exercises the selected IME against a real EditText in the separate test APK. */
internal class ImeUiChecks(private val instrumentation: Instrumentation) {
    private val ui = instrumentation.uiAutomation
    private val store = VoiceStore(instrumentation.targetContext)
    private val editorHint = "Voicey test editor"
    private val testPackage = "com.voicey.voicey.test"

    fun run(case: (String, () -> Unit) -> Unit) {
        val configuration = ui.serviceInfo
        configuration.flags = configuration.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        ui.serviceInfo = configuration
        val savedLayout = store.keyLayout
        val savedSuggestions = store.wordSuggestions
        val savedCorrection = store.autoCorrect
        val savedRecents = store.recentEmoji

        try {
            case("System IME types, corrects and undoes in a separate Android editor") {
                configure(autocorrect = true)
                launch()
                type("teh")
                check(hasKey("Suggest the")) { "Expected the typo suggestion for the current word." }
                key("Space")
                expectText(editorHint, "the ")
                key("Undo autocorrection")
                expectText(editorHint, "teh ")
                type("hel")
                key("Suggest hello")
                expectText(editorHint, "teh hello ")
                key("New line")
                key("Shift")
                key("H")
                expectText(editorHint, "teh hello \nH")
            }
            case("Direct entry respects autocorrect off, cursor keys, selection and symbols") {
                configure(autocorrect = false)
                launch()
                type("teh")
                key("Space")
                expectText(editorHint, "teh ")
                key("Delete")
                key("Move cursor left")
                key("Toggle selection with arrow keys")
                key("Move cursor right")
                key("e")
                key("Toggle selection with arrow keys")
                expectText(editorHint, "tee")
                key("Letters or symbols")
                key("Switch symbol page")
                key("€")
                expectText(editorHint, "tee€")
            }
            case("System IME enters Devanagari and switches back to English") {
                configure(autocorrect = false)
                launch()
                key("Change typing language, English QWERTY")
                key("क")
                key("Hindi vowels or consonants")
                key("ि")
                key("Hindi vowels or consonants")
                key("त")
                key("Hindi vowels or consonants")
                key("ा")
                key("Hindi vowels or consonants")
                key("ब")
                expectText(editorHint, "किताब")
                key("Change typing language, Hindi Devanagari")
                key("Space")
                key("a")
                expectText(editorHint, "किताब a")
            }
            case("Long delete repeats and caps lock stays active") {
                configure(autocorrect = false)
                launch()
                type("abcdefgh")
                expectText(editorHint, "abcdefgh")
                val delete = waitFor("Delete key") { keyNode("Delete") }
                tap(delete, 1000L)
                val remaining = editor(editorHint)?.text?.toString().orEmpty()
                check(remaining.length < 7) { "Holding Delete did not remove multiple characters." }
                Thread.sleep(300)
                check(editor(editorHint)?.text?.toString() == remaining) { "Delete kept running after release." }
                tap(waitFor("Shift key") { keyNode("Shift") }, 800L)
                key("A")
                key("B")
                expectText(editorHint, remaining + "AB")
            }
            case("Emoji search inserts a result and recents can be cleared") {
                configure(autocorrect = false)
                store.clearEmojiRecents()
                launch()
                key("Emoji")
                key("Search emoji")
                key("Emoji search p")
                key("Emoji search i")
                key("Emoji pizza slice")
                expectText(editorHint, "🍕")
                key("Emoji")
                key("Emoji category Recent")
                check(hasKey("Emoji pizza slice"))
                key("Clear recent emoji")
                check(!hasKey("Emoji pizza slice") && store.recentEmoji.isEmpty())
            }
            case("Password, PIN and private fields suppress voice, drafts and word features") {
                configure(autocorrect = true)
                launch()
                type("teh")
                check(hasKey("Suggest the")) { "Expected suggestions in the ordinary editor." }
                for (hint in listOf("Password field", "PIN field", "Private field")) {
                    tap(waitFor("$hint editor") { editor(hint) })
                    waitFor("$hint focus") { editor(hint)?.takeIf { it.isFocused } }
                    waitFor("$hint keyboard") { keyNode("Switch keyboard") }
                    check(!hasKey("Start dictation") && !hasKey("Open private draft") &&
                        !hasKey("Suggest the") && !hasKey("Undo autocorrection") &&
                        !hasKey("Emoji") && !hasKey("Personal images")) { "Restricted controls were shown for $hint." }
                    if (hint == "PIN field") {
                        check(!hasKey("a") && hasKey("1")) { "Expected a numeric PIN keypad." }
                        key("1")
                        key("Delete")
                    } else {
                        type("teh")
                        key("Space")
                        check(!hasKey("Suggest the") && !hasKey("Undo autocorrection"))
                        if (hint == "Private field") expectText(hint, "teh ")
                    }
                }
            }
            case("The keyboard leaves a Send action to the target app") {
                configure(autocorrect = false)
                launch()
                tap(waitFor("Send field") { editor("Send field") })
                waitFor("Send field focus") { editor("Send field")?.takeIf { it.isFocused } }
                type("hi")
                key("Hide")
                expectText("Send field", "hi")
                waitFor("No editor action") { appNode { it.text?.toString() == "No editor action" } }
                Unit
            }
            case("An IME reminder draft opens editable confirmation without saving") {
                configure(autocorrect = false)
                val reminders = ReminderStore(instrumentation.targetContext)
                val before = reminders.list().map { it.id }
                val wasOnboarded = store.onboarded
                store.onboarded = true
                try {
                    launch()
                    key("Open private draft")
                    key("Shift")
                    key("I")
                    for (character in " will call tomorrow") {
                        key(if (character == ' ') "Space" else character.toString())
                    }
                    key("Review possible reminder")
                    companionControl("Confirm reminder")
                    companionControl("Choose time")
                    check(reminders.list().map { it.id } == before)
                    tap(companionControl("Cancel"))
                    check(reminders.list().map { it.id } == before)
                } finally {
                    store.onboarded = wasOnboarded
                }
            }
        } finally {
            store.keyLayout = savedLayout
            store.wordSuggestions = savedSuggestions
            store.autoCorrect = savedCorrection
            store.clearEmojiRecents()
            savedRecents.reversed().forEach(store::rememberEmoji)
        }
    }

    private fun configure(autocorrect: Boolean) {
        store.keyLayout = KeyLayout.ENGLISH
        store.wordSuggestions = true
        store.autoCorrect = autocorrect
    }

    private fun launch() {
        val selected = shell("settings get secure default_input_method")
        check(selected.trim() == "com.voicey.voicey/.VoiceyIme") { "Enable and select Voicey before running keyboard tests." }
        shell("am start -W -f 0x10008000 -n $testPackage/com.voicey.voicey.EditorProbeActivity")
        waitFor("fresh, focused editor") {
            editor(editorHint)?.takeIf { it.isFocused && it.isShowingHintText }
        }
        waitFor("Voicey keyboard") { keyNode("Start dictation") }
        waitFor("English layout") { keyNode("Change typing language, English QWERTY") }
    }

    private fun companionControl(label: String) = waitFor("Voicey app control $label", 30000L) {
        ui.windows.asSequence().filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .mapNotNull { find(it.root) { node -> node.packageName?.toString() == "com.voicey.voicey" &&
                (node.contentDescription?.toString() == label || node.text?.toString() == label) } }
            .firstOrNull()
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).bufferedReader().use { it.readText() }

    private fun type(text: String) = text.forEach { key(it.toString()) }
    private fun key(label: String) {
        val button = waitFor("key $label") { keyNode(label) }
        check(button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "Could not activate key $label." }
        Thread.sleep(225)
    }
    private fun hasKey(label: String) = keyNode(label) != null

    private fun expectText(hint: String, expected: String) {
        try {
            waitFor("$hint text [$expected]") { editor(hint)?.takeIf { it.text?.toString() == expected } }
        } catch (failure: IllegalStateException) {
            error("${failure.message}. Visible test text was [${editor(hint)?.text}].")
        }
    }

    private fun editor(hint: String) = appNode { it.hintText?.toString() == hint }
    private fun appNode(match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
        ui.windows.asSequence().filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .mapNotNull { find(it.root) { node -> node.packageName?.toString() == testPackage && match(node) } }
            .firstOrNull()

    private fun keyNode(label: String): AccessibilityNodeInfo? =
        ui.windows.asSequence().filter { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            .mapNotNull { find(it.root) { node -> node.packageName?.toString() == "com.voicey.voicey" &&
                (node.contentDescription?.toString() == label || node.text?.toString() == label) } }
            .firstOrNull()

    private fun find(node: AccessibilityNodeInfo?, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isVisibleToUser && match(node)) return node
        for (index in 0 until node.childCount) find(node.getChild(index), match)?.let { return it }
        return null
    }

    private fun tap(node: AccessibilityNodeInfo, hold: Long = 0L) {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        check(!bounds.isEmpty) { "The test control is outside the screen." }
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            if (action == MotionEvent.ACTION_UP && hold > 0) Thread.sleep(hold)
            val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action,
                bounds.exactCenterX(), bounds.exactCenterY(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { check(ui.injectInputEvent(event, true)) { "Could not send touch input." } }
            finally { event.recycle() }
        }
        Thread.sleep(160)
    }

    private fun <T : Any> waitFor(description: String, timeout: Long = 10000L, value: () -> T?): T {
        val stop = SystemClock.uptimeMillis() + timeout
        do {
            value()?.let { return it }
            Thread.sleep(120)
        } while (SystemClock.uptimeMillis() < stop)
        error("Timed out waiting for $description")
    }
}

