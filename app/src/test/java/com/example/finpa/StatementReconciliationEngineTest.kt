package com.example.finpa

import com.example.finpa.data.local.TransactionEntity
import com.example.finpa.data.pdf.ParsedStatementLineItem
import com.example.finpa.domain.StatementReconciliationEngine
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.FinanceFormatter
import com.example.finpa.domain.model.PaymentMode
import com.example.finpa.domain.model.TransactionDirection
import com.example.finpa.domain.model.TransactionSource
import com.example.finpa.domain.model.TransactionTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StatementReconciliationEngineTest {

    private fun smsTx(
        id: Long,
        date: LocalDate,
        amountPaise: Long,
        merchant: String,
        direction: TransactionDirection = TransactionDirection.DEBIT
    ) = TransactionEntity(
        id = id,
        track = TransactionTrack.CREDIT_CARD,
        source = TransactionSource.SMS,
        cardId = 1L,
        bankName = "HDFC Bank",
        accountLast4 = "4410",
        paymentMode = PaymentMode.CREDIT_CARD,
        expenseType = ExpenseType.PURCHASE,
        direction = direction,
        amountPaise = amountPaise,
        merchantRaw = merchant,
        merchantNormalized = merchant,
        categoryId = 1L,
        transactionDateMillis = FinanceFormatter.localDateToEpochMillis(date),
        statementMonth = FinanceFormatter.toYearMonth(date),
        dedupHash = "sms_$id"
    )

    private fun pdfItem(
        date: LocalDate,
        amountPaise: Long,
        merchant: String,
        direction: TransactionDirection = TransactionDirection.DEBIT
    ) = ParsedStatementLineItem(
        transactionDateMillis = FinanceFormatter.localDateToEpochMillis(date),
        merchantRaw = merchant,
        merchantNormalized = merchant,
        amountPaise = amountPaise,
        direction = direction,
        expenseType = ExpenseType.PURCHASE,
        dedupHash = "pdf_${date}_${amountPaise}_$merchant"
    )

    @Test
    fun reconcilesBilledSmsAndKeepsUnbilledSmsActive() {
        val candidateSms = listOf(
            // Exact match (1 day settlement lag on PDF)
            smsTx(101L, LocalDate.of(2026, 11, 20), 64500L, "SWIGGY"),
            // Minor ₹0.60 forex rounding difference
            smsTx(102L, LocalDate.of(2026, 11, 22), 172000L, "OPENAI CHATGPT"),
            // Unbilled December spend (NOT in Nov/Dec1 statement!)
            smsTx(103L, LocalDate.of(2026, 12, 8), 95000L, "STARBUCKS")
        )

        val pdfItems = listOf(
            pdfItem(LocalDate.of(2026, 11, 21), 64500L, "SWIGGY BANGALORE"),
            pdfItem(LocalDate.of(2026, 11, 23), 172060L, "OPENAI CHATGPT SAN FRANCISCO")
        )

        val superseded = StatementReconciliationEngine.findSupersededSmsIds(candidateSms, pdfItems)
        assertEquals(2, superseded.size)
        assertTrue(superseded.contains(101L))
        assertTrue(superseded.contains(102L))
        assertTrue(!superseded.contains(103L))
    }

    @Test
    fun matchesDuplicateSameAmountTransactionsOneToOne() {
        val candidateSms = listOf(
            smsTx(201L, LocalDate.of(2026, 11, 25), 50000L, "UBER"),
            smsTx(202L, LocalDate.of(2026, 11, 25), 50000L, "ZOMATO")
        )

        // Only ONE ₹500 item appeared on the statement (for UBER)
        val pdfItems = listOf(
            pdfItem(LocalDate.of(2026, 11, 25), 50000L, "UBER INDIA")
        )

        val superseded = StatementReconciliationEngine.findSupersededSmsIds(candidateSms, pdfItems)
        assertEquals(listOf(201L), superseded)
    }
}
