package com.example.finpa.data.pdf

import com.example.finpa.data.ai.PiiRedactor
import com.example.finpa.data.security.UserPasswordProfile
import com.example.finpa.domain.CategorizationEngine
import com.example.finpa.domain.model.BankIssuer
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.FinanceFormatter
import com.example.finpa.domain.model.PaymentMode
import com.example.finpa.domain.model.ReconciliationStatus
import com.example.finpa.domain.model.TransactionDirection
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

enum class EmailGateDecision {
    LIKELY_CREDIT_CARD,
    UNCERTAIN,
    DEFINITELY_NOT_CREDIT_CARD
}

data class ParsedStatementLineItem(
    val transactionDateMillis: Long,
    val merchantRaw: String,
    val merchantNormalized: String,
    val amountPaise: Long,
    val direction: TransactionDirection,
    val expenseType: ExpenseType,
    val dedupHash: String,
    val notes: String = ""
)

data class ParsedStatement(
    val issuer: BankIssuer,
    val bankName: String,
    val cardName: String,
    val cardLast4: String,
    val statementMonth: String, // YYYY-MM
    val statementDateMillis: Long,
    val dueDateMillis: Long,
    val totalDuePaise: Long,
    val minimumDuePaise: Long,
    val openingBalancePaise: Long = 0L,
    val paymentsCreditsPaise: Long = 0L,
    val purchasesDebitsPaise: Long = 0L,
    val feesChargesPaise: Long = 0L,
    val creditLimitPaise: Long = 0L,
    val availableLimitPaise: Long = 0L,
    val billingPeriodStartMillis: Long = 0L,
    val billingPeriodEndMillis: Long = 0L,
    val reconciliationDeltaPaise: Long = 0L,
    val reconciliationStatus: ReconciliationStatus = ReconciliationStatus.UNVERIFIED,
    val parserStrategy: String = "",
    val diagnosticsSnippet: String = "",
    val lineItems: List<ParsedStatementLineItem>
)

/**
 * Modular, layout-aware pure-Kotlin parser for ALL Indian Credit Card PDF statements.
 *
 * Key guarantees:
 * 1. Summary fields (Statement Date, Payment Due Date, Total Due, Min Due, Balance Summary)
 *    are strictly scoped to Page 1 / Pre-T&C Summary Zone — never bleeding into boilerplate
 *    Terms & Conditions or Interest Calculation Examples (e.g., 2023 MITC examples in Scapia).
 * 2. Coordinate-aware Page-1 cell lookup prevents horizontal multi-column bleed (e.g., Credit Limit).
 * 3. Due Date is strictly validated within a realistic billing window relative to Statement Date.
 * 4. Multi-line wrapped descriptions & foreign currency rows are cleanly stitched and normalized.
 * 5. Automatic balance reconciliation flags exact matches vs discrepancies for user inspection.
 */
