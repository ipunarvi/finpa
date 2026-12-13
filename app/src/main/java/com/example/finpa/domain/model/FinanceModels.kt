package com.example.finpa.domain.model

import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

enum class TransactionTrack {
    CREDIT_CARD,
    BANK_UPI
}

enum class TransactionSource {
    CC_PDF,
    SMS,
    GMAIL_ALERT,
    MANUAL
}

enum class PaymentMode(val displayName: String) {
    CREDIT_CARD("Credit Card"),
    UPI("UPI"),
    NEFT("NEFT"),
    IMPS("IMPS"),
    RTGS("RTGS"),
    DEBIT_CARD("Debit Card"),
    ATM("ATM"),
    AUTOPAY("AutoPay / NACH"),
    NETBANKING("NetBanking"),
    OTHER("Bank / Other")
}

enum class ExpenseType(val displayName: String) {
    PURCHASE("Purchase"),
    EMI("EMI"),
    FEE_INTEREST("Fees & Interest"),
    REFUND("Refund / Cashback"),
    BILL_PAYMENT("CC Bill Payment"),
    TRANSFER("Transfer"),
    INCOME("Income / Credit"),
    OTHER("Other")
}

enum class TransactionDirection {
    DEBIT,
    CREDIT
}

enum class StatementStatus {
    PARSED,
    NEEDS_PASSWORD,
    PARSE_FAILED
}

enum class ReconciliationStatus(val displayLabel: String) {
    MATCHED("Verified"),
    MINOR_DIFF("Minor Diff"),
    MISMATCH("Needs Review"),
    UNVERIFIED("Summary Only")
}

enum class BankIssuer(val displayName: String, val accentColorHex: Long) {
    HDFC("HDFC Bank", 0xFF004C8F),
    FEDERAL_SCAPIA("Federal Bank (Scapia)", 0xFFE85D2A),
    AXIS("Axis Bank", 0xFF97144D),
    ICICI("ICICI Bank", 0xFFB02A30),
    INDUSIND("IndusInd Bank", 0xFF8C1D40),
    SBI("SBI Card", 0xFF1A56DB),
    KOTAK("Kotak Bank", 0xFFED1C24),
    IDFC("IDFC FIRST Bank", 0xFF9B1E26),
    AMEX("American Express", 0xFF006FCF),
    ONECARD("OneCard", 0xFF1F2937),
    RBL("RBL Bank", 0xFF213C7A),
    HSBC("HSBC", 0xFFDB0011),
    SCB("Standard Chartered", 0xFF0072AA),
    YES_BANK("YES Bank", 0xFF00529B),
    AU_BANK("AU Small Finance Bank", 0xFF6B2D8B),
    BOB("Bank of Baroda", 0xFFF26522),
    OTHER("Other Bank", 0xFF0B6E5C);

    companion object {
        fun detect(text: String): BankIssuer {
            val lower = text.lowercase(Locale.ROOT)
            return when {
                lower.contains("scapia") || lower.contains("federal bank") || lower.contains("federalbank") || lower.contains("fedbnk") -> FEDERAL_SCAPIA
                lower.contains("onecard") || lower.contains("getonecard") || lower.contains("fpl technologies") -> ONECARD
                lower.contains("hdfc") -> HDFC
                lower.contains("axis") -> AXIS
                lower.contains("icici") -> ICICI
                lower.contains("indusind") || lower.contains("indusbnk") || lower.contains("indusl") -> INDUSIND
                lower.contains("sbicard") || lower.contains("sbi card") || lower.contains("state bank of india") || lower.contains("simplyclick") || lower.contains("simplysave") || Regex("""\bsbi\b""").containsMatchIn(lower) -> SBI
                lower.contains("kotak") -> KOTAK
                lower.contains("idfc") -> IDFC
                lower.contains("amex") || lower.contains("american express") || lower.contains("aexp") -> AMEX
                lower.contains("rbl bank") || lower.contains("rblbank") || lower.contains("rbl card") -> RBL
                lower.contains("hsbc") -> HSBC
                lower.contains("standard chartered") || lower.contains("sc.com") || lower.contains("stanchart") -> SCB
                lower.contains("yes bank") || lower.contains("yesbank") -> YES_BANK
                lower.contains("au small finance") || lower.contains("aubank") || lower.contains("au bank") -> AU_BANK
                lower.contains("bobcard") || lower.contains("bob financial") || lower.contains("bobfinancial") || lower.contains("bank of baroda") -> BOB
                lower.contains("federal") -> FEDERAL_SCAPIA
                else -> OTHER
            }
        }
    }
}

