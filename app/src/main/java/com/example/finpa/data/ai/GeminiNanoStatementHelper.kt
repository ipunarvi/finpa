package com.example.finpa.data.ai

import com.example.finpa.data.security.UserPasswordProfile
import com.example.finpa.data.sync.CloudSnapshotSanitizer
import com.example.finpa.domain.model.BankIssuer
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.ExperimentalGenAiApi
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateTypedContentRequest
import com.google.mlkit.genai.schema.annotations.Generable
import com.google.mlkit.genai.schema.annotations.Guide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.Closeable
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class OnDeviceAiStatus(val displayLabel: String) {
    AVAILABLE("Ready (On-Device Gemini Nano)"),
    DOWNLOADABLE("Available to Download (On-Device)"),
    DOWNLOADING("Downloading Gemini Nano..."),
    UNAVAILABLE("Not Supported on This Device")
}

@Generable
data class CreditCardEmailAiAnalysis(
    @Guide(
        description = "True ONLY if this email is a genuine credit card monthly bill statement. False for savings or current bank account statements, utility bills, invoices, loans, mutual funds, demat CAS, insurance, or promos."
    )
    val isGenuineCreditCardBill: Boolean = false,

    @Guide(
        description = "Document category of the attached PDF email",
        enumValues = [
            "CREDIT_CARD_BILL",
            "BANK_ACCOUNT_STATEMENT",
            "UTILITY_BILL",
            "INVOICE_OR_RECEIPT",
            "INVESTMENT_OR_INSURANCE",
            "PROMO_OR_OTHER"
        ]
    )
    val documentType: String = "PROMO_OR_OTHER",

    @Guide(
        description = "Detected Indian bank or card issuer",
        enumValues = ["HDFC", "FEDERAL_SCAPIA", "AXIS", "ICICI", "INDUSIND", "SBI", "KOTAK", "IDFC", "AMEX", "ONECARD", "RBL", "HSBC", "SCB", "YES_BANK", "AU_BANK", "BOB", "OTHER"]
    )
    val issuer: String = "OTHER",

    @Guide(
        description = "Ordered password formula parts described in the email hint. Return empty list if no password instructions exist.",
        enumValues = [
            "FIRST_4_NAME_UPPER",
            "FIRST_4_NAME_LOWER",
            "FIRST_3_NAME_UPPER",
            "FIRST_3_NAME_LOWER",
            "FIRST_5_NAME_UPPER",
            "FIRST_5_NAME_LOWER",
            "FULL_FIRST_NAME_UPPER",
            "FULL_FIRST_NAME_LOWER",
            "LAST_4_SURNAME_UPPER",
            "LAST_4_SURNAME_LOWER",
            "DOB_DDMM",
            "DOB_MMDD",
            "DOB_YYYY",
            "DOB_YY",
            "DOB_DDMMYYYY",
            "DOB_DDMMYY",
            "DOB_DDMMMYYYY_UPPER",
            "DOB_DDMMMYYYY_LOWER",
            "CARD_LAST_4",
            "MOBILE_LAST_4",
            "PAN_UPPER",
            "PAN_LOWER"
        ],
        minItems = 0,
        maxItems = 4
    )
    val passwordFormulaTokens: List<String> = emptyList(),

    @Guide(description = "Brief 1-sentence explanation with no personal details")
    val reason: String = ""
)

@Generable
data class MerchantCategoryAiSuggestion(
    @Guide(
        description = "Best matching spending category for this merchant name",
        enumValues = [
            "Food & Dining",
            "Groceries",
            "Shopping",
            "Travel & Transit",
            "Fuel",
            "Bills & Utilities",
            "Subscriptions",
            "Entertainment",
            "Health & Medical",
            "Rent & Housing",
            "EMI & Finance",
            "Transfers",
            "Other"
        ]
    )
    val categoryName: String = "Other",

    @Guide(
        description = "Confidence level of classification",
        enumValues = ["HIGH", "MEDIUM", "LOW"]
    )
    val confidence: String = "LOW"
)

