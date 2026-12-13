package com.example.finpa.ui

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.finpa.AppContainer
import com.example.finpa.data.ai.OnDeviceAiStatus
import com.example.finpa.data.gmail.GmailAuthManager
import com.example.finpa.data.gmail.GmailAuthResult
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
import com.example.finpa.domain.CloudSyncManager
import com.example.finpa.domain.CloudSyncOutcome
import com.example.finpa.domain.FinpaRepository
import com.example.finpa.domain.PdfImportOutcome
import com.example.finpa.domain.model.BankIssuer
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.FinanceFormatter
import com.example.finpa.domain.model.PaymentMode
import com.example.finpa.domain.model.StatementStatus
import com.example.finpa.domain.model.TransactionDirection
import com.example.finpa.domain.model.TransactionTrack
import com.example.finpa.worker.FinanceSyncWorker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class OverviewUiState(
    val selectedMonth: String = FinanceFormatter.currentYearMonth(),
    val creditCardSpendPaise: Long = 0L,
    val creditCardPaidPaise: Long = 0L,
    val unbilledCreditCardPaise: Long = 0L,
    val bankUpiSpendPaise: Long = 0L,
    val bankUpiIncomePaise: Long = 0L,
    val unpaidStatements: List<StatementWithCard> = emptyList(),
    val statementsNeedingPassword: List<StatementWithCard> = emptyList(),
    val topCategories: List<CategorySpendProjection> = emptyList(),
    val recentTransactions: List<TransactionWithDetails> = emptyList(),
    val showSetupGuide: Boolean = false,
    val hasConnectedGmail: Boolean = false,
    val hasConfiguredProfile: Boolean = false,
    val hasSmsPermission: Boolean = false,
    val cloudSyncEnabled: Boolean = false,
    val syncStartDateIso: String = SyncSettings.defaultSyncStartIso()
)

data class CreditCardFilterState(
    val selectedCardId: Long? = null,
    val selectedExpenseType: ExpenseType? = null,
    val selectedCategoryId: Long? = null,
    val searchQuery: String = ""
)

data class CreditCardsUiState(
    val selectedMonth: String = FinanceFormatter.currentYearMonth(),
    val cards: List<CreditCardEntity> = emptyList(),
    val statementsForMonth: List<StatementWithCard> = emptyList(),
    val statementsNeedingPassword: List<StatementWithCard> = emptyList(),
    val cardTotals: List<CardSpendProjection> = emptyList(),
    val categoryTotals: List<CategorySpendProjection> = emptyList(),
    val expenseTypeTotals: List<ExpenseTypeSpendProjection> = emptyList(),
    val monthlyTrend: List<MonthlyTotalProjection> = emptyList(),
    val filteredTransactions: List<TransactionWithDetails> = emptyList(),
    val unbilledTransactions: List<TransactionWithDetails> = emptyList(),
    val totalDuePaise: Long = 0L,
    val paidDuePaise: Long = 0L,
    val unbilledSpendPaise: Long = 0L,
    val totalSpendPaise: Long = 0L,
    val hasItemSubFilters: Boolean = false,
    val filters: CreditCardFilterState = CreditCardFilterState()
)

data class StatementDetailUiState(
    val statement: StatementWithCard,
    val transactions: List<TransactionWithDetails> = emptyList()
)

data class BankUpiFilterState(
    val selectedMode: PaymentMode? = null,
    val selectedCategoryId: Long? = null,
    val selectedDirection: TransactionDirection? = null,
    val searchQuery: String = ""
)

data class BankUpiUiState(
    val selectedMonth: String = FinanceFormatter.currentYearMonth(),
    val totalDebitPaise: Long = 0L,
    val totalCreditPaise: Long = 0L,
    val modeTotals: List<ModeSpendProjection> = emptyList(),
    val categoryTotals: List<CategorySpendProjection> = emptyList(),
    val monthlyTrend: List<MonthlyTotalProjection> = emptyList(),
    val filteredTransactions: List<TransactionWithDetails> = emptyList(),
    val filters: BankUpiFilterState = BankUpiFilterState()
)

data class SettingsUiState(
    val syncSettings: SyncSettings = SyncSettings(),
    val userProfile: UserPasswordProfile = UserPasswordProfile(),
    val cards: List<CreditCardEntity> = emptyList(),
    val savedVaultKeys: Set<String> = emptySet(),
    val categories: List<CategoryEntity> = emptyList(),
    val merchantRules: List<MerchantRuleEntity> = emptyList(),
    val hasSmsPermission: Boolean = false,
    val hasCloudSyncPassphrase: Boolean = false,
    val aiStatus: OnDeviceAiStatus = OnDeviceAiStatus.UNAVAILABLE,
    val aiDownloadProgress: String? = null
)

sealed interface CloudPassphrasePromptMode {
    data class UnlockDrive(val accessToken: String) : CloudPassphrasePromptMode
    data class UnlockLocalFile(val uri: Uri) : CloudPassphrasePromptMode
}

