package com.voicey.voicey

import android.os.Build
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

internal enum class KeyLayout(val id: String, val shortName: String, val label: String) {
    ENGLISH("en-IN", "EN", "English QWERTY"),
    HINDI("hi-IN", "अ", "Hindi Devanagari");

    companion object {
        fun resolve(id: String?) = entries.firstOrNull { it.id == id } ?: ENGLISH
    }
}

internal enum class KeyPanel { LETTERS, MARKS, SYMBOLS, MORE_SYMBOLS, KEYPAD, EMOJI, MEDIA }

internal data class FieldPolicy(val type: Int, val options: Int) {
    private val kind = type and InputType.TYPE_MASK_CLASS
    private val variation = type and InputType.TYPE_MASK_VARIATION
    val rawKeys = type == InputType.TYPE_NULL
    val keypad = kind in setOf(InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME)
    val restricted = kind != InputType.TYPE_CLASS_TEXT ||
        options and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0 ||
        type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0 ||
        variation in setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_VARIATION_PERSON_NAME, InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_FILTER
        )
    val allowWords = !restricted && type and InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE == 0
    val multiline = kind == InputType.TYPE_CLASS_TEXT && type and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
    val enterAction = if (options and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) EditorInfo.IME_ACTION_NONE
        else options and EditorInfo.IME_MASK_ACTION
    val actionLabel: String? get() = when (enterAction) {
        EditorInfo.IME_ACTION_GO -> "Go"
        EditorInfo.IME_ACTION_SEARCH -> "Search"
        EditorInfo.IME_ACTION_NEXT -> "Next"
        EditorInfo.IME_ACTION_DONE -> "Done"
        EditorInfo.IME_ACTION_PREVIOUS -> "Prev"
        else -> null
    }
    val email = kind == InputType.TYPE_CLASS_TEXT && variation in setOf(
        InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
    )

    fun numberRows(): List<List<String>> {
        val rows = listOf("123", "456", "789").map { it.map(Char::toString) }
        val extras = when (kind) {
            InputType.TYPE_CLASS_PHONE -> listOf("+", "*", "#", ",", ";")
            InputType.TYPE_CLASS_DATETIME -> listOf("/", ":", "-", ".")
            else -> buildList {
                if (type and InputType.TYPE_NUMBER_FLAG_SIGNED != 0) add("-")
                if (type and InputType.TYPE_NUMBER_FLAG_DECIMAL != 0) add(".")
            }
        }
        return rows + listOf(extras + "0")
    }

    companion object {
        fun forEditor(info: EditorInfo?) = FieldPolicy(info?.inputType ?: InputType.TYPE_NULL, info?.imeOptions ?: 0)
    }
}

internal object KeyRows {
    private fun latin(vararg rows: String) = rows.map { it.map(Char::toString) }
    private fun keys(vararg rows: String) = rows.map { it.split(' ') }

    val english = latin("qwertyuiop", "asdfghjkl", "zxcvbnm")
    val hindi = keys(
        "क ख ग घ ङ च छ ज झ ञ", "ट ठ ड ढ ण त थ द ध न",
        "प फ ब भ म य र ल व", "श ष स ह ळ ़ ् ं ँ ः"
    )
    val hindiMarks = keys(
        "अ आ इ ई उ ऊ ऋ ऌ", "ए ऐ ओ औ ऑ ॲ अं अः",
        "ा ि ी ु ू ृ ॄ ॢ", "े ै ो ौ ॉ ॅ ऽ । ॥"
    )
    val symbols = keys(
        "1 2 3 4 5 6 7 8 9 0", "@ # ₹ % & - + ( ) /", "! ? . , : ; ' \" _"
    )
    val moreSymbols = keys(
        "~ ` | • √ π ÷ × ¶ ∆", "£ € ¥ \$ ¢ ^ ° = { }", "< > [ ] \\ © ® ™ …"
    )
}

internal object EnglishWords {
    // This list and the explicit typo pairs are written for Voicey.
    private val vocabulary = """
        the to and of a i you it in that is for we on at with my was are be have can this they your
        from or as not an but me if will do just about all how out up so when them then what there
        our one more would like some time which go get here has who now see think could take need
        want make say well good way people work first new after back use two today tomorrow please
        thank thanks hello yes okay right sure really also again later morning evening tonight
        send share call text message photos photo picture video file link email reply team family
        friend school home office project class meeting remember before together help little other
        many much a lot every something anything someone everyone because still where these those
        always never very over under between next through away across early late around week month
        year Monday Tuesday Wednesday Thursday Friday Saturday Sunday January February March April
        May June July August September October November December happy birthday congrats welcome
        sorry great nice love kind best better ready done doing going coming leaving wait look
        find finish start meet return buy bring pay order book check lunch dinner breakfast tea
        coffee water milk money train bus car taxi ride mum dad parents children children’s
        plan change confirm schedule reminder date ring check-in address number name place school
        friend group available busy busywork understand conversation correct corrects answer
        question update information received receive believe definitely separate necessary
        because together would wouldn’t couldn’t should shouldn’t don’t didn’t isn’t aren’t
        their its it’s you’re they’re we’re I’m I’ll we’ll let’s where’s what’s that’s
    """.trim().split(Regex("\\s+")).distinctBy { it.lowercase() }

