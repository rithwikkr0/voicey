package com.voicey.voicey

import android.app.Activity
import android.app.Instrumentation
import android.app.NotificationManager
import android.os.Bundle
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Runs against a debug install on a test emulator without adding a test library. */
class VoiceyChecks : Instrumentation() {
    private var testKeyboard = false

    override fun onCreate(arguments: Bundle?) {
        testKeyboard = arguments?.getString("keyboard") == "true"
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val results = Bundle()
        val output = StringBuilder()
        var failures = 0
        fun run(label: String, test: () -> Unit) {
            try {
                test()
                output.append("PASS ").append(label).append('\n')
            } catch (error: Throwable) {
                failures++
                output.append("FAIL ").append(label).append(" - ").append(error.message).append('\n')
            }
        }
        run("English commitments, unknown times and ambiguity") {
            val now = LocalDate.of(2026, 12, 31)
            val tomorrow = ReminderParser.propose("I’ll send the photos tomorrow", now)
            check(tomorrow == ReminderProposal("Send the photos", LocalDate.of(2027, 1, 1), null))
            check(ReminderParser.propose("I will pay you later", now) == ReminderProposal("Pay you", null, null))
            check(ReminderParser.propose("I will call tomorrow at 9 pm", now)?.time == LocalTime.of(21, 0))
            check(ReminderParser.propose("I will call at 09:30 on 2027-02-01", now)?.date == LocalDate.of(2027, 2, 1))
            check(ReminderParser.propose("I will call tomorrow or today", now)?.date == null)
            check(ReminderParser.propose("She will call tomorrow", now) == null)
        }
        run("Unicode text stays in its script through local corrections") {
            for ((tag, text) in listOf("hi-IN" to "नमस्ते दोस्त", "hi-IN" to "kal मिलते हैं",
                "kn-IN" to "ನಮಸ್ಕಾರ", "te-IN" to "నమస్కారం", "ta-IN" to "வணக்கம்")) {
                check(LocalCorrection.correct("  $text  ", tag) == text)
            }
            check(LocalCorrection.correct("i  will send it", "en-IN") == "I will send it.")
            check(LocalCorrection.correct("Send to Dr. Iyer", "en-IN") == "Send to Dr. Iyer")
            check(LocalCorrection.correct("i is ready", "en-IN") == "I am ready.")
            check(LocalCorrection.correct("https://example.test/i", "en-IN") == "https://example.test/i")
        }
        run("Tone confidence and multiple cues gate suggestions") {
            val cues = SpeechCues(List(20) { if (it < 5) 0f else 8f }, 2300, "can we meet up later this evening", .95f)
            check(DeliveryEstimator.suggest(cues) == "Energetic")
            check(DeliveryEstimator.suggest(cues.copy(confidence = .65f)) == null)
            check(DeliveryEstimator.suggest(cues.copy(confidence = null)) == null)
            check(DeliveryEstimator.suggest(cues.copy(rms = List(20) { 8f })) == null)
            check(DeliveryEstimator.suggest(cues.copy(milliseconds = 250)) == null)
            check(AndroidSpeech.errorMessage(android.speech.SpeechRecognizer.ERROR_NO_MATCH) == AndroidSpeech.unclear)
        }
        run("Native language and expression settings persist") {
            val store = VoiceStore(targetContext)
            val oldLanguage = store.language
            val oldExpressions = store.expressions
            try {
                for (tag in Languages.labels.keys) {
                    store.language = tag
                    check(VoiceStore(targetContext).language == tag)
                }
                store.language = "auto"
                check(store.language == "en-IN")
                store.expressions = true
                check(VoiceStore(targetContext).expressions)
                store.expressions = false
                check(!VoiceStore(targetContext).expressions)
            } finally {
                store.language = oldLanguage
                store.expressions = oldExpressions
            }
        }
        run("English suggestion matching and sensitive editor rules") {
            check(EnglishWords.correction("teh") == "the")
            check(EnglishWords.correction("Teh") == "The")
            check(EnglishWords.correction("TEH") == null)
            check(EnglishWords.correction("name") == null)
            check(EnglishWords.candidates("hel").contains("hello"))
            check(EnglishWords.candidates("x".repeat(33)).isEmpty())
            check(!FieldPolicy(android.text.InputType.TYPE_CLASS_TEXT, 0).restricted)
            val privateOption = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            check(FieldPolicy(android.text.InputType.TYPE_CLASS_TEXT, privateOption).restricted)
            val email = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
            check(FieldPolicy(email, 0).restricted)
            val hidden = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            check(FieldPolicy(hidden, 0).keypad && FieldPolicy(hidden, 0).restricted)
            check(KeyLayout.resolve("kn-IN") == KeyLayout.ENGLISH)
        }
        run("Typing preferences and custom emoji are validated and persisted") {
            val store = VoiceStore(targetContext)
            val oldLayout = store.keyLayout
            val oldAuto = store.autoCorrect
            val oldSuggestions = store.wordSuggestions
            val oldSet = store.emojiSet
            val oldEmoji = store.customEmoji
            try {
                store.keyLayout = KeyLayout.HINDI
                store.autoCorrect = true
                store.wordSuggestions = false
                store.customEmoji = listOf("🙂", "🙂", "ignored", "🌙")
                store.emojiSet = "Custom"
                val saved = VoiceStore(targetContext)
                check(saved.keyLayout == KeyLayout.HINDI && saved.autoCorrect && !saved.wordSuggestions)
                check(saved.selectedEmoji == listOf("🙂", "🌙"))
            } finally {
                store.keyLayout = oldLayout
                store.autoCorrect = oldAuto
                store.wordSuggestions = oldSuggestions
                store.customEmoji = oldEmoji
                store.emojiSet = oldSet
            }
        }
        run("Confirmed reminders schedule a real notification and handle snooze, done and delete") {
            val store = ReminderStore(targetContext)
            check(store.canNotify()) { "Grant notification permission on the test emulator first." }
            val notifications = targetContext.getSystemService(NotificationManager::class.java)
            val future = LocalDateTime.now().plusSeconds(4).withNano(0)
            var reminder: Reminder? = null
            try {
                runOnMainSync { reminder = store.save(null, "Voicey test reminder", future.toLocalDate().toString(), future.toLocalTime().toString()) }
                val id = checkNotNull(reminder).id
                val deadline = android.os.SystemClock.elapsedRealtime() + 25000
                while (notifications.activeNotifications.none { it.tag == id } &&
                    android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(120)
                val note = notifications.activeNotifications.firstOrNull { it.tag == id }?.notification
                check(note != null) { "Android did not deliver the inexact alarm during the 25 second observation window." }
                check(note.actions.map { it.title.toString() } == listOf("Done", "Snooze 10 min", "Edit"))
                check(note.actions[2].actionIntent.isActivity)
                note.actions[1].actionIntent.send()
                Thread.sleep(400)
                waitForIdleSync()
                check(store.list().single { it.id == id }.epoch > future.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
                check(notifications.activeNotifications.none { it.tag == id })
                note.actions[0].actionIntent.send()
                Thread.sleep(400)
                waitForIdleSync()
                check(store.list().single { it.id == id }.complete)
                runOnMainSync { store.action(id, "delete") }
                check(store.list().none { it.id == id })
            } finally {
                reminder?.let { runOnMainSync { store.action(it.id, "delete") } }
            }
        }
        run("Emoji search matches names and aliases without external data") {
            check(EmojiCatalog.search(" PIZZA ").single().symbol == "🍕")
            check(EmojiCatalog.search("love red").single().symbol == "❤️")
            check(EmojiCatalog.search("absent search term").isEmpty())
        }
        if (testKeyboard) ImeUiChecks(this).run(::run)
        for ((tag, name) in Languages.labels) {
            val checked = CountDownLatch(1)
            var status = "timed out"
            runOnMainSync { AndroidSpeech.support(targetContext, tag) { status = it; checked.countDown() } }
            checked.await(7, TimeUnit.SECONDS)
            output.append("MODEL ").append(name).append(" - ").append(status).append('\n')
        }
        results.putString("stream", "\n" + output.toString() + "\n" + failures + " failure(s)\n")
        finish(if (failures == 0) Activity.RESULT_OK else Activity.RESULT_CANCELED, results)
    }

}

