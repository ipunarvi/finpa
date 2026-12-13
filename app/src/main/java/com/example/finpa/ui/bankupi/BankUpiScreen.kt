package com.example.finpa.ui.bankupi

import android.content.res.Configuration
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.finpa.data.local.TransactionWithDetails
import com.example.finpa.domain.model.FinanceFormatter
import com.example.finpa.domain.model.PaymentMode
import com.example.finpa.domain.model.TransactionDirection
import com.example.finpa.ui.BankUpiUiState
import com.example.finpa.ui.components.CategoryBreakdownList
import com.example.finpa.ui.components.CategoryDonutChart
import com.example.finpa.ui.components.FinpaPreviewData
import com.example.finpa.ui.components.MonthSelectorBar
import com.example.finpa.ui.components.MonthlyTrendBarChart
import com.example.finpa.ui.components.TransactionRowItem
import com.example.finpa.ui.theme.CreditGreen
import com.example.finpa.ui.theme.FinpaTheme

@Composable
fun BankUpiScreen(
    state: BankUpiUiState,
    isSyncing: Boolean,
    hasSmsPermission: Boolean,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectMonth: (String) -> Unit,
    onScanSms: () -> Unit,
    onRequestSmsPermission: () -> Unit,
    onSelectMode: (PaymentMode?) -> Unit,
    onSelectCategory: (Long?) -> Unit,
    onSelectDirection: (TransactionDirection?) -> Unit,
    onSearchChange: (String) -> Unit,
    onTransactionClick: (TransactionWithDetails) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            MonthSelectorBar(
                selectedMonth = state.selectedMonth,
                onPreviousMonth = onPrevMonth,
                onNextMonth = onNextMonth
            )
        }

        // SMS Permission or Scan Button
        item {
            if (!hasSmsPermission) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Read Bank & UPI SMS",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Grant SMS access to track UPI, NEFT, IMPS, Debit & Bank transactions on-device.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        FilledTonalButton(onClick = onRequestSmsPermission) {
                            Text("Allow")
                        }
                    }
                }
            } else {
                FilledTonalButton(
                    onClick = onScanSms,
                    enabled = !isSyncing,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Sms, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isSyncing) "Scanning SMS..." else "Scan Bank & UPI SMS")
                }
            }
        }

        // Outflow vs Inflow Summary Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "Spent (UPI / Bank)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = FinanceFormatter.formatInr(state.totalDebitPaise),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "Received / Credited",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "+${FinanceFormatter.formatInr(state.totalCreditPaise)}",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = CreditGreen
                        )
                    }
                }
            }
        }

        // Payment Mode Breakdown Dashboard (UPI, NEFT, IMPS, Debit Card, ATM, AutoPay, Other)
        if (state.modeTotals.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "By Payment Mode",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        state.modeTotals.forEach { modeItem ->
                            val selected = state.filters.selectedMode == modeItem.paymentMode
                            Surface(
                                onClick = { onSelectMode(modeItem.paymentMode) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = modeItem.paymentMode.displayName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${modeItem.txCount} transactions",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = FinanceFormatter.formatInr(modeItem.totalPaise),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Category Dashboard (Donut + Progress Bars)
        if (state.categoryTotals.isNotEmpty()) {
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
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Category Breakdown",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Tap to filter",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        CategoryDonutChart(
                            categories = state.categoryTotals,
                            centerLabel = "UPI & Bank"
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        CategoryBreakdownList(
                            categories = state.categoryTotals,
                            selectedCategoryId = state.filters.selectedCategoryId,
                            onCategoryClick = { onSelectCategory(it) }
                        )
                    }
                }
            }
        }

        // Monthly Trend Chart
        if (state.monthlyTrend.isNotEmpty()) {
            item {
                MonthlyTrendBarChart(
                    items = state.monthlyTrend,
                    selectedMonth = state.selectedMonth,
                    onMonthTap = onSelectMonth
                )
            }
        }

        // Filters & Search
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = state.filters.selectedMode == null,
                        onClick = { onSelectMode(null) },
                        label = { Text("All Modes") }
                    )
                    listOf(
                        PaymentMode.UPI,
                        PaymentMode.NEFT,
                        PaymentMode.IMPS,
                        PaymentMode.RTGS,
                        PaymentMode.DEBIT_CARD,
                        PaymentMode.ATM,
                        PaymentMode.AUTOPAY,
                        PaymentMode.OTHER
                    ).forEach { mode ->
                        FilterChip(
                            selected = state.filters.selectedMode == mode,
                            onClick = { onSelectMode(mode) },
                            label = { Text(mode.displayName) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.filters.selectedDirection == null,
                        onClick = { onSelectDirection(null) },
                        label = { Text("All") }
                    )
                    FilterChip(
                        selected = state.filters.selectedDirection == TransactionDirection.DEBIT,
                        onClick = { onSelectDirection(TransactionDirection.DEBIT) },
                        label = { Text("Debits") }
                    )
                    FilterChip(
                        selected = state.filters.selectedDirection == TransactionDirection.CREDIT,
                        onClick = { onSelectDirection(TransactionDirection.CREDIT) },
                        label = { Text("Credits") }
                    )
                }

                OutlinedTextField(
                    value = state.filters.searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Search payee, VPA, bank, or UTR...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Transaction List Header
        item {
            Text(
                text = "Transactions (${state.filteredTransactions.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (state.filteredTransactions.isEmpty()) {
            item {
                Text(
                    text = "No UPI / Bank / NEFT / IMPS transactions found for ${FinanceFormatter.formatMonthDisplay(state.selectedMonth)}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        } else {
            items(state.filteredTransactions, key = { "bank_tx_${it.id}" }) { tx ->
                TransactionRowItem(tx = tx, onClick = { onTransactionClick(tx) })
            }
        }
    }
}

@Preview(name = "Bank & UPI - Light", showBackground = true)
@Preview(name = "Bank & UPI - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun BankUpiScreenPreview() {
    FinpaTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            BankUpiScreen(
                state = FinpaPreviewData.sampleBankUpiState,
                isSyncing = false,
                hasSmsPermission = true,
                onPrevMonth = {},
                onNextMonth = {},
                onSelectMonth = {},
                onScanSms = {},
                onRequestSmsPermission = {},
                onSelectMode = {},
                onSelectCategory = {},
                onSelectDirection = {},
                onSearchChange = {},
                onTransactionClick = {}
            )
        }
    }
}
