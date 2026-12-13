package com.example.finpa.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.finpa.domain.model.BankIssuer
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.PaymentMode
import com.example.finpa.domain.model.ReconciliationStatus
import com.example.finpa.domain.model.StatementStatus
import com.example.finpa.domain.model.TransactionDirection
import com.example.finpa.domain.model.TransactionSource
import com.example.finpa.domain.model.TransactionTrack

class FinpaTypeConverters {
    @TypeConverter fun fromTrack(v: TransactionTrack): String = v.name
    @TypeConverter fun toTrack(v: String): TransactionTrack = TransactionTrack.valueOf(v)

    @TypeConverter fun fromSource(v: TransactionSource): String = v.name
    @TypeConverter fun toSource(v: String): TransactionSource = TransactionSource.valueOf(v)

    @TypeConverter fun fromMode(v: PaymentMode): String = v.name
    @TypeConverter fun toMode(v: String): PaymentMode = PaymentMode.valueOf(v)

    @TypeConverter fun fromExpenseType(v: ExpenseType): String = v.name
    @TypeConverter fun toExpenseType(v: String): ExpenseType = ExpenseType.valueOf(v)

    @TypeConverter fun fromDirection(v: TransactionDirection): String = v.name
    @TypeConverter fun toDirection(v: String): TransactionDirection = TransactionDirection.valueOf(v)

    @TypeConverter fun fromStatementStatus(v: StatementStatus): String = v.name
    @TypeConverter fun toStatementStatus(v: String): StatementStatus = StatementStatus.valueOf(v)

    @TypeConverter fun fromReconciliationStatus(v: ReconciliationStatus): String = v.name
    @TypeConverter fun toReconciliationStatus(v: String): ReconciliationStatus =
        runCatching { ReconciliationStatus.valueOf(v) }.getOrDefault(ReconciliationStatus.UNVERIFIED)

    @TypeConverter fun fromIssuer(v: BankIssuer): String = v.name
    @TypeConverter fun toIssuer(v: String): BankIssuer =
        runCatching { BankIssuer.valueOf(v) }.getOrDefault(BankIssuer.OTHER)
}

@Database(
    entities = [
        CreditCardEntity::class,
        CreditCardStatementEntity::class,
        CategoryEntity::class,
        MerchantRuleEntity::class,
        TransactionEntity::class
    ],
    version = 4,
    exportSchema = false
)
@TypeConverters(FinpaTypeConverters::class)
abstract class FinpaDatabase : RoomDatabase() {
    abstract fun creditCardDao(): CreditCardDao
    abstract fun statementDao(): StatementDao
    abstract fun categoryDao(): CategoryDao
    abstract fun merchantRuleDao(): MerchantRuleDao
    abstract fun transactionDao(): TransactionDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE credit_cards ADD COLUMN isUserRegistered INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Credit card statement summary, reconciliation, and diagnostics columns
                db.execSQL("ALTER TABLE credit_card_statements ADD COLUMN openingBalancePaise INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE credit_card_statements ADD COLUMN paymentsCreditsPaise INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE credit_card_statements ADD COLUMN purchasesDebitsPaise INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE credit_card_statements ADD COLUMN feesChargesPaise INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE credit_card_statements ADD COLUMN creditLimitPaise INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE credit_card_statements ADD COLUMN availableLimitPaise INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE credit_card_statements ADD COLUMN billingPeriodStartMillis INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE credit_card_statements ADD COLUMN billingPeriodEndMillis INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE credit_card_statements ADD COLUMN pdfContentHash TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE credit_card_statements ADD COLUMN reconciliationDeltaPaise INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE credit_card_statements ADD COLUMN reconciliationStatus TEXT NOT NULL DEFAULT 'UNVERIFIED'")
                db.execSQL("ALTER TABLE credit_card_statements ADD COLUMN parserStrategy TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE credit_card_statements ADD COLUMN diagnosticsSnippet TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_credit_card_statements_pdfContentHash ON credit_card_statements(pdfContentHash)")

                // SMS-to-PDF reconciliation columns on transactions
                db.execSQL("ALTER TABLE transactions ADD COLUMN reconciledByStatementId INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE transactions ADD COLUMN isSuperseded INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_transactions_track_isSuperseded_statementMonth ON transactions(track, isSuperseded, statementMonth)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_transactions_reconciledByStatementId ON transactions(reconciledByStatementId)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE credit_cards ADD COLUMN syncId TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_credit_cards_syncId ON credit_cards(syncId)")
                db.execSQL("ALTER TABLE credit_card_statements ADD COLUMN gmailMessageIdHash TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_credit_card_statements_gmailMessageIdHash ON credit_card_statements(gmailMessageIdHash)")
            }
        }

        val DEFAULT_CATEGORIES = listOf(
            CategoryEntity(name = "Food & Dining", iconName = "restaurant", colorHex = 0xFFE57373),
            CategoryEntity(name = "Groceries", iconName = "local_grocery_store", colorHex = 0xFF81C784),
            CategoryEntity(name = "Shopping", iconName = "shopping_bag", colorHex = 0xFFBA68C8),
            CategoryEntity(name = "Travel & Transit", iconName = "flight", colorHex = 0xFF4FC3F7),
            CategoryEntity(name = "Fuel", iconName = "local_gas_station", colorHex = 0xFFFFB74D),
            CategoryEntity(name = "Bills & Utilities", iconName = "bolt", colorHex = 0xFFFFD54F),
            CategoryEntity(name = "Subscriptions", iconName = "subscriptions", colorHex = 0xFF7986CB),
            CategoryEntity(name = "Entertainment", iconName = "movie", colorHex = 0xFFF06292),
            CategoryEntity(name = "Health & Medical", iconName = "medical_services", colorHex = 0xFF4DB6AC),
            CategoryEntity(name = "Rent & Housing", iconName = "home", colorHex = 0xFFA1887F),
            CategoryEntity(name = "EMI & Finance", iconName = "account_balance", colorHex = 0xFF90A4AE),
            CategoryEntity(name = "Transfers", iconName = "swap_horiz", colorHex = 0xFF64B5F6),
            CategoryEntity(name = "Income", iconName = "trending_up", colorHex = 0xFF26A69A),
            CategoryEntity(name = "Other", iconName = "category", colorHex = 0xFF78909C)
        )

        fun create(context: Context): FinpaDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                FinpaDatabase::class.java,
                "finpa.db"
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
        }
    }
}
