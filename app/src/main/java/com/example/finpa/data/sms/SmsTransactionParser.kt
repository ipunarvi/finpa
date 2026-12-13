package com.example.finpa.data.sms

import com.example.finpa.data.ai.GeminiNanoStatementHelper
import com.example.finpa.data.ai.SmsContextAiAnalysis
import com.example.finpa.domain.CategorizationEngine
import com.example.finpa.domain.model.BankIssuer
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.FinanceFormatter
import com.example.finpa.domain.model.PaymentMode
import com.example.finpa.domain.model.TransactionDirection
import com.example.finpa.domain.model.TransactionTrack
import java.util.Locale

data class RawSms(
    val id: Long,
    val sender: String,
    val body: String,
    val timestampMillis: Long
)

data class ParsedSmsTransaction(
    val track: TransactionTrack,
    val issuer: BankIssuer,
    val bankName: String,
    val accountLast4: String,
    val paymentMode: PaymentMode,
    val expenseType: ExpenseType,
    val direction: TransactionDirection,
    val amountPaise: Long,
    val merchantRaw: String,
    val merchantNormalized: String,
    val transactionDateMillis: Long,
    val referenceNumber: String,
    val dedupHash: String,
    val rawSnippet: String,
    val aiCategoryName: String? = null
)

/**
 * Pure-Kotlin parser for Indian bank & payment SMS alerts.
 * Tuned for HDFC Bank, Federal Bank (including Scapia), Axis Bank, ICICI Bank,
 * and standard Indian UPI / NEFT / IMPS / RTGS / Debit / ATM / AutoPay formats.
 */
