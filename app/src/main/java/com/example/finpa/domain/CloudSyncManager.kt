package com.example.finpa.domain

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.finpa.data.local.CategoryEntity
import com.example.finpa.data.local.CreditCardEntity
import com.example.finpa.data.local.CreditCardStatementEntity
import com.example.finpa.data.local.FinpaDatabase
import com.example.finpa.data.local.MerchantRuleEntity
import com.example.finpa.data.local.SyncSettings
import com.example.finpa.data.local.TransactionEntity
import com.example.finpa.data.local.UserPreferences
import com.example.finpa.data.security.CardPasswordVault
import com.example.finpa.data.security.UserPasswordProfile
import com.example.finpa.data.sync.CloudCardDto
import com.example.finpa.data.sync.CloudCategoryDto
import com.example.finpa.data.sync.CloudDecodeResult
import com.example.finpa.data.sync.CloudMerchantRuleDto
import com.example.finpa.data.sync.CloudSnapshotCodec
import com.example.finpa.data.sync.CloudSnapshotSanitizer
import com.example.finpa.data.sync.CloudStatementDto
import com.example.finpa.data.sync.CloudTransactionDto
import com.example.finpa.data.sync.FinpaCloudSnapshot
import com.example.finpa.data.sync.GoogleDriveSyncClient
import com.example.finpa.domain.model.BankIssuer
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.PaymentMode
import com.example.finpa.domain.model.ReconciliationStatus
import com.example.finpa.domain.model.StatementStatus
import com.example.finpa.domain.model.TransactionDirection
import com.example.finpa.domain.model.TransactionSource
import com.example.finpa.domain.model.TransactionTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

data class CloudMergeSummary(
    val cardsRestored: Int,
    val statementsRestored: Int,
    val transactionsRestored: Int,
    val rulesRestored: Int
)

sealed interface CloudSyncOutcome {
    data class Synced(
        val mergedFromCloud: CloudMergeSummary,
        val uploadedStatements: Int,
        val uploadedTransactions: Int,
        val payloadBytes: Int,
        val encrypted: Boolean
    ) : CloudSyncOutcome

    data class ExportedLocal(
        val statementsCount: Int,
        val transactionsCount: Int,
        val payloadBytes: Int,
        val encrypted: Boolean
    ) : CloudSyncOutcome

    data class ImportedLocal(
        val mergeSummary: CloudMergeSummary,
        val wasEncrypted: Boolean
    ) : CloudSyncOutcome

    data class PassphraseRequired(val wrongPreviousPassphrase: Boolean = false) : CloudSyncOutcome
    data class Error(val message: String) : CloudSyncOutcome
}

