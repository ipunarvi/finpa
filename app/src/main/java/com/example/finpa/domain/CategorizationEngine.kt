package com.example.finpa.domain

import com.example.finpa.data.local.CategoryEntity
import com.example.finpa.data.local.MerchantRuleEntity
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.PaymentMode
import com.example.finpa.domain.model.TransactionDirection
import java.security.MessageDigest
import java.util.Locale

class CategorizationEngine {

    private val builtInRules: List<Pair<List<String>, String>> = listOf(
        listOf(
            "swiggy", "zomato", "starbucks", "mcdonald", "kfc", "domino", "pizza hut",
            "burger king", "subway", "chai point", "chaayos", "third wave", "blue tokai",
            "eatclub", "box8", "behrouz", "faasos", "haldiram", "barbeque nation",
            "restaurant", "cafe", "bakery", "bistro", "kitchen", "biryani", "diner",
            "foods", "eats", "coffee", "tea", "krispy kreme", "baskin robbins", "naturals ice"
        ) to "Food & Dining",

        listOf(
            "blinkit", "zepto", "instamart", "bigbasket", "bbnow", "dmart", "d-mart",
            "reliance fresh", "reliance smart", "smart bazaar", "more supermarket",
            "spencer", "nature's basket", "milkbasket", "country delight", "licious",
            "fresh2home", "jiomart", "star bazaar", "supermarket", "grocery", "groceries",
            "kirana", "mart", "fresh", "dairy"
        ) to "Groceries",

        listOf(
            "amazon", "flipkart", "myntra", "ajio", "nykaa", "meesho", "decathlon",
            "ikea", "croma", "reliance digital", "vijay sales", "tata cliq", "westside",
            "zudio", "zara", "h&m", "uniqlo", "marks & spencer", "shoppers stop",
            "lifestyle", "pantaloons", "lenskart", "titan", "tanishq", "firstcry",
            "pepperfry", "urban ladder", "apple store", "apple india", "samsung",
            "boat", "nike", "adidas", "puma", "skechers", "retail", "store", "mall"
        ) to "Shopping",

        listOf(
            "uber", "ola", "rapido", "blusmart", "namma yatri", "meru", "irctc",
            "indigo", "air india", "vistara", "akasa", "spicejet", "airasia",
            "makemytrip", "mmt", "goibibo", "cleartrip", "easemytrip", "yatra",
            "agoda", "booking.com", "airbnb", "oyo", "taj hotel", "marriott", "hilton",
            "redbus", "abhibus", "fastag", "nhai", "toll", "metro", "bmrc", "dmrc",
            "airport", "lounge", "scapia travel", "flight", "airlines", "railway", "hotel"
        ) to "Travel & Transit",

        listOf(
            "hpcl", "bpcl", "iocl", "indianoil", "indian oil", "bharat petroleum",
            "hindustan petroleum", "shell india", "shell ", "nayara", "essar",
            "petrol", "diesel", "fuel", "filling station", "service station", "auto fuel"
        ) to "Fuel",

        listOf(
            "jio", "airtel", "vodafone", "vi ", "bsnl", "act fibernet", "hathway",
            "excitel", "tata play", "tatasky", "dish tv", "bescom", "tata power",
            "adani electricity", "msedcl", "bwssb", "mahanagar gas", "igl", "gail gas",
            "torrent power", "cesc", "electricity", "power", "water bill", "gas bill",
            "broadband", "postpaid", "prepaid", "recharge", "bbps", "billdesk", "utility"
        ) to "Bills & Utilities",

        listOf(
            "netflix", "spotify", "amazon prime", "prime video", "hotstar", "jiohotstar",
            "youtube", "google one", "google storage", "apple.com/bill", "icloud",
            "openai", "chatgpt", "claude", "anthropic", "github", "microsoft 365",
            "adobe", "canva", "notion", "linkedin", "audible", "sonyliv", "zee5",
            "dropbox", "subscription"
        ) to "Subscriptions",

        listOf(
            "bookmyshow", "pvr", "inox", "cinepolis", "district", "paytm insider",
            "steam", "playstation", "xbox", "nintendo", "epic games", "bowling",
            "amusement", "wonderla", "imagica", "concert", "cinema", "theatre", "movies"
        ) to "Entertainment",

        listOf(
            "pharmeasy", "1mg", "tata 1mg", "apollo", "practo", "netmeds", "medplus",
            "truemeds", "cult.fit", "cultfit", "curefit", "gold's gym", "gym", "fitness",
            "hospital", "clinic", "diagnostics", "lal path", "thyrocare", "metropolis",
            "pharmacy", "medical", "chemist", "dental", "doctor", "health", "manipal",
            "fortis", "max health", "narayana"
        ) to "Health & Medical",

        listOf(
            "nobroker", "mygate", "adda", "apnacomplex", "society", "maintenance",
            "rent", "housing", "urban company", "urbanclap", "nestaway", "stanza",
            "livspace", "homecentre"
        ) to "Rent & Housing",

        listOf(
            "emi", "loan", "interest", "finance charge", "late fee", "annual fee",
            "joining fee", "igst", "cgst", "sgst", "gst on", "forex markup",
            "surcharge", "insurance", "lic", "hdfc ergo", "icici lombard", "acko",
            "digit", "policybazaar", "groww", "zerodha", "kuvera", "coin", "mutual fund",
            "sip", "nps", "ppf", "bajaj finserv", "tax"
        ) to "EMI & Finance",

        listOf(
            "cred", "cheq", "credit card bill", "cc bill", "card payment", "billpay",
            "neft", "imps", "rtgs", "self transfer", "fund transfer", "wallet"
        ) to "Transfers"
    )