object FinanceFormatter {
    private val indianZone: ZoneId = ZoneId.systemDefault()
    private val monthFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM", Locale.ROOT)
    private val monthDisplayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)
    private val dateDisplayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
    private val shortDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM", Locale.ENGLISH)

    /**
     * Formats paise (1/100 of INR) in Indian numbering style, e.g., ₹1,23,456.78
     */
    fun formatInr(paise: Long, showSign: Boolean = false, isCredit: Boolean = false): String {
        val negative = paise < 0
        val absPaise = abs(paise)
        val rupees = absPaise / 100
        val remPaise = absPaise % 100

        val rupeesStr = formatIndianNumber(rupees)
        val amountStr = if (remPaise == 0L) {
            "₹$rupeesStr"
        } else {
            "₹$rupeesStr.${remPaise.toString().padStart(2, '0')}"
        }
        return when {
            negative -> "-$amountStr"
            showSign && isCredit -> "+$amountStr"
            showSign -> "-$amountStr"
            else -> amountStr
        }
    }

    private fun formatIndianNumber(value: Long): String {
        val s = value.toString()
        if (s.length <= 3) return s
        val lastThree = s.takeLast(3)
        val rest = s.dropLast(3)
        val sb = StringBuilder()
        var i = rest.length
        while (i > 0) {
            val start = (i - 2).coerceAtLeast(0)
            if (sb.isNotEmpty()) sb.insert(0, ',')
            sb.insert(0, rest.substring(start, i))
            i = start
        }
        sb.append(',').append(lastThree)
        return sb.toString()
    }

    fun currentYearMonth(): String = YearMonth.now(indianZone).format(monthFormatter)

    fun firstDayOfCurrentMonthIso(): String = LocalDate.now(indianZone).withDayOfMonth(1).toString()

    fun toYearMonth(epochMillis: Long): String {
        val date = Instant.ofEpochMilli(epochMillis).atZone(indianZone).toLocalDate()
        return YearMonth.from(date).format(monthFormatter)
    }

    fun toYearMonth(date: LocalDate): String = YearMonth.from(date).format(monthFormatter)

    fun toLocalDate(epochMillis: Long): LocalDate {
        return Instant.ofEpochMilli(epochMillis).atZone(indianZone).toLocalDate()
    }

    fun shiftMonth(yearMonth: String, deltaMonths: Long): String {
        val ym = runCatching { YearMonth.parse(yearMonth, monthFormatter) }.getOrElse { YearMonth.now(indianZone) }
        return ym.plusMonths(deltaMonths).format(monthFormatter)
    }

    fun formatMonthDisplay(yearMonth: String): String {
        val ym = runCatching { YearMonth.parse(yearMonth, monthFormatter) }.getOrNull() ?: return yearMonth
        return ym.format(monthDisplayFormatter)
    }

    fun formatDate(epochMillis: Long): String {
        if (epochMillis <= 0L) return "--"
        return Instant.ofEpochMilli(epochMillis).atZone(indianZone).toLocalDate().format(dateDisplayFormatter)
    }

    fun formatShortDate(epochMillis: Long): String {
        if (epochMillis <= 0L) return "--"
        return Instant.ofEpochMilli(epochMillis).atZone(indianZone).toLocalDate().format(shortDateFormatter)
    }

    fun localDateToEpochMillis(date: LocalDate): Long {
        return date.atStartOfDay(indianZone).toInstant().toEpochMilli()
    }

    fun parseIsoDateToEpochMillis(isoDate: String): Long {
        val date = runCatching { LocalDate.parse(isoDate) }
            .getOrElse { LocalDate.now(indianZone).withDayOfMonth(1) }
        return localDateToEpochMillis(date)
    }

    fun formatIsoDateDisplay(isoDate: String): String {
        val date = runCatching { LocalDate.parse(isoDate) }
            .getOrElse { LocalDate.now(indianZone).withDayOfMonth(1) }
        return date.format(dateDisplayFormatter)
    }

    fun daysUntil(targetEpochMillis: Long, nowEpochMillis: Long = System.currentTimeMillis()): Long? {
        if (targetEpochMillis <= 0L) return null
        val targetDate = toLocalDate(targetEpochMillis)
        val today = toLocalDate(nowEpochMillis)
        return ChronoUnit.DAYS.between(today, targetDate)
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun parseAmountToPaise(raw: String): Long? {
        val cleaned = raw
            .replace("₹", "")
            .replace("`", "")
            .replace("INR", "", ignoreCase = true)
            .replace("Rs.", "", ignoreCase = true)
            .replace("Rs", "", ignoreCase = true)
            .replace(Regex("""^\s*C(?=\s*\d)"""), "")
            .replace(",", "")
            .replace(" ", "")
            .trim()
        val value = cleaned.toDoubleOrNull() ?: return null
        return kotlin.math.round(value * 100.0).toLong()
    }
}
