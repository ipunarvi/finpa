package com.example.finpa.domain

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.finpa.data.ai.GeminiNanoStatementHelper
import com.example.finpa.data.ai.OnDeviceAiStatus
import com.example.finpa.data.ai.SanitizedCardOption
import com.example.finpa.data.gmail.GmailRestClient
import com.example.finpa.data.local.CardSpendProjection
import com.example.finpa.data.local.CategoryEntity
import com.example.finpa.data.local.CategorySpendProjection
import com.example.finpa.data.local.CreditCardEntity
import com.example.finpa.data.local.CreditCardStatementEntity
import com.example.finpa.data.local.ExpenseTypeSpendProjection
import com.example.finpa.data.local.FinpaDatabase
import com.example.finpa.data.local.MerchantRuleEntity
import com.example.finpa.data.local.ModeSpendProjection
import com.example.finpa.data.local.MonthlyTotalProjection
import com.example.finpa.data.local.StatementWithCard
import com.example.finpa.data.local.SyncSettings
import com.example.finpa.data.local.TransactionEntity
import com.example.finpa.data.local.TransactionWithDetails
import com.example.finpa.data.local.UserPreferences
import com.example.finpa.data.pdf.EmailGateDecision
import com.example.finpa.data.pdf.ParsedStatement
import com.example.finpa.data.pdf.PasswordHintResolver
import com.example.finpa.data.pdf.PdfUnlockManager
import com.example.finpa.data.pdf.PdfUnlockResult
import com.example.finpa.data.pdf.StatementParser
import com.example.finpa.data.security.CardPasswordVault
import com.example.finpa.data.security.UserPasswordProfile
import com.example.finpa.data.sms.SmsReader
import com.example.finpa.data.sms.SmsTransactionParser
import com.example.finpa.data.sync.CloudSnapshotSanitizer
import com.example.finpa.domain.model.BankIssuer
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.FinanceFormatter
import com.example.finpa.domain.model.PaymentMode
import com.example.finpa.domain.model.StatementStatus
import com.example.finpa.domain.model.TransactionDirection
import com.example.finpa.domain.model.TransactionSource
import com.example.finpa.domain.model.TransactionTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID

data class SmsSyncSummary(
    val scannedMessages: Int,
    val newTransactions: Int,
    val reconciledWithStatements: Int = 0
)

data class SmsAiReclassifySummary(
    val evaluated: Int,
    val updated: Int,
    val movedOutOfCards: Int,
    val removedNoise: Int,
    val billsMarkedPaid: Int,
    val aiAvailable: Boolean
)

data class GmailSyncSummary(
    val emailsChecked: Int,
    val statementsParsed: Int,
    val statementsNeedingPassword: Int,
    val skippedNonCreditCard: Int,
    val errors: Int
)

data class AutoUnlockSummary(
    val unlockedCount: Int,
    val discardedNonCreditCardCount: Int
)

sealed interface PdfImportOutcome {
    data class Success(
        val statementId: Long,
        val cardName: String,
        val transactionsCount: Int,
        val totalDuePaise: Long,
        val reconciledSmsCount: Int = 0
    ) : PdfImportOutcome

    data class NeedsPassword(val statementId: Long, val cardName: String, val hint: String) : PdfImportOutcome
    data class IgnoredNonCreditCard(val reason: String) : PdfImportOutcome
    data class Failure(val message: String) : PdfImportOutcome
}

