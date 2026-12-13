package com.example.finpa.data.pdf

import com.example.finpa.data.security.UserPasswordProfile
import com.example.finpa.domain.model.BankIssuer
import java.util.Locale

class PasswordHintResolver {

    private val monthNamesUpper = arrayOf(
        "JAN", "FEB", "MAR", "APR", "MAY", "JUN",
        "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"
    )

    private val cardLast4Patterns = listOf(
        // Strict credit-card patterns ONLY (explicitly avoids bank A/c, mobile numbers, customer IDs)
        Regex("""(?i)credit\s*card\s*(?:no\.?|number|#)?\s*(?:ending\s*(?:with|in)?|xx+|x|\*+|•+)?\s*(?:xx+|\*+|•+|x|-|\s)*(\d{4})\b"""),
        Regex("""(?i)\bcard\s*(?:no\.?|number|#)?\s*(?:ending\s*(?:with|in)?)\s*(?:xx+|\*+|•+|x|-|\s)*(\d{4})\b"""),
        Regex("""(?i)\b\d{4}[\s-]?(?:x{4}|\*{4}|•{4}|\d{2}[x*•]{2})[\s-]?(?:x{4}|\*{4}|•{4})[\s-]?(\d{4})\b"""),
        Regex("""(?i)\bcard\s*(?:no\.?|number|#)\s*[:#-]*\s*(?:x{4,12}|\*{4,12}|•{4,12})[\s-]*(\d{4})\b"""),
        Regex("""(?i)\b(?:ending\s+(?:with|in))\s*(?:x{2,12}|\*{2,12}|•{2,12})?[\s-]*(\d{4})\b""")
    )

    /**
     * Extracts ONLY genuine credit-card 4-digit endings from email subject/body.
     * Deliberately ignores PDF filenames, bank account numbers (A/c), mobile numbers, and customer IDs.
     */
    fun extractCardLast4Candidates(
        emailSubject: String,
        emailBody: String,
        pdfFileName: String = ""
    ): List<String> {
        val found = linkedSetOf<String>()
        val combined = "$emailSubject\n$emailBody"

        // Strip account-number clauses so "Savings A/c ending 5544" is never caught by generic ending patterns
        val sanitized = combined.replace(
            Regex("""(?i)(?:savings|current|bank)?\s*(?:a/c|acct|account|mobile|phone|customer\s*id)\s*(?:no\.?|number)?\s*(?:ending\s*(?:with|in)?)?[\s:#x*•-]*\d{4,}"""),
            " "
        )

        for (regex in cardLast4Patterns) {
            regex.findAll(sanitized).forEach { match ->
                val digits = match.groupValues.getOrNull(1).orEmpty()
                if (digits.length == 4) {
                    found.add(digits)
                }
            }
        }
        return found.toList()
    }

    /**
     * Extracts a concise password instruction snippet from an email body so we can
     * inspect hints and show them to the user if manual entry is ever needed.
     */
    fun extractHintSnippet(emailBody: String): String {
        if (emailBody.isBlank()) return ""
        val lines = emailBody
            .replace("\r\n", "\n")
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val hintKeywords = listOf(
            "password", "protected", "to open", "to view", "combination",
            "first 4", "first four", "first 3", "first 5", "date of birth",
            "birth year", "year of birth", "dob", "ddmm", "mmdd", "yyyy",
            "last 4", "last four", "card ending", "card number", "example", "e.g."
        )

        val matchedIndices = lines.indices.filter { idx ->
            val lower = lines[idx].lowercase(Locale.ROOT)
            hintKeywords.any { lower.contains(it) }
        }
        if (matchedIndices.isEmpty()) return ""

        val selected = linkedSetOf<String>()
        for (idx in matchedIndices.take(8)) {
            selected.add(lines[idx])
            if (idx + 1 < lines.size && lines[idx + 1].length < 220) {
                selected.add(lines[idx + 1])
            }
        }
        return selected.joinToString("\n").take(1000)
    }

