package com.example.finpa.ui.components

import com.example.finpa.data.ai.OnDeviceAiStatus
import com.example.finpa.data.local.CardSpendProjection
import com.example.finpa.data.local.CategoryEntity
import com.example.finpa.data.local.CategorySpendProjection
import com.example.finpa.data.local.CreditCardEntity
import com.example.finpa.data.local.ExpenseTypeSpendProjection
import com.example.finpa.data.local.MerchantRuleEntity
import com.example.finpa.data.local.ModeSpendProjection
import com.example.finpa.data.local.MonthlyTotalProjection
import com.example.finpa.data.local.StatementWithCard
import com.example.finpa.data.local.SyncSettings
import com.example.finpa.data.local.TransactionWithDetails
import com.example.finpa.data.security.UserPasswordProfile
import com.example.finpa.domain.model.BankIssuer
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.FinanceFormatter
import com.example.finpa.domain.model.PaymentMode
import com.example.finpa.domain.model.ReconciliationStatus
import com.example.finpa.domain.model.StatementStatus
import com.example.finpa.domain.model.TransactionDirection
import com.example.finpa.domain.model.TransactionSource
import com.example.finpa.domain.model.TransactionTrack
import com.example.finpa.ui.BankUpiUiState
import com.example.finpa.ui.CreditCardsUiState
import com.example.finpa.ui.OverviewUiState
import com.example.finpa.ui.SettingsUiState
import com.example.finpa.ui.StatementDetailUiState
import java.time.LocalDate

/**
 * Sample UI fixtures exclusively for Android Studio Compose @Preview rendering
 * (zero real personal data; safe to keep in source control).
 */
object FinpaPreviewData {

    private fun dateMillis(year: Int, month: Int, day: Int): Long =
        FinanceFormatter.localDateToEpochMillis(LocalDate.of(year, month, day))

    val sampleCards = listOf(
        CreditCardEntity(
            id = 1L,
            bankName = "HDFC Bank",
            issuer = BankIssuer.HDFC,
            cardName = "HDFC Regalia Gold ••4410",
            last4Digits = "4410",
            isUserRegistered = true
        ),
        CreditCardEntity(
            id = 2L,
            bankName = "Federal Bank (Scapia)",
            issuer = BankIssuer.FEDERAL_SCAPIA,
            cardName = "Scapia Federal ••4321",
            last4Digits = "4321",
            isUserRegistered = true
        ),
        CreditCardEntity(
            id = 3L,
            bankName = "ICICI Bank",
            issuer = BankIssuer.ICICI,
            cardName = "Amazon Pay ICICI ••2211",
            last4Digits = "2211",
            isUserRegistered = true
        )
    )