@Generable
data class SmsContextAiAnalysis(
    @Guide(
        description = "Exact financial event type of this redacted Indian bank or credit card SMS",
        enumValues = [
            "CC_BILL_PAYMENT_RECEIVED",
            "CC_BILL_PAYMENT_DEBIT",
            "CC_PURCHASE_SPEND",
            "CC_REFUND_OR_CASHBACK",
            "LOAN_EMI_DEBIT",
            "BANK_UPI_DEBIT",
            "BANK_UPI_CREDIT_INCOME",
            "IGNORE_NON_TRANSACTION"
        ]
    )
    val messageType: String = "IGNORE_NON_TRANSACTION",

    @Guide(
        description = "Detected Indian bank or credit card issuer",
        enumValues = ["HDFC", "FEDERAL_SCAPIA", "AXIS", "ICICI", "INDUSIND", "SBI", "KOTAK", "IDFC", "AMEX", "ONECARD", "RBL", "HSBC", "SCB", "YES_BANK", "AU_BANK", "BOB", "OTHER"]
    )
    val issuer: String = "OTHER",

    @Guide(
        description = "1-based number from the Saved Cards list if this SMS clearly refers to one specific credit card, or 0 if ambiguous or not card-specific"
    )
    val matchedCardIndex: Int = 0,

    @Guide(
        description = "Short clean merchant or payee name (no numbers or PII), or empty string if this is a bill payment, loan EMI, or generic alert"
    )
    val merchantName: String = "",

    @Guide(
        description = "Best matching spending category for this transaction",
        enumValues = [
            "Food & Dining",
            "Groceries",
            "Shopping",
            "Travel & Transit",
            "Fuel",
            "Bills & Utilities",
            "Subscriptions",
            "Entertainment",
            "Health & Medical",
            "Rent & Housing",
            "EMI & Finance",
            "Transfers",
            "Income",
            "Other"
        ]
    )
    val categoryName: String = "Other",

    @Guide(
        description = "Confidence level of classification",
        enumValues = ["HIGH", "MEDIUM", "LOW"]
    )
    val confidence: String = "LOW"
)

@Serializable
private data class CachedSmsAnalysisDto(
    val messageType: String,
    val issuer: String,
    val matchedCardIndex: Int,
    val merchantName: String,
    val categoryName: String,
    val confidence: String
)

data class SanitizedCardOption(
    val cardId: Long,
    val issuer: BankIssuer,
    val safeLabel: String
)

/**
 * 100% On-Device Gemini Nano helper (via ML Kit GenAI Prompt API) used ONLY locally on-device for:
 * 1. Checking whether an ambiguous/unsolved PDF email is a genuine Credit Card bill vs another PDF.
 * 2. Translating free-text PDF password instructions into symbolic formula tokens.
 * 3. Categorizing unrecognized merchant names (strictly merchant label only — zero amounts or PII).
 * 4. Single-pass classification of ALL financial SMSs (type, Credit Card vs Loan EMI vs Bank/UPI,
 *    card match, merchant name & spending category) with persistent zero-PII template caching.
 *
 * All input text is PII-redacted via PiiRedactor beforehand, and password materialization
 * happens strictly in local Kotlin code using the Keystore-encrypted profile.
 */
