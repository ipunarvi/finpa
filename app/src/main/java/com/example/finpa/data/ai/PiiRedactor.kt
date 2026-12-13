package com.example.finpa.data.ai

import com.example.finpa.data.security.UserPasswordProfile

/**
 * Strictly redacts personal, financial, and account-identifying information BEFORE
 * passing any email snippet to on-device Gemini Nano.
 *
 * Neither the user's real name, DOB, PAN, card digits, account numbers, email addresses,
 * rupee balances, nor actual passwords are ever included in AI prompts.
 */
object PiiRedactor {

    private val emailRegex = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val urlRegex = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val currencyAmountRegex = Regex("""(?i)(?:rs\.?|inr|₹)\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?""")
    private val panRegex = Regex("""\b[A-Z]{5}[0-9]{4}[A-Z]\b""")
    private val maskedNumberRegex = Regex("""(?i)(?:[0-9]{4}[\s-]?)?(?:x{2,12}|\*{2,12})[\s-]*(?:x{2,8}|\*{2,8})?[\s-]*[0-9]{2,6}\b""")
    private val longNumberRegex = Regex("""\b\d{6,}\b""")
    private val endingDigitsRegex = Regex("""(?i)(ending\s*(?:with|in)?\s*)\d{4}\b""")
    private val cardHolderLineNameRegex = Regex("""(?m)^[A-Z][A-Z.\s]{2,36}(?=\s+Credit Card No\.)""")
    private val addressPrefixLineRegex = Regex("""(?im)^(?:h\.?\s*no\.?|house\s*no\.?|flat\s*no\.?|apt\s*no\.?|plot\s*no\.?)[^\n]*""")

    fun extractSafeSenderDomain(senderHeader: String): String {
        val emailMatch = emailRegex.find(senderHeader)?.value
        if (emailMatch != null) {
            return emailMatch.substringAfter("@").lowercase()
        }
        return senderHeader.substringAfter("@", "").substringBefore(">").trim().lowercase()
    }

    fun redact(text: String, profile: UserPasswordProfile): String {
        if (text.isBlank()) return ""
        var safe = text

        // 1. Scrub user's own name words & full name
        val fullName = profile.fullName.trim()
        if (fullName.length >= 3) {
            safe = safe.replace(fullName, "[USER_NAME]", ignoreCase = true)
            fullName.split(Regex("\\s+"))
                .filter { it.length >= 3 }
                .forEach { word ->
                    safe = safe.replace(Regex("\\b${Regex.escape(word)}\\b", RegexOption.IGNORE_CASE), "[USER_NAME]")
                }
        }

        // 2. Scrub user's DOB & PAN & mobile last 4 if present
        val dobDigits = profile.dobDdMmYyyy.filter { it.isDigit() }
        if (dobDigits.length == 8) {
            val dd = dobDigits.substring(0, 2)
            val mm = dobDigits.substring(2, 4)
            val yyyy = dobDigits.substring(4, 8)
            safe = safe.replace(dobDigits, "[DOB]")
            safe = safe.replace("$dd/$mm/$yyyy", "[DOB]")
            safe = safe.replace("$dd-$mm-$yyyy", "[DOB]")
        }
        if (profile.panNumber.length == 10) {
            safe = safe.replace(profile.panNumber, "[PAN]", ignoreCase = true)
        }
        if (profile.mobileLast4.length == 4) {
            safe = safe.replace(profile.mobileLast4, "[MOBILE_LAST4]")
        }

        // 3. Scrub emails, URLs, PANs, monetary amounts, masked card/account numbers, long IDs
        safe = urlRegex.replace(safe, "[URL]")
        safe = emailRegex.replace(safe, "[EMAIL]")
        safe = panRegex.replace(safe, "[PAN]")
        safe = currencyAmountRegex.replace(safe, "[AMOUNT]")
        safe = maskedNumberRegex.replace(safe, "[MASKED_NUMBER]")
        safe = endingDigitsRegex.replace(safe, "$1[LAST4]")
        safe = cardHolderLineNameRegex.replace(safe, "[CARDHOLDER]")
        safe = addressPrefixLineRegex.replace(safe, "[ADDRESS]")
        safe = longNumberRegex.replace(safe, "[REDACTED_ID]")

        return safe
            .replace(Regex("[ \\t]{2,}"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }
}
