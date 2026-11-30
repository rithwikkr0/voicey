package com.voicey.voicey

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.sqrt

internal class Calibration(private val context: Context, private val emit: (Map<String, Any?>) -> Unit) {
    private val preferences = context.getSharedPreferences("voicey_calibration", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private var session: Session? = null
    private data class Session(val recorder: AudioRecord, val label: String,
        @Volatile var recording: Boolean = true, @Volatile var save: Boolean = true)

    fun list(): List<Map<String, Any>> {
        val samples = JSONArray(preferences.getString("samples", "[]"))
        return (0 until samples.length()).map { index ->
            val sample = samples.getJSONObject(index)
            mapOf("id" to sample.getString("id"), "label" to sample.getString("label"),
                "milliseconds" to sample.getInt("milliseconds"), "energy" to sample.getInt("energy"),
                "quiet" to sample.getInt("quiet"))
        }
    }

    fun delete(id: String?) {
        val remaining = if (id == null) emptyList() else list().filter { it["id"] != id }
        val data = JSONArray()
        remaining.forEach { data.put(JSONObject(it)) }
        preferences.edit().putString("samples", data.toString()).apply()
    }

    @SuppressLint("MissingPermission")
    fun start(label: String): Boolean {
        if (session != null || label !in listOf("Neutral", "Happy", "Sad", "Frustrated", "Surprised")) return false
        val rate = 16000
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return false
        val audio = runCatching {
            AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate))
        }.getOrNull() ?: return false
        if (audio.state != AudioRecord.STATE_INITIALIZED ||
            runCatching { audio.startRecording(); audio.recordingState == AudioRecord.RECORDSTATE_RECORDING }.getOrDefault(false).not()) {
            audio.release()
            return false
        }
        val current = Session(audio, label)
        session = current
        Thread({
            val buffer = ShortArray(320)
            var frames = 0
            var quiet = 0
            var total = 0.0
            var count = 0
            val deadline = android.os.SystemClock.elapsedRealtime() + 5200
            try {
                while (current.recording && count < rate * 5 && android.os.SystemClock.elapsedRealtime() < deadline) {
                    val read = audio.read(buffer, 0, buffer.size)
                    if (read < 0) break
                    if (read == 0) continue
                    val rms = sqrt((0 until read).sumOf { buffer[it].toDouble() * buffer[it] } / read)
                    if (rms < 180) quiet++
                    total += rms
                    frames++
                    count += read
                }
            } finally {
                synchronized(current) {
                    runCatching { audio.stop() }
                    audio.release()
                    current.recording = false
                }
                buffer.fill(0)
                main.post {
                    if (session === current) session = null
                    if (current.save) {
                        if (count < rate / 2 || frames == 0 || total / frames < 180) {
                            emit(mapOf("type" to "calibrationError", "message" to "I couldn’t hear a usable sample. Speak for at least half a second and try again."))
                        } else {
                            val data = JSONArray()
                            list().takeLast(49).forEach { data.put(JSONObject(it)) }
                            data.put(JSONObject(mapOf("id" to UUID.randomUUID().toString(), "label" to label,
                                "milliseconds" to count * 1000 / rate, "energy" to (total * 100 / frames / 32768).toInt(),
                                "quiet" to quiet * 100 / frames)))
                            preferences.edit().putString("samples", data.toString()).apply()
                            emit(mapOf("type" to "calibrationSaved"))
                        }
                    }
                }
            }
        }, "Voicey calibration").start()
        return true
    }

    fun stop(save: Boolean) {
        val current = session ?: return
        if (!save) current.save = false
        synchronized(current) {
            if (current.recording) {
                current.recording = false
                runCatching { current.recorder.stop() }
            }
        }
    }
}