    val sampleStatements = listOf(
        StatementWithCard(
            statementId = 10L,
            cardId = 1L,
            bankName = "HDFC Bank",
            issuer = BankIssuer.HDFC,
            cardName = "HDFC Regalia Gold ••4410",
            last4Digits = "4410",
            statementMonth = "2026-12",
            statementDateMillis = dateMillis(2026, 12, 2),
            dueDateMillis = dateMillis(2026, 12, 22),
            totalDuePaise = 2298900L,
            minimumDuePaise = 115000L,
            openingBalancePaise = 8147700L,
            paymentsCreditsPaise = 8147700L,
            purchasesDebitsPaise = 2298900L,
            feesChargesPaise = 0L,
            creditLimitPaise = 45000000L,
            availableLimitPaise = 42701100L,
            billingPeriodStartMillis = dateMillis(2026, 11, 3),
            billingPeriodEndMillis = dateMillis(2026, 12, 2),
            reconciliationDeltaPaise = 0L,
            reconciliationStatus = ReconciliationStatus.MATCHED,
            parserStrategy = "HDFC",
            diagnosticsSnippet = "Parser: HDFC (v8) • Pages: 3\nStmt Date: 2026-12-02 • Due Date: 2026-12-22\nTotal Due: ₹22,989 • Min Due: ₹1,150\nItems: 6 • Reconciliation: Verified (Δ ₹0)\n--- Page 1 Redacted Structure ---\nHDFC BANK CREDIT CARD STATEMENT\nCard No: [MASKED_NUMBER]\nStatement Date: 02/12/2026",
            status = StatementStatus.PARSED,
            isPaid = false,
            paidDateMillis = null,
            passwordHintSnippet = "",
            emailSubject = "HDFC Bank Credit Card Statement - Dec 2026",
            cachedPdfPath = "",
            errorMessage = null
        ),
        StatementWithCard(
            statementId = 11L,
            cardId = 2L,
            bankName = "Federal Bank (Scapia)",
            issuer = BankIssuer.FEDERAL_SCAPIA,
            cardName = "Scapia Federal ••4321",
            last4Digits = "4321",
            statementMonth = "2026-12",
            statementDateMillis = dateMillis(2026, 12, 1),
            dueDateMillis = dateMillis(2026, 12, 16),
            totalDuePaise = 306700L,
            minimumDuePaise = 15335L,
            openingBalancePaise = 0L,
            paymentsCreditsPaise = 0L,
            purchasesDebitsPaise = 306700L,
            feesChargesPaise = 0L,
            creditLimitPaise = 20000000L,
            availableLimitPaise = 19693300L,
            billingPeriodStartMillis = dateMillis(2026, 11, 2),
            billingPeriodEndMillis = dateMillis(2026, 12, 1),
            reconciliationDeltaPaise = 0L,
            reconciliationStatus = ReconciliationStatus.MATCHED,
            parserStrategy = "FEDERAL_SCAPIA",
            diagnosticsSnippet = "Parser: FEDERAL_SCAPIA (v8) • Pages: 4\nStmt Date: 2026-12-01 • Due Date: 2026-12-16\nTotal Due: ₹3,067 • Min Due: ₹153.35\nItems: 2 • Reconciliation: Verified (Δ ₹0)",
            status = StatementStatus.PARSED,
            isPaid = false,
            paidDateMillis = null,
            passwordHintSnippet = "",
            emailSubject = "Your Scapia Federal Credit Card Statement is ready",
            cachedPdfPath = "",
            errorMessage = null
        ),
        StatementWithCard(
            statementId = 12L,
            cardId = 3L,
            bankName = "ICICI Bank",
            issuer = BankIssuer.ICICI,
            cardName = "Amazon Pay ICICI ••2211",
            last4Digits = "2211",
            statementMonth = "2026-12",
            statementDateMillis = dateMillis(2026, 12, 5),
            dueDateMillis = dateMillis(2026, 12, 25),
            totalDuePaise = 649000L,
            minimumDuePaise = 32500L,
            openingBalancePaise = 0L,
            paymentsCreditsPaise = 0L,
            purchasesDebitsPaise = 649000L,
            feesChargesPaise = 0L,
            creditLimitPaise = 30000000L,
            availableLimitPaise = 29351000L,
            reconciliationDeltaPaise = 0L,
            reconciliationStatus = ReconciliationStatus.MATCHED,
            parserStrategy = "ICICI",
            diagnosticsSnippet = "Parser: ICICI (v8) • Pages: 2",
            status = StatementStatus.PARSED,
            isPaid = true,
            paidDateMillis = dateMillis(2026, 12, 10),
            passwordHintSnippet = "",
            emailSubject = "Amazon Pay ICICI Credit Card Statement",
            cachedPdfPath = "",
            errorMessage = null
        )
    )

