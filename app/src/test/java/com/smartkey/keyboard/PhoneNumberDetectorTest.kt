package com.smartkey.keyboard

import com.smartkey.keyboard.clipboard.PhoneNumberDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNumberDetectorTest {

    @Test
    fun detectsValidPhoneNumbers() {
        assertTrue(PhoneNumberDetector.isPhoneNumber("+1 (555) 123-4567"))
        assertTrue(PhoneNumberDetector.isPhoneNumber("0300-1234567"))
        assertTrue(PhoneNumberDetector.isPhoneNumber("5551234567"))
        assertTrue(PhoneNumberDetector.isPhoneNumber("+92 321 9876543"))
        assertTrue(PhoneNumberDetector.isPhoneNumber("555-0199"))
    }

    @Test
    fun rejectsNonPhoneTextAndDates() {
        assertFalse(PhoneNumberDetector.isPhoneNumber("2026-11-28"))
        assertFalse(PhoneNumberDetector.isPhoneNumber("Hello world 1234567"))
        assertFalse(PhoneNumberDetector.isPhoneNumber("42"))
        assertFalse(PhoneNumberDetector.isPhoneNumber(""))
    }

    @Test
    fun extractsDigitsCorrectly() {
        assertEquals("15551234567", PhoneNumberDetector.extractDigits("+1 (555) 123-4567"))
    }

    @Test
    fun extractsBulk1000PhoneNumbersCleanly() {
        val bulk = (1..1000).joinToString("\n") { idx ->
            val suffix = (1000000 + idx).toString()
            if (idx % 2 == 0) "$idx. 0300-$suffix" else "+92 301 $suffix"
        }
        assertTrue(PhoneNumberDetector.isPhoneNumberList(bulk))
        val extracted = PhoneNumberDetector.extractPhoneNumbers(bulk)
        assertEquals(1000, extracted.size)
        assertEquals("+92 301 1000001", extracted.first())
        assertEquals("0300-1001000", extracted.last())

        // Mixed prose should NOT be treated as a pure phone number list
        assertFalse(PhoneNumberDetector.isPhoneNumberList("Call Ali on 03001112234 or Sara on 03001112235"))
    }

    @Test
    fun extractsEmailsAndIgnoresDigitsInsideEmailsAsPhoneNumbers() {
        val whatsappCopy = """
            [11/28, 4:09 PM] Somi Mughal:
            abx049252792@gmail.com
            xyz146280092@gmail.com
            user257727514@gmail.com
            test049252788@gmail.com
            demo090190191@gmail.com
        """.trimIndent()

        assertTrue(PhoneNumberDetector.isEmail("abx049252792@gmail.com"))
        assertFalse(PhoneNumberDetector.isPhoneNumber("abx049252792@gmail.com"))
        assertEquals(emptyList<String>(), PhoneNumberDetector.extractPhoneNumbers(whatsappCopy))

        val contacts = PhoneNumberDetector.extractContacts(whatsappCopy)
        assertEquals(
            listOf(
                "abx049252792@gmail.com",
                "xyz146280092@gmail.com",
                "user257727514@gmail.com",
                "test049252788@gmail.com",
                "demo090190191@gmail.com"
            ),
            contacts
        )
        assertEquals("5 Mails", PhoneNumberDetector.formatContactSummary(contacts))
    }

    @Test
    fun extractsBulk1000EmailsAndMixedNumbersWithEmailsCleanly() {
        val bulk1000Emails = (1..1000).joinToString("\n") { idx ->
            "$idx. user04925${1000 + idx}@gmail.com"
        }
        assertTrue(PhoneNumberDetector.isContactList(bulk1000Emails))
        val extractedEmails = PhoneNumberDetector.extractContacts(bulk1000Emails)
        assertEquals(1000, extractedEmails.size)
        assertEquals("user049251001@gmail.com", extractedEmails.first())
        assertEquals("user049252000@gmail.com", extractedEmails.last())

        val mixedLine = "Ali: 0300-1234567 / ali049252792@gmail.com"
        val mixedContacts = PhoneNumberDetector.extractContacts(mixedLine)
        assertEquals(listOf("0300-1234567", "ali049252792@gmail.com"), mixedContacts)
        assertEquals("1 Nums • 1 Mails", PhoneNumberDetector.formatContactSummary(mixedContacts))
    }
}