class CloudSyncManager(
    private val context: Context,
    private val db: FinpaDatabase,
    private val passwordVault: CardPasswordVault,
    private val userPreferences: UserPreferences,
    private val driveClient: GoogleDriveSyncClient
) {
    /**
     * Full bidirectional sync with private Google Drive appDataFolder:
     * 1. Pull remote snapshot (if present) and merge conflict-free into Room DB.
     * 2. Export merged strictly-sanitized snapshot and upload back to Drive.
     */
    suspend fun syncWithGoogleDrive(
        accessToken: String,
        overridePassphrase: String? = null
    ): CloudSyncOutcome = withContext(Dispatchers.IO) {
        try {
            val activePassphrase = overridePassphrase?.takeIf { it.isNotBlank() }
                ?: passwordVault.getCloudSyncPassphrase()

            val remoteMeta = driveClient.findSnapshotFile(accessToken)
            var mergeSummary = CloudMergeSummary(0, 0, 0, 0)

            if (remoteMeta != null) {
                val remoteBytes = driveClient.downloadSnapshotBytes(accessToken, remoteMeta.id)
                when (val decoded = CloudSnapshotCodec.decode(remoteBytes, activePassphrase)) {
                    is CloudDecodeResult.Success -> {
                        if (!overridePassphrase.isNullOrBlank() && decoded.wasEncrypted) {
                            passwordVault.saveCloudSyncPassphrase(overridePassphrase)
                            userPreferences.setCloudSyncEncrypted(true)
                        }
                        mergeSummary = mergeRemoteSnapshot(decoded.snapshot)
                    }
                    CloudDecodeResult.PassphraseRequired -> {
                        return@withContext CloudSyncOutcome.PassphraseRequired(wrongPreviousPassphrase = false)
                    }
                    CloudDecodeResult.WrongPassphrase -> {
                        return@withContext CloudSyncOutcome.PassphraseRequired(wrongPreviousPassphrase = true)
                    }
                    is CloudDecodeResult.InvalidFormat -> {
                        return@withContext CloudSyncOutcome.Error(decoded.reason)
                    }
                }
            }

            // Re-export merged strictly-sanitized snapshot and push back to Drive
            val mergedSnapshot = exportSanitizedSnapshot()
            val payload = CloudSnapshotCodec.encode(mergedSnapshot, activePassphrase)
            driveClient.uploadSnapshotBytes(
                accessToken = accessToken,
                existingFileId = remoteMeta?.id,
                payloadBytes = payload
            )

            userPreferences.setCloudSyncEnabled(true)
            userPreferences.updateLastCloudSync(System.currentTimeMillis())

            CloudSyncOutcome.Synced(
                mergedFromCloud = mergeSummary,
                uploadedStatements = mergedSnapshot.statements.size,
                uploadedTransactions = mergedSnapshot.transactions.size,
                payloadBytes = payload.size,
                encrypted = !activePassphrase.isNullOrBlank()
            )
        } catch (e: Exception) {
            CloudSyncOutcome.Error(e.localizedMessage ?: "Google Drive cloud sync failed")
        }
    }

    /**
     * Safely adds, rotates, or removes the optional AES-256-GCM encryption passphrase.
     * If a silent Drive token is provided, pulls & merges the remote snapshot using the PREVIOUS
     * passphrase first, updates the local Keystore passphrase, and re-uploads re-encoded bytes so
     * the user can never lock themselves out of an existing encrypted Drive backup.
     */
    suspend fun updateCloudEncryptionPassphrase(
        newPassphrase: String?,
        silentDriveAccessToken: String?
    ): CloudSyncOutcome? = withContext(Dispatchers.IO) {
        val cleanNew = newPassphrase?.trim()?.takeIf { it.isNotBlank() }
        val oldPassphrase = passwordVault.getCloudSyncPassphrase()

        if (silentDriveAccessToken.isNullOrBlank()) {
            passwordVault.saveCloudSyncPassphrase(cleanNew)
            userPreferences.setCloudSyncEncrypted(cleanNew != null)
            return@withContext null
        }

        try {
            val remoteMeta = driveClient.findSnapshotFile(silentDriveAccessToken)
            var mergeSummary = CloudMergeSummary(0, 0, 0, 0)
            if (remoteMeta != null) {
                val remoteBytes = driveClient.downloadSnapshotBytes(silentDriveAccessToken, remoteMeta.id)
                when (val decoded = CloudSnapshotCodec.decode(remoteBytes, oldPassphrase)) {
                    is CloudDecodeResult.Success -> {
                        mergeSummary = mergeRemoteSnapshot(decoded.snapshot)
                    }
                    CloudDecodeResult.PassphraseRequired -> {
                        return@withContext CloudSyncOutcome.PassphraseRequired(wrongPreviousPassphrase = false)
                    }
                    CloudDecodeResult.WrongPassphrase -> {
                        return@withContext CloudSyncOutcome.PassphraseRequired(wrongPreviousPassphrase = true)
                    }
                    is CloudDecodeResult.InvalidFormat -> {
                        return@withContext CloudSyncOutcome.Error(decoded.reason)
                    }
                }
            }

            passwordVault.saveCloudSyncPassphrase(cleanNew)
            userPreferences.setCloudSyncEncrypted(cleanNew != null)

            val mergedSnapshot = exportSanitizedSnapshot()
            val payload = CloudSnapshotCodec.encode(mergedSnapshot, cleanNew)
            driveClient.uploadSnapshotBytes(
                accessToken = silentDriveAccessToken,
                existingFileId = remoteMeta?.id,
                payloadBytes = payload
            )
            userPreferences.updateLastCloudSync(System.currentTimeMillis())

            CloudSyncOutcome.Synced(
                mergedFromCloud = mergeSummary,
                uploadedStatements = mergedSnapshot.statements.size,
                uploadedTransactions = mergedSnapshot.transactions.size,
                payloadBytes = payload.size,
                encrypted = cleanNew != null
            )
        } catch (e: Exception) {
            passwordVault.saveCloudSyncPassphrase(cleanNew)
            userPreferences.setCloudSyncEncrypted(cleanNew != null)
            CloudSyncOutcome.Error(
                "Passphrase updated locally, but Drive re-upload failed: ${e.localizedMessage ?: "Try Sync Drive"}"
            )
        }
    }

    /**
     * Exports the exact same strictly-sanitized snapshot to a local file via Android SAF
     * (useful as an offline backup or transferring to a non-Play AOSP Android Studio Emulator).
     */
    suspend fun exportToLocalUri(
        uri: Uri,
        overridePassphrase: String? = null
    ): CloudSyncOutcome = withContext(Dispatchers.IO) {
        try {
            val activePassphrase = overridePassphrase?.takeIf { it.isNotBlank() }
                ?: passwordVault.getCloudSyncPassphrase()
            val snapshot = exportSanitizedSnapshot()
            val payload = CloudSnapshotCodec.encode(snapshot, activePassphrase)

            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(payload)
                out.flush()
            } ?: return@withContext CloudSyncOutcome.Error("Unable to write to selected file")

            CloudSyncOutcome.ExportedLocal(
                statementsCount = snapshot.statements.size,
                transactionsCount = snapshot.transactions.size,
                payloadBytes = payload.size,
                encrypted = !activePassphrase.isNullOrBlank()
            )
        } catch (e: Exception) {
            CloudSyncOutcome.Error(e.localizedMessage ?: "Failed to export backup file")
        }
    }

    suspend fun importFromLocalUri(
        uri: Uri,
        overridePassphrase: String? = null
    ): CloudSyncOutcome = withContext(Dispatchers.IO) {
        try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext CloudSyncOutcome.Error("Unable to read selected backup file")

            val activePassphrase = overridePassphrase?.takeIf { it.isNotBlank() }
                ?: passwordVault.getCloudSyncPassphrase()

            when (val decoded = CloudSnapshotCodec.decode(bytes, activePassphrase)) {
                is CloudDecodeResult.Success -> {
                    val summary = mergeRemoteSnapshot(decoded.snapshot)
                    CloudSyncOutcome.ImportedLocal(summary, wasEncrypted = decoded.wasEncrypted)
                }
                CloudDecodeResult.PassphraseRequired -> {
                    CloudSyncOutcome.PassphraseRequired(wrongPreviousPassphrase = false)
                }
                CloudDecodeResult.WrongPassphrase -> {
                    CloudSyncOutcome.PassphraseRequired(wrongPreviousPassphrase = true)
                }
                is CloudDecodeResult.InvalidFormat -> {
                    CloudSyncOutcome.Error(decoded.reason)
                }
            }
        } catch (e: Exception) {
            CloudSyncOutcome.Error(e.localizedMessage ?: "Failed to import backup file")
        }
    }

    suspend fun exportSanitizedSnapshot(): FinpaCloudSnapshot = withContext(Dispatchers.IO) {
        // Ensure every existing card has a persistent syncId and every Gmail statement has its SHA-256 hash
        val rawCards = db.creditCardDao().getAll()
        val cardsWithSyncIds = rawCards.map { card ->
            if (card.syncId.isBlank()) {
                val updated = card.copy(syncId = UUID.randomUUID().toString())
                db.creditCardDao().update(updated)
                updated
            } else card
        }

        val rawStatements = db.statementDao().getAll()
        val statementsWithHashes = rawStatements.map { stmt ->
            if (stmt.gmailMessageIdHash.isBlank() &&
                stmt.gmailMessageId.isNotBlank() &&
                !stmt.gmailMessageId.startsWith("manual_") &&
                !stmt.gmailMessageId.startsWith("cloud_")
            ) {
                val updated = stmt.copy(gmailMessageIdHash = CloudSnapshotSanitizer.sha256Hex(stmt.gmailMessageId))
                db.statementDao().update(updated)
                updated
            } else stmt
        }

        val categories = db.categoryDao().getAll()
        val rules = db.merchantRuleDao().getAll()
        val transactions = db.transactionDao().getAll()
        val settings = userPreferences.getSettings()
        val profile = passwordVault.getUserProfile()

        buildSanitizedSnapshot(
            settings = settings,
            profile = profile,
            categories = categories,
            rules = rules,
            cards = cardsWithSyncIds,
            statements = statementsWithHashes,
            transactions = transactions
        )
    }

    suspend fun mergeRemoteSnapshot(remote: FinpaCloudSnapshot): CloudMergeSummary = withContext(Dispatchers.IO) {
        val localStatementsBefore = db.statementDao().getAll().size
        val localTxsBefore = db.transactionDao().getAll().size
        val isFreshLocalDevice = localStatementsBefore == 0 && localTxsBefore == 0

        var cardsRestored = 0
        var statementsRestored = 0
        var transactionsRestored = 0
        var rulesRestored = 0

        db.withTransaction {
            // 1. Ensure default + custom categories exist
            if (db.categoryDao().getAll().isEmpty()) {
                db.categoryDao().insertAll(FinpaDatabase.DEFAULT_CATEGORIES)
            }
            for (cat in remote.categories) {
                if (db.categoryDao().findByName(cat.name) == null) {
                    db.categoryDao().insert(
                        CategoryEntity(
                            name = cat.name,
                            iconName = cat.iconName,
                            colorHex = cat.colorHex,
                            isSystem = cat.isSystem
                        )
                    )
                }
            }
            val categoryByName = db.categoryDao().getAll().associateBy { it.name.lowercase(Locale.ROOT) }
            val fallbackCategoryId = categoryByName["other"]?.id ?: categoryByName.values.firstOrNull()?.id ?: 1L

            // 2. Merge learned merchant rules
            val existingRules = db.merchantRuleDao().getAll().associateBy { it.merchantPattern.lowercase(Locale.ROOT) }
            for (rule in remote.merchantRules) {
                val pat = rule.merchantPattern.trim().lowercase(Locale.ROOT)
                val catId = categoryByName[rule.categoryName.lowercase(Locale.ROOT)]?.id ?: continue
                if (pat.length >= 2 && !existingRules.containsKey(pat)) {
                    db.merchantRuleDao().upsert(
                        MerchantRuleEntity(
                            merchantPattern = pat,
                            categoryId = catId,
                            isUserOverride = true
                        )
                    )
                    rulesRestored++
                }
            }

            // 3. Merge cards by syncId, fallback to (issuer, sanitized display name)
            val cardSyncIdToLocalId = mutableMapOf<String, Long>()
            val existingCards = db.creditCardDao().getAll().toMutableList()

            for (rc in remote.cards) {
                val issuer = runCatching { BankIssuer.valueOf(rc.issuer) }.getOrDefault(BankIssuer.OTHER)
                val matched = existingCards.firstOrNull { it.syncId.isNotBlank() && it.syncId == rc.syncId }
                    ?: existingCards.firstOrNull { existing ->
                        existing.issuer == issuer &&
                            CloudSnapshotSanitizer.sanitizeCardDisplayName(existing.cardName, existing.bankName)
                                .equals(rc.cardDisplayName, ignoreCase = true)
                    }

                if (matched != null) {
                    if (matched.syncId.isBlank()) {
                        val updated = matched.copy(syncId = rc.syncId)
                        db.creditCardDao().update(updated)
                        existingCards[existingCards.indexOf(matched)] = updated
                    }
                    cardSyncIdToLocalId[rc.syncId] = matched.id
                } else {
                    val newCard = CreditCardEntity(
                        bankName = rc.bankName,
                        issuer = issuer,
                        cardName = rc.cardDisplayName,
                        last4Digits = "",
                        isUserRegistered = rc.isUserRegistered,
                        syncId = rc.syncId
                    )
                    val id = db.creditCardDao().insert(newCard)
                    val saved = newCard.copy(id = id)
                    existingCards.add(saved)
                    cardSyncIdToLocalId[rc.syncId] = id
                    cardsRestored++
                }
            }

            // 4. Merge parsed statements (never overwriting local cachedPdfPath; newer updatedAt wins for Paid/manual edits)
            val stmtSyncIdToLocalId = mutableMapOf<String, Long>()
            for (rs in remote.statements) {
                val localCardId = cardSyncIdToLocalId[rs.cardSyncId] ?: continue

                val existingStmt = rs.gmailMessageIdHash.takeIf { it.isNotBlank() }
                    ?.let { db.statementDao().findByGmailMessageIdHash(it) }
                    ?: rs.pdfContentHash.takeIf { it.isNotBlank() }
                        ?.let { db.statementDao().findByPdfContentHash(it) }
                    ?: db.statementDao().findByGmailMessageId("cloud_${rs.statementSyncId}")
                    ?: db.statementDao().findByCardAndMonth(localCardId, rs.statementMonth)

                val recStatus = runCatching { ReconciliationStatus.valueOf(rs.reconciliationStatus) }
                    .getOrDefault(ReconciliationStatus.UNVERIFIED)

                if (existingStmt != null) {
                    val useRemote = rs.updatedAt > existingStmt.updatedAt
                    val merged = existingStmt.copy(
                        gmailMessageIdHash = existingStmt.gmailMessageIdHash.ifBlank { rs.gmailMessageIdHash },
                        pdfContentHash = existingStmt.pdfContentHash.ifBlank { rs.pdfContentHash },
                        totalDuePaise = if (useRemote) rs.totalDuePaise else existingStmt.totalDuePaise,
                        minimumDuePaise = if (useRemote) rs.minimumDuePaise else existingStmt.minimumDuePaise,
                        isPaid = if (useRemote) rs.isPaid else (existingStmt.isPaid || rs.isPaid),
                        paidDateMillis = if (useRemote) rs.paidDateMillis else (existingStmt.paidDateMillis ?: rs.paidDateMillis),
                        openingBalancePaise = if (existingStmt.openingBalancePaise == 0L) rs.openingBalancePaise else existingStmt.openingBalancePaise,
                        paymentsCreditsPaise = if (existingStmt.paymentsCreditsPaise == 0L) rs.paymentsCreditsPaise else existingStmt.paymentsCreditsPaise,
                        purchasesDebitsPaise = if (existingStmt.purchasesDebitsPaise == 0L) rs.purchasesDebitsPaise else existingStmt.purchasesDebitsPaise,
                        feesChargesPaise = if (existingStmt.feesChargesPaise == 0L) rs.feesChargesPaise else existingStmt.feesChargesPaise,
                        creditLimitPaise = if (existingStmt.creditLimitPaise == 0L) rs.creditLimitPaise else existingStmt.creditLimitPaise,
                        availableLimitPaise = if (existingStmt.availableLimitPaise == 0L) rs.availableLimitPaise else existingStmt.availableLimitPaise,
                        reconciliationDeltaPaise = if (useRemote) rs.reconciliationDeltaPaise else existingStmt.reconciliationDeltaPaise,
                        reconciliationStatus = if (useRemote) recStatus else existingStmt.reconciliationStatus,
                        updatedAt = maxOf(existingStmt.updatedAt, rs.updatedAt)
                    )
                    db.statementDao().update(merged)
                    stmtSyncIdToLocalId[rs.statementSyncId] = existingStmt.id
                } else {
                    val insertedId = db.statementDao().upsert(
                        CreditCardStatementEntity(
                            cardId = localCardId,
                            gmailMessageId = "cloud_${rs.statementSyncId}",
                            gmailMessageIdHash = rs.gmailMessageIdHash,
                            statementMonth = rs.statementMonth,
                            statementDateMillis = rs.statementDateMillis,
                            dueDateMillis = rs.dueDateMillis,
                            totalDuePaise = rs.totalDuePaise,
                            minimumDuePaise = rs.minimumDuePaise,
                            openingBalancePaise = rs.openingBalancePaise,
                            paymentsCreditsPaise = rs.paymentsCreditsPaise,
                            purchasesDebitsPaise = rs.purchasesDebitsPaise,
                            feesChargesPaise = rs.feesChargesPaise,
                            creditLimitPaise = rs.creditLimitPaise,
                            availableLimitPaise = rs.availableLimitPaise,
                            billingPeriodStartMillis = rs.billingPeriodStartMillis,
                            billingPeriodEndMillis = rs.billingPeriodEndMillis,
                            pdfContentHash = rs.pdfContentHash,
                            reconciliationDeltaPaise = rs.reconciliationDeltaPaise,
                            reconciliationStatus = recStatus,
                            parserStrategy = rs.parserStrategy,
                            diagnosticsSnippet = "",
                            status = StatementStatus.PARSED,
                            isPaid = rs.isPaid,
                            paidDateMillis = rs.paidDateMillis,
                            cachedPdfPath = "",
                            updatedAt = rs.updatedAt
                        )
                    )
                    stmtSyncIdToLocalId[rs.statementSyncId] = insertedId
                    statementsRestored++
                }
            }

            // 5. Merge sanitized transactions by unique dedupHash
            val cardBankByLocalId = db.creditCardDao().getAll().associateBy({ it.id }, { it.bankName })
            for (rt in remote.transactions) {
                val existingTx = db.transactionDao().findByDedupHash(rt.dedupHash)
                val catId = categoryByName[rt.categoryName.lowercase(Locale.ROOT)]?.id ?: fallbackCategoryId
                val localCardId = rt.cardSyncId?.let { cardSyncIdToLocalId[it] }
                val localStmtId = rt.statementSyncId?.let { stmtSyncIdToLocalId[it] }

                if (existingTx != null) {
                    val needsUpdate = existingTx.isSuperseded != (existingTx.isSuperseded || rt.isSuperseded) ||
                        (existingTx.categoryId == fallbackCategoryId && catId != fallbackCategoryId)
                    if (needsUpdate) {
                        db.transactionDao().update(
                            existingTx.copy(
                                isSuperseded = existingTx.isSuperseded || rt.isSuperseded,
                                categoryId = if (existingTx.categoryId == fallbackCategoryId) catId else existingTx.categoryId
                            )
                        )
                    }
                } else {
                    val track = runCatching { TransactionTrack.valueOf(rt.track) }.getOrDefault(TransactionTrack.CREDIT_CARD)
                    val source = runCatching { TransactionSource.valueOf(rt.source) }.getOrDefault(TransactionSource.CC_PDF)
                    val mode = runCatching { PaymentMode.valueOf(rt.paymentMode) }.getOrDefault(PaymentMode.CREDIT_CARD)
                    val expType = runCatching { ExpenseType.valueOf(rt.expenseType) }.getOrDefault(ExpenseType.PURCHASE)
                    val dir = runCatching { TransactionDirection.valueOf(rt.direction) }.getOrDefault(TransactionDirection.DEBIT)

                    val rowId = db.transactionDao().insertIgnore(
                        TransactionEntity(
                            track = track,
                            source = source,
                            statementId = localStmtId,
                            cardId = localCardId,
                            isSuperseded = rt.isSuperseded,
                            bankName = localCardId?.let { cardBankByLocalId[it] }.orEmpty(),
                            accountLast4 = "",
                            paymentMode = mode,
                            expenseType = expType,
                            direction = dir,
                            amountPaise = rt.amountPaise,
                            merchantRaw = rt.merchantDisplay,
                            merchantNormalized = rt.merchantDisplay,
                            categoryId = catId,
                            transactionDateMillis = rt.transactionDateMillis,
                            statementMonth = rt.statementMonth,
                            referenceNumber = "",
                            dedupHash = rt.dedupHash,
                            notes = rt.notes,
                            rawSnippet = ""
                        )
                    )
                    if (rowId != -1L) transactionsRestored++
                }
            }
        }

        // 6. On a freshly reset / empty device (or emulator), restore sync start date & cursors
        //    so subsequent Gmail/SMS sync only fetches NEW items without re-reading history!
        val currentSettings = userPreferences.getSettings()
        if (isFreshLocalDevice && remote.syncStartDateIso.isNotBlank()) {
            userPreferences.setSyncStartDateIso(remote.syncStartDateIso)
        }
        if (remote.lastGmailSyncMillis > currentSettings.lastGmailSyncMillis) {
            userPreferences.updateLastGmailSync(remote.lastGmailSyncMillis)
        }
        if (remote.lastSmsSyncMillis > currentSettings.lastSmsSyncMillis) {
            userPreferences.updateLastSmsSync(remote.lastSmsSyncMillis)
        }

        CloudMergeSummary(
            cardsRestored = cardsRestored,
            statementsRestored = statementsRestored,
            transactionsRestored = transactionsRestored,
            rulesRestored = rulesRestored
        )
    }

    companion object {
        /**
         * Pure-Kotlin snapshot builder (100% unit-testable for strict zero-PII assertions!).
         */
        fun buildSanitizedSnapshot(
            settings: SyncSettings,
            profile: UserPasswordProfile,
            categories: List<CategoryEntity>,
            rules: List<MerchantRuleEntity>,
            cards: List<CreditCardEntity>,
            statements: List<CreditCardStatementEntity>,
            transactions: List<TransactionEntity>
        ): FinpaCloudSnapshot {
            val categoryById = categories.associateBy { it.id }
            val cardSyncById = cards.associate { card ->
                val sid = card.syncId.ifBlank {
                    CloudSnapshotSanitizer.sha256Hex("${card.issuer.name}|${card.id}").take(24)
                }
                card.id to sid
            }

            val cloudCategories = categories.map { c ->
                CloudCategoryDto(
                    name = c.name,
                    iconName = c.iconName,
                    colorHex = c.colorHex,
                    isSystem = c.isSystem
                )
            }

            val cloudRules = rules.mapNotNull { r ->
                val catName = categoryById[r.categoryId]?.name ?: return@mapNotNull null
                val safePattern = CloudSnapshotSanitizer.sanitizeRulePatternForCloud(r.merchantPattern, profile)
                if (safePattern.isBlank()) return@mapNotNull null
                CloudMerchantRuleDto(merchantPattern = safePattern, categoryName = catName)
            }

            val cloudCards = cards.map { card ->
                CloudCardDto(
                    syncId = cardSyncById.getValue(card.id),
                    issuer = card.issuer.name,
                    bankName = card.bankName,
                    cardDisplayName = CloudSnapshotSanitizer.sanitizeCardDisplayName(card.cardName, card.bankName),
                    isUserRegistered = card.isUserRegistered
                )
            }

            // Only export PARSED statements (never locked/failed/unverified PDFs)
            val parsedStatements = statements.filter { it.status == StatementStatus.PARSED }
            val stmtSyncIdById = mutableMapOf<Long, String>()

            val cloudStatements = parsedStatements.mapNotNull { s ->
                val cardSyncId = cardSyncById[s.cardId] ?: return@mapNotNull null
                val gmailHash = when {
                    s.gmailMessageIdHash.isNotBlank() -> s.gmailMessageIdHash
                    s.gmailMessageId.isNotBlank() &&
                        !s.gmailMessageId.startsWith("manual_") &&
                        !s.gmailMessageId.startsWith("cloud_") ->
                        CloudSnapshotSanitizer.sha256Hex(s.gmailMessageId)
                    else -> ""
                }
                val statementSyncId = when {
                    gmailHash.isNotBlank() -> gmailHash
                    s.pdfContentHash.isNotBlank() -> s.pdfContentHash
                    s.gmailMessageId.startsWith("cloud_") -> s.gmailMessageId.removePrefix("cloud_")
                    else -> CloudSnapshotSanitizer.sha256Hex("$cardSyncId|${s.statementMonth}|${s.totalDuePaise}")
                }
                stmtSyncIdById[s.id] = statementSyncId

                CloudStatementDto(
                    statementSyncId = statementSyncId,
                    gmailMessageIdHash = gmailHash,
                    pdfContentHash = s.pdfContentHash,
                    cardSyncId = cardSyncId,
                    statementMonth = s.statementMonth,
                    statementDateMillis = s.statementDateMillis,
                    dueDateMillis = s.dueDateMillis,
                    billingPeriodStartMillis = s.billingPeriodStartMillis,
                    billingPeriodEndMillis = s.billingPeriodEndMillis,
                    totalDuePaise = s.totalDuePaise,
                    minimumDuePaise = s.minimumDuePaise,
                    openingBalancePaise = s.openingBalancePaise,
                    paymentsCreditsPaise = s.paymentsCreditsPaise,
                    purchasesDebitsPaise = s.purchasesDebitsPaise,
                    feesChargesPaise = s.feesChargesPaise,
                    creditLimitPaise = s.creditLimitPaise,
                    availableLimitPaise = s.availableLimitPaise,
                    reconciliationDeltaPaise = s.reconciliationDeltaPaise,
                    reconciliationStatus = s.reconciliationStatus.name,
                    parserStrategy = s.parserStrategy,
                    isPaid = s.isPaid,
                    paidDateMillis = s.paidDateMillis,
                    updatedAt = s.updatedAt
                )
            }

            val cloudTransactions = transactions.map { tx ->
                CloudTransactionDto(
                    dedupHash = tx.dedupHash,
                    statementSyncId = tx.statementId?.let { stmtSyncIdById[it] },
                    cardSyncId = tx.cardId?.let { cardSyncById[it] },
                    track = tx.track.name,
                    source = tx.source.name,
                    paymentMode = tx.paymentMode.name,
                    expenseType = tx.expenseType.name,
                    direction = tx.direction.name,
                    amountPaise = tx.amountPaise,
                    merchantDisplay = CloudSnapshotSanitizer.sanitizeMerchantForCloud(tx.merchantNormalized, profile),
                    categoryName = categoryById[tx.categoryId]?.name ?: "Other",
                    transactionDateMillis = tx.transactionDateMillis,
                    statementMonth = tx.statementMonth,
                    isSuperseded = tx.isSuperseded,
                    notes = CloudSnapshotSanitizer.sanitizeNotesForCloud(tx.notes)
                )
            }

            return FinpaCloudSnapshot(
                schemaVersion = FinpaCloudSnapshot.CURRENT_SCHEMA_VERSION,
                exportedAtMillis = System.currentTimeMillis(),
                syncStartDateIso = settings.syncStartDateIso,
                lastGmailSyncMillis = settings.lastGmailSyncMillis,
                lastSmsSyncMillis = settings.lastSmsSyncMillis,
                categories = cloudCategories,
                merchantRules = cloudRules,
                cards = cloudCards,
                statements = cloudStatements,
                transactions = cloudTransactions
            )
        }
    }
}
