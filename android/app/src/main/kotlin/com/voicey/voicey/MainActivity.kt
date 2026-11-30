package com.voicey.voicey

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    private lateinit var store: VoiceStore
    private lateinit var speech: AndroidSpeech
    private lateinit var calibration: Calibration
    private var events: EventChannel.EventSink? = null
    private var permissionResult: MethodChannel.Result? = null
    private var mediaResult: MethodChannel.Result? = null
    private var mediaKind = ""
    private var pendingEdit: String? = null
    private var pendingKeyboardSettings = false
    private val mediaWorker = java.util.concurrent.Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        store = VoiceStore(this)
        speech = AndroidSpeech(this, ::emit)
        calibration = Calibration(this, ::emit)
        acceptIntent(intent)
        super.onCreate(savedInstanceState)
        runCatching { ReminderStore(this).ensureUpcoming() }
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        val messenger = flutterEngine.dartExecutor.binaryMessenger
        EventChannel(messenger, "voicey/events").setStreamHandler(object : EventChannel.StreamHandler {
            override fun onListen(arguments: Any?, sink: EventChannel.EventSink) { events = sink }
            override fun onCancel(arguments: Any?) { events = null; speech.cancel(); calibration.stop(false) }
        })
        MethodChannel(messenger, "voicey/platform").setMethodCallHandler { call, reply ->
            val reminders = ReminderStore(this)
            val media = MediaLibrary(this)
            fun string(key: String) = call.argument<String>(key).orEmpty()
            try {
                when (call.method) {
                    "settings" -> reply.success(store.payload())
                    "saveSettings" -> {
                        call.argument<String>("language")?.let { store.language = it }
                        call.argument<String>("keyLayout")?.let { store.keyLayout = KeyLayout.resolve(it) }
                        call.argument<Boolean>("wordSuggestions")?.let { store.wordSuggestions = it }
                        call.argument<Boolean>("autoCorrect")?.let { store.autoCorrect = it }
                        call.argument<String>("keyboardHeight")?.let { store.keyboardHeight = it }
                        call.argument<String>("keyboardTheme")?.let { store.keyboardTheme = it }
                        call.argument<Boolean>("haptics")?.let { store.haptics = it }
                        call.argument<List<String>>("customEmoji")?.let { store.customEmoji = it }
                        call.argument<Boolean>("expressions")?.let { store.expressions = it }
                        call.argument<String>("emojiSet")?.let { store.emojiSet = it }
                        call.argument<Boolean>("onboarded")?.let { store.onboarded = it }
                        call.argument<String>("theme")?.let { store.theme = it }
                        reply.success(store.payload())
                    }
                    "micPermission" -> ask(Manifest.permission.RECORD_AUDIO, reply)
                    "notifyPermission" -> {
                        if (Build.VERSION.SDK_INT >= 33) ask(Manifest.permission.POST_NOTIFICATIONS, reply)
                        else reply.success(reminders.canNotify())
                    }
                    "appSettings" -> { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))); reply.success(null) }
                    "imeStatus" -> {
                        val editor = android.content.ComponentName(this, VoiceyIme::class.java)
                        val manager = getSystemService(InputMethodManager::class.java)
                        val active = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                        reply.success(mapOf("enabled" to manager.enabledInputMethodList.any {
                            android.content.ComponentName.unflattenFromString(it.id) == editor
                        }, "selected" to (active?.let { android.content.ComponentName.unflattenFromString(it) } == editor)))
                    }
                    "clearEmojiRecents" -> { store.clearEmojiRecents(); reply.success(null) }
                    "imeSettings" -> { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)); reply.success(null) }
                    "imePicker" -> { getSystemService(InputMethodManager::class.java).showInputMethodPicker(); reply.success(null) }
                    "speechSupport" -> AndroidSpeech.support(this, string("language"), reply::success)
                    "downloadModel" -> AndroidSpeech.download(this, string("language"), reply::success)
                    "startSpeech" -> {
                        check(hasMic(this)) { "Microphone permission is off. You can type instead." }
                        calibration.stop(false)
                        speech.start(store.language, store.expressions)
                        reply.success(null)
                    }
                    "stopSpeech" -> { speech.stop(); reply.success(null) }
                    "cancelSpeech" -> { speech.cancel(); reply.success(null) }
                    "correct" -> reply.success(Corrections.provider.correct(string("text"), store.language))
                    "proposeReminder" -> reply.success(ReminderParser.propose(string("text"))?.payload())
                    "consumeRoute" -> {
                        val proposal = ImeHandoff.take()
                        val edit = pendingEdit
                        pendingEdit = null
                        val keyboardSettings = pendingKeyboardSettings
                        pendingKeyboardSettings = false
                        reply.success(if (proposal == null && edit == null && !keyboardSettings) null else
                            mapOf("proposal" to proposal?.payload(), "edit" to edit, "keyboardSettings" to keyboardSettings))
                    }
                    "reminders" -> reply.success(reminders.list().map { it.payload() })
                    "notifyEnabled" -> reply.success(reminders.canNotify())
                    "saveReminder" -> reply.success(reminders.save(call.argument("id"), string("task"), string("date"), string("time")).payload())
                    "reminderAction" -> { reminders.action(string("id"), string("action")); reply.success(null) }
                    "deleteReminders" -> { reminders.deleteAll(); ImeHandoff.clear(); reply.success(null) }
                    "calibrations" -> reply.success(calibration.list())
                    "startCalibration" -> {
                        check(hasMic(this)) { "Microphone permission is off." }
                        speech.cancel()
                        check(calibration.start(string("label"))) { "Could not start a calibration recording." }
                        reply.success(null)
                    }
                    "stopCalibration" -> { calibration.stop(call.argument<Boolean>("save") == true); reply.success(null) }
                    "deleteCalibration" -> { calibration.stop(false); calibration.delete(call.argument("id")); reply.success(null) }
                    "media" -> reply.success(media.list().map { it.payload() })
                    "mediaBytes" -> {
                        val item = media.list().firstOrNull { it.id == string("id") }
                        reply.success(item?.let { media.file(it.id).takeIf { file -> file.isFile }?.readBytes() })
                    }
                    "importMedia" -> {
                        check(mediaResult == null) { "An image is already being selected." }
                        mediaKind = string("kind")
                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType(if (mediaKind == "GIF") "image/gif" else "image/*")
                        startActivityForResult(intent, MEDIA_PICK)
                        mediaResult = reply
                    }
                    "renameMedia" -> { media.rename(string("id"), string("label")); reply.success(null) }
                    "deleteMedia" -> { media.delete(call.argument("id")); reply.success(null) }
                    "shareMedia" -> {
                        val item = media.list().firstOrNull { it.id == string("id") } ?: error("This image is no longer in your library.")
                        media.share(item)
                        reply.success(null)
                    }
                    else -> reply.notImplemented()
                }
            } catch (failure: Exception) {
                val message = if (failure is IllegalArgumentException || failure is IllegalStateException)
                    failure.message?.takeUnless { it.contains("position") || it.startsWith("Text '") } else null
                reply.error("voicey", message ?: "Android could not complete that action.", null)
            }
        }
    }

    private fun emit(data: Map<String, Any?>) { events?.success(data) }

    private fun ask(permission: String, reply: MethodChannel.Result) {
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) { reply.success(true); return }
        check(permissionResult == null) { "A permission request is already open." }
        permissionResult = reply
        requestPermissions(arrayOf(permission), PERMISSION)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION) {
            permissionResult?.success(grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED)
            permissionResult = null
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != MEDIA_PICK) return
        val result = mediaResult ?: return
        mediaResult = null
        val uri = data?.data
        if (resultCode != Activity.RESULT_OK || uri == null) { result.success(null); return }
        val kind = mediaKind
        mediaWorker.execute {
            try {
                val item = MediaLibrary(applicationContext).import(uri, kind)
                runOnUiThread { result.success(item.payload()) }
            } catch (failure: Exception) {
                val message = if (failure is IllegalArgumentException || failure is IllegalStateException) failure.message else null
                runOnUiThread { result.error("media", message ?: "Could not import that image.", null) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        acceptIntent(intent)
        emit(mapOf("type" to "route"))
    }

    private fun acceptIntent(intent: Intent?) {
        if (intent?.action == "com.voicey.voicey.KEYBOARD_SETTINGS") pendingKeyboardSettings = true
        if (intent?.action == "com.voicey.voicey.EDIT_REMINDER" && intent.data?.scheme == "voicey") {
            pendingEdit = intent.data?.lastPathSegment
        }
    }

    override fun onPause() {
        if (speech.active) { speech.cancel(); emit(mapOf("type" to "interrupted")) }
        calibration.stop(false)
        emit(mapOf("type" to "calibrationInterrupted"))
        super.onPause()
    }

    override fun onDestroy() {
        mediaWorker.shutdown()
        super.onDestroy()
    }

    companion object {
        const val PERMISSION = 41
        const val MEDIA_PICK = 42
        fun hasMic(context: android.content.Context) =
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
}

internal object ImeHandoff {
    private var pending: Pair<ReminderProposal, Long>? = null
    fun offer(proposal: ReminderProposal) { pending = proposal to SystemClock.elapsedRealtime() }
    fun take(): ReminderProposal? = pending.also { pending = null }
        ?.takeIf { SystemClock.elapsedRealtime() - it.second < 60000 }?.first
    fun clear() { pending = null }
}

internal object MicPermissionFeedback {
    private var pending: Pair<String, Long>? = null
    fun set(message: String) { pending = message to SystemClock.elapsedRealtime() }
    fun take(): String? = pending.also { pending = null }
        ?.takeIf { SystemClock.elapsedRealtime() - it.second < 30000 }?.first
}

class MicPermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (MainActivity.hasMic(this)) finish()
        else if (savedInstanceState == null) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MainActivity.PERMISSION)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == MainActivity.PERMISSION) {
            val message = if (MainActivity.hasMic(this)) "Tap the microphone again to dictate."
                else "Microphone permission is off. You can keep typing or allow it in Android settings."
            MicPermissionFeedback.set(message)
            android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
            finish()
        }
    }
}

