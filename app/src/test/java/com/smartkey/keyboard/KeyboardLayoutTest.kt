package com.smartkey.keyboard

import com.smartkey.keyboard.ime.EmojiCategory
import com.smartkey.keyboard.ime.KeyboardLayer
import com.smartkey.keyboard.ime.KeyboardLayoutDefinitions
import com.smartkey.keyboard.ime.ShiftState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutTest {

    @Test
    fun buildsQwertyWithAndWithoutNumberRow() {
        val withNumbers = KeyboardLayoutDefinitions.buildRows(
            layer = KeyboardLayer.LETTERS,
            shiftState = ShiftState.OFF,
            showNumberRow = true
        )
        assertEquals(5, withNumbers.size)
        assertEquals("1", withNumbers[0][0].label)
        assertEquals("q", withNumbers[1][0].label)

        val withoutNumbers = KeyboardLayoutDefinitions.buildRows(
            layer = KeyboardLayer.LETTERS,
            shiftState = ShiftState.SINGLE_CAP,
            showNumberRow = false
        )
        assertEquals(4, withoutNumbers.size)
        assertEquals("Q", withoutNumbers[0][0].label)
    }

    @Test
    fun buildsSymbolsAndEmojiCategories() {
        val sym1 = KeyboardLayoutDefinitions.buildRows(KeyboardLayer.SYMBOLS_1, ShiftState.OFF, true)
        val sym2 = KeyboardLayoutDefinitions.buildRows(KeyboardLayer.SYMBOLS_2, ShiftState.OFF, true)
        assertEquals("@", sym1[1][0].label)
        assertEquals("€", sym2[1][2].label)

        assertTrue(EmojiCategory.SMILEYS.emojis.isNotEmpty())
        assertTrue(EmojiCategory.OBJECTS.emojis.contains("📱"))
    }
}
