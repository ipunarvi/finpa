package com.example.finpa.ui.overview

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.finpa.data.local.StatementWithCard
import com.example.finpa.data.local.TransactionWithDetails
import com.example.finpa.domain.model.FinanceFormatter
import com.example.finpa.ui.OverviewUiState
import com.example.finpa.ui.components.BillPaymentProgressBar
import com.example.finpa.ui.components.CategoryBreakdownList
import com.example.finpa.ui.components.CategoryDonutChart
import com.example.finpa.ui.components.DueCountdownBadge
import com.example.finpa.ui.components.FinpaPreviewData
import com.example.finpa.ui.components.MonthSelectorBar
import com.example.finpa.ui.components.ReconciliationBadge
import com.example.finpa.ui.components.TransactionRowItem
import com.example.finpa.ui.theme.CreditGreen
import com.example.finpa.ui.theme.FinpaTheme
import com.example.finpa.ui.theme.WarningAmber

@Composable
fun OverviewScreen(
    state: OverviewUiState,
    isSyncing: Boolean,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSyncAll: () -> Unit,
    onImportPdf: () -> Unit,
    onAutoUnlockAll: () -> Unit,
    onUnlockStatement: (StatementWithCard) -> Unit,
    onDismissLockedStatement: (Long) -> Unit,
    onStatementClick: (Long) -> Unit,
    onToggleBillPaid: (Long, Boolean) -> Unit,
    onTransactionClick: (TransactionWithDetails) -> Unit,
    onDismissSetupGuide: () -> Unit,
    onConnectGmail: () -> Unit,
    onRestoreFromDrive: () -> Unit,
    onNavigateToCards: () -> Unit,
    onNavigateToBankUpi: () -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val combinedSpend = state.creditCardSpendPaise + state.bankUpiSpendPaise

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            MonthSelectorBar(
                selectedMonth = state.selectedMonth,
                onPreviousMonth = onPrevMonth,
                onNextMonth = onNextMonth
            )
        }

        // Lightweight Non-Blocking First-Run Setup Card
        if (state.showSetupGuide) {
            item {
                SetupChecklistCard(
                    hasCloudSync = state.cloudSyncEnabled,
                    hasGmail = state.hasConnectedGmail,
                    hasProfile = state.hasConfiguredProfile,
                    syncStartDateIso = state.syncStartDateIso,
                    onRestoreFromDrive = onRestoreFromDrive,
                    onConnectGmail = onConnectGmail,
                    onOpenSettings = onNavigateToSettings,
                    onDismiss = onDismissSetupGuide
                )
            }
        }

        // Action banner if any Credit Card PDF needs one-time password
        if (state.statementsNeedingPassword.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${state.statementsNeedingPassword.size} Credit Card Bill PDF(s) Need Password",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        Text(
                            text = "Try auto-unlocking from email hints + your profile, or enter once to reuse every month.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        OutlinedButton(
                            onClick = onAutoUnlockAll,
                            enabled = !isSyncing,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Auto-Unlock Using Name, DOB & Email Hints")
                        }
                        state.statementsNeedingPassword.take(4).forEach { locked ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${locked.cardName} (${FinanceFormatter.formatMonthDisplay(locked.statementMonth)})",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { onDismissLockedStatement(locked.statementId) }) {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = "Ignore PDF",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Button(
                                    onClick = { onUnlockStatement(locked) },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                ) {
                                    Text("Unlock")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Credit-Card-First Consolidated Hero Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Credit Cards Billed (${FinanceFormatter.formatMonthDisplay(state.selectedMonth)})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                        if (state.unbilledCreditCardPaise > 0L) {
                            Surface(
                                onClick = onNavigateToCards,
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Schedule,
                                        contentDescription = null,
                                        tint = WarningAmber,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "Unbilled ${FinanceFormatter.formatInr(state.unbilledCreditCardPaise)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = FinanceFormatter.formatInr(state.creditCardSpendPaise),
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )

                    if (state.creditCardSpendPaise > 0L) {
                        Spacer(modifier = Modifier.height(10.dp))
                        BillPaymentProgressBar(
                            totalDuePaise = state.creditCardSpendPaise,
                            paidDuePaise = state.creditCardPaidPaise,
                            labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f),
                            fillColor = CreditGreen
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TrackSplitTile(
                            title = "Combined Outflow",
                            amount = FinanceFormatter.formatInr(combinedSpend),
                            subtitle = "${state.unpaidStatements.size} unpaid bill(s)",
                            icon = Icons.Filled.CreditCard,
                            onClick = onNavigateToCards,
                            modifier = Modifier.weight(1f)
                        )
                        TrackSplitTile(
                            title = "Bank & UPI (SMS)",
                            amount = FinanceFormatter.formatInr(state.bankUpiSpendPaise),
                            subtitle = if (state.bankUpiIncomePaise > 0L) {
                                "+${FinanceFormatter.formatInr(state.bankUpiIncomePaise)} in"
                            } else {
                                "Optional track"
                            },
                            icon = Icons.Filled.AccountBalance,
                            onClick = onNavigateToBankUpi,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Quick Actions Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onSyncAll,
                    enabled = !isSyncing,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isSyncing) "Syncing..." else "Sync All")
                }
                OutlinedButton(
                    onClick = onImportPdf,
                    enabled = !isSyncing,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import CC PDF")
                }
            }
        }

        // Always-Visible Unpaid Credit Card Bills Across All Months (Sorted by Due Date)
        if (state.unpaidStatements.isNotEmpty()) {
            val totalUnpaidDue = state.unpaidStatements.sumOf { it.totalDuePaise }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Bills Due Soon",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Tap any bill for breakdown & reconciliation",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = FinanceFormatter.formatInr(totalUnpaidDue),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            items(state.unpaidStatements, key = { "due_${it.statementId}" }) { stmt ->
                val accent = Color(stmt.issuer.accentColorHex)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onStatementClick(stmt.statementId) },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(5.dp)
                                .fillMaxHeight()
                                .background(accent)
                        )
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = stmt.cardName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Due ${FinanceFormatter.formatDate(stmt.dueDateMillis)} • Min ${FinanceFormatter.formatInr(stmt.minimumDuePaise)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    DueCountdownBadge(dueDateMillis = stmt.dueDateMillis, isPaid = stmt.isPaid)
                                    ReconciliationBadge(
                                        status = stmt.reconciliationStatus,
                                        deltaPaise = stmt.reconciliationDeltaPaise
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = FinanceFormatter.formatInr(stmt.totalDuePaise),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                FilledTonalButton(
                                    onClick = { onToggleBillPaid(stmt.statementId, true) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Mark Paid", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Top Spending Categories Chart + Breakdown
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Where You Spent",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "All Categories",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    if (state.topCategories.isEmpty()) {
                        Text(
                            text = "No expenses recorded for ${FinanceFormatter.formatMonthDisplay(state.selectedMonth)}.\nTap Sync All, connect Gmail, or import a Credit Card PDF.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp)
                        )
                    } else {
                        CategoryDonutChart(
                            categories = state.topCategories,
                            centerLabel = "Total Due & Spend",
                            centerAmountPaise = combinedSpend
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        CategoryBreakdownList(
                            categories = state.topCategories.take(6)
                        )
                    }
                }
            }
        }

        // Recent Transactions
        if (state.recentTransactions.isNotEmpty()) {
            item {
                Text(
                    text = "Recent Transactions (Tap to Categorize)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(state.recentTransactions, key = { "recent_${it.id}" }) { tx ->
                TransactionRowItem(tx = tx, onClick = { onTransactionClick(tx) })
            }
        }
    }
}