    val sampleTransactions = listOf(
        TransactionWithDetails(
            id = 1L,
            track = TransactionTrack.CREDIT_CARD,
            source = TransactionSource.CC_PDF,
            statementId = 10L,
            cardId = 1L,
            cardName = "HDFC Regalia Gold ••4410",
            bankName = "HDFC Bank",
            accountLast4 = "4410",
            paymentMode = PaymentMode.CREDIT_CARD,
            expenseType = ExpenseType.PURCHASE,
            direction = TransactionDirection.DEBIT,
            amountPaise = 172050L,
            merchantRaw = "OPENAI CHATGPT SAN FRANCISCO",
            merchantNormalized = "OpenAI ChatGPT",
            categoryId = 7L,
            categoryName = "Subscriptions",
            categoryColorHex = 0xFF7986CB,
            categoryIconName = "subscriptions",
            transactionDateMillis = dateMillis(2026, 11, 28),
            statementMonth = "2026-12",
            referenceNumber = "",
            notes = "Forex: USD 20.00"
        ),
        TransactionWithDetails(
            id = 2L,
            track = TransactionTrack.CREDIT_CARD,
            source = TransactionSource.CC_PDF,
            statementId = 10L,
            cardId = 1L,
            cardName = "HDFC Regalia Gold ••4410",
            bankName = "HDFC Bank",
            accountLast4 = "4410",
            paymentMode = PaymentMode.CREDIT_CARD,
            expenseType = ExpenseType.EMI,
            direction = TransactionDirection.DEBIT,
            amountPaise = 259901L,
            merchantRaw = "SMARTEMI PRINCIPAL 2/6",
            merchantNormalized = "SmartEMI Installment",
            categoryId = 11L,
            categoryName = "EMI & Finance",
            categoryColorHex = 0xFF90A4AE,
            categoryIconName = "account_balance",
            transactionDateMillis = dateMillis(2026, 11, 30),
            statementMonth = "2026-12",
            referenceNumber = "",
            notes = ""
        ),
        TransactionWithDetails(
            id = 3L,
            track = TransactionTrack.CREDIT_CARD,
            source = TransactionSource.SMS,
            statementId = null,
            cardId = 2L,
            cardName = "Scapia Federal ••4321",
            bankName = "Federal Bank (Scapia)",
            accountLast4 = "4321",
            paymentMode = PaymentMode.CREDIT_CARD,
            expenseType = ExpenseType.PURCHASE,
            direction = TransactionDirection.DEBIT,
            amountPaise = 185000L,
            merchantRaw = "INDIGO AIRLINES",
            merchantNormalized = "IndiGo Airlines",
            categoryId = 4L,
            categoryName = "Travel & Transit",
            categoryColorHex = 0xFF4FC3F7,
            categoryIconName = "flight",
            transactionDateMillis = dateMillis(2026, 12, 11),
            statementMonth = "2026-12",
            referenceNumber = "",
            notes = ""
        ),
        TransactionWithDetails(
            id = 4L,
            track = TransactionTrack.BANK_UPI,
            source = TransactionSource.SMS,
            statementId = null,
            cardId = null,
            cardName = null,
            bankName = "HDFC Bank",
            accountLast4 = "1234",
            paymentMode = PaymentMode.UPI,
            expenseType = ExpenseType.PURCHASE,
            direction = TransactionDirection.DEBIT,
            amountPaise = 64500L,
            merchantRaw = "SWIGGY BANGALORE",
            merchantNormalized = "Swiggy",
            categoryId = 1L,
            categoryName = "Food & Dining",
            categoryColorHex = 0xFFE57373,
            categoryIconName = "restaurant",
            transactionDateMillis = dateMillis(2026, 12, 12),
            statementMonth = "2026-12",
            referenceNumber = "634512345678",
            notes = ""
        )
    )

    val sampleCategories = listOf(
        CategorySpendProjection(3L, "Shopping", 0xFFBA68C8, "shopping_bag", 1245000L, 5),
        CategorySpendProjection(4L, "Travel & Transit", 0xFF4FC3F7, "flight", 850000L, 3),
        CategorySpendProjection(1L, "Food & Dining", 0xFFE57373, "restaurant", 482000L, 9),
        CategorySpendProjection(7L, "Subscriptions", 0xFF7986CB, "subscriptions", 341000L, 4)
    )

    val sampleOverviewState = OverviewUiState(
        selectedMonth = "2026-12",
        creditCardSpendPaise = 3254600L,
        creditCardPaidPaise = 649000L,
        unbilledCreditCardPaise = 185000L,
        bankUpiSpendPaise = 1142000L,
        bankUpiIncomePaise = 12500000L,
        unpaidStatements = sampleStatements.filter { !it.isPaid },
        statementsNeedingPassword = emptyList(),
        topCategories = sampleCategories,
        recentTransactions = sampleTransactions,
        showSetupGuide = false,
        hasConnectedGmail = true,
        hasConfiguredProfile = true,
        hasSmsPermission = true,
        syncStartDateIso = "2026-12-01"
    )