    private val typos = mapOf(
        "teh" to "the", "thier" to "their", "adn" to "and", "taht" to "that",
        "becuase" to "because", "definately" to "definitely", "recieve" to "receive",
        "seperate" to "separate", "neccessary" to "necessary", "tommorow" to "tomorrow",
        "tomorow" to "tomorrow", "freind" to "friend", "mesage" to "message",
        "wierd" to "weird", "untill" to "until", "woudl" to "would", "shoudl" to "should"
    )

    fun correction(word: String): String? {
        if (word.isEmpty()) return null
        val lower = word.lowercase()
        if (word != lower && word != lower.replaceFirstChar(Char::uppercaseChar)) return null
        return typos[lower]?.let { matchCase(word, it) }
    }

    fun candidates(word: String): List<String> {
        if (word.length !in 1..32) return emptyList()
        val lower = word.lowercase().replace('’', '\'')
        val matches = vocabulary.asSequence()
            .filter { it.length > word.length && it.lowercase().replace('’', '\'').startsWith(lower) }
            .map { matchCase(word, it) }
        return (sequenceOf(correction(word)).filterNotNull() + matches).distinct().take(3).toList()
    }

    private fun matchCase(word: String, candidate: String): String = when {
        word.length > 1 && word.all { it.isUpperCase() } -> candidate.uppercase()
        word.first().isUpperCase() -> candidate.replaceFirstChar(Char::uppercaseChar)
        else -> candidate
    }
}

/** Keeps only text committed by this IME during the current editor session. */
internal class EditorWords {
    data class Correction(val original: String, val replacement: String, val separator: String)

    var fragment = ""
        private set
    var correction: Correction? = null
        private set
    private var start = -1
    private var end = -1
    private val ownUpdates = ArrayDeque<Int>()

    fun reset(selectionStart: Int = -1, selectionEnd: Int = -1) {
        clear()
        ownUpdates.clear()
        start = selectionStart
        end = selectionEnd
    }

    fun clear() {
        fragment = ""
        correction = null
    }

    fun selectionChanged(newStart: Int, newEnd: Int) {
        if (newStart == newEnd && newEnd >= 0) {
            val acknowledged = ownUpdates.indexOf(newEnd)
            if (acknowledged >= 0) {
                repeat(acknowledged + 1) { ownUpdates.removeFirst() }
                return
            }
            if (start == newStart && end == newEnd) return
        }
        reset(newStart, newEnd)
    }

    fun committed(text: String, track: Boolean) {
        advance(text.length)
        correction = null
        fragment = if (track && text.length == 1 && (text[0] in 'a'..'z' || text[0] in 'A'..'Z' ||
                (fragment.isNotEmpty() && text[0] in "'’"))) {
            // A sentinel prevents completion of an arbitrary suffix of an overlong word.
            (fragment + text).take(33)
        } else ""
    }

    fun replaced(old: String, replacement: String, undo: Correction? = null) {
        advance(replacement.length - old.length)
        fragment = ""
        correction = undo
    }

    private fun advance(delta: Int) {
        if (start < 0 || end < 0) return
        end = (minOf(start, end) + delta).coerceAtLeast(0)
        start = end
        ownUpdates.addLast(end)
        if (ownUpdates.size > 64) ownUpdates.removeFirst()
    }
}

/** Verify a short IME-owned suffix and replace it without deleting text first. */
internal fun replaceTypedSuffix(
    connection: InputConnection?,
    expected: String,
    replacement: String,
    wholeWord: Boolean = true
): Boolean {
    if (Build.VERSION.SDK_INT < 31 || connection == null || expected.isEmpty()) return false
    return runCatching {
        val current = connection.getSurroundingText(expected.length + (if (wholeWord) 1 else 0),
            if (wholeWord) 1 else 0, 0) ?: return false
        val end = current.selectionEnd
        if (current.offset < 0 || end != current.selectionStart || end < expected.length ||
            end > current.text.length || current.text.subSequence(end - expected.length, end).toString() != expected) {
            return false
        }
        if (wholeWord) {
            val start = end - expected.length
            fun wordChar(value: Char) = value.isLetterOrDigit() || value in "_'’"
            if ((start == 0 && current.offset != 0) ||
                (start > 0 && wordChar(current.text[start - 1])) ||
                (end < current.text.length && wordChar(current.text[end]))) return false
        }
        val cursor = current.offset + end
        if (Build.VERSION.SDK_INT >= 34) {
            connection.replaceText(cursor - expected.length, cursor, replacement, 1, null)
        } else {
            connection.beginBatchEdit()
            try {
                if (!connection.setSelection(cursor - expected.length, cursor)) return false
                if (connection.commitText(replacement, 1)) true
                else {
                    connection.setSelection(cursor, cursor)
                    false
                }
            } finally {
                connection.endBatchEdit()
            }
        }
    }.getOrDefault(false)
}