@Composable
private fun SetupChecklistCard(
    hasCloudSync: Boolean,
    hasGmail: Boolean,
    hasProfile: Boolean,
    syncStartDateIso: String,
    onRestoreFromDrive: () -> Unit,
    onConnectGmail: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Quick Setup (100% On-Device)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Dismiss setup card",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            SetupChecklistRow(
                done = hasCloudSync,
                label = if (hasCloudSync) {
                    "Synced with private Google Drive backup"
                } else {
                    "Already used Finpa? Restore sanitized bills from Drive"
                },
                actionLabel = if (hasCloudSync) "Sync" else "Restore",
                onAction = onRestoreFromDrive
            )
            SetupChecklistRow(
                done = hasGmail,
                label = if (hasGmail) "Gmail read-only connected" else "Connect Gmail to auto-fetch CC PDF statements",
                actionLabel = if (hasGmail) null else "Connect",
                onAction = onConnectGmail
            )
            SetupChecklistRow(
                done = hasProfile,
                label = if (hasProfile) "Encrypted auto-unlock profile saved" else "Save Name & DOB locally to auto-unlock PDFs",
                actionLabel = if (hasProfile) null else "Set Up",
                onAction = onOpenSettings
            )
            SetupChecklistRow(
                done = true,
                label = "Sync start date: ${FinanceFormatter.formatIsoDateDisplay(syncStartDateIso)}",
                actionLabel = "Change",
                onAction = onOpenSettings
            )
        }
    }
}

@Composable
private fun SetupChecklistRow(
    done: Boolean,
    label: String,
    actionLabel: String?,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (done) CreditGreen else MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(17.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
        if (actionLabel != null) {
            FilledTonalButton(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun TrackSplitTile(
    title: String,
    amount: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = amount,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Preview(name = "Overview - Light", showBackground = true)
@Preview(name = "Overview - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun OverviewScreenPreview() {
    FinpaTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            OverviewScreen(
                state = FinpaPreviewData.sampleOverviewState,
                isSyncing = false,
                onPrevMonth = {},
                onNextMonth = {},
                onSyncAll = {},
                onImportPdf = {},
                onAutoUnlockAll = {},
                onUnlockStatement = {},
                onDismissLockedStatement = {},
                onStatementClick = {},
                onToggleBillPaid = { _, _ -> },
                onTransactionClick = {},
                onDismissSetupGuide = {},
                onConnectGmail = {},
                onRestoreFromDrive = {},
                onNavigateToCards = {},
                onNavigateToBankUpi = {},
                onNavigateToSettings = {}
            )
        }
    }
}

@Preview(name = "Overview Fresh Setup - Light", showBackground = true)
@Composable
private fun OverviewScreenFreshPreview() {
    FinpaTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            OverviewScreen(
                state = FinpaPreviewData.sampleFreshOverviewState,
                isSyncing = false,
                onPrevMonth = {},
                onNextMonth = {},
                onSyncAll = {},
                onImportPdf = {},
                onAutoUnlockAll = {},
                onUnlockStatement = {},
                onDismissLockedStatement = {},
                onStatementClick = {},
                onToggleBillPaid = { _, _ -> },
                onTransactionClick = {},
                onDismissSetupGuide = {},
                onConnectGmail = {},
                onRestoreFromDrive = {},
                onNavigateToCards = {},
                onNavigateToBankUpi = {},
                onNavigateToSettings = {}
            )
        }
    }
}