    fun normalizeMerchant(raw: String): String {
        if (raw.isBlank()) return "Unknown Merchant"
        var s = raw.trim()
        // Strip common banking/UPI prefixes
        s = s.replace(Regex("^(UPI[-/\\s]+|IMPS[-/\\s]+|NEFT[-/\\s]+|RTGS[-/\\s]+|POS[-/\\s]+|ECOM[-/\\s]+|VPS[-/\\s]+|IPS[-/\\s]+|VPA[-/\\s]+)", RegexOption.IGNORE_CASE), "")
        // Strip UPI VPA handle if preceded by readable name, or keep handle name cleanly
        if (s.contains("@")) {
            val beforeAt = s.substringBefore("@").trim()
            if (beforeAt.length >= 3 && !beforeAt.all { it.isDigit() }) {
                s = beforeAt
            }
        }
        // Strip trailing long reference numbers / card / city codes
        s = s.replace(Regex("\\b\\d{8,}\\b"), "")
        s = s.replace(Regex("[*_]+"), " ")
        s = s.replace(Regex("\\s{2,}"), " ").trim(' ', '-', '/', '.', ',')
        if (s.isBlank()) return raw.trim().take(48)
        return s.take(64)
    }

    fun detectExpenseType(
        merchantRaw: String,
        rawText: String,
        direction: TransactionDirection,
        paymentMode: PaymentMode,
        isCreditCardTrack: Boolean
    ): ExpenseType {
        val combined = "$merchantRaw $rawText".lowercase(Locale.ROOT)
        if (direction == TransactionDirection.CREDIT) {
            return when {
                combined.contains("salary") -> ExpenseType.INCOME
                combined.contains("refund") || combined.contains("reversal") ||
                    combined.contains("reversed") || combined.contains("cashback") ||
                    combined.contains("credit voucher") -> ExpenseType.REFUND
                isCreditCardPaymentConfirmation(combined) -> ExpenseType.BILL_PAYMENT
                isCreditCardTrack && (
                    combined.contains("payment received") || combined.contains("received your payment") ||
                        combined.contains("received a payment") || combined.contains("received payment") ||
                        combined.contains("thank you") || combined.contains("bppy") ||
                        combined.contains("billpay") || combined.contains("billdesk") ||
                        combined.contains("bbps") || combined.contains("cc payment") ||
                        combined.contains("card payment") || combined.contains("online payment") ||
                        combined.contains("direct debit") || combined.contains("ecs payment") ||
                        combined.contains("tele transfer") || combined.contains("netbanking transfer") ||
                        combined.contains("upi payment") || combined.contains("neft") ||
                        combined.contains("imps") || combined.contains("cred") ||
                        combined.contains("cheq") || combined.contains("autopay") ||
                        combined.contains("auto pay")
                    ) -> ExpenseType.BILL_PAYMENT
                isCreditCardTrack -> ExpenseType.REFUND
                else -> ExpenseType.INCOME
            }
        }

        // Debit direction
        return when {
            isPersonalOrBankLoanEmi(combined) -> ExpenseType.EMI
            !isCreditCardTrack && isCreditCardBillPayment(combined) -> ExpenseType.BILL_PAYMENT
            Regex("""\bemi\b""").containsMatchIn(combined) || combined.contains("instaloan") ||
                combined.contains("smartemi") || combined.contains("easyemi") -> ExpenseType.EMI
            combined.contains("annual fee") || combined.contains("joining fee") ||
                combined.contains("renewal fee") || combined.contains("late payment fee") ||
                combined.contains("finance charge") || combined.contains("interest charge") ||
                combined.contains("forex markup") || combined.contains("markup fee") ||
                combined.contains("fuel surcharge") || combined.contains("gst on") ||
                combined.contains("igst") || combined.contains("cgst") ||
                combined.contains("sgst") || combined.contains("overlimit fee") -> ExpenseType.FEE_INTEREST
            paymentMode in setOf(PaymentMode.NEFT, PaymentMode.IMPS, PaymentMode.RTGS) -> ExpenseType.TRANSFER
            else -> ExpenseType.PURCHASE
        }
    }

