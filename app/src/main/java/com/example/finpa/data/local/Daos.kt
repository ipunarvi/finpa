package com.example.finpa.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.finpa.domain.model.BankIssuer
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.PaymentMode
import com.example.finpa.domain.model.ReconciliationStatus
import com.example.finpa.domain.model.StatementStatus
import com.example.finpa.domain.model.TransactionDirection
import com.example.finpa.domain.model.TransactionSource
import com.example.finpa.domain.model.TransactionTrack
import kotlinx.coroutines.flow.Flow

data class CategorySpendProjection(
    val categoryId: Long,
    val categoryName: String,
    val colorHex: Long,
    val iconName: String,
    val totalPaise: Long,
    val txCount: Int
)

data class ModeSpendProjection(
    val paymentMode: PaymentMode,
    val totalPaise: Long,
    val txCount: Int
)

data class ExpenseTypeSpendProjection(
    val expenseType: ExpenseType,
    val totalPaise: Long,
    val txCount: Int
)

data class CardSpendProjection(
    val cardId: Long,
    val cardName: String,
    val bankName: String,
    val last4Digits: String,
    val totalPaise: Long,
    val txCount: Int
)

data class MonthlyTotalProjection(
    val statementMonth: String,
    val totalPaise: Long
)

data class StatementWithCard(
    val statementId: Long,
    val cardId: Long,
    val bankName: String,
    val issuer: BankIssuer,
    val cardName: String,
    val last4Digits: String,
    val statementMonth: String,
    val statementDateMillis: Long,
    val dueDateMillis: Long,
    val totalDuePaise: Long,
    val minimumDuePaise: Long,
    val openingBalancePaise: Long = 0L,
    val paymentsCreditsPaise: Long = 0L,
    val purchasesDebitsPaise: Long = 0L,
    val feesChargesPaise: Long = 0L,
    val creditLimitPaise: Long = 0L,
    val availableLimitPaise: Long = 0L,
    val billingPeriodStartMillis: Long = 0L,
    val billingPeriodEndMillis: Long = 0L,
    val reconciliationDeltaPaise: Long = 0L,
    val reconciliationStatus: ReconciliationStatus = ReconciliationStatus.UNVERIFIED,
    val parserStrategy: String = "",
    val diagnosticsSnippet: String = "",
    val status: StatementStatus,
    val isPaid: Boolean,
    val paidDateMillis: Long?,
    val passwordHintSnippet: String,
    val emailSubject: String,
    val cachedPdfPath: String,
    val errorMessage: String?
)

data class TransactionWithDetails(
    val id: Long,
    val track: TransactionTrack,
    val source: TransactionSource = TransactionSource.CC_PDF,
    val statementId: Long? = null,
    val cardId: Long?,
    val cardName: String?,
    val bankName: String,
    val accountLast4: String,
    val paymentMode: PaymentMode,
    val expenseType: ExpenseType,
    val direction: TransactionDirection,
    val amountPaise: Long,
    val merchantRaw: String,
    val merchantNormalized: String,
    val categoryId: Long,
    val categoryName: String,
    val categoryColorHex: Long,
    val categoryIconName: String,
    val transactionDateMillis: Long,
    val statementMonth: String,
    val referenceNumber: String,
    val notes: String
)

@Dao
interface CreditCardDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(card: CreditCardEntity): Long

    @Update
    suspend fun update(card: CreditCardEntity)

    @Delete
    suspend fun delete(card: CreditCardEntity)

    @Query("SELECT * FROM credit_cards ORDER BY bankName ASC, cardName ASC")
    fun observeAll(): Flow<List<CreditCardEntity>>

    @Query("SELECT * FROM credit_cards ORDER BY bankName ASC, cardName ASC")
    suspend fun getAll(): List<CreditCardEntity>

    @Query("SELECT * FROM credit_cards WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CreditCardEntity?

    @Query("SELECT * FROM credit_cards WHERE issuer = :issuer AND last4Digits = :last4 LIMIT 1")
    suspend fun findByIssuerAndLast4(issuer: BankIssuer, last4: String): CreditCardEntity?

    @Query("SELECT * FROM credit_cards WHERE issuer = :issuer AND cardName = :cardName LIMIT 1")
    suspend fun findByIssuerAndName(issuer: BankIssuer, cardName: String): CreditCardEntity?

    @Query("SELECT * FROM credit_cards WHERE syncId = :syncId AND syncId != '' LIMIT 1")
    suspend fun findBySyncId(syncId: String): CreditCardEntity?

    @Query("SELECT * FROM credit_cards WHERE isUserRegistered = 1 ORDER BY bankName ASC, cardName ASC")
    suspend fun getRegisteredCards(): List<CreditCardEntity>

    @Query("DELETE FROM credit_cards WHERE isUserRegistered = 0")
    suspend fun deleteUnregisteredCards()
}

