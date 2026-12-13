package com.example.finpa.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.finpa.domain.model.BankIssuer
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.PaymentMode
import com.example.finpa.domain.model.ReconciliationStatus
import com.example.finpa.domain.model.StatementStatus
import com.example.finpa.domain.model.TransactionDirection
import com.example.finpa.domain.model.TransactionSource
import com.example.finpa.domain.model.TransactionTrack

@Entity(
    tableName = "credit_cards",
    indices = [
        Index(value = ["issuer", "last4Digits"]),
        Index(value = ["syncId"])
    ]
)
data class CreditCardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bankName: String,
    val issuer: BankIssuer,
    val cardName: String,
    val last4Digits: String = "",
    val senderEmail: String = "",
    val subjectPattern: String = "",
    val billingCycleDay: Int? = null,
    val isUserRegistered: Boolean = false,
    val syncId: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {
    /**
     * Stable key used to store and automatically reuse the PDF password for future monthly statements.
     */
    fun vaultKey(): String {
        val cleanLast4 = last4Digits.filter { it.isDigit() }.takeLast(4)
        return if (cleanLast4.length == 4) {
            "${issuer.name}_$cleanLast4"
        } else {
            val slug = cardName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
            "${issuer.name}_$slug"
        }
    }
}

@Entity(
    tableName = "credit_card_statements",
    foreignKeys = [
        ForeignKey(
            entity = CreditCardEntity::class,
            parentColumns = ["id"],
            childColumns = ["cardId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["cardId"]),
        Index(value = ["gmailMessageId"], unique = true),
        Index(value = ["gmailMessageIdHash"]),
        Index(value = ["statementMonth"]),
        Index(value = ["pdfContentHash"])
    ]
)
data class CreditCardStatementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long,
    val gmailMessageId: String,
    val gmailMessageIdHash: String = "",
    val statementMonth: String, // YYYY-MM
    val statementDateMillis: Long = 0L,
    val dueDateMillis: Long = 0L,
    val totalDuePaise: Long = 0L,
    val minimumDuePaise: Long = 0L,
    val openingBalancePaise: Long = 0L,
    val paymentsCreditsPaise: Long = 0L,
    val purchasesDebitsPaise: Long = 0L,
    val feesChargesPaise: Long = 0L,
    val creditLimitPaise: Long = 0L,
    val availableLimitPaise: Long = 0L,
    val billingPeriodStartMillis: Long = 0L,
    val billingPeriodEndMillis: Long = 0L,
    val pdfContentHash: String = "",
    val reconciliationDeltaPaise: Long = 0L,
    val reconciliationStatus: ReconciliationStatus = ReconciliationStatus.UNVERIFIED,
    val parserStrategy: String = "",
    val diagnosticsSnippet: String = "",
    val status: StatementStatus = StatementStatus.PARSED,
    val isPaid: Boolean = false,
    val paidDateMillis: Long? = null,
    val passwordHintSnippet: String = "",
    val emailSubject: String = "",
    val senderEmail: String = "",
    val cachedPdfPath: String = "",
    val errorMessage: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "categories",
    indices = [Index(value = ["name"], unique = true)]
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val iconName: String,
    val colorHex: Long,
    val isSystem: Boolean = true
)

@Entity(
    tableName = "merchant_category_rules",
    indices = [Index(value = ["merchantPattern"], unique = true)]
)
data class MerchantRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val merchantPattern: String,
    val categoryId: Long,
    val isUserOverride: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = CreditCardStatementEntity::class,
            parentColumns = ["id"],
            childColumns = ["statementId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = CreditCardEntity::class,
            parentColumns = ["id"],
            childColumns = ["cardId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["dedupHash"], unique = true),
        Index(value = ["track", "statementMonth"]),
        Index(value = ["track", "isSuperseded", "statementMonth"]),
        Index(value = ["statementId"]),
        Index(value = ["reconciledByStatementId"]),
        Index(value = ["cardId"]),
        Index(value = ["categoryId"]),
        Index(value = ["transactionDateMillis"]),
        Index(value = ["merchantNormalized"])
    ]
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val track: TransactionTrack,
    val source: TransactionSource,
    val statementId: Long? = null,
    val reconciledByStatementId: Long? = null,
    val isSuperseded: Boolean = false,
    val cardId: Long? = null,
    val bankName: String = "",
    val accountLast4: String = "",
    val paymentMode: PaymentMode,
    val expenseType: ExpenseType,
    val direction: TransactionDirection,
    val amountPaise: Long,
    val merchantRaw: String,
    val merchantNormalized: String,
    val categoryId: Long,
    val transactionDateMillis: Long,
    val statementMonth: String, // YYYY-MM
    val referenceNumber: String = "",
    val dedupHash: String,
    val notes: String = "",
    val rawSnippet: String = ""
)
