package com.smartkey.keyboard.clipboard

object PhoneNumberDetector {

    private val PHONE_PATTERN = Regex(
        """^\s*(?:\+?\d{1,3}[\s.\-]?)?(?:\(?\d{2,4}\)?[\s.\-]?)?\d{3,4}[\s.\-]?\d{3,5}\s*$"""
    )

    private val ISO_DATE_PATTERN = Regex("""^\s*\d{4}[-/]\d{1,2}[-/]\d{1,2}\s*$""")

    private val LIST_INDEX_PREFIX = Regex("""^\s*\d{1,4}[.)]\s+""")

    private val EMAIL_PATTERN = Regex(
        """^\s*[A-Za-z0-9][A-Za-z0-9._%+\-]*@(?:[A-Za-z0-9\-]+\.)+[A-Za-z]{2,}\s*$"""
    )

    private val INLINE_EMAIL_REGEX = Regex(
        """(?<![A-Za-z0-9._%+\-])[A-Za-z0-9][A-Za-z0-9._%+\-]*@(?:[A-Za-z0-9\-]+\.)+[A-Za-z]{2,}(?![A-Za-z0-9_%+\-@]|\.[A-Za-z0-9])"""
    )

    private val INLINE_PHONE_REGEX = Regex(
        """(?<!\d)(?:\+\d{1,3}[\s\-]?|00\d{1,3}[\s\-]?)?(?:\(?\d{2,4}\)?[\s.\-]?)?\d{3,5}[\s.\-]?\d{3,6}(?!\d)"""
    )

    fun extractDigits(text: String): String {
        return buildString(text.length) {
            for (ch in text) {
                if (ch.isDigit()) append(ch)
            }
        }
    }

    fun isPhoneNumber(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 28) return false
        if (trimmed.any { it.isLetter() }) return false
        if (ISO_DATE_PATTERN.matches(trimmed)) return false

        val digits = extractDigits(trimmed)
        if (digits.length !in 7..15) return false

        return PHONE_PATTERN.matches(trimmed)
    }

    fun isEmail(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 254) return false
        return EMAIL_PATTERN.matches(trimmed)
    }

    fun isContactItem(text: String): Boolean = isPhoneNumber(text) || isEmail(text)

    fun formatContactSummary(items: List<String>): String {
        val mailCount = items.count { isEmail(it) }
        val phoneCount = items.size - mailCount
        return when {
            mailCount == 0 -> "$phoneCount Numbers"
            phoneCount == 0 -> "$mailCount Mails"
            else -> "$phoneCount Nums • $mailCount Mails"
        }
    }

    /**
     * Returns true when [text] is a list of 2 or more phone numbers (newline-, comma-,
     * semicolon-, or space-separated, optionally numbered like "1. 03001112234")
     * rather than normal prose containing numbers.
     */
    fun isPhoneNumberList(text: String): Boolean = isListOf(text, ::isPhoneNumber)

    /**
     * Returns true when [text] is a list of 2 or more phone numbers and/or email addresses
     * (newline-, comma-, semicolon-, or space-separated, optionally numbered).
     */
    fun isContactList(text: String): Boolean = isListOf(text, ::isContactItem)

    private inline fun isListOf(text: String, predicate: (String) -> Boolean): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || predicate(trimmed)) return false

        val segments = trimmed.split('\n', '\r', ',', ';')
            .map { it.replace(LIST_INDEX_PREFIX, "").trim() }
            .filter { it.isNotEmpty() }

        if (segments.size >= 2) {
            return segments.all(predicate)
        }

        val spaceTokens = trimmed.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (spaceTokens.size >= 2) {
            return spaceTokens.all(predicate)
        }

        return false
    }

    /**
     * Extracts individual phone numbers from a single or bulk-copied text block
     * (newline-, comma-, semicolon-, or space-separated lists of up to 500+ numbers),
     * ignoring digits embedded inside email addresses.
     */
    fun extractPhoneNumbers(text: String): List<String> {
        return extractFromText(text, includePhones = true, includeEmails = false)
    }

    fun extractEmails(text: String): List<String> {
        return extractFromText(text, includePhones = false, includeEmails = true)
    }

    /**
     * Extracts individual phone numbers and email addresses from a single or bulk-copied
     * text block (up to 500+ items) while preserving order of appearance.
     */
    fun extractContacts(text: String): List<String> {
        return extractFromText(text, includePhones = true, includeEmails = true)
    }

    private fun extractFromText(
        text: String,
        includePhones: Boolean,
        includeEmails: Boolean
    ): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (includePhones && isPhoneNumber(trimmed)) return listOf(trimmed)
        if (includeEmails && isEmail(trimmed)) return listOf(trimmed)
        if (!includeEmails && isEmail(trimmed)) return emptyList()

        val spaceTokens = trimmed.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (!trimmed.contains('\n') && !trimmed.contains(',') && !trimmed.contains(';') &&
            spaceTokens.size >= 2 && spaceTokens.all { isContactItem(it) }
        ) {
            return spaceTokens.filter {
                (includePhones && isPhoneNumber(it)) || (includeEmails && isEmail(it))
            }
        }

        val results = ArrayList<String>()
        val lines = trimmed.split('\n', '\r', ',', ';')
        for (segment in lines) {
            val clean = segment.replace(LIST_INDEX_PREFIX, "").trim()
            if (clean.isEmpty()) continue
            if (isPhoneNumber(clean)) {
                if (includePhones) results.add(clean)
                continue
            }
            if (isEmail(clean)) {
                if (includeEmails) results.add(clean)
                continue
            }

            val emailMatches = INLINE_EMAIL_REGEX.findAll(clean).toList()
            val maskedForPhone = if (emailMatches.isEmpty()) {
                clean
            } else {
                val chars = clean.toCharArray()
                for (m in emailMatches) {
                    for (i in m.range) {
                        chars[i] = ' '
                    }
                }
                String(chars)
            }

            val segmentHits = ArrayList<Pair<Int, String>>()
            if (includeEmails) {
                for (m in emailMatches) {
                    segmentHits.add(m.range.first to m.value)
                }
            }
            if (includePhones) {
                for (match in INLINE_PHONE_REGEX.findAll(maskedForPhone)) {
                    val candidate = match.value.trim().trimEnd('.', '-', ' ')
                    if (candidate.isEmpty()) continue
                    if (ISO_DATE_PATTERN.matches(candidate)) continue
                    val digits = extractDigits(candidate)
                    if (digits.length in 7..15) {
                        segmentHits.add(match.range.first to candidate)
                    }
                }
            }

            if (segmentHits.size > 1) {
                segmentHits.sortBy { it.first }
            }
            for ((_, value) in segmentHits) {
                results.add(value)
            }
        }
        return results
    }
}
