package com.example.finpa

import com.example.finpa.data.ai.GeminiNanoStatementHelper
import com.example.finpa.data.ai.PiiRedactor
import com.example.finpa.data.ai.SanitizedCardOption
import com.example.finpa.data.ai.SmsContextAiAnalysis
import com.example.finpa.data.pdf.EmailGateDecision
import com.example.finpa.data.pdf.PasswordHintResolver
import com.example.finpa.data.pdf.StatementParser
import com.example.finpa.data.security.UserPasswordProfile
import com.example.finpa.data.sms.RawSms
import com.example.finpa.data.sms.SmsTransactionParser
import com.example.finpa.domain.model.BankIssuer
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.TransactionDirection
import com.example.finpa.domain.model.TransactionTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyAndAiGatekeeperTest {

    private val profile = UserPasswordProfile(
        fullName = "AARAV SHARMA",
        dobDdMmYyyy = "14081992",
        panNumber = "ABCDE1234F",
        mobileLast4 = "7890"
    )

    private val statementParser = StatementParser()
    private val passwordResolver = PasswordHintResolver()

    @Test
    fun piiRedactorScrubsAllConfidentialDetailsAndKeepsHints() {
        val rawEmail = """
            Dear AARAV SHARMA,
            Your HDFC Credit Card 4321 XXXX XXXX 8765 ending with 8765 statement is ready.
            Total Due: Rs. 18,450.50 (₹18,450.50). Customer ID: 123456789.
            DOB: 14/08/1992 (or 14081992), PAN: ABCDE1234F, Mobile ending 7890.
            Contact aarav@example.com or visit https://netbanking.hdfcbank.com/pay?id=999999.
            Password is first 4 letters of your name in UPPERCASE followed by birth year YYYY.
        """.trimIndent()

        val redacted = PiiRedactor.redact(rawEmail, profile)

        // Ensure confidential PII is stripped
        assertFalse(redacted.contains("AARAV", ignoreCase = true))
        assertFalse(redacted.contains("SHARMA", ignoreCase = true))
        assertFalse(redacted.contains("8765"))
        assertFalse(redacted.contains("4321"))
        assertFalse(redacted.contains("18,450.50"))
        assertFalse(redacted.contains("123456789"))
        assertFalse(redacted.contains("14/08/1992"))
        assertFalse(redacted.contains("14081992"))
        assertFalse(redacted.contains("ABCDE1234F"))
        assertFalse(redacted.contains("7890"))
        assertFalse(redacted.contains("aarav@example.com"))
        assertFalse(redacted.contains("https://"))

        // Ensure password hint structure survives intact
        assertTrue(redacted.contains("first 4 letters of your name in UPPERCASE followed by birth year YYYY"))
    }

    @Test
    fun extractsOnlySafeSenderDomain() {
        assertEquals(
            "hdfcbank.net",
            PiiRedactor.extractSafeSenderDomain("HDFC Bank <Emailstatements.cards@hdfcbank.net>")
        )
        assertEquals(
            "federalbank.co.in",
            PiiRedactor.extractSafeSenderDomain("statements@federalbank.co.in")
        )
    }

    @Test
    fun materializesPasswordsLocallyFromAiFormulaTokens() {
        assertEquals(
            listOf("AARA1992"),
            GeminiNanoStatementHelper.materializePasswordsFromFormula(
                tokens = listOf("FIRST_4_NAME_UPPER", "DOB_YYYY"),
                profile = profile,
                cardLast4Candidates = listOf("8765")
            )
        )
        assertEquals(
            listOf("aara1408"),
            GeminiNanoStatementHelper.materializePasswordsFromFormula(
                tokens = listOf("FIRST_4_NAME_LOWER", "DOB_DDMM"),
                profile = profile,
                cardLast4Candidates = listOf("8765")
            )
        )
        assertEquals(
            listOf("AARA8765", "AARA4321"),
            GeminiNanoStatementHelper.materializePasswordsFromFormula(
                tokens = listOf("FIRST_4_NAME_UPPER", "CARD_LAST_4"),
                profile = profile,
                cardLast4Candidates = listOf("8765", "4321")
            )
        )
        assertEquals(
            listOf("AARA14AUG1992"),
            GeminiNanoStatementHelper.materializePasswordsFromFormula(
                tokens = listOf("FIRST_4_NAME_UPPER", "DOB_DDMMMYYYY_UPPER"),
                profile = profile,
                cardLast4Candidates = emptyList()
            )
        )
    }

    @Test
    fun deterministicGateRejectsNonCreditCardEmailsAndAcceptsRealBills() {
        assertEquals(
            EmailGateDecision.DEFINITELY_NOT_CREDIT_CARD,
            statementParser.classifyEmailDeterministically(
                senderEmail = "alerts@hdfcbank.net",
                emailSubject = "HDFC Bank Savings Account Statement - Nov 2026",
                emailBody = "Please find attached your monthly savings account statement.",
                pdfFileName = "Savings_Nov2026.pdf"
            )
        )
        assertEquals(
            EmailGateDecision.DEFINITELY_NOT_CREDIT_CARD,
            statementParser.classifyEmailDeterministically(
                senderEmail = "cas@nsdl.co.in",
                emailSubject = "NSDL Consolidated Account Statement (CAS)",
                emailBody = "Your demat and mutual fund holdings statement is attached.",
                pdfFileName = "NSDL_CAS.pdf"
            )
        )
        assertEquals(
            EmailGateDecision.DEFINITELY_NOT_CREDIT_CARD,
            statementParser.classifyEmailDeterministically(
                senderEmail = "billing@bescom.co.in",
                emailSubject = "Monthly Electricity Bill - Invoice",
                emailBody = "Your electricity bill and GST invoice is attached.",
                pdfFileName = "bill_nov.pdf"
            )
        )
        assertEquals(
            EmailGateDecision.LIKELY_CREDIT_CARD,
            statementParser.classifyEmailDeterministically(
                senderEmail = "statements@federalbank.co.in",
                emailSubject = "Your Scapia Credit Card Statement is ready",
                emailBody = "Minimum Amount Due and Total Amount Due details inside.",
                pdfFileName = "Scapia_Nov2026.pdf"
            )
        )
        assertEquals(
            EmailGateDecision.UNCERTAIN,
            statementParser.classifyEmailDeterministically(
                senderEmail = "noreply@somebank.in",
                emailSubject = "Your Monthly E-Statement for Nov 2026",
                emailBody = "Please find your password-protected statement attached.",
                pdfFileName = "Statement_Nov.pdf"
            )
        )
    }

    @Test
    fun postUnlockPdfValidatorDistinguishesCreditCardsFromOtherPdfs() {
        val validCreditCardPdf = """
            HDFC BANK CREDIT CARD STATEMENT
            Statement Date: 15/11/2026
            Payment Due Date: 05/12/2026
            Total Amount Due: Rs. 15,200.00
            Minimum Amount Due: Rs. 760.00
            Credit Limit: Rs. 3,00,000.00
        """.trimIndent()

        val savingsStatementPdf = """
            HDFC BANK SAVINGS ACCOUNT STATEMENT
            Account Number: 50100123456789
            Opening Balance: Rs. 1,20,000.00
            Closing Balance: Rs. 1,35,000.00
            01/11/2026 UPI-SWIGGY-123456789 450.00
        """.trimIndent()

        val gstInvoicePdf = """
            TAX INVOICE
            GST Invoice No: INV-2026-9988
            Total Payable: Rs. 2,499.00
            Thank you for shopping with us.
        """.trimIndent()

        assertTrue(statementParser.isGenuineCreditCardStatementText(validCreditCardPdf))
        assertFalse(statementParser.isGenuineCreditCardStatementText(savingsStatementPdf))
        assertFalse(statementParser.isGenuineCreditCardStatementText(gstInvoicePdf))
    }

    @Test
    fun passwordResolverDoesNotExtractBankAccountOrFilenameDigitsAsCardLast4() {
        val savingsEmail = """
            Dear Customer,
            Your HDFC Bank Savings A/c No. XX5544 statement for Nov 2026 is attached.
            Customer ID 99887766.
        """.trimIndent()

        val extracted = passwordResolver.extractCardLast4Candidates(
            emailSubject = "Monthly Statement 2026",
            emailBody = savingsEmail,
            pdfFileName = "Statement_9999_2026.pdf"
        )
        assertTrue("Should not extract A/c or filename digits as credit card last4: $extracted", extracted.isEmpty())

        val realCardEmail = "Your Axis Bank Credit Card ending with XXXX XXXX XXXX 4321 statement is attached."
        val realExtracted = passwordResolver.extractCardLast4Candidates(
            emailSubject = "Axis Bank Credit Card Statement",
            emailBody = realCardEmail,
            pdfFileName = "Axis_9999_Nov2026.pdf"
        )
        assertEquals(listOf("4321"), realExtracted)
    }

    @Test
    fun statementParserExtractsMultilineCardNumberAndMatchesKnownCards() {
        val multilinePdf = """
            AXIS BANK CREDIT CARD STATEMENT
            Card Number
            4514 XXXX XXXX 9988
            Statement Date: 14/11/2026
            Payment Due Date: 04/12/2026
            Total Amount Due: 4,200.00
            Minimum Amount Due: 210.00
        """.trimIndent()

        val parsed = statementParser.parse(multilinePdf, senderEmail = "cc.statements@axisbank.com")
        assertEquals("9988", parsed.cardLast4)

        val unmaskedLast4FallbackPdf = """
            FEDERAL BANK SCAPIA CREDIT CARD STATEMENT
            Statement Date: 18 Nov 2026
            Payment Due Date: 08 Dec 2026
            Total Amount Due: Rs. 5,000.00
            Minimum Amount Due: Rs. 250.00
            Card Ref 4321
        """.trimIndent()

        val parsedWithKnown = statementParser.parse(
            pdfText = unmaskedLast4FallbackPdf,
            senderEmail = "statements@federalbank.co.in",
            knownCardLast4s = listOf("4321", "8765")
        )
        assertEquals("4321", parsedWithKnown.cardLast4)
    }

    @Test
    fun defaultSyncStartDateIsFirstOfCurrentMonthAndNoHardcodedPiiDefaults() {
        val defaults = com.example.finpa.data.local.SyncSettings()
        val expectedIso = com.example.finpa.domain.model.FinanceFormatter.firstDayOfCurrentMonthIso()
        assertEquals(expectedIso, defaults.syncStartDateIso)
        assertEquals(expectedIso.take(7), defaults.syncStartYearMonth())

        // UserPasswordProfile must NOT ship with hardcoded personal name or DOB
        val emptyProfile = UserPasswordProfile()
        assertEquals("", emptyProfile.fullName)
        assertEquals("", emptyProfile.dobDdMmYyyy)
        assertFalse(emptyProfile.isConfigured())
    }

    @Test
    fun gmailQueryCoversAllIssuersAndPrioritizesStatementPdfs() {
        val query = com.example.finpa.data.gmail.GmailRestClient.buildStatementSearchQuery(1764547200L)
        assertTrue(query.contains("scapia"))
        assertTrue(query.contains("sbicard"))
        assertTrue(query.contains("kotak"))
        assertTrue(query.contains("idfc"))
        assertTrue(query.contains("onecard"))
        assertTrue(query.contains("-\"savings account\""))

        val attachments = listOf(
            com.example.finpa.data.gmail.GmailPdfAttachment("a1", "MITC_Terms_and_Conditions.pdf", 85_000),
            com.example.finpa.data.gmail.GmailPdfAttachment("a2", "pixel.pdf", 800),
            com.example.finpa.data.gmail.GmailPdfAttachment("a3", "Scapia_Statement_Dec2026_4321.pdf", 120_000)
        )
        val prioritized = com.example.finpa.data.gmail.GmailRestClient.prioritizePdfAttachments(attachments)
        assertEquals(1, prioritized.size)
        assertEquals("a3", prioritized.first().attachmentId)
    }

    @Test
    fun sanitizeMerchantForAiStripsPiiAndDigits() {
        val sanitized = GeminiNanoStatementHelper.sanitizeMerchantForAi(
            merchant = "AARAV SWIGGY ORDER 99887766 7890",
            profile = profile
        )
        assertFalse(sanitized.contains("AARAV", ignoreCase = true))
        assertFalse(sanitized.contains("99887766"))
        assertFalse(sanitized.contains("7890"))
        assertTrue(sanitized.contains("SWIGGY"))
    }

    @Test
    fun redactedSmsPromptStripsAllPiiAmountsAndCardDigits() {
        val cardCatalog = listOf(
            SanitizedCardOption(1L, BankIssuer.HDFC, "Swiggy HDFC ••1122"),
            SanitizedCardOption(2L, BankIssuer.HDFC, "HDFC Diners Black Metal ••3344"),
            SanitizedCardOption(3L, BankIssuer.FEDERAL_SCAPIA, "Scapia Federal ••5566")
        )
        val prompt = GeminiNanoStatementHelper.buildRedactedSmsPrompt(
            sender = "AD-FEDBNK",
            smsBody = "Dear AARAV, we received ₹3,067.00 towards your Scapia Federal credit card XX5566 from A/c 6182 Ref 634599887766. PAN ABCDE1234F Mobile 7890.",
            cardCatalog = cardCatalog,
            profile = profile
        )

        val forbidden = listOf(
            "AARAV", "3,067", "1122", "3344", "5566", "6182",
            "634599887766", "ABCDE1234F", "7890"
        )
        for (token in forbidden) {
            assertFalse("AI SMS prompt must not contain '$token'", prompt.contains(token, ignoreCase = true))
        }
        assertTrue(prompt.contains("AD-FEDBNK"))
        assertTrue(prompt.contains("Scapia Federal"))
        assertTrue(prompt.contains("Swiggy HDFC"))
        assertTrue(prompt.contains("HDFC Diners Black Metal"))
    }

    @Test
    fun smsAiTriggerOnlyActivatesWhenRequiredAndMergesSafely() {
        val smsParser = SmsTransactionParser()

        // 1. Clear UPI spend -> fast path, NO AI needed
        val clearUpi = RawSms(
            id = 1L,
            sender = "VM-HDFCBK",
            body = "Sent Rs.450.50 From HDFC Bank A/C *1234 To SWIGGY On 12/12/26 Ref 634512345678.",
            timestampMillis = 1797170000000L
        )
        val parsedUpi = smsParser.parse(clearUpi)
        assertFalse(smsParser.needsAiContextOrCardMatching(clearUpi, parsedUpi, hasDeterministicCardMatch = false, totalCardsCount = 3))

        // 2. Clear CC spend with deterministic card match -> fast path, NO AI needed
        val clearCc = RawSms(
            id = 2L,
            sender = "AD-FEDBNK",
            body = "INR 3,450.00 spent on your Federal Bank Scapia Credit Card ending 4321 at INDIGO AIRLINES on 11-12-26.",
            timestampMillis = 1797170100000L
        )
        val parsedCc = smsParser.parse(clearCc)
        assertFalse(smsParser.needsAiContextOrCardMatching(clearCc, parsedCc, hasDeterministicCardMatch = true, totalCardsCount = 3))

        // 3. Novel / quirky bank SMS missed by deterministic parser -> AI IS triggered & rescues it
        val novelSettledSms = RawSms(
            id = 3L,
            sender = "VM-HDFCBK",
            body = "Cheers! ₹2,861.00 settled for your Swiggy card. -HDFC Bank",
            timestampMillis = 1797170200000L
        )
        assertTrue(smsParser.isPotentialBankFinancialSms(novelSettledSms))
        assertNull(smsParser.parse(novelSettledSms))
        assertTrue(smsParser.needsAiContextOrCardMatching(novelSettledSms, null, hasDeterministicCardMatch = false, totalCardsCount = 3))

        val aiRescued = smsParser.applyAiContextAnalysis(
            sms = novelSettledSms,
            baseParsed = null,
            ai = SmsContextAiAnalysis(
                messageType = "CC_BILL_PAYMENT_RECEIVED",
                issuer = "HDFC",
                matchedCardIndex = 1,
                merchantName = "",
                confidence = "HIGH"
            ),
            matchedCardBankName = "HDFC Bank",
            matchedCardIssuer = BankIssuer.HDFC
        )
        assertNotNull(aiRescued)
        assertEquals(286100L, aiRescued!!.amountPaise)
        assertEquals(TransactionTrack.CREDIT_CARD, aiRescued.track)
        assertEquals(TransactionDirection.CREDIT, aiRescued.direction)
        assertEquals(ExpenseType.BILL_PAYMENT, aiRescued.expenseType)
        assertEquals(BankIssuer.HDFC, aiRescued.issuer)

        // 4. High-confidence IGNORE_NON_TRANSACTION drops false positives
        val ignored = smsParser.applyAiContextAnalysis(
            sms = novelSettledSms,
            baseParsed = null,
            ai = SmsContextAiAnalysis(messageType = "IGNORE_NON_TRANSACTION", confidence = "HIGH")
        )
        assertNull(ignored)

        // 5. Fallback plain-text parser works cleanly on devices without structured output
        val fallback = GeminiNanoStatementHelper.parseSmsFallbackResponse(
            text = """
                TYPE: CC_BILL_PAYMENT_RECEIVED
                ISSUER: FEDERAL_SCAPIA
                CARD_INDEX: 3
                MERCHANT: NONE
                CATEGORY: Transfers
                CONFIDENCE: HIGH
            """.trimIndent(),
            maxCardIndex = 3
        )
        assertNotNull(fallback)
        assertEquals("CC_BILL_PAYMENT_RECEIVED", fallback!!.messageType)
        assertEquals("FEDERAL_SCAPIA", fallback.issuer)
        assertEquals(3, fallback.matchedCardIndex)
        assertEquals("", fallback.merchantName)
        assertEquals("Transfers", fallback.categoryName)
        assertEquals("HIGH", fallback.confidence)
    }

    @Test
    fun smsTemplateCacheKeyCollapsesRepeatBankMessagesAcrossDatesAmountsAndRefs() {
        val cardCatalog = listOf(
            SanitizedCardOption(1L, BankIssuer.HDFC, "Swiggy HDFC ••1122")
        )
        val key1 = GeminiNanoStatementHelper.buildSmsTemplateCacheKey(
            sender = "VM-HDFCBK",
            smsBody = "Sent Rs.450.50 From HDFC Bank A/C *1234 To SWIGGY On 12/12/26 at 09:15 AM Ref 634512345678",
            cardCatalog = cardCatalog,
            profile = profile
        )
        val key2 = GeminiNanoStatementHelper.buildSmsTemplateCacheKey(
            sender = "VM-HDFCBK",
            smsBody = "Sent Rs.1,299.00 From HDFC Bank A/C *1234 To SWIGGY On 13/12/26 at 08:45 PM Ref 998877665544",
            cardCatalog = cardCatalog,
            profile = profile
        )
        val keyDifferentMerchant = GeminiNanoStatementHelper.buildSmsTemplateCacheKey(
            sender = "VM-HDFCBK",
            smsBody = "Sent Rs.450.50 From HDFC Bank A/C *1234 To ZOMATO On 12/12/26 at 09:15 AM Ref 634512345678",
            cardCatalog = cardCatalog,
            profile = profile
        )

        assertEquals("Repeat Swiggy SMSs on different dates/amounts must share one template cache key", key1, key2)
        assertFalse("Different merchants must NOT share a template cache key", key1 == keyDifferentMerchant)
    }

    @Test
    fun singlePassAiHandlesLoanEmiDebitAndPreservesCategory() {
        val smsParser = SmsTransactionParser()
        val loanSms = RawSms(
            id = 20L,
            sender = "VM-HDFCBK",
            body = "Alert: INR 46,251.00 auto-deducted for monthly installment reference 88776655.",
            timestampMillis = 1797172000000L
        )

        val aiLoan = smsParser.applyAiContextAnalysis(
            sms = loanSms,
            baseParsed = null,
            ai = SmsContextAiAnalysis(
                messageType = "LOAN_EMI_DEBIT",
                issuer = "HDFC",
                matchedCardIndex = 0,
                merchantName = "Personal Loan EMI",
                categoryName = "EMI & Finance",
                confidence = "HIGH"
            )
        )
        assertNotNull(aiLoan)
        assertEquals(TransactionTrack.BANK_UPI, aiLoan!!.track)
        assertEquals(TransactionDirection.DEBIT, aiLoan.direction)
        assertEquals(ExpenseType.EMI, aiLoan.expenseType)
        assertEquals(4625100L, aiLoan.amountPaise)
        assertEquals("Personal Loan EMI", aiLoan.merchantNormalized)
        assertEquals("EMI & Finance", aiLoan.aiCategoryName)

        val fallbackLoan = GeminiNanoStatementHelper.parseSmsFallbackResponse(
            text = """
                TYPE: LOAN_EMI_DEBIT
                ISSUER: HDFC
                CARD_INDEX: 0
                MERCHANT: Personal Loan EMI
                CATEGORY: EMI & Finance
                CONFIDENCE: HIGH
            """.trimIndent(),
            maxCardIndex = 3
        )
        assertNotNull(fallbackLoan)
        assertEquals("LOAN_EMI_DEBIT", fallbackLoan!!.messageType)
        assertEquals("EMI & Finance", fallbackLoan.categoryName)
    }
}
