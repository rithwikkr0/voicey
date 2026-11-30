package com.voicey.voicey

internal object EmojiCatalog {
    data class Entry(val symbol: String, val name: String, val category: String)

    val entries = buildList {
        fun group(category: String, values: String) {
            for (line in values.trim().lines()) {
                val (symbol, name) = line.trim().split("|", limit = 2)
                add(Entry(symbol, name, category))
            }
        }
        group("Faces", """
            🙂|slightly smiling face smile happy
            😊|smiling face blush happy
            😂|laughing face tears joy
            😄|grinning face smile happy
            😅|smiling face sweat nervous
            🤭|face with hand over mouth giggle
            🤩|star eyes excited
            😎|sunglasses cool
            😢|crying face sad
            😍|heart eyes love
            😮|open mouth surprised
            🤔|thinking face question
            😴|sleeping face tired
            😬|grimacing face awkward
            🥳|partying face celebration
            🙃|upside down face
        """)
        group("Gestures", """
            👍|thumbs up approve yes
            🙏|folded hands thanks please
            🙌|raised hands hooray
            🫶|heart hands love
            🤝|handshake agreement
            👏|clapping hands applause
            👋|waving hand hello bye
            💪|flexed biceps strong
            ✌️|victory peace hand
            🤞|fingers crossed luck
            💃|dancing
        """)
        group("Hearts", """
            ❤️|red heart love
            🤍|white heart love
            💛|yellow heart love
            💚|green heart love
            💜|purple heart love
            💔|broken heart sad
        """)
        group("Objects", """
            ✨|sparkles stars
            🎉|party popper celebration
            🔥|fire hot
            🌿|herb plant leaf
            ☕|hot beverage coffee tea
            🌙|crescent moon night
            💯|hundred points
            🪷|lotus flower
            🪔|diya lamp
            🎂|birthday cake
            🍕|pizza slice
            ☀️|sun sunny
            🐶|dog face puppy
            🎵|music musical note
        """)
    }
    val categories = entries.map(Entry::category).distinct()
    val symbols = entries.map(Entry::symbol).toSet()
    fun search(query: String): List<Entry> {
        val terms = query.trim().split(Regex("\\s+")).filter(String::isNotBlank)
        if (terms.isEmpty()) return entries
        return entries.filter { entry -> terms.all { entry.name.contains(it, ignoreCase = true) || entry.symbol == it } }
    }
    fun name(symbol: String) = entries.firstOrNull { it.symbol == symbol }?.name ?: symbol
}