@Dao
interface StatementDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(statement: CreditCardStatementEntity): Long

    @Update
    suspend fun update(statement: CreditCardStatementEntity)

    @Query("SELECT * FROM credit_card_statements WHERE gmailMessageId = :gmailMessageId LIMIT 1")
    suspend fun findByGmailMessageId(gmailMessageId: String): CreditCardStatementEntity?

    @Query("SELECT * FROM credit_card_statements WHERE gmailMessageIdHash = :hash AND gmailMessageIdHash != '' LIMIT 1")
    suspend fun findByGmailMessageIdHash(hash: String): CreditCardStatementEntity?

    @Query("SELECT * FROM credit_card_statements ORDER BY statementMonth DESC, id DESC")
    suspend fun getAll(): List<CreditCardStatementEntity>

    @Query("SELECT * FROM credit_card_statements WHERE pdfContentHash = :pdfContentHash AND pdfContentHash != '' LIMIT 1")
    suspend fun findByPdfContentHash(pdfContentHash: String): CreditCardStatementEntity?

    @Query("SELECT * FROM credit_card_statements WHERE cardId = :cardId AND statementMonth = :statementMonth LIMIT 1")
    suspend fun findByCardAndMonth(cardId: Long, statementMonth: String): CreditCardStatementEntity?

    @Query("SELECT * FROM credit_card_statements WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CreditCardStatementEntity?

    @Query("SELECT * FROM credit_card_statements WHERE status = :status")
    suspend fun getByStatus(status: StatementStatus): List<CreditCardStatementEntity>

    @Query(
        """
        SELECT s.id AS statementId, s.cardId, c.bankName, c.issuer, c.cardName, c.last4Digits,
               s.statementMonth, s.statementDateMillis, s.dueDateMillis, s.totalDuePaise,
               s.minimumDuePaise, s.openingBalancePaise, s.paymentsCreditsPaise,
               s.purchasesDebitsPaise, s.feesChargesPaise, s.creditLimitPaise, s.availableLimitPaise,
               s.billingPeriodStartMillis, s.billingPeriodEndMillis,
               s.reconciliationDeltaPaise, s.reconciliationStatus, s.parserStrategy, s.diagnosticsSnippet,
               s.status, s.isPaid, s.paidDateMillis, s.passwordHintSnippet,
               s.emailSubject, s.cachedPdfPath, s.errorMessage
        FROM credit_card_statements s
        INNER JOIN credit_cards c ON c.id = s.cardId
        WHERE s.id = :statementId
        LIMIT 1
        """
    )
    fun observeByIdWithCard(statementId: Long): Flow<StatementWithCard?>

    @Query(
        """
        SELECT s.id AS statementId, s.cardId, c.bankName, c.issuer, c.cardName, c.last4Digits,
               s.statementMonth, s.statementDateMillis, s.dueDateMillis, s.totalDuePaise,
               s.minimumDuePaise, s.openingBalancePaise, s.paymentsCreditsPaise,
               s.purchasesDebitsPaise, s.feesChargesPaise, s.creditLimitPaise, s.availableLimitPaise,
               s.billingPeriodStartMillis, s.billingPeriodEndMillis,
               s.reconciliationDeltaPaise, s.reconciliationStatus, s.parserStrategy, s.diagnosticsSnippet,
               s.status, s.isPaid, s.paidDateMillis, s.passwordHintSnippet,
               s.emailSubject, s.cachedPdfPath, s.errorMessage
        FROM credit_card_statements s
        INNER JOIN credit_cards c ON c.id = s.cardId
        WHERE s.statementMonth = :month
        ORDER BY CASE WHEN s.dueDateMillis > 0 THEN s.dueDateMillis ELSE 9223372036854775807 END ASC, c.cardName ASC
        """
    )
    fun observeStatementsForMonth(month: String): Flow<List<StatementWithCard>>

    @Query(
        """
        SELECT s.id AS statementId, s.cardId, c.bankName, c.issuer, c.cardName, c.last4Digits,
               s.statementMonth, s.statementDateMillis, s.dueDateMillis, s.totalDuePaise,
               s.minimumDuePaise, s.openingBalancePaise, s.paymentsCreditsPaise,
               s.purchasesDebitsPaise, s.feesChargesPaise, s.creditLimitPaise, s.availableLimitPaise,
               s.billingPeriodStartMillis, s.billingPeriodEndMillis,
               s.reconciliationDeltaPaise, s.reconciliationStatus, s.parserStrategy, s.diagnosticsSnippet,
               s.status, s.isPaid, s.paidDateMillis, s.passwordHintSnippet,
               s.emailSubject, s.cachedPdfPath, s.errorMessage
        FROM credit_card_statements s
        INNER JOIN credit_cards c ON c.id = s.cardId
        WHERE s.status = 'NEEDS_PASSWORD'
        ORDER BY s.updatedAt DESC
        """
    )
    fun observeStatementsNeedingPassword(): Flow<List<StatementWithCard>>

    @Query(
        """
        SELECT s.id AS statementId, s.cardId, c.bankName, c.issuer, c.cardName, c.last4Digits,
               s.statementMonth, s.statementDateMillis, s.dueDateMillis, s.totalDuePaise,
               s.minimumDuePaise, s.openingBalancePaise, s.paymentsCreditsPaise,
               s.purchasesDebitsPaise, s.feesChargesPaise, s.creditLimitPaise, s.availableLimitPaise,
               s.billingPeriodStartMillis, s.billingPeriodEndMillis,
               s.reconciliationDeltaPaise, s.reconciliationStatus, s.parserStrategy, s.diagnosticsSnippet,
               s.status, s.isPaid, s.paidDateMillis, s.passwordHintSnippet,
               s.emailSubject, s.cachedPdfPath, s.errorMessage
        FROM credit_card_statements s
        INNER JOIN credit_cards c ON c.id = s.cardId
        WHERE s.isPaid = 0 AND s.status = 'PARSED' AND s.totalDuePaise > 0
        ORDER BY CASE WHEN s.dueDateMillis > 0 THEN s.dueDateMillis ELSE 9223372036854775807 END ASC
        """
    )
    fun observeUnpaidStatements(): Flow<List<StatementWithCard>>

    @Query("UPDATE credit_card_statements SET isPaid = :isPaid, paidDateMillis = :paidDateMillis, updatedAt = :updatedAt WHERE id = :statementId")
    suspend fun updatePaidStatus(statementId: Long, isPaid: Boolean, paidDateMillis: Long?, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE credit_card_statements SET totalDuePaise = :totalDuePaise, minimumDuePaise = :minimumDuePaise, updatedAt = :updatedAt WHERE id = :statementId")
    suspend fun updateAmounts(statementId: Long, totalDuePaise: Long, minimumDuePaise: Long, updatedAt: Long = System.currentTimeMillis())

    @Query(
        """
        SELECT * FROM credit_card_statements
        WHERE cardId = :cardId AND isPaid = 0 AND status = 'PARSED'
        ORDER BY dueDateMillis ASC LIMIT 1
        """
    )
    suspend fun findOldestUnpaidForCard(cardId: Long): CreditCardStatementEntity?

    @Query("DELETE FROM credit_card_statements")
    suspend fun deleteAllStatements()

    @Query("DELETE FROM credit_card_statements WHERE id = :statementId")
    suspend fun deleteById(statementId: Long)

    @Query("SELECT * FROM credit_card_statements WHERE statementMonth < :minMonth")
    suspend fun getStatementsBefore(minMonth: String): List<CreditCardStatementEntity>

    @Query("DELETE FROM credit_card_statements WHERE statementMonth < :minMonth")
    suspend fun deleteStatementsBefore(minMonth: String)

    @Query(
        """
        SELECT COALESCE(SUM(totalDuePaise), 0)
        FROM credit_card_statements
        WHERE statementMonth = :month AND status = 'PARSED'
        """
    )
    fun observeTotalDueForMonth(month: String): Flow<Long>

    @Query(
        """
        SELECT COALESCE(SUM(totalDuePaise), 0)
        FROM credit_card_statements
        WHERE statementMonth = :month AND status = 'PARSED' AND isPaid = 1
        """
    )
    fun observePaidDueForMonth(month: String): Flow<Long>

    @Query(
        """
        SELECT c.id AS cardId, c.cardName, c.bankName, c.last4Digits,
               SUM(s.totalDuePaise) AS totalPaise,
               (SELECT COUNT(*) FROM transactions t
                WHERE t.cardId = c.id AND t.statementMonth = :month
                  AND t.track = 'CREDIT_CARD' AND t.isSuperseded = 0
                  AND t.direction = 'DEBIT' AND t.expenseType != 'BILL_PAYMENT') AS txCount
        FROM credit_card_statements s
        INNER JOIN credit_cards c ON c.id = s.cardId
        WHERE s.statementMonth = :month AND s.status = 'PARSED'
        GROUP BY c.id
        ORDER BY totalPaise DESC
        """
    )
    fun observeCardDueTotalsForMonth(month: String): Flow<List<CardSpendProjection>>

    @Query(
        """
        SELECT statementMonth, SUM(totalDuePaise) AS totalPaise
        FROM credit_card_statements
        WHERE status = 'PARSED'
        GROUP BY statementMonth
        ORDER BY statementMonth DESC
        LIMIT 6
        """
    )
    fun observeRecentMonthlyDueTotals(): Flow<List<MonthlyTotalProjection>>
}

@Dao
interface CategoryDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(categories: List<CategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(category: CategoryEntity): Long

    @Query("SELECT * FROM categories ORDER BY isSystem DESC, name ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY id ASC")
    suspend fun getAll(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun findByName(name: String): CategoryEntity?
}

@Dao
interface MerchantRuleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: MerchantRuleEntity): Long

    @Query("SELECT * FROM merchant_category_rules ORDER BY isUserOverride DESC, id DESC")
    suspend fun getAll(): List<MerchantRuleEntity>

    @Query("SELECT * FROM merchant_category_rules ORDER BY isUserOverride DESC, createdAt DESC")
    fun observeAll(): Flow<List<MerchantRuleEntity>>

    @Delete
    suspend fun delete(rule: MerchantRuleEntity)
}