data class CloudPassphrasePromptState(
    val mode: CloudPassphrasePromptMode,
    val isWrongPassphrase: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class FinpaViewModel(
    private val appContext: Context,
    private val repository: FinpaRepository,
    private val gmailAuthManager: GmailAuthManager,
    private val cloudSyncManager: CloudSyncManager
) : ViewModel() {

    private val _selectedMonth = MutableStateFlow(
        maxOf(FinanceFormatter.currentYearMonth(), SyncSettings.defaultSyncStartMonth())
    )
    val selectedMonth: StateFlow<String> = _selectedMonth.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _pendingGmailConsent = MutableStateFlow<PendingIntent?>(null)
    val pendingGmailConsent: StateFlow<PendingIntent?> = _pendingGmailConsent.asStateFlow()

    private val _pendingDriveConsent = MutableStateFlow<PendingIntent?>(null)
    val pendingDriveConsent: StateFlow<PendingIntent?> = _pendingDriveConsent.asStateFlow()

    private val _cloudPassphrasePrompt = MutableStateFlow<CloudPassphrasePromptState?>(null)
    val cloudPassphrasePrompt: StateFlow<CloudPassphrasePromptState?> = _cloudPassphrasePrompt.asStateFlow()

    private val _passwordPromptTarget = MutableStateFlow<StatementWithCard?>(null)
    val passwordPromptTarget: StateFlow<StatementWithCard?> = _passwordPromptTarget.asStateFlow()

    private val _passwordError = MutableStateFlow<String?>(null)
    val passwordError: StateFlow<String?> = _passwordError.asStateFlow()

    private val _recategorizeTarget = MutableStateFlow<TransactionWithDetails?>(null)
    val recategorizeTarget: StateFlow<TransactionWithDetails?> = _recategorizeTarget.asStateFlow()

    private val _selectedStatementDetailId = MutableStateFlow<Long?>(null)

    private val _ccFilters = MutableStateFlow(CreditCardFilterState())
    private val _bankFilters = MutableStateFlow(BankUpiFilterState())
    private val _hasSmsPermission = MutableStateFlow(repository.hasSmsPermission())
    private val _aiStatus = MutableStateFlow(OnDeviceAiStatus.UNAVAILABLE)
    private val _aiDownloadProgress = MutableStateFlow<String?>(null)

    private var pendingGmailFullRescan = false

    init {
        viewModelScope.launch {
            repository.ensureSeeded()
            _aiStatus.value = repository.checkOnDeviceAiStatus()
            val reparsedCount = repository.upgradeAndReparseCachedStatementsIfNeeded()
            val result = repository.retryUnlockAllPendingStatements()
            val autoPaidCount = repository.repairMisclassifiedSmsBillPayments()
            if (reparsedCount > 0 || result.unlockedCount > 0 || result.discardedNonCreditCardCount > 0 || autoPaidCount > 0) {
                val parts = buildList {
                    if (reparsedCount > 0) add("re-parsed $reparsedCount bill(s) with updated parser")
                    if (result.unlockedCount > 0) add("auto-unlocked ${result.unlockedCount} bill(s)")
                    if (result.discardedNonCreditCardCount > 0) add("filtered out ${result.discardedNonCreditCardCount} non-CC PDF(s)")
                    if (autoPaidCount > 0) add("auto-marked $autoPaidCount bill(s) paid from SMS")
                }
                _snackbarMessage.value = parts.joinToString(", ").replaceFirstChar { it.uppercase() }
            }
        }
    }

    val categories: StateFlow<List<CategoryEntity>> = repository.observeCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val statementDetailState: StateFlow<StatementDetailUiState?> = _selectedStatementDetailId
        .flatMapLatest { stmtId ->
            if (stmtId == null) {
                flowOf(null)
            } else {
                combine(
                    repository.observeStatementDetail(stmtId),
                    repository.observeStatementTransactions(stmtId)
                ) { stmt, txs ->
                    stmt?.let { StatementDetailUiState(statement = it, transactions = txs) }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val overviewSetupFlow = combine(
        repository.observeSettings(),
        repository.observeUserProfile(),
        _hasSmsPermission
    ) { settings, profile, hasSms ->
        Triple(settings, profile, hasSms)
    }

    private val overviewTotalsFlow = _selectedMonth.flatMapLatest { month ->
        combine(
            repository.observeCreditCardDueTotalForMonth(month),
            repository.observeCreditCardPaidTotalForMonth(month),
            repository.observeAllUnbilledCreditCardTotal(),
            repository.observeTrackTotal(TransactionTrack.BANK_UPI, month, TransactionDirection.DEBIT),
            repository.observeTrackTotal(TransactionTrack.BANK_UPI, month, TransactionDirection.CREDIT)
        ) { ccDue, ccPaid, unbilled, bankDebit, bankCredit ->
            OverviewTotalsBundle(month, ccDue, ccPaid, unbilled, bankDebit, bankCredit)
        }
    }

    private data class OverviewTotalsBundle(
        val month: String,
        val ccDue: Long,
        val ccPaid: Long,
        val unbilled: Long,
        val bankDebit: Long,
        val bankCredit: Long
    )

    val overviewState: StateFlow<OverviewUiState> = combine(
        overviewTotalsFlow,
        repository.observeUnpaidStatements(),
        repository.observeStatementsNeedingPassword(),
        _selectedMonth.flatMapLatest { repository.observeCombinedCategoryTotals(it) },
        _selectedMonth.flatMapLatest { repository.observeAllTransactionsForMonth(it) },
        overviewSetupFlow
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val totals = arr[0] as OverviewTotalsBundle
        @Suppress("UNCHECKED_CAST")
        val unpaid = arr[1] as List<StatementWithCard>
        @Suppress("UNCHECKED_CAST")
        val locked = arr[2] as List<StatementWithCard>
        @Suppress("UNCHECKED_CAST")
        val topCats = arr[3] as List<CategorySpendProjection>
        @Suppress("UNCHECKED_CAST")
        val recent = (arr[4] as List<TransactionWithDetails>).take(12)
        @Suppress("UNCHECKED_CAST")
        val setupTriple = arr[5] as Triple<SyncSettings, UserPasswordProfile, Boolean>
        val (settings, profile, hasSms) = setupTriple

        val hasGmail = !settings.connectedGmailEmail.isNullOrBlank()
        val hasProfile = profile.isConfigured()
        val showGuide = !settings.setupGuideDismissed && (!hasGmail || !hasProfile)

        OverviewUiState(
            selectedMonth = totals.month,
            creditCardSpendPaise = totals.ccDue,
            creditCardPaidPaise = totals.ccPaid,
            unbilledCreditCardPaise = totals.unbilled,
            bankUpiSpendPaise = totals.bankDebit,
            bankUpiIncomePaise = totals.bankCredit,
            unpaidStatements = unpaid,
            statementsNeedingPassword = locked,
            topCategories = topCats,
            recentTransactions = recent,
            showSetupGuide = showGuide,
            hasConnectedGmail = hasGmail,
            hasConfiguredProfile = hasProfile,
            hasSmsPermission = hasSms,
            cloudSyncEnabled = settings.cloudSyncEnabled,
            syncStartDateIso = settings.syncStartDateIso
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OverviewUiState())

    private val creditCardSecondaryFlow = combine(
        repository.observeUnbilledCreditCardTransactions(),
        repository.observeAllUnbilledCreditCardTotal(),
        _ccFilters
    ) { unbilledTxs, unbilledTotal, filters ->
        Triple(unbilledTxs, unbilledTotal, filters)
    }

    val creditCardsState: StateFlow<CreditCardsUiState> = _selectedMonth.flatMapLatest { month ->
        combine(
            repository.observeAllCards(),
            repository.observeStatementsForMonth(month),
            repository.observeStatementsNeedingPassword(),
            repository.observeCardDueTotalsForMonth(month),
            repository.observeCategoryTotals(TransactionTrack.CREDIT_CARD, month),
            repository.observeCreditCardExpenseTypeTotals(month),
            repository.observeRecentMonthlyCreditCardDueTotals(),
            repository.observeTransactions(TransactionTrack.CREDIT_CARD, month),
            creditCardSecondaryFlow
        ) { arr ->
            @Suppress("UNCHECKED_CAST")
            val cards = arr[0] as List<CreditCardEntity>
            @Suppress("UNCHECKED_CAST")
            val stmts = arr[1] as List<StatementWithCard>
            @Suppress("UNCHECKED_CAST")
            val lockedStmts = arr[2] as List<StatementWithCard>
            @Suppress("UNCHECKED_CAST")
            val cardTotals = arr[3] as List<CardSpendProjection>
            @Suppress("UNCHECKED_CAST")
            val catTotals = arr[4] as List<CategorySpendProjection>
            @Suppress("UNCHECKED_CAST")
            val typeTotals = arr[5] as List<ExpenseTypeSpendProjection>
            @Suppress("UNCHECKED_CAST")
            val trend = (arr[6] as List<MonthlyTotalProjection>).reversed()
            @Suppress("UNCHECKED_CAST")
            val allTxs = arr[7] as List<TransactionWithDetails>
            @Suppress("UNCHECKED_CAST")
            val secondaryTriple = arr[8] as Triple<List<TransactionWithDetails>, Long, CreditCardFilterState>
            val (unbilledTxs, unbilledTotal, filters) = secondaryTriple

            val filtered = allTxs.filter { tx ->
                val matchesCard = filters.selectedCardId == null || tx.cardId == filters.selectedCardId
                val matchesType = filters.selectedExpenseType == null || tx.expenseType == filters.selectedExpenseType
                val matchesCat = filters.selectedCategoryId == null || tx.categoryId == filters.selectedCategoryId
                val matchesQuery = filters.searchQuery.isBlank() ||
                    tx.merchantNormalized.contains(filters.searchQuery, ignoreCase = true) ||
                    tx.merchantRaw.contains(filters.searchQuery, ignoreCase = true) ||
                    tx.categoryName.contains(filters.searchQuery, ignoreCase = true)
                matchesCard && matchesType && matchesCat && matchesQuery
            }

            val filteredUnbilled = unbilledTxs.filter { tx ->
                filters.selectedCardId == null || tx.cardId == filters.selectedCardId
            }
            val scopedUnbilledTotal = if (filters.selectedCardId == null) {
                unbilledTotal
            } else {
                filteredUnbilled
                    .filter { it.direction == TransactionDirection.DEBIT && it.expenseType != ExpenseType.BILL_PAYMENT }
                    .sumOf { it.amountPaise }
            }

            val matchingParsedStmts = stmts.filter {
                it.status == StatementStatus.PARSED &&
                    (filters.selectedCardId == null || it.cardId == filters.selectedCardId)
            }
            val parsedDueTotal = matchingParsedStmts.sumOf { it.totalDuePaise }
            val paidDueTotal = matchingParsedStmts.filter { it.isPaid }.sumOf { it.totalDuePaise }

            val hasSubFilters = filters.selectedExpenseType != null ||
                filters.selectedCategoryId != null ||
                filters.searchQuery.isNotBlank()

            val spendTotal = if (!hasSubFilters) {
                parsedDueTotal
            } else {
                filtered
                    .filter { it.direction == TransactionDirection.DEBIT && it.expenseType != ExpenseType.BILL_PAYMENT }
                    .sumOf { it.amountPaise }
            }

            CreditCardsUiState(
                selectedMonth = month,
                cards = cards,
                statementsForMonth = stmts,
                statementsNeedingPassword = lockedStmts,
                cardTotals = cardTotals,
                categoryTotals = catTotals,
                expenseTypeTotals = typeTotals,
                monthlyTrend = trend,
                filteredTransactions = filtered,
                unbilledTransactions = filteredUnbilled,
                totalDuePaise = parsedDueTotal,
                paidDuePaise = paidDueTotal,
                unbilledSpendPaise = scopedUnbilledTotal,
                totalSpendPaise = spendTotal,
                hasItemSubFilters = hasSubFilters,
                filters = filters
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CreditCardsUiState())

    val bankUpiState: StateFlow<BankUpiUiState> = _selectedMonth.flatMapLatest { month ->
        combine(
            repository.observeTrackTotal(TransactionTrack.BANK_UPI, month, TransactionDirection.DEBIT),
            repository.observeTrackTotal(TransactionTrack.BANK_UPI, month, TransactionDirection.CREDIT),
            repository.observeBankModeTotals(month),
            repository.observeCategoryTotals(TransactionTrack.BANK_UPI, month),
            repository.observeRecentMonthlyTotals(TransactionTrack.BANK_UPI),
            repository.observeTransactions(TransactionTrack.BANK_UPI, month),
            _bankFilters
        ) { arr ->
            @Suppress("UNCHECKED_CAST")
            val totalDebit = arr[0] as Long
            val totalCredit = arr[1] as Long
            @Suppress("UNCHECKED_CAST")
            val modes = arr[2] as List<ModeSpendProjection>
            @Suppress("UNCHECKED_CAST")
            val cats = arr[3] as List<CategorySpendProjection>
            @Suppress("UNCHECKED_CAST")
            val trend = (arr[4] as List<MonthlyTotalProjection>).reversed()
            @Suppress("UNCHECKED_CAST")
            val allTxs = arr[5] as List<TransactionWithDetails>
            val filters = arr[6] as BankUpiFilterState

            val filtered = allTxs.filter { tx ->
                val matchesMode = filters.selectedMode == null || tx.paymentMode == filters.selectedMode
                val matchesCat = filters.selectedCategoryId == null || tx.categoryId == filters.selectedCategoryId
                val matchesDir = filters.selectedDirection == null || tx.direction == filters.selectedDirection
                val matchesQuery = filters.searchQuery.isBlank() ||
                    tx.merchantNormalized.contains(filters.searchQuery, ignoreCase = true) ||
                    tx.merchantRaw.contains(filters.searchQuery, ignoreCase = true) ||
                    tx.referenceNumber.contains(filters.searchQuery, ignoreCase = true) ||
                    tx.bankName.contains(filters.searchQuery, ignoreCase = true)
                matchesMode && matchesCat && matchesDir && matchesQuery
            }

            BankUpiUiState(
                selectedMonth = month,
                totalDebitPaise = totalDebit,
                totalCreditPaise = totalCredit,
                modeTotals = modes,
                categoryTotals = cats,
                monthlyTrend = trend,
                filteredTransactions = filtered,
                filters = filters
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BankUpiUiState())

    val settingsState: StateFlow<SettingsUiState> = combine(
        repository.observeSettings(),
        repository.observeUserProfile(),
        repository.observeAllCards(),
        repository.observeSavedVaultKeys(),
        repository.observeCategories(),
        repository.observeMerchantRules(),
        _hasSmsPermission,
        repository.observeHasCloudSyncPassphrase(),
        _aiStatus,
        _aiDownloadProgress
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        SettingsUiState(
            syncSettings = arr[0] as SyncSettings,
            userProfile = arr[1] as UserPasswordProfile,
            cards = arr[2] as List<CreditCardEntity>,
            savedVaultKeys = arr[3] as Set<String>,
            categories = arr[4] as List<CategoryEntity>,
            merchantRules = arr[5] as List<MerchantRuleEntity>,
            hasSmsPermission = arr[6] as Boolean,
            hasCloudSyncPassphrase = arr[7] as Boolean,
            aiStatus = arr[8] as OnDeviceAiStatus,
            aiDownloadProgress = arr[9] as String?
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    // --- Navigation / Month / Detail controls ---

    fun shiftMonth(delta: Long) {
        val minMonth = settingsState.value.syncSettings.syncStartYearMonth()
        val next = FinanceFormatter.shiftMonth(_selectedMonth.value, delta)
        _selectedMonth.value = if (next < minMonth) minMonth else next
    }

    fun selectMonth(yearMonth: String) {
        val minMonth = settingsState.value.syncSettings.syncStartYearMonth()
        _selectedMonth.value = if (yearMonth < minMonth) minMonth else yearMonth
    }

    fun openStatementDetail(statementId: Long) {
        _selectedStatementDetailId.value = statementId
    }

    fun closeStatementDetail() {
        _selectedStatementDetailId.value = null
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun refreshSmsPermissionStatus() {
        _hasSmsPermission.value = repository.hasSmsPermission()
    }

    fun dismissSetupGuide() {
        viewModelScope.launch { repository.setSetupGuideDismissed(true) }
    }

    // --- Filters ---

    fun setCcCardFilter(cardId: Long?) {
        _ccFilters.value = _ccFilters.value.copy(
            selectedCardId = if (_ccFilters.value.selectedCardId == cardId) null else cardId
        )
    }

    fun setCcExpenseTypeFilter(type: ExpenseType?) {
        _ccFilters.value = _ccFilters.value.copy(
            selectedExpenseType = if (_ccFilters.value.selectedExpenseType == type) null else type
        )
    }

    fun setCcCategoryFilter(categoryId: Long?) {
        _ccFilters.value = _ccFilters.value.copy(
            selectedCategoryId = if (_ccFilters.value.selectedCategoryId == categoryId) null else categoryId
        )
    }

    fun setCcSearchQuery(query: String) {
        _ccFilters.value = _ccFilters.value.copy(searchQuery = query)
    }

    fun setBankModeFilter(mode: PaymentMode?) {
        _bankFilters.value = _bankFilters.value.copy(
            selectedMode = if (_bankFilters.value.selectedMode == mode) null else mode
        )
    }

    fun setBankCategoryFilter(categoryId: Long?) {
        _bankFilters.value = _bankFilters.value.copy(
            selectedCategoryId = if (_bankFilters.value.selectedCategoryId == categoryId) null else categoryId
        )
    }

    fun setBankDirectionFilter(direction: TransactionDirection?) {
        _bankFilters.value = _bankFilters.value.copy(
            selectedDirection = if (_bankFilters.value.selectedDirection == direction) null else direction
        )
    }

    fun setBankSearchQuery(query: String) {
        _bankFilters.value = _bankFilters.value.copy(searchQuery = query)
    }

    // --- Sync Actions ---

    fun syncSmsNow(fullRescan: Boolean = false) {
        viewModelScope.launch {
            _hasSmsPermission.value = repository.hasSmsPermission()
            if (!_hasSmsPermission.value) {
                _snackbarMessage.value = "Grant SMS permission to scan UPI, NEFT, IMPS, and unbilled card alerts."
                return@launch
            }
            _isSyncing.value = true
            try {
                val summary = repository.syncSmsInbox(fullRescan = fullRescan)
                _snackbarMessage.value = buildString {
                    append("SMS sync: ${summary.newTransactions} new txns from ${summary.scannedMessages} messages")
                    if (summary.reconciledWithStatements > 0) {
                        append(" (${summary.reconciledWithStatements} matched to billed PDFs)")
                    }
                }
            } catch (e: Exception) {
                _snackbarMessage.value = "SMS sync error: ${e.localizedMessage ?: "Unknown error"}"
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun connectAndSyncGmail(fullRescan: Boolean = false) {
        pendingGmailFullRescan = fullRescan
        viewModelScope.launch {
            _isSyncing.value = true
            when (val auth = gmailAuthManager.requestAuthorization()) {
                is GmailAuthResult.Authorized -> {
                    runGmailSyncWithToken(auth.accessToken, fullRescan)
                }
                is GmailAuthResult.NeedsConsent -> {
                    _isSyncing.value = false
                    _pendingGmailConsent.value = auth.pendingIntent
                }
                is GmailAuthResult.Error -> {
                    _isSyncing.value = false
                    _snackbarMessage.value = auth.message
                }
            }
        }
    }

    fun onGmailConsentLaunched() {
        _pendingGmailConsent.value = null
    }

    fun handleGmailConsentResult(data: Intent?) {
        viewModelScope.launch {
            when (val result = gmailAuthManager.parseAuthorizationIntent(data)) {
                is GmailAuthResult.Authorized -> {
                    _isSyncing.value = true
                    runGmailSyncWithToken(result.accessToken, pendingGmailFullRescan)
                }
                is GmailAuthResult.Error -> {
                    _snackbarMessage.value = result.message
                }
                else -> Unit
            }
        }
    }

    private suspend fun runGmailSyncWithToken(accessToken: String, fullRescan: Boolean) {
        try {
            val summary = repository.syncGmailStatements(accessToken, fullRescan)
            var cloudBackedUp = false
            if (settingsState.value.syncSettings.cloudSyncEnabled) {
                val driveToken = runCatching { gmailAuthManager.getDriveAccessTokenSilently() }.getOrNull()
                if (!driveToken.isNullOrBlank()) {
                    val cloudRes = runCatching { cloudSyncManager.syncWithGoogleDrive(driveToken) }.getOrNull()
                    cloudBackedUp = cloudRes is CloudSyncOutcome.Synced
                }
            }
            _snackbarMessage.value = buildString {
                append("Gmail sync: ${summary.statementsParsed} bills parsed")
                if (summary.statementsNeedingPassword > 0) {
                    append(", ${summary.statementsNeedingPassword} need password")
                }
                if (summary.skippedNonCreditCard > 0) {
                    append(", ${summary.skippedNonCreditCard} non-CC skipped")
                }
                if (cloudBackedUp) {
                    append(" • Drive synced")
                }
            }
        } catch (e: Exception) {
            _snackbarMessage.value = "Gmail sync error: ${e.localizedMessage ?: "Check network / OAuth setup"}"
        } finally {
            _isSyncing.value = false
        }
    }

    fun syncAllSources() {
        viewModelScope.launch {
            _isSyncing.value = true
            val parts = mutableListOf<String>()
            try {
                _hasSmsPermission.value = repository.hasSmsPermission()
                if (_hasSmsPermission.value) {
                    val sms = repository.syncSmsInbox(fullRescan = false)
                    parts.add("SMS: +${sms.newTransactions} txns")
                }
                val token = gmailAuthManager.getAccessTokenSilently()
                if (!token.isNullOrBlank()) {
                    val gmail = repository.syncGmailStatements(token, fullRescan = false)
                    parts.add("Gmail: ${gmail.statementsParsed} bills parsed" +
                        if (gmail.statementsNeedingPassword > 0) " (${gmail.statementsNeedingPassword} locked)" else "")
                }
                if (settingsState.value.syncSettings.cloudSyncEnabled) {
                    val driveToken = gmailAuthManager.getDriveAccessTokenSilently()
                    if (!driveToken.isNullOrBlank()) {
                        when (val cloud = cloudSyncManager.syncWithGoogleDrive(driveToken)) {
                            is CloudSyncOutcome.Synced -> {
                                val m = cloud.mergedFromCloud
                                val restored = m.statementsRestored + m.transactionsRestored
                                parts.add(if (restored > 0) "Drive: +$restored restored" else "Drive: synced")
                            }
                            is CloudSyncOutcome.PassphraseRequired -> {
                                _cloudPassphrasePrompt.value = CloudPassphrasePromptState(
                                    mode = CloudPassphrasePromptMode.UnlockDrive(driveToken),
                                    isWrongPassphrase = cloud.wrongPreviousPassphrase
                                )
                            }
                            else -> Unit
                        }
                    }
                }
                _snackbarMessage.value = if (parts.isEmpty()) {
                    "Connect Gmail, Google Drive Sync, or SMS permission in Settings."
                } else {
                    parts.joinToString(" • ")
                }
            } catch (e: Exception) {
                _snackbarMessage.value = "Sync failed: ${e.localizedMessage}"
            } finally {
                _isSyncing.value = false
            }
        }
    }

    // --- Privacy-First Cloud Backup (Google Drive appDataFolder) & Local Sanitized Export/Import ---

    fun syncWithGoogleDrive() {
        viewModelScope.launch {
            _isSyncing.value = true
            when (val auth = gmailAuthManager.requestDriveAuthorization()) {
                is GmailAuthResult.Authorized -> {
                    runDriveSyncWithToken(auth.accessToken, overridePassphrase = null)
                }
                is GmailAuthResult.NeedsConsent -> {
                    _isSyncing.value = false
                    _pendingDriveConsent.value = auth.pendingIntent
                }
                is GmailAuthResult.Error -> {
                    _isSyncing.value = false
                    _snackbarMessage.value = auth.message
                }
            }
        }
    }

    fun onDriveConsentLaunched() {
        _pendingDriveConsent.value = null
    }

    fun handleDriveConsentResult(data: Intent?) {
        viewModelScope.launch {
            when (val result = gmailAuthManager.parseAuthorizationIntent(data)) {
                is GmailAuthResult.Authorized -> {
                    _isSyncing.value = true
                    runDriveSyncWithToken(result.accessToken, overridePassphrase = null)
                }
                is GmailAuthResult.Error -> {
                    _snackbarMessage.value = result.message
                }
                else -> Unit
            }
        }
    }

    private suspend fun runDriveSyncWithToken(accessToken: String, overridePassphrase: String?) {
        try {
            when (val outcome = cloudSyncManager.syncWithGoogleDrive(accessToken, overridePassphrase)) {
                is CloudSyncOutcome.Synced -> {
                    _cloudPassphrasePrompt.value = null
                    val kb = maxOf(1, (outcome.payloadBytes + 512) / 1024)
                    val encLabel = if (outcome.encrypted) " • AES-256" else ""
                    val m = outcome.mergedFromCloud
                    val restoredAny = m.cardsRestored > 0 || m.statementsRestored > 0 || m.transactionsRestored > 0
                    _snackbarMessage.value = if (restoredAny) {
                        "Drive synced ($kb KB$encLabel): restored ${m.statementsRestored} bills, ${m.transactionsRestored} expenses"
                    } else {
                        "Backed up to Drive ($kb KB$encLabel): ${outcome.uploadedStatements} bills, ${outcome.uploadedTransactions} expenses"
                    }
                }
                is CloudSyncOutcome.PassphraseRequired -> {
                    _cloudPassphrasePrompt.value = CloudPassphrasePromptState(
                        mode = CloudPassphrasePromptMode.UnlockDrive(accessToken),
                        isWrongPassphrase = outcome.wrongPreviousPassphrase
                    )
                }
                is CloudSyncOutcome.Error -> {
                    _snackbarMessage.value = outcome.message
                }
                else -> Unit
            }
        } finally {
            _isSyncing.value = false
        }
    }

    fun setCloudSyncEnabled(enabled: Boolean) {
        if (enabled) {
            syncWithGoogleDrive()
        } else {
            viewModelScope.launch {
                repository.setCloudSyncEnabled(false)
                _snackbarMessage.value = "Google Drive auto-sync paused"
            }
        }
    }

    fun saveCloudSyncPassphrase(passphrase: String?) {
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val silentToken = if (settingsState.value.syncSettings.cloudSyncEnabled) {
                    runCatching { gmailAuthManager.getDriveAccessTokenSilently() }.getOrNull()
                } else null
                val outcome = cloudSyncManager.updateCloudEncryptionPassphrase(passphrase, silentToken)
                when (outcome) {
                    is CloudSyncOutcome.Synced -> {
                        _snackbarMessage.value = if (outcome.encrypted) {
                            "Encryption passphrase saved & Drive backup re-encrypted."
                        } else {
                            "Passphrase removed & Drive backup updated to sanitized JSON."
                        }
                    }
                    is CloudSyncOutcome.PassphraseRequired -> {
                        if (!silentToken.isNullOrBlank()) {
                            _cloudPassphrasePrompt.value = CloudPassphrasePromptState(
                                mode = CloudPassphrasePromptMode.UnlockDrive(silentToken),
                                isWrongPassphrase = outcome.wrongPreviousPassphrase
                            )
                        }
                        _snackbarMessage.value = "Unlock your existing encrypted Drive backup first."
                    }
                    is CloudSyncOutcome.Error -> {
                        _snackbarMessage.value = outcome.message
                    }
                    else -> {
                        _snackbarMessage.value = if (!passphrase.isNullOrBlank()) {
                            "Encryption passphrase saved locally (AES-256-GCM)."
                        } else {
                            "Sync passphrase removed. Backups will use gzipped sanitized JSON."
                        }
                    }
                }
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun exportLocalBackup(uri: Uri) {
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                when (val outcome = cloudSyncManager.exportToLocalUri(uri)) {
                    is CloudSyncOutcome.ExportedLocal -> {
                        val kb = maxOf(1, (outcome.payloadBytes + 512) / 1024)
                        val encLabel = if (outcome.encrypted) " • AES-256" else ""
                        _snackbarMessage.value = "Exported sanitized backup ($kb KB$encLabel): ${outcome.statementsCount} bills, ${outcome.transactionsCount} expenses"
                    }
                    is CloudSyncOutcome.Error -> {
                        _snackbarMessage.value = outcome.message
                    }
                    else -> Unit
                }
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun importLocalBackup(uri: Uri, overridePassphrase: String? = null) {
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                when (val outcome = cloudSyncManager.importFromLocalUri(uri, overridePassphrase)) {
                    is CloudSyncOutcome.ImportedLocal -> {
                        _cloudPassphrasePrompt.value = null
                        val m = outcome.mergeSummary
                        _snackbarMessage.value = "Imported backup: restored ${m.cardsRestored} cards, ${m.statementsRestored} bills, ${m.transactionsRestored} expenses"
                    }
                    is CloudSyncOutcome.PassphraseRequired -> {
                        _cloudPassphrasePrompt.value = CloudPassphrasePromptState(
                            mode = CloudPassphrasePromptMode.UnlockLocalFile(uri),
                            isWrongPassphrase = outcome.wrongPreviousPassphrase
                        )
                    }
                    is CloudSyncOutcome.Error -> {
                        _snackbarMessage.value = outcome.message
                    }
                    else -> Unit
                }
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun submitCloudUnlockPassphrase(passphrase: String) {
        val current = _cloudPassphrasePrompt.value ?: return
        if (passphrase.isBlank()) return
        when (val mode = current.mode) {
            is CloudPassphrasePromptMode.UnlockDrive -> {
                viewModelScope.launch {
                    _isSyncing.value = true
                    runDriveSyncWithToken(mode.accessToken, overridePassphrase = passphrase)
                }
            }
            is CloudPassphrasePromptMode.UnlockLocalFile -> {
                importLocalBackup(mode.uri, overridePassphrase = passphrase)
            }
        }
    }

    fun dismissCloudPassphrasePrompt() {
        _cloudPassphrasePrompt.value = null
    }

    // --- Manual PDF Import, Re-parse & Password Unlock ---

    fun importPdfFromUri(uri: Uri) {
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                when (val outcome = repository.importLocalPdf(uri)) {
                    is PdfImportOutcome.Success -> {
                        _snackbarMessage.value = buildString {
                            append("Imported ${outcome.cardName}: ${outcome.transactionsCount} items, Due ${FinanceFormatter.formatInr(outcome.totalDuePaise)}")
                            if (outcome.reconciledSmsCount > 0) {
                                append(" (${outcome.reconciledSmsCount} SMS reconciled)")
                            }
                        }
                    }
                    is PdfImportOutcome.NeedsPassword -> {
                        _passwordError.value = null
                        _passwordPromptTarget.value = StatementWithCard(
                            statementId = outcome.statementId,
                            cardId = 0L,
                            bankName = outcome.cardName,
                            issuer = BankIssuer.OTHER,
                            cardName = outcome.cardName,
                            last4Digits = "",
                            statementMonth = _selectedMonth.value,
                            statementDateMillis = 0L,
                            dueDateMillis = 0L,
                            totalDuePaise = 0L,
                            minimumDuePaise = 0L,
                            status = StatementStatus.NEEDS_PASSWORD,
                            isPaid = false,
                            paidDateMillis = null,
                            passwordHintSnippet = outcome.hint,
                            emailSubject = "Imported Credit Card Statement PDF",
                            cachedPdfPath = "",
                            errorMessage = null
                        )
                    }
                    is PdfImportOutcome.IgnoredNonCreditCard -> {
                        _snackbarMessage.value = "Skipped: ${outcome.reason}"
                    }
                    is PdfImportOutcome.Failure -> {
                        _snackbarMessage.value = outcome.message
                    }
                }
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun reparseStatement(statementId: Long) {
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                when (val outcome = repository.reparseStatement(statementId)) {
                    is PdfImportOutcome.Success -> {
                        _snackbarMessage.value = "Re-parsed ${outcome.cardName}: ${outcome.transactionsCount} items, Due ${FinanceFormatter.formatInr(outcome.totalDuePaise)}"
                    }
                    is PdfImportOutcome.NeedsPassword -> {
                        _snackbarMessage.value = "PDF needs password to re-parse."
                    }
                    is PdfImportOutcome.IgnoredNonCreditCard -> {
                        _snackbarMessage.value = outcome.reason
                    }
                    is PdfImportOutcome.Failure -> {
                        _snackbarMessage.value = outcome.message
                    }
                }
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun reparseAllCachedStatements() {
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val count = repository.reparseAllCachedStatements()
                _snackbarMessage.value = "Re-parsed $count cached credit card statement(s)."
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun openPasswordPrompt(statement: StatementWithCard) {
        _passwordError.value = statement.errorMessage
        _passwordPromptTarget.value = statement
    }

    fun dismissPasswordPrompt() {
        _passwordPromptTarget.value = null
        _passwordError.value = null
    }

    fun submitStatementPassword(statementId: Long, password: String) {
        if (password.isBlank()) {
            _passwordError.value = "Please enter the PDF password"
            return
        }
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                when (val outcome = repository.unlockStatementWithPassword(statementId, password)) {
                    is PdfImportOutcome.Success -> {
                        _passwordPromptTarget.value = null
                        _passwordError.value = null
                        _snackbarMessage.value = "Unlocked ${outcome.cardName} (${outcome.transactionsCount} items). Password saved for future bills!"
                    }
                    is PdfImportOutcome.NeedsPassword -> {
                        _passwordError.value = "Incorrect password. Check the hint and try again."
                    }
                    is PdfImportOutcome.IgnoredNonCreditCard -> {
                        _passwordPromptTarget.value = null
                        _passwordError.value = null
                        _snackbarMessage.value = "Removed: ${outcome.reason}"
                    }
                    is PdfImportOutcome.Failure -> {
                        _passwordError.value = outcome.message
                    }
                }
            } finally {
                _isSyncing.value = false
            }
        }
    }

    // --- Recategorize, Paid status, Vault & Settings ---

    fun openRecategorize(tx: TransactionWithDetails) {
        _recategorizeTarget.value = tx
    }

    fun dismissRecategorize() {
        _recategorizeTarget.value = null
    }

    fun saveTransactionCategory(
        tx: TransactionWithDetails,
        categoryId: Long,
        applyToMerchant: Boolean,
        newTrack: TransactionTrack? = null
    ) {
        viewModelScope.launch {
            repository.recategorizeTransaction(
                txId = tx.id,
                merchantNormalized = tx.merchantNormalized,
                newCategoryId = categoryId,
                applyToAllFromMerchant = applyToMerchant,
                newTrack = newTrack
            )
            _recategorizeTarget.value = null
            _snackbarMessage.value = when {
                newTrack != null && newTrack != tx.track -> {
                    val dest = if (newTrack == TransactionTrack.BANK_UPI) "Bank & UPI" else "Credit Cards"
                    "Moved to $dest & updated category"
                }
                applyToMerchant -> "Updated category & saved rule for ${tx.merchantNormalized}"
                else -> "Category updated"
            }
        }
    }

    fun toggleStatementPaid(statementId: Long, isPaid: Boolean) {
        viewModelScope.launch {
            repository.toggleStatementPaid(statementId, isPaid)
        }
    }

    fun dismissLockedStatement(statementId: Long) {
        viewModelScope.launch {
            repository.dismissLockedStatement(statementId)
            _snackbarMessage.value = "Dismissed locked PDF"
        }
    }

    fun autoUnlockPendingStatements() {
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val res = repository.retryUnlockAllPendingStatements()
                _snackbarMessage.value = when {
                    res.unlockedCount > 0 && res.discardedNonCreditCardCount > 0 ->
                        "Unlocked ${res.unlockedCount} bill(s) & removed ${res.discardedNonCreditCardCount} non-CC PDF(s)!"
                    res.unlockedCount > 0 ->
                        "Auto-unlocked ${res.unlockedCount} credit card bill(s)! Passwords saved for future months."
                    res.discardedNonCreditCardCount > 0 ->
                        "AI filtered out ${res.discardedNonCreditCardCount} non-credit-card PDF(s)."
                    else ->
                        "Could not auto-unlock remaining PDF(s). Register your cards with last 4 digits or enter password once."
                }
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun registerOrUpdateCard(
        existingCardId: Long?,
        issuer: BankIssuer,
        cardName: String,
        last4Digits: String,
        optionalPassword: String?
    ) {
        viewModelScope.launch {
            val saved = repository.registerOrUpdateCard(
                existingCardId = existingCardId,
                issuer = issuer,
                cardName = cardName,
                last4Digits = last4Digits,
                optionalPassword = optionalPassword
            )
            val res = repository.retryUnlockAllPendingStatements()
            _snackbarMessage.value = if (res.unlockedCount > 0) {
                "Saved ${saved.cardName} & auto-unlocked ${res.unlockedCount} bill(s)!"
            } else {
                "Saved ${saved.cardName}"
            }
        }
    }

    fun deleteCard(card: CreditCardEntity) {
        viewModelScope.launch {
            repository.deleteCard(card)
            _snackbarMessage.value = "Deleted ${card.cardName} and its imported statements"
        }
    }

    fun resetImportedStatementsAndUnregisteredCards() {
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                repository.resetImportedStatementsAndUnregisteredCards()
                _snackbarMessage.value = "Cleared mis-imported cards & statements. Your registered cards & UPI/Bank SMS are kept."
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun setSyncStartDate(isoDate: String, pruneOlder: Boolean) {
        viewModelScope.launch {
            repository.setSyncStartDateIso(isoDate, pruneOlder)
            val minMonth = isoDate.take(7)
            if (_selectedMonth.value < minMonth) {
                _selectedMonth.value = minMonth
            }
            _snackbarMessage.value = if (pruneOlder) {
                "Sync start set to ${FinanceFormatter.formatIsoDateDisplay(isoDate)} and older data cleared."
            } else {
                "Sync start set to ${FinanceFormatter.formatIsoDateDisplay(isoDate)}."
            }
        }
    }

    fun setOnlyRegisteredCards(enabled: Boolean) {
        viewModelScope.launch { repository.setOnlyRegisteredCards(enabled) }
    }

    fun setUseOnDeviceAiAssist(enabled: Boolean) {
        viewModelScope.launch { repository.setUseOnDeviceAiAssist(enabled) }
    }

    fun downloadOnDeviceAiModel() {
        viewModelScope.launch {
            repository.downloadOnDeviceAiModel().collect { progress ->
                _aiDownloadProgress.value = progress
            }
            _aiStatus.value = repository.checkOnDeviceAiStatus()
            _aiDownloadProgress.value = null
            _snackbarMessage.value = "On-device Gemini Nano status: ${_aiStatus.value.displayLabel}"
        }
    }

    fun reclassifyAllSmsWithAi() {
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val res = repository.reclassifyAllSmsWithOnDeviceAi()
                _aiStatus.value = repository.checkOnDeviceAiStatus()
                _snackbarMessage.value = if (!res.aiAvailable) {
                    if (res.billsMarkedPaid > 0) {
                        "Gemini Nano not ready on this device; deterministic rules marked ${res.billsMarkedPaid} bill(s) paid."
                    } else {
                        "On-device Gemini Nano is ${_aiStatus.value.displayLabel}. Download it above (on supported devices) or use deterministic rules."
                    }
                } else {
                    buildString {
                        append("Gemini Nano checked ${res.evaluated} SMS(s): ${res.updated} updated")
                        if (res.movedOutOfCards > 0) append(", ${res.movedOutOfCards} moved to Bank & UPI")
                        if (res.removedNoise > 0) append(", ${res.removedNoise} reminders removed")
                        if (res.billsMarkedPaid > 0) append(", ${res.billsMarkedPaid} bill(s) marked paid")
                    }
                }
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun saveCardPassword(card: CreditCardEntity, password: String) {
        viewModelScope.launch {
            repository.saveCardPasswordManually(card, password)
            val res = repository.retryUnlockAllPendingStatements()
            _snackbarMessage.value = if (res.unlockedCount > 0) {
                "Saved password & unlocked ${res.unlockedCount} bill(s) for ${card.cardName}"
            } else {
                "Saved encrypted password for ${card.cardName}"
            }
        }
    }

    fun deleteCardPassword(card: CreditCardEntity) {
        viewModelScope.launch {
            repository.deleteCardPassword(card)
            _snackbarMessage.value = "Removed saved password for ${card.cardName}"
        }
    }

    fun saveUserProfile(profile: UserPasswordProfile) {
        viewModelScope.launch {
            repository.saveUserProfile(profile)
            val res = repository.retryUnlockAllPendingStatements()
            _snackbarMessage.value = if (res.unlockedCount > 0) {
                "Profile saved & auto-unlocked ${res.unlockedCount} credit card bill(s)!"
            } else {
                "Auto-unlock profile saved encrypted on device"
            }
        }
    }

    fun setAutoBackgroundSync(enabled: Boolean) {
        viewModelScope.launch {
            repository.setAutoBackgroundSync(enabled)
            if (enabled) {
                FinanceSyncWorker.schedulePeriodicSync(appContext)
            } else {
                FinanceSyncWorker.cancelPeriodicSync(appContext)
            }
        }
    }

    fun addCustomCategory(name: String, colorHex: Long) {
        viewModelScope.launch {
            repository.addCustomCategory(name, colorHex)
            _snackbarMessage.value = "Added category \"$name\""
        }
    }

    fun updateStatementAmounts(statementId: Long, totalDuePaise: Long, minimumDuePaise: Long) {
        viewModelScope.launch {
            repository.updateStatementAmounts(statementId, totalDuePaise, minimumDuePaise)
            _snackbarMessage.value = "Updated bill due to ${FinanceFormatter.formatInr(totalDuePaise)}"
        }
    }

    fun deleteMerchantRule(rule: MerchantRuleEntity) {
        viewModelScope.launch {
            repository.deleteMerchantRule(rule)
        }
    }

    class Factory(
        private val appContext: Context,
        private val container: AppContainer
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return FinpaViewModel(
                appContext = appContext,
                repository = container.repository,
                gmailAuthManager = container.gmailAuthManager,
                cloudSyncManager = container.cloudSyncManager
            ) as T
        }
    }
}