class StatementParser(
    private val categorizationEngine: CategorizationEngine = CategorizationEngine()
) {
    private val dateFormatters: List<DateTimeFormatter> = listOf(
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d/M/yyyy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-M-yyyy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d.M.yyyy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("yyyy-M-d").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("yyyy/M/d").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMM yyyy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMMM yyyy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-MMM-yyyy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-MMMM-yyyy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMM, yyyy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMMM, yyyy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMM d, yyyy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMMM d, yyyy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMM d yyyy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMMM d yyyy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d/M/yy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-M-yy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-MMM-yy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMM yy").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMMM yy").toFormatter(Locale.ENGLISH)
    )

    private val monthWordPattern =
        """(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"""

    // Comprehensive date token regex: supports 1-2 digit days, ordinals (21st), short & full month names, ISO, apostrophe years
    private val anyDateTokenRegex = Regex(
        """(?i)(\d{4}[/-]\d{1,2}[/-]\d{1,2}|\d{1,2}[/.\-]\d{1,2}[/.\-]\d{2,4}|\d{1,2}(?:st|nd|rd|th)?[\s\-]+$monthWordPattern[\s,'\-]+\d{2,4}|$monthWordPattern\s+\d{1,2}(?:st|nd|rd|th)?,?\s+\d{2,4})"""
    )

    private val dateStartRegex = Regex(
        """(?i)^(\d{4}[/-]\d{1,2}[/-]\d{1,2}|\d{1,2}[/.\-]\d{1,2}[/.\-]\d{2,4}|\d{1,2}(?:st|nd|rd|th)?[\s\-]+$monthWordPattern[\s,'\-]+\d{2,4}|$monthWordPattern\s+\d{1,2}(?:st|nd|rd|th)?,?\s+\d{2,4})\b"""
    )

    private val amountTokenRegex = Regex(
        """(?:rs\.?|inr|₹|`)?\s*([0-9]{1,3}(?:,[0-9]{2,3})*(?:\.[0-9]{2})|[0-9]+\.[0-9]{2})\s*(?:\(?\s*(cr|dr)\s*\)?)?\b""",
        RegexOption.IGNORE_CASE
    )

    // Fallback for transaction lines whose trailing amount is currency-prefixed without decimals (e.g. "C 2,861" or "₹500")
    private val currencyWholeAmountEndRegex = Regex(
        """(?:\bC|rs\.?|inr|₹|`)\s*([0-9]{1,3}(?:,[0-9]{2,3})*|[0-9]+)\s*(?:\(?\s*(cr|dr)\s*\)?)?\s*$""",
        RegexOption.IGNORE_CASE
    )

    // Summary-field amount regex: accepts comma-formatted, currency-prefixed (including HDFC's "C" rupee glyph), decimal, or standalone 0
    private val summaryAmountRegex = Regex(
        """(?:(?:rs\.?|inr|₹|`|(?<![A-Za-z])C(?=\s*[0-9]))\s*([0-9]{1,3}(?:,[0-9]{2,3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)|([0-9]{1,3}(?:,[0-9]{2,3})+(?:\.[0-9]{1,2})?|[0-9]+\.[0-9]{2}|(?<=^|\s)0(?=\s|$)))\s*(?:\(?\s*(cr|dr)\s*\)?)?(?!\d)""",
        RegexOption.IGNORE_CASE
    )

    // Anchored immediate value after a label on the same line (supports +/- and HDFC's C rupee glyph)
    private val anchoredAfterLabelAmountRegex = Regex(
        """^\s*(?:\([^)]{1,22}\)\s*)?[:=]?\s*[+\-]?\s*(?:rs\.?|inr|₹|`|(?<![A-Za-z])C(?=\s*[0-9]))?\s*[+\-]?\s*([0-9]{1,3}(?:,[0-9]{2,3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)\s*(?:\(?\s*(cr|dr)\s*\)?)?(?!\d)""",
        RegexOption.IGNORE_CASE
    )

    private val curOpt = """(?:rs\.?|inr|₹|`|(?<![A-Za-z])C(?=\s*[0-9]))?\s*"""
    private val amtCap = """([0-9,]+(?:\.[0-9]{1,2})?)"""
    private val minusOp = """(?:\s*(?:\(-\)|[\-_–—])\s*|\s+)"""
    private val plusOp = """\s*(?:\(\+\)|\+)\s*"""
    private val eqOp = """\s*(?:\(=\)|=)\s*"""

    // Universal horizontal balance equations across ALL Indian banks (HDFC, Axis, SBI, ICICI, Kotak, IDFC, Amex, etc.):
    // 6-term: Opening - Payments + Purchases + CashAdvance + Fees = Total
    private val sixTermEquationRegex = Regex(
        """(?i)$curOpt$amtCap$minusOp$curOpt$amtCap$plusOp$curOpt$amtCap$plusOp$curOpt$amtCap$plusOp$curOpt$amtCap$eqOp$curOpt$amtCap"""
    )
    // 5-term: Opening - Payments + Purchases + Fees = Total
    private val fiveTermEquationRegex = Regex(
        """(?i)$curOpt$amtCap$minusOp$curOpt$amtCap$plusOp$curOpt$amtCap$plusOp$curOpt$amtCap$eqOp$curOpt$amtCap"""
    )
    // 4-term: Opening - Payments + Purchases = Total
    private val fourTermEquationRegex = Regex(
        """(?i)$curOpt$amtCap$minusOp$curOpt$amtCap$plusOp$curOpt$amtCap$eqOp$curOpt$amtCap"""
    )

    private val forexMarkerRegex = Regex(
        """(?i)\b(USD|EUR|GBP|SGD|AED|THB|JPY|AUD|CAD|CHF|MYR|HKD|NZD|SAR|QAR)\s*([0-9,]+(?:\.[0-9]{1,2})?)\b"""
    )

    private val cardNumberLast4Patterns = listOf(
        // Strict 16-digit masked card number: 4321 XXXX XXXX 8765, 5241********4321, 4375 51XX XXXX 1234, •••• •••• 1234
        Regex("""(?i)\b\d{4}[\s\-]?(?:\d{2}[X*•x]{2}|[X*•x]{4})[\s\-]?[X*•x]{4}[\s\-]?(\d{4})\b"""),
        // Card Number label on same line or next line followed by masked digits (handles X, *, •)
        Regex("""(?i)(?:card\s*(?:no\.?|number)|credit\s*card(?:\s*no\.?|\s*number)?)\s*[:#\-]?\s*[\r\n\s]*(?:\d{4}[\sX*•x\-]*){0,3}[X*•x]{2,12}[\s\-]*(\d{4})\b"""),
        // Explicit "Card ending with/in 4321" or "ending **4321"
        Regex("""(?i)(?:card\s*)?ending\s*(?:with|in)?\s*[X*•x\s\-]*(\d{4})\b"""),
        // Masked 8-12 chars followed directly by 4 digits on a card line (e.g., "XXXX XXXX 4321" or "**** **** 4321")
        Regex("""(?i)(?:[X*•x]{4}[\s\-]?){2,3}(\d{4})\b"""),
        // Short-masked card format: "5241 XX XX 1234" or "5241 **** 1234"
        Regex("""(?i)\b\d{4}[\s\-]+[X*•x]{2,4}(?:[\s\-]+[X*•x]{2,4})?[\s\-]+(\d{4})\b""")
    )

    // Hard boundary headers marking Terms & Conditions / Interest Illustrations (NEVER extract summary fields past these!)
    private val nonSummaryBoundaryHeaders = listOf(
        "terms and conditions", "terms & conditions", "important information",
        "most important terms", "mitc", "finance charge calculation",
        "interest calculation", "interest rate calculation", "illustrative example",
        "sample calculation", "illustration for", "how interest is calculated",
        "how is interest calculated", "interest free credit period", "billing cycle illustration",
        "schedule of charges", "fee structure", "late payment charges",
        "key fact statement", "glossary of terms", "important notice"
    )

    /**
     * Pre-download / pre-unlock heuristic filter to reject obvious non-credit-card emails.
     */
    fun classifyEmailDeterministically(
        senderEmail: String,
        emailSubject: String,
        emailBody: String,
        pdfFileName: String
    ): EmailGateDecision {
        val combined = "$senderEmail $emailSubject $pdfFileName ${emailBody.take(1500)}".lowercase(Locale.ROOT)

        val strongNonCreditCardMarkers = listOf(
            "savings account", "savings a/c", "current account", "account statement",
            "consolidated account statement", "nsdl", "cdsl", "demat", "mutual fund",
            "contract note", "equity", "tax invoice", "gst invoice", "electricity bill",
            "broadband bill", "postpaid bill", "water bill", "gas bill", "mobile bill",
            "insurance policy", "policy document", "premium receipt", "boarding pass",
            "flight ticket", "e-ticket", "booking confirmation", "salary slip", "payslip",
            "form 16", "home loan", "personal loan statement", "loan account statement"
        )
        val hasCreditCardPhrase = listOf(
            "credit card", "creditcard", "scapia", "regalia", "millennia", "infinia",
            "diners club", "amazon pay icici", "flipkart axis", "airtel axis", "axis atlas",
            "axis magnus", "axis ace", "sapphiro", "rubyx", "coral credit", "tata neu",
            "indusind credit", "eazydiner indusind", "indusind legend", "indusind pinnacle",
            "indusind tiger", "platinum aura", "sbicard", "sbi card", "simplyclick", "simplysave",
            "kotak credit", "idfc first credit", "american express", "amex", "onecard",
            "rbl credit", "hsbc credit", "au credit card", "bobcard",
            "minimum amount due", "total amount due", "credit limit", "card statement"
        ).any { combined.contains(it) }

        if (strongNonCreditCardMarkers.any { combined.contains(it) } && !hasCreditCardPhrase) {
            return EmailGateDecision.DEFINITELY_NOT_CREDIT_CARD
        }
        if (hasCreditCardPhrase) {
            return EmailGateDecision.LIKELY_CREDIT_CARD
        }
        return EmailGateDecision.UNCERTAIN
    }

    /**
     * Post-unlock verification on extracted PDF text to ensure the PDF is genuinely
     * a Credit Card statement before creating any card or saving transactions.
     */
    fun isGenuineCreditCardStatementText(pdfText: String): Boolean {
        val lower = pdfText.lowercase(Locale.ROOT)
        if (lower.length < 80) return false

        val negativeSignals = listOf(
            "savings account statement", "current account statement",
            "consolidated account statement", "tax invoice", "gst invoice",
            "electricity bill", "insurance policy", "salary slip", "form 16"
        )
        if (negativeSignals.any { lower.contains(it) } && !lower.contains("credit card")) {
            return false
        }

        val positiveMarkers = listOf(
            "credit card", "credit limit", "available credit limit", "cash limit",
            "minimum amount due", "minimum payment due", "minimum dues", "min due",
            "total amount due", "total payment due", "total dues", "total due",
            "payment due date", "statement date", "reward points", "scapia",
            "domestic transactions", "international transactions", "onecard", "american express"
        )
        val matchCount = positiveMarkers.count { lower.contains(it) }
        return matchCount >= 2
    }

    fun parse(
        pdfText: String,
        emailSubject: String = "",
        senderEmail: String = "",
        fallbackEpochMillis: Long = System.currentTimeMillis(),
        knownCardLast4s: List<String> = emptyList(),
        page1RawOrderText: String = "",
        page1SortedText: String = "",
        page1Rows: List<PdfVisualRow> = emptyList(),
        pageCount: Int = 1,
        emailBody: String = "",
        isManualImport: Boolean = false,
        profileForRedaction: UserPasswordProfile = UserPasswordProfile()
    ): ParsedStatement {
        val normalizedText = pdfText.replace("\r\n", "\n").replace("\r", "\n")
        val normalizedRawPage1 = stripAfterNonSummaryBoundary(page1RawOrderText.replace("\r\n", "\n").replace("\r", "\n"))
        val normalizedPage1Sorted = stripAfterNonSummaryBoundary(
            page1SortedText.replace("\r\n", "\n").replace("\r", "\n")
                .ifBlank { extractTopSummaryZone(normalizedText) }
        )
        val normalizedEmailBody = emailBody.replace("\r\n", "\n").replace("\r", "\n")

        val combinedMetadata = "$senderEmail $emailSubject ${normalizedPage1Sorted.take(2000)}"
        val issuer = BankIssuer.detect(combinedMetadata)
        val strategy = IssuerStatementStrategy.forIssuer(issuer)
        val bankName = issuer.displayName

        val cardLast4 = extractCardLast4(normalizedPage1Sorted, normalizedText, emailSubject, knownCardLast4s)
        val cardName = extractCardName(strategy, issuer, normalizedPage1Sorted, emailSubject, cardLast4)

        // Extract line items first so their dates help establish a reliable statement-year anchor
        val lineItems = extractLineItems(normalizedText, strategy, issuer, cardLast4)

        val fallbackDate = FinanceFormatter.toLocalDate(fallbackEpochMillis)
        val latestTxDate = lineItems.maxOfOrNull { FinanceFormatter.toLocalDate(it.transactionDateMillis) }

        // --- Billing Period & Statement Date (strictly scoped to Page 1 / Pre-T&C summary zone) ---
        val billingPeriod = extractBillingPeriod(normalizedPage1Sorted)
            ?: extractBillingPeriod(normalizedRawPage1)
            ?: extractBillingPeriod(normalizedEmailBody)

        val statementDateLabels = (strategy.extraStatementDateLabels + listOf(
            "statement date", "bill date", "statement generated on",
            "statement generation date", "billing date", "statement period"
        )).distinct()

        val statementDateCandidates = buildList {
            extractDateFromVisualRows(page1Rows, statementDateLabels)?.let { add(it) }
            if (strategy.preferRawStreamOverSorted) {
                extractLabeledDate(normalizedRawPage1, statementDateLabels)?.let { add(it) }
                extractLabeledDate(normalizedPage1Sorted, statementDateLabels)?.let { add(it) }
            } else {
                extractLabeledDate(normalizedPage1Sorted, statementDateLabels)?.let { add(it) }
                extractLabeledDate(normalizedRawPage1, statementDateLabels)?.let { add(it) }
            }
            billingPeriod?.second?.let { add(it) }
            extractLabeledDate(normalizedEmailBody, listOf("statement date", "bill date", "statement generation date"))?.let { add(it) }
        }

        val statementDate = choosePlausibleStatementDate(
            candidates = statementDateCandidates,
            latestTxDate = latestTxDate,
            fallbackDate = fallbackDate,
            enforceEmailProximity = !isManualImport && senderEmail.isNotBlank() && senderEmail != "manual_import"
        )

        val effectiveStatementDate = statementDate ?: latestTxDate ?: fallbackDate
        val effectiveStatementMillis = FinanceFormatter.localDateToEpochMillis(effectiveStatementDate)
        val statementMonth = FinanceFormatter.toYearMonth(effectiveStatementDate)

        // --- Payment Due Date (strictly scoped to Page 1 + Email + Plausibility window relative to Statement Date!) ---
        val dueDateLabels = (strategy.extraDueDateLabels + listOf(
            "payment due date", "due date", "pay by", "due by", "payment due by"
        )).distinct()

        val dueDateCandidates = buildList {
            // 1. Email body explicit due date (banks almost always state exact due date cleanly in email)
            extractAllLabeledDates(normalizedEmailBody, listOf("payment due date", "due date", "pay by", "due by"))
                .forEach { add(it) }
            // 2. Coordinate-aware Page-1 layout box lookup
            extractDateFromVisualRows(page1Rows, dueDateLabels)?.let { add(it) }
            // 3. Page 1 raw stream vs sorted summary zone (STRICTLY never scanning Terms & Conditions!)
            if (strategy.preferRawStreamOverSorted) {
                extractAllLabeledDates(normalizedRawPage1, dueDateLabels).forEach { add(it) }
                extractAllLabeledDates(normalizedPage1Sorted, dueDateLabels).forEach { add(it) }
            } else {
                extractAllLabeledDates(normalizedPage1Sorted, dueDateLabels).forEach { add(it) }
                extractAllLabeledDates(normalizedRawPage1, dueDateLabels).forEach { add(it) }
            }
        }

        val dueDate = choosePlausibleDueDate(
            candidates = dueDateCandidates,
            anchorStatementDate = effectiveStatementDate
        )
        val dueDateMillis = dueDate?.let { FinanceFormatter.localDateToEpochMillis(it) } ?: 0L

        // --- Summary Amounts (strictly Page 1 / Pre-T&C summary zone + Email cross-check) ---
        val totalDuePrimaryLabels = (strategy.extraTotalDueLabels + listOf(
            "total amount due", "total payment due", "total dues",
            "total balance due", "current balance due", "net amount due"
        )).distinct()
        val totalDueSecondaryLabels = listOf(
            "amount payable", "total payable", "net payable", "total due", "amount due", "new balance"
        )
        val minDueLabels = (strategy.extraMinDueLabels + listOf(
            "minimum amount due", "minimum payment due", "minimum dues",
            "min amount due", "min. amount due", "minimum due", "min due"
        )).distinct()

        val creditLimitPaise = extractSummaryFieldAmount(
            page1Rows = page1Rows,
            rawPage1 = normalizedRawPage1,
            sortedSummary = normalizedPage1Sorted,
            labels = listOf("total credit limit", "credit limit (including cash)", "credit limit", "total limit", "card limit"),
            preferRaw = strategy.preferRawStreamOverSorted
        ) ?: 0L

        val availableLimitPaise = extractSummaryFieldAmount(
            page1Rows = page1Rows,
            rawPage1 = normalizedRawPage1,
            sortedSummary = normalizedPage1Sorted,
            labels = listOf("available credit limit", "available credit (including cash)", "available credit", "available limit"),
            preferRaw = strategy.preferRawStreamOverSorted
        ) ?: 0L

        // Universal self-contained Page-1 balance equation (supports 4/5/6-term equations across ALL Indian banks)
        val equationSummary = extractSummaryEquationFromText(normalizedPage1Sorted)
            ?: extractSummaryEquationFromText(normalizedRawPage1)

        val openingBalancePaise = equationSummary?.openingPaise ?: extractSummaryFieldAmount(
            page1Rows = page1Rows,
            rawPage1 = normalizedRawPage1,
            sortedSummary = normalizedPage1Sorted,
            labels = listOf(
                "previous statement dues", "previous statement due", "opening balance",
                "previous balance", "previous statement balance", "previous dues",
                "prev balance", "last statement balance", "balance brought forward",
                "brought forward", "opening due"
            ),
            preferRaw = strategy.preferRawStreamOverSorted
        ) ?: 0L

        val paymentsCreditsPaise = equationSummary?.paymentsPaise ?: extractSummaryFieldAmount(
            page1Rows = page1Rows,
            rawPage1 = normalizedRawPage1,
            sortedSummary = normalizedPage1Sorted,
            labels = listOf(
                "payments and refunds", "payments & refunds", "payment and refunds", "payment & refunds",
                "payments/credits received", "payments / credits received",
                "payments & other credits", "payments and other credits", "payments/other credits",
                "payments/credits", "payment/credits", "payments / credits",
                "credits/payments", "payments received", "credits & refunds",
                "less: payments", "less payments/credits", "less payments", "total credits"
            ),
            preferRaw = strategy.preferRawStreamOverSorted
        ) ?: extractExactSummaryRowAmount(
            page1Rows = page1Rows,
            rawPage1 = normalizedRawPage1,
            sortedSummary = normalizedPage1Sorted,
            exactLabel = "payments"
        ) ?: 0L

        val primaryPurchasesDebitsPaise = equationSummary?.purchasesPaise ?: extractSummaryFieldAmount(
            page1Rows = page1Rows,
            rawPage1 = normalizedRawPage1,
            sortedSummary = normalizedPage1Sorted,
            labels = listOf(
                "purchases & other charges", "purchases and other charges", "purchases/other charges",
                "purchases/debit", "purchases / debit", "purchase/debit",
                "purchases/debits", "purchase/debits", "purchases / debits",
                "purchases & charges", "purchases and charges", "purchases & debits", "purchases and debits",
                "new purchases", "retail purchases", "total purchases", "total debits",
                "total spends", "current spends", "spends", "debits"
            ),
            preferRaw = strategy.preferRawStreamOverSorted
        ) ?: extractExactSummaryRowAmount(
            page1Rows = page1Rows,
            rawPage1 = normalizedRawPage1,
            sortedSummary = normalizedPage1Sorted,
            exactLabel = "transactions"
        ) ?: extractExactSummaryRowAmount(
            page1Rows = page1Rows,
            rawPage1 = normalizedRawPage1,
            sortedSummary = normalizedPage1Sorted,
            exactLabel = "purchases"
        ) ?: 0L

        val cashWithdrawalPaise = if (equationSummary != null) {
            0L
        } else {
            extractSummaryFieldAmount(
                page1Rows = page1Rows,
                rawPage1 = normalizedRawPage1,
                sortedSummary = normalizedPage1Sorted,
                labels = listOf("cash advances", "cash advance", "cash withdrawals", "cash withdrawal"),
                preferRaw = strategy.preferRawStreamOverSorted
            ) ?: 0L
        }

        val purchasesDebitsPaise = primaryPurchasesDebitsPaise + cashWithdrawalPaise

        val feesChargesPaise = equationSummary?.feesPaise ?: extractSummaryFieldAmount(
            page1Rows = page1Rows,
            rawPage1 = normalizedRawPage1,
            sortedSummary = normalizedPage1Sorted,
            labels = listOf(
                "fees and interest", "fees & interest", "interest and fees", "interest & fees",
                "fees, charges & taxes", "charges & taxes", "finance charges",
                "fees & charges", "fees and charges", "fees/charges",
                "interest charges", "interest & charges"
            ),
            preferRaw = strategy.preferRawStreamOverSorted
        ) ?: extractExactSummaryRowAmount(
            page1Rows = page1Rows,
            rawPage1 = normalizedRawPage1,
            sortedSummary = normalizedPage1Sorted,
            exactLabel = "other charges"
        ) ?: extractExactSummaryRowAmount(
            page1Rows = page1Rows,
            rawPage1 = normalizedRawPage1,
            sortedSummary = normalizedPage1Sorted,
            exactLabel = "interest"
        ) ?: 0L

        val nonDueAmounts = buildSet {
            if (creditLimitPaise > 0L) add(creditLimitPaise)
            if (availableLimitPaise > 0L) add(availableLimitPaise)
            extractSummaryFieldAmount(
                page1Rows, normalizedRawPage1, normalizedPage1Sorted,
                listOf("available cash limit", "cash limit"), strategy.preferRawStreamOverSorted
            )?.takeIf { it > 0L }?.let { add(it) }
        }

        val emailTotalDue = extractStrictKeyValueAmount(normalizedEmailBody, totalDuePrimaryLabels)
            ?: extractStrictKeyValueAmount(normalizedEmailBody, totalDueSecondaryLabels)
        val coordTotalDue = extractAmountFromVisualRows(page1Rows, totalDuePrimaryLabels)
            ?: extractAmountFromVisualRows(page1Rows, totalDueSecondaryLabels)
        val rawBoxTotalDue = extractStandaloneBoxAmount(normalizedRawPage1, totalDuePrimaryLabels)
            ?: extractStandaloneBoxAmount(normalizedRawPage1, totalDueSecondaryLabels)
        val sortedPrimaryTotalDue = extractLabeledAmountPaise(normalizedPage1Sorted, totalDuePrimaryLabels)
        val sortedSecondaryTotalDue = if (sortedPrimaryTotalDue == null && rawBoxTotalDue == null && coordTotalDue == null && emailTotalDue == null) {
            extractLabeledAmountPaise(normalizedPage1Sorted, totalDueSecondaryLabels)
        } else {
            null
        }

        val resolvedTotalDuePaise = chooseBestTotalDue(
            emailDue = emailTotalDue,
            coordDue = coordTotalDue ?: equationSummary?.totalPaise,
            rawBoxDue = rawBoxTotalDue,
            sortedDue = sortedPrimaryTotalDue ?: sortedSecondaryTotalDue ?: equationSummary?.totalPaise,
            nonDueAmounts = nonDueAmounts,
            preferRaw = strategy.preferRawStreamOverSorted
        )

        val emailMinDue = extractStrictKeyValueAmount(normalizedEmailBody, minDueLabels)
        val coordMinDue = extractAmountFromVisualRows(page1Rows, minDueLabels)
        val rawBoxMinDue = extractStandaloneBoxAmount(normalizedRawPage1, minDueLabels)
        val sortedMinDue = extractLabeledAmountPaise(normalizedPage1Sorted, minDueLabels)
        val minimumDuePaise = (coordMinDue ?: rawBoxMinDue ?: sortedMinDue ?: emailMinDue ?: 0L).let { minDue ->
            if (resolvedTotalDuePaise != null && resolvedTotalDuePaise > 0L && minDue > resolvedTotalDuePaise) {
                listOfNotNull(emailMinDue, coordMinDue, rawBoxMinDue, sortedMinDue)
                    .firstOrNull { it in 0L..resolvedTotalDuePaise } ?: 0L
            } else {
                minDue
            }
        }

        val finalTotalDue = resolvedTotalDuePaise ?: run {
            val eqBalance = if (openingBalancePaise > 0L || paymentsCreditsPaise > 0L || purchasesDebitsPaise > 0L) {
                (openingBalancePaise - paymentsCreditsPaise + purchasesDebitsPaise + feesChargesPaise).coerceAtLeast(0L)
            } else null
            eqBalance ?: lineItems
                .filter { it.direction == TransactionDirection.DEBIT && it.expenseType != ExpenseType.BILL_PAYMENT }
                .sumOf { it.amountPaise }
        }

        // --- Reconciliation Calculation ---
        val (reconciliationDelta, reconciliationStatus) = computeReconciliation(
            totalDuePaise = finalTotalDue,
            openingBalancePaise = openingBalancePaise,
            paymentsCreditsPaise = paymentsCreditsPaise,
            purchasesDebitsPaise = purchasesDebitsPaise,
            feesChargesPaise = feesChargesPaise,
            lineItems = lineItems
        )

        val diagnostics = buildRedactedDiagnostics(
            strategyName = strategy.strategyName,
            pageCount = pageCount,
            statementDate = effectiveStatementDate,
            dueDate = dueDate,
            totalDuePaise = finalTotalDue,
            minimumDuePaise = minimumDuePaise,
            lineItemCount = lineItems.size,
            reconciliationStatus = reconciliationStatus,
            reconciliationDeltaPaise = reconciliationDelta,
            summaryZoneSample = normalizedPage1Sorted,
            profile = profileForRedaction
        )

        return ParsedStatement(
            issuer = issuer,
            bankName = bankName,
            cardName = cardName,
            cardLast4 = cardLast4,
            statementMonth = statementMonth,
            statementDateMillis = effectiveStatementMillis,
            dueDateMillis = dueDateMillis,
            totalDuePaise = finalTotalDue,
            minimumDuePaise = minimumDuePaise,
            openingBalancePaise = openingBalancePaise,
            paymentsCreditsPaise = paymentsCreditsPaise,
            purchasesDebitsPaise = purchasesDebitsPaise,
            feesChargesPaise = feesChargesPaise,
            creditLimitPaise = creditLimitPaise,
            availableLimitPaise = availableLimitPaise,
            billingPeriodStartMillis = billingPeriod?.first?.let { FinanceFormatter.localDateToEpochMillis(it) } ?: 0L,
            billingPeriodEndMillis = billingPeriod?.second?.let { FinanceFormatter.localDateToEpochMillis(it) } ?: 0L,
            reconciliationDeltaPaise = reconciliationDelta,
            reconciliationStatus = reconciliationStatus,
            parserStrategy = strategy.strategyName,
            diagnosticsSnippet = diagnostics,
            lineItems = lineItems
        )
    }

    private data class SummaryEquationResult(
        val openingPaise: Long,
        val paymentsPaise: Long,
        val purchasesPaise: Long,
        val feesPaise: Long,
        val totalPaise: Long
    )

    /**
     * Parses self-contained Page-1 horizontal balance equation lines across ALL Indian banks:
     * - 6-term: Opening - Payments + Purchases + CashAdvance + Fees = Total
     * - 5-term: Opening - Payments + Purchases + Fees = Total (HDFC, Axis, SBI, Kotak)
     * - 4-term: Opening - Payments + Purchases = Total (ICICI, Amex, OneCard)
     * Supports `-`, `_`, `(-)`, `(+)`, `(=)`, `₹`, `Rs.`, `INR`, and HDFC's `C` rupee glyph,
     * and arithmetically verifies opening - payments + purchases + fees ≈ total (within ₹2 rounding).
     */
    private fun extractSummaryEquationFromText(summaryText: String): SummaryEquationResult? {
        if (summaryText.isBlank()) return null
        val lines = summaryText.split("\n")
        for (i in lines.indices) {
            val line = lines[i]
            val lower = line.lowercase(Locale.ROOT)
            if (nonSummaryBoundaryHeaders.any { lower.contains(it) }) break
            if (isPointsOrRewardsLine(lower) || isInsidePointsSection(lines, i)) continue

            // Try 6-term first, then 5-term, then 4-term
            sixTermEquationRegex.find(line)?.let { m ->
                val opening = FinanceFormatter.parseAmountToPaise(m.groupValues[1])
                val payments = FinanceFormatter.parseAmountToPaise(m.groupValues[2])
                val purchases = FinanceFormatter.parseAmountToPaise(m.groupValues[3])
                val cashAdv = FinanceFormatter.parseAmountToPaise(m.groupValues[4])
                val fees = FinanceFormatter.parseAmountToPaise(m.groupValues[5])
                val total = FinanceFormatter.parseAmountToPaise(m.groupValues[6])
                if (opening != null && payments != null && purchases != null && cashAdv != null && fees != null && total != null) {
                    val expected = (opening - payments + purchases + cashAdv + fees).coerceAtLeast(0L)
                    if (abs(expected - total) <= 200L) {
                        return SummaryEquationResult(opening, payments, purchases + cashAdv, fees, total)
                    }
                }
            }

            fiveTermEquationRegex.find(line)?.let { m ->
                val opening = FinanceFormatter.parseAmountToPaise(m.groupValues[1])
                val payments = FinanceFormatter.parseAmountToPaise(m.groupValues[2])
                val purchases = FinanceFormatter.parseAmountToPaise(m.groupValues[3])
                val fees = FinanceFormatter.parseAmountToPaise(m.groupValues[4])
                val total = FinanceFormatter.parseAmountToPaise(m.groupValues[5])
                if (opening != null && payments != null && purchases != null && fees != null && total != null) {
                    val expected = (opening - payments + purchases + fees).coerceAtLeast(0L)
                    if (abs(expected - total) <= 200L) {
                        return SummaryEquationResult(opening, payments, purchases, fees, total)
                    }
                }
            }

            fourTermEquationRegex.find(line)?.let { m ->
                val opening = FinanceFormatter.parseAmountToPaise(m.groupValues[1])
                val payments = FinanceFormatter.parseAmountToPaise(m.groupValues[2])
                val purchases = FinanceFormatter.parseAmountToPaise(m.groupValues[3])
                val total = FinanceFormatter.parseAmountToPaise(m.groupValues[4])
                if (opening != null && payments != null && purchases != null && total != null) {
                    val expected = (opening - payments + purchases).coerceAtLeast(0L)
                    if (abs(expected - total) <= 200L) {
                        return SummaryEquationResult(opening, payments, purchases, 0L, total)
                    }
                }
            }
        }
        return null
    }

    private fun extractTopSummaryZone(fullText: String): String {
        val lines = fullText.split("\n")
        val limited = lines.take(100)
        return stripAfterNonSummaryBoundary(limited.joinToString("\n"))
    }

    private fun stripAfterNonSummaryBoundary(text: String): String {
        if (text.isBlank()) return ""
        val lines = text.split("\n")
        val kept = mutableListOf<String>()
        for (line in lines) {
            val lower = line.lowercase(Locale.ROOT).trim()
            if (nonSummaryBoundaryHeaders.any { lower.contains(it) }) {
                break
            }
            kept.add(line)
        }
        return kept.joinToString("\n")
    }

    private fun choosePlausibleStatementDate(
        candidates: List<LocalDate>,
        latestTxDate: LocalDate?,
        fallbackDate: LocalDate,
        enforceEmailProximity: Boolean
    ): LocalDate? {
        if (candidates.isEmpty()) return null
        if (enforceEmailProximity) {
            // Gmail receipt date is within ~45 days after statement generation (or 7 days before for timezone)
            val nearEmail = candidates.firstOrNull { d ->
                val diff = ChronoUnit.DAYS.between(d, fallbackDate)
                diff in -7L..60L
            }
            if (nearEmail != null) return nearEmail
        }
        if (latestTxDate != null) {
            val nearTx = candidates.firstOrNull { d ->
                val diff = ChronoUnit.DAYS.between(latestTxDate, d)
                diff in -10L..45L
            }
            if (nearTx != null) return nearTx
        }
        return candidates.first()
    }

    private fun choosePlausibleDueDate(
        candidates: List<LocalDate>,
        anchorStatementDate: LocalDate
    ): LocalDate? {
        // Payment Due Date on a credit card statement is ALWAYS between -5 days and +65 days of statement date.
        // This guarantees boilerplate 2023 MITC / Finance Charge Calculation example dates are ALWAYS rejected!
        return candidates.firstOrNull { candidate ->
            val daysFromStatement = ChronoUnit.DAYS.between(anchorStatementDate, candidate)
            daysFromStatement in -5L..65L
        }
    }

    private fun extractBillingPeriod(text: String): Pair<LocalDate, LocalDate>? {
        if (text.isBlank()) return null
        val lines = text.split("\n")
        val periodLabels = listOf("statement period", "billing period", "billing cycle", "statement cycle")
        for (i in lines.indices) {
            val lower = lines[i].lowercase(Locale.ROOT)
            if (periodLabels.none { lower.contains(it) }) continue
            val candidatesOnLine = anyDateTokenRegex.findAll(lines[i])
                .mapNotNull { parseDate(it.groupValues[1]) }
                .toList()
            if (candidatesOnLine.size >= 2) {
                val start = candidatesOnLine.first()
                val end = candidatesOnLine.last()
                if (!end.isBefore(start) && ChronoUnit.DAYS.between(start, end) in 15L..45L) {
                    return start to end
                }
            }
            if (i + 1 < lines.size) {
                val nextDates = anyDateTokenRegex.findAll(lines[i + 1])
                    .mapNotNull { parseDate(it.groupValues[1]) }
                    .toList()
                if (nextDates.size >= 2) {
                    val start = nextDates.first()
                    val end = nextDates.last()
                    if (!end.isBefore(start) && ChronoUnit.DAYS.between(start, end) in 15L..45L) {
                        return start to end
                    }
                }
            }
        }
        return null
    }

    // --- Coordinate-Aware Page-1 Layout Lookups ---

    private fun extractDateFromVisualRows(rows: List<PdfVisualRow>, labels: List<String>): LocalDate? {
        if (rows.isEmpty()) return null
        for (label in labels) {
            val isPeriod = label.contains("period")
            val match = findLabelCellInVisualRows(rows, label) ?: continue
            val (rowIdx, cell, labelXStart, labelXEnd) = match

            // 1. Same cell after label
            val lowerCell = cell.text.lowercase(Locale.ROOT)
            val idx = lowerCell.indexOf(label)
            if (idx >= 0) {
                val tail = cell.text.substring(idx + label.length)
                val sameCellDates = anyDateTokenRegex.findAll(tail).mapNotNull { parseDate(it.groupValues[1]) }.toList()
                if (sameCellDates.isNotEmpty()) {
                    return if (isPeriod) sameCellDates.last() else sameCellDates.first()
                }
            }

            // 2. Immediate cell to the right on the same row (if no other header label sits between)
            val row = rows[rowIdx]
            val rightCell = row.cells.firstOrNull { it.xStart > cell.xEnd && it.xStart - cell.xEnd <= 160f }
            if (rightCell != null && !isLikelyHeaderLabelLine(rightCell.text.lowercase(Locale.ROOT))) {
                val rightDates = anyDateTokenRegex.findAll(rightCell.text).mapNotNull { parseDate(it.groupValues[1]) }.toList()
                if (rightDates.isNotEmpty()) {
                    return if (isPeriod) rightDates.last() else rightDates.first()
                }
            }

            // 3. Vertically aligned cell directly beneath the label's X-span
            val anchorY = row.y
            for (nextIdx in (rowIdx + 1) until rows.size.coerceAtMost(rowIdx + 5)) {
                val nextRow = rows[nextIdx]
                if (nextRow.y - anchorY > 68f) break
                val alignedCells = nextRow.cells.filter { c ->
                    c.xEnd >= labelXStart - 24f && c.xStart <= labelXEnd + 32f
                }
                for (aligned in alignedCells) {
                    val dates = anyDateTokenRegex.findAll(aligned.text).mapNotNull { parseDate(it.groupValues[1]) }.toList()
                    if (dates.isNotEmpty()) {
                        return if (isPeriod) dates.last() else dates.first()
                    }
                }
            }
        }
        return null
    }

    private fun extractAmountFromVisualRows(rows: List<PdfVisualRow>, labels: List<String>): Long? {
        if (rows.isEmpty()) return null
        for (label in labels) {
            val match = findLabelCellInVisualRows(rows, label) ?: continue
            val (rowIdx, cell, labelXStart, labelXEnd) = match
            val lowerCell = cell.text.lowercase(Locale.ROOT)
            if (isProseDisclaimerLine(lowerCell) || isPointsOrRewardsLine(lowerCell)) continue

            // 1. Same cell right after label
            val idx = lowerCell.indexOf(label)
            if (idx >= 0) {
                val tail = cell.text.substring(idx + label.length)
                anchoredAfterLabelAmountRegex.find(tail)?.let { m ->
                    if (m.groupValues[2].equals("cr", ignoreCase = true)) return 0L
                    FinanceFormatter.parseAmountToPaise(m.groupValues[1])?.takeIf { it >= 0L }?.let { return it }
                }
            }

            // 2. Right-adjacent cell on the same visual row (supports wide Account Summary cards like Scapia)
            val row = rows[rowIdx]
            val rightCell = row.cells.firstOrNull { it.xStart > cell.xEnd && it.xStart - cell.xEnd <= 320f }
            if (rightCell != null && !isLikelyHeaderLabelLine(rightCell.text.lowercase(Locale.ROOT))) {
                val amts = extractSummaryAmountsFromLine(rightCell.text)
                if (amts.size == 1) return amts[0].second
            }

            // 3. Vertically aligned cell directly below the label's X-span (handles 3-line wrapped headers & operator rows)
            val anchorY = row.y
            for (nextIdx in (rowIdx + 1) until rows.size.coerceAtMost(rowIdx + 7)) {
                val nextRow = rows[nextIdx]
                if (nextRow.y - anchorY > 92f) break
                val alignedCells = nextRow.cells.filter { c ->
                    c.xEnd >= labelXStart - 24f && c.xStart <= labelXEnd + 36f
                }
                if (alignedCells.isEmpty()) continue
                val combinedAligned = alignedCells.joinToString(" ") { it.text }.trim()
                val alignedLower = combinedAligned.lowercase(Locale.ROOT)
                // Skip pure arithmetic operator rows ("_", "-", "+", "=", "(-)", "(+)")
                if (Regex("""^[_\-+=\s()]+$""").matches(combinedAligned)) continue
                if (isPointsOrRewardsLine(alignedLower) || isProseDisclaimerLine(alignedLower)) continue
                val amts = extractSummaryAmountsFromLine(combinedAligned)
                if (amts.size == 1) return amts[0].second
                // Stop if we hit a distinct non-currency header beneath
                val stripped = alignedLower.replace(Regex("""[\s.`₹:()\-]|rs|inr|including|cash|received|current|billing|cycle"""), "")
                if (stripped.isNotEmpty() && isLikelyHeaderLabelLine(alignedLower)) break
            }
        }
        return null
    }

    private data class VisualLabelMatch(
        val rowIndex: Int,
        val cell: PdfTextCell,
        val xStart: Float,
        val xEnd: Float
    )

    private fun findLabelCellInVisualRows(rows: List<PdfVisualRow>, label: String): VisualLabelMatch? {
        for (i in rows.indices) {
            val row = rows[i]
            val rowJoinedLower = row.joinedText(" ").lowercase(Locale.ROOT)
            if (nonSummaryBoundaryHeaders.any { rowJoinedLower.contains(it) }) break

            for (cell in row.cells) {
                val lower = cell.text.lowercase(Locale.ROOT)
                if (isProseDisclaimerLine(lower) || isPointsOrRewardsLine(lower)) continue
                if (lower.contains(label)) {
                    return VisualLabelMatch(i, cell, cell.xStart, cell.xEnd)
                }
            }
            // Check 2-row wrapped header cell (e.g. Row i: "Total Payment" + Row i+1: "Due" aligned on X)
            val words = label.split(" ")
            if (words.size >= 2 && i + 1 < rows.size) {
                val firstPart = words.dropLast(1).joinToString(" ")
                val lastPart = words.last()
                val nextRow = rows[i + 1]
                if (nextRow.y - row.y <= 22f) {
                    for (cell in row.cells) {
                        val lower = cell.text.lowercase(Locale.ROOT)
                        if (!lower.contains(firstPart)) continue
                        val belowCell = nextRow.cells.firstOrNull { c ->
                            c.xEnd >= cell.xStart - 16f && c.xStart <= cell.xEnd + 24f &&
                                c.text.lowercase(Locale.ROOT).contains(lastPart)
                        }
                        if (belowCell != null) {
                            return VisualLabelMatch(
                                rowIndex = i + 1,
                                cell = belowCell,
                                xStart = minOf(cell.xStart, belowCell.xStart),
                                xEnd = maxOf(cell.xEnd, belowCell.xEnd)
                            )
                        }
                    }
                }
            }
        }
        return null
    }

    private fun extractSummaryFieldAmount(
        page1Rows: List<PdfVisualRow>,
        rawPage1: String,
        sortedSummary: String,
        labels: List<String>,
        preferRaw: Boolean
    ): Long? {
        extractAmountFromVisualRows(page1Rows, labels)?.let { return it }
        return if (preferRaw) {
            extractStandaloneBoxAmount(rawPage1, labels) ?: extractLabeledAmountPaise(sortedSummary, labels)
        } else {
            extractLabeledAmountPaise(sortedSummary, labels) ?: extractStandaloneBoxAmount(rawPage1, labels)
        }
    }

    /**
     * Strictly matches an exact summary key-value row label (e.g. Scapia's "Transactions   +₹3,067.00")
     * without ever colliding with transaction section headers like "Domestic Transactions".
     */
    private fun extractExactSummaryRowAmount(
        page1Rows: List<PdfVisualRow>,
        rawPage1: String,
        sortedSummary: String,
        exactLabel: String
    ): Long? {
        val targetLower = exactLabel.lowercase(Locale.ROOT)
        // 1. Coordinate-aware Page-1 exact cell + right-adjacent amount cell
        for (row in page1Rows) {
            val rowJoinedLower = row.joinedText(" ").lowercase(Locale.ROOT)
            if (nonSummaryBoundaryHeaders.any { rowJoinedLower.contains(it) }) break
            for (cell in row.cells) {
                val cellClean = cell.text.trim().lowercase(Locale.ROOT)
                if (cellClean == targetLower) {
                    val rightCell = row.cells.firstOrNull { it.xStart > cell.xEnd && it.xStart - cell.xEnd <= 320f }
                    if (rightCell != null && anyDateTokenRegex.find(rightCell.text) == null) {
                        val amts = extractSummaryAmountsFromLine(rightCell.text)
                        if (amts.size == 1) return amts[0].second
                    }
                } else if (cellClean.startsWith(targetLower)) {
                    val tail = cell.text.trim().substring(targetLower.length)
                    anchoredAfterLabelAmountRegex.find(tail)?.let { m ->
                        if (m.groupValues[2].equals("cr", ignoreCase = true)) return 0L
                        FinanceFormatter.parseAmountToPaise(m.groupValues[1])?.takeIf { it >= 0L }?.let { return it }
                    }
                }
            }
        }

        // 2. Standalone box or same-line strict key-value in Page 1 raw/sorted text
        for (source in listOf(rawPage1, sortedSummary)) {
            if (source.isBlank()) continue
            val lines = source.split("\n").map { it.trim() }.filter { it.isNotBlank() }
            for (i in lines.indices) {
                val lower = lines[i].lowercase(Locale.ROOT)
                if (nonSummaryBoundaryHeaders.any { lower.contains(it) }) break
                if (lower == targetLower && i + 1 < lines.size) {
                    val nextLine = lines[i + 1]
                    if (anyDateTokenRegex.find(nextLine) == null && !isLikelyHeaderLabelLine(nextLine.lowercase(Locale.ROOT))) {
                        val amts = extractSummaryAmountsFromLine(nextLine)
                        if (amts.size == 1) return amts[0].second
                    }
                } else if (lower.startsWith(targetLower)) {
                    val tail = lines[i].substring(targetLower.length)
                    // Require immediate separator/sign/currency right after exact label (never "Transactions for Nov")
                    if (Regex("""^\s*[:=]?\s*[+\-]?\s*(?:rs\.?|inr|₹|`)""", RegexOption.IGNORE_CASE).containsMatchIn(tail)) {
                        anchoredAfterLabelAmountRegex.find(tail)?.let { m ->
                            if (m.groupValues[2].equals("cr", ignoreCase = true)) return 0L
                            FinanceFormatter.parseAmountToPaise(m.groupValues[1])?.takeIf { it >= 0L }?.let { return it }
                        }
                    }
                }
            }
        }
        return null
    }

    private fun extractCardLast4(
        summaryText: String,
        fullText: String,
        subject: String,
        knownCardLast4s: List<String> = emptyList()
    ): String {
        val header = "$subject\n${summaryText.ifBlank { fullText.take(3500) }}"

        // 1. Check if any known/registered 4-digit card endings appear in masked/card context
        val cleanKnown = knownCardLast4s.filter { it.length == 4 }.distinct()
        for (known in cleanKnown) {
            val maskedKnown = Regex(
                """(?i)(?:x{2,12}|\*{2,12}|•{2,12}|ending\s*(?:with|in)?|card\s*(?:no\.?|number|ref\.?|id)?)\s*[:#\s\-]*$known\b"""
            )
            if (maskedKnown.containsMatchIn(header)) {
                return known
            }
        }

        // 2. Apply strict credit-card number patterns (including multi-line headers)
        for (pattern in cardNumberLast4Patterns) {
            val match = pattern.find(header)
            val digits = match?.groupValues?.getOrNull(1)
            if (!digits.isNullOrBlank() && digits.length == 4) {
                return digits
            }
        }

        // 3. Fallback: if exactly one registered card last-4 appears cleanly in the header
        val headerMatches = cleanKnown.filter { known ->
            Regex("""(?<!\d)$known(?!\d)""").containsMatchIn(header)
        }
        if (headerMatches.size == 1) {
            return headerMatches.first()
        }
        return ""
    }

    private fun extractCardName(
        strategy: IssuerStatementStrategy,
        issuer: BankIssuer,
        summaryText: String,
        subject: String,
        last4: String
    ): String {
        val headerLower = "$subject ${summaryText.take(1800)}".lowercase(Locale.ROOT)

        // Check issuer strategy's known card names first
        for ((needle, label) in strategy.knownCardNameHints()) {
            if (headerLower.contains(needle)) {
                return if (last4.isNotBlank()) "$label ••$last4" else label
            }
        }

        // Dynamic fallback for ANY future / new credit card product title (e.g. "<Product Name> Credit Card Statement")
        val topLines = summaryText.split("\n").map { it.trim() }.filter { it.isNotBlank() }.take(6)
        val dynamicTitleRegex = Regex("""(?i)^([A-Za-z0-9][A-Za-z0-9\s&+\-]{2,36}?)\s+(?:co-?branded\s+)?credit\s*card(?:\s+(?:e-?)?statement)?$""")
        val genericBankWords = setOf(
            "hdfc bank", "icici bank", "axis bank", "indusind bank", "federal bank",
            "sbi", "sbi card", "kotak bank", "kotak mahindra bank", "idfc first bank",
            "rbl bank", "yes bank", "au small finance bank", "hsbc", "standard chartered",
            "bank of baroda", "american express", "your", "monthly", "e-statement"
        )
        for (line in topLines) {
            val cleaned = line.replace(Regex("""^(?:your|the)\s+""", RegexOption.IGNORE_CASE), "").trim()
            val match = dynamicTitleRegex.find(cleaned) ?: continue
            val candidate = match.groupValues[1]
                .replace(Regex("""(?i)\b(?:bank|limited|ltd)\b"""), "")
                .replace(Regex("""\s{2,}"""), " ")
                .trim(' ', '-', '|')
            val lowerCand = candidate.lowercase(Locale.ROOT)
            if (candidate.length in 4..34 && lowerCand !in genericBankWords && !lowerCand.startsWith("statement")) {
                return if (last4.isNotBlank()) "$candidate ••$last4" else candidate
            }
        }

        val base = when (issuer) {
            BankIssuer.FEDERAL_SCAPIA -> "Federal Scapia Card"
            BankIssuer.HDFC -> "HDFC Credit Card"
            BankIssuer.AXIS -> "Axis Credit Card"
            BankIssuer.ICICI -> "ICICI Credit Card"
            BankIssuer.INDUSIND -> "IndusInd Credit Card"
            BankIssuer.SBI -> "SBI Credit Card"
            BankIssuer.KOTAK -> "Kotak Credit Card"
            BankIssuer.IDFC -> "IDFC FIRST Card"
            BankIssuer.AMEX -> "Amex Card"
            BankIssuer.ONECARD -> "OneCard"
            else -> "${issuer.displayName} Card"
        }
        return if (last4.isNotBlank()) "$base ••$last4" else base
    }

    private fun extractLabeledDate(text: String, labels: List<String>): LocalDate? {
        return extractAllLabeledDates(text, labels).firstOrNull()
    }

    private fun extractAllLabeledDates(text: String, labels: List<String>): List<LocalDate> {
        if (text.isBlank()) return emptyList()
        val lines = text.split("\n")
        val found = mutableListOf<LocalDate>()

        for (i in lines.indices) {
            val line = lines[i]
            val lower = line.lowercase(Locale.ROOT)
            if (nonSummaryBoundaryHeaders.any { lower.contains(it) }) break
            if (isProseDisclaimerLine(lower)) continue

            // Check direct match on line i, OR 2-line wrapped header ("Payment\nDue Date")
            var matchedLabel = labels.firstOrNull { lower.contains(it) }
            var headerEndLine = i
            var labelOffset = if (matchedLabel != null) lower.indexOf(matchedLabel) else -1

            if (matchedLabel == null && i + 1 < lines.size) {
                val nextLower = lines[i + 1].lowercase(Locale.ROOT)
                for (candidate in labels) {
                    val words = candidate.split(" ")
                    if (words.size >= 2) {
                        val firstPart = words.dropLast(1).joinToString(" ")
                        val lastPart = words.last()
                        val idx = lower.indexOf(firstPart)
                        if (idx >= 0 && nextLower.contains(lastPart) && anyDateTokenRegex.find(lines[i + 1]) == null) {
                            matchedLabel = candidate
                            headerEndLine = i + 1
                            labelOffset = idx
                            break
                        }
                    }
                }
            }
            if (matchedLabel == null || labelOffset < 0) continue

            val isPeriodLabel = matchedLabel.contains("period")

            // 1. Check same line strictly AFTER the label (case-insensitive slicing!)
            if (headerEndLine == i) {
                val afterIdx = (labelOffset + matchedLabel.length).coerceAtMost(line.length)
                val afterLabel = line.substring(afterIdx)
                val afterMatches = anyDateTokenRegex.findAll(afterLabel).toList()
                if (afterMatches.isNotEmpty()) {
                    val picked = if (isPeriodLabel) afterMatches.last() else afterMatches.first()
                    parseDate(picked.groupValues[1])?.let { found.add(it) }
                    continue
                }
            }

            // 2. Check columnar / card-box layout below label (up to 3 lines, skipping blank/sub-label lines)
            val sameLineMatches = anyDateTokenRegex.findAll(line).toList()
            if (sameLineMatches.isEmpty() || headerEndLine > i) {
                for (offset in 1..3) {
                    val dataIdx = headerEndLine + offset
                    if (dataIdx >= lines.size) break
                    val nextLine = lines[dataIdx]
                    val nextLower = nextLine.lowercase(Locale.ROOT)
                    if (nonSummaryBoundaryHeaders.any { nextLower.contains(it) }) break
                    if (isProseDisclaimerLine(nextLower)) continue

                    val datesOnNext = anyDateTokenRegex.findAll(nextLine).toList()
                    if (datesOnNext.isEmpty()) {
                        val trimmed = nextLine.trim()
                        if (trimmed.isEmpty() || trimmed.length <= 32) continue else break
                    }

                    if (datesOnNext.size == 1) {
                        parseDate(datesOnNext[0].groupValues[1])?.let { found.add(it) }
                    } else {
                        if (isPeriodLabel) {
                            parseDate(datesOnNext.last().groupValues[1])?.let { found.add(it) }
                        } else {
                            // Pick date closest in proportional horizontal offset to the label
                            val headerLen = line.length.coerceAtLeast(1).toDouble()
                            val dataLen = nextLine.length.coerceAtLeast(1).toDouble()
                            val labelRel = labelOffset.toDouble() / headerLen
                            val closest = datesOnNext.minByOrNull {
                                abs((it.range.first.toDouble() / dataLen) - labelRel)
                            }
                            closest?.groupValues?.getOrNull(1)?.let { parseDate(it)?.let { d -> found.add(d) } }
                        }
                    }
                    break
                }
            }
        }
        return found.distinct()
    }

    private fun isProseDisclaimerLine(lower: String): Boolean {
        val unconditionalProseMarkers = listOf(
            "for example", "illustration", "illustrative", "assuming that",
            "suppose you", "if you pay", "please pay", "to avoid",
            "late payment fee", "late fee of", "will be charged", "interest will",
            "making only the minimum", "making minimum", "finance charges will",
            "per annum", "p.a.", "interest free period", "subject to"
        )
        if (unconditionalProseMarkers.any { lower.contains(it) }) return true
        if (lower.length >= 90 && (lower.contains("late payment") || lower.contains("late fee"))) return true
        return false
    }

    private fun isPointsOrRewardsLine(lower: String): Boolean {
        val pointsMarkers = listOf(
            "reward point", "rewards point", "cashpoint", "cash point",
            "neucoin", "neu coin", "scapia coin", "supercoin", "edge reward",
            "payback point", "membership reward", "bonus point", "milestone point",
            "loyalty point", "points earned", "points redeemed", "points expired",
            "points balance", "opening points", "closing points", "total points",
            "available points", "points summary", "reward summary", "rewards summary",
            "air miles", "cv points", "maharaja points", "intermiles"
        )
        return pointsMarkers.any { lower.contains(it) }
    }

    private fun isInsidePointsSection(lines: List<String>, index: Int): Boolean {
        val lookbackStart = (index - 3).coerceAtLeast(0)
        for (j in lookbackStart until index) {
            val prevLower = lines[j].lowercase(Locale.ROOT)
            if (prevLower.contains("payment due") || prevLower.contains("amount due")) {
                return false
            }
            if (isPointsOrRewardsLine(prevLower)) {
                return true
            }
        }
        return false
    }

    private fun extractSummaryAmountsFromLine(line: String): List<Pair<Int, Long>> {
        // Strip dates first so dd/MM/yyyy or years never masquerade as amounts
        val masked = anyDateTokenRegex.replace(line) { " ".repeat(it.value.length) }
        val results = mutableListOf<Pair<Int, Long>>()
        for (match in summaryAmountRegex.findAll(masked)) {
            val rawNum = match.groupValues[1].ifBlank { match.groupValues[2] }
            if (rawNum.isBlank()) continue
            val isCredit = match.groupValues[3].equals("cr", ignoreCase = true)
            val paise = if (isCredit) 0L else (FinanceFormatter.parseAmountToPaise(rawNum) ?: continue)
            if (paise >= 0L) {
                results.add(match.range.first to paise)
            }
        }
        return results
    }

    private fun extractStrictKeyValueAmount(text: String, labels: List<String>): Long? {
        if (text.isBlank()) return null
        val lines = text.split("\n").map { it.trim() }.filter { it.isNotBlank() }
        for (label in labels) {
            for (i in lines.indices) {
                val lower = lines[i].lowercase(Locale.ROOT)
                if (nonSummaryBoundaryHeaders.any { lower.contains(it) }) break
                if (isProseDisclaimerLine(lower) || isPointsOrRewardsLine(lower) || isInsidePointsSection(lines, i)) continue
                val idx = lower.indexOf(label)
                if (idx < 0) continue

                val tail = lines[i].substring(idx + label.length)
                anchoredAfterLabelAmountRegex.find(tail)?.let { m ->
                    if (m.groupValues[2].equals("cr", ignoreCase = true)) return 0L
                    val paise = FinanceFormatter.parseAmountToPaise(m.groupValues[1])
                    if (paise != null && paise >= 0L) return paise
                }

                val remainder = lower.replace(label, "")
                    .replace(Regex("""\([^)]*\)"""), "")
                    .replace(Regex("""[:=\-₹.`\s]|rs|inr"""), "")
                if (remainder.isEmpty() && i + 1 < lines.size) {
                    val nextLower = lines[i + 1].lowercase(Locale.ROOT)
                    if (isPointsOrRewardsLine(nextLower) || isProseDisclaimerLine(nextLower)) continue
                    val nextAmounts = extractSummaryAmountsFromLine(lines[i + 1])
                    if (nextAmounts.size == 1) return nextAmounts[0].second
                }
            }
        }
        return null
    }

    private fun extractStandaloneBoxAmount(rawPage1Text: String, labels: List<String>): Long? {
        if (rawPage1Text.isBlank()) return null
        val lines = rawPage1Text.split("\n").map { it.trim() }.filter { it.isNotBlank() }
        for (label in labels) {
            for (i in lines.indices) {
                val lower = lines[i].lowercase(Locale.ROOT)
                if (nonSummaryBoundaryHeaders.any { lower.contains(it) }) break
                if (isProseDisclaimerLine(lower) || isPointsOrRewardsLine(lower) || isInsidePointsSection(lines, i)) continue
                val idx = lower.indexOf(label)
                if (idx < 0) continue

                val tail = lines[i].substring(idx + label.length)
                anchoredAfterLabelAmountRegex.find(tail)?.let { m ->
                    if (m.groupValues[2].equals("cr", ignoreCase = true)) return 0L
                    val paise = FinanceFormatter.parseAmountToPaise(m.groupValues[1])
                    if (paise != null && paise >= 0L) return paise
                }

                val cleanedRemainder = lower.replace(label, "")
                    .replace(Regex("""\([^)]*\)"""), "")
                    .replace(Regex("""[:=\-₹.`\s]|rs|inr"""), "")
                if (cleanedRemainder.isEmpty()) {
                    for (offset in 1..2) {
                        if (i + offset >= lines.size) break
                        val candidateLine = lines[i + offset]
                        val candLower = candidateLine.lowercase(Locale.ROOT)
                        if (offset == 1 && isLikelyHeaderLabelLine(candLower)) break
                        val amts = extractSummaryAmountsFromLine(candidateLine)
                        if (amts.size == 1) return amts[0].second
                        if (candLower.replace(Regex("""[\s.`₹:\-]|rs|inr"""), "").isNotEmpty()) break
                    }
                }
            }
        }
        return null
    }

    private fun isLikelyHeaderLabelLine(lower: String): Boolean {
        val headerWords = listOf(
            "minimum", "payment due", "due date", "statement date", "credit limit",
            "available", "cash limit", "opening balance", "previous balance", "total"
        )
        return headerWords.any { lower.contains(it) } && extractSummaryAmountsFromLine(lower).isEmpty()
    }

    private fun chooseBestTotalDue(
        emailDue: Long?,
        coordDue: Long?,
        rawBoxDue: Long?,
        sortedDue: Long?,
        nonDueAmounts: Set<Long>,
        preferRaw: Boolean
    ): Long? {
        val coordSafe = coordDue?.takeIf { it == 0L || it !in nonDueAmounts }
        val rawSafe = rawBoxDue?.takeIf { it == 0L || it !in nonDueAmounts }
        val sortedSafe = sortedDue?.takeIf { it == 0L || it !in nonDueAmounts }

        if (emailDue != null && emailDue >= 0L) {
            if (coordSafe == emailDue || rawSafe == emailDue || sortedSafe == emailDue) return emailDue
            if (coordSafe == null && rawSafe == null && sortedSafe == null) return emailDue
            // Bank's own email key-value is cleaner than conflicting multi-column PDF reads
            if (coordSafe != sortedSafe || rawSafe != sortedSafe) return emailDue
            return emailDue
        }

        return if (preferRaw) {
            coordSafe ?: rawSafe ?: sortedSafe ?: coordDue ?: rawBoxDue ?: sortedDue
        } else {
            coordSafe ?: rawSafe ?: sortedSafe ?: coordDue ?: rawBoxDue ?: sortedDue
        }
    }

    private val knownAmountColumnHeaders = listOf(
        "available credit limit", "available cash limit", "available credit", "available limit",
        "total credit limit", "credit limit", "total limit", "cash limit",
        "total amount due", "total payment due", "total dues", "total balance due",
        "current balance due", "net amount due", "new balance",
        "minimum amount due", "minimum payment due", "minimum dues", "min amount due", "min. amount due", "minimum due", "min due",
        "opening balance", "previous balance", "previous statement balance", "previous statement dues", "previous dues", "closing balance",
        "payments and refunds", "payments & refunds", "payments/credits received", "payments / credits received",
        "payments & other credits", "payments and other credits", "payments/other credits",
        "payments/credits", "payment/credits", "payments / credits", "payments received", "total credits",
        "purchases & other charges", "purchases and other charges", "purchases/other charges",
        "purchases/debit", "purchases / debit", "purchase/debit", "purchases/debits", "purchase/debits", "purchases / debits",
        "purchases & charges", "purchases & debits", "new purchases", "total purchases", "total debits",
        "cash advances", "cash advance", "cash withdrawals", "cash withdrawal",
        "fees and interest", "fees & interest", "fees, charges & taxes", "charges & taxes",
        "finance charges", "fees & charges", "fees and charges", "interest charges", "other charges",
        "amount payable", "total payable", "total due"
    )

    private fun findAmountHeaderColumnsInOrder(headerLower: String, includeWrappedPrefixes: Boolean = false): List<Pair<String, Int>> {
        val occupied = BooleanArray(headerLower.length)
        val matched = mutableListOf<Pair<String, Int>>()
        val candidates = if (includeWrappedPrefixes) {
            knownAmountColumnHeaders + listOf(
                "total payment", "minimum payment", "total amount", "minimum amount", "available credit"
            )
        } else {
            knownAmountColumnHeaders
        }
        for (phrase in candidates.distinct().sortedByDescending { it.length }) {
            var searchFrom = 0
            while (searchFrom < headerLower.length) {
                val pos = headerLower.indexOf(phrase, searchFrom)
                if (pos < 0) break
                val end = pos + phrase.length
                val overlaps = (pos until end).any { occupied[it] }
                if (!overlaps) {
                    for (k in pos until end) occupied[k] = true
                    matched.add(phrase to pos)
                }
                searchFrom = end
            }
        }
        return matched.sortedBy { it.second }
    }

    private fun extractLabeledAmountPaise(summaryText: String, labels: List<String>): Long? {
        if (summaryText.isBlank()) return null
        val lines = summaryText.split("\n")
        return extractLabeledAmountInRange(lines, lines.indices, labels)
    }

    private fun extractLabeledAmountInRange(
        lines: List<String>,
        range: IntRange,
        labels: List<String>
    ): Long? {
        for (matchedLabel in labels) {
            for (i in range) {
                val line = lines[i]
                val lower = line.lowercase(Locale.ROOT)
                if (nonSummaryBoundaryHeaders.any { lower.contains(it) }) break
                if (isProseDisclaimerLine(lower) || isPointsOrRewardsLine(lower) || isInsidePointsSection(lines, i)) continue

                var labelOffset = lower.indexOf(matchedLabel)
                var headerEndLine = i
                var matchedKeyInHeader = matchedLabel

                if (labelOffset < 0 && i + 1 < lines.size) {
                    val words = matchedLabel.split(" ")
                    if (words.size >= 2) {
                        val firstPart = words.dropLast(1).joinToString(" ")
                        val lastPart = words.last()
                        val firstIdx = lower.indexOf(firstPart)
                        val nextLower = lines[i + 1].lowercase(Locale.ROOT)
                        if (firstIdx >= 0 && nextLower.contains(lastPart) && extractSummaryAmountsFromLine(lines[i + 1]).isEmpty()) {
                            labelOffset = firstIdx
                            headerEndLine = i + 1
                            matchedKeyInHeader = firstPart
                        }
                    }
                }
                if (labelOffset < 0) continue

                if (headerEndLine == i) {
                    val afterIdx = labelOffset + matchedLabel.length
                    val tail = if (afterIdx < line.length) line.substring(afterIdx) else ""
                    val sameLineMatch = anchoredAfterLabelAmountRegex.find(tail)
                    if (sameLineMatch != null) {
                        if (sameLineMatch.groupValues[2].equals("cr", ignoreCase = true)) return 0L
                        val parsed = FinanceFormatter.parseAmountToPaise(sameLineMatch.groupValues[1])
                        if (parsed != null && parsed >= 0L) return parsed
                    }
                }

                val isWrappedHeader = headerEndLine > i
                for (rowOffset in 1..2) {
                    val dataIdx = headerEndLine + rowOffset
                    if (dataIdx >= lines.size) break
                    val dataLine = lines[dataIdx]
                    val dataLower = dataLine.lowercase(Locale.ROOT)
                    if (nonSummaryBoundaryHeaders.any { dataLower.contains(it) }) break
                    val nextAmounts = extractSummaryAmountsFromLine(dataLine)
                    if (nextAmounts.isEmpty()) {
                        val trimmed = dataLine.trim()
                        if (trimmed.isEmpty() || trimmed.length <= 45) continue else break
                    }

                    val headerCols = findAmountHeaderColumnsInOrder(lower, includeWrappedPrefixes = isWrappedHeader)
                    val targetColIdx = headerCols.indexOfFirst { it.first == matchedKeyInHeader || it.first == matchedLabel }

                    if (nextAmounts.size == 1) {
                        if (headerCols.size <= 1 || targetColIdx == 0) {
                            return nextAmounts[0].second
                        }
                        continue
                    }

                    if (targetColIdx >= 0 && headerCols.size == nextAmounts.size) {
                        return nextAmounts[targetColIdx].second
                    }
                    if (targetColIdx >= 0 && targetColIdx < nextAmounts.size && headerCols.size >= 2) {
                        if (targetColIdx == 0 && labelOffset <= 6) return nextAmounts.first().second
                        if (targetColIdx == headerCols.lastIndex && labelOffset > lower.length / 2) return nextAmounts.last().second
                    }

                    val headerLen = line.length.coerceAtLeast(1).toDouble()
                    val dataLen = dataLine.length.coerceAtLeast(1).toDouble()
                    val labelRelPos = labelOffset.toDouble() / headerLen
                    val closest = nextAmounts.minByOrNull { (pos, _) ->
                        abs((pos.toDouble() / dataLen) - labelRelPos)
                    }
                    if (closest != null) return closest.second
                }
            }
        }
        return null
    }

    private fun extractLineItems(
        text: String,
        strategy: IssuerStatementStrategy,
        issuer: BankIssuer,
        cardLast4: String
    ): List<ParsedStatementLineItem> {
        val rawLines = text.split("\n").map { it.trim() }.filter { it.isNotBlank() }
        val results = mutableListOf<ParsedStatementLineItem>()

        val skipLinePhrases = listOf(
            "opening balance", "closing balance", "total amount due", "minimum amount due",
            "total payment due", "minimum payment due", "total dues",
            "payment due date", "statement date", "credit limit", "available limit",
            "available credit", "cash limit", "previous balance", "previous statement balance",
            "statement period", "reward points summary", "statement summary", "account summary",
            "payment summary", "points earned", "points redeemed", "total purchases",
            "total debits", "total credits", "total spends", "total outstanding", "net payable",
            "sub total", "subtotal", "total domestic", "total international",
            "past dues", "current dues", "billed amount", "total credit", "total debit",
            "page ", "gstin", "sac code"
        )

        val pauseSectionHeaders = listOf(
            "loan summary", "emi summary", "active emi", "smartemi summary",
            "existing emi", "summary of emi", "insta loan summary",
            "important information", "terms and conditions", "terms & conditions",
            "finance charge calculation", "interest calculation", "illustrative example",
            "most important terms", "mitc", "schedule of charges"
        )
        val resumeSectionHeaders = listOf(
            "domestic transactions", "international transactions", "transaction details",
            "date & time", "transaction description", "billed transactions",
            "card transactions", "upi transactions", "recent transactions"
        )
        val creditPrefixBeforeAmountRegex = Regex(
            """(?:^|\s)(?:\+\s*(?:C|₹|Rs\.?|INR|`)?|(?:C|₹|Rs\.?|INR|`)\s*\+|-\s*(?:C|₹|Rs\.?|INR|`))\s*$""",
            RegexOption.IGNORE_CASE
        )
        val ccCreditKeywords = listOf(
            "payment received", "payment thank you", "payment - thank you",
            "bppy", "bbps payment received", "cc payment", "credit card payment",
            "tele transfer credit", "netbanking transfer",
            "autopay", "auto pay", "auto-pay", "standing instruction",
            "neft cr", "imps cr", "upi cr",
            "credit voucher", "cashback", "refund", "reversal", "reversed",
            "chargeback", "fee waiver", "surcharge waiver", "adjustment credit",
            "emi cancellation", "emi foreclosure credit"
        )

        var inNonTxSection = false
        var occurrenceIndex = 0
        var i = 0
        while (i < rawLines.size) {
            val baseLine = rawLines[i]
            val baseLower = baseLine.lowercase(Locale.ROOT)
            if (resumeSectionHeaders.any { baseLower.contains(it) }) {
                inNonTxSection = false
                i++
                continue
            }
            if (pauseSectionHeaders.any { baseLower.contains(it) } && dateStartRegex.find(baseLine) == null) {
                inNonTxSection = true
                i++
                continue
            }
            if (inNonTxSection || isPointsOrRewardsLine(baseLower) || isProseDisclaimerLine(baseLower) ||
                skipLinePhrases.any { baseLower.contains(it) }
            ) {
                i++
                continue
            }

            val dateMatch = dateStartRegex.find(baseLine)
            if (dateMatch == null) {
                i++
                continue
            }
            val txDate = parseDate(dateMatch.groupValues[1])
            if (txDate == null) {
                i++
                continue
            }

            // Stitch wrapped multi-line transactions:
            // If current line starts with a date but has NO amount yet, append up to 2 continuation lines
            // that don't start with a new date or section header until an amount appears.
            var combinedLine = baseLine
            var consumedExtra = 0
            val initialRest = combinedLine.substring(dateMatch.range.last + 1).trim()
            if (amountTokenRegex.find(initialRest) == null && currencyWholeAmountEndRegex.find(initialRest) == null) {
                while (consumedExtra < 2 && i + 1 + consumedExtra < rawLines.size) {
                    val nextCandidate = rawLines[i + 1 + consumedExtra]
                    val nextLower = nextCandidate.lowercase(Locale.ROOT)
                    if (dateStartRegex.find(nextCandidate) != null) break
                    if (pauseSectionHeaders.any { nextLower.contains(it) } ||
                        resumeSectionHeaders.any { nextLower.contains(it) } ||
                        skipLinePhrases.any { nextLower.contains(it) }
                    ) break

                    combinedLine = "$combinedLine $nextCandidate"
                    consumedExtra++
                    val stitchedRest = combinedLine.substring(dateMatch.range.last + 1).trim()
                    if (amountTokenRegex.find(stitchedRest) != null || currencyWholeAmountEndRegex.find(stitchedRest) != null) {
                        break
                    }
                }
            }
            i += 1 + consumedExtra

            val lower = combinedLine.lowercase(Locale.ROOT)
            val restAfterDate = combinedLine.substring(dateMatch.range.last + 1).trim()
            if (restAfterDate.length < 4) continue

            // Detect forex amount if present (e.g., "USD 19.99") so we preserve it in notes and still pick rightmost INR amount
            val forexMatch = forexMarkerRegex.find(restAfterDate)
            val forexNote = forexMatch?.let { "Forex: ${it.groupValues[1].uppercase(Locale.ROOT)} ${it.groupValues[2]}" }.orEmpty()

            val allAmounts = amountTokenRegex.findAll(restAfterDate).toList()
            val amountMatch = allAmounts.lastOrNull() ?: currencyWholeAmountEndRegex.find(restAfterDate) ?: continue
            val amountPaise = FinanceFormatter.parseAmountToPaise(amountMatch.groupValues[1]) ?: continue
            if (amountPaise <= 0L) continue

            val rawBeforeAmount = restAfterDate.substring(0, amountMatch.range.first)
            val crDrSuffix = amountMatch.groupValues[2].lowercase(Locale.ROOT)
            val trailingAfterAmount = restAfterDate.substring(amountMatch.range.last + 1).trim().lowercase(Locale.ROOT)

            val strategyCreditOverride = strategy.isCreditLineOverride(
                rawBeforeAmount = rawBeforeAmount,
                trailingAfterAmount = trailingAfterAmount,
                lowerLine = lower,
                crDrSuffix = crDrSuffix
            )

            val hasLeadingPlusOrCreditSign = creditPrefixBeforeAmountRegex.containsMatchIn(rawBeforeAmount)
            val isCredit = strategyCreditOverride ?: (
                crDrSuffix == "cr" ||
                    trailingAfterAmount.startsWith("cr") ||
                    trailingAfterAmount == "+" ||
                    trailingAfterAmount.startsWith("+ ") ||
                    lower.endsWith(" cr") ||
                    hasLeadingPlusOrCreditSign ||
                    ccCreditKeywords.any { lower.contains(it) }
                )

            val direction = if (isCredit) TransactionDirection.CREDIT else TransactionDirection.DEBIT

            // Strip forex fragment from merchant description cleanly while keeping it in notes
            val descWithoutForex = if (forexMatch != null) {
                rawBeforeAmount.replace(forexMatch.value, " ")
            } else {
                rawBeforeAmount
            }
            val description = strategy.cleanDescription(descWithoutForex)
            if (description.length < 2 || description.count { it.isLetter() } < 2) continue

            val merchantNormalized = categorizationEngine.normalizeMerchant(description)
            val expenseType = categorizationEngine.detectExpenseType(
                merchantRaw = description,
                rawText = combinedLine,
                direction = direction,
                paymentMode = PaymentMode.CREDIT_CARD,
                isCreditCardTrack = true
            )

            val txMillis = FinanceFormatter.localDateToEpochMillis(txDate)
            occurrenceIndex++
            val dedupHash = CategorizationEngine.computeDedupHash(
                "ccpdf",
                issuer.name,
                cardLast4,
                txDate.toString(),
                direction.name,
                amountPaise.toString(),
                merchantNormalized,
                occurrenceIndex.toString()
            )

            results.add(
                ParsedStatementLineItem(
                    transactionDateMillis = txMillis,
                    merchantRaw = description,
                    merchantNormalized = merchantNormalized,
                    amountPaise = amountPaise,
                    direction = direction,
                    expenseType = expenseType,
                    dedupHash = dedupHash,
                    notes = forexNote
                )
            )
        }
        return results
    }

    private fun computeReconciliation(
        totalDuePaise: Long,
        openingBalancePaise: Long,
        paymentsCreditsPaise: Long,
        purchasesDebitsPaise: Long,
        feesChargesPaise: Long,
        lineItems: List<ParsedStatementLineItem>
    ): Pair<Long, ReconciliationStatus> {
        val hasCompleteSummaryEquation = purchasesDebitsPaise > 0L ||
            (openingBalancePaise > 0L && (paymentsCreditsPaise > 0L || feesChargesPaise > 0L))
        val itemDebits = lineItems
            .filter { it.direction == TransactionDirection.DEBIT && it.expenseType != ExpenseType.BILL_PAYMENT }
            .sumOf { it.amountPaise }
        val itemRefunds = lineItems
            .filter { it.direction == TransactionDirection.CREDIT && it.expenseType != ExpenseType.BILL_PAYMENT }
            .sumOf { it.amountPaise }
        val itemBillPayments = lineItems
            .filter { it.direction == TransactionDirection.CREDIT && it.expenseType == ExpenseType.BILL_PAYMENT }
            .sumOf { it.amountPaise }

        val candidateDeltas = mutableListOf<Long>()

        // Model 1: Authoritative Page-1 Summary Equation (Opening - Payments + Purchases + Fees = Total Due)
        if (hasCompleteSummaryEquation) {
            val expectedSummaryDue = (openingBalancePaise - paymentsCreditsPaise + purchasesDebitsPaise + feesChargesPaise)
                .coerceAtLeast(0L)
            val summaryDelta = totalDuePaise - expectedSummaryDue
            if (abs(summaryDelta) <= 200L) {
                return summaryDelta to ReconciliationStatus.MATCHED
            }
            candidateDeltas.add(summaryDelta)
        }

        // Model 2: Self-healing line-item cross-check (protects against future bank summary renames!)
        if (lineItems.isNotEmpty()) {
            val netNewSpend = (itemDebits - itemRefunds).coerceAtLeast(0L)
            candidateDeltas.add(totalDuePaise - netNewSpend)

            if (openingBalancePaise > 0L) {
                val effectivePayments = maxOf(paymentsCreditsPaise, itemBillPayments)
                val hybridExpected = (openingBalancePaise - effectivePayments + netNewSpend + feesChargesPaise)
                    .coerceAtLeast(0L)
                candidateDeltas.add(totalDuePaise - hybridExpected)
            }

            if (itemBillPayments > 0L) {
                val allNet = (itemDebits - itemRefunds - itemBillPayments).coerceAtLeast(0L)
                candidateDeltas.add(totalDuePaise - allNet)
            }
        }

        if (candidateDeltas.isEmpty()) {
            return 0L to ReconciliationStatus.UNVERIFIED
        }

        val bestDelta = candidateDeltas.minBy { abs(it) }
        return bestDelta to classifyDelta(bestDelta)
    }

    private fun classifyDelta(deltaPaise: Long): ReconciliationStatus = when {
        abs(deltaPaise) <= 200L -> ReconciliationStatus.MATCHED
        abs(deltaPaise) <= 5000L -> ReconciliationStatus.MINOR_DIFF
        else -> ReconciliationStatus.MISMATCH
    }

    private fun buildRedactedDiagnostics(
        strategyName: String,
        pageCount: Int,
        statementDate: LocalDate,
        dueDate: LocalDate?,
        totalDuePaise: Long,
        minimumDuePaise: Long,
        lineItemCount: Int,
        reconciliationStatus: ReconciliationStatus,
        reconciliationDeltaPaise: Long,
        summaryZoneSample: String,
        profile: UserPasswordProfile
    ): String {
        val redactedPreview = PiiRedactor.redact(
            summaryZoneSample.split("\n").map { it.trim() }.filter { it.isNotBlank() }.take(22).joinToString("\n"),
            profile
        ).take(900)

        return buildString {
            appendLine("Parser: $strategyName (v11) • Pages: $pageCount")
            appendLine("Stmt Date: $statementDate • Due Date: ${dueDate ?: "Not found"}")
            appendLine("Total Due: ${FinanceFormatter.formatInr(totalDuePaise)} • Min Due: ${FinanceFormatter.formatInr(minimumDuePaise)}")
            appendLine("Items: $lineItemCount • Reconciliation: ${reconciliationStatus.displayLabel} (Δ ${FinanceFormatter.formatInr(reconciliationDeltaPaise)})")
            if (redactedPreview.isNotBlank()) {
                appendLine("--- Page 1 Redacted Structure ---")
                append(redactedPreview)
            }
        }.trim()
    }

    fun parseDate(raw: String): LocalDate? {
        val cleaned = raw.trim()
            .replace(Regex("""(?i)\b(\d{1,2})(?:st|nd|rd|th)\b"""), "$1")
            .replace(Regex("""(?i)\bsept\b"""), "Sep")
            .replace("'", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        for (formatter in dateFormatters) {
            val parsed = runCatching { LocalDate.parse(cleaned, formatter) }.getOrNull()
            if (parsed != null && parsed.year in 2015..2040) {
                return parsed
            }
        }
        return null
    }
}
