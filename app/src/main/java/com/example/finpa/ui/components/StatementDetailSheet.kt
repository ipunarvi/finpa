package com.example.finpa.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.finpa.data.local.TransactionWithDetails
import com.example.finpa.domain.model.FinanceFormatter
import com.example.finpa.domain.model.ReconciliationStatus
import com.example.finpa.ui.StatementDetailUiState
import com.example.finpa.ui.theme.CreditGreen
import com.example.finpa.ui.theme.DebitRed
import com.example.finpa.ui.theme.FinpaTheme
import com.example.finpa.ui.theme.WarningAmber
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatementDetailModalSheet(
    state: StatementDetailUiState,
    isSyncing: Boolean,
    onTogglePaid: (Long, Boolean) -> Unit,
    onReparse: (Long) -> Unit,
    onEditAmounts: (Long, Long, Long) -> Unit,
    onTransactionClick: (TransactionWithDetails) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showEditDialog by remember { mutableStateOf(false) }

    if (showEditDialog) {
        EditStatementDueDialog(
            statement = state.statement,
            onSave = { total, min ->
                onEditAmounts(state.statement.statementId, total, min)
                showEditDialog = false
            },
            onDismiss = { showEditDialog = false }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        StatementDetailContent(
            state = state,
            isSyncing = isSyncing,
            onTogglePaid = { onTogglePaid(state.statement.statementId, !state.statement.isPaid) },
            onReparse = { onReparse(state.statement.statementId) },
            onEditClick = { showEditDialog = true },
            onTransactionClick = onTransactionClick
        )
    }
}

@Composable
fun StatementDetailContent(
    state: StatementDetailUiState,
    isSyncing: Boolean,
    onTogglePaid: () -> Unit,
    onReparse: () -> Unit,
    onEditClick: () -> Unit,
    onTransactionClick: (TransactionWithDetails) -> Unit,
    modifier: Modifier = Modifier
) {
    val stmt = state.statement
    val issuerColor = Color(stmt.issuer.accentColorHex)
    val context = LocalContext.current
    var showDiagnostics by remember { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Issuer Header & Primary Due Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .width(6.dp)
                            .height(178.dp)
                            .background(issuerColor)
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stmt.cardName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = stmt.bankName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            DueCountdownBadge(dueDateMillis = stmt.dueDateMillis, isPaid = stmt.isPaid)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column {
                                Text(
                                    text = "Total Amount Due",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = FinanceFormatter.formatInr(stmt.totalDuePaise),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "Min Due",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = FinanceFormatter.formatInr(stmt.minimumDuePaise),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = buildString {
                                    if (stmt.billingPeriodStartMillis > 0L && stmt.billingPeriodEndMillis > 0L) {
                                        append("${FinanceFormatter.formatShortDate(stmt.billingPeriodStartMillis)} – ${FinanceFormatter.formatShortDate(stmt.billingPeriodEndMillis)}")
                                    } else {
                                        append("Stmt ${FinanceFormatter.formatDate(stmt.statementDateMillis)}")
                                    }
                                    append(" • Due ${FinanceFormatter.formatDate(stmt.dueDateMillis)}")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            ReconciliationBadge(
                                status = stmt.reconciliationStatus,
                                deltaPaise = stmt.reconciliationDeltaPaise
                            )
                        }
                    }
                }
            }
        }

        // 2. Quick Actions Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onTogglePaid,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = if (stmt.isPaid) CreditGreen else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (stmt.isPaid) "Mark Unpaid" else "Mark Paid", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onReparse,
                    enabled = !isSyncing,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Re-parse", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onEditClick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = "Edit Due", modifier = Modifier.size(16.dp))
                }
            }
        }

        // 3. Statement Balance Breakdown & Reconciliation Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Statement Summary & Reconciliation",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        if (stmt.parserStrategy.isNotBlank()) {
                            SmallTag(text = stmt.parserStrategy)
                        }
                    }

                    val hasEquation = stmt.openingBalancePaise > 0L ||
                        stmt.paymentsCreditsPaise > 0L ||
                        stmt.purchasesDebitsPaise > 0L ||
                        stmt.feesChargesPaise > 0L

                    if (hasEquation) {
                        SummaryLineRow("Opening Balance", FinanceFormatter.formatInr(stmt.openingBalancePaise))
                        SummaryLineRow(
                            "Payments & Credits",
                            "-${FinanceFormatter.formatInr(stmt.paymentsCreditsPaise)}",
                            valueColor = CreditGreen
                        )
                        SummaryLineRow("Purchases & Debits", "+${FinanceFormatter.formatInr(stmt.purchasesDebitsPaise)}")
                        if (stmt.feesChargesPaise > 0L) {
                            SummaryLineRow(
                                "Fees & Interest",
                                "+${FinanceFormatter.formatInr(stmt.feesChargesPaise)}",
                                valueColor = WarningAmber
                            )
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    }

                    SummaryLineRow(
                        label = "Statement Total Due",
                        value = FinanceFormatter.formatInr(stmt.totalDuePaise),
                        bold = true
                    )

                    val reconciliationNote = when (stmt.reconciliationStatus) {
                        ReconciliationStatus.MATCHED ->
                            "Statement total reconciles cleanly with extracted balance/items."
                        ReconciliationStatus.MINOR_DIFF ->
                            "Minor difference of ${FinanceFormatter.formatInr(abs(stmt.reconciliationDeltaPaise))} (often rounding, surcharge waiver, or tax)."
                        ReconciliationStatus.MISMATCH ->
                            "Difference of ${FinanceFormatter.formatInr(abs(stmt.reconciliationDeltaPaise))} detected. Tap Re-parse, Edit Due, or inspect Diagnostics below."
                        ReconciliationStatus.UNVERIFIED ->
                            "Parsed from Page 1 summary; itemized breakdown not available to cross-check."
                    }
                    Text(
                        text = reconciliationNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = when (stmt.reconciliationStatus) {
                            ReconciliationStatus.MATCHED -> CreditGreen
                            ReconciliationStatus.MINOR_DIFF -> WarningAmber
                            ReconciliationStatus.MISMATCH -> DebitRed
                            ReconciliationStatus.UNVERIFIED -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )

                    if (stmt.creditLimitPaise > 0L) {
                        Spacer(modifier = Modifier.height(4.dp))
                        val utilFraction = (stmt.totalDuePaise.toFloat() / stmt.creditLimitPaise.toFloat()).coerceIn(0f, 1f)
                        val utilPct = (utilFraction * 100f).toInt()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Card Utilization ($utilPct%)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Limit ${FinanceFormatter.formatInr(stmt.creditLimitPaise)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        LinearProgressIndicator(
                            progress = { utilFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = if (utilPct > 30) WarningAmber else MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
            }
        }

        // 4. Expandable PII-Redacted Parser Diagnostics
        if (stmt.diagnosticsSnippet.isNotBlank()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showDiagnostics = !showDiagnostics },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Filled.BugReport,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Parser Diagnostics (PII-Redacted)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Icon(
                                imageVector = if (showDiagnostics) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = if (showDiagnostics) "Collapse" else "Expand"
                            )
                        }
                        AnimatedVisibility(visible = showDiagnostics) {
                            Column(
                                modifier = Modifier.padding(top = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = stmt.diagnosticsSnippet,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    TextButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            cm?.setPrimaryClip(ClipData.newPlainText("Finpa Diagnostics", stmt.diagnosticsSnippet))
                                            copiedFeedback = true
                                        }
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (copiedFeedback) "Copied Redacted Diagnostics" else "Copy Diagnostics")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Itemized Statement Transactions
        item {
            Text(
                text = "Statement Line Items (${state.transactions.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (state.transactions.isEmpty()) {
            item {
                Text(
                    text = "No individual line items were extracted from this PDF statement.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(state.transactions, key = { "detail_tx_${it.id}" }) { tx ->
                TransactionRowItem(tx = tx, onClick = { onTransactionClick(tx) })
            }
        }
    }
}

@Composable
private fun SummaryLineRow(
    label: String,
    value: String,
    bold: Boolean = false,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            color = if (bold) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
            color = valueColor
        )
    }
}

@Preview(name = "Statement Detail - Light", showBackground = true)
@Preview(name = "Statement Detail - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun StatementDetailPreview() {
    FinpaTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            StatementDetailContent(
                state = FinpaPreviewData.sampleStatementDetailState,
                isSyncing = false,
                onTogglePaid = {},
                onReparse = {},
                onEditClick = {},
                onTransactionClick = {}
            )
        }
    }
}