@Dao
interface TransactionDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(tx: TransactionEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(txs: List<TransactionEntity>): List<Long>

    @Update
    suspend fun update(tx: TransactionEntity)

    @Query("SELECT * FROM transactions ORDER BY transactionDateMillis DESC, id DESC")
    suspend fun getAll(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE source = 'SMS' ORDER BY transactionDateMillis DESC, id DESC")
    suspend fun getSmsTransactions(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TransactionEntity?

    @Query("DELETE FROM transactions WHERE id = :txId")
    suspend fun deleteById(txId: Long)

    @Query("SELECT * FROM transactions WHERE dedupHash = :dedupHash LIMIT 1")
    suspend fun findByDedupHash(dedupHash: String): TransactionEntity?

    @Query("DELETE FROM transactions WHERE statementId = :statementId")
    suspend fun deleteByStatementId(statementId: Long)

    @Query("DELETE FROM transactions WHERE cardId = :cardId")
    suspend fun deleteByCardId(cardId: Long)

    @Query("DELETE FROM transactions WHERE source = 'CC_PDF'")
    suspend fun deleteAllPdfTransactions()

    @Query("DELETE FROM transactions WHERE source = 'CC_PDF' AND statementId IS NULL")
    suspend fun deleteOrphanedPdfTransactions()

    @Query("DELETE FROM transactions WHERE statementMonth < :minMonth OR (source = 'SMS' AND transactionDateMillis < :minMillis)")
    suspend fun deleteTransactionsBefore(minMonth: String, minMillis: Long)

    @Query(
        """
        SELECT t.id, t.track, t.source, t.statementId, t.cardId, c.cardName, t.bankName, t.accountLast4,
               t.paymentMode, t.expenseType, t.direction, t.amountPaise,
               t.merchantRaw, t.merchantNormalized, t.categoryId,
               cat.name AS categoryName, cat.colorHex AS categoryColorHex, cat.iconName AS categoryIconName,
               t.transactionDateMillis, t.statementMonth, t.referenceNumber, t.notes
        FROM transactions t
        INNER JOIN categories cat ON cat.id = t.categoryId
        LEFT JOIN credit_cards c ON c.id = t.cardId
        WHERE t.statementId = :statementId
        ORDER BY t.transactionDateMillis DESC, t.id DESC
        """
    )
    fun observeByStatementId(statementId: Long): Flow<List<TransactionWithDetails>>

    @Query(
        """
        SELECT t.id, t.track, t.source, t.statementId, t.cardId, c.cardName, t.bankName, t.accountLast4,
               t.paymentMode, t.expenseType, t.direction, t.amountPaise,
               t.merchantRaw, t.merchantNormalized, t.categoryId,
               cat.name AS categoryName, cat.colorHex AS categoryColorHex, cat.iconName AS categoryIconName,
               t.transactionDateMillis, t.statementMonth, t.referenceNumber, t.notes
        FROM transactions t
        INNER JOIN categories cat ON cat.id = t.categoryId
        LEFT JOIN credit_cards c ON c.id = t.cardId
        WHERE t.track = :track AND t.statementMonth = :month AND t.isSuperseded = 0
        ORDER BY t.transactionDateMillis DESC, t.id DESC
        """
    )
    fun observeByTrackAndMonth(track: TransactionTrack, month: String): Flow<List<TransactionWithDetails>>

    @Query(
        """
        SELECT t.id, t.track, t.source, t.statementId, t.cardId, c.cardName, t.bankName, t.accountLast4,
               t.paymentMode, t.expenseType, t.direction, t.amountPaise,
               t.merchantRaw, t.merchantNormalized, t.categoryId,
               cat.name AS categoryName, cat.colorHex AS categoryColorHex, cat.iconName AS categoryIconName,
               t.transactionDateMillis, t.statementMonth, t.referenceNumber, t.notes
        FROM transactions t
        INNER JOIN categories cat ON cat.id = t.categoryId
        LEFT JOIN credit_cards c ON c.id = t.cardId
        WHERE t.statementMonth = :month AND t.isSuperseded = 0
        ORDER BY t.transactionDateMillis DESC, t.id DESC
        """
    )
    fun observeAllForMonth(month: String): Flow<List<TransactionWithDetails>>

    @Query(
        """
        SELECT t.id, t.track, t.source, t.statementId, t.cardId, c.cardName, t.bankName, t.accountLast4,
               t.paymentMode, t.expenseType, t.direction, t.amountPaise,
               t.merchantRaw, t.merchantNormalized, t.categoryId,
               cat.name AS categoryName, cat.colorHex AS categoryColorHex, cat.iconName AS categoryIconName,
               t.transactionDateMillis, t.statementMonth, t.referenceNumber, t.notes
        FROM transactions t
        INNER JOIN categories cat ON cat.id = t.categoryId
        LEFT JOIN credit_cards c ON c.id = t.cardId
        WHERE t.track = 'CREDIT_CARD' AND t.source = 'SMS' AND t.isSuperseded = 0
          AND t.expenseType != 'BILL_PAYMENT'
        ORDER BY t.transactionDateMillis DESC, t.id DESC
        """
    )
    fun observeUnbilledCreditCardTransactions(): Flow<List<TransactionWithDetails>>

    @Query(
        """
        SELECT COALESCE(SUM(amountPaise), 0)
        FROM transactions
        WHERE track = 'CREDIT_CARD' AND source = 'SMS' AND isSuperseded = 0
          AND direction = 'DEBIT' AND expenseType != 'BILL_PAYMENT'
        """
    )
    fun observeAllUnbilledCreditCardTotal(): Flow<Long>

    @Query(
        """
        SELECT COALESCE(SUM(amountPaise), 0)
        FROM transactions
        WHERE track = 'CREDIT_CARD' AND source = 'SMS' AND isSuperseded = 0
          AND statementMonth = :month
          AND direction = 'DEBIT' AND expenseType != 'BILL_PAYMENT'
        """
    )
    fun observeUnbilledCreditCardTotalForMonth(month: String): Flow<Long>

    @Query(
        """
        SELECT cat.id AS categoryId, cat.name AS categoryName, cat.colorHex, cat.iconName,
               SUM(t.amountPaise) AS totalPaise, COUNT(t.id) AS txCount
        FROM transactions t
        INNER JOIN categories cat ON cat.id = t.categoryId
        WHERE t.track = :track AND t.statementMonth = :month AND t.isSuperseded = 0
          AND t.direction = 'DEBIT' AND t.expenseType != 'BILL_PAYMENT'
        GROUP BY cat.id
        ORDER BY totalPaise DESC
        """
    )
    fun observeCategoryTotals(track: TransactionTrack, month: String): Flow<List<CategorySpendProjection>>

    @Query(
        """
        SELECT cat.id AS categoryId, cat.name AS categoryName, cat.colorHex, cat.iconName,
               SUM(t.amountPaise) AS totalPaise, COUNT(t.id) AS txCount
        FROM transactions t
        INNER JOIN categories cat ON cat.id = t.categoryId
        WHERE t.statementMonth = :month AND t.isSuperseded = 0
          AND t.direction = 'DEBIT' AND t.expenseType != 'BILL_PAYMENT'
        GROUP BY cat.id
        ORDER BY totalPaise DESC
        """
    )
    fun observeCombinedCategoryTotals(month: String): Flow<List<CategorySpendProjection>>

    @Query(
        """
        SELECT t.paymentMode, SUM(t.amountPaise) AS totalPaise, COUNT(t.id) AS txCount
        FROM transactions t
        WHERE t.track = 'BANK_UPI' AND t.statementMonth = :month AND t.isSuperseded = 0
          AND t.direction = 'DEBIT' AND t.expenseType != 'BILL_PAYMENT'
        GROUP BY t.paymentMode
        ORDER BY totalPaise DESC
        """
    )
    fun observeBankModeTotals(month: String): Flow<List<ModeSpendProjection>>

    @Query(
        """
        SELECT t.expenseType, SUM(t.amountPaise) AS totalPaise, COUNT(t.id) AS txCount
        FROM transactions t
        WHERE t.track = 'CREDIT_CARD' AND t.statementMonth = :month AND t.isSuperseded = 0
        GROUP BY t.expenseType
        ORDER BY totalPaise DESC
        """
    )
    fun observeCreditCardExpenseTypeTotals(month: String): Flow<List<ExpenseTypeSpendProjection>>

    @Query(
        """
        SELECT c.id AS cardId, c.cardName, c.bankName, c.last4Digits,
               SUM(t.amountPaise) AS totalPaise, COUNT(t.id) AS txCount
        FROM transactions t
        INNER JOIN credit_cards c ON c.id = t.cardId
        WHERE t.track = 'CREDIT_CARD' AND t.statementMonth = :month AND t.isSuperseded = 0
          AND t.direction = 'DEBIT' AND t.expenseType != 'BILL_PAYMENT'
        GROUP BY c.id
        ORDER BY totalPaise DESC
        """
    )
    fun observeCardTotalsForMonth(month: String): Flow<List<CardSpendProjection>>

    @Query(
        """
        SELECT statementMonth, SUM(amountPaise) AS totalPaise
        FROM transactions
        WHERE track = :track AND isSuperseded = 0 AND direction = 'DEBIT' AND expenseType != 'BILL_PAYMENT'
        GROUP BY statementMonth
        ORDER BY statementMonth DESC
        LIMIT 6
        """
    )
    fun observeRecentMonthlyTotals(track: TransactionTrack): Flow<List<MonthlyTotalProjection>>

    @Query(
        """
        SELECT COALESCE(SUM(amountPaise), 0)
        FROM transactions
        WHERE track = :track AND statementMonth = :month AND isSuperseded = 0
          AND direction = :direction AND expenseType != 'BILL_PAYMENT'
        """
    )
    fun observeTrackTotal(
        track: TransactionTrack,
        month: String,
        direction: TransactionDirection = TransactionDirection.DEBIT
    ): Flow<Long>

    @Query("UPDATE transactions SET categoryId = :categoryId WHERE id = :txId")
    suspend fun updateCategoryForTransaction(txId: Long, categoryId: Long)

    @Query("UPDATE transactions SET categoryId = :categoryId WHERE merchantNormalized = :merchantNormalized")
    suspend fun updateCategoryForMerchant(merchantNormalized: String, categoryId: Long)

    @Query(
        """
        SELECT COUNT(*) FROM transactions
        WHERE amountPaise = :amountPaise
          AND direction = :direction
          AND transactionDateMillis BETWEEN :startMillis AND :endMillis
          AND (:accountLast4 = '' OR accountLast4 = :accountLast4)
        """
    )
    suspend fun countPotentialDuplicate(
        amountPaise: Long,
        direction: TransactionDirection,
        startMillis: Long,
        endMillis: Long,
        accountLast4: String
    ): Int

    @Query("SELECT COUNT(*) FROM transactions WHERE referenceNumber = :ref AND referenceNumber != ''")
    suspend fun countByReference(ref: String): Int

    /**
     * Finds active (un-reconciled) credit card SMS transactions within a date window
     * that could belong to the given card/issuer for SMS-to-PDF reconciliation.
     */
    @Query(
        """
        SELECT * FROM transactions
        WHERE track = 'CREDIT_CARD'
          AND source = 'SMS'
          AND isSuperseded = 0
          AND transactionDateMillis BETWEEN :startMillis AND :endMillis
          AND (
              cardId = :cardId
              OR (:last4 != '' AND accountLast4 = :last4)
              OR (cardId IS NULL AND LOWER(bankName) = LOWER(:bankName))
          )
        """
    )
    suspend fun findCandidateSmsForReconciliation(
        cardId: Long,
        last4: String,
        bankName: String,
        startMillis: Long,
        endMillis: Long
    ): List<TransactionEntity>

    /**
     * Checks whether an already-parsed CC PDF transaction covers a newly incoming CC SMS spend.
     */
    @Query(
        """
        SELECT statementId FROM transactions
        WHERE track = 'CREDIT_CARD'
          AND source = 'CC_PDF'
          AND statementId IS NOT NULL
          AND direction = :direction
          AND ABS(amountPaise - :amountPaise) <= :amountTolerancePaise
          AND transactionDateMillis BETWEEN :startMillis AND :endMillis
          AND (
              (:cardId IS NOT NULL AND cardId = :cardId)
              OR (:last4 != '' AND accountLast4 = :last4)
              OR LOWER(bankName) = LOWER(:bankName)
          )
        LIMIT 1
        """
    )
    suspend fun findMatchingPdfStatementForSms(
        cardId: Long?,
        last4: String,
        bankName: String,
        direction: TransactionDirection,
        amountPaise: Long,
        amountTolerancePaise: Long,
        startMillis: Long,
        endMillis: Long
    ): Long?

    @Query(
        """
        UPDATE transactions
        SET isSuperseded = 1, reconciledByStatementId = :statementId
        WHERE id IN (:txIds)
        """
    )
    suspend fun markReconciledByStatement(txIds: List<Long>, statementId: Long)

    @Query(
        """
        UPDATE transactions
        SET isSuperseded = 0, reconciledByStatementId = NULL
        WHERE reconciledByStatementId = :statementId
        """
    )
    suspend fun clearReconciliationForStatement(statementId: Long)
}