class GeminiNanoStatementHelper(
    private val templateCacheFile: File? = null
) : Closeable {

    private var generativeModel: GenerativeModel? = null
    private val merchantCategoryCache = ConcurrentHashMap<String, String>()
    private val smsContextCache = ConcurrentHashMap<String, SmsContextAiAnalysis>()
    private val cacheLock = Any()
    @Volatile
    private var cacheLoaded = false

    private val cacheJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun ensureTemplateCacheLoaded() {
        if (cacheLoaded) return
        synchronized(cacheLock) {
            if (cacheLoaded) return
            templateCacheFile?.takeIf { it.exists() && it.length() > 0L }?.let { file ->
                runCatching {
                    val map = cacheJson.decodeFromString<Map<String, CachedSmsAnalysisDto>>(file.readText())
                    map.forEach { (key, dto) ->
                        smsContextCache[key] = SmsContextAiAnalysis(
                            messageType = dto.messageType,
                            issuer = dto.issuer,
                            matchedCardIndex = dto.matchedCardIndex,
                            merchantName = dto.merchantName,
                            categoryName = dto.categoryName,
                            confidence = dto.confidence
                        )
                    }
                }
            }
            cacheLoaded = true
        }
    }

    private fun persistTemplateCache() {
        val file = templateCacheFile ?: return
        synchronized(cacheLock) {
            runCatching {
                val capped = smsContextCache.entries.take(300).associate { (k, v) ->
                    k to CachedSmsAnalysisDto(
                        messageType = v.messageType,
                        issuer = v.issuer,
                        matchedCardIndex = v.matchedCardIndex,
                        merchantName = v.merchantName,
                        categoryName = v.categoryName,
                        confidence = v.confidence
                    )
                }
                file.parentFile?.mkdirs()
                file.writeText(cacheJson.encodeToString(capped))
            }
        }
    }

    private fun client(): GenerativeModel {
        return generativeModel ?: Generation.getClient().also { generativeModel = it }
    }

    suspend fun isAvailable(): Boolean = checkAvailability() == OnDeviceAiStatus.AVAILABLE

    suspend fun checkAvailability(): OnDeviceAiStatus = withContext(Dispatchers.IO) {
        runCatching {
            when (client().checkStatus()) {
                FeatureStatus.AVAILABLE -> OnDeviceAiStatus.AVAILABLE
                FeatureStatus.DOWNLOADABLE -> OnDeviceAiStatus.DOWNLOADABLE
                FeatureStatus.DOWNLOADING -> OnDeviceAiStatus.DOWNLOADING
                else -> OnDeviceAiStatus.UNAVAILABLE
            }
        }.getOrDefault(OnDeviceAiStatus.UNAVAILABLE)
    }

    fun downloadModel(): Flow<String> = flow {
        try {
            client().download().collect { status ->
                when (status) {
                    is DownloadStatus.DownloadStarted -> emit("Starting Gemini Nano download...")
                    is DownloadStatus.DownloadProgress -> emit("Downloading Gemini Nano (${status.totalBytesDownloaded / (1024 * 1024)} MB)...")
                    DownloadStatus.DownloadCompleted -> emit("Gemini Nano ready on-device!")
                    is DownloadStatus.DownloadFailed -> emit("Download failed: ${status.e.localizedMessage}")
                }
            }
        } catch (e: Exception) {
            emit("Download unavailable: ${e.localizedMessage}")
        }
    }

    @OptIn(ExperimentalGenAiApi::class)
    @Suppress("DEPRECATION")
    suspend fun analyzeRedactedEmail(
        senderHeader: String,
        emailSubject: String,
        emailHintBody: String,
        profile: UserPasswordProfile
    ): CreditCardEmailAiAnalysis? = withContext(Dispatchers.IO) {
        try {
            val model = client()
            if (model.checkStatus() != FeatureStatus.AVAILABLE) {
                return@withContext null
            }

            val safeDomain = PiiRedactor.extractSafeSenderDomain(senderHeader)
            val safeSubject = PiiRedactor.redact(emailSubject, profile).take(180)
            val safeBody = PiiRedactor.redact(emailHintBody, profile).take(650)

            val promptText = """
                Analyze this redacted email metadata to decide:
                1) Is the attached PDF a genuine Credit Card monthly bill statement? (False for savings/current bank account statements, utility/mobile/broadband bills, invoices, demat/MF CAS, loans, insurance, or promos.)
                2) Which bank issued it?
                3) If password instructions exist in the text, return the ordered password formula tokens.

                Sender domain: $safeDomain
                Subject: $safeSubject
                Body snippet: $safeBody
            """.trimIndent()

            val baseRequest = GenerateContentRequest.Builder(TextPart(promptText))
                .apply {
                    temperature = 0.0f
                    maxOutputTokens = 256
                }
                .build()

            if (model.isStructuredOutputFeatureAvailable()) {
                val typedRequest = generateTypedContentRequest(
                    generateContentRequest = baseRequest,
                    outputClass = CreditCardEmailAiAnalysis::class
                )
                val typedResponse = model.generateContent(typedRequest)
                return@withContext typedResponse.candidates.firstOrNull()?.response
            }

            val fallbackPrompt = """
                $promptText

                Reply in exactly 3 lines:
                CREDIT_CARD: YES or NO
                ISSUER: HDFC|FEDERAL_SCAPIA|AXIS|ICICI|INDUSIND|SBI|KOTAK|IDFC|AMEX|ONECARD|OTHER
                FORMULA: comma-separated tokens from [FIRST_4_NAME_UPPER,FIRST_4_NAME_LOWER,DOB_DDMM,DOB_YYYY,DOB_DDMMYYYY,DOB_DDMMYY,CARD_LAST_4,MOBILE_LAST_4] or NONE
            """.trimIndent()

            val fallbackResp = model.generateContent(fallbackPrompt)
            val text = fallbackResp.candidates.firstOrNull()?.text.orEmpty()
            parseFallbackResponse(text)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Classifies an unknown merchant name on-device using ONLY the sanitized merchant string
     * (all digits >= 4 and user PII stripped; NEVER receives amounts, dates, or card numbers).
     */
    @OptIn(ExperimentalGenAiApi::class)
    @Suppress("DEPRECATION")
    suspend fun categorizeMerchantName(
        merchantNormalized: String,
        profile: UserPasswordProfile
    ): String? = withContext(Dispatchers.IO) {
        val safeMerchant = sanitizeMerchantForAi(merchantNormalized, profile)
        if (safeMerchant.length < 3) return@withContext null

        val cacheKey = safeMerchant.lowercase(Locale.ROOT)
        merchantCategoryCache[cacheKey]?.let { cached ->
            return@withContext cached.takeIf { it != "Other" }
        }

        try {
            val model = client()
            if (model.checkStatus() != FeatureStatus.AVAILABLE) return@withContext null

            val promptText = """
                Classify this Indian merchant name into one spending category.
                Only answer with high/medium confidence; if unsure, return Other.
                Merchant: $safeMerchant
            """.trimIndent()

            val baseRequest = GenerateContentRequest.Builder(TextPart(promptText))
                .apply {
                    temperature = 0.0f
                    maxOutputTokens = 64
                }
                .build()

            val resolved: String? = if (model.isStructuredOutputFeatureAvailable()) {
                val typedRequest = generateTypedContentRequest(
                    generateContentRequest = baseRequest,
                    outputClass = MerchantCategoryAiSuggestion::class
                )
                val suggestion = model.generateContent(typedRequest).candidates.firstOrNull()?.response
                if (suggestion != null && suggestion.confidence != "LOW" && suggestion.categoryName != "Other") {
                    suggestion.categoryName
                } else null
            } else {
                val fallbackResp = model.generateContent(
                    "$promptText\nReply with ONLY one category name from: Food & Dining, Groceries, Shopping, Travel & Transit, Fuel, Bills & Utilities, Subscriptions, Entertainment, Health & Medical, Rent & Housing, EMI & Finance, Transfers, Other"
                )
                val raw = fallbackResp.candidates.firstOrNull()?.text.orEmpty().trim()
                ALLOWED_AI_CATEGORIES.firstOrNull { raw.contains(it, ignoreCase = true) }
                    ?.takeIf { it != "Other" }
            }

            merchantCategoryCache[cacheKey] = resolved ?: "Other"
            resolved
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Single-pass on-device Gemini Nano classification of a financial SMS:
     * determines event type (CC spend vs Loan EMI vs CC bill payment vs Bank/UPI vs Ignore),
     * issuer, matching credit card, merchant name, and spending category.
     *
     * Uses normalized redacted template hashing + persistent zero-PII cache so repeated bank/merchant
     * SMS templates resolve instantaneously in 0ms without re-running inference.
     */
    @OptIn(ExperimentalGenAiApi::class)
    @Suppress("DEPRECATION")
    suspend fun analyzeRedactedSmsContext(
        sender: String,
        smsBody: String,
        cardCatalog: List<SanitizedCardOption>,
        profile: UserPasswordProfile
    ): SmsContextAiAnalysis? = withContext(Dispatchers.IO) {
        ensureTemplateCacheLoaded()
        val promptText = buildRedactedSmsPrompt(sender, smsBody, cardCatalog, profile)
        val cacheKey = buildSmsTemplateCacheKey(sender, smsBody, cardCatalog, profile)
        smsContextCache[cacheKey]?.let { return@withContext it }

        try {
            val model = client()
            if (model.checkStatus() != FeatureStatus.AVAILABLE) return@withContext null

            val baseRequest = GenerateContentRequest.Builder(TextPart(promptText))
                .apply {
                    temperature = 0.0f
                    maxOutputTokens = 180
                }
                .build()

            val analysis: SmsContextAiAnalysis? = if (model.isStructuredOutputFeatureAvailable()) {
                val typedRequest = generateTypedContentRequest(
                    generateContentRequest = baseRequest,
                    outputClass = SmsContextAiAnalysis::class
                )
                model.generateContent(typedRequest).candidates.firstOrNull()?.response
            } else {
                val fallbackPrompt = """
                    $promptText

                    Reply in exactly 6 lines:
                    TYPE: CC_BILL_PAYMENT_RECEIVED|CC_BILL_PAYMENT_DEBIT|CC_PURCHASE_SPEND|CC_REFUND_OR_CASHBACK|LOAN_EMI_DEBIT|BANK_UPI_DEBIT|BANK_UPI_CREDIT_INCOME|IGNORE_NON_TRANSACTION
                    ISSUER: HDFC|FEDERAL_SCAPIA|AXIS|ICICI|INDUSIND|SBI|KOTAK|IDFC|AMEX|ONECARD|RBL|HSBC|SCB|YES_BANK|AU_BANK|BOB|OTHER
                    CARD_INDEX: integer 0..${cardCatalog.size}
                    MERCHANT: clean merchant name or NONE
                    CATEGORY: Food & Dining|Groceries|Shopping|Travel & Transit|Fuel|Bills & Utilities|Subscriptions|Entertainment|Health & Medical|Rent & Housing|EMI & Finance|Transfers|Income|Other
                    CONFIDENCE: HIGH|MEDIUM|LOW
                """.trimIndent()
                val text = model.generateContent(fallbackPrompt).candidates.firstOrNull()?.text.orEmpty()
                parseSmsFallbackResponse(text, cardCatalog.size)
            }

            if (analysis != null) {
                val clampedIndex = if (analysis.matchedCardIndex in 1..cardCatalog.size) analysis.matchedCardIndex else 0
                val cleanMerchant = sanitizeMerchantForAi(analysis.merchantName, profile)
                    .takeUnless { it.equals("none", ignoreCase = true) || it.equals("n/a", ignoreCase = true) }
                    .orEmpty()
                val cleanCategory = ALLOWED_SMS_AI_CATEGORIES.firstOrNull {
                    it.equals(analysis.categoryName.trim(), ignoreCase = true)
                } ?: "Other"
                val normalized = analysis.copy(
                    matchedCardIndex = clampedIndex,
                    merchantName = cleanMerchant,
                    categoryName = cleanCategory
                )
                smsContextCache[cacheKey] = normalized
                persistTemplateCache()
                normalized
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private fun parseFallbackResponse(text: String): CreditCardEmailAiAnalysis? {
        if (text.isBlank()) return null
        val isCc = Regex("""(?i)CREDIT_CARD:\s*(YES|TRUE)""").containsMatchIn(text)
        val issuer = Regex("""(?i)ISSUER:\s*([A-Z_]+)""").find(text)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)
            ?: "OTHER"
        val formulaRaw = Regex("""(?i)FORMULA:\s*([^\r\n]+)""").find(text)?.groupValues?.getOrNull(1).orEmpty()
        val tokens = if (formulaRaw.equals("NONE", ignoreCase = true) || formulaRaw.isBlank()) {
            emptyList()
        } else {
            formulaRaw.split(",", "+", " ")
                .map { it.trim().uppercase(Locale.ROOT) }
                .filter { it.isNotBlank() && it != "NONE" }
        }
        return CreditCardEmailAiAnalysis(
            isGenuineCreditCardBill = isCc,
            documentType = if (isCc) "CREDIT_CARD_BILL" else "PROMO_OR_OTHER",
            issuer = issuer,
            passwordFormulaTokens = tokens,
            reason = "On-device Gemini Nano classification"
        )
    }

    override fun close() {
        runCatching { generativeModel?.close() }
        generativeModel = null
    }

    companion object {
        private val monthNamesUpper = arrayOf(
            "JAN", "FEB", "MAR", "APR", "MAY", "JUN",
            "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"
        )

        val ALLOWED_AI_CATEGORIES = listOf(
            "Food & Dining", "Groceries", "Shopping", "Travel & Transit",
            "Fuel", "Bills & Utilities", "Subscriptions", "Entertainment",
            "Health & Medical", "Rent & Housing", "EMI & Finance", "Transfers", "Other"
        )

        val ALLOWED_SMS_AI_CATEGORIES = ALLOWED_AI_CATEGORIES + "Income"

        private val smsDateRegex = Regex(
            """(?i)\b(?:\d{1,2}[-/]\d{1,2}[-/]\d{2,4}|\d{1,2}[-\s](?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*[-\s]?\d{2,4}|\d{4}-\d{2}-\d{2})\b"""
        )
        private val smsTimeRegex = Regex("""(?i)\b\d{1,2}:\d{2}(?::\d{2})?(?:\s*(?:am|pm|ist))?\b""")

        /**
         * Normalizes an SMS into a strictly PII-free, amount-free, date/time-free canonical template
         * so recurring bank & merchant SMS formats hit the on-device cache in 0ms.
         */
        fun normalizeSmsToRedactedTemplate(
            smsBody: String,
            profile: UserPasswordProfile
        ): String {
            return PiiRedactor.redact(smsBody, profile)
                .replace(smsDateRegex, "[DATE]")
                .replace(smsTimeRegex, "[TIME]")
                .replace(Regex("""\b\d{4,}\b"""), "[NUM]")
                .replace(Regex("""[ \t]{2,}"""), " ")
                .trim()
                .take(320)
        }

        fun buildSmsTemplateCacheKey(
            sender: String,
            smsBody: String,
            cardCatalog: List<SanitizedCardOption>,
            profile: UserPasswordProfile
        ): String {
            val safeSender = sender.trim()
                .takeIf { it.any { ch -> ch.isLetter() } }
                ?.replace(Regex("""\d{4,}"""), "")
                ?.uppercase(Locale.ROOT)
                ?.take(16)
                ?: "BANK"
            val template = normalizeSmsToRedactedTemplate(smsBody, profile).lowercase(Locale.ROOT)
            val catalogSig = cardCatalog.joinToString("|") {
                "${it.issuer.name}:${CloudSnapshotSanitizer.sanitizeCardDisplayName(it.safeLabel, it.issuer.displayName).lowercase(Locale.ROOT)}"
            }
            return "v2:" + CloudSnapshotSanitizer.sha256Hex("$safeSender|$template|$catalogSig").take(32)
        }

        /**
         * Builds a strictly PII-redacted prompt for on-device Gemini Nano SMS context, card matching & categorization.
         * Never includes amounts, dates/times, user name, DOB, PAN, mobile digits, card last-4 digits, account digits, or UTRs.
         */
        fun buildRedactedSmsPrompt(
            sender: String,
            smsBody: String,
            cardCatalog: List<SanitizedCardOption>,
            profile: UserPasswordProfile
        ): String {
            val safeSender = sender.trim()
                .takeIf { it.any { ch -> ch.isLetter() } }
                ?.replace(Regex("""\d{4,}"""), "")
                ?.take(16)
                ?: "BANK"

            val safeBody = normalizeSmsToRedactedTemplate(smsBody, profile)

            val cardsSection = if (cardCatalog.isEmpty()) {
                "Saved Cards: None"
            } else {
                buildString {
                    appendLine("Saved Cards (pick 1-based index ONLY if SMS clearly matches that card, else 0):")
                    cardCatalog.forEachIndexed { idx, opt ->
                        val safeName = CloudSnapshotSanitizer.sanitizeCardDisplayName(opt.safeLabel, opt.issuer.displayName)
                        appendLine("${idx + 1}. ${opt.issuer.displayName} - $safeName")
                    }
                }.trimEnd()
            }

            return """
                Classify this redacted Indian banking SMS, match a saved credit card if clearly indicated, and pick the best spending category.
                Definitions:
                - CC_BILL_PAYMENT_RECEIVED: Card issuer confirms your credit card bill payment was received/credited/settled.
                - CC_BILL_PAYMENT_DEBIT: Bank account debited (UPI/CRED/CheQ/NEFT/AutoPay) to pay a credit card bill.
                - CC_PURCHASE_SPEND: Spend/purchase charged directly on a credit card (NEVER personal/home/car/auto/jumbo loan EMIs or bank account NACH/ECS debits).
                - CC_REFUND_OR_CASHBACK: Merchant refund, reversal, or cashback credited to a credit card.
                - LOAN_EMI_DEBIT: Personal Loan, Home Loan, Car/Auto Loan, Jumbo/Insta Loan, or NACH/ECS bank loan EMI deduction.
                - BANK_UPI_DEBIT: Regular bank account, UPI, NEFT, IMPS, debit card, or AutoPay spend/transfer (not a CC spend, CC bill, or loan EMI).
                - BANK_UPI_CREDIT_INCOME: Salary, refund, or transfer credited to a bank account.
                - IGNORE_NON_TRANSACTION: OTP, future debit/EMI reminder (e.g. "will be debited"), due notice, promo, declined/failed txn, or limit alert.

                Sender code: $safeSender
                Redacted SMS: $safeBody
                $cardsSection
            """.trimIndent()
        }

        fun parseSmsFallbackResponse(text: String, maxCardIndex: Int): SmsContextAiAnalysis? {
            if (text.isBlank()) return null
            val validTypes = setOf(
                "CC_BILL_PAYMENT_RECEIVED",
                "CC_BILL_PAYMENT_DEBIT",
                "CC_PURCHASE_SPEND",
                "CC_REFUND_OR_CASHBACK",
                "LOAN_EMI_DEBIT",
                "BANK_UPI_DEBIT",
                "BANK_UPI_CREDIT_INCOME",
                "IGNORE_NON_TRANSACTION"
            )
            val rawType = Regex("""(?i)TYPE:\s*([A-Z_]+)""").find(text)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)
                ?: return null
            val messageType = if (rawType in validTypes) rawType else return null
            val issuer = Regex("""(?i)ISSUER:\s*([A-Z_]+)""").find(text)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)
                ?: "OTHER"
            val rawIndex = Regex("""(?i)CARD_INDEX:\s*(\d+)""").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val cardIndex = if (rawIndex in 1..maxCardIndex) rawIndex else 0
            val rawMerchant = Regex("""(?i)MERCHANT:\s*([^\r\n]+)""").find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val merchant = if (rawMerchant.equals("NONE", ignoreCase = true)) "" else rawMerchant.take(48)
            val rawCategory = Regex("""(?i)CATEGORY:\s*([^\r\n]+)""").find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val category = ALLOWED_SMS_AI_CATEGORIES.firstOrNull { it.equals(rawCategory, ignoreCase = true) } ?: "Other"
            val rawConf = Regex("""(?i)CONFIDENCE:\s*(HIGH|MEDIUM|LOW)""").find(text)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)
                ?: "MEDIUM"

            return SmsContextAiAnalysis(
                messageType = messageType,
                issuer = issuer,
                matchedCardIndex = cardIndex,
                merchantName = merchant,
                categoryName = category,
                confidence = rawConf
            )
        }

        /**
         * Strips user PII and any 4+ digit numbers before passing a merchant label to on-device AI.
         */
        fun sanitizeMerchantForAi(merchant: String, profile: UserPasswordProfile): String {
            return PiiRedactor.redact(merchant, profile)
                .replace(Regex("""\b\d{4,}\b"""), "")
                .replace(Regex("""\[[A-Z0-9_]+]"""), "")
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
                .take(48)
        }

        /**
         * Pure-Kotlin local password builder from symbolic AI formula tokens.
         * Personal data never leaves local code.
         */
        fun materializePasswordsFromFormula(
            tokens: List<String>,
            profile: UserPasswordProfile,
            cardLast4Candidates: List<String>
        ): List<String> {
            if (tokens.isEmpty()) return emptyList()

            val words = profile.fullName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            val firstName = words.firstOrNull().orEmpty().filter { it.isLetter() }
            val lastName = words.lastOrNull()?.takeIf { words.size > 1 }.orEmpty().filter { it.isLetter() }
            val allLetters = profile.fullName.filter { it.isLetter() }

            val dobDigits = profile.dobDdMmYyyy.filter { it.isDigit() }
            val dd = if (dobDigits.length >= 2) dobDigits.substring(0, 2) else ""
            val mm = if (dobDigits.length >= 4) dobDigits.substring(2, 4) else ""
            val yyyy = if (dobDigits.length == 8) dobDigits.substring(4, 8) else ""
            val yy = if (dobDigits.length == 8) dobDigits.substring(6, 8) else ""
            val mIdx = (mm.toIntOrNull() ?: 0) - 1
            val mmmUpper = if (mIdx in 0..11) monthNamesUpper[mIdx] else ""

            val card4List = cardLast4Candidates
                .map { it.filter { ch -> ch.isDigit() }.takeLast(4) }
                .filter { it.length == 4 }
                .distinct()

            fun optionsForToken(token: String): List<String> = when (token.uppercase(Locale.ROOT)) {
                "FIRST_4_NAME_UPPER" -> listOf(allLetters.take(4).uppercase(Locale.ROOT)).filter { it.length == 4 }
                "FIRST_4_NAME_LOWER" -> listOf(allLetters.take(4).lowercase(Locale.ROOT)).filter { it.length == 4 }
                "FIRST_3_NAME_UPPER" -> listOf(firstName.take(3).uppercase(Locale.ROOT)).filter { it.length == 3 }
                "FIRST_3_NAME_LOWER" -> listOf(firstName.take(3).lowercase(Locale.ROOT)).filter { it.length == 3 }
                "FIRST_5_NAME_UPPER" -> listOf(firstName.take(5).uppercase(Locale.ROOT)).filter { it.length == 5 }
                "FIRST_5_NAME_LOWER" -> listOf(firstName.take(5).lowercase(Locale.ROOT)).filter { it.length == 5 }
                "FULL_FIRST_NAME_UPPER" -> listOf(firstName.uppercase(Locale.ROOT)).filter { it.isNotEmpty() }
                "FULL_FIRST_NAME_LOWER" -> listOf(firstName.lowercase(Locale.ROOT)).filter { it.isNotEmpty() }
                "LAST_4_SURNAME_UPPER" -> listOf(lastName.take(4).uppercase(Locale.ROOT)).filter { it.isNotEmpty() }
                "LAST_4_SURNAME_LOWER" -> listOf(lastName.take(4).lowercase(Locale.ROOT)).filter { it.isNotEmpty() }
                "DOB_DDMM" -> listOf("$dd$mm").filter { it.length == 4 }
                "DOB_MMDD" -> listOf("$mm$dd").filter { it.length == 4 }
                "DOB_YYYY" -> listOf(yyyy).filter { it.length == 4 }
                "DOB_YY" -> listOf(yy).filter { it.length == 2 }
                "DOB_DDMMYYYY" -> listOf("$dd$mm$yyyy").filter { it.length == 8 }
                "DOB_DDMMYY" -> listOf("$dd$mm$yy").filter { it.length == 6 }
                "DOB_DDMMMYYYY_UPPER" -> listOf("$dd$mmmUpper$yyyy").filter { it.length == 9 }
                "DOB_DDMMMYYYY_LOWER" -> listOf("$dd${mmmUpper.lowercase(Locale.ROOT)}$yyyy").filter { it.length == 9 }
                "CARD_LAST_4" -> card4List
                "MOBILE_LAST_4" -> listOf(profile.mobileLast4.filter { it.isDigit() }.takeLast(4)).filter { it.length == 4 }
                "PAN_UPPER" -> listOf(profile.panNumber.trim().uppercase(Locale.ROOT)).filter { it.length == 10 }
                "PAN_LOWER" -> listOf(profile.panNumber.trim().lowercase(Locale.ROOT)).filter { it.length == 10 }
                else -> emptyList()
            }

            var current = listOf("")
            for (token in tokens) {
                val opts = optionsForToken(token)
                if (opts.isEmpty()) return emptyList()
                current = current.flatMap { prefix -> opts.map { opt -> prefix + opt } }.take(24)
            }
            return current.filter { it.length >= 4 }.distinct()
        }

        fun mapIssuer(issuerStr: String): BankIssuer {
            return runCatching { BankIssuer.valueOf(issuerStr.uppercase(Locale.ROOT)) }
                .getOrDefault(BankIssuer.OTHER)
        }
    }
}
