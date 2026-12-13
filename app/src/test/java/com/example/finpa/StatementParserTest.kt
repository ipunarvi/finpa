package com.example.finpa

import com.example.finpa.data.pdf.PasswordHintResolver
import com.example.finpa.data.pdf.PdfTextCell
import com.example.finpa.data.pdf.PdfVisualRow
import com.example.finpa.data.pdf.StatementParser
import com.example.finpa.data.security.UserPasswordProfile
import com.example.finpa.domain.model.BankIssuer
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.FinanceFormatter
import com.example.finpa.domain.model.ReconciliationStatus
import com.example.finpa.domain.model.TransactionDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StatementParserTest {

    private val statementParser = StatementParser()
    private val passwordResolver = PasswordHintResolver()

    @Test
    fun parsesHdfcCreditCardStatement() {
        val samplePdfText = """
            HDFC BANK CREDIT CARD STATEMENT
            Regalia Gold Credit Card
            Card No: 4321 XXXX XXXX 8765
            Statement Date: 15/11/2026
            Payment Due Date    Total Dues    Minimum Amount Due
            05/12/2026          18,450.50     925.00
            
            Domestic Transactions
            02/11/2026 19:45:12 SWIGGY BANGALORE 12 645.00
            05/11/2026 11:10:00 AMAZON PAY INDIA 84 4,299.50
            10/11/2026 SMARTEMI PRINCIPAL 1/6 3,506.00
            12/11/2026 NEFT PAYMENT RECEIVED 10,000.00 Cr
        """.trimIndent()

        val parsed = statementParser.parse(
            pdfText = samplePdfText,
            emailSubject = "HDFC Bank Credit Card Statement",
            senderEmail = "Emailstatements.cards@hdfcbank.net"
        )

        assertEquals(BankIssuer.HDFC, parsed.issuer)
        assertEquals("8765", parsed.cardLast4)
        assertTrue(parsed.cardName.contains("Regalia Gold"))
        assertEquals("2026-11", parsed.statementMonth)
        assertEquals(1845050L, parsed.totalDuePaise)
        assertEquals(92500L, parsed.minimumDuePaise)
        assertEquals(4, parsed.lineItems.size)

        val swiggy = parsed.lineItems[0]
        assertEquals(64500L, swiggy.amountPaise)
        assertEquals(TransactionDirection.DEBIT, swiggy.direction)
        assertEquals(ExpenseType.PURCHASE, swiggy.expenseType)

        val emi = parsed.lineItems[2]
        assertEquals(ExpenseType.EMI, emi.expenseType)

        val payment = parsed.lineItems[3]
        assertEquals(TransactionDirection.CREDIT, payment.direction)
        assertEquals(ExpenseType.BILL_PAYMENT, payment.expenseType)
    }

    @Test
    fun parsesFederalScapiaCreditCardStatement() {
        val samplePdfText = """
            Federal Bank - Scapia Co-branded Credit Card Statement
            Card Number: 5241XXXXXXXX4321
            Statement Date: 18 Nov 2026
            Payment Due Date: 08 Dec 2026
            Total Amount Due: Rs. 12,340.00
            Minimum Amount Due: Rs. 620.00
            
            Transactions
            01 Nov 2026 UBER INDIA TRIP 340.00 DR
            04 Nov 2026 INDIGO AIRLINES 8,500.00 DR
            09 Nov 2026 STARBUCKS COFFEE 3,500.00 DR
        """.trimIndent()

        val parsed = statementParser.parse(
            pdfText = samplePdfText,
            emailSubject = "Your Scapia Federal Credit Card Statement is ready",
            senderEmail = "statements@federalbank.co.in"
        )

        assertEquals(BankIssuer.FEDERAL_SCAPIA, parsed.issuer)
        assertEquals("4321", parsed.cardLast4)
        assertTrue(parsed.cardName.contains("Scapia"))
        assertEquals(1234000L, parsed.totalDuePaise)
        assertEquals(62000L, parsed.minimumDuePaise)
        assertEquals(3, parsed.lineItems.size)
    }

    @Test
    fun parsesAxisAndIciciStatements() {
        val axisText = """
            AXIS BANK - FLIPKART AXIS BANK CREDIT CARD
            Card Number: 4514********9988
            Statement Generation Date: 14/11/2026
            Payment Due Date: 04/12/2026
            Total Payment Due: 6,250.00
            Minimum Payment Due: 315.00
            03/11/2026 FLIPKART INTERNET SHOPPING 5,000.00 Dr
            08/11/2026 ZOMATO ORDER DINING 1,250.00 Dr
        """.trimIndent()

        val axis = statementParser.parse(axisText, senderEmail = "cc.statements@axisbank.com")
        assertEquals(BankIssuer.AXIS, axis.issuer)
        assertEquals("9988", axis.cardLast4)
        assertEquals(625000L, axis.totalDuePaise)
        assertEquals(2, axis.lineItems.size)

        val iciciText = """
            ICICI BANK AMAZON PAY CREDIT CARD STATEMENT
            Card Number: 4315XXXXXXXX2211
            STATEMENT DATE: 20/11/2026
            PAYMENT DUE DATE: 10/12/2026
            Total Amount due: 9,800.00
            Minimum Amount due: 490.00
            05/11/2026 9876543210 AMAZON SELLER SERVICES 98 9,800.00
            15/11/2026 9876543211 BBPS PAYMENT RECEIVED 0 4,500.00 CR
        """.trimIndent()

        val icici = statementParser.parse(iciciText, senderEmail = "credit_cards@icicibank.com")
        assertEquals(BankIssuer.ICICI, icici.issuer)
        assertEquals("2211", icici.cardLast4)
        assertEquals(980000L, icici.totalDuePaise)
        assertEquals(2, icici.lineItems.size)
        assertEquals(TransactionDirection.CREDIT, icici.lineItems[1].direction)
    }

    @Test
    fun buildsPasswordCandidatesAndExtractsHint() {
        val emailBody = """
            Dear Aarav,
            Your HDFC Bank Credit Card ending with XXXX XXXX XXXX 8765 statement is attached.
            To open the password protected PDF, enter the first 4 letters of your name in UPPERCASE followed by birth year or DDMM of your date of birth.
        """.trimIndent()

        val hint = passwordResolver.extractHintSnippet(emailBody)
        assertTrue(hint.contains("first 4 letters", ignoreCase = true))

        val cardLast4s = passwordResolver.extractCardLast4Candidates(
            emailSubject = "HDFC Bank Credit Card Statement",
            emailBody = emailBody,
            pdfFileName = "HDFC_8765_Nov2026.pdf"
        )
        assertTrue(cardLast4s.contains("8765"))

        val profile = UserPasswordProfile(
            fullName = "AARAV SHARMA",
            dobDdMmYyyy = "14081992"
        )
        val hdfcCandidates = passwordResolver.buildCandidatePasswords(
            savedVaultPasswords = emptyList(),
            issuer = BankIssuer.HDFC,
            cardLast4Candidates = cardLast4s,
            profile = profile,
            emailBody = emailBody
        )
        assertTrue(hdfcCandidates.contains("AARA1992"))
        assertTrue(hdfcCandidates.contains("AARA1408"))
        assertTrue(hdfcCandidates.contains("AARA8765"))
        assertTrue(hdfcCandidates.contains("AARA14081992"))

        val iciciCandidates = passwordResolver.buildCandidatePasswords(
            savedVaultPasswords = listOf("savedPwd1"),
            issuer = BankIssuer.ICICI,
            cardLast4Candidates = listOf("2211"),
            profile = profile,
            emailBody = ""
        )
        // Saved vault password must always be tried first
        assertEquals("savedPwd1", iciciCandidates.first())
        assertTrue(iciciCandidates.contains("aara1408"))
        assertTrue(iciciCandidates.contains("aara1992"))

        val indusIndCandidates = passwordResolver.buildCandidatePasswords(
            savedVaultPasswords = emptyList(),
            issuer = BankIssuer.INDUSIND,
            cardLast4Candidates = listOf("4411"),
            profile = profile,
            emailBody = ""
        )
        assertTrue(indusIndCandidates.contains("aara1408"))
        assertTrue(indusIndCandidates.contains("AARA1408"))
    }

    @Test
    fun parsesIndusIndCreditCardStatement() {
        val samplePdfText = """
            INDUSIND BANK LEGEND CREDIT CARD STATEMENT
            Card Number: 4375 XXXX XXXX 4411
            Statement Date: 16/11/2026
            Payment Due Date: 06/12/2026
            Total Amount Due: Rs. 7,890.00
            Minimum Amount Due: Rs. 395.00

            Domestic Transactions
            03/11/2026 ZEPTO GROCERY 890.00 Dr
            08/11/2026 MAKE MY TRIP FLIGHT 7,000.00 Dr
        """.trimIndent()

        val parsed = statementParser.parse(
            pdfText = samplePdfText,
            emailSubject = "Your IndusInd Bank Credit Card e-Statement",
            senderEmail = "creditcards@indusind.com"
        )

        assertEquals(BankIssuer.INDUSIND, parsed.issuer)
        assertEquals("4411", parsed.cardLast4)
        assertTrue(parsed.cardName.contains("IndusInd Legend"))
        assertEquals(789000L, parsed.totalDuePaise)
        assertEquals(39500L, parsed.minimumDuePaise)
        assertEquals(2, parsed.lineItems.size)
    }

    @Test
    fun extractsExactTotalDueWithoutCrossColumnCreditLimitOrPreviousBalanceBleed() {
        // Case 1: 2-column PDF where Available Credit Limit sits on the same line as Total Amount Due
        val twoColumnBleedPdf = """
            ICICI BANK CREDIT CARD STATEMENT
            Card Number: 4315 XXXX XXXX 4410
            Statement Date: 05/12/2026
            Payment Due Date: 25/12/2026
            Total Amount due    Credit Limit (Including cash): `1,27,455.00    Available Credit: `1,04,466.00
            `22,989.00
            Minimum Amount due
            `1,150.00
        """.trimIndent()

        val rawPage1 = """
            ICICI BANK CREDIT CARD STATEMENT
            Card Number: 4315 XXXX XXXX 4410
            Total Amount due
            `22,989.00
            Minimum Amount due
            `1,150.00
            Credit Limit (Including cash)
            `1,27,455.00
            Available Credit (Including cash)
            `1,04,466.00
        """.trimIndent()

        val parsedTwoCol = statementParser.parse(
            pdfText = twoColumnBleedPdf,
            senderEmail = "credit_cards@icicibank.com",
            page1RawOrderText = rawPage1
        )
        assertEquals("4410", parsedTwoCol.cardLast4)
        assertEquals(2298900L, parsedTwoCol.totalDuePaise)
        assertEquals(115000L, parsedTwoCol.minimumDuePaise)

        // Case 2: Single-space collapsed multi-column Account Summary table (Opening Balance = 1,04,466 vs Total Dues = 22,989)
        val compressedTablePdf = """
            HDFC BANK CREDIT CARD STATEMENT
            Card No: 4321 XXXX XXXX 4410
            Statement Date: 05/12/2026
            Payment Due Date: 25/12/2026
            Opening Balance Payment/Credits Purchase/Debits Finance Charges Total Dues
            1,04,466.00 1,04,466.00 22,989.00 0.00 22,989.00
            Minimum Amount Due: 1,150.00
        """.trimIndent()

        val parsedCompressed = statementParser.parse(
            pdfText = compressedTablePdf,
            senderEmail = "Emailstatements.cards@hdfcbank.net"
        )
        assertEquals(2298900L, parsedCompressed.totalDuePaise)
        assertEquals(115000L, parsedCompressed.minimumDuePaise)

        // Case 3: Whole-rupee Total Amount Due (no .00) + wrapped 2-line header + prose disclaimer
        val wholeRupeePdf = """
            AXIS BANK CREDIT CARD STATEMENT
            Card Number: 4514 XXXX XXXX 4410
            Statement Date: 05/12/2026
            Payment Due Date: 25/12/2026
            Please pay Total Amount Due before due date to avoid late fee of Rs. 1,300.00 and interest charges.
            Total Payment     Minimum Payment     Credit Limit      Available Credit
            Due               Due                                   Limit
            ₹22,989           ₹1,150              ₹1,27,455         ₹1,04,466
        """.trimIndent()

        val parsedWhole = statementParser.parse(
            pdfText = wholeRupeePdf,
            senderEmail = "cc.statements@axisbank.com"
        )
        assertEquals(2298900L, parsedWhole.totalDuePaise)
        assertEquals(115000L, parsedWhole.minimumDuePaise)

        // Case 4: Email body cross-check overrides ambiguous PDF credit limit figure
        val emailBody = """
            Dear Customer,
            Your Credit Card ending 4410 statement is ready.
            Total Amount Due: Rs. 22,989.00
            Minimum Amount Due: Rs. 1,150.00
            Payment Due Date: 25/12/2026
        """.trimIndent()

        val parsedWithEmail = statementParser.parse(
            pdfText = twoColumnBleedPdf,
            senderEmail = "credit_cards@icicibank.com",
            emailBody = emailBody
        )
        assertEquals(2298900L, parsedWithEmail.totalDuePaise)
        assertEquals(115000L, parsedWithEmail.minimumDuePaise)
    }

    @Test
    fun parsesNewHdfcStatementCreditsRewardsAndCleanMerchantNames() {
        val newHdfcPdf = """
            HDFC BANK CREDIT CARD STATEMENT
            Card No: 4321 XXXX XXXX 4410
            Statement Date: 02/12/2026
            Payment Due Date: 22/12/2026
            Total Amount Due: ₹22,989
            Minimum Amount Due: ₹1,150

            Domestic Transactions
            30/11/2026| 20:01 MAXIMIZEMUMBAI + 70 C 2,231.25
            30/11/2026| 16:55 PNG HEALTH CAREBANGALORE C 2,390.00
            30/11/2026| 20:49 EMI BEST UNITED INDIA C 2,599.01
            30/11/2026| 20:29 ADIDASBENGALURU + 65 C 1,999.00
            29/11/2026| 08:53 AIRTEL INGURGAON C 1,731.00
            22/11/2026| 14:25 BPPY CC PAYMENT + C 81,477.00
            21/11/2026| 11:10 SWIGGY REFUND + C 243.70

            Loan Summary
            15/06/2025 BEST UNITED INDIA LOAN 31,188.00
        """.trimIndent()

        val parsed = statementParser.parse(
            pdfText = newHdfcPdf,
            senderEmail = "Emailstatements.cards@hdfcbank.net"
        )

        assertEquals(2298900L, parsed.totalDuePaise)
        assertEquals(115000L, parsed.minimumDuePaise)
        // Loan Summary row must NOT be parsed as a transaction!
        assertEquals(7, parsed.lineItems.size)

        // Merchant names must be stripped of HH:mm, + 70 reward points, and HDFC's "C" rupee glyph
        assertEquals("MAXIMIZEMUMBAI", parsed.lineItems[0].merchantRaw)
        assertEquals(TransactionDirection.DEBIT, parsed.lineItems[0].direction)

        assertEquals("ADIDASBENGALURU", parsed.lineItems[3].merchantRaw)
        assertEquals(TransactionDirection.DEBIT, parsed.lineItems[3].direction)

        assertEquals("AIRTEL INGURGAON", parsed.lineItems[4].merchantRaw)
        assertEquals(TransactionDirection.DEBIT, parsed.lineItems[4].direction)

        // HDFC "+ C 81,477.00" bill payment MUST be CREDIT + BILL_PAYMENT (NOT debit spend!)
        val billPayment = parsed.lineItems[5]
        assertEquals("BPPY CC PAYMENT", billPayment.merchantRaw)
        assertEquals(TransactionDirection.CREDIT, billPayment.direction)
        assertEquals(ExpenseType.BILL_PAYMENT, billPayment.expenseType)

        // HDFC "+ C 243.70" refund MUST be CREDIT + REFUND
        val refund = parsed.lineItems[6]
        assertEquals(TransactionDirection.CREDIT, refund.direction)
        assertEquals(ExpenseType.REFUND, refund.expenseType)

        // Total debit spend excludes bill payment & refund!
        val debitSpend = parsed.lineItems
            .filter { it.direction == TransactionDirection.DEBIT && it.expenseType != ExpenseType.BILL_PAYMENT }
            .sumOf { it.amountPaise }
        assertEquals(1095026L, debitSpend)
    }

    @Test
    fun statementPeriodUsesClosingDateForScapiaDec1Bill() {
        val scapiaPdf = """
            Federal Bank - Scapia Co-branded Credit Card Statement
            Card Number: 5241XXXXXXXX4321
            Statement Period: 02 Nov 2026 - 01 Dec 2026
            Payment Due Date: 21 Dec 2026
            Total Amount Due: Rs. 8,500.00
            Minimum Amount Due: Rs. 425.00
        """.trimIndent()

        val parsed = statementParser.parse(
            pdfText = scapiaPdf,
            emailSubject = "Your Scapia Federal Credit Card Statement is ready",
            senderEmail = "statements@federalbank.co.in"
        )
        assertEquals("2026-12", parsed.statementMonth)
        assertEquals(850000L, parsed.totalDuePaise)
    }

    @Test
    fun page1CashPointsSummaryDoesNotSkipCardTransactionsAndKeepsUpiDebits() {
        val hdfcSecondCardPdf = """
            HDFC BANK CREDIT CARD STATEMENT
            Card No: 6521 XXXX XXXX 2288
            Statement Date: 02/12/2026
            Payment Due Date: 22/12/2026
            Total Amount Due: ₹2,861
            Minimum Amount Due: ₹200

            CashPoints Summary
            Opening Balance 100 Earned 50 Closing Balance 150

            DATE & TIME | TRANSACTION DESCRIPTION | REWARDS | AMOUNT
            28/11/2026| 12:10 UPI PAYMENT SWIGGY C 1,861.00
            29/11/2026| 19:05 ONLINE PAYMENT BESCOM C 1,000
        """.trimIndent()

        val parsed = statementParser.parse(
            pdfText = hdfcSecondCardPdf,
            senderEmail = "Emailstatements.cards@hdfcbank.net"
        )
        assertEquals("2288", parsed.cardLast4)
        assertEquals(286100L, parsed.totalDuePaise)
        assertEquals(2, parsed.lineItems.size)
        assertEquals(TransactionDirection.DEBIT, parsed.lineItems[0].direction)
        assertEquals(TransactionDirection.DEBIT, parsed.lineItems[1].direction)
        assertEquals(286100L, parsed.lineItems.sumOf { it.amountPaise })
    }

    @Test
    fun ignoresRewardPointsAndTreatsCreditSurplusDueAsZeroCashDue() {
        val pointsAndCreditPdf = """
            HDFC BANK CREDIT CARD STATEMENT
            Card No: 4321 XXXX XXXX 4410
            Statement Date: 02/12/2026
            Payment Due Date: 22/12/2026

            Reward Points Summary
            Opening Balance    Earned    Redeemed    Closing Balance
            12,450             1,200     500         13,150

            Total Amount Due: Rs. 500.00 Cr
            Minimum Amount Due: Rs. 0.00

            Domestic Transactions
            18/11/2026 REWARD POINTS REDEEMED 2,500.00
            20/11/2026 CASHPOINTS EARNED BONUS 450.00
            25/11/2026 SWIGGY BANGALORE C 640.00
        """.trimIndent()

        val parsed = statementParser.parse(
            pdfText = pointsAndCreditPdf,
            senderEmail = "Emailstatements.cards@hdfcbank.net"
        )
        // Credit balance (500.00 Cr) means ₹0 cash due, and Reward Points Closing Balance (13,150) is never picked!
        assertEquals(0L, parsed.totalDuePaise)
        assertEquals(0L, parsed.minimumDuePaise)
        // Only the real cash Swiggy purchase is kept; reward points rows are excluded
        assertEquals(1, parsed.lineItems.size)
        assertEquals("SWIGGY BANGALORE", parsed.lineItems[0].merchantRaw)
        assertEquals(64000L, parsed.lineItems[0].amountPaise)
    }

    @Test
    fun scapiaStatementRejects2023TermsExampleDateAndExtractsPage1DueAndAmount() {
        val scapiaPage1AndTerms = """
            Federal Bank - Scapia Co-branded Credit Card Statement
            Card Number: 5241 •••• •••• 4321
            Statement Period: 02 Nov 2026 - 01 Dec 2026
            Payment
            Due Date
            21st December 2026
            Total Amount Due: ₹3,067.00
            Minimum Amount Due: ₹153.35

            Domestic Transactions
            10 Nov 2026 SWIGGY BANGALORE 1,067.00 DR
            18 Nov 2026 UBER INDIA 2,000.00 DR

            Terms & Conditions - Finance Charge Calculation
            Illustrative Example:
            Suppose Statement Date is 21 Jan 2023 and Payment Due Date: 10 Feb 2023.
            Total Amount Due: Rs. 4,000.00
        """.trimIndent()

        val parsed = statementParser.parse(
            pdfText = scapiaPage1AndTerms,
            emailSubject = "Your Scapia Federal Credit Card Statement is ready",
            senderEmail = "statements@federalbank.co.in",
            fallbackEpochMillis = FinanceFormatter.localDateToEpochMillis(LocalDate.of(2026, 12, 1))
        )

        assertEquals(BankIssuer.FEDERAL_SCAPIA, parsed.issuer)
        assertEquals("4321", parsed.cardLast4)
        assertEquals("2026-12", parsed.statementMonth)
        assertEquals(
            FinanceFormatter.localDateToEpochMillis(LocalDate.of(2026, 12, 21)),
            parsed.dueDateMillis
        )
        assertEquals(306700L, parsed.totalDuePaise)
        assertEquals(15335L, parsed.minimumDuePaise)
        assertEquals(ReconciliationStatus.MATCHED, parsed.reconciliationStatus)
        assertEquals(0L, parsed.reconciliationDeltaPaise)
        assertEquals(2, parsed.lineItems.size)
    }

    @Test
    fun dueDateSanityWindowRejects2023ExampleEvenWithoutTermsHeader() {
        val trickyPdf = """
            Federal Bank - Scapia Credit Card Statement
            Statement Date: 01 Dec 2026
            Total Amount Due: ₹3,067.00
            Minimum Amount Due: ₹153.35
            Payment Due Date: 10 Feb 2023
            15 Nov 2026 ZOMATO 3,067.00 DR
        """.trimIndent()

        val parsed = statementParser.parse(
            pdfText = trickyPdf,
            senderEmail = "statements@federalbank.co.in",
            fallbackEpochMillis = FinanceFormatter.localDateToEpochMillis(LocalDate.of(2026, 12, 1))
        )

        // 10 Feb 2023 is nearly 4 years before Dec 2026 -> must be rejected (0L rather than corrupt 2023 date!)
        assertEquals(0L, parsed.dueDateMillis)
        assertEquals(306700L, parsed.totalDuePaise)
    }

    @Test
    fun coordinateAwareVisualRowsPreventMultiColumnBleed() {
        val page1Rows = listOf(
            PdfVisualRow(1, 50f, listOf(PdfTextCell("ICICI BANK CREDIT CARD STATEMENT", 40f, 300f, 50f))),
            PdfVisualRow(
                1, 100f,
                listOf(
                    PdfTextCell("Total Amount Due", 40f, 140f, 100f),
                    PdfTextCell("Payment", 180f, 240f, 100f),
                    PdfTextCell("Credit Limit", 340f, 430f, 100f)
                )
            ),
            PdfVisualRow(
                1, 114f,
                listOf(
                    PdfTextCell("Due Date", 180f, 245f, 114f)
                )
            ),
            PdfVisualRow(
                1, 134f,
                listOf(
                    PdfTextCell("₹14,520.00", 40f, 130f, 134f),
                    PdfTextCell("24 Dec 2026", 180f, 260f, 134f),
                    PdfTextCell("₹2,50,000.00", 340f, 440f, 134f)
                )
            )
        )

        val parsed = statementParser.parse(
            pdfText = """
                ICICI BANK CREDIT CARD STATEMENT
                Card Number: 4315 XXXX XXXX 2211
                Statement Date: 04/12/2026
                Total Amount Due   Payment Due Date   Credit Limit
                ₹2,50,000.00
                Minimum Amount Due: ₹730.00
            """.trimIndent(),
            senderEmail = "credit_cards@icicibank.com",
            page1Rows = page1Rows
        )

        assertEquals(1452000L, parsed.totalDuePaise)
        assertEquals(25000000L, parsed.creditLimitPaise)
        assertEquals(
            FinanceFormatter.localDateToEpochMillis(LocalDate.of(2026, 12, 24)),
            parsed.dueDateMillis
        )
    }

    @Test
    fun parsesSbiAmexOneCardAndMultilineForexTransactions() {
        val sbiPdf = """
            SBI CARD - SIMPLYCLICK SBI CARD STATEMENT
            Card Number: 4386 XXXX XXXX 6612
            Statement Date: 03 Dec 2026
            Payment Due Date: 23 Dec 2026
            Total Amount Due (Rs.): 4,220.50
            Minimum Amount Due (Rs.): 215.00
            Opening Balance: 5,000.00
            Payments/Credits: 5,000.00
            Purchases/Debits: 4,220.50

            Domestic & International Transactions
            14 Nov 2026 PAYMENT RECEIVED NETBANKING 5,000.00 C
            20 Nov 2026 AMAZON SELLER SERVICES
            BANGALORE ORDER 99812 2,500.00 D
            28 Nov 2026 OPENAI CHATGPT SAN FRANCISCO USD 20.00 1,720.50 D
        """.trimIndent()

        val sbi = statementParser.parse(
            pdfText = sbiPdf,
            senderEmail = "statements@sbicard.com"
        )
        assertEquals(BankIssuer.SBI, sbi.issuer)
        assertEquals("6612", sbi.cardLast4)
        assertTrue(sbi.cardName.contains("SBI SimplyCLICK"))
        assertEquals(422050L, sbi.totalDuePaise)
        assertEquals(ReconciliationStatus.MATCHED, sbi.reconciliationStatus)
        assertEquals(3, sbi.lineItems.size)
        // SBI "C" suffix -> CREDIT + BILL_PAYMENT
        assertEquals(TransactionDirection.CREDIT, sbi.lineItems[0].direction)
        assertEquals(ExpenseType.BILL_PAYMENT, sbi.lineItems[0].expenseType)
        // Multi-line stitched transaction
        assertEquals(TransactionDirection.DEBIT, sbi.lineItems[1].direction)
        assertEquals(250000L, sbi.lineItems[1].amountPaise)
        assertTrue(sbi.lineItems[1].merchantRaw.contains("AMAZON SELLER SERVICES"))
        // Forex transaction picks rightmost INR amount & preserves forex note
        assertEquals(172050L, sbi.lineItems[2].amountPaise)
        assertEquals("Forex: USD 20.00", sbi.lineItems[2].notes)

        // Amex negative credit check
        val amexPdf = """
            AMERICAN EXPRESS MEMBERSHIP REWARDS CREDIT CARD
            Card ending 31004
            Statement Date: Dec 02, 2026
            Payment Due Date: Dec 22, 2026
            Closing Balance: Rs. 3,200.00
            Minimum Payment Due: Rs. 200.00
            Nov 15, 2026 PAYMENT RECEIVED - THANK YOU -5,000.00
            Nov 20, 2026 TAJ HOTELS MUMBAI 3,200.00
        """.trimIndent()

        val amex = statementParser.parse(amexPdf, senderEmail = "alerts@americanexpress.com")
        assertEquals(BankIssuer.AMEX, amex.issuer)
        assertEquals(320000L, amex.totalDuePaise)
        assertEquals(2, amex.lineItems.size)
        assertEquals(TransactionDirection.CREDIT, amex.lineItems[0].direction)
        assertEquals(TransactionDirection.DEBIT, amex.lineItems[1].direction)
    }

    @Test
    fun diagnosticsSnippetRedactsPersonalDetails() {
        val profile = UserPasswordProfile(
            fullName = "AARAV SHARMA",
            dobDdMmYyyy = "14081992",
            panNumber = "ABCDE1234F",
            mobileLast4 = "9876"
        )
        val pdfText = """
            HDFC BANK CREDIT CARD STATEMENT
            Name: AARAV SHARMA
            Card No: 4321 XXXX XXXX 4410
            Statement Date: 02/12/2026
            Payment Due Date: 22/12/2026
            Total Amount Due: ₹10,000.00
            Minimum Amount Due: ₹500.00
        """.trimIndent()

        val parsed = statementParser.parse(
            pdfText = pdfText,
            senderEmail = "Emailstatements.cards@hdfcbank.net",
            profileForRedaction = profile
        )
        assertFalse(parsed.diagnosticsSnippet.contains("AARAV", ignoreCase = true))
        assertFalse(parsed.diagnosticsSnippet.contains("SHARMA", ignoreCase = true))
        assertFalse(parsed.diagnosticsSnippet.contains("4410"))
        assertTrue(parsed.diagnosticsSnippet.contains("Parser: HDFC"))
    }

    @Test
    fun parsesExactScapiaAccountSummaryWithSignedRupeesAndZeroDelta() {
        val page1Rows = listOf(
            PdfVisualRow(
                1, 80f,
                listOf(
                    PdfTextCell("Total Due", 40f, 110f, 80f),
                    PdfTextCell("Minimum Due", 150f, 235f, 80f),
                    PdfTextCell("Account summary", 340f, 455f, 80f)
                )
            ),
            PdfVisualRow(
                1, 102f,
                listOf(
                    PdfTextCell("₹3,067.00", 40f, 125f, 102f),
                    PdfTextCell("₹153.35", 150f, 225f, 102f),
                    PdfTextCell("Previous balance", 310f, 405f, 102f),
                    PdfTextCell("₹7,435.00", 510f, 565f, 102f)
                )
            ),
            PdfVisualRow(
                1, 124f,
                listOf(
                    PdfTextCell("Payments and refunds", 310f, 430f, 124f),
                    PdfTextCell("-₹7,435.00", 506f, 565f, 124f)
                )
            ),
            PdfVisualRow(
                1, 146f,
                listOf(
                    PdfTextCell("Statement Date", 40f, 130f, 146f),
                    PdfTextCell("Due Date", 150f, 215f, 146f),
                    PdfTextCell("Transactions", 310f, 385f, 146f),
                    PdfTextCell("+₹3,067.00", 502f, 565f, 146f)
                )
            ),
            PdfVisualRow(
                1, 168f,
                listOf(
                    PdfTextCell("01 Dec 2026", 40f, 120f, 168f),
                    PdfTextCell("19 Dec 2026", 150f, 230f, 168f),
                    PdfTextCell("Cash withdrawal", 310f, 400f, 168f),
                    PdfTextCell("+₹0.00", 520f, 565f, 168f)
                )
            ),
            PdfVisualRow(
                1, 190f,
                listOf(
                    PdfTextCell("Fees and interest", 310f, 405f, 190f),
                    PdfTextCell("+₹0.00", 520f, 565f, 190f)
                )
            ),
            PdfVisualRow(
                1, 218f,
                listOf(
                    PdfTextCell("Available Limit", 48f, 125f, 218f),
                    PdfTextCell("Total Limit", 148f, 205f, 218f),
                    PdfTextCell("Cash withdrawal limit", 225f, 325f, 218f),
                    PdfTextCell("New balance", 310f, 385f, 218f),
                    PdfTextCell("₹3,067.00", 510f, 565f, 218f)
                )
            ),
            PdfVisualRow(
                1, 236f,
                listOf(
                    PdfTextCell("₹4,27,686.00", 48f, 125f, 236f),
                    PdfTextCell("₹4,32,000.00", 148f, 220f, 236f),
                    PdfTextCell("₹43,200.00", 225f, 295f, 236f)
                )
            )
        )

        val scapiaRaw = """
            Federal Bank - Scapia Credit Card Statement
            Card Number: 5241 XXXX XXXX 9044
            Total Due
            ₹3,067.00
            Minimum Due
            ₹153.35
            Statement Date
            01 Dec 2026
            Due Date
            19 Dec 2026
            Available Limit
            ₹4,27,686.00
            Total Limit
            ₹4,32,000.00
            Account summary
            Previous balance ₹7,435.00
            Payments and refunds -₹7,435.00
            Transactions +₹3,067.00
            Cash withdrawal +₹0.00
            Fees and interest +₹0.00
            New balance ₹3,067.00
        """.trimIndent()

        val parsed = statementParser.parse(
            pdfText = scapiaRaw,
            page1RawOrderText = scapiaRaw,
            page1SortedText = scapiaRaw,
            page1Rows = page1Rows,
            senderEmail = "statements@federalbank.co.in",
            fallbackEpochMillis = FinanceFormatter.localDateToEpochMillis(LocalDate.of(2026, 12, 1))
        )

        assertEquals("9044", parsed.cardLast4)
        assertEquals(306700L, parsed.totalDuePaise)
        assertEquals(15335L, parsed.minimumDuePaise)
        assertEquals(743500L, parsed.openingBalancePaise)
        assertEquals(743500L, parsed.paymentsCreditsPaise)
        assertEquals(306700L, parsed.purchasesDebitsPaise)
        assertEquals(0L, parsed.feesChargesPaise)
        assertEquals(43200000L, parsed.creditLimitPaise)
        assertEquals(42768600L, parsed.availableLimitPaise)
        assertEquals(0L, parsed.reconciliationDeltaPaise)
        assertEquals(ReconciliationStatus.MATCHED, parsed.reconciliationStatus)
        assertEquals(
            FinanceFormatter.localDateToEpochMillis(LocalDate.of(2026, 12, 19)),
            parsed.dueDateMillis
        )
    }

    @Test
    fun parsesHdfcNewEquationSummaryForSwiggyAndDinersBlackMetal() {
        val swiggyHdfcPdf = """
            Swiggy Ornge HDFC Bank Credit Card Statement
            SAMPLE NAME Credit Card No. 5241 XXXX XXXX 2288
            H.NO - 123, SAMPLE COLONY
            Statement Date 02 Dec, 2026
            Billing Period 03 Nov, 2026 - 02 Dec, 2026
            Payment Due Date 22 Dec, 2026
            PAYMENTS/CREDITS PURCHASES/DEBIT
            PREVIOUS STATEMENT DUES FINANCE CHARGES TOTAL AMOUNT DUE
            RECEIVED (Current Billing Cycle)
            _
            C214.08 C242.98 + C2,890.00 + C0.00 = C2,861.00
            Minimum Amount Due: C200.00
        """.trimIndent()

        val swiggy = statementParser.parse(
            pdfText = swiggyHdfcPdf,
            senderEmail = "Emailstatements.cards@hdfcbank.net"
        )
        assertEquals(BankIssuer.HDFC, swiggy.issuer)
        assertEquals("2288", swiggy.cardLast4)
        assertEquals("Swiggy HDFC ••2288", swiggy.cardName)
        assertEquals(21408L, swiggy.openingBalancePaise)
        assertEquals(24298L, swiggy.paymentsCreditsPaise)
        assertEquals(289000L, swiggy.purchasesDebitsPaise)
        assertEquals(0L, swiggy.feesChargesPaise)
        assertEquals(286100L, swiggy.totalDuePaise)
        assertEquals(20000L, swiggy.minimumDuePaise)
        assertEquals(ReconciliationStatus.MATCHED, swiggy.reconciliationStatus)
        assertFalse(swiggy.diagnosticsSnippet.contains("SAMPLE NAME"))
        assertFalse(swiggy.diagnosticsSnippet.contains("SAMPLE COLONY"))

        val dinersMetalPdf = """
            Diners Black Metal Credit Card Statement
            SAMPLE NAME Credit Card No. 0036 XXXX XXXX 4410
            Statement Date 02 Dec, 2026
            Billing Period 03 Nov, 2026 - 02 Dec, 2026
            Payment Due Date 22 Dec, 2026
            PAYMENTS/CREDITS PURCHASES/DEBIT
            PREVIOUS STATEMENT DUES FINANCE CHARGES TOTAL AMOUNT DUE
            RECEIVED (Current Billing Cycle)
            _
            C81,477.90 C81,478.00 + C22,988.62 + C0.00 = C22,989.00
            Minimum Amount Due: C1,150.00
        """.trimIndent()

        val diners = statementParser.parse(
            pdfText = dinersMetalPdf,
            senderEmail = "Emailstatements.cards@hdfcbank.net"
        )
        assertEquals(BankIssuer.HDFC, diners.issuer)
        assertEquals("4410", diners.cardLast4)
        assertEquals("HDFC Diners Black Metal ••4410", diners.cardName)
        assertEquals(8147790L, diners.openingBalancePaise)
        assertEquals(8147800L, diners.paymentsCreditsPaise)
        assertEquals(2298862L, diners.purchasesDebitsPaise)
        assertEquals(2298900L, diners.totalDuePaise)
        assertEquals(115000L, diners.minimumDuePaise)
        assertEquals(ReconciliationStatus.MATCHED, diners.reconciliationStatus)
    }

    @Test
    fun universalSummaryEquationsAndFutureCardsReconcileAcrossAllBanks() {
        // 1. Axis / SBI parenthesized-operator 5-term equation
        val axisEquationPdf = """
            AXIS BANK CREDIT CARD STATEMENT
            Card Number: 4514 XXXX XXXX 9988
            Statement Date: 05/12/2026
            Payment Due Date: 25/12/2026
            Opening Balance  Payments  Purchases  Charges  Total Payment Due
            10,000.00 (-) 10,000.00 (+) 6,250.00 (+) 0.00 (=) 6,250.00
            Minimum Payment Due: 315.00
        """.trimIndent()
        val axisParsed = statementParser.parse(axisEquationPdf, senderEmail = "cc.statements@axisbank.com")
        assertEquals(1000000L, axisParsed.openingBalancePaise)
        assertEquals(1000000L, axisParsed.paymentsCreditsPaise)
        assertEquals(625000L, axisParsed.purchasesDebitsPaise)
        assertEquals(625000L, axisParsed.totalDuePaise)
        assertEquals(ReconciliationStatus.MATCHED, axisParsed.reconciliationStatus)

        // 2. 6-term equation including Cash Advance
        val sixTermPdf = """
            SBI CARD STATEMENT
            Card Number: 4386 XXXX XXXX 6612
            Statement Date: 04 Dec 2026
            Payment Due Date: 24 Dec 2026
            15,000.00 - 15,000.00 + 4,000.00 + 1,000.00 + 250.00 = 5,250.00
            Minimum Amount Due: 300.00
        """.trimIndent()
        val sixParsed = statementParser.parse(sixTermPdf, senderEmail = "statements@sbicard.com")
        assertEquals(1500000L, sixParsed.openingBalancePaise)
        assertEquals(1500000L, sixParsed.paymentsCreditsPaise)
        assertEquals(500000L, sixParsed.purchasesDebitsPaise)
        assertEquals(25000L, sixParsed.feesChargesPaise)
        assertEquals(525000L, sixParsed.totalDuePaise)
        assertEquals(ReconciliationStatus.MATCHED, sixParsed.reconciliationStatus)

        // 3. Reordered ICICI/IndusInd table with bare "0" column
        val iciciReorderedPdf = """
            ICICI BANK CREDIT CARD STATEMENT
            Card Number: 4315 XXXX XXXX 2211
            Statement Date: 05/12/2026
            Payment Due Date: 25/12/2026
            Previous Balance  Purchases & Other Charges  Cash Advances  Payments & Other Credits  Total Amount Due
            12,000.00         8,500.00                   0              12,000.00                 8,500.00
            Minimum Amount Due: 425.00
        """.trimIndent()
        val iciciParsed = statementParser.parse(iciciReorderedPdf, senderEmail = "credit_cards@icicibank.com")
        assertEquals(1200000L, iciciParsed.openingBalancePaise)
        assertEquals(850000L, iciciParsed.purchasesDebitsPaise)
        assertEquals(1200000L, iciciParsed.paymentsCreditsPaise)
        assertEquals(850000L, iciciParsed.totalDuePaise)
        assertEquals(ReconciliationStatus.MATCHED, iciciParsed.reconciliationStatus)

        // 4. Brand-new future credit card product auto-naming + self-healing line-item reconciliation
        val futureBankPdf = """
            SuperNova Metal Credit Card Statement
            Card Number: 5511 XXXX XXXX 9123
            Statement Date: 06 Dec 2026
            Payment Due Date: 26 Dec 2026
            Total Amount Due: ₹4,950.00
            Minimum Amount Due: ₹250.00
            Opening Balance: ₹10,000.00
            Unusual Custom Credits Label: ₹10,000.00

            Domestic Transactions
            12 Nov 2026 NEFT PAYMENT RECEIVED 10,000.00 Cr
            18 Nov 2026 APPLE INDIA STORE 4,950.00 Dr
        """.trimIndent()
        val futureParsed = statementParser.parse(futureBankPdf, senderEmail = "statements@newbank.in")
        assertEquals("SuperNova Metal ••9123", futureParsed.cardName)
        assertEquals(495000L, futureParsed.totalDuePaise)
        assertEquals(ReconciliationStatus.MATCHED, futureParsed.reconciliationStatus)
    }
}
