package com.example.finpa

import com.example.finpa.data.local.CategoryEntity
import com.example.finpa.data.local.CreditCardEntity
import com.example.finpa.data.local.CreditCardStatementEntity
import com.example.finpa.data.local.MerchantRuleEntity
import com.example.finpa.data.local.SyncSettings
import com.example.finpa.data.local.TransactionEntity
import com.example.finpa.data.security.UserPasswordProfile
import com.example.finpa.data.sync.CloudDecodeResult
import com.example.finpa.data.sync.CloudSnapshotCodec
import com.example.finpa.data.sync.CloudSnapshotSanitizer
import com.example.finpa.domain.CloudSyncManager
import com.example.finpa.domain.model.BankIssuer
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.PaymentMode
import com.example.finpa.domain.model.ReconciliationStatus
import com.example.finpa.domain.model.StatementStatus
import com.example.finpa.domain.model.TransactionDirection
import com.example.finpa.domain.model.TransactionSource
import com.example.finpa.domain.model.TransactionTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudSyncSnapshotTest {

    private val sampleProfile = UserPasswordProfile(
        fullName = "AARAV SHARMA",
        dobDdMmYyyy = "14081992",
        mobileLast4 = "9876",
        panNumber = "ABCDE1234F"
    )

    @Test
    fun snapshotStrictlyExcludesAllSensitivePiiAndPreservesAnalytics() {
        val categories = listOf(
            CategoryEntity(1L, "Food & Dining", "restaurant", 0xFFE57373, true),
            CategoryEntity(7L, "Subscriptions", "subscriptions", 0xFF7986CB, true)
        )
        val rules = listOf(
            MerchantRuleEntity(1L, "swiggy instamart", 1L, true),
            MerchantRuleEntity(2L, "aarav@okaxis 9876", 1L, true)
        )
        val cards = listOf(
            CreditCardEntity(
                id = 10L,
                bankName = "HDFC Bank",
                issuer = BankIssuer.HDFC,
                cardName = "HDFC Diners Black Metal ••4410",
                last4Digits = "4410",
                senderEmail = "Emailstatements.cards@hdfcbank.net",
                isUserRegistered = true,
                syncId = "card-sync-hdfc-1"
            )
        )
        val rawGmailId = "193a8f7bc001deadbeef"
        val statements = listOf(
            CreditCardStatementEntity(
                id = 100L,
                cardId = 10L,
                gmailMessageId = rawGmailId,
                gmailMessageIdHash = "",
                statementMonth = "2026-12",
                statementDateMillis = 1796169600000L,
                dueDateMillis = 1797897600000L,
                totalDuePaise = 2298900L,
                minimumDuePaise = 115000L,
                openingBalancePaise = 8147790L,
                paymentsCreditsPaise = 8147800L,
                purchasesDebitsPaise = 2298862L,
                feesChargesPaise = 0L,
                creditLimitPaise = 50000000L,
                availableLimitPaise = 47701100L,
                billingPeriodStartMillis = 1793664000000L,
                billingPeriodEndMillis = 1796169600000L,
                pdfContentHash = "e3b0c44298fc1c149afbf4c8996fb924",
                reconciliationDeltaPaise = 0L,
                reconciliationStatus = ReconciliationStatus.MATCHED,
                parserStrategy = "HDFC",
                diagnosticsSnippet = "Name: AARAV SHARMA Card 4410 DOB 14081992",
                status = StatementStatus.PARSED,
                isPaid = true,
                paidDateMillis = 1797000000000L,
                passwordHintSnippet = "First 4 letters of name + DDMM",
                emailSubject = "Your Secret HDFC Statement",
                senderEmail = "Emailstatements.cards@hdfcbank.net",
                cachedPdfPath = "/data/user/0/com.example.finpa/files/statements/gmail_123.pdf",
                updatedAt = 1797100000000L
            ),
            // Locked statement MUST NOT be uploaded to cloud
            CreditCardStatementEntity(
                id = 101L,
                cardId = 10L,
                gmailMessageId = "locked_msg_secret_999",
                statementMonth = "2026-11",
                status = StatementStatus.NEEDS_PASSWORD,
                passwordHintSnippet = "Secret password hint",
                emailSubject = "Locked Statement Subject",
                cachedPdfPath = "/data/user/0/com.example.finpa/files/statements/locked.pdf"
            )
        )
        val transactions = listOf(
            TransactionEntity(
                id = 1L,
                track = TransactionTrack.CREDIT_CARD,
                source = TransactionSource.CC_PDF,
                statementId = 100L,
                cardId = 10L,
                bankName = "HDFC Bank",
                accountLast4 = "4410",
                paymentMode = PaymentMode.CREDIT_CARD,
                expenseType = ExpenseType.PURCHASE,
                direction = TransactionDirection.DEBIT,
                amountPaise = 172050L,
                merchantRaw = "OPENAI CHATGPT SAN FRANCISCO AARAV",
                merchantNormalized = "OpenAI ChatGPT",
                categoryId = 7L,
                transactionDateMillis = 1795824000000L,
                statementMonth = "2026-12",
                referenceNumber = "UTR634512345678",
                dedupHash = "dedup-tx-1",
                notes = "Forex: USD 20.00",
                rawSnippet = "Rs 1720.50 spent on HDFC Card XX4410 at OpenAI"
            ),
            TransactionEntity(
                id = 2L,
                track = TransactionTrack.BANK_UPI,
                source = TransactionSource.SMS,
                statementId = null,
                cardId = null,
                bankName = "HDFC Bank",
                accountLast4 = "6182",
                paymentMode = PaymentMode.UPI,
                expenseType = ExpenseType.PURCHASE,
                direction = TransactionDirection.DEBIT,
                amountPaise = 54000L,
                merchantRaw = "UPI-AARAV-SWIGGY@OKAXIS UTR634599887766",
                merchantNormalized = "AARAV SWIGGY@OKAXIS UTR634599887766",
                categoryId = 1L,
                transactionDateMillis = 1796000000000L,
                statementMonth = "2026-12",
                referenceNumber = "634599887766",
                dedupHash = "dedup-tx-2",
                notes = "Private personal comment with PAN ABCDE1234F",
                rawSnippet = "Rs 540 debited from A/c XX6182 via UPI Ref 634599887766"
            )
        )
        val settings = SyncSettings(
            connectedGmailEmail = "aarav.sharma@gmail.com",
            lastGmailSyncMillis = 1797100000000L,
            lastSmsSyncMillis = 1797100050000L,
            syncStartDateIso = "2026-12-01"
        )

        val snapshot = CloudSyncManager.buildSanitizedSnapshot(
            settings = settings,
            profile = sampleProfile,
            categories = categories,
            rules = rules,
            cards = cards,
            statements = statements,
            transactions = transactions
        )

        val json = CloudSnapshotCodec.serializeToJson(snapshot)

        // 1. Assert ZERO sensitive PII tokens exist anywhere in the cloud payload
        val forbiddenTokens = listOf(
            "AARAV",
            "SHARMA",
            "aarav.sharma@gmail.com",
            "14081992",
            "ABCDE1234F",
            "9876",
            "4410",
            "6182",
            "OKAXIS",
            "okaxis",
            "UTR6345",
            "634512345678",
            "634599887766",
            rawGmailId,
            "locked_msg_secret_999",
            "Emailstatements.cards",
            "Your Secret HDFC Statement",
            "Locked Statement Subject",
            "First 4 letters",
            "Secret password hint",
            "/data/user/0",
            "Private personal comment",
            "debited from A/c",
            "spent on HDFC Card"
        )
        for (token in forbiddenTokens) {
            assertFalse("Cloud snapshot MUST NOT contain sensitive token '$token'", json.contains(token, ignoreCase = true))
        }

        // 2. Assert clean financial analytics & reset-skip hashes ARE preserved
        assertEquals(1, snapshot.cards.size)
        assertEquals("HDFC Diners Black Metal", snapshot.cards.first().cardDisplayName)
        assertEquals(1, snapshot.statements.size)
        assertEquals(2298900L, snapshot.statements.first().totalDuePaise)
        assertTrue(snapshot.statements.first().isPaid)
        assertEquals(CloudSnapshotSanitizer.sha256Hex(rawGmailId), snapshot.statements.first().gmailMessageIdHash)
        assertEquals(2, snapshot.transactions.size)
        assertEquals("OpenAI ChatGPT", snapshot.transactions[0].merchantDisplay)
        assertEquals("Forex: USD 20.00", snapshot.transactions[0].notes)
        assertEquals("SWIGGY", snapshot.transactions[1].merchantDisplay)
        assertEquals("", snapshot.transactions[1].notes)
        assertEquals(listOf("swiggy instamart"), snapshot.merchantRules.map { it.merchantPattern })
    }

    @Test
    fun gzipCodecRoundTripsUnencryptedSnapshot() {
        val snapshot = CloudSyncManager.buildSanitizedSnapshot(
            settings = SyncSettings(syncStartDateIso = "2026-12-01"),
            profile = sampleProfile,
            categories = listOf(CategoryEntity(1L, "Food & Dining", "restaurant", 0xFFE57373, true)),
            rules = emptyList(),
            cards = listOf(CreditCardEntity(1L, "Federal Bank (Scapia)", BankIssuer.FEDERAL_SCAPIA, "Scapia Federal ••9044", "9044", syncId = "scapia-1")),
            statements = emptyList(),
            transactions = emptyList()
        )

        val encoded = CloudSnapshotCodec.encode(snapshot, passphrase = null)
        assertTrue(String(encoded.copyOfRange(0, 12), Charsets.US_ASCII) == "FINPA_GZ_V1\n")

        val decoded = CloudSnapshotCodec.decode(encoded, passphrase = null)
        assertTrue(decoded is CloudDecodeResult.Success)
        val success = decoded as CloudDecodeResult.Success
        assertFalse(success.wasEncrypted)
        assertEquals("Scapia Federal", success.snapshot.cards.first().cardDisplayName)
        assertEquals("2026-12-01", success.snapshot.syncStartDateIso)
    }

    @Test
    fun aesGcmCodecEncryptsAndEnforcesPassphrase() {
        val snapshot = CloudSyncManager.buildSanitizedSnapshot(
            settings = SyncSettings(syncStartDateIso = "2026-12-01"),
            profile = sampleProfile,
            categories = listOf(CategoryEntity(1L, "Travel & Transit", "flight", 0xFF4FC3F7, true)),
            rules = emptyList(),
            cards = listOf(CreditCardEntity(1L, "ICICI Bank", BankIssuer.ICICI, "Amazon Pay ICICI ••2211", "2211", syncId = "icici-1")),
            statements = emptyList(),
            transactions = listOf(
                TransactionEntity(
                    id = 5L,
                    track = TransactionTrack.CREDIT_CARD,
                    source = TransactionSource.CC_PDF,
                    cardId = 1L,
                    bankName = "ICICI Bank",
                    paymentMode = PaymentMode.CREDIT_CARD,
                    expenseType = ExpenseType.PURCHASE,
                    direction = TransactionDirection.DEBIT,
                    amountPaise = 499900L,
                    merchantRaw = "INDIGO AIRLINES",
                    merchantNormalized = "IndiGo Airlines",
                    categoryId = 1L,
                    transactionDateMillis = 1796500000000L,
                    statementMonth = "2026-12",
                    dedupHash = "tx-enc-1"
                )
            )
        )

        val encrypted = CloudSnapshotCodec.encode(snapshot, passphrase = "MyStrongPassphrase!2026")
        assertTrue(String(encrypted.copyOfRange(0, 12), Charsets.US_ASCII) == "FINPA_ENC_V1")

        // Ciphertext must not contain plaintext strings
        val rawAsString = String(encrypted, Charsets.ISO_8859_1)
        assertFalse(rawAsString.contains("IndiGo"))
        assertFalse(rawAsString.contains("Amazon Pay"))

        // Missing passphrase -> PassphraseRequired
        assertEquals(CloudDecodeResult.PassphraseRequired, CloudSnapshotCodec.decode(encrypted, passphrase = null))

        // Wrong passphrase -> WrongPassphrase
        assertEquals(CloudDecodeResult.WrongPassphrase, CloudSnapshotCodec.decode(encrypted, passphrase = "WrongPassword"))

        // Correct passphrase -> Success(wasEncrypted = true)
        val decoded = CloudSnapshotCodec.decode(encrypted, passphrase = "MyStrongPassphrase!2026")
        assertTrue(decoded is CloudDecodeResult.Success)
        val success = decoded as CloudDecodeResult.Success
        assertTrue(success.wasEncrypted)
        assertEquals("Amazon Pay ICICI", success.snapshot.cards.first().cardDisplayName)
        assertEquals("IndiGo Airlines", success.snapshot.transactions.first().merchantDisplay)
        assertEquals(499900L, success.snapshot.transactions.first().amountPaise)
    }

    @Test
    fun sanitizerStripsCardDigitsVpasAndFreeformNotes() {
        assertEquals(
            "HDFC Regalia Gold",
            CloudSnapshotSanitizer.sanitizeCardDisplayName("HDFC Regalia Gold ••4410", "HDFC Bank")
        )
        assertEquals(
            "Axis Magnus",
            CloudSnapshotSanitizer.sanitizeCardDisplayName("Axis Magnus ending with 4321", "Axis Bank")
        )
        assertEquals(
            "Swiggy",
            CloudSnapshotSanitizer.sanitizeMerchantForCloud("Swiggy@okhdfcbank UTR99887766", sampleProfile)
        )
        assertEquals("Forex: EUR 45.50", CloudSnapshotSanitizer.sanitizeNotesForCloud("Forex: EUR 45.50"))
        assertEquals("", CloudSnapshotSanitizer.sanitizeNotesForCloud("Paid for friend Rahul phone 9988776655"))
    }
}