    fun isPersonalOrBankLoanEmi(lowerText: String): Boolean {
        val loanSignals = listOf(
            "personal loan", "home loan", "housing loan", "car loan", "auto loan",
            "vehicle loan", "two wheeler loan", "education loan", "gold loan",
            "business loan", "consumer loan", "jumbo loan", "insta loan", "instaloan",
            "loan a/c", "loan acct", "loan account", "loan emi", "pl emi", "hl emi",
            "al emi", "emi towards loan", "emi for loan", "loan repayment"
        )
        return loanSignals.any { lowerText.contains(it) }
    }

    fun isCreditCardBillPayment(lowerText: String): Boolean {
        if (isPersonalOrBankLoanEmi(lowerText)) return false

        // Never misclassify an actual credit card purchase/spend SMS as a bill payment
        val isCardSpendAlert = listOf(
            "spent on", "spent rs", "spent inr", "spent ₹", "used at", "used on",
            "purchase of", "avl limit", "avbl limit", "available credit limit", "available limit"
        ).any { lowerText.contains(it) }
        if (isCardSpendAlert) return false

        val explicitBillPayKeywords = listOf(
            "credit card bill", "credit card payment", "cc bill", "cc payment",
            "cred.club", "cred club", "cred pay", "cred@", "cheq",
            "billdesk cc", "card bill", "card billpay", "cc billpay"
        )
        if (explicitBillPayKeywords.any { lowerText.contains(it) }) return true

        // Bank-account debit sent towards a credit card
        val hasBankOutflowSignal = listOf(
            "debited from", "from a/c", "from acct", "from account", "bank a/c",
            "via upi", "via neft", "via imps", "upi ref", "neft", "imps", "towards", "billpay"
        ).any { lowerText.contains(it) }
        if (!hasBankOutflowSignal) return false

        val cardTargetKeywords = listOf(
            "credit card", "hdfc bank card", "scapia card", "scapia federal",
            "sbi card", "onecard", "amex card"
        )
        return cardTargetKeywords.any { lowerText.contains(it) }
    }

