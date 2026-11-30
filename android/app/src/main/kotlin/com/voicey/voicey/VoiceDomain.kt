package com.voicey.voicey

import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

internal object Languages {
    val labels = linkedMapOf("en-IN" to "English (India)", "hi-IN" to "Hindi", "kn-IN" to "Kannada",
        "te-IN" to "Telugu", "ta-IN" to "Tamil")
    fun validated(tag: String?) = tag?.takeIf(labels::containsKey) ?: "en-IN"
}

internal interface CorrectionProvider {
    fun correct(text: String, language: String): String
}

internal object Corrections {
    val provider: CorrectionProvider = LocalCorrection
}

internal object LocalCorrection : CorrectionProvider {
    override fun correct(text: String, language: String): String {
        var result = text.lineSequence().joinToString("\n") { line ->
            line.trim().replace(Regex("[ \t]{2,}"), " ")
                .replace(Regex(" +([,.!?।])(?= |$)"), "$1")
        }.trim()
        if (language == "en-IN" && result.matches(Regex("[a-zA-Z]+([ '’]+[a-zA-Z]+)*[.!?]?"))) {
            val needsPeriod = result.matches(Regex("[a-z '’]+")) && ' ' in result
            result = result.replace(Regex("\\bi(?=\\b|['’])"), "I")
                .replaceFirst(Regex("^I is\\b"), "I am")
                .replaceFirst(Regex("^I has\\b"), "I have")
                .replaceFirst(Regex("^[Ww]e is\\b"), "We are")
            if (needsPeriod) result = result.replaceFirstChar { it.titlecase(Locale.ROOT) } + "."
        }
        return result
    }
}

internal data class SpeechCues(
    val rms: List<Float>, val milliseconds: Long, val transcript: String, val confidence: Float?
)

internal interface ToneEstimator {
    fun suggest(cues: SpeechCues): String?
}

internal object DeliveryEstimator : ToneEstimator {
    override fun suggest(cues: SpeechCues): String? {
        if (cues.confidence == null || cues.confidence !in .8f..1f ||
            cues.rms.size < 15 || cues.milliseconds !in 1800..12000) return null
        val values = cues.rms.sorted()
        val spread = values[values.size * 9 / 10] - values[values.size / 10]
        if (spread < 3f) return null
        val low = values.first() + spread * .2f
        val quietFraction = cues.rms.count { it <= low }.toFloat() / values.size
        val words = Regex("\\p{L}[\\p{L}\\p{M}]*").findAll(cues.transcript).count()
        val rate = words * 1000f / cues.milliseconds
        return when {
            words >= 4 && spread >= 6 && quietFraction in .1f.. .4f && rate in 2.8f..5f -> "Energetic"
            words >= 4 && spread < 6 && quietFraction in .25f.. .65f && rate in 1.1f..2.2f -> "Measured"
            else -> null
        }
    }
}

internal data class ReminderProposal(val task: String, val date: LocalDate?, val time: LocalTime?) {
    fun payload() = mapOf("task" to task, "date" to date?.toString(), "time" to time?.toString())
}

internal object ReminderParser {
    private val commitment = Regex(
        """^\s*(?:i['’]ll|i will|i promise to|i need to)\s+(send|pay|call|email|bring|finish|submit|share|pick up|meet|return|buy|book|check|reply|text|remind|visit)\b([^\n.!?]*)""",
        RegexOption.IGNORE_CASE
    )
    private val datePattern = Regex("""\b(?:today|tomorrow|\d{4}-\d{2}-\d{2})\b""", RegexOption.IGNORE_CASE)
    private val timePattern = Regex("""\bat ([1-9]|1[0-2])(?::([0-5]\d))?\s*(am|pm)\b|\bat ([01]?\d|2[0-3]):([0-5]\d)\b""", RegexOption.IGNORE_CASE)
    private val ambiguous = Regex("""\b(?:or|maybe|might|if|unless|whether)\b""", RegexOption.IGNORE_CASE)

    fun propose(draft: String, today: LocalDate = LocalDate.now()): ReminderProposal? {
        val match = commitment.find(draft) ?: return null
        val statement = match.value
        val dates = datePattern.findAll(statement).toList()
        val times = timePattern.findAll(statement).toList()
        val conditional = ambiguous.containsMatchIn(statement)
        val dateMatch = dates.singleOrNull()?.takeUnless { conditional }
        val timeMatch = times.singleOrNull()?.takeUnless { conditional }
        val date = when (val value = dateMatch?.value?.lowercase(Locale.ROOT)) {
            null -> null
            "today" -> today
            "tomorrow" -> today.plusDays(1)
            else -> runCatching { LocalDate.parse(value) }.getOrNull()
        }
        val time = timeMatch?.groupValues?.let { g ->
            when {
                g[4].isNotEmpty() -> LocalTime.of(g[4].toInt(), g[5].toInt())
                else -> LocalTime.of(g[1].toInt() % 12 + if (g[3].equals("pm", true)) 12 else 0,
                    g[2].toIntOrNull() ?: 0)
            }
        }
        val rawTask = match.groupValues[1] + match.groupValues[2]
        val task = if (conditional || dates.size > 1 || times.size > 1) rawTask else {
            rawTask.replace(Regex("""\bon\s+(?=\d{4}-\d{2}-\d{2}\b)""", RegexOption.IGNORE_CASE), "").replace(datePattern, "").replace(timePattern, "")
                .replace(Regex("""\s+(?:later|sometime)$""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s+"""), " ")
        }
        return ReminderProposal(task.trim().replaceFirstChar { it.titlecase(Locale.ROOT) }, date, time)
    }
}

internal object EmojiSets {
    val values = linkedMapOf(
        "Everyday" to listOf("🙂", "😊", "😂", "❤️", "🙏", "👍", "✨", "🎉"),
        "Playful" to listOf("😄", "😅", "🤭", "🤩", "🙌", "🔥", "💃", "🫶"),
        "Quiet" to listOf("🙂", "🤍", "🌿", "🤝", "🙏", "💛", "☕", "🌙")
    )
    val palette = (values.values.flatten() + listOf("😎", "😢", "😍", "😮", "🤔", "👏", "💯", "🪷", "🪔")).distinct()
}