    val sampleFreshOverviewState = OverviewUiState(
        selectedMonth = "2026-12",
        showSetupGuide = true,
        hasConnectedGmail = false,
        hasConfiguredProfile = false,
        hasSmsPermission = false,
        syncStartDateIso = "2026-12-01"
    )

    val sampleCreditCardsState = CreditCardsUiState(
        selectedMonth = "2026-12",
        cards = sampleCards,
        statementsForMonth = sampleStatements,
        statementsNeedingPassword = emptyList(),
        cardTotals = listOf(
            CardSpendProjection(1L, "HDFC Regalia Gold ••4410", "HDFC Bank", "4410", 2298900L, 6),
            CardSpendProjection(3L, "Amazon Pay ICICI ••2211", "ICICI Bank", "2211", 649000L, 4),
            CardSpendProjection(2L, "Scapia Federal ••4321", "Federal Bank (Scapia)", "4321", 306700L, 2)
        ),
        categoryTotals = sampleCategories,
        expenseTypeTotals = listOf(
            ExpenseTypeSpendProjection(ExpenseType.PURCHASE, 2994699L, 10),
            ExpenseTypeSpendProjection(ExpenseType.EMI, 259901L, 1)
        ),
        monthlyTrend = listOf(
            MonthlyTotalProjection("2026-10", 2840000L),
            MonthlyTotalProjection("2026-11", 3520000L),
            MonthlyTotalProjection("2026-12", 3254600L)
        ),
        filteredTransactions = sampleTransactions.filter { it.track == TransactionTrack.CREDIT_CARD },
        unbilledTransactions = sampleTransactions.filter { it.source == TransactionSource.SMS && it.track == TransactionTrack.CREDIT_CARD },
        totalDuePaise = 3254600L,
        paidDuePaise = 649000L,
        unbilledSpendPaise = 185000L,
        totalSpendPaise = 3254600L
    )

    val sampleStatementDetailState = StatementDetailUiState(
        statement = sampleStatements.first(),
        transactions = sampleTransactions.filter { it.statementId == 10L }
    )

    val sampleBankUpiState = BankUpiUiState(
        selectedMonth = "2026-12",
        totalDebitPaise = 1142000L,
        totalCreditPaise = 12500000L,
        modeTotals = listOf(
            ModeSpendProjection(PaymentMode.UPI, 642000L, 18),
            ModeSpendProjection(PaymentMode.IMPS, 500000L, 1)
        ),
        categoryTotals = sampleCategories.take(3),
        monthlyTrend = listOf(
            MonthlyTotalProjection("2026-11", 980000L),
            MonthlyTotalProjection("2026-12", 1142000L)
        ),
        filteredTransactions = sampleTransactions.filter { it.track == TransactionTrack.BANK_UPI }
    )

    val sampleSettingsState = SettingsUiState(
        syncSettings = SyncSettings(
            connectedGmailEmail = "user@example.com",
            lastGmailSyncMillis = dateMillis(2026, 12, 13),
            syncStartDateIso = "2026-12-01",
            autoBackgroundSync = true,
            onlyRegisteredCards = false,
            useOnDeviceAiAssist = true,
            cloudSyncEnabled = true,
            lastCloudSyncMillis = dateMillis(2026, 12, 13)
        ),
        userProfile = UserPasswordProfile(
            fullName = "AARAV SHARMA",
            dobDdMmYyyy = "14081992",
            mobileLast4 = "9876",
            panNumber = ""
        ),
        cards = sampleCards,
        savedVaultKeys = setOf(sampleCards[0].vaultKey(), sampleCards[1].vaultKey()),
        categories = listOf(
            CategoryEntity(1L, "Food & Dining", "restaurant", 0xFFE57373, true),
            CategoryEntity(2L, "Groceries", "local_grocery_store", 0xFF81C784, true)
        ),
        merchantRules = listOf(
            MerchantRuleEntity(1L, "swiggy instamart", 2L, true)
        ),
        hasSmsPermission = true,
        aiStatus = OnDeviceAiStatus.AVAILABLE
    )
}