    /**
     * Detects card-issuer confirmation SMSs acknowledging a bill payment received on a credit card
     * (e.g. Scapia/Federal "Yay! We've received your payment of ₹3,067.00 towards your Scapia Federal credit card",
     * HDFC "Thank you for your payment of Rs. ... towards your HDFC Bank Credit Card", ICICI/Axis/SBI/etc.).
     */
    fun isCreditCardPaymentConfirmation(lowerText: String): Boolean {
        if (lowerText.contains("debit card") || lowerText.contains("atm card")) return false
        if (lowerText.contains("refund") || lowerText.contains("reversal") ||
            lowerText.contains("reversed") || lowerText.contains("cashback")
        ) return false

        val isBankSideDebit = listOf(
            "debited from", "is debited", "has been debited", "was debited",
            "sent rs", "sent inr", "sent ₹", "transferred from",
            "deducted from", "auto-debited", "autodebited", "withdrawn"
        ).any { lowerText.contains(it) }
        if (isBankSideDebit) return false

        val hasCcSignal = listOf(
            "credit card", "scapia", "cc xx", "cc ending", "card ending",
            "sbi card", "onecard", "amex", "card account", "card no"
        ).any { lowerText.contains(it) }
        if (!hasCcSignal) return false

        val hasPaymentReceiptPhrase = listOf(
            "received your payment", "received a payment", "received payment",
            "payment received", "payment has been received", "payment was received",
            "thank you for your payment", "thank you for the payment",
            "thanks for your payment", "thank you for paying",
            "payment has been credited", "payment is credited", "payment credited",
            "payment has been processed", "payment has been posted"
        ).any { lowerText.contains(it) }
        if (hasPaymentReceiptPhrase) return true

        val hasPaymentWord = lowerText.contains("payment")
        val hasConfirmationVerb = listOf(
            "received", "credited", "processed", "posted", "settled", "acknowledged", "thank you"
        ).any { lowerText.contains(it) }
        return hasPaymentWord && hasConfirmationVerb
    }

    fun resolveCategoryId(
        merchantRaw: String,
        merchantNormalized: String,
        expenseType: ExpenseType,
        direction: TransactionDirection,
        categories: List<CategoryEntity>,
        userRules: List<MerchantRuleEntity>
    ): Long {
        val byName = categories.associateBy { it.name.lowercase(Locale.ROOT) }
        val fallbackId = byName["other"]?.id ?: categories.firstOrNull()?.id ?: 1L

        val searchHaystack = "${merchantNormalized.lowercase(Locale.ROOT)} ${merchantRaw.lowercase(Locale.ROOT)}"

        // 1. User-defined / learned merchant rules take top priority
        val matchedRule = userRules.firstOrNull { rule ->
            val pattern = rule.merchantPattern.trim().lowercase(Locale.ROOT)
            pattern.isNotEmpty() && searchHaystack.contains(pattern)
        }
        if (matchedRule != null && categories.any { it.id == matchedRule.categoryId }) {
            return matchedRule.categoryId
        }

        // 2. Expense-type specific shortcuts
        if (direction == TransactionDirection.CREDIT && expenseType == ExpenseType.INCOME) {
            return byName["income"]?.id ?: fallbackId
        }
        if (expenseType == ExpenseType.EMI || expenseType == ExpenseType.FEE_INTEREST) {
            return byName["emi & finance"]?.id ?: fallbackId
        }
        if (expenseType == ExpenseType.BILL_PAYMENT) {
            return byName["transfers"]?.id ?: fallbackId
        }

        // 3. Built-in merchant keyword dictionary
        for ((keywords, categoryName) in builtInRules) {
            if (keywords.any { searchHaystack.contains(it) }) {
                byName[categoryName.lowercase(Locale.ROOT)]?.let { return it.id }
            }
        }

        if (expenseType == ExpenseType.TRANSFER) {
            return byName["transfers"]?.id ?: fallbackId
        }

        return fallbackId
    }

    companion object {
        fun computeDedupHash(vararg parts: String): String {
            val joined = parts.joinToString("|") { it.trim().lowercase(Locale.ROOT) }
            val digest = MessageDigest.getInstance("SHA-256").digest(joined.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }.take(32)
        }
    }
}
