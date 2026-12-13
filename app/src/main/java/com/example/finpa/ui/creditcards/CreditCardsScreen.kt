package com.example.finpa.ui.creditcards

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.finpa.data.local.StatementWithCard
import com.example.finpa.data.local.TransactionWithDetails
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.FinanceFormatter
import com.example.finpa.domain.model.StatementStatus
import com.example.finpa.ui.CreditCardsUiState
import com.example.finpa.ui.components.BillPaymentProgressBar
import com.example.finpa.ui.components.CategoryBreakdownList
import com.example.finpa.ui.components.CategoryDonutChart
import com.example.finpa.ui.components.DueCountdownBadge
import com.example.finpa.ui.components.EditStatementDueDialog
import com.example.finpa.ui.components.FinpaPreviewData
import com.example.finpa.ui.components.MonthSelectorBar
import com.example.finpa.ui.components.MonthlyTrendBarChart
import com.example.finpa.ui.components.ReconciliationBadge
import com.example.finpa.ui.components.TransactionRowItem
import com.example.finpa.ui.theme.CreditGreen
import com.example.finpa.ui.theme.FinpaTheme
import com.example.finpa.ui.theme.WarningAmber

@Composable
fun CreditCardsScreen(
    state: CreditCardsUiState,
    isSyncing: Boolean,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectMonth: (String) -> Unit,
    onSyncGmail: () -> Unit,
    onImportPdf: () -> Unit,
    onSelectCard: (Long?) -> Unit,
    onSelectExpenseType: (ExpenseType?) -> Unit,
    onSelectCategory: (Long?) -> Unit,
    onSearchChange: (String) -> Unit,
    onStatementClick: (Long) -> Unit,
    onUnlockStatement: (StatementWithCard) -> Unit,
    onDismissLockedStatement: (Long) -> Unit,
    onTogglePaid: (Long, Boolean) -> Unit,
    onEditStatementAmounts: (Long, Long, Long) -> Unit,
    onTransactionClick: (TransactionWithDetails) -> Unit,
    modifier: Modifier = Modifier
) {
    // 0 = Category, 1 = Card-wise, 2 = Expense Type
    var breakdownTab by remember { mutableIntStateOf(0) }
    var editingStatement by remember { mutableStateOf<StatementWithCard?>(null) }
    var showUnbilledList by remember { mutableStateOf(false) }

    editingStatement?.let { target ->
        EditStatementDueDialog(
            statement = target,
            onSave = { totalDuePaise, minDuePaise ->
                onEditStatementAmounts(target.statementId, totalDuePaise, minDuePaise)
                editingStatement = null
            },
            onDismiss = { editingStatement = null }
        )
    }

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

        // Consolidated Monthly Hero Strip (Billed Due + Paid Progress + Unbilled SMS Separation)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column {
                            Text(
                                text = "Billed Statements Due",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                            Text(
                                text = FinanceFormatter.formatInr(state.totalDuePaise),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        if (state.unbilledSpendPaise > 0L) {
                            Surface(
                                onClick = { showUnbilledList = !showUnbilledList },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalAlignment = Alignment.End
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Filled.Schedule, contentDescription = null, tint = WarningAmber, modifier = Modifier.size(13.dp))
                                        Text(
                                            text = "Live Unbilled",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = FinanceFormatter.formatInr(state.unbilledSpendPaise),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    if (state.totalDuePaise > 0L) {
                        BillPaymentProgressBar(
                            totalDuePaise = state.totalDuePaise,
                            paidDuePaise = state.paidDuePaise,
                            labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f),
                            fillColor = CreditGreen
                        )
                    }
                }
            }
        }

        // Gmail Sync & Manual PDF Import Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onSyncGmail,
                    enabled = !isSyncing,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Check Gmail Bills")
                }
                OutlinedButton(
                    onClick = onImportPdf,
                    enabled = !isSyncing,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import PDF")
                }
            }
        }

        // Pending Password Statements
        if (state.statementsNeedingPassword.isNotEmpty()) {
            items(state.statementsNeedingPassword, key = { "locked_cc_${it.statementId}" }) { locked ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Lock, contentDescription = null)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${locked.cardName} (${FinanceFormatter.formatMonthDisplay(locked.statementMonth)})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Password needed once to unlock statement PDF",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        IconButton(onClick = { onDismissLockedStatement(locked.statementId) }) {
                            Icon(Icons.Filled.Close, contentDescription = "Ignore PDF", modifier = Modifier.size(18.dp))
                        }
                        Button(onClick = { onUnlockStatement(locked) }) {
                            Text("Unlock")
                        }
                    }
                }
            }
        }

        // Statements for Selected Month (Tap any bill for Statement Detail Drill-Down!)
        if (state.statementsForMonth.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Monthly Card Bills",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Tap a card bill for breakdown, reconciliation & re-parse",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            items(state.statementsForMonth, key = { "stmt_${it.statementId}" }) { stmt ->
                StatementSummaryCard(
                    stmt = stmt,
                    onOpenDetail = {
                        if (stmt.status == StatementStatus.PARSED) {
                            onStatementClick(stmt.statementId)
                        } else {
                            onUnlockStatement(stmt)
                        }
                    },
                    onUnlock = { onUnlockStatement(stmt) },
                    onTogglePaid = { onTogglePaid(stmt.statementId, !stmt.isPaid) },
                    onEditDue = { editingStatement = stmt }
                )
            }
        }

        // Live Unbilled Spends (SMS) — clearly separated from Billed Statements & auto-reconciled once billed
        if (state.unbilledTransactions.isNotEmpty()) {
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
                                .clickable { showUnbilledList = !showUnbilledList },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Filled.Schedule, contentDescription = null, tint = WarningAmber, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "Live Unbilled Spends (SMS)",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "${state.unbilledTransactions.size} alert(s) • Auto-reconciled when next PDF bill arrives",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = FinanceFormatter.formatInr(state.unbilledSpendPaise),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = WarningAmber
                                )
                                Icon(
                                    imageVector = if (showUnbilledList) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = null
                                )
                            }
                        }

                        AnimatedVisibility(visible = showUnbilledList) {
                            Column(
                                modifier = Modifier.padding(top = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                state.unbilledTransactions.take(10).forEach { tx ->
                                    TransactionRowItem(tx = tx, onClick = { onTransactionClick(tx) })
                                }
                            }
                        }
                    }
                }
            }
        }

        // Card-wise Filter Chips
        if (state.cards.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = state.filters.selectedCardId == null,
                        onClick = { onSelectCard(null) },
                        label = { Text("All Cards") }
                    )
                    state.cards.forEach { card ->
                        FilterChip(
                            selected = state.filters.selectedCardId == card.id,
                            onClick = { onSelectCard(card.id) },
                            label = { Text(card.cardName) }
                        )
                    }
                }
            }
        }

        // Month-wise Trend Chart
        if (state.monthlyTrend.isNotEmpty()) {
            item {
                MonthlyTrendBarChart(
                    items = state.monthlyTrend,
                    selectedMonth = state.selectedMonth,
                    onMonthTap = onSelectMonth,
                    title = "Month-wise Bill Due Trend"
                )
            }
        }

        // Multi-dimension Breakdown Dashboard (Category / Card-wise / Expense Type)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf("Category", "By Card", "Expense Type").forEachIndexed { idx, label ->
                            SegmentedButton(
                                selected = breakdownTab == idx,
                                onClick = { breakdownTab = idx },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                                label = { Text(label, maxLines = 1) }
                            )
                        }
                    }

                    when (breakdownTab) {
                        0 -> {
                            if (state.categoryTotals.isEmpty()) {
                                EmptyCardPlaceholder("No credit card expenses for this month yet.")
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    CategoryDonutChart(
                                        categories = state.categoryTotals,
                                        centerLabel = "Final Due",
                                        centerAmountPaise = state.totalDuePaise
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

                        1 -> {
                            if (state.cardTotals.isEmpty()) {
                                EmptyCardPlaceholder("No card-wise bills recorded for this month.")
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    state.cardTotals.forEach { item ->
                                        Surface(
                                            onClick = { onSelectCard(item.cardId) },
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (state.filters.selectedCardId == item.cardId) {
                                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                            }
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(12.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = item.cardName,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    Text(
                                                        text = "${item.bankName} • ${item.txCount} billed items",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Text(
                                                    text = FinanceFormatter.formatInr(item.totalPaise),
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        2 -> {
                            if (state.expenseTypeTotals.isEmpty()) {
                                EmptyCardPlaceholder("No expense types available for this month.")
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    state.expenseTypeTotals.forEach { item ->
                                        Surface(
                                            onClick = { onSelectExpenseType(item.expenseType) },
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (state.filters.selectedExpenseType == item.expenseType) {
                                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                            }
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(12.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column {
                                                    Text(
                                                        text = item.expenseType.displayName,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    Text(
                                                        text = "${item.txCount} items",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Text(
                                                    text = FinanceFormatter.formatInr(item.totalPaise),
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
                }
            }
        }

        // Expense Type Filter Chips + Search
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = state.filters.selectedExpenseType == null,
                        onClick = { onSelectExpenseType(null) },
                        label = { Text("All Types") }
                    )
                    listOf(
                        ExpenseType.PURCHASE,
                        ExpenseType.EMI,
                        ExpenseType.FEE_INTEREST,
                        ExpenseType.REFUND,
                        ExpenseType.BILL_PAYMENT
                    ).forEach { type ->
                        FilterChip(
                            selected = state.filters.selectedExpenseType == type,
                            onClick = { onSelectExpenseType(type) },
                            label = { Text(type.displayName) }
                        )
                    }
                }

                OutlinedTextField(
                    value = state.filters.searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Search merchant or category...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Itemized Expenses Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Expenses (${state.filteredTransactions.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (state.hasItemSubFilters) {
                        "Filtered: ${FinanceFormatter.formatInr(state.totalSpendPaise)}"
                    } else {
                        "Final Due: ${FinanceFormatter.formatInr(state.totalDuePaise)}"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (state.filteredTransactions.isEmpty()) {
            item {
                EmptyCardPlaceholder("No credit card expenses match your filters for ${FinanceFormatter.formatMonthDisplay(state.selectedMonth)}.")
            }
        } else {
            items(state.filteredTransactions, key = { "cc_tx_${it.id}" }) { tx ->
                TransactionRowItem(tx = tx, onClick = { onTransactionClick(tx) })
            }
        }
    }
}

@Composable
private fun StatementSummaryCard(
    stmt: StatementWithCard,
    onOpenDetail: () -> Unit,
    onUnlock: () -> Unit,
    onTogglePaid: () -> Unit,
    onEditDue: () -> Unit
) {
    val issuerColor = Color(stmt.issuer.accentColorHex)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetail),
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
                    .background(issuerColor)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stmt.cardName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stmt.bankName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (stmt.status == StatementStatus.PARSED) {
                            IconButton(onClick = onEditDue, modifier = Modifier.size(32.dp)) {
                                Icon(
                                    Icons.Filled.Edit,
                                    contentDescription = "Edit bill due",
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        when {
                            stmt.status == StatementStatus.NEEDS_PASSWORD -> {
                                Button(onClick = onUnlock) { Text("Unlock PDF") }
                            }
                            stmt.isPaid -> {
                                Surface(
                                    onClick = onTogglePaid,
                                    shape = RoundedCornerShape(20.dp),
                                    color = CreditGreen.copy(alpha = 0.16f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = CreditGreen, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Paid", style = MaterialTheme.typography.labelSmall, color = CreditGreen, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            else -> {
                                FilledTonalButton(
                                    onClick = onTogglePaid,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Text("Mark Paid", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }

                if (stmt.status == StatementStatus.PARSED) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MetricBlock("Total Due", FinanceFormatter.formatInr(stmt.totalDuePaise), bold = true)
                        MetricBlock("Min Due", FinanceFormatter.formatInr(stmt.minimumDuePaise))
                        MetricBlock(
                            label = "Due Date",
                            value = FinanceFormatter.formatDate(stmt.dueDateMillis),
                            highlight = !stmt.isPaid && stmt.dueDateMillis > 0L
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DueCountdownBadge(dueDateMillis = stmt.dueDateMillis, isPaid = stmt.isPaid)
                        ReconciliationBadge(
                            status = stmt.reconciliationStatus,
                            deltaPaise = stmt.reconciliationDeltaPaise
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricBlock(label: String, value: String, bold: Boolean = false, highlight: Boolean = false) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
            color = if (highlight) WarningAmber else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun EmptyCardPlaceholder(message: String) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 12.dp)
    )
}

@Preview(name = "Credit Cards - Light", showBackground = true)
@Preview(name = "Credit Cards - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun CreditCardsScreenPreview() {
    FinpaTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            CreditCardsScreen(
                state = FinpaPreviewData.sampleCreditCardsState,
                isSyncing = false,
                onPrevMonth = {},
                onNextMonth = {},
                onSelectMonth = {},
                onSyncGmail = {},
                onImportPdf = {},
                onSelectCard = {},
                onSelectExpenseType = {},
                onSelectCategory = {},
                onSearchChange = {},
                onStatementClick = {},
                onUnlockStatement = {},
                onDismissLockedStatement = {},
                onTogglePaid = { _, _ -> },
                onEditStatementAmounts = { _, _, _ -> },
                onTransactionClick = {}
            )
        }
    }
}
