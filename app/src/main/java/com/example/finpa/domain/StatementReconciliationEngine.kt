package com.example.finpa.domain

import com.example.finpa.data.local.TransactionEntity
import com.example.finpa.data.pdf.ParsedStatementLineItem
import java.util.Locale
import kotlin.math.abs

/**
 * Pure-Kotlin matching engine that reconciles real-time Credit Card SMS transactions
 * against authoritative PDF statement line items so nothing double-counts once a bill arrives.
 */
object StatementReconciliationEngine {

    private const val DAY_MS = 24L * 60L * 60L * 1000L
    const val DEFAULT_DATE_WINDOW_MS = 3L * DAY_MS
    const val DEFAULT_AMOUNT_TOLERANCE_PAISE = 100L // ₹1 tolerance for minor rounding/forex diffs

    /**
     * Given active (un-reconciled) CC SMS transactions and the newly parsed PDF line items
     * for a statement, returns the list of SMS transaction IDs that are 1-to-1 superseded by PDF items.
     */
    fun findSupersededSmsIds(
        candidateSms: List<TransactionEntity>,
        pdfLineItems: List<ParsedStatementLineItem>,
        dateWindowMs: Long = DEFAULT_DATE_WINDOW_MS,
        amountTolerancePaise: Long = DEFAULT_AMOUNT_TOLERANCE_PAISE
    ): List<Long> {
        if (candidateSms.isEmpty() || pdfLineItems.isEmpty()) return emptyList()

        val matchedSmsIds = mutableSetOf<Long>()
        val remainingSms = candidateSms.toMutableList()

        for (pdfItem in pdfLineItems) {
            val bestCandidate = remainingSms
                .filter { sms ->
                    sms.direction == pdfItem.direction &&
                        abs(sms.amountPaise - pdfItem.amountPaise) <= amountTolerancePaise &&
                        abs(sms.transactionDateMillis - pdfItem.transactionDateMillis) <= dateWindowMs
                }
                .minByOrNull { sms ->
                    val amountPenalty = abs(sms.amountPaise - pdfItem.amountPaise) * 1000L
                    val timePenalty = abs(sms.transactionDateMillis - pdfItem.transactionDateMillis) / (60L * 60L * 1000L)
                    val merchantBonus = if (merchantsLookRelated(sms.merchantNormalized, pdfItem.merchantNormalized)) -500L else 0L
                    amountPenalty + timePenalty + merchantBonus
                }

            if (bestCandidate != null) {
                matchedSmsIds.add(bestCandidate.id)
                remainingSms.remove(bestCandidate)
            }
        }
        return matchedSmsIds.toList()
    }

    private fun merchantsLookRelated(a: String, b: String): Boolean {
        val cleanA = a.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        val cleanB = b.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        if (cleanA.length < 3 || cleanB.length < 3) return false
        return cleanA.contains(cleanB.take(5)) || cleanB.contains(cleanA.take(5))
    }
}
