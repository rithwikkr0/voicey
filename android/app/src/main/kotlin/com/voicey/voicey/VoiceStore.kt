package com.voicey.voicey

import android.content.Context
import org.json.JSONArray

internal class VoiceStore(context: Context) {
    private val prefs = context.getSharedPreferences("voicey_settings", Context.MODE_PRIVATE)
    var language: String
        get() = Languages.validated(prefs.getString("language", null))
        set(value) { prefs.edit().putString("language", Languages.validated(value)).apply() }
    var keyLayout: KeyLayout
        get() = KeyLayout.resolve(prefs.getString("keyLayout", null))
        set(value) { prefs.edit().putString("keyLayout", value.id).apply() }
    var wordSuggestions: Boolean
        get() = prefs.getBoolean("wordSuggestions", true)
        set(value) { prefs.edit().putBoolean("wordSuggestions", value).apply() }
    var autoCorrect: Boolean
        get() = prefs.getBoolean("autoCorrect", false)
        set(value) { prefs.edit().putBoolean("autoCorrect", value).apply() }
    var customEmoji: List<String>
        get() {
            val saved = prefs.getString("customEmoji", null) ?: return EmojiSets.values.getValue("Everyday")
            return runCatching {
                val json = JSONArray(saved)
                validateEmoji((0 until json.length()).map { json.getString(it) })
            }.getOrElse { EmojiSets.values.getValue("Everyday") }
        }
        set(value) { prefs.edit().putString("customEmoji", JSONArray(validateEmoji(value)).toString()).apply() }
    private fun validateEmoji(values: List<String>) = values.filter(EmojiSets.palette::contains).distinct().take(8)
    private val emojiSets get() = EmojiSets.values + ("Custom" to customEmoji)
    val selectedEmoji get() = emojiSets[emojiSet] ?: EmojiSets.values.getValue("Everyday")
    var expressions: Boolean
        get() = prefs.getBoolean("expressions", false)
        set(value) { prefs.edit().putBoolean("expressions", value).apply() }
    var emojiSet: String
        get() = prefs.getString("emojiSet", "Everyday") ?: "Everyday"
        set(value) { if (value == "Custom" || EmojiSets.values.containsKey(value)) prefs.edit().putString("emojiSet", value).apply() }
    var keyboardHeight: String
        get() = validHeight(prefs.getString("keyboardHeight", null))
        set(value) { prefs.edit().putString("keyboardHeight", validHeight(value)).apply() }
    var keyboardTheme: String
        get() = validTheme(prefs.getString("keyboardTheme", null))
        set(value) { prefs.edit().putString("keyboardTheme", validTheme(value)).apply() }
    var haptics: Boolean
        get() = prefs.getBoolean("haptics", true)
        set(value) { prefs.edit().putBoolean("haptics", value).apply() }
    val recentEmoji: List<String>
        get() = runCatching {
            val json = JSONArray(prefs.getString("recentEmoji", "[]"))
            (0 until json.length()).map { json.getString(it) }.filter(EmojiCatalog.symbols::contains).take(24)
        }.getOrDefault(emptyList())
    fun rememberEmoji(emoji: String) {
        if (emoji in EmojiCatalog.symbols) {
            prefs.edit().putString("recentEmoji", JSONArray((listOf(emoji) + recentEmoji).distinct().take(24)).toString()).apply()
        }
    }
    fun clearEmojiRecents() { prefs.edit().remove("recentEmoji").apply() }
    private fun validHeight(value: String?) = value?.takeIf { it in listOf("compact", "standard", "tall") } ?: "standard"
    private fun validTheme(value: String?) = value?.takeIf { it in listOf("system", "light", "dark") } ?: "system"
    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(value) { prefs.edit().putBoolean("onboarded", value).apply() }
    var theme: String
        get() = prefs.getString("theme", "system") ?: "system"
        set(value) { if (value in listOf("system", "light", "dark")) prefs.edit().putString("theme", value).apply() }

    fun payload() = mapOf("language" to language, "expressions" to expressions, "emojiSet" to emojiSet,
        "onboarded" to onboarded, "theme" to theme, "emojiSets" to emojiSets, "emojiPalette" to EmojiSets.palette,
        "languages" to Languages.labels, "keyLayout" to keyLayout.id, "wordSuggestions" to wordSuggestions,
        "autoCorrect" to autoCorrect, "keyboardHeight" to keyboardHeight, "keyboardTheme" to keyboardTheme, "haptics" to haptics)
}

