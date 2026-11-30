package com.smartkey.keyboard.ime

enum class KeyboardLayer {
    LETTERS,
    SYMBOLS_1,
    SYMBOLS_2
}

enum class ShiftState {
    OFF,
    SINGLE_CAP,
    CAPS_LOCK
}

enum class KeyActionType {
    TEXT,
    SHIFT,
    BACKSPACE,
    ENTER,
    SPACE,
    SWITCH_SYMBOLS_1,
    SWITCH_SYMBOLS_2,
    SWITCH_LETTERS,
    OPEN_EMOJI
}

data class KeySpec(
    val label: String,
    val outputText: String = label,
    val actionType: KeyActionType = KeyActionType.TEXT,
    val weight: Float = 1f,
    val isSpecial: Boolean = false,
    val isAccent: Boolean = false,
    val longPressOptions: List<String> = emptyList()
)

enum class EmojiCategory(val title: String, val emojis: List<String>) {
    SMILEYS(
        "Smileys",
        listOf(
            "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣", "😊", "😇",
            "🙂", "🙃", "😉", "😌", "😍", "🥰", "😘", "😗", "😙", "😚",
            "😋", "😛", "😜", "🤪", "😝", "🤑", "🤗", "🤭", "🤫", "🤔",
            "🤐", "🤨", "😐", "😑", "😶", "😏", "😒", "🙄", "😬", "😌",
            "😔", "😪", "🤤", "😴", "😷", "🤒", "🤕", "🤢", "🤮", "🤧",
            "🥵", "🥶", "🥴", "😵", "🤯", "🤠", "🥳", "😎", "🤓", "🧐"
        )
    ),
    GESTURES(
        "Hands",
        listOf(
            "👋", "🤚", "🖐️", "✋", "🖖", "👌", "🤌", "🤏", "✌️", "🤞",
            "🤟", "🤘", "🤙", "👈", "👉", "👆", "👇", "☝️", "👍", "👎",
            "✊", "👊", "🤛", "🤜", "👏", "🙌", "👐", "🤲", "🤝", "🙏",
            "✍️", "💪", "🦾", "👀", "👁️", "🧠", "🗣️", "👤", "👥", "🫂"
        )
    ),
    HEARTS(
        "Symbols",
        listOf(
            "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "🤎", "💔",
            "❣️", "💕", "💞", "💓", "💗", "💖", "💘", "💝", "✨", "🌟",
            "⭐", "🔥", "💥", "💫", "💯", "✅", "❌", "⚠️", "❗", "❓",
            "⚡", "🎉", "🎊", "🏆", "🎯", "🔔", "🔒", "🔓", "📌", "📍"
        )
    ),
    OBJECTS(
        "Objects",
        listOf(
            "📱", "📲", "☎️", "📞", "📟", "📠", "💻", "🖥️", "⌨️", "🖨️",
            "📋", "📝", "📄", "📁", "📂", "📅", "📆", "⏰", "⏱️", "⌛",
            "🔍", "🔎", "🔑", "🗝️", "📧", "📨", "📩", "💬", "💭", "🗨️",
            "🏠", "🏢", "🚗", "✈️", "🚀", "🌍", "☀️", "🌙", "☕", "🍕"
        )
    )
}

object KeyboardLayoutDefinitions {

    private val numberRow: List<KeySpec> = listOf(
        KeySpec("1"), KeySpec("2"), KeySpec("3"), KeySpec("4"), KeySpec("5"),
        KeySpec("6"), KeySpec("7"), KeySpec("8"), KeySpec("9"), KeySpec("0")
    )

    private val lettersRow1: List<KeySpec> = listOf(
        KeySpec("q", longPressOptions = listOf("1", "q")),
        KeySpec("w", longPressOptions = listOf("2", "w")),
        KeySpec("e", longPressOptions = listOf("3", "é", "è", "ê", "ë")),
        KeySpec("r", longPressOptions = listOf("4", "r")),
        KeySpec("t", longPressOptions = listOf("5", "t")),
        KeySpec("y", longPressOptions = listOf("6", "ý", "ÿ")),
        KeySpec("u", longPressOptions = listOf("7", "ú", "ù", "û", "ü")),
        KeySpec("i", longPressOptions = listOf("8", "í", "ì", "î", "ï")),
        KeySpec("o", longPressOptions = listOf("9", "ó", "ò", "ô", "ö")),
        KeySpec("p", longPressOptions = listOf("0", "p"))
    )

    private val lettersRow2: List<KeySpec> = listOf(
        KeySpec("a", longPressOptions = listOf("@", "á", "à", "â", "ä")),
        KeySpec("s", longPressOptions = listOf("#", "ß", "ś", "š")),
        KeySpec("d", longPressOptions = listOf("$", "d")),
        KeySpec("f", longPressOptions = listOf("_", "f")),
        KeySpec("g", longPressOptions = listOf("&", "g")),
        KeySpec("h", longPressOptions = listOf("-", "h")),
        KeySpec("j", longPressOptions = listOf("+", "j")),
        KeySpec("k", longPressOptions = listOf("(", "k")),
        KeySpec("l", longPressOptions = listOf(")", "l"))
    )