class SmsTransactionParser(
    private val categorizationEngine: CategorizationEngine = CategorizationEngine()
) {

    private val ignoreKeywords = listOf(
        "otp", "one time password", "one-time password", "verification code",
        "do not share", "cvv", "mpin", "tpin", "login password",
        "pre-approved", "preapproved", "apply now", "upgrade your card",
        "loan offer", "credit limit increase", "avail now", "win upto",
        "statement is generated", "statement has been generated",
        "bill is generated", "e-statement", "is due on", "payment due date",
        "minimum amount due", "total amount due", "overdue", "reminder:",
        "has been declined", "declined due to", "failed due to", "unsuccessful",
        "could not be processed", "request for", "mandate created", "mandate registered",
        "will be debited", "will be auto-debited", "will be autodebited",
        "scheduled to be debited", "to be debited", "maintain sufficient balance",
        "keep sufficient balance", "ensure sufficient balance", "emi due on", "emi is due"
    )

    // Matches Rs. 1,234.56 | INR 500 | ₹1,200.00 | Rs 99.50
    private val amountRegex = Regex(
        """(?i)(?:rs\.?|inr|₹)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
    )

    // Matches A/c XX1234, Acct *5678, Card ending 4321, Card x9012, A/c No. XXXXXX1234
    private val accountLast4Regex = Regex(
        """(?i)(?:a/c|acct|account|card)\s*(?:no\.?|ending|number|xx+|x|\*+)?\s*(?:ending\s*(?:with|in)?\s*)?(?:xx+|\*+|x)?(\d{4})\b"""
    )

    // Matches UPI Ref / Ref No / UTR / IMPS Ref / NEFT Ref
    private val refRegex = Regex(
        """(?i)(?:upi\s*ref(?:\s*no\.?)?|utr(?:\s*no\.?)?|ref(?:\s*no\.?|\s*id)?|rrn|txn\s*id|imps\s*ref)[:\s#-]*([A-Za-z0-9]{8,24})"""
    )

    // Specific merchant / payee extraction patterns in priority order
    private val merchantPatterns = listOf(
        // HDFC UPI: "To SWIGGY\nOn 12/12/26" or "Sent Rs.250 From HDFC Bank A/C *1234 To ZOMATO On 12/12/26"
        Regex("""(?i)\bto\s+([A-Za-z0-9@._&\-\s]{2,45}?)(?=\s+(?:on\s+\d|ref\b|upi\b|via\b|from\b|not\s+you|avl\b|bal\b|call\b)|[\r\n.,;]|$)"""),
        // ICICI / Axis / Federal: "Info: UPI/P2M/123456/SWIGGY" or "Info- NEFT*HDFC*JOHN DOE"
        Regex("""(?i)\binfo[:\-\s]+([^\r\n.;]{2,60})"""),
        // Credit/Debit card spend: "at AMAZON PAY INDIA on" or "at STARBUCKS COFFEE."
        Regex("""(?i)\bat\s+([A-Za-z0-9@._&\-\s]{2,48}?)(?=\s+(?:on\s+\d|for\s+|avl\b|avbl\b|limit\b|bal\b|not\s+you|if\s+not|via\b)|[\r\n.,;]|$)"""),
        // VPA explicit: "VPA swiggy@axisbank"
        Regex("""(?i)\bvpa\s+([A-Za-z0-9._-]+@[A-Za-z0-9._-]+)"""),
        // Transfer towards: "towards BESCOM"
        Regex("""(?i)\btowards\s+([A-Za-z0-9@._&\-\s]{2,45}?)(?=\s+(?:on\s+\d|ref\b|via\b|avl\b)|[\r\n.,;]|$)"""),
        // Credit from: "from JOHN DOE" or "by ACME CORP"
        Regex("""(?i)\b(?:received\s+from|credited\s+by|from)\s+([A-Za-z0-9@._&\-\s]{2,45}?)(?=\s+(?:on\s+\d|ref\b|upi\b|via\b|into\b|to\s+a/c|avl\b)|[\r\n.,;]|$)""")
    )

    private val bankSenderPattern = Regex("""^[A-Za-z]{2}-[A-Za-z0-9]{4,9}(?:-[A-Za-z])?$""")

    fun parse(sms: RawSms): ParsedSmsTransaction? {
        val body = sms.body.trim()
        if (body.length < 15) return null

        val lowerBody = body.lowercase(Locale.ROOT)
        val lowerSender = sms.sender.lowercase(Locale.ROOT)

        // Skip personal 10-digit phone numbers unless body strongly looks like a bank alert
        val isAlphanumericSender = bankSenderPattern.matches(sms.sender.trim()) ||
            sms.sender.any { it.isLetter() }
        if (!isAlphanumericSender) return null

        // Skip OTPs, promos, failed txns, bill reminders
        if (ignoreKeywords.any { lowerBody.contains(it) }) return null

        val amountMatch = amountRegex.find(body) ?: return null
        val amountPaise = FinanceFormatter.parseAmountToPaise(amountMatch.groupValues[1]) ?: return null
        if (amountPaise <= 0L) return null

        val isCreditCardSms = detectIsCreditCardSms(lowerBody, lowerSender)
        val isCcPaymentConfirmation = isCreditCardSms && categorizationEngine.isCreditCardPaymentConfirmation(lowerBody)

        val direction = if (isCcPaymentConfirmation) {
            TransactionDirection.CREDIT
        } else {
            detectDirection(lowerBody) ?: return null
        }
        val issuer = BankIssuer.detect("${sms.sender} $body")
        val bankName = if (issuer != BankIssuer.OTHER) issuer.displayName else inferSenderBankName(sms.sender)
        val accountLast4 = accountLast4Regex.find(body)?.groupValues?.getOrNull(1).orEmpty()
        val referenceNumber = refRegex.find(body)?.groupValues?.getOrNull(1).orEmpty()

        val paymentMode = detectPaymentMode(lowerBody, isCreditCardSms)
        val track = when {
            isCcPaymentConfirmation -> TransactionTrack.CREDIT_CARD
            isCreditCardSms && !categorizationEngine.isCreditCardBillPayment(lowerBody) -> TransactionTrack.CREDIT_CARD
            else -> TransactionTrack.BANK_UPI
        }

        val merchantRaw = if (isCcPaymentConfirmation) {
            "$bankName Bill Payment"
        } else {
            extractMerchant(body, paymentMode, direction)
        }
        val merchantNormalized = categorizationEngine.normalizeMerchant(merchantRaw)
        val expenseType = if (isCcPaymentConfirmation) {
            ExpenseType.BILL_PAYMENT
        } else {
            categorizationEngine.detectExpenseType(
                merchantRaw = merchantRaw,
                rawText = body,
                direction = direction,
                paymentMode = paymentMode,
                isCreditCardTrack = track == TransactionTrack.CREDIT_CARD
            )
        }

        val dayBucket = (sms.timestampMillis / (24L * 60 * 60 * 1000)).toString()
        val dedupHash = if (referenceNumber.isNotBlank()) {
            CategorizationEngine.computeDedupHash("ref", referenceNumber, direction.name, amountPaise.toString())
        } else {
            CategorizationEngine.computeDedupHash(
                "sms",
                track.name,
                issuer.name,
                accountLast4,
                direction.name,
                amountPaise.toString(),
                dayBucket,
                merchantNormalized
            )
        }

        return ParsedSmsTransaction(
            track = track,
            issuer = issuer,
            bankName = bankName,
            accountLast4 = accountLast4,
            paymentMode = paymentMode,
            expenseType = expenseType,
            direction = direction,
            amountPaise = amountPaise,
            merchantRaw = merchantRaw,
            merchantNormalized = merchantNormalized,
            transactionDateMillis = sms.timestampMillis,
            referenceNumber = referenceNumber,
            dedupHash = dedupHash,
            rawSnippet = body.take(240)
        )
    }

    private fun detectDirection(lowerBody: String): TransactionDirection? {
        // Explicit debit patterns first because Indian UPI SMS often says:
        // "Rs 500 debited from A/c XX1234 and credited to VPA swiggy@axisbank"
        val debitMarkers = listOf(
            "debited", "spent", "paid", "withdrawn", "deducted", "sent rs",
            "sent inr", "sent ₹", "purchase of", "charged", "used at",
            "transferred from", "txn of", "transaction of", "auto-debited", "autodebited"
        )
        val creditMarkers = listOf(
            "credited to your", "credited to a/c", "credited to acct",
            "a/c.*credited", "acct.*credited", "account.*credited",
            "received rs", "received inr", "received ₹", "deposited",
            "refund of", "refunded", "reversed", "cashback of", "credited with"
        )

        val debitIdx = debitMarkers.mapNotNull { m ->
            lowerBody.indexOf(m).takeIf { it >= 0 }
        }.minOrNull()

        val hasCreditAccountPhrase = listOf(
            "credited to your", "credited to a/c", "credited to acct",
            "credited to bank", "is credited", "has been credited",
            "was credited", "received", "deposited", "refunded", "cashback"
        ).any { lowerBody.contains(it) }

        val creditIdx = if (hasCreditAccountPhrase) {
            listOf("credited", "received", "deposited", "refunded", "reversed", "cashback")
                .mapNotNull { m -> lowerBody.indexOf(m).takeIf { it >= 0 } }
                .minOrNull()
        } else null

        return when {
            debitIdx != null && creditIdx != null -> {
                // If "debited" appears before "credited to <beneficiary>", it is a DEBIT
                if (debitIdx <= creditIdx) TransactionDirection.DEBIT else TransactionDirection.CREDIT
            }
            debitIdx != null -> TransactionDirection.DEBIT
            creditIdx != null -> TransactionDirection.CREDIT
            else -> null
        }
    }

    private fun detectIsCreditCardSms(lowerBody: String, lowerSender: String): Boolean {
        // Make sure it's not a Debit/ATM Card, Personal/Home/Car Loan EMI, or Bank Account debit
        if (lowerBody.contains("debit card") || lowerBody.contains("atm card")) return false
        if (isNonCreditCardLoanOrBankAccountSms(lowerBody)) return false
        if (lowerSender.contains("scapia")) return true

        val ccSignals = listOf(
            "credit card", "scapia", "cc xx", "cc ending", "card ending",
            "hdfc bank card", "axis bank card", "icici bank card", "available credit limit",
            "avl limit", "avbl limit", "credit limit"
        )
        return ccSignals.any { lowerBody.contains(it) }
    }

    /**
     * Identifies bank loan EMIs (Personal/Home/Car/Auto/Education/Gold/Jumbo/Insta Loan),
     * NACH/ECS/AutoPay bank debits, and savings/current bank account debits so they ALWAYS
     * stay in Bank & UPI rather than leaking into Credit Card "Live Unbilled" spend
     * (even if the SMS footer mentions "Credit Card" or "Avl limit").
     */
    fun isNonCreditCardLoanOrBankAccountSms(lowerBody: String): Boolean {
        val explicitLoanSignals = listOf(
            "personal loan", "home loan", "housing loan", "car loan", "auto loan",
            "vehicle loan", "two wheeler loan", "two-wheeler loan", "education loan",
            "gold loan", "business loan", "consumer loan", "consumer durable loan",
            "jumbo loan", "insta loan", "instaloan", "loan a/c", "loan acct",
            "loan account", "loan no", "loan number", "loan id", "loan ref",
            "loan emi", "pl emi", "hl emi", "al emi", "emi towards loan",
            "emi for loan", "emi for your loan", "emi repayment", "loan repayment",
            "emi deduction", "emi debited", "emi auto-debit", "emi autodebit",
            "nach", "ecs debit", "ecs/nach", "e-mandate", "emandate"
        )
        if (explicitLoanSignals.any { lowerBody.contains(it) }) return true

        val explicitBankAccountDebit = listOf(
            "savings a/c", "savings account", "current a/c", "current account",
            "debited from a/c", "debited from your a/c", "debited from acct",
            "debited from your acct", "debited from account", "debited from your account",
            "debited from bank a/c", "from hdfc bank a/c", "from icici bank a/c",
            "from axis bank a/c", "from federal bank a/c", "from sbi a/c",
            "from kotak bank a/c", "from idfc bank a/c"
        ).any { lowerBody.contains(it) }
        if (explicitBankAccountDebit) return true

        val hasGenericEmi = Regex("""\bemi\b""").containsMatchIn(lowerBody)
        val isExplicitCardSpend = listOf("spent on", "used at", "purchase on").any { lowerBody.contains(it) } &&
            lowerBody.contains("credit card")
        if (hasGenericEmi && !isExplicitCardSpend) return true

        return false
    }

    fun isIgnoredReminderOrPromo(lowerBody: String): Boolean =
        ignoreKeywords.any { lowerBody.contains(it) }

    private fun detectPaymentMode(lowerBody: String, isCreditCardSms: Boolean): PaymentMode {
        return when {
            isCreditCardSms -> PaymentMode.CREDIT_CARD
            lowerBody.contains("upi") || lowerBody.contains("vpa") || lowerBody.contains("@") -> PaymentMode.UPI
            lowerBody.contains("neft") -> PaymentMode.NEFT
            lowerBody.contains("imps") -> PaymentMode.IMPS
            lowerBody.contains("rtgs") -> PaymentMode.RTGS
            lowerBody.contains("atm") || lowerBody.contains("cash withdrawal") -> PaymentMode.ATM
            lowerBody.contains("debit card") || lowerBody.contains("pos ") -> PaymentMode.DEBIT_CARD
            lowerBody.contains("nach") || lowerBody.contains("autopay") || lowerBody.contains("auto-debit") ||
                lowerBody.contains("autodebit") || lowerBody.contains("ecs") ||
                lowerBody.contains("si ") || lowerBody.contains("standing instruction") ||
                lowerBody.contains("loan emi") || lowerBody.contains("personal loan") -> PaymentMode.AUTOPAY
            lowerBody.contains("netbanking") || lowerBody.contains("net banking") || lowerBody.contains("inb") -> PaymentMode.NETBANKING
            else -> PaymentMode.OTHER
        }
    }

    private fun extractMerchant(body: String, mode: PaymentMode, direction: TransactionDirection): String {
        for (regex in merchantPatterns) {
            val match = regex.find(body)
            val candidate = match?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (candidate.length >= 2 && !isNoiseMerchant(candidate)) {
                return cleanInfoMerchant(candidate)
            }
        }
        return when {
            mode == PaymentMode.ATM -> "ATM Cash Withdrawal"
            direction == TransactionDirection.CREDIT -> "${mode.displayName} Credit"
            else -> "${mode.displayName} Transaction"
        }
    }

    private fun cleanInfoMerchant(raw: String): String {
        // Handle formats like "UPI/P2M/432198765432/SWIGGY" or "UPI/DR/12345/ZOMATO/AXIS"
        if (raw.contains("/")) {
            val parts = raw.split("/")
                .map { it.trim() }
                .filter { part ->
                    part.length >= 2 &&
                        !part.all { it.isDigit() } &&
                        part.uppercase(Locale.ROOT) !in setOf("UPI", "P2M", "P2A", "P2P", "DR", "CR", "NEFT", "IMPS", "RTGS", "INB", "POS", "ECOM")
                }
            if (parts.isNotEmpty()) {
                return parts.first()
            }
        }
        return raw.trim()
    }

    private fun isNoiseMerchant(candidate: String): Boolean {
        val lower = candidate.lowercase(Locale.ROOT)
        return lower.startsWith("your ") ||
            lower.startsWith("a/c") ||
            lower.startsWith("acct") ||
            lower.startsWith("hdfc bank a/c") ||
            lower.startsWith("icici bank a/c") ||
            lower.startsWith("axis bank a/c") ||
            lower.startsWith("federal bank a/c") ||
            lower == "card" ||
            lower.all { it.isDigit() || it == 'x' || it == '*' }
    }

    fun isPotentialBankFinancialSms(sms: RawSms): Boolean {
        val body = sms.body.trim()
        if (body.length < 15) return false
        val lowerBody = body.lowercase(Locale.ROOT)
        val isAlphanumericSender = bankSenderPattern.matches(sms.sender.trim()) ||
            sms.sender.any { it.isLetter() }
        if (!isAlphanumericSender) return false
        if (ignoreKeywords.any { lowerBody.contains(it) }) return false
        val amountMatch = amountRegex.find(body) ?: return false
        val amountPaise = FinanceFormatter.parseAmountToPaise(amountMatch.groupValues[1]) ?: return false
        return amountPaise > 0L
    }

    /**
     * Decides whether an on-device Lite AI (Gemini Nano) pass is required for this SMS.
     * Clear, unambiguous UPI/card spends return false (0ms fast path).
     */
    fun needsAiContextOrCardMatching(
        sms: RawSms,
        parsed: ParsedSmsTransaction?,
        hasDeterministicCardMatch: Boolean,
        totalCardsCount: Int
    ): Boolean {
        // 1. Deterministic parser couldn't infer direction/intent on a financial bank SMS
        if (parsed == null) return true

        // 2. Generic fallback merchant indicates weak syntactic extraction
        if (parsed.merchantNormalized.endsWith(" Credit") ||
            parsed.merchantNormalized.endsWith(" Transaction")
        ) {
            return true
        }

        // 3. Card-related or bill-payment SMS missing a deterministic card match when cards exist
        val isCardRelevant = parsed.track == TransactionTrack.CREDIT_CARD ||
            parsed.expenseType == ExpenseType.BILL_PAYMENT
        if (isCardRelevant && !hasDeterministicCardMatch && totalCardsCount > 0) {
            return true
        }

        // 4. Credit SMS mentioning card/payment/settlement/bill terms (verify Bill Payment vs Refund vs Income)
        if (parsed.direction == TransactionDirection.CREDIT && parsed.expenseType != ExpenseType.BILL_PAYMENT) {
            val lower = sms.body.lowercase(Locale.ROOT)
            val ambiguousCreditTerms = listOf(
                "card", "payment", "bill", "settled", "settlement", "cred", "cheq", "adjusted", "towards"
            )
            if (ambiguousCreditTerms.any { lower.contains(it) }) {
                return true
            }
        }

        return false
    }

    /**
     * Merges an on-device Gemini Nano SMS classification with deterministic amount/date/ref extraction.
     * AI never modifies amounts, dates, or reference numbers.
     */
    fun applyAiContextAnalysis(
        sms: RawSms,
        baseParsed: ParsedSmsTransaction?,
        ai: SmsContextAiAnalysis,
        matchedCardBankName: String? = null,
        matchedCardIssuer: BankIssuer? = null
    ): ParsedSmsTransaction? {
        if (ai.confidence.equals("LOW", ignoreCase = true)) {
            return baseParsed
        }

        val msgType = ai.messageType.uppercase(Locale.ROOT)
        if (msgType == "IGNORE_NON_TRANSACTION") {
            return if (ai.confidence.equals("HIGH", ignoreCase = true) || baseParsed == null) null else baseParsed
        }

        val body = sms.body.trim()
        val lowerBody = body.lowercase(Locale.ROOT)
        val amountPaise = baseParsed?.amountPaise ?: run {
            val amountMatch = amountRegex.find(body) ?: return null
            FinanceFormatter.parseAmountToPaise(amountMatch.groupValues[1]) ?: return null
        }
        if (amountPaise <= 0L) return null

        val accountLast4 = baseParsed?.accountLast4
            ?: accountLast4Regex.find(body)?.groupValues?.getOrNull(1).orEmpty()
        val referenceNumber = baseParsed?.referenceNumber
            ?: refRegex.find(body)?.groupValues?.getOrNull(1).orEmpty()

        val aiIssuer = GeminiNanoStatementHelper.mapIssuer(ai.issuer)
        val issuer = when {
            matchedCardIssuer != null && matchedCardIssuer != BankIssuer.OTHER -> matchedCardIssuer
            aiIssuer != BankIssuer.OTHER -> aiIssuer
            baseParsed != null && baseParsed.issuer != BankIssuer.OTHER -> baseParsed.issuer
            else -> BankIssuer.detect("${sms.sender} $body")
        }
        val bankName = when {
            !matchedCardBankName.isNullOrBlank() -> matchedCardBankName
            issuer != BankIssuer.OTHER -> issuer.displayName
            baseParsed != null && baseParsed.bankName.isNotBlank() -> baseParsed.bankName
            else -> inferSenderBankName(sms.sender)
        }

        val bankMode = baseParsed?.paymentMode
            ?.takeIf { it != PaymentMode.CREDIT_CARD }
            ?: detectPaymentMode(lowerBody, isCreditCardSms = false)

        val track: TransactionTrack
        val direction: TransactionDirection
        val paymentMode: PaymentMode
        val expenseType: ExpenseType

        val effectiveMsgType = when {
            categorizationEngine.isCreditCardPaymentConfirmation(lowerBody) &&
                msgType in setOf("BANK_UPI_CREDIT_INCOME", "CC_REFUND_OR_CASHBACK") -> "CC_BILL_PAYMENT_RECEIVED"
            isNonCreditCardLoanOrBankAccountSms(lowerBody) && msgType == "CC_PURCHASE_SPEND" -> {
                if (lowerBody.contains("emi") || lowerBody.contains("loan")) "LOAN_EMI_DEBIT" else "BANK_UPI_DEBIT"
            }
            else -> msgType
        }

        when (effectiveMsgType) {
            "CC_BILL_PAYMENT_RECEIVED" -> {
                track = TransactionTrack.CREDIT_CARD
                direction = TransactionDirection.CREDIT
                paymentMode = PaymentMode.CREDIT_CARD
                expenseType = ExpenseType.BILL_PAYMENT
            }
            "CC_BILL_PAYMENT_DEBIT" -> {
                track = TransactionTrack.BANK_UPI
                direction = TransactionDirection.DEBIT
                paymentMode = bankMode
                expenseType = ExpenseType.BILL_PAYMENT
            }
            "LOAN_EMI_DEBIT" -> {
                track = TransactionTrack.BANK_UPI
                direction = TransactionDirection.DEBIT
                paymentMode = if (bankMode in setOf(PaymentMode.UPI, PaymentMode.NEFT, PaymentMode.IMPS, PaymentMode.RTGS)) {
                    bankMode
                } else {
                    PaymentMode.AUTOPAY
                }
                expenseType = ExpenseType.EMI
            }
            "CC_PURCHASE_SPEND" -> {
                track = TransactionTrack.CREDIT_CARD
                direction = TransactionDirection.DEBIT
                paymentMode = PaymentMode.CREDIT_CARD
                expenseType = when (baseParsed?.expenseType) {
                    ExpenseType.EMI, ExpenseType.FEE_INTEREST -> baseParsed.expenseType
                    else -> ExpenseType.PURCHASE
                }
            }
            "CC_REFUND_OR_CASHBACK" -> {
                track = TransactionTrack.CREDIT_CARD
                direction = TransactionDirection.CREDIT
                paymentMode = PaymentMode.CREDIT_CARD
                expenseType = ExpenseType.REFUND
            }
            "BANK_UPI_DEBIT" -> {
                track = TransactionTrack.BANK_UPI
                direction = TransactionDirection.DEBIT
                paymentMode = bankMode
                expenseType = when {
                    lowerBody.contains("emi") || lowerBody.contains("loan") -> ExpenseType.EMI
                    bankMode in setOf(PaymentMode.NEFT, PaymentMode.IMPS, PaymentMode.RTGS) -> ExpenseType.TRANSFER
                    else -> ExpenseType.PURCHASE
                }
            }
            "BANK_UPI_CREDIT_INCOME" -> {
                track = TransactionTrack.BANK_UPI
                direction = TransactionDirection.CREDIT
                paymentMode = bankMode
                expenseType = ExpenseType.INCOME
            }
            else -> return baseParsed
        }

        val isGenericBaseMerchant = baseParsed == null ||
            baseParsed.merchantNormalized.endsWith(" Credit") ||
            baseParsed.merchantNormalized.endsWith(" Transaction")

        val merchantRaw = when {
            effectiveMsgType == "CC_BILL_PAYMENT_RECEIVED" -> "$bankName Bill Payment"
            effectiveMsgType == "CC_BILL_PAYMENT_DEBIT" -> {
                if (!matchedCardBankName.isNullOrBlank()) "$matchedCardBankName Bill Payment"
                else if (ai.merchantName.length >= 2) ai.merchantName
                else if (!isGenericBaseMerchant) baseParsed!!.merchantRaw
                else "$bankName Bill Payment"
            }
            effectiveMsgType == "LOAN_EMI_DEBIT" -> {
                if (ai.merchantName.length >= 2) ai.merchantName
                else if (!isGenericBaseMerchant) baseParsed!!.merchantRaw
                else "$bankName Loan EMI"
            }
            ai.merchantName.length >= 2 -> ai.merchantName
            !isGenericBaseMerchant -> baseParsed!!.merchantRaw
            else -> extractMerchant(body, paymentMode, direction)
        }
        val merchantNormalized = categorizationEngine.normalizeMerchant(merchantRaw)

        val resolvedAiCategory = when {
            effectiveMsgType == "LOAN_EMI_DEBIT" -> "EMI & Finance"
            effectiveMsgType == "CC_BILL_PAYMENT_RECEIVED" || effectiveMsgType == "CC_BILL_PAYMENT_DEBIT" -> "Transfers"
            effectiveMsgType == "BANK_UPI_CREDIT_INCOME" -> "Income"
            ai.categoryName.isNotBlank() && !ai.categoryName.equals("Other", ignoreCase = true) -> ai.categoryName
            else -> null
        }

        val dayBucket = (sms.timestampMillis / (24L * 60 * 60 * 1000)).toString()
        val dedupHash = if (referenceNumber.isNotBlank()) {
            CategorizationEngine.computeDedupHash("ref", referenceNumber, direction.name, amountPaise.toString())
        } else {
            CategorizationEngine.computeDedupHash(
                "sms",
                track.name,
                issuer.name,
                accountLast4,
                direction.name,
                amountPaise.toString(),
                dayBucket,
                merchantNormalized
            )
        }

        return ParsedSmsTransaction(
            track = track,
            issuer = issuer,
            bankName = bankName,
            accountLast4 = accountLast4,
            paymentMode = paymentMode,
            expenseType = expenseType,
            direction = direction,
            amountPaise = amountPaise,
            merchantRaw = merchantRaw,
            merchantNormalized = merchantNormalized,
            transactionDateMillis = sms.timestampMillis,
            referenceNumber = referenceNumber,
            dedupHash = dedupHash,
            rawSnippet = body.take(240),
            aiCategoryName = resolvedAiCategory
        )
    }

    private fun inferSenderBankName(sender: String): String {
        val cleaned = sender.substringAfter("-", sender).substringBefore("-")
        return cleaned.ifBlank { "Bank" }
    }
}