    /**
     * Builds a comprehensive, prioritized list of candidate PDF passwords using:
     * 1. Saved passwords from the encrypted vault (exact card first, then issuer)
     * 2. Hint-directed combinations matched to the email's password description
     * 3. Issuer-priority formulas across ALL major Indian banks (HDFC, Scapia/Federal, Axis,
     *    ICICI, IndusInd, SBI, Kotak, IDFC FIRST, Amex, OneCard, RBL, HSBC, SCB, Yes, AU, BOB).
     */
    fun buildCandidatePasswords(
        savedVaultPasswords: List<String>,
        issuer: BankIssuer,
        cardLast4Candidates: List<String>,
        profile: UserPasswordProfile,
        emailBody: String,
        emailSubject: String = ""
    ): List<String> {
        val candidates = linkedSetOf<String>()

        // 1. Saved vault passwords always come first
        savedVaultPasswords.filter { it.isNotBlank() }.forEach { candidates.add(it) }

        val fullEmailContext = "$emailSubject\n$emailBody"
        val lowerEmail = fullEmailContext.lowercase(Locale.ROOT)

        // Check if email explicitly prints a literal password token
        val explicitRegex = Regex("""(?i)password\s*(?:is|:)\s*([A-Za-z0-9@#!]{4,16})\b""")
        explicitRegex.find(fullEmailContext)?.groupValues?.getOrNull(1)?.let { token ->
            val lower = token.lowercase(Locale.ROOT)
            if (lower !in setOf("your", "the", "a", "an", "first", "last", "combination", "protected", "required", "format", "case")) {
                candidates.add(token)
            }
        }

        // Parse name parts
        val rawWords = profile.fullName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val firstNameClean = rawWords.firstOrNull().orEmpty().filter { it.isLetter() }
        val lastNameClean = rawWords.lastOrNull()?.takeIf { rawWords.size > 1 }.orEmpty().filter { it.isLetter() }
        val allLetters = profile.fullName.filter { it.isLetter() }

        val first4Upper = allLetters.take(4).uppercase(Locale.ROOT)
        val first4Lower = allLetters.take(4).lowercase(Locale.ROOT)
        val first4Title = first4Lower.replaceFirstChar { it.uppercase(Locale.ROOT) }

        val first3Upper = firstNameClean.take(3).uppercase(Locale.ROOT)
        val first3Lower = firstNameClean.take(3).lowercase(Locale.ROOT)
        val first5Upper = firstNameClean.take(5).uppercase(Locale.ROOT)
        val first5Lower = firstNameClean.take(5).lowercase(Locale.ROOT)
        val firstFullUpper = firstNameClean.uppercase(Locale.ROOT)
        val firstFullLower = firstNameClean.lowercase(Locale.ROOT)

        val last4NameUpper = lastNameClean.take(4).uppercase(Locale.ROOT)
        val last4NameLower = lastNameClean.take(4).lowercase(Locale.ROOT)

        // Parse DOB parts from DDMMYYYY
        val dobDigits = profile.dobDdMmYyyy.filter { it.isDigit() }
        val dd = if (dobDigits.length >= 2) dobDigits.substring(0, 2) else ""
        val mm = if (dobDigits.length >= 4) dobDigits.substring(2, 4) else ""
        val yyyy = if (dobDigits.length == 8) dobDigits.substring(4, 8) else ""
        val yy = if (dobDigits.length == 8) dobDigits.substring(6, 8) else if (dobDigits.length == 6) dobDigits.substring(4, 6) else ""
        val monthIdx = (mm.toIntOrNull() ?: 0) - 1
        val mmmUpper = if (monthIdx in 0..11) monthNamesUpper[monthIdx] else ""
        val mmmLower = mmmUpper.lowercase(Locale.ROOT)
        val mmmTitle = mmmLower.replaceFirstChar { it.uppercase(Locale.ROOT) }

        val ddmm = if (dd.length == 2 && mm.length == 2) "$dd$mm" else ""
        val mmdd = if (dd.length == 2 && mm.length == 2) "$mm$dd" else ""
        val ddmmyyyy = if (ddmm.length == 4 && yyyy.length == 4) "$ddmm$yyyy" else ""
        val ddmmyy = if (ddmm.length == 4 && yy.length == 2) "$ddmm$yy" else ""
        val yyyymmdd = if (yyyy.length == 4 && mm.length == 2 && dd.length == 2) "$yyyy$mm$dd" else ""
        val mmyy = if (mm.length == 2 && yy.length == 2) "$mm$yy" else ""
        val mmyyyy = if (mm.length == 2 && yyyy.length == 4) "$mm$yyyy" else ""
        val ddMmmYyyyUpper = if (dd.length == 2 && mmmUpper.isNotEmpty() && yyyy.length == 4) "$dd$mmmUpper$yyyy" else ""
        val ddMmmYyyyLower = if (dd.length == 2 && mmmLower.isNotEmpty() && yyyy.length == 4) "$dd$mmmLower$yyyy" else ""
        val ddMmmYyyyTitle = if (dd.length == 2 && mmmTitle.isNotEmpty() && yyyy.length == 4) "$dd$mmmTitle$yyyy" else ""
        val ddMmmUpper = if (dd.length == 2 && mmmUpper.isNotEmpty()) "$dd$mmmUpper" else ""
        val ddMmmLower = if (dd.length == 2 && mmmLower.isNotEmpty()) "$dd$mmmLower" else ""

        val cleanCardLast4s = cardLast4Candidates
            .map { it.filter { ch -> ch.isDigit() }.takeLast(4) }
            .filter { it.length == 4 }
            .distinct()
        val last4Mobile = profile.mobileLast4.filter { it.isDigit() }.takeLast(4)
        val pan = profile.panNumber.trim()

        // Case preference by email hint or bank standard
        val lowercaseIssuers = setOf(BankIssuer.ICICI, BankIssuer.INDUSIND, BankIssuer.KOTAK, BankIssuer.ONECARD, BankIssuer.RBL)
        val prefersLower = lowerEmail.contains("lower case") ||
            lowerEmail.contains("lowercase") ||
            lowerEmail.contains("small letter") ||
            (issuer in lowercaseIssuers &&
                !lowerEmail.contains("upper case") && !lowerEmail.contains("capital"))

        val primaryName4 = if (prefersLower) {
            listOf(first4Lower, first4Upper, first4Title)
        } else {
            listOf(first4Upper, first4Lower, first4Title)
        }.filter { it.length == 4 }.distinct()

        // 2. Issuer-specific top priority patterns (before generic matrix)
        when (issuer) {
            BankIssuer.SBI -> {
                // SBI Card: DDMMYYYY + last 4 of card, OR first4 + DDMM, OR DOB DDMMYYYY
                for (c4 in cleanCardLast4s) {
                    if (ddmmyyyy.isNotEmpty()) candidates.add("$ddmmyyyy$c4")
                    if (ddmm.isNotEmpty()) candidates.add("$ddmm$c4")
                }
                if (ddmmyyyy.isNotEmpty()) candidates.add(ddmmyyyy)
            }
            BankIssuer.IDFC -> {
                // IDFC FIRST: DDMM of DOB alone, or first4 + DDMM
                if (ddmm.isNotEmpty()) candidates.add(ddmm)
                if (ddmmyyyy.isNotEmpty()) candidates.add(ddmmyyyy)
            }
            BankIssuer.FEDERAL_SCAPIA -> {
                // Scapia / Federal: first4 UPPER + YYYY or DDMM, or DDMMYYYY
                primaryName4.forEach { n ->
                    if (yyyy.length == 4) candidates.add("$n$yyyy")
                    if (ddmm.length == 4) candidates.add("$n$ddmm")
                }
            }
            BankIssuer.HSBC, BankIssuer.SCB -> {
                // HSBC / Standard Chartered: DDMMYY or first4 + DDMMYY or DDMM
                if (ddmmyy.isNotEmpty()) candidates.add(ddmmyy)
                primaryName4.forEach { n ->
                    if (ddmmyy.isNotEmpty()) candidates.add("$n$ddmmyy")
                    if (ddmm.isNotEmpty()) candidates.add("$n$ddmm")
                }
            }
            BankIssuer.AU_BANK, BankIssuer.BOB, BankIssuer.YES_BANK -> {
                primaryName4.forEach { n ->
                    if (ddmm.isNotEmpty()) candidates.add("$n$ddmm")
                    if (ddmmyy.isNotEmpty()) candidates.add("$n$ddmmyy")
                }
            }
            else -> Unit
        }

        // 3. Email-description-driven priority candidates
        val mentionsYear = lowerEmail.contains("birth year") ||
            lowerEmail.contains("year of birth") ||
            lowerEmail.contains("yyyy")
        val mentionsDateMonth = lowerEmail.contains("ddmm") ||
            lowerEmail.contains("date and month") ||
            lowerEmail.contains("date & month") ||
            lowerEmail.contains("day and month") ||
            lowerEmail.contains("birth date") ||
            lowerEmail.contains("date of birth") ||
            lowerEmail.contains("dob")
        val mentionsCardDigits = lowerEmail.contains("card number") ||
            lowerEmail.contains("card ending") ||
            lowerEmail.contains("last 4 digits") ||
            lowerEmail.contains("last four digits")

        if (mentionsYear && yyyy.length == 4) {
            primaryName4.forEach { n -> candidates.add("$n$yyyy") }
        }
        if (mentionsDateMonth && ddmm.length == 4) {
            primaryName4.forEach { n -> candidates.add("$n$ddmm") }
        }
        if (mentionsCardDigits && cleanCardLast4s.isNotEmpty()) {
            for (c4 in cleanCardLast4s) {
                primaryName4.forEach { n -> candidates.add("$n$c4") }
                if (ddmmyyyy.isNotEmpty()) candidates.add("$ddmmyyyy$c4")
            }
        }

        // 4. Comprehensive issuer-ordered combinations using Name + DOB + Card Last 4
        val dobSuffixes = listOf(
            ddmm,
            yyyy,
            ddmmyyyy,
            ddmmyy,
            mmdd,
            yy,
            mmyy,
            mmyyyy,
            ddMmmUpper,
            ddMmmLower,
            ddMmmYyyyUpper,
            ddMmmYyyyLower
        ).filter { it.isNotEmpty() }.distinct()

        for (n in primaryName4) {
            for (c4 in cleanCardLast4s) {
                candidates.add("$n$c4")
            }
            for (suf in dobSuffixes) {
                candidates.add("$n$suf")
            }
            if (last4Mobile.length == 4) {
                candidates.add("$n$last4Mobile")
            }
        }

        // Pure DOB formats
        listOf(
            ddmmyyyy,
            ddmmyy,
            ddmm,
            yyyymmdd,
            ddMmmYyyyUpper,
            ddMmmYyyyTitle,
            ddMmmYyyyLower,
            if (dd.isNotEmpty() && mm.isNotEmpty() && yyyy.isNotEmpty()) "$dd-$mm-$yyyy" else "",
            if (dd.isNotEmpty() && mm.isNotEmpty() && yyyy.isNotEmpty()) "$dd/$mm/$yyyy" else ""
        ).filter { it.isNotEmpty() }.forEach { candidates.add(it) }

        // Alternate name lengths + DDMM / YYYY / Card4
        val altNames = listOf(
            firstFullUpper, firstFullLower,
            first3Upper, first3Lower,
            first5Upper, first5Lower,
            last4NameUpper, last4NameLower
        ).filter { it.length >= 3 }.distinct()

        for (n in altNames) {
            if (ddmm.length == 4) candidates.add("$n$ddmm")
            if (yyyy.length == 4) candidates.add("$n$yyyy")
            if (ddmmyyyy.length == 8) candidates.add("$n$ddmmyyyy")
            for (c4 in cleanCardLast4s) {
                candidates.add("$n$c4")
            }
        }

        // Reversed orders (Card4 + DDMM, Card4 + YYYY, DDMM + Name4, YYYY + Name4)
        for (c4 in cleanCardLast4s) {
            if (ddmm.length == 4) candidates.add("$c4$ddmm")
            if (yyyy.length == 4) candidates.add("$c4$yyyy")
            if (ddmmyyyy.length == 8) candidates.add("$c4$ddmmyyyy")
            primaryName4.forEach { n -> candidates.add("$c4$n") }
        }
        primaryName4.forEach { n ->
            if (ddmm.length == 4) candidates.add("$ddmm$n")
            if (yyyy.length == 4) candidates.add("$yyyy$n")
        }

        // PAN formats if saved
        if (pan.length == 10) {
            candidates.add(pan.uppercase(Locale.ROOT))
            candidates.add(pan.lowercase(Locale.ROOT))
        }

        return candidates.toList()
    }
}