    private val lettersRow3: List<KeySpec> = listOf(
        KeySpec("⇧", "", KeyActionType.SHIFT, weight = 1.45f, isSpecial = true),
        KeySpec("z", longPressOptions = listOf("*", "ž", "ź")),
        KeySpec("x", longPressOptions = listOf("\"", "x")),
        KeySpec("c", longPressOptions = listOf("'", "ç", "ć", "č")),
        KeySpec("v", longPressOptions = listOf(":", "v")),
        KeySpec("b", longPressOptions = listOf(";", "b")),
        KeySpec("n", longPressOptions = listOf("!", "ñ", "ń")),
        KeySpec("m", longPressOptions = listOf("?", "m")),
        KeySpec("⌫", "", KeyActionType.BACKSPACE, weight = 1.45f, isSpecial = true)
    )

    private fun bottomRow(
        switchLabel: String,
        switchAction: KeyActionType,
        leftPunctuation: String,
        rightPunctuation: String,
        enterLabel: String
    ): List<KeySpec> = listOf(
        KeySpec(switchLabel, "", switchAction, weight = 1.4f, isSpecial = true),
        KeySpec(leftPunctuation, leftPunctuation, weight = 0.9f, isSpecial = true),
        KeySpec("☺", "", KeyActionType.OPEN_EMOJI, weight = 0.95f, isSpecial = true),
        KeySpec("SmartKey", " ", KeyActionType.SPACE, weight = 3.8f),
        KeySpec(
            rightPunctuation,
            rightPunctuation,
            weight = 0.95f,
            isSpecial = true,
            longPressOptions = listOf(".", ",", "?", "!", "'", "@", "-", "/")
        ),
        KeySpec(enterLabel, "\n", KeyActionType.ENTER, weight = 1.5f, isSpecial = true, isAccent = true)
    )

    private val symbols1Rows: List<List<KeySpec>> = listOf(
        numberRow,
        listOf(
            KeySpec("@"), KeySpec("#"), KeySpec("$"), KeySpec("_"), KeySpec("&"),
            KeySpec("-"), KeySpec("+"), KeySpec("("), KeySpec(")"), KeySpec("/")
        ),
        listOf(
            KeySpec("=\\<", "", KeyActionType.SWITCH_SYMBOLS_2, weight = 1.45f, isSpecial = true),
            KeySpec("*"), KeySpec("\""), KeySpec("'"), KeySpec(":"),
            KeySpec(";"), KeySpec("!"), KeySpec("?"),
            KeySpec("⌫", "", KeyActionType.BACKSPACE, weight = 1.45f, isSpecial = true)
        )
    )

    private val symbols2Rows: List<List<KeySpec>> = listOf(
        listOf(
            KeySpec("~"), KeySpec("`"), KeySpec("|"), KeySpec("•"), KeySpec("√"),
            KeySpec("π"), KeySpec("÷"), KeySpec("×"), KeySpec("§"), KeySpec("∆")
        ),
        listOf(
            KeySpec("£"), KeySpec("¢"), KeySpec("€"), KeySpec("¥"), KeySpec("^"),
            KeySpec("°"), KeySpec("="), KeySpec("{"), KeySpec("}"), KeySpec("\\")
        ),
        listOf(
            KeySpec("?123", "", KeyActionType.SWITCH_SYMBOLS_1, weight = 1.45f, isSpecial = true),
            KeySpec("%"), KeySpec("©"), KeySpec("®"), KeySpec("™"),
            KeySpec("✓"), KeySpec("["), KeySpec("]"),
            KeySpec("⌫", "", KeyActionType.BACKSPACE, weight = 1.45f, isSpecial = true)
        )
    )

    fun buildRows(
        layer: KeyboardLayer,
        shiftState: ShiftState,
        showNumberRow: Boolean,
        enterLabel: String = "↵"
    ): List<List<KeySpec>> {
        return when (layer) {
            KeyboardLayer.LETTERS -> {
                val isUpper = shiftState != ShiftState.OFF
                val rows = mutableListOf<List<KeySpec>>()
                if (showNumberRow) rows.add(numberRow)
                rows.add(lettersRow1.map { applyCase(it, isUpper) })
                rows.add(lettersRow2.map { applyCase(it, isUpper) })
                rows.add(
                    lettersRow3.map { key ->
                        if (key.actionType == KeyActionType.SHIFT) {
                            val shiftGlyph = when (shiftState) {
                                ShiftState.OFF -> "⇧"
                                ShiftState.SINGLE_CAP -> "⬆"
                                ShiftState.CAPS_LOCK -> "⇪"
                            }
                            key.copy(
                                label = shiftGlyph,
                                isAccent = shiftState == ShiftState.CAPS_LOCK
                            )
                        } else {
                            applyCase(key, isUpper)
                        }
                    }
                )
                rows.add(bottomRow("?123", KeyActionType.SWITCH_SYMBOLS_1, ",", ".", enterLabel))
                rows
            }

            KeyboardLayer.SYMBOLS_1 -> {
                symbols1Rows + listOf(
                    bottomRow("ABC", KeyActionType.SWITCH_LETTERS, ",", ".", enterLabel)
                )
            }

            KeyboardLayer.SYMBOLS_2 -> {
                symbols2Rows + listOf(
                    bottomRow("ABC", KeyActionType.SWITCH_LETTERS, "<", ">", enterLabel)
                )
            }
        }
    }

    private fun applyCase(key: KeySpec, upper: Boolean): KeySpec {
        if (key.actionType != KeyActionType.TEXT || !upper) return key
        return key.copy(
            label = key.label.uppercase(),
            outputText = key.outputText.uppercase(),
            longPressOptions = key.longPressOptions.map { it.uppercase() }
        )
    }
}