class FinpaRepository(
    private val context: Context,
    private val db: FinpaDatabase,
    private val passwordVault: CardPasswordVault,
    private val userPreferences: UserPreferences,
    private val smsReader: SmsReader,
    private val pdfUnlockManager: PdfUnlockManager,
    private val gmailRestClient: GmailRestClient,
    private val geminiNanoHelper: GeminiNanoStatementHelper,
    private val categorizationEngine: CategorizationEngine = CategorizationEngine(),
    private val smsParser: SmsTransactionParser = SmsTransactionParser(categorizationEngine),
    private val passwordHintResolver: PasswordHintResolver = PasswordHintResolver(),
    private val statementParser: StatementParser = StatementParser(categorizationEngine)
) {
    private val seedMutex = Mutex()
    @Volatile
    private var seeded = false

    private val statementsDir: File
        get() = File(context.filesDir, "statements").apply { mkdirs() }

    suspend fun ensureSeeded() {
        if (seeded) return
        seedMutex.withLock {
            if (seeded) return
            if (db.categoryDao().getAll().isEmpty()) {
                db.categoryDao().insertAll(FinpaDatabase.DEFAULT_CATEGORIES)
            }
            db.transactionDao().deleteOrphanedPdfTransactions()
            seeded = true
        }
    }

    suspend fun pruneDataBeforeStartDate(settings: SyncSettings? = null) = withContext(Dispatchers.IO) {
        val active = settings ?: userPreferences.getSettings()
        val minMillis = active.syncStartEpochMillis()
        val minMonth = active.syncStartYearMonth()
        val oldStatements = db.statementDao().getStatementsBefore(minMonth)
        for (stmt in oldStatements) {
            if (stmt.cachedPdfPath.isNotBlank()) {
                runCatching { File(stmt.cachedPdfPath).delete() }
            }
            db.transactionDao().clearReconciliationForStatement(stmt.id)
            db.transactionDao().deleteByStatementId(stmt.id)
        }
        db.statementDao().deleteStatementsBefore(minMonth)
        db.transactionDao().deleteTransactionsBefore(minMonth, minMillis)
    }

    // --- Observables for UI ---

    fun observeSettings(): Flow<SyncSettings> = userPreferences.settingsFlow
    fun observeUserProfile(): Flow<UserPasswordProfile> = passwordVault.observeUserProfile()
    fun observeSavedVaultKeys(): Flow<Set<String>> = passwordVault.observeSavedVaultKeys()
    fun observeHasCloudSyncPassphrase(): Flow<Boolean> = passwordVault.observeHasCloudSyncPassphrase()
    fun observeAllCards(): Flow<List<CreditCardEntity>> = db.creditCardDao().observeAll()
    fun observeCategories(): Flow<List<CategoryEntity>> = db.categoryDao().observeAll()
    fun observeMerchantRules(): Flow<List<MerchantRuleEntity>> = db.merchantRuleDao().observeAll()

    fun observeStatementDetail(statementId: Long): Flow<StatementWithCard?> =
        db.statementDao().observeByIdWithCard(statementId)

    fun observeStatementTransactions(statementId: Long): Flow<List<TransactionWithDetails>> =
        db.transactionDao().observeByStatementId(statementId)

    fun observeStatementsForMonth(month: String): Flow<List<StatementWithCard>> =
        db.statementDao().observeStatementsForMonth(month)

    fun observeStatementsNeedingPassword(): Flow<List<StatementWithCard>> =
        db.statementDao().observeStatementsNeedingPassword()

    fun observeUnpaidStatements(): Flow<List<StatementWithCard>> =
        db.statementDao().observeUnpaidStatements()

    fun observeTransactions(track: TransactionTrack, month: String): Flow<List<TransactionWithDetails>> =
        db.transactionDao().observeByTrackAndMonth(track, month)

    fun observeAllTransactionsForMonth(month: String): Flow<List<TransactionWithDetails>> =
        db.transactionDao().observeAllForMonth(month)

    fun observeUnbilledCreditCardTransactions(): Flow<List<TransactionWithDetails>> =
        db.transactionDao().observeUnbilledCreditCardTransactions()

    fun observeAllUnbilledCreditCardTotal(): Flow<Long> =
        db.transactionDao().observeAllUnbilledCreditCardTotal()

    fun observeUnbilledCreditCardTotalForMonth(month: String): Flow<Long> =
        db.transactionDao().observeUnbilledCreditCardTotalForMonth(month)

    fun observeCategoryTotals(track: TransactionTrack, month: String): Flow<List<CategorySpendProjection>> =
        db.transactionDao().observeCategoryTotals(track, month)

    fun observeCombinedCategoryTotals(month: String): Flow<List<CategorySpendProjection>> =
        db.transactionDao().observeCombinedCategoryTotals(month)

    fun observeBankModeTotals(month: String): Flow<List<ModeSpendProjection>> =
        db.transactionDao().observeBankModeTotals(month)

    fun observeCreditCardExpenseTypeTotals(month: String): Flow<List<ExpenseTypeSpendProjection>> =
        db.transactionDao().observeCreditCardExpenseTypeTotals(month)

    fun observeCardTotalsForMonth(month: String): Flow<List<CardSpendProjection>> =
        db.transactionDao().observeCardTotalsForMonth(month)

    fun observeCreditCardDueTotalForMonth(month: String): Flow<Long> =
        db.statementDao().observeTotalDueForMonth(month)

    fun observeCreditCardPaidTotalForMonth(month: String): Flow<Long> =
        db.statementDao().observePaidDueForMonth(month)

    fun observeCardDueTotalsForMonth(month: String): Flow<List<CardSpendProjection>> =
        db.statementDao().observeCardDueTotalsForMonth(month)

    fun observeRecentMonthlyCreditCardDueTotals(): Flow<List<MonthlyTotalProjection>> =
        db.statementDao().observeRecentMonthlyDueTotals()

    fun observeRecentMonthlyTotals(track: TransactionTrack): Flow<List<MonthlyTotalProjection>> =
        db.transactionDao().observeRecentMonthlyTotals(track)

    fun observeTrackTotal(
        track: TransactionTrack,
        month: String,
        direction: TransactionDirection = TransactionDirection.DEBIT
    ): Flow<Long> = db.transactionDao().observeTrackTotal(track, month, direction)

    fun hasSmsPermission(): Boolean = smsReader.hasReadSmsPermission()

    // --- On-Device Gemini Nano Status ---

    suspend fun checkOnDeviceAiStatus(): OnDeviceAiStatus = geminiNanoHelper.checkAvailability()
    fun downloadOnDeviceAiModel(): Flow<String> = geminiNanoHelper.downloadModel()

    // --- SMS Sync (UPI / NEFT / IMPS / Bank / Real-time Unbilled CC SMS) ---

    suspend fun syncSmsInbox(fullRescan: Boolean = false): SmsSyncSummary = withContext(Dispatchers.IO) {
        ensureSeeded()
        if (!smsReader.hasReadSmsPermission()) {
            return@withContext SmsSyncSummary(0, 0, 0)
        }

        val settings = userPreferences.getSettings()
        val profile = passwordVault.getUserProfile()
        val startFloorMillis = settings.syncStartEpochMillis()

        // First self-heal any previously misclassified CC bill payment confirmation SMSs
        // (e.g. Scapia/Federal "We've received your payment..." saved as Income) and auto-mark paid bills.
        repairMisclassifiedSmsBillPayments()

        val sinceMillis = if (fullRescan || settings.lastSmsSyncMillis == 0L) {
            startFloorMillis
        } else {
            (settings.lastSmsSyncMillis - 24L * 60 * 60 * 1000).coerceAtLeast(startFloorMillis)
        }

        val rawMessages = smsReader.readInboxSince(sinceMillis)
        val categories = db.categoryDao().getAll()
        val rules = db.merchantRuleDao().getAll()
        val allCards = db.creditCardDao().getAll()
        val registeredCards = allCards.filter { it.isUserRegistered }
        val cardCatalogForAi = allCards.map { card ->
            SanitizedCardOption(
                cardId = card.id,
                issuer = card.issuer,
                safeLabel = CloudSnapshotSanitizer.sanitizeCardDisplayName(card.cardName, card.bankName)
            )
        }
        val onDeviceAiReady = settings.useOnDeviceAiAssist && geminiNanoHelper.isAvailable()
        if (fullRescan && onDeviceAiReady) {
            reclassifyAllSmsWithOnDeviceAi()
        }
        var insertedCount = 0
        var reconciledCount = 0

        for (sms in rawMessages) {
            if (sms.timestampMillis < startFloorMillis) continue
            if (!smsParser.isPotentialBankFinancialSms(sms)) continue

            val detParsed = smsParser.parse(sms)

            // Fast skip for already-imported SMSs with matching reference number so we don't re-run AI unnecessarily
            if (detParsed != null &&
                detParsed.referenceNumber.isNotBlank() &&
                db.transactionDao().countByReference(detParsed.referenceNumber) > 0
            ) {
                if (detParsed.expenseType == ExpenseType.BILL_PAYMENT) {
                    val quickCard = matchRegisteredCard(
                        registeredCards = registeredCards.ifEmpty { allCards },
                        issuer = detParsed.issuer,
                        extractedLast4s = listOf(detParsed.accountLast4),
                        haystack = sms.body
                    )
                    tryAutoMarkCardBillPaid(
                        smsBody = detParsed.rawSnippet,
                        amountPaise = detParsed.amountPaise,
                        paidDateMillis = detParsed.transactionDateMillis,
                        linkedCardId = quickCard?.id
                    )
                }
                continue
            }

            val detMatchedCard = detParsed?.let { dp ->
                if (dp.track == TransactionTrack.CREDIT_CARD || dp.expenseType == ExpenseType.BILL_PAYMENT) {
                    matchRegisteredCard(
                        registeredCards = registeredCards.ifEmpty { allCards },
                        issuer = dp.issuer,
                        extractedLast4s = listOf(dp.accountLast4),
                        haystack = sms.body
                    )
                } else null
            }

            // Classify EVERY new financial SMS using 100% on-device Gemini Nano (template-cached for 0ms repeats)
            var aiMatchedCard: CreditCardEntity? = null
            val parsed = if (onDeviceAiReady) {
                val ai = geminiNanoHelper.analyzeRedactedSmsContext(
                    sender = sms.sender,
                    smsBody = sms.body,
                    cardCatalog = cardCatalogForAi,
                    profile = profile
                )
                if (ai != null) {
                    aiMatchedCard = ai.matchedCardIndex.takeIf { it in 1..allCards.size }?.let { allCards[it - 1] }
                    val bestCardForMerge = detMatchedCard ?: aiMatchedCard
                    smsParser.applyAiContextAnalysis(
                        sms = sms,
                        baseParsed = detParsed,
                        ai = ai,
                        matchedCardBankName = bestCardForMerge?.bankName,
                        matchedCardIssuer = bestCardForMerge?.issuer
                    )
                } else {
                    detParsed
                }
            } else {
                detParsed
            } ?: continue

            if (parsed.transactionDateMillis < startFloorMillis) continue
            val preMatchedCard = detMatchedCard ?: aiMatchedCard

            if (parsed.referenceNumber.isNotBlank() &&
                db.transactionDao().countByReference(parsed.referenceNumber) > 0
            ) {
                if (parsed.expenseType == ExpenseType.BILL_PAYMENT) {
                    tryAutoMarkCardBillPaid(
                        smsBody = parsed.rawSnippet,
                        amountPaise = parsed.amountPaise,
                        paidDateMillis = parsed.transactionDateMillis,
                        linkedCardId = preMatchedCard?.id
                    )
                }
                continue
            }
            val windowMs = 6L * 60 * 60 * 1000
            if (db.transactionDao().countPotentialDuplicate(
                    amountPaise = parsed.amountPaise,
                    direction = parsed.direction,
                    startMillis = parsed.transactionDateMillis - windowMs,
                    endMillis = parsed.transactionDateMillis + windowMs,
                    accountLast4 = parsed.accountLast4
                ) > 0
            ) {
                if (parsed.expenseType == ExpenseType.BILL_PAYMENT) {
                    tryAutoMarkCardBillPaid(
                        smsBody = parsed.rawSnippet,
                        amountPaise = parsed.amountPaise,
                        paidDateMillis = parsed.transactionDateMillis,
                        linkedCardId = preMatchedCard?.id
                    )
                }
                continue
            }

            var linkedCardId: Long? = if (parsed.expenseType == ExpenseType.BILL_PAYMENT) preMatchedCard?.id else null
            var reconciledByStmtId: Long? = null
            if (parsed.track == TransactionTrack.CREDIT_CARD) {
                val matched = preMatchedCard ?: matchRegisteredCard(
                    registeredCards = registeredCards,
                    issuer = parsed.issuer,
                    extractedLast4s = listOf(parsed.accountLast4),
                    haystack = sms.body
                )
                if (matched != null) {
                    linkedCardId = matched.id
                } else if (!settings.onlyRegisteredCards || registeredCards.isEmpty()) {
                    linkedCardId = findOrCreateCard(
                        issuer = parsed.issuer,
                        bankName = parsed.bankName,
                        cardName = defaultCardName(parsed.issuer, parsed.accountLast4),
                        last4 = parsed.accountLast4,
                        senderEmail = ""
                    ).id
                } else {
                    continue
                }

                // Check if an authoritative CC PDF statement already billed this exact spend!
                reconciledByStmtId = db.transactionDao().findMatchingPdfStatementForSms(
                    cardId = linkedCardId,
                    last4 = parsed.accountLast4,
                    bankName = parsed.bankName,
                    direction = parsed.direction,
                    amountPaise = parsed.amountPaise,
                    amountTolerancePaise = StatementReconciliationEngine.DEFAULT_AMOUNT_TOLERANCE_PAISE,
                    startMillis = parsed.transactionDateMillis - StatementReconciliationEngine.DEFAULT_DATE_WINDOW_MS,
                    endMillis = parsed.transactionDateMillis + StatementReconciliationEngine.DEFAULT_DATE_WINDOW_MS
                )
            }

            val categoryId = resolveCategoryWithOptionalAi(
                merchantRaw = parsed.merchantRaw,
                merchantNormalized = parsed.merchantNormalized,
                expenseType = parsed.expenseType,
                direction = parsed.direction,
                categories = categories,
                userRules = rules,
                useOnDeviceAi = settings.useOnDeviceAiAssist,
                profile = profile,
                precomputedAiCategoryName = parsed.aiCategoryName
            )

            val txEntity = TransactionEntity(
                track = parsed.track,
                source = TransactionSource.SMS,
                cardId = linkedCardId,
                reconciledByStatementId = reconciledByStmtId,
                isSuperseded = reconciledByStmtId != null,
                bankName = parsed.bankName,
                accountLast4 = parsed.accountLast4,
                paymentMode = parsed.paymentMode,
                expenseType = parsed.expenseType,
                direction = parsed.direction,
                amountPaise = parsed.amountPaise,
                merchantRaw = parsed.merchantRaw,
                merchantNormalized = parsed.merchantNormalized,
                categoryId = categoryId,
                transactionDateMillis = parsed.transactionDateMillis,
                statementMonth = FinanceFormatter.toYearMonth(parsed.transactionDateMillis),
                referenceNumber = parsed.referenceNumber,
                dedupHash = parsed.dedupHash,
                rawSnippet = parsed.rawSnippet
            )

            val rowId = db.transactionDao().insertIgnore(txEntity)
            if (rowId != -1L) {
                if (reconciledByStmtId != null) {
                    reconciledCount++
                } else {
                    insertedCount++
                }
            }
            if (parsed.expenseType == ExpenseType.BILL_PAYMENT) {
                tryAutoMarkCardBillPaid(
                    smsBody = parsed.rawSnippet,
                    amountPaise = parsed.amountPaise,
                    paidDateMillis = parsed.transactionDateMillis,
                    linkedCardId = linkedCardId
                )
            }
        }

        userPreferences.updateLastSmsSync(System.currentTimeMillis())
        SmsSyncSummary(
            scannedMessages = rawMessages.size,
            newTransactions = insertedCount,
            reconciledWithStatements = reconciledCount
        )
    }

    // --- Gmail Sync (Paginated, All-Issuer, Multi-Attachment, Gatekeeper + On-Device Gemini Nano) ---

    suspend fun syncGmailStatements(accessToken: String, fullRescan: Boolean = false): GmailSyncSummary =
        withContext(Dispatchers.IO) {
            ensureSeeded()
            val emailAddress = runCatching { gmailRestClient.fetchUserEmail(accessToken) }.getOrNull()
            if (!emailAddress.isNullOrBlank()) {
                userPreferences.setConnectedGmailEmail(emailAddress)
            }

            val settings = userPreferences.getSettings()
            val startFloorMillis = settings.syncStartEpochMillis()
            val startFloorSeconds = startFloorMillis / 1000L

            val sinceEpochSeconds = if (fullRescan || settings.lastGmailSyncMillis == 0L) {
                startFloorSeconds
            } else {
                ((settings.lastGmailSyncMillis / 1000L) - 3L * 24 * 60 * 60).coerceAtLeast(startFloorSeconds)
            }

            val messageIds = gmailRestClient.searchStatementMessageIds(
                accessToken = accessToken,
                sinceEpochSeconds = sinceEpochSeconds
            )

            var parsedCount = 0
            var needsPasswordCount = 0
            var skippedCount = 0
            var errorCount = 0

            for (msgId in messageIds) {
                val msgIdHash = CloudSnapshotSanitizer.sha256Hex(msgId)
                val existing = db.statementDao().findByGmailMessageId(msgId)
                    ?: db.statementDao().findByGmailMessageIdHash(msgIdHash)
                if (!fullRescan && existing != null && existing.status == StatementStatus.PARSED) {
                    continue
                }

                try {
                    val email = gmailRestClient.fetchStatementEmail(accessToken, msgId)
                    if (email.internalDateMillis > 0L && email.internalDateMillis < startFloorMillis) {
                        skippedCount++
                        continue
                    }
                    if (email.pdfAttachments.isEmpty()) continue

                    // Pre-download deterministic credit-card email gatekeeper
                    val primaryFileName = email.pdfAttachments.first().filename
                    val gate = statementParser.classifyEmailDeterministically(
                        senderEmail = email.sender,
                        emailSubject = email.subject,
                        emailBody = email.bodyText,
                        pdfFileName = primaryFileName
                    )
                    if (gate == EmailGateDecision.DEFINITELY_NOT_CREDIT_CARD) {
                        skippedCount++
                        existing?.let {
                            db.transactionDao().clearReconciliationForStatement(it.id)
                            db.statementDao().deleteById(it.id)
                        }
                        continue
                    }

                    // For uncertain emails, ask on-device Gemini Nano (on PII-redacted text ONLY!)
                    if (gate == EmailGateDecision.UNCERTAIN && settings.useOnDeviceAiAssist) {
                        val profile = passwordVault.getUserProfile()
                        val aiVerdict = geminiNanoHelper.analyzeRedactedEmail(
                            senderHeader = email.sender,
                            emailSubject = email.subject,
                            emailHintBody = email.bodyText.take(1000),
                            profile = profile
                        )
                        if (aiVerdict != null && !aiVerdict.isGenuineCreditCardBill) {
                            skippedCount++
                            existing?.let {
                                db.transactionDao().clearReconciliationForStatement(it.id)
                                db.statementDao().deleteById(it.id)
                            }
                            continue
                        }
                    }

                    // Try prioritized PDF attachments (handles emails that also attach a brochure or T&C PDF)
                    var emailHandled = false
                    for ((attIdx, pdfAttachment) in email.pdfAttachments.take(3).withIndex()) {
                        val suffix = if (attIdx == 0) "" else "_$attIdx"
                        val pdfFile = File(statementsDir, "gmail_${msgId}$suffix.pdf")
                        if (!pdfFile.exists() || pdfFile.length() == 0L) {
                            val bytes = gmailRestClient.downloadAttachment(accessToken, msgId, pdfAttachment.attachmentId)
                            pdfFile.writeBytes(bytes)
                        }

                        val outcome = processStatementPdf(
                            gmailMessageId = msgId,
                            pdfFile = pdfFile,
                            originalFileName = pdfAttachment.filename,
                            emailSubject = email.subject,
                            senderEmail = email.sender,
                            emailBody = email.bodyText,
                            fallbackDateMillis = email.internalDateMillis,
                            explicitPassword = null,
                            isManualImport = false
                        )

                        when (outcome) {
                            is PdfImportOutcome.Success -> {
                                parsedCount++
                                emailHandled = true
                                break
                            }
                            is PdfImportOutcome.NeedsPassword -> {
                                needsPasswordCount++
                                emailHandled = true
                                break
                            }
                            is PdfImportOutcome.IgnoredNonCreditCard -> {
                                // Continue trying next attachment if this one was a promo/brochure PDF
                                runCatching { pdfFile.delete() }
                            }
                            is PdfImportOutcome.Failure -> {
                                errorCount++
                                emailHandled = true
                                break
                            }
                        }
                    }
                    if (!emailHandled) {
                        skippedCount++
                    }
                } catch (_: Exception) {
                    errorCount++
                }
            }

            userPreferences.updateLastGmailSync(System.currentTimeMillis())
            GmailSyncSummary(
                emailsChecked = messageIds.size,
                statementsParsed = parsedCount,
                statementsNeedingPassword = needsPasswordCount,
                skippedNonCreditCard = skippedCount,
                errors = errorCount
            )
        }

    // --- Manual PDF Import ---

    suspend fun importLocalPdf(uri: Uri, password: String? = null): PdfImportOutcome =
        withContext(Dispatchers.IO) {
            ensureSeeded()
            val displayName = resolveDisplayName(uri) ?: "statement_${System.currentTimeMillis()}.pdf"
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext PdfImportOutcome.Failure("Unable to read selected PDF file")

            val contentHash = FinanceFormatter.sha256Hex(bytes)
            val fileHash = contentHash.take(24)
            val pdfFile = File(statementsDir, "manual_${fileHash}.pdf")
            pdfFile.writeBytes(bytes)

            processStatementPdf(
                gmailMessageId = "manual_$fileHash",
                pdfFile = pdfFile,
                originalFileName = displayName,
                emailSubject = displayName.removeSuffix(".pdf"),
                senderEmail = "manual_import",
                emailBody = "",
                fallbackDateMillis = System.currentTimeMillis(),
                explicitPassword = password,
                isManualImport = true
            )
        }

    /**
     * Re-parses a single statement PDF on demand (used from Statement Detail Drill-Down).
     */
    suspend fun reparseStatement(statementId: Long): PdfImportOutcome = withContext(Dispatchers.IO) {
        ensureSeeded()
        val stmt = db.statementDao().getById(statementId)
            ?: return@withContext PdfImportOutcome.Failure("Statement not found")
        val pdfFile = File(stmt.cachedPdfPath)
        if (!pdfFile.exists() || pdfFile.length() == 0L) {
            return@withContext PdfImportOutcome.Failure("Cached PDF is missing. Re-sync Gmail or re-import the PDF.")
        }
        processStatementPdf(
            gmailMessageId = stmt.gmailMessageId,
            pdfFile = pdfFile,
            originalFileName = pdfFile.name,
            emailSubject = stmt.emailSubject,
            senderEmail = stmt.senderEmail,
            emailBody = stmt.passwordHintSnippet,
            fallbackDateMillis = stmt.statementDateMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
            explicitPassword = null,
            isManualImport = stmt.senderEmail == "manual_import"
        )
    }

    suspend fun retryUnlockAllPendingStatements(): AutoUnlockSummary = withContext(Dispatchers.IO) {
        ensureSeeded()
        val lockedStatements = db.statementDao().getByStatus(StatementStatus.NEEDS_PASSWORD)
        var unlockedCount = 0
        var discardedCount = 0

        for (stmt in lockedStatements) {
            val pdfFile = File(stmt.cachedPdfPath)
            if (!pdfFile.exists()) continue
            val outcome = processStatementPdf(
                gmailMessageId = stmt.gmailMessageId,
                pdfFile = pdfFile,
                originalFileName = pdfFile.name,
                emailSubject = stmt.emailSubject,
                senderEmail = stmt.senderEmail,
                emailBody = stmt.passwordHintSnippet,
                fallbackDateMillis = stmt.statementDateMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                explicitPassword = null,
                isManualImport = stmt.senderEmail == "manual_import"
            )
            when (outcome) {
                is PdfImportOutcome.Success -> unlockedCount++
                is PdfImportOutcome.IgnoredNonCreditCard -> {
                    discardedCount++
                    db.transactionDao().clearReconciliationForStatement(stmt.id)
                    db.statementDao().deleteById(stmt.id)
                    runCatching { pdfFile.delete() }
                }
                else -> Unit
            }
        }
        AutoUnlockSummary(unlockedCount = unlockedCount, discardedNonCreditCardCount = discardedCount)
    }

    /**
     * Automatically re-parses cached PARSED statements whenever the parser version is bumped,
     * fixing date/due/reconciliation issues immediately on app upgrade while preserving Paid status.
     */
    suspend fun upgradeAndReparseCachedStatementsIfNeeded(): Int = withContext(Dispatchers.IO) {
        ensureSeeded()
        val settings = userPreferences.getSettings()
        if (settings.statementParserVersion >= SyncSettings.CURRENT_STATEMENT_PARSER_VERSION) {
            return@withContext 0
        }
        val reparsed = reparseAllCachedStatements()
        userPreferences.updateLastGmailSync(0L)
        userPreferences.setStatementParserVersion(SyncSettings.CURRENT_STATEMENT_PARSER_VERSION)
        reparsed
    }

    suspend fun reparseAllCachedStatements(): Int = withContext(Dispatchers.IO) {
        ensureSeeded()
        db.transactionDao().deleteOrphanedPdfTransactions()
        val parsedStatements = db.statementDao().getByStatus(StatementStatus.PARSED)
        var updatedCount = 0
        for (stmt in parsedStatements) {
            val pdfFile = File(stmt.cachedPdfPath)
            if (!pdfFile.exists() || pdfFile.length() == 0L) continue
            val outcome = processStatementPdf(
                gmailMessageId = stmt.gmailMessageId,
                pdfFile = pdfFile,
                originalFileName = pdfFile.name,
                emailSubject = stmt.emailSubject,
                senderEmail = stmt.senderEmail,
                emailBody = stmt.passwordHintSnippet,
                fallbackDateMillis = stmt.statementDateMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                explicitPassword = null,
                isManualImport = stmt.senderEmail == "manual_import"
            )
            if (outcome is PdfImportOutcome.Success) {
                updatedCount++
            }
        }
        db.transactionDao().deleteOrphanedPdfTransactions()
        updatedCount
    }

    suspend fun updateStatementAmounts(statementId: Long, totalDuePaise: Long, minimumDuePaise: Long) =
        withContext(Dispatchers.IO) {
            db.statementDao().updateAmounts(
                statementId = statementId,
                totalDuePaise = totalDuePaise.coerceAtLeast(0L),
                minimumDuePaise = minimumDuePaise.coerceAtLeast(0L)
            )
        }

    suspend fun unlockStatementWithPassword(statementId: Long, password: String): PdfImportOutcome =
        withContext(Dispatchers.IO) {
            ensureSeeded()
            val stmt = db.statementDao().getById(statementId)
                ?: return@withContext PdfImportOutcome.Failure("Statement not found")

            val pdfFile = File(stmt.cachedPdfPath)
            if (!pdfFile.exists()) {
                return@withContext PdfImportOutcome.Failure("Cached PDF file missing. Please re-sync Gmail.")
            }

            val outcome = processStatementPdf(
                gmailMessageId = stmt.gmailMessageId,
                pdfFile = pdfFile,
                originalFileName = pdfFile.name,
                emailSubject = stmt.emailSubject,
                senderEmail = stmt.senderEmail,
                emailBody = stmt.passwordHintSnippet,
                fallbackDateMillis = stmt.statementDateMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                explicitPassword = password,
                isManualImport = stmt.senderEmail == "manual_import"
            )

            if (outcome is PdfImportOutcome.Success) {
                retryUnlockAllPendingStatements()
            } else if (outcome is PdfImportOutcome.IgnoredNonCreditCard) {
                db.transactionDao().clearReconciliationForStatement(stmt.id)
                db.statementDao().deleteById(stmt.id)
                runCatching { pdfFile.delete() }
            }

            outcome
        }

    private suspend fun processStatementPdf(
        gmailMessageId: String,
        pdfFile: File,
        originalFileName: String = pdfFile.name,
        emailSubject: String,
        senderEmail: String,
        emailBody: String,
        fallbackDateMillis: Long,
        explicitPassword: String?,
        isManualImport: Boolean
    ): PdfImportOutcome {
        val settings = userPreferences.getSettings()
        val registeredCards = db.creditCardDao().getRegisteredCards()
        val allCards = db.creditCardDao().getAll()

        val prelimIssuer = BankIssuer.detect("$senderEmail $emailSubject $originalFileName $emailBody")
        val extractedCardLast4s = passwordHintResolver.extractCardLast4Candidates(
            emailSubject = emailSubject,
            emailBody = emailBody,
            pdfFileName = originalFileName
        )

        val matchedRegisteredPrelim = matchRegisteredCard(
            registeredCards = registeredCards,
            issuer = prelimIssuer,
            extractedLast4s = extractedCardLast4s,
            haystack = "$emailSubject\n$emailBody"
        )

        if (!isManualImport && settings.onlyRegisteredCards && registeredCards.isNotEmpty() && matchedRegisteredPrelim == null) {
            val issuerMatchesAnyRegistered = registeredCards.any { it.issuer == prelimIssuer }
            if (!issuerMatchesAnyRegistered && prelimIssuer != BankIssuer.OTHER) {
                return PdfImportOutcome.IgnoredNonCreditCard("Issuer does not match your registered credit cards")
            }
        }

        val hintSnippet = passwordHintResolver.extractHintSnippet(emailBody)
            .ifBlank { defaultHintForIssuer(matchedRegisteredPrelim?.issuer ?: prelimIssuer) }

        val effectiveIssuer = matchedRegisteredPrelim?.issuer ?: prelimIssuer
        val knownIssuerLast4s = (registeredCards + allCards)
            .filter { (effectiveIssuer == BankIssuer.OTHER || it.issuer == effectiveIssuer) && it.last4Digits.length == 4 }
            .map { it.last4Digits }
        val allCardLast4Candidates = (
            listOfNotNull(matchedRegisteredPrelim?.last4Digits?.takeIf { it.length == 4 }) +
                extractedCardLast4s +
                knownIssuerLast4s
            ).distinct()

        val savedVaultPasswords = buildList {
            matchedRegisteredPrelim?.let { card ->
                passwordVault.getCardPassword(card.vaultKey())?.let { add(it) }
                passwordVault.getCardPassword("card_id_${card.id}")?.let { add(it) }
            }
            for (c4 in allCardLast4Candidates) {
                passwordVault.getCardPassword("${effectiveIssuer.name}_$c4")?.let { add(it) }
            }
            if (effectiveIssuer != BankIssuer.OTHER) {
                passwordVault.getCardPassword(effectiveIssuer.name)?.let { add(it) }
                addAll(passwordVault.getSavedPasswordsForIssuer(effectiveIssuer))
            } else {
                addAll(passwordVault.getSavedPasswordsForIssuer(BankIssuer.OTHER))
            }
        }.distinct()

        val profile = passwordVault.getUserProfile()

        val initialCandidates = buildList {
            if (!explicitPassword.isNullOrBlank()) add(explicitPassword.trim())
            addAll(
                passwordHintResolver.buildCandidatePasswords(
                    savedVaultPasswords = savedVaultPasswords,
                    issuer = effectiveIssuer,
                    cardLast4Candidates = allCardLast4Candidates,
                    profile = profile,
                    emailBody = emailBody,
                    emailSubject = emailSubject
                )
            )
        }.distinct()

        var unlock = pdfUnlockManager.unlockAndExtractText(pdfFile, initialCandidates, hintSnippet)

        var aiDetectedIssuer: BankIssuer? = null
        if (unlock is PdfUnlockResult.NeedsPassword &&
            explicitPassword.isNullOrBlank() &&
            !isManualImport &&
            settings.useOnDeviceAiAssist
        ) {
            val aiAnalysis = geminiNanoHelper.analyzeRedactedEmail(
                senderHeader = senderEmail,
                emailSubject = emailSubject,
                emailHintBody = hintSnippet.ifBlank { emailBody.take(700) },
                profile = profile
            )
            if (aiAnalysis != null) {
                if (!aiAnalysis.isGenuineCreditCardBill) {
                    return PdfImportOutcome.IgnoredNonCreditCard(
                        aiAnalysis.reason.ifBlank { "On-device Gemini Nano classified this as ${aiAnalysis.documentType}" }
                    )
                }
                val parsedIssuer = GeminiNanoStatementHelper.mapIssuer(aiAnalysis.issuer)
                if (parsedIssuer != BankIssuer.OTHER) {
                    aiDetectedIssuer = parsedIssuer
                }
                if (aiAnalysis.passwordFormulaTokens.isNotEmpty()) {
                    val aiCandidates = GeminiNanoStatementHelper.materializePasswordsFromFormula(
                        tokens = aiAnalysis.passwordFormulaTokens,
                        profile = profile,
                        cardLast4Candidates = allCardLast4Candidates
                    ).filter { it !in initialCandidates }

                    if (aiCandidates.isNotEmpty()) {
                        unlock = pdfUnlockManager.unlockAndExtractText(pdfFile, aiCandidates, hintSnippet)
                    }
                }
            }
        }

        return when (val finalUnlock = unlock) {
            is PdfUnlockResult.Unlocked -> {
                if (!isManualImport && !statementParser.isGenuineCreditCardStatementText(finalUnlock.extractedText)) {
                    runCatching { pdfFile.delete() }
                    return PdfImportOutcome.IgnoredNonCreditCard("Unlocked PDF is not a credit card statement")
                }

                val parsed = statementParser.parse(
                    pdfText = finalUnlock.extractedText,
                    emailSubject = emailSubject,
                    senderEmail = senderEmail,
                    fallbackEpochMillis = fallbackDateMillis,
                    knownCardLast4s = allCardLast4Candidates,
                    page1RawOrderText = finalUnlock.page1RawOrderText,
                    page1SortedText = finalUnlock.page1SortedText,
                    page1Rows = finalUnlock.page1Rows,
                    pageCount = finalUnlock.pageCount,
                    emailBody = emailBody,
                    isManualImport = isManualImport,
                    profileForRedaction = profile
                )

                val minStartMillis = settings.syncStartEpochMillis()
                val minStartMonth = settings.syncStartYearMonth()
                val emailReceivedOnOrAfterStart = fallbackDateMillis >= minStartMillis
                val dueOnOrAfterStart = parsed.dueDateMillis >= minStartMillis
                if (!isManualImport &&
                    !emailReceivedOnOrAfterStart &&
                    !dueOnOrAfterStart &&
                    parsed.statementMonth < minStartMonth
                ) {
                    runCatching { pdfFile.delete() }
                    return PdfImportOutcome.IgnoredNonCreditCard(
                        "Statement dated before ${FinanceFormatter.formatIsoDateDisplay(settings.syncStartDateIso)}"
                    )
                }

                // If a bill email arrived on/after start date (e.g. Dec 1st Scapia bill whose PDF
                // statement closing date is Nov 30), bucket it into the email's month so it appears cleanly
                val effectiveStatementMonth = if (!isManualImport && emailReceivedOnOrAfterStart && parsed.statementMonth < minStartMonth) {
                    FinanceFormatter.toYearMonth(fallbackDateMillis)
                } else {
                    parsed.statementMonth
                }

                val finalIssuer = when {
                    parsed.issuer != BankIssuer.OTHER -> parsed.issuer
                    aiDetectedIssuer != null -> aiDetectedIssuer
                    else -> effectiveIssuer
                }

                val matchedRegistered = matchRegisteredCard(
                    registeredCards = registeredCards,
                    issuer = finalIssuer,
                    extractedLast4s = listOfNotNull(parsed.cardLast4.takeIf { it.length == 4 }) + extractedCardLast4s,
                    haystack = "${finalUnlock.extractedText.take(2500)}\n$emailSubject"
                )

                if (!isManualImport && settings.onlyRegisteredCards && registeredCards.isNotEmpty() && matchedRegistered == null) {
                    runCatching { pdfFile.delete() }
                    return PdfImportOutcome.IgnoredNonCreditCard("Statement does not match any of your registered cards")
                }

                val resolvedCard = matchedRegistered ?: findOrCreateCard(
                    issuer = finalIssuer,
                    bankName = parsed.bankName,
                    cardName = parsed.cardName,
                    last4 = parsed.cardLast4.ifBlank { extractedCardLast4s.firstOrNull().orEmpty() },
                    senderEmail = senderEmail
                )

                if (!finalUnlock.usedPassword.isNullOrBlank()) {
                    passwordVault.saveCardPassword(resolvedCard.vaultKey(), finalUnlock.usedPassword)
                    passwordVault.saveCardPassword("card_id_${resolvedCard.id}", finalUnlock.usedPassword)
                    if (resolvedCard.issuer != BankIssuer.OTHER) {
                        passwordVault.saveCardPassword(resolvedCard.issuer.name, finalUnlock.usedPassword)
                    }
                }

                // Deduplicate across Gmail + Manual + Cloud-restored imports by messageId, SHA-256 hash, PDF hash, or (cardId, month)
                val gmailHash = if (!gmailMessageId.startsWith("manual_") && !gmailMessageId.startsWith("cloud_")) {
                    CloudSnapshotSanitizer.sha256Hex(gmailMessageId)
                } else ""
                val existingStmt = db.statementDao().findByGmailMessageId(gmailMessageId)
                    ?: gmailHash.takeIf { it.isNotBlank() }?.let { db.statementDao().findByGmailMessageIdHash(it) }
                    ?: finalUnlock.pdfContentHash.takeIf { it.isNotBlank() }
                        ?.let { db.statementDao().findByPdfContentHash(it) }
                    ?: db.statementDao().findByCardAndMonth(resolvedCard.id, effectiveStatementMonth)

                if (existingStmt != null) {
                    db.transactionDao().clearReconciliationForStatement(existingStmt.id)
                    db.transactionDao().deleteByStatementId(existingStmt.id)
                }

                val preservedGmailId = existingStmt?.gmailMessageId
                    ?.takeIf { !it.startsWith("manual_") && !it.startsWith("cloud_") }
                    ?: gmailMessageId

                val statementEntity = CreditCardStatementEntity(
                    id = existingStmt?.id ?: 0L,
                    cardId = resolvedCard.id,
                    gmailMessageId = preservedGmailId,
                    gmailMessageIdHash = gmailHash.ifBlank { existingStmt?.gmailMessageIdHash.orEmpty() },
                    statementMonth = effectiveStatementMonth,
                    statementDateMillis = parsed.statementDateMillis,
                    dueDateMillis = parsed.dueDateMillis,
                    totalDuePaise = parsed.totalDuePaise,
                    minimumDuePaise = parsed.minimumDuePaise,
                    openingBalancePaise = parsed.openingBalancePaise,
                    paymentsCreditsPaise = parsed.paymentsCreditsPaise,
                    purchasesDebitsPaise = parsed.purchasesDebitsPaise,
                    feesChargesPaise = parsed.feesChargesPaise,
                    creditLimitPaise = parsed.creditLimitPaise,
                    availableLimitPaise = parsed.availableLimitPaise,
                    billingPeriodStartMillis = parsed.billingPeriodStartMillis,
                    billingPeriodEndMillis = parsed.billingPeriodEndMillis,
                    pdfContentHash = finalUnlock.pdfContentHash,
                    reconciliationDeltaPaise = parsed.reconciliationDeltaPaise,
                    reconciliationStatus = parsed.reconciliationStatus,
                    parserStrategy = parsed.parserStrategy,
                    diagnosticsSnippet = parsed.diagnosticsSnippet,
                    status = StatementStatus.PARSED,
                    isPaid = existingStmt?.isPaid ?: false,
                    paidDateMillis = existingStmt?.paidDateMillis,
                    passwordHintSnippet = hintSnippet,
                    emailSubject = emailSubject.ifBlank { existingStmt?.emailSubject.orEmpty() },
                    senderEmail = senderEmail.ifBlank { existingStmt?.senderEmail.orEmpty() },
                    cachedPdfPath = pdfFile.absolutePath,
                    errorMessage = null,
                    updatedAt = System.currentTimeMillis()
                )
                val statementId = if (existingStmt != null) {
                    db.statementDao().update(statementEntity)
                    existingStmt.id
                } else {
                    db.statementDao().upsert(statementEntity)
                }

                db.transactionDao().deleteByStatementId(statementId)

                val categories = db.categoryDao().getAll()
                val rules = db.merchantRuleDao().getAll()

                val txEntities = parsed.lineItems.map { item ->
                    val categoryId = resolveCategoryWithOptionalAi(
                        merchantRaw = item.merchantRaw,
                        merchantNormalized = item.merchantNormalized,
                        expenseType = item.expenseType,
                        direction = item.direction,
                        categories = categories,
                        userRules = rules,
                        useOnDeviceAi = settings.useOnDeviceAiAssist,
                        profile = profile
                    )
                    TransactionEntity(
                        track = TransactionTrack.CREDIT_CARD,
                        source = TransactionSource.CC_PDF,
                        statementId = statementId,
                        cardId = resolvedCard.id,
                        bankName = resolvedCard.bankName,
                        accountLast4 = resolvedCard.last4Digits,
                        paymentMode = PaymentMode.CREDIT_CARD,
                        expenseType = item.expenseType,
                        direction = item.direction,
                        amountPaise = item.amountPaise,
                        merchantRaw = item.merchantRaw,
                        merchantNormalized = item.merchantNormalized,
                        categoryId = categoryId,
                        transactionDateMillis = item.transactionDateMillis,
                        statementMonth = effectiveStatementMonth,
                        dedupHash = item.dedupHash,
                        notes = item.notes
                    )
                }

                db.transactionDao().insertAllIgnore(txEntities)

                // Reconcile matching real-time CC SMS transactions so nothing double-counts!
                val reconciledSmsCount = reconcileSmsWithStatement(
                    statementId = statementId,
                    card = resolvedCard,
                    parsed = parsed
                )

                PdfImportOutcome.Success(
                    statementId = statementId,
                    cardName = resolvedCard.cardName,
                    transactionsCount = txEntities.size,
                    totalDuePaise = parsed.totalDuePaise,
                    reconciledSmsCount = reconciledSmsCount
                )
            }

            is PdfUnlockResult.NeedsPassword -> {
                val lockedIssuer = aiDetectedIssuer ?: effectiveIssuer
                if (!isManualImport && settings.onlyRegisteredCards && registeredCards.isNotEmpty() && matchedRegisteredPrelim == null) {
                    runCatching { pdfFile.delete() }
                    return PdfImportOutcome.IgnoredNonCreditCard("Locked PDF does not match your registered cards")
                }

                val targetCard = matchedRegisteredPrelim ?: findOrCreateCard(
                    issuer = lockedIssuer,
                    bankName = lockedIssuer.displayName,
                    cardName = defaultCardName(lockedIssuer, extractedCardLast4s.firstOrNull().orEmpty()),
                    last4 = extractedCardLast4s.firstOrNull().orEmpty(),
                    senderEmail = senderEmail
                )

                val existingStmt = db.statementDao().findByGmailMessageId(gmailMessageId)
                    ?: finalUnlock.pdfContentHash.takeIf { it.isNotBlank() }
                        ?.let { db.statementDao().findByPdfContentHash(it) }

                val lockedEntity = CreditCardStatementEntity(
                    id = existingStmt?.id ?: 0L,
                    cardId = targetCard.id,
                    gmailMessageId = existingStmt?.gmailMessageId ?: gmailMessageId,
                    statementMonth = FinanceFormatter.toYearMonth(fallbackDateMillis),
                    statementDateMillis = fallbackDateMillis,
                    pdfContentHash = finalUnlock.pdfContentHash,
                    status = StatementStatus.NEEDS_PASSWORD,
                    passwordHintSnippet = finalUnlock.hintSnippet.ifBlank { hintSnippet },
                    emailSubject = emailSubject,
                    senderEmail = senderEmail,
                    cachedPdfPath = pdfFile.absolutePath,
                    errorMessage = if (!explicitPassword.isNullOrBlank()) "Incorrect password. Please try again." else null,
                    updatedAt = System.currentTimeMillis()
                )
                val statementId = if (existingStmt != null) {
                    db.statementDao().update(lockedEntity)
                    existingStmt.id
                } else {
                    db.statementDao().upsert(lockedEntity)
                }
                PdfImportOutcome.NeedsPassword(
                    statementId = statementId,
                    cardName = targetCard.cardName,
                    hint = finalUnlock.hintSnippet.ifBlank { hintSnippet }
                )
            }

            is PdfUnlockResult.Error -> {
                runCatching { pdfFile.delete() }
                PdfImportOutcome.Failure(finalUnlock.message)
            }
        }
    }

    private suspend fun reconcileSmsWithStatement(
        statementId: Long,
        card: CreditCardEntity,
        parsed: ParsedStatement
    ): Int {
        db.transactionDao().clearReconciliationForStatement(statementId)
        if (parsed.lineItems.isEmpty()) return 0

        val padMs = StatementReconciliationEngine.DEFAULT_DATE_WINDOW_MS
        val minTxMillis = parsed.lineItems.minOf { it.transactionDateMillis }
        val maxTxMillis = parsed.lineItems.maxOf { it.transactionDateMillis }
        val startWindow = listOfNotNull(
            parsed.billingPeriodStartMillis.takeIf { it > 0L },
            minTxMillis
        ).min() - padMs
        val endWindow = listOfNotNull(
            parsed.billingPeriodEndMillis.takeIf { it > 0L },
            maxTxMillis,
            parsed.statementDateMillis.takeIf { it > 0L }
        ).max() + padMs

        val candidateSms = db.transactionDao().findCandidateSmsForReconciliation(
            cardId = card.id,
            last4 = card.last4Digits,
            bankName = card.bankName,
            startMillis = startWindow,
            endMillis = endWindow
        )
        val supersededIds = StatementReconciliationEngine.findSupersededSmsIds(
            candidateSms = candidateSms,
            pdfLineItems = parsed.lineItems
        )
        if (supersededIds.isNotEmpty()) {
            db.transactionDao().markReconciledByStatement(supersededIds, statementId)
        }
        return supersededIds.size
    }

    private suspend fun resolveCategoryWithOptionalAi(
        merchantRaw: String,
        merchantNormalized: String,
        expenseType: ExpenseType,
        direction: TransactionDirection,
        categories: List<CategoryEntity>,
        userRules: List<MerchantRuleEntity>,
        useOnDeviceAi: Boolean,
        profile: UserPasswordProfile,
        precomputedAiCategoryName: String? = null
    ): Long {
        val deterministicId = categorizationEngine.resolveCategoryId(
            merchantRaw = merchantRaw,
            merchantNormalized = merchantNormalized,
            expenseType = expenseType,
            direction = direction,
            categories = categories,
            userRules = userRules
        )

        if (!useOnDeviceAi || direction != TransactionDirection.DEBIT || expenseType != ExpenseType.PURCHASE) {
            return deterministicId
        }

        val otherId = categories.firstOrNull { it.name.equals("Other", ignoreCase = true) }?.id
        if (otherId == null || deterministicId != otherId) {
            return deterministicId
        }

        val aiCategoryName = precomputedAiCategoryName?.takeIf { it.isNotBlank() && !it.equals("Other", ignoreCase = true) }
            ?: geminiNanoHelper.categorizeMerchantName(merchantNormalized, profile)
            ?: return deterministicId
        return categories.firstOrNull { it.name.equals(aiCategoryName, ignoreCase = true) }?.id
            ?: deterministicId
    }

    private fun matchRegisteredCard(
        registeredCards: List<CreditCardEntity>,
        issuer: BankIssuer,
        extractedLast4s: List<String>,
        haystack: String
    ): CreditCardEntity? {
        if (registeredCards.isEmpty()) return null

        for (last4 in extractedLast4s.filter { it.length == 4 }) {
            registeredCards.firstOrNull { it.last4Digits == last4 }?.let { return it }
        }

        for (card in registeredCards.filter { it.last4Digits.length == 4 }) {
            val pattern = Regex("""(?i)(?:x{2,12}|\*{2,12}|•{2,12}|ending\s*(?:with|in)?|card\s*(?:no\.?|number|#)?)\s*[:#\s\-]*${card.last4Digits}\b""")
            if (pattern.containsMatchIn(haystack)) {
                return card
            }
        }

        if (issuer != BankIssuer.OTHER) {
            val sameIssuer = registeredCards.filter { it.issuer == issuer }
            if (sameIssuer.size == 1) {
                return sameIssuer.first()
            }
            val lowerHaystack = haystack.lowercase(Locale.ROOT)
            sameIssuer.firstOrNull { card ->
                val cleanName = card.cardName.substringBefore("••").trim().lowercase(Locale.ROOT)
                cleanName.length >= 4 && lowerHaystack.contains(cleanName)
            }?.let { return it }
        }

        return null
    }

    private suspend fun findOrCreateCard(
        issuer: BankIssuer,
        bankName: String,
        cardName: String,
        last4: String,
        senderEmail: String
    ): CreditCardEntity {
        val cleanLast4 = last4.filter { it.isDigit() }.takeLast(4)
        if (cleanLast4.length == 4) {
            db.creditCardDao().findByIssuerAndLast4(issuer, cleanLast4)?.let { existing ->
                val updatedName = if (!existing.isUserRegistered && cardName.isNotBlank() && !cardName.startsWith("Other Bank")) {
                    cardName
                } else existing.cardName
                if (updatedName != existing.cardName || (senderEmail.isNotBlank() && existing.senderEmail.isBlank())) {
                    val updated = existing.copy(
                        cardName = updatedName,
                        senderEmail = existing.senderEmail.ifBlank { senderEmail }
                    )
                    db.creditCardDao().update(updated)
                    return updated
                }
                return existing
            }
        }

        val existingForIssuer = db.creditCardDao().getAll().filter { it.issuer == issuer }
        if (cleanLast4.length == 4) {
            existingForIssuer.firstOrNull { it.last4Digits.isBlank() }?.let { blankCard ->
                val updated = blankCard.copy(
                    cardName = if (blankCard.isUserRegistered) blankCard.cardName else cardName,
                    last4Digits = cleanLast4,
                    senderEmail = blankCard.senderEmail.ifBlank { senderEmail }
                )
                db.creditCardDao().update(updated)
                return updated
            }
        } else if (existingForIssuer.size == 1) {
            return existingForIssuer.first()
        }

        db.creditCardDao().findByIssuerAndName(issuer, cardName)?.let { return it }

        val entity = CreditCardEntity(
            bankName = bankName,
            issuer = issuer,
            cardName = cardName,
            last4Digits = cleanLast4,
            senderEmail = senderEmail,
            isUserRegistered = false,
            syncId = UUID.randomUUID().toString()
        )
        val id = db.creditCardDao().insert(entity)
        return entity.copy(id = id)
    }

    /**
     * Self-heals already-synced credit card payment confirmation SMSs (e.g. Scapia/Federal
     * "We've received your payment of ₹3,067.00 towards your Scapia Federal credit card")
     * that were previously stored as Bank/UPI Income ("Credit Card Credit"), and auto-marks
     * matching unpaid credit card statements as Paid.
     */
    suspend fun repairMisclassifiedSmsBillPayments(): Int = withContext(Dispatchers.IO) {
        ensureSeeded()
        val smsTxs = db.transactionDao().getSmsTransactions()
        if (smsTxs.isEmpty()) return@withContext 0

        val settings = userPreferences.getSettings()
        val profile = passwordVault.getUserProfile()
        val allCards = db.creditCardDao().getAll()
        val registeredCards = allCards.filter { it.isUserRegistered }
        val cardCatalogForAi = allCards.map { card ->
            SanitizedCardOption(
                cardId = card.id,
                issuer = card.issuer,
                safeLabel = CloudSnapshotSanitizer.sanitizeCardDisplayName(card.cardName, card.bankName)
            )
        }
        val categories = db.categoryDao().getAll()
        val transfersCatId = categories.firstOrNull { it.name.equals("Transfers", ignoreCase = true) }?.id
            ?: categories.firstOrNull { it.name.equals("Other", ignoreCase = true) }?.id
            ?: categories.firstOrNull()?.id
            ?: 1L
        val emiFinanceCatId = categories.firstOrNull { it.name.equals("EMI & Finance", ignoreCase = true) }?.id
            ?: transfersCatId

        var markedPaidCount = 0
        for (tx in smsTxs) {
            if (tx.rawSnippet.isBlank()) continue
            val lower = tx.rawSnippet.lowercase(Locale.ROOT)

            // 0a. Remove any false-positive future EMI / bill reminders ("will be debited", etc.)
            if (smsParser.isIgnoredReminderOrPromo(lower)) {
                db.transactionDao().deleteById(tx.id)
                continue
            }

            // 0b. Move Personal/Home/Car/Auto Loan EMIs & Bank A/c debits out of Credit Card "Live Unbilled"
            if (tx.track == TransactionTrack.CREDIT_CARD &&
                tx.expenseType != ExpenseType.BILL_PAYMENT &&
                (smsParser.isNonCreditCardLoanOrBankAccountSms(lower) ||
                    (tx.expenseType == ExpenseType.EMI && !lower.contains("credit card")))
            ) {
                val isLoanOrEmi = lower.contains("emi") || lower.contains("loan") || tx.expenseType == ExpenseType.EMI
                val bankMode = when {
                    lower.contains("upi") || lower.contains("vpa") -> PaymentMode.UPI
                    lower.contains("neft") -> PaymentMode.NEFT
                    lower.contains("imps") -> PaymentMode.IMPS
                    isLoanOrEmi || lower.contains("nach") || lower.contains("ecs") || lower.contains("autopay") -> PaymentMode.AUTOPAY
                    else -> PaymentMode.OTHER
                }
                db.transactionDao().update(
                    tx.copy(
                        track = TransactionTrack.BANK_UPI,
                        cardId = null,
                        paymentMode = bankMode,
                        expenseType = if (isLoanOrEmi) ExpenseType.EMI else tx.expenseType,
                        categoryId = if (isLoanOrEmi) emiFinanceCatId else tx.categoryId
                    )
                )
                continue
            }

            // 0c. For remaining ambiguous CC SMSs (e.g. mentions EMI/loan or generic merchant), double-check via Lite AI
            if (tx.track == TransactionTrack.CREDIT_CARD &&
                tx.expenseType != ExpenseType.BILL_PAYMENT &&
                settings.useOnDeviceAiAssist &&
                (lower.contains("emi") || lower.contains("loan") || tx.merchantNormalized.endsWith(" Transaction"))
            ) {
                val ai = geminiNanoHelper.analyzeRedactedSmsContext(
                    sender = tx.bankName.ifBlank { "BANK" },
                    smsBody = tx.rawSnippet,
                    cardCatalog = cardCatalogForAi,
                    profile = profile
                )
                if (ai != null && !ai.confidence.equals("LOW", ignoreCase = true)) {
                    if (ai.messageType == "IGNORE_NON_TRANSACTION" && ai.confidence.equals("HIGH", ignoreCase = true)) {
                        db.transactionDao().deleteById(tx.id)
                        continue
                    } else if (ai.messageType == "BANK_UPI_DEBIT") {
                        val isLoanOrEmi = lower.contains("emi") || lower.contains("loan") || tx.expenseType == ExpenseType.EMI
                        db.transactionDao().update(
                            tx.copy(
                                track = TransactionTrack.BANK_UPI,
                                cardId = null,
                                paymentMode = if (isLoanOrEmi) PaymentMode.AUTOPAY else PaymentMode.OTHER,
                                expenseType = if (isLoanOrEmi) ExpenseType.EMI else ExpenseType.PURCHASE,
                                categoryId = if (isLoanOrEmi) emiFinanceCatId else tx.categoryId
                            )
                        )
                        continue
                    }
                }
            }

            val isPaymentConfirmation = categorizationEngine.isCreditCardPaymentConfirmation(lower)

            if (isPaymentConfirmation) {
                val issuer = BankIssuer.detect("${tx.bankName} ${tx.rawSnippet}")
                var matchedCard = matchRegisteredCard(
                    registeredCards = registeredCards.ifEmpty { allCards },
                    issuer = issuer,
                    extractedLast4s = listOf(tx.accountLast4),
                    haystack = tx.rawSnippet
                ) ?: allCards.singleOrNull { it.issuer == issuer && issuer != BankIssuer.OTHER }

                // If multiple cards share this issuer (or no card matched deterministically), ask on-device Lite AI
                if (matchedCard == null && settings.useOnDeviceAiAssist && cardCatalogForAi.isNotEmpty()) {
                    val ai = geminiNanoHelper.analyzeRedactedSmsContext(
                        sender = tx.bankName.ifBlank { "BANK" },
                        smsBody = tx.rawSnippet,
                        cardCatalog = cardCatalogForAi,
                        profile = profile
                    )
                    if (ai != null && !ai.confidence.equals("LOW", ignoreCase = true) && ai.matchedCardIndex in 1..allCards.size) {
                        matchedCard = allCards[ai.matchedCardIndex - 1]
                    }
                }

                val bankLabel = matchedCard?.bankName
                    ?: issuer.takeIf { it != BankIssuer.OTHER }?.displayName
                    ?: tx.bankName.ifBlank { "Credit Card" }
                val expectedMerchant = "$bankLabel Bill Payment"
                val resolvedCardId = matchedCard?.id ?: tx.cardId

                val needsRepair = tx.track != TransactionTrack.CREDIT_CARD ||
                    tx.expenseType != ExpenseType.BILL_PAYMENT ||
                    tx.categoryId != transfersCatId ||
                    tx.cardId != resolvedCardId ||
                    tx.merchantNormalized.equals("Credit Card Credit", ignoreCase = true)

                if (needsRepair) {
                    db.transactionDao().update(
                        tx.copy(
                            track = TransactionTrack.CREDIT_CARD,
                            cardId = resolvedCardId,
                            bankName = bankLabel,
                            paymentMode = PaymentMode.CREDIT_CARD,
                            expenseType = ExpenseType.BILL_PAYMENT,
                            direction = TransactionDirection.CREDIT,
                            merchantRaw = expectedMerchant,
                            merchantNormalized = expectedMerchant,
                            categoryId = transfersCatId
                        )
                    )
                }

                if (tryAutoMarkCardBillPaid(tx.rawSnippet, tx.amountPaise, tx.transactionDateMillis, resolvedCardId)) {
                    markedPaidCount++
                }
            } else if (tx.expenseType == ExpenseType.BILL_PAYMENT) {
                var resolvedCardId = tx.cardId
                if (resolvedCardId == null && settings.useOnDeviceAiAssist && cardCatalogForAi.isNotEmpty()) {
                    val ai = geminiNanoHelper.analyzeRedactedSmsContext(
                        sender = tx.bankName.ifBlank { "BANK" },
                        smsBody = tx.rawSnippet,
                        cardCatalog = cardCatalogForAi,
                        profile = profile
                    )
                    if (ai != null && !ai.confidence.equals("LOW", ignoreCase = true) && ai.matchedCardIndex in 1..allCards.size) {
                        resolvedCardId = allCards[ai.matchedCardIndex - 1].id
                        db.transactionDao().update(tx.copy(cardId = resolvedCardId))
                    }
                }
                if (tryAutoMarkCardBillPaid(tx.rawSnippet, tx.amountPaise, tx.transactionDateMillis, resolvedCardId)) {
                    markedPaidCount++
                }
            } else if (settings.useOnDeviceAiAssist &&
                cardCatalogForAi.isNotEmpty() &&
                (tx.merchantNormalized.endsWith(" Credit") || tx.merchantNormalized.endsWith(" Transaction"))
            ) {
                // Rescue any previously imported generic/ambiguous SMS using on-device Gemini Nano
                val ai = geminiNanoHelper.analyzeRedactedSmsContext(
                    sender = tx.bankName.ifBlank { "BANK" },
                    smsBody = tx.rawSnippet,
                    cardCatalog = cardCatalogForAi,
                    profile = profile
                )
                if (ai != null && !ai.confidence.equals("LOW", ignoreCase = true) &&
                    (ai.messageType == "CC_BILL_PAYMENT_RECEIVED" || ai.messageType == "CC_BILL_PAYMENT_DEBIT")
                ) {
                    val aiCard = ai.matchedCardIndex.takeIf { it in 1..allCards.size }?.let { allCards[it - 1] }
                    val bankLabel = aiCard?.bankName ?: tx.bankName.ifBlank { "Credit Card" }
                    val expectedMerchant = "$bankLabel Bill Payment"
                    val isReceived = ai.messageType == "CC_BILL_PAYMENT_RECEIVED"
                    db.transactionDao().update(
                        tx.copy(
                            track = if (isReceived) TransactionTrack.CREDIT_CARD else TransactionTrack.BANK_UPI,
                            cardId = aiCard?.id ?: tx.cardId,
                            bankName = bankLabel,
                            paymentMode = if (isReceived) PaymentMode.CREDIT_CARD else tx.paymentMode,
                            expenseType = ExpenseType.BILL_PAYMENT,
                            direction = if (isReceived) TransactionDirection.CREDIT else TransactionDirection.DEBIT,
                            merchantRaw = expectedMerchant,
                            merchantNormalized = expectedMerchant,
                            categoryId = transfersCatId
                        )
                    )
                    if (tryAutoMarkCardBillPaid(tx.rawSnippet, tx.amountPaise, tx.transactionDateMillis, aiCard?.id ?: tx.cardId)) {
                        markedPaidCount++
                    }
                }
            }
        }
        return@withContext markedPaidCount
    }

    /**
     * Runs 100% on-device Gemini Nano across ALL stored SMS transactions (template-cached!)
     * to classify track (Credit Card vs Bank/UPI vs Loan EMI), card match, merchant, and category,
     * and auto-mark matching unpaid bills. Respects user-defined merchant rules.
     */
    suspend fun reclassifyAllSmsWithOnDeviceAi(): SmsAiReclassifySummary = withContext(Dispatchers.IO) {
        ensureSeeded()
        val detMarkedPaid = repairMisclassifiedSmsBillPayments()

        if (!geminiNanoHelper.isAvailable()) {
            return@withContext SmsAiReclassifySummary(
                evaluated = 0,
                updated = 0,
                movedOutOfCards = 0,
                removedNoise = 0,
                billsMarkedPaid = detMarkedPaid,
                aiAvailable = false
            )
        }

        val profile = passwordVault.getUserProfile()
        val smsTxs = db.transactionDao().getSmsTransactions()
        val allCards = db.creditCardDao().getAll()
        val registeredCards = allCards.filter { it.isUserRegistered }
        val cardCatalogForAi = allCards.map { card ->
            SanitizedCardOption(
                cardId = card.id,
                issuer = card.issuer,
                safeLabel = CloudSnapshotSanitizer.sanitizeCardDisplayName(card.cardName, card.bankName)
            )
        }
        val categories = db.categoryDao().getAll()
        val rules = db.merchantRuleDao().getAll()

        var evaluated = 0
        var updated = 0
        var movedOutOfCards = 0
        var removedNoise = 0
        var billsMarkedPaid = detMarkedPaid

        for (tx in smsTxs) {
            if (tx.rawSnippet.isBlank()) continue
            evaluated++

            val syntheticSms = com.example.finpa.data.sms.RawSms(
                id = tx.id,
                sender = tx.bankName.ifBlank { "BANK" },
                body = tx.rawSnippet,
                timestampMillis = tx.transactionDateMillis
            )
            val ai = geminiNanoHelper.analyzeRedactedSmsContext(
                sender = syntheticSms.sender,
                smsBody = syntheticSms.body,
                cardCatalog = cardCatalogForAi,
                profile = profile
            ) ?: continue

            if (ai.confidence.equals("LOW", ignoreCase = true)) continue

            if (ai.messageType == "IGNORE_NON_TRANSACTION" && ai.confidence.equals("HIGH", ignoreCase = true)) {
                db.transactionDao().deleteById(tx.id)
                removedNoise++
                continue
            }

            val detCard = matchRegisteredCard(
                registeredCards = registeredCards.ifEmpty { allCards },
                issuer = BankIssuer.detect("${tx.bankName} ${tx.rawSnippet}"),
                extractedLast4s = listOf(tx.accountLast4),
                haystack = tx.rawSnippet
            )
            val aiCard = ai.matchedCardIndex.takeIf { it in 1..allCards.size }?.let { allCards[it - 1] }
            val bestCard = detCard ?: aiCard

            val applied = smsParser.applyAiContextAnalysis(
                sms = syntheticSms,
                baseParsed = null,
                ai = ai,
                matchedCardBankName = bestCard?.bankName,
                matchedCardIssuer = bestCard?.issuer
            ) ?: continue

            val newCardId = when {
                applied.track == TransactionTrack.CREDIT_CARD -> bestCard?.id ?: tx.cardId
                applied.expenseType == ExpenseType.BILL_PAYMENT -> bestCard?.id ?: tx.cardId
                else -> null
            }

            val newCategoryId = resolveCategoryWithOptionalAi(
                merchantRaw = applied.merchantRaw,
                merchantNormalized = applied.merchantNormalized,
                expenseType = applied.expenseType,
                direction = applied.direction,
                categories = categories,
                userRules = rules,
                useOnDeviceAi = true,
                profile = profile,
                precomputedAiCategoryName = applied.aiCategoryName
            )

            val changed = tx.track != applied.track ||
                tx.cardId != newCardId ||
                tx.paymentMode != applied.paymentMode ||
                tx.expenseType != applied.expenseType ||
                tx.direction != applied.direction ||
                tx.merchantNormalized != applied.merchantNormalized ||
                tx.categoryId != newCategoryId

            if (changed) {
                if (tx.track == TransactionTrack.CREDIT_CARD && applied.track == TransactionTrack.BANK_UPI) {
                    movedOutOfCards++
                }
                db.transactionDao().update(
                    tx.copy(
                        track = applied.track,
                        cardId = newCardId,
                        bankName = applied.bankName,
                        paymentMode = applied.paymentMode,
                        expenseType = applied.expenseType,
                        direction = applied.direction,
                        merchantRaw = applied.merchantRaw,
                        merchantNormalized = applied.merchantNormalized,
                        categoryId = newCategoryId
                    )
                )
                updated++
            }

            if (applied.expenseType == ExpenseType.BILL_PAYMENT) {
                if (tryAutoMarkCardBillPaid(tx.rawSnippet, tx.amountPaise, tx.transactionDateMillis, newCardId)) {
                    billsMarkedPaid++
                }
            }
        }

        SmsAiReclassifySummary(
            evaluated = evaluated,
            updated = updated,
            movedOutOfCards = movedOutOfCards,
            removedNoise = removedNoise,
            billsMarkedPaid = billsMarkedPaid,
            aiAvailable = true
        )
    }

    private suspend fun tryAutoMarkCardBillPaid(
        smsBody: String,
        amountPaise: Long,
        paidDateMillis: Long,
        linkedCardId: Long? = null
    ): Boolean {
        if (amountPaise <= 0L) return false
        val cardsById = db.creditCardDao().getAll().associateBy { it.id }
        val lower = smsBody.lowercase(Locale.ROOT)
        val oneDayMs = 24L * 60 * 60 * 1000

        val eligibleUnpaid = db.statementDao().getAll()
            .filter { stmt ->
                !stmt.isPaid &&
                    stmt.status == StatementStatus.PARSED &&
                    stmt.totalDuePaise > 0L &&
                    (stmt.statementDateMillis <= 0L || paidDateMillis >= stmt.statementDateMillis - oneDayMs)
            }
            .sortedBy { if (it.dueDateMillis > 0L) it.dueDateMillis else Long.MAX_VALUE }

        if (eligibleUnpaid.isEmpty()) return false

        fun isExactAmount(stmt: CreditCardStatementEntity): Boolean =
            kotlin.math.abs(stmt.totalDuePaise - amountPaise) <= 100L

        fun matchesCardStrictly(card: CreditCardEntity): Boolean =
            (linkedCardId != null && card.id == linkedCardId) ||
                (card.last4Digits.length == 4 && lower.contains(card.last4Digits))

        fun matchesCardByText(card: CreditCardEntity): Boolean {
            if (matchesCardStrictly(card)) return true
            if (card.issuer != BankIssuer.OTHER &&
                lower.contains(card.issuer.displayName.lowercase(Locale.ROOT).substringBefore(" "))
            ) return true
            if (card.issuer == BankIssuer.FEDERAL_SCAPIA &&
                (lower.contains("scapia") || lower.contains("federal"))
            ) return true
            val nameTokens = card.cardName.substringBefore("••").lowercase(Locale.ROOT)
                .split(Regex("""[^a-z0-9]+"""))
                .filter { it.length >= 4 && it !in setOf("bank", "card", "credit", "debit", "other") }
            return nameTokens.any { lower.contains(it) }
        }

        // Priority 1: Exact card (linkedCardId or last4) + exact bill amount (±₹1)
        val chosen = eligibleUnpaid.firstOrNull { stmt ->
            val card = cardsById[stmt.cardId] ?: return@firstOrNull false
            matchesCardStrictly(card) && isExactAmount(stmt)
        }
            // Priority 2: Card/issuer name match + exact bill amount (±₹1)
            ?: eligibleUnpaid.firstOrNull { stmt ->
                val card = cardsById[stmt.cardId] ?: return@firstOrNull false
                matchesCardByText(card) && isExactAmount(stmt)
            }
            // Priority 3: Unique exact bill amount across all unpaid bills (handles generic CRED/UPI debits)
            ?: eligibleUnpaid.filter { isExactAmount(it) }.singleOrNull()
            // Priority 4: Exact card + full/over-payment (pick closest due amount)
            ?: eligibleUnpaid.filter { stmt ->
                val card = cardsById[stmt.cardId] ?: return@filter false
                matchesCardStrictly(card) && amountPaise >= stmt.totalDuePaise
            }.minByOrNull { amountPaise - it.totalDuePaise }
            // Priority 5: Card/issuer name match + full/over-payment (pick closest due amount)
            ?: eligibleUnpaid.filter { stmt ->
                val card = cardsById[stmt.cardId] ?: return@filter false
                matchesCardByText(card) && amountPaise >= stmt.totalDuePaise
            }.minByOrNull { amountPaise - it.totalDuePaise }
            ?: return false

        db.statementDao().updatePaidStatus(chosen.id, isPaid = true, paidDateMillis = paidDateMillis)
        return true
    }

    // --- My Credit Cards Registry & Cleanup Actions ---

    suspend fun registerOrUpdateCard(
        existingCardId: Long?,
        issuer: BankIssuer,
        cardName: String,
        last4Digits: String,
        optionalPassword: String?
    ): CreditCardEntity = withContext(Dispatchers.IO) {
        ensureSeeded()
        val cleanLast4 = last4Digits.filter { it.isDigit() }.takeLast(4)
        val displayName = cardName.trim().ifBlank { defaultCardName(issuer, cleanLast4) }.let { base ->
            if (cleanLast4.length == 4 && !base.contains(cleanLast4)) "$base ••$cleanLast4" else base
        }

        val saved = if (existingCardId != null) {
            val existing = db.creditCardDao().getById(existingCardId)
            if (existing != null) {
                val updated = existing.copy(
                    issuer = issuer,
                    bankName = issuer.displayName,
                    cardName = displayName,
                    last4Digits = cleanLast4,
                    isUserRegistered = true
                )
                db.creditCardDao().update(updated)
                updated
            } else {
                val entity = CreditCardEntity(
                    bankName = issuer.displayName,
                    issuer = issuer,
                    cardName = displayName,
                    last4Digits = cleanLast4,
                    isUserRegistered = true,
                    syncId = UUID.randomUUID().toString()
                )
                entity.copy(id = db.creditCardDao().insert(entity))
            }
        } else {
            val entity = CreditCardEntity(
                bankName = issuer.displayName,
                issuer = issuer,
                cardName = displayName,
                last4Digits = cleanLast4,
                isUserRegistered = true,
                syncId = UUID.randomUUID().toString()
            )
            entity.copy(id = db.creditCardDao().insert(entity))
        }

        if (!optionalPassword.isNullOrBlank()) {
            passwordVault.saveCardPassword(saved.vaultKey(), optionalPassword.trim())
            passwordVault.saveCardPassword("card_id_${saved.id}", optionalPassword.trim())
        }
        saved
    }

    suspend fun deleteCard(card: CreditCardEntity) = withContext(Dispatchers.IO) {
        val cardStatements = db.statementDao().getByStatus(StatementStatus.PARSED).filter { it.cardId == card.id }
        cardStatements.forEach { db.transactionDao().clearReconciliationForStatement(it.id) }
        db.transactionDao().deleteByCardId(card.id)
        db.creditCardDao().delete(card)
        passwordVault.deleteCardPassword(card.vaultKey())
        passwordVault.deleteCardPassword("card_id_${card.id}")
    }

    suspend fun dismissLockedStatement(statementId: Long) = withContext(Dispatchers.IO) {
        val stmt = db.statementDao().getById(statementId) ?: return@withContext
        runCatching { File(stmt.cachedPdfPath).delete() }
        db.transactionDao().clearReconciliationForStatement(statementId)
        db.statementDao().deleteById(statementId)
    }

    suspend fun resetImportedStatementsAndUnregisteredCards() = withContext(Dispatchers.IO) {
        val allParsed = db.statementDao().getByStatus(StatementStatus.PARSED)
        allParsed.forEach { db.transactionDao().clearReconciliationForStatement(it.id) }
        db.transactionDao().deleteAllPdfTransactions()
        db.statementDao().deleteAllStatements()
        db.creditCardDao().deleteUnregisteredCards()
        userPreferences.updateLastGmailSync(0L)
        runCatching {
            statementsDir.listFiles()?.forEach { it.delete() }
        }
    }

    // --- User Actions & Settings ---

    suspend fun recategorizeTransaction(
        txId: Long,
        merchantNormalized: String,
        newCategoryId: Long,
        applyToAllFromMerchant: Boolean,
        newTrack: TransactionTrack? = null
    ) = withContext(Dispatchers.IO) {
        db.transactionDao().updateCategoryForTransaction(txId, newCategoryId)
        if (newTrack != null) {
            val existing = db.transactionDao().getById(txId)
            if (existing != null && existing.source == TransactionSource.SMS && existing.track != newTrack) {
                val updatedMode = when (newTrack) {
                    TransactionTrack.CREDIT_CARD -> PaymentMode.CREDIT_CARD
                    TransactionTrack.BANK_UPI -> if (existing.expenseType == ExpenseType.EMI) PaymentMode.AUTOPAY else PaymentMode.OTHER
                }
                db.transactionDao().update(
                    existing.copy(
                        track = newTrack,
                        cardId = if (newTrack == TransactionTrack.BANK_UPI) null else existing.cardId,
                        paymentMode = updatedMode,
                        categoryId = newCategoryId
                    )
                )
            }
        }
        if (applyToAllFromMerchant && merchantNormalized.isNotBlank()) {
            db.merchantRuleDao().upsert(
                MerchantRuleEntity(
                    merchantPattern = merchantNormalized.lowercase(Locale.ROOT),
                    categoryId = newCategoryId,
                    isUserOverride = true
                )
            )
            db.transactionDao().updateCategoryForMerchant(merchantNormalized, newCategoryId)
        }
    }

    suspend fun toggleStatementPaid(statementId: Long, isPaid: Boolean) = withContext(Dispatchers.IO) {
        db.statementDao().updatePaidStatus(
            statementId = statementId,
            isPaid = isPaid,
            paidDateMillis = if (isPaid) System.currentTimeMillis() else null
        )
    }

    suspend fun saveCardPasswordManually(card: CreditCardEntity, password: String) = withContext(Dispatchers.IO) {
        passwordVault.saveCardPassword(card.vaultKey(), password.trim())
        passwordVault.saveCardPassword("card_id_${card.id}", password.trim())
    }

    suspend fun deleteCardPassword(card: CreditCardEntity) = withContext(Dispatchers.IO) {
        passwordVault.deleteCardPassword(card.vaultKey())
        passwordVault.deleteCardPassword("card_id_${card.id}")
    }

    suspend fun saveUserProfile(profile: UserPasswordProfile) = withContext(Dispatchers.IO) {
        passwordVault.saveUserProfile(profile)
    }

    suspend fun setSyncStartDateIso(isoDate: String, pruneOlder: Boolean = false) = withContext(Dispatchers.IO) {
        val previous = userPreferences.getSettings()
        userPreferences.setSyncStartDateIso(isoDate)
        if (isoDate < previous.syncStartDateIso) {
            // Moved start date earlier -> reset incremental cursors so next sync pulls newly included range
            userPreferences.updateLastGmailSync(0L)
            userPreferences.updateLastSmsSync(0L)
        }
        if (pruneOlder) {
            pruneDataBeforeStartDate(userPreferences.getSettings())
        }
    }

    suspend fun setConnectedGmailEmail(email: String?) = userPreferences.setConnectedGmailEmail(email)
    suspend fun setSmsLookbackMonths(months: Int) = userPreferences.setSmsLookbackMonths(months)
    suspend fun setGmailLookbackMonths(months: Int) = userPreferences.setGmailLookbackMonths(months)
    suspend fun setAutoBackgroundSync(enabled: Boolean) = userPreferences.setAutoBackgroundSync(enabled)
    suspend fun setOnlyRegisteredCards(enabled: Boolean) = userPreferences.setOnlyRegisteredCards(enabled)
    suspend fun setUseOnDeviceAiAssist(enabled: Boolean) = userPreferences.setUseOnDeviceAiAssist(enabled)
    suspend fun setSetupGuideDismissed(dismissed: Boolean) = userPreferences.setSetupGuideDismissed(dismissed)
    suspend fun setCloudSyncEnabled(enabled: Boolean) = userPreferences.setCloudSyncEnabled(enabled)

    suspend fun saveCloudSyncPassphrase(passphrase: String?) = withContext(Dispatchers.IO) {
        passwordVault.saveCloudSyncPassphrase(passphrase)
        userPreferences.setCloudSyncEncrypted(!passphrase.isNullOrBlank())
    }

    suspend fun addCustomCategory(name: String, colorHex: Long) = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isNotBlank()) {
            db.categoryDao().insert(
                CategoryEntity(
                    name = clean,
                    iconName = "label",
                    colorHex = colorHex,
                    isSystem = false
                )
            )
        }
    }

    suspend fun deleteMerchantRule(rule: MerchantRuleEntity) = withContext(Dispatchers.IO) {
        db.merchantRuleDao().delete(rule)
    }

    private fun defaultCardName(issuer: BankIssuer, last4: String): String {
        val base = when (issuer) {
            BankIssuer.HDFC -> "HDFC Credit Card"
            BankIssuer.FEDERAL_SCAPIA -> "Federal Scapia Card"
            BankIssuer.AXIS -> "Axis Credit Card"
            BankIssuer.ICICI -> "ICICI Credit Card"
            BankIssuer.INDUSIND -> "IndusInd Credit Card"
            BankIssuer.SBI -> "SBI Credit Card"
            BankIssuer.KOTAK -> "Kotak Credit Card"
            BankIssuer.IDFC -> "IDFC FIRST Card"
            BankIssuer.AMEX -> "Amex Card"
            BankIssuer.ONECARD -> "OneCard"
            else -> "${issuer.displayName} Card"
        }
        return if (last4.length == 4) "$base ••$last4" else base
    }

    private fun defaultHintForIssuer(issuer: BankIssuer): String = when (issuer) {
        BankIssuer.HDFC -> "HDFC tip: First 4 letters of name (UPPERCASE) + DDMM of DOB or last 4 digits of card."
        BankIssuer.FEDERAL_SCAPIA -> "Federal / Scapia tip: First 4 letters of name (UPPERCASE) + DDMM or birth year (YYYY)."
        BankIssuer.AXIS -> "Axis tip: First 4 letters of name (UPPERCASE) + DDMM or birth year (YYYY)."
        BankIssuer.ICICI -> "ICICI tip: First 4 letters of name (lowercase) + DDMM of DOB."
        BankIssuer.INDUSIND -> "IndusInd tip: First 4 letters of name (lowercase) + DDMM of DOB."
        BankIssuer.SBI -> "SBI Card tip: DOB (DDMMYYYY) + last 4 digits of card, or first 4 letters + DDMM."
        BankIssuer.KOTAK -> "Kotak tip: First 4 letters of name (lowercase) + DDMM of DOB."
        BankIssuer.IDFC -> "IDFC FIRST tip: DDMM of DOB (4 digits)."
        BankIssuer.ONECARD -> "OneCard tip: First 4 letters of name (lowercase) + DDMM of DOB."
        else -> "Enter the PDF password mentioned in your bank's statement email. Finpa remembers it encrypted for future bills."
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
