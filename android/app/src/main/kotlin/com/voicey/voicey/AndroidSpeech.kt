package com.voicey.voicey

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

internal class AndroidSpeech(private val context: Context, private val emit: (Map<String, Any?>) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var timeout: Runnable? = null
    private var failSession: ((String) -> Unit)? = null
    val active get() = recognizer != null

    fun start(language: String, expressions: Boolean) {
        cancel()
        val service = create(context)
        if (service == null) {
            emit(mapOf("type" to "error", "message" to unavailable))
            return
        }
        recognizer = service
        var partial = ""
        var started = SystemClock.elapsedRealtime()
        var ended: Long? = null
        val rms = mutableListOf<Float>()
        fun finish(text: String, confidence: Float?, message: String?) {
            if (recognizer !== service) return
            val low = confidence != null && confidence < .65f
            val result = text.ifBlank { partial }
            val suggestion = if (expressions && message == null && text.isNotBlank()) {
                DeliveryEstimator.suggest(SpeechCues(rms, (ended ?: SystemClock.elapsedRealtime()) - started, text, confidence))
            } else null
            release(cancel = message != null)
            emit(mapOf("type" to if (message == null) "result" else "error", "text" to result,
                "uncertain" to (low || message != null && result.isNotBlank()), "tone" to suggestion, "message" to message))
        }
        failSession = { message -> finish("", null, message) }
        val request = request(language)
        service.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (recognizer === service) emit(mapOf("type" to "listening"))
            }
            override fun onBeginningOfSpeech() { started = SystemClock.elapsedRealtime() }
            override fun onRmsChanged(rmsdB: Float) {
                if (expressions && rmsdB.isFinite() && rms.size < 3000) rms.add(rmsdB)
            }
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() {
                if (recognizer !== service) return
                ended = SystemClock.elapsedRealtime()
                emit(mapOf("type" to "processing"))
                setTimeout(4500) { finish("", null, "Recognition took too long. Review the draft or try again.") }
            }
            override fun onError(error: Int) = finish("", null, errorMessage(error))
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                val confidence = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                    ?.firstOrNull()?.takeIf { it in 0f..1f }
                finish(text, confidence, if (text.isBlank()) unclear else null)
            }
            override fun onPartialResults(results: Bundle?) {
                if (recognizer !== service) return
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isNotBlank()) {
                    partial = text
                    emit(mapOf("type" to "partial", "text" to partial))
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        setTimeout(30000) { finish("", null, "Listening timed out. Review any draft or try again.") }
        try {
            service.startListening(request)
        } catch (_: RuntimeException) {
            finish("", null, "Could not start the microphone. Check Android microphone access.")
        }
    }

    fun stop() {
        val service = recognizer ?: return
        // The recognition service owns capture. stopListening requests capture end and final results.
        try {
            service.stopListening()
        } catch (_: RuntimeException) {
            failSession?.invoke("Could not stop the recognizer normally. Review the partial draft or try again.")
            return
        }
        if (recognizer === service) setTimeout(4500) {
            failSession?.invoke("Recognition took too long. Review the partial draft or try again.")
        }
    }

    fun cancel() = release(cancel = true)

    private fun release(cancel: Boolean) {
        timeout?.let(handler::removeCallbacks)
        timeout = null
        failSession = null
        val service = recognizer ?: return
        recognizer = null
        if (cancel) runCatching { service.cancel() }
        runCatching { service.destroy() }
    }

    private fun setTimeout(delay: Long, action: () -> Unit) {
        timeout?.let(handler::removeCallbacks)
        timeout = Runnable(action).also { handler.postDelayed(it, delay) }
    }

    companion object {
        const val unavailable = "On-device speech recognition is unavailable on this Android device. You can type instead."
        const val unclear = "I couldn’t hear that clearly. Try again or type instead."

        private fun create(context: Context): SpeechRecognizer? {
            if (Build.VERSION.SDK_INT < 31) return null
            return runCatching {
                if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else null
            }.getOrNull()
        }

        private fun request(language: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Languages.validated(language))
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)

        fun support(context: Context, language: String, reply: (String) -> Unit) {
            val service = create(context)
            if (service == null) { reply("Unavailable on this device"); return }
            if (Build.VERSION.SDK_INT < 33) { service.destroy(); reply("Model availability can only be checked by trying dictation"); return }
            val handler = Handler(Looper.getMainLooper())
            var waiting = true
            fun done(message: String) {
                if (!waiting) return
                waiting = false
                service.destroy()
                reply(message)
            }
            handler.postDelayed({ done("The recognizer did not report model availability") }, 5000)
            runCatching {
                service.checkRecognitionSupport(request(language), context.mainExecutor, object : RecognitionSupportCallback {
                    override fun onSupportResult(support: RecognitionSupport) {
                        fun has(values: List<String>) = values.any { it.replace('_', '-').equals(language, true) }
                        done(when {
                            has(support.installedOnDeviceLanguages) -> "On-device model installed"
                            has(support.pendingOnDeviceLanguages) -> "On-device model download pending"
                            has(support.supportedOnDeviceLanguages) -> "Model available for download"
                            else -> "Exact language model not reported. Try dictation or select another language."
                        })
                    }
                    override fun onError(error: Int) = done("The recognizer did not report model availability")
                })
            }.onFailure { done("Could not query the recognizer") }
        }

        fun download(context: Context, language: String, reply: (String) -> Unit) {
            val service = create(context)
            if (service == null || Build.VERSION.SDK_INT < 33) {
                service?.destroy()
                reply("Model downloads are unavailable through this Android version.")
                return
            }
            val requested = runCatching { service.triggerModelDownload(request(language)) }.isSuccess
            Handler(Looper.getMainLooper()).postDelayed({ service.destroy() }, 6000)
            reply(if (requested) "Download requested from Android. Check model status again later."
                else "Android could not request this model.")
        }

        fun errorMessage(error: Int) = when (error) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> unclear
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is off. Allow it in Android settings or type instead."
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                "That language is not ready on this device. Choose another language or check the model setting."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Android speech is busy. Wait a moment and try again."
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                "The on-device recognizer could not complete this request. Check the installed language model or type instead."
            else -> "Android could not recognize this recording. Review the draft, retry, or type instead."
        }
    }
}

