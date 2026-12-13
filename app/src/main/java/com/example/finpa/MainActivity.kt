package com.example.finpa

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.finpa.ui.FinpaViewModel
import com.example.finpa.ui.bankupi.BankUpiScreen
import com.example.finpa.ui.components.CloudSyncPassphraseDialog
import com.example.finpa.ui.components.PdfPasswordPromptDialog
import com.example.finpa.ui.components.RecategorizeTransactionDialog
import com.example.finpa.ui.components.StatementDetailModalSheet
import com.example.finpa.ui.creditcards.CreditCardsScreen
import com.example.finpa.ui.overview.OverviewScreen
import com.example.finpa.ui.settings.SettingsScreen
import com.example.finpa.ui.theme.FinpaTheme

private enum class FinpaTab(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    OVERVIEW("overview", "Overview", Icons.Filled.Dashboard),
    CREDIT_CARDS("credit_cards", "Cards", Icons.Filled.CreditCard),
    BANK_UPI("bank_upi", "Bank & UPI", Icons.Filled.AccountBalance),
    SETTINGS("settings", "Settings", Icons.Filled.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as FinpaApplication
        setContent {
            FinpaTheme {
                FinpaAppRoot(container = app.container)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FinpaAppRoot(container: AppContainer) {
    val context = LocalContext.current
    val vm: FinpaViewModel = viewModel(
        factory = FinpaViewModel.Factory(context.applicationContext, container)
    )

    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val isSyncing by vm.isSyncing.collectAsStateWithLifecycle()
    val snackbarMessage by vm.snackbarMessage.collectAsStateWithLifecycle()
    val pendingConsent by vm.pendingGmailConsent.collectAsStateWithLifecycle()
    val pendingDriveConsent by vm.pendingDriveConsent.collectAsStateWithLifecycle()
    val cloudPassphrasePrompt by vm.cloudPassphrasePrompt.collectAsStateWithLifecycle()
    val passwordPrompt by vm.passwordPromptTarget.collectAsStateWithLifecycle()
    val passwordError by vm.passwordError.collectAsStateWithLifecycle()
    val recategorizeTarget by vm.recategorizeTarget.collectAsStateWithLifecycle()
    val statementDetail by vm.statementDetailState.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()

    val overviewState by vm.overviewState.collectAsStateWithLifecycle()
    val creditCardsState by vm.creditCardsState.collectAsStateWithLifecycle()
    val bankUpiState by vm.bankUpiState.collectAsStateWithLifecycle()
    val settingsState by vm.settingsState.collectAsStateWithLifecycle()

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        vm.refreshSmsPermissionStatus()
        if (results[Manifest.permission.READ_SMS] == true) {
            vm.syncSmsNow(fullRescan = true)
        }
    }

    val gmailConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        vm.handleGmailConsentResult(result.data)
    }

    val driveConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        vm.handleDriveConsentResult(result.data)
    }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.importPdfFromUri(uri)
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            vm.exportLocalBackup(uri)
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.importLocalBackup(uri)
        }
    }

    LaunchedEffect(pendingConsent) {
        val intent = pendingConsent ?: return@LaunchedEffect
        vm.onGmailConsentLaunched()
        gmailConsentLauncher.launch(IntentSenderRequest.Builder(intent).build())
    }

    LaunchedEffect(pendingDriveConsent) {
        val intent = pendingDriveConsent ?: return@LaunchedEffect
        vm.onDriveConsentLaunched()
        driveConsentLauncher.launch(IntentSenderRequest.Builder(intent).build())
    }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        vm.consumeSnackbar()
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: FinpaTab.OVERVIEW.route
    val currentTab = FinpaTab.entries.firstOrNull { it.route == currentRoute } ?: FinpaTab.OVERVIEW

    fun navigateToTab(tab: FinpaTab) {
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val requestSmsPermissions = {
        smsPermissionLauncher.launch(
            arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
        )
    }

    val launchPdfPicker = {
        pdfPickerLauncher.launch(arrayOf("application/pdf"))
    }

    val launchExportBackup = {
        exportBackupLauncher.launch("finpa_backup_sanitized.finpa")
    }

    val launchImportBackup = {
        importBackupLauncher.launch(arrayOf("application/octet-stream", "application/json", "*/*"))
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (currentTab == FinpaTab.OVERVIEW) "Finpa" else currentTab.label,
                        fontWeight = FontWeight.Bold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                actions = {
                    if (isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 16.dp)
                                .size(22.dp),
                            strokeWidth = 2.5.dp
                        )
                    } else {
                        IconButton(onClick = { vm.syncAllSources() }) {
                            Icon(Icons.Filled.Sync, contentDescription = "Sync all")
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                FinpaTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute == tab.route,
                        onClick = { navigateToTab(tab) },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            NavHost(
                navController = navController,
                startDestination = FinpaTab.OVERVIEW.route
            ) {
                composable(FinpaTab.OVERVIEW.route) {
                    OverviewScreen(
                        state = overviewState,
                        isSyncing = isSyncing,
                        onPrevMonth = { vm.shiftMonth(-1) },
                        onNextMonth = { vm.shiftMonth(1) },
                        onSyncAll = { vm.syncAllSources() },
                        onImportPdf = launchPdfPicker,
                        onAutoUnlockAll = { vm.autoUnlockPendingStatements() },
                        onUnlockStatement = { vm.openPasswordPrompt(it) },
                        onDismissLockedStatement = { vm.dismissLockedStatement(it) },
                        onStatementClick = { vm.openStatementDetail(it) },
                        onToggleBillPaid = { id, paid -> vm.toggleStatementPaid(id, paid) },
                        onTransactionClick = { vm.openRecategorize(it) },
                        onDismissSetupGuide = { vm.dismissSetupGuide() },
                        onConnectGmail = { vm.connectAndSyncGmail(fullRescan = false) },
                        onRestoreFromDrive = { vm.syncWithGoogleDrive() },
                        onNavigateToCards = { navigateToTab(FinpaTab.CREDIT_CARDS) },
                        onNavigateToBankUpi = { navigateToTab(FinpaTab.BANK_UPI) },
                        onNavigateToSettings = { navigateToTab(FinpaTab.SETTINGS) }
                    )
                }

                composable(FinpaTab.CREDIT_CARDS.route) {
                    CreditCardsScreen(
                        state = creditCardsState,
                        isSyncing = isSyncing,
                        onPrevMonth = { vm.shiftMonth(-1) },
                        onNextMonth = { vm.shiftMonth(1) },
                        onSelectMonth = { vm.selectMonth(it) },
                        onSyncGmail = { vm.connectAndSyncGmail(fullRescan = false) },
                        onImportPdf = launchPdfPicker,
                        onSelectCard = { vm.setCcCardFilter(it) },
                        onSelectExpenseType = { vm.setCcExpenseTypeFilter(it) },
                        onSelectCategory = { vm.setCcCategoryFilter(it) },
                        onSearchChange = { vm.setCcSearchQuery(it) },
                        onStatementClick = { vm.openStatementDetail(it) },
                        onUnlockStatement = { vm.openPasswordPrompt(it) },
                        onDismissLockedStatement = { vm.dismissLockedStatement(it) },
                        onTogglePaid = { id, paid -> vm.toggleStatementPaid(id, paid) },
                        onEditStatementAmounts = { id, totalDue, minDue -> vm.updateStatementAmounts(id, totalDue, minDue) },
                        onTransactionClick = { vm.openRecategorize(it) }
                    )
                }

                composable(FinpaTab.BANK_UPI.route) {
                    BankUpiScreen(
                        state = bankUpiState,
                        isSyncing = isSyncing,
                        hasSmsPermission = settingsState.hasSmsPermission,
                        onPrevMonth = { vm.shiftMonth(-1) },
                        onNextMonth = { vm.shiftMonth(1) },
                        onSelectMonth = { vm.selectMonth(it) },
                        onScanSms = { vm.syncSmsNow(fullRescan = false) },
                        onRequestSmsPermission = requestSmsPermissions,
                        onSelectMode = { vm.setBankModeFilter(it) },
                        onSelectCategory = { vm.setBankCategoryFilter(it) },
                        onSelectDirection = { vm.setBankDirectionFilter(it) },
                        onSearchChange = { vm.setBankSearchQuery(it) },
                        onTransactionClick = { vm.openRecategorize(it) }
                    )
                }

                composable(FinpaTab.SETTINGS.route) {
                    SettingsScreen(
                        state = settingsState,
                        isSyncing = isSyncing,
                        onConnectGmail = { full -> vm.connectAndSyncGmail(fullRescan = full) },
                        onRequestSmsPermission = requestSmsPermissions,
                        onSyncSms = { full -> vm.syncSmsNow(fullRescan = full) },
                        onRegisterOrUpdateCard = { id, issuer, name, last4, pwd ->
                            vm.registerOrUpdateCard(id, issuer, name, last4, pwd)
                        },
                        onDeleteCard = { card -> vm.deleteCard(card) },
                        onResetUnregisteredStatements = { vm.resetImportedStatementsAndUnregisteredCards() },
                        onReparseAllStatements = { vm.reparseAllCachedStatements() },
                        onSetSyncStartDate = { iso, prune -> vm.setSyncStartDate(iso, prune) },
                        onToggleOnlyRegisteredCards = { vm.setOnlyRegisteredCards(it) },
                        onToggleOnDeviceAi = { vm.setUseOnDeviceAiAssist(it) },
                        onDownloadOnDeviceAi = { vm.downloadOnDeviceAiModel() },
                        onReclassifyAllSmsWithAi = { vm.reclassifyAllSmsWithAi() },
                        onSaveCardPassword = { card, pwd -> vm.saveCardPassword(card, pwd) },
                        onDeleteCardPassword = { card -> vm.deleteCardPassword(card) },
                        onSaveUserProfile = { profile -> vm.saveUserProfile(profile) },
                        onToggleAutoSync = { enabled -> vm.setAutoBackgroundSync(enabled) },
                        onToggleCloudSync = { enabled -> vm.setCloudSyncEnabled(enabled) },
                        onSyncCloudNow = { vm.syncWithGoogleDrive() },
                        onSaveCloudPassphrase = { passphrase -> vm.saveCloudSyncPassphrase(passphrase) },
                        onExportBackupFile = launchExportBackup,
                        onImportBackupFile = launchImportBackup,
                        onAddCategory = { name, color -> vm.addCustomCategory(name, color) },
                        onDeleteRule = { rule -> vm.deleteMerchantRule(rule) }
                    )
                }
            }
        }
    }

    // Statement Detail Drill-Down Modal Sheet (Balance Breakdown, Reconciliation, Re-parse, Diagnostics)
    statementDetail?.let { detail ->
        StatementDetailModalSheet(
            state = detail,
            isSyncing = isSyncing,
            onTogglePaid = { id, paid -> vm.toggleStatementPaid(id, paid) },
            onReparse = { id -> vm.reparseStatement(id) },
            onEditAmounts = { id, total, min -> vm.updateStatementAmounts(id, total, min) },
            onTransactionClick = { vm.openRecategorize(it) },
            onDismiss = { vm.closeStatementDetail() }
        )
    }

    // One-time PDF Password Unlock Dialog
    passwordPrompt?.let { stmt ->
        PdfPasswordPromptDialog(
            statement = stmt,
            errorMessage = passwordError,
            onSubmit = { id, pwd -> vm.submitStatementPassword(id, pwd) },
            onDismiss = { vm.dismissPasswordPrompt() }
        )
    }

    // Recategorize / Move Track Transaction Dialog
    recategorizeTarget?.let { tx ->
        RecategorizeTransactionDialog(
            transaction = tx,
            categories = categories,
            onConfirm = { catId, applyAll, newTrack -> vm.saveTransactionCategory(tx, catId, applyAll, newTrack) },
            onDismiss = { vm.dismissRecategorize() }
        )
    }

    // Encrypted Cloud / Local Backup Passphrase Unlock Dialog
    cloudPassphrasePrompt?.let { prompt ->
        CloudSyncPassphraseDialog(
            isUnlockMode = true,
            errorMessage = if (prompt.isWrongPassphrase) "Incorrect passphrase. Please try again." else null,
            onSubmit = { passphrase -> vm.submitCloudUnlockPassphrase(passphrase) },
            onDismiss = { vm.dismissCloudPassphrasePrompt() }
        )
    }
}
