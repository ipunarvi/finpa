package com.example.finpa.data.pdf

import com.example.finpa.domain.model.BankIssuer
import java.util.Locale

interface IssuerStatementStrategy {
    val issuer: BankIssuer
    val strategyName: String get() = issuer.name
    val extraTotalDueLabels: List<String> get() = emptyList()
    val extraMinDueLabels: List<String> get() = emptyList()
    val extraDueDateLabels: List<String> get() = emptyList()
    val extraStatementDateLabels: List<String> get() = emptyList()
    val preferRawStreamOverSorted: Boolean get() = false

    fun cleanDescription(rawDesc: String): String = defaultCleanDescription(rawDesc)

    fun isCreditLineOverride(
        rawBeforeAmount: String,
        trailingAfterAmount: String,
        lowerLine: String,
        crDrSuffix: String
    ): Boolean? = null

    fun knownCardNameHints(): List<Pair<String, String>> = emptyList()

    companion object {
        fun forIssuer(issuer: BankIssuer): IssuerStatementStrategy = when (issuer) {
            BankIssuer.HDFC -> HdfcStatementStrategy
            BankIssuer.FEDERAL_SCAPIA -> ScapiaFederalStatementStrategy
            BankIssuer.ICICI -> IciciStatementStrategy
            BankIssuer.AXIS -> AxisStatementStrategy
            BankIssuer.INDUSIND -> IndusIndStatementStrategy
            BankIssuer.SBI -> SbiStatementStrategy
            BankIssuer.KOTAK -> KotakStatementStrategy
            BankIssuer.IDFC -> IdfcStatementStrategy
            BankIssuer.AMEX -> AmexStatementStrategy
            BankIssuer.ONECARD -> OneCardStatementStrategy
            BankIssuer.RBL,
            BankIssuer.HSBC,
            BankIssuer.SCB,
            BankIssuer.YES_BANK,
            BankIssuer.AU_BANK,
            BankIssuer.BOB,
            BankIssuer.OTHER -> GenericStatementStrategy(issuer)
        }

        fun defaultCleanDescription(rawDesc: String): String {
            var desc = rawDesc.trim()
            desc = desc.replace(Regex("""^[|\s]*\d{2}:\d{2}(?::\d{2})?\s*"""), "")
            desc = desc.replace(Regex("""(?i)\s*[+-]?\s*(?:inr|rs\.?|₹|`)\s*$"""), "")
            desc = desc.replace(Regex("""\s+[+-]\s*$"""), "")
            return desc.replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '|', '.', '+')
        }
    }
}

object HdfcStatementStrategy : IssuerStatementStrategy {
    override val issuer = BankIssuer.HDFC
    override val extraTotalDueLabels = listOf("total dues")
    override val extraMinDueLabels = listOf("minimum amount due", "min. amount due")

    override fun cleanDescription(rawDesc: String): String {
        var desc = rawDesc.trim()
        // HDFC new/classic formats start with "| 20:01 " or "14:23:05 " after date
        desc = desc.replace(Regex("""^[|\s]*\d{2}:\d{2}(?::\d{2})?\s*"""), "")
        // Strip trailing currency markers / credit sign (including HDFC's "C" rupee glyph and "+ C")
        desc = desc.replace(Regex("""(?i)\s*[+-]?\s*(?:inr|rs\.?|₹|`)\s*$"""), "")
        desc = desc.replace(Regex("""\s+[+-]?\s*C\s*$"""), "")
        desc = desc.replace(Regex("""\s+[+-]\s*$"""), "")
        // Strip reward points column right before amount/currency (e.g. "+ 70", "- 15", "84")
        desc = desc.replace(Regex("""\s+[+-]\s*\d{1,5}$"""), "")
        desc = desc.replace(Regex("""\s+\d{1,5}$"""), "")
        return desc.replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '|', '.', '+')
    }

    override fun knownCardNameHints(): List<Pair<String, String>> = listOf(
        "infinia" to "HDFC Infinia",
        "diners black metal" to "HDFC Diners Black Metal",
        "diners club black" to "HDFC Diners Black",
        "diners black" to "HDFC Diners Black",
        "diners club privilege" to "HDFC Diners Privilege",
        "diners club" to "HDFC Diners Club",
        "regalia gold" to "HDFC Regalia Gold",
        "regalia" to "HDFC Regalia",
        "millennia" to "HDFC Millennia",
        "swiggy ornge" to "Swiggy HDFC",
        "swiggy hdfc" to "Swiggy HDFC",
        "swiggy" to "Swiggy HDFC",
        "tata neu infinity" to "Tata Neu Infinity",
        "tata neu plus" to "Tata Neu Plus",
        "tata neu" to "HDFC Tata Neu",
        "marriott bonvoy" to "HDFC Marriott Bonvoy",
        "pixel play" to "HDFC Pixel Play",
        "moneyback+" to "HDFC MoneyBack+",
        "moneyback" to "HDFC MoneyBack",
        "freedom" to "HDFC Freedom",
        "bizblack" to "HDFC BizBlack",
        "bizpower" to "HDFC BizPower"
    )
}

object ScapiaFederalStatementStrategy : IssuerStatementStrategy {
    override val issuer = BankIssuer.FEDERAL_SCAPIA
    override val preferRawStreamOverSorted = true
    override val extraTotalDueLabels = listOf("total amount due", "total due", "amount due")
    override val extraMinDueLabels = listOf("minimum amount due", "min amount due", "minimum due")
    override val extraDueDateLabels = listOf("payment due date", "due date", "pay by")
    override val extraStatementDateLabels = listOf("statement date", "statement period", "billing period", "bill date")

    override fun cleanDescription(rawDesc: String): String {
        var desc = IssuerStatementStrategy.defaultCleanDescription(rawDesc)
        // Strip trailing Scapia Coins / reward digits column before amount
        desc = desc.replace(Regex("""\s+[+-]\s*\d{1,5}$"""), "")
        desc = desc.replace(Regex("""\s+\d{1,5}$"""), "")
        return desc.replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '|', '.', '+')
    }

    override fun knownCardNameHints(): List<Pair<String, String>> = listOf(
        "scapia" to "Scapia Federal",
        "celesta" to "Federal Celesta",
        "imperio" to "Federal Imperio",
        "signet" to "Federal Signet"
    )
}

object IciciStatementStrategy : IssuerStatementStrategy {
    override val issuer = BankIssuer.ICICI
    override val preferRawStreamOverSorted = true

    override fun cleanDescription(rawDesc: String): String {
        var desc = rawDesc.trim()
        // ICICI starts each transaction row with a 7-14 digit serial number
        desc = desc.replace(Regex("""^\d{7,14}\s+"""), "")
        desc = desc.replace(Regex("""(?i)\s*[+-]?\s*(?:inr|rs\.?|₹|`)\s*$"""), "")
        desc = desc.replace(Regex("""\s+[+-]\s*\d{1,5}$"""), "")
        desc = desc.replace(Regex("""\s+\d{1,5}$"""), "")
        return desc.replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '|', '.', '+')
    }

    override fun knownCardNameHints(): List<Pair<String, String>> = listOf(
        "amazon pay" to "Amazon Pay ICICI",
        "emeralde private" to "ICICI Emeralde Private",
        "emeralde" to "ICICI Emeralde",
        "sapphiro" to "ICICI Sapphiro",
        "rubyx" to "ICICI Rubyx",
        "coral" to "ICICI Coral",
        "makemytrip icici" to "ICICI MakeMyTrip",
        "platinum chip" to "ICICI Platinum"
    )
}

object AxisStatementStrategy : IssuerStatementStrategy {
    override val issuer = BankIssuer.AXIS
    override val extraTotalDueLabels = listOf("total payment due", "total amount due")
    override val extraMinDueLabels = listOf("minimum payment due", "minimum amount due")

    override fun cleanDescription(rawDesc: String): String {
        var desc = IssuerStatementStrategy.defaultCleanDescription(rawDesc)
        // Axis appends ALL CAPS merchant category column right before amount
        desc = desc.replace(
            Regex("""\s+(?:DINING|TRAVEL|FUEL|SHOPPING|GROCERIES|UTILITIES|ENTERTAINMENT|OTHERS|MEDICAL|EMI|DEPT\s+STORES|APPAREL|ELECTRONICS|TELECOM|EDUCATION|INSURANCE|AIRLINES|HOTELS)$"""),
            ""
        )
        return desc.replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '|', '.', '+')
    }

    override fun knownCardNameHints(): List<Pair<String, String>> = listOf(
        "flipkart axis" to "Flipkart Axis",
        "airtel axis" to "Airtel Axis",
        "axis atlas" to "Axis Atlas",
        "atlas" to "Axis Atlas",
        "magnus" to "Axis Magnus",
        "reserve credit card" to "Axis Reserve",
        "axis ace" to "Axis Ace",
        "ace credit card" to "Axis Ace",
        "my zone" to "Axis My Zone",
        "neo credit card" to "Axis Neo",
        "vistara" to "Axis Vistara",
        "select credit card" to "Axis Select",
        "horizon" to "Axis Horizon",
        "olympus" to "Axis Olympus",
        "indian oil axis" to "IndianOil Axis"
    )
}

object IndusIndStatementStrategy : IssuerStatementStrategy {
    override val issuer = BankIssuer.INDUSIND

    override fun cleanDescription(rawDesc: String): String {
        var desc = IssuerStatementStrategy.defaultCleanDescription(rawDesc)
        desc = desc.replace(Regex("""\s+[+-]\s*\d{1,5}$"""), "")
        desc = desc.replace(Regex("""\s+\d{1,5}$"""), "")
        return desc.replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '|', '.', '+')
    }

    override fun knownCardNameHints(): List<Pair<String, String>> = listOf(
        "eazydiner" to "IndusInd EazyDiner",
        "indusind legend" to "IndusInd Legend",
        "legend credit card" to "IndusInd Legend",
        "indusind pinnacle" to "IndusInd Pinnacle",
        "pinnacle credit card" to "IndusInd Pinnacle",
        "indusind tiger" to "IndusInd Tiger",
        "tiger credit card" to "IndusInd Tiger",
        "platinum aura" to "IndusInd Platinum Aura",
        "indusind nexxt" to "IndusInd Nexxt",
        "indusind avios" to "IndusInd Avios",
        "indusind rupay" to "IndusInd RuPay",
        "indusind celesta" to "IndusInd Celesta",
        "celesta" to "IndusInd Celesta"
    )
}

object SbiStatementStrategy : IssuerStatementStrategy {
    override val issuer = BankIssuer.SBI
    override val preferRawStreamOverSorted = true
    override val extraTotalDueLabels = listOf("total amount due (rs.)", "total amount due", "total outstanding")
    override val extraMinDueLabels = listOf("minimum amount due (rs.)", "minimum amount due")

    override fun isCreditLineOverride(
        rawBeforeAmount: String,
        trailingAfterAmount: String,
        lowerLine: String,
        crDrSuffix: String
    ): Boolean? {
        // SBI Card uses single-letter "C" for Credit and "D" for Debit immediately after amount
        if (trailingAfterAmount == "c" || trailingAfterAmount.startsWith("c ")) return true
        if (trailingAfterAmount == "d" || trailingAfterAmount.startsWith("d ")) return false
        return null
    }

    override fun knownCardNameHints(): List<Pair<String, String>> = listOf(
        "cashback sbi" to "SBI Cashback",
        "simplyclick" to "SBI SimplyCLICK",
        "simplysave" to "SBI SimplySAVE",
        "sbi card elite" to "SBI Elite",
        "sbi card prime" to "SBI Prime",
        "sbi card pulse" to "SBI Pulse",
        "bpcl sbi" to "BPCL SBI",
        "irctc sbi" to "IRCTC SBI",
        "aurum" to "SBI Aurum",
        "octa" to "SBI Octane",
        "tata neu sbi" to "Tata Neu SBI"
    )
}

object KotakStatementStrategy : IssuerStatementStrategy {
    override val issuer = BankIssuer.KOTAK

    override fun knownCardNameHints(): List<Pair<String, String>> = listOf(
        "myntra kotak" to "Myntra Kotak",
        "kotak zen" to "Kotak Zen",
        "kotak white" to "Kotak White",
        "kotak league" to "Kotak League",
        "kotak mojo" to "Kotak Mojo",
        "kotak urbane" to "Kotak Urbane",
        "kotak 811" to "Kotak 811",
        "pvr kotak" to "PVR Kotak",
        "indigo kotak" to "IndiGo Kotak"
    )
}

object IdfcStatementStrategy : IssuerStatementStrategy {
    override val issuer = BankIssuer.IDFC
    override val preferRawStreamOverSorted = true

    override fun cleanDescription(rawDesc: String): String {
        var desc = IssuerStatementStrategy.defaultCleanDescription(rawDesc)
        desc = desc.replace(Regex("""\s+[+-]\s*\d{1,5}$"""), "")
        return desc.replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '|', '.', '+')
    }

    override fun knownCardNameHints(): List<Pair<String, String>> = listOf(
        "first wealth" to "IDFC FIRST Wealth",
        "first select" to "IDFC FIRST Select",
        "first millennia" to "IDFC FIRST Millennia",
        "first classic" to "IDFC FIRST Classic",
        "first wow" to "IDFC FIRST WOW",
        "first power" to "IDFC FIRST Power",
        "first swyp" to "IDFC FIRST SWYP",
        "mayura" to "IDFC FIRST Mayura",
        "ashva" to "IDFC FIRST Ashva"
    )
}

object AmexStatementStrategy : IssuerStatementStrategy {
    override val issuer = BankIssuer.AMEX
    override val extraTotalDueLabels = listOf("closing balance", "new balance", "total amount due")
    override val extraMinDueLabels = listOf("minimum payment due", "minimum due")

    override fun isCreditLineOverride(
        rawBeforeAmount: String,
        trailingAfterAmount: String,
        lowerLine: String,
        crDrSuffix: String
    ): Boolean? {
        // Amex marks payments & refunds with a leading minus before amount or trailing CR
        if (crDrSuffix.equals("cr", ignoreCase = true) || trailingAfterAmount.startsWith("cr")) return true
        if (Regex("""-\s*(?:rs\.?|inr|₹)?\s*$""", RegexOption.IGNORE_CASE).containsMatchIn(rawBeforeAmount)) return true
        return null
    }

    override fun knownCardNameHints(): List<Pair<String, String>> = listOf(
        "platinum travel" to "Amex Platinum Travel",
        "membership rewards" to "Amex MRCC",
        "smartearn" to "Amex SmartEarn",
        "gold charge" to "Amex Gold",
        "platinum charge" to "Amex Platinum",
        "platinum reserve" to "Amex Platinum Reserve"
    )
}

object OneCardStatementStrategy : IssuerStatementStrategy {
    override val issuer = BankIssuer.ONECARD
    override val preferRawStreamOverSorted = true
    override val extraTotalDueLabels = listOf("total due", "total amount due")
    override val extraMinDueLabels = listOf("min due", "minimum due", "minimum amount due")
    override val extraDueDateLabels = listOf("pay by", "due date", "payment due date")

    override fun knownCardNameHints(): List<Pair<String, String>> = listOf(
        "onecard" to "OneCard Metal"
    )
}

class GenericStatementStrategy(override val issuer: BankIssuer) : IssuerStatementStrategy {
    override val strategyName: String = if (issuer == BankIssuer.OTHER) "GENERIC" else issuer.name

    override fun knownCardNameHints(): List<Pair<String, String>> = when (issuer) {
        BankIssuer.RBL -> listOf(
            "shoprite" to "RBL ShopRite",
            "world safari" to "RBL World Safari",
            "play credit card" to "RBL Play",
            "icon" to "RBL Icon"
        )
        BankIssuer.HSBC -> listOf(
            "live+" to "HSBC Live+",
            "cashback credit card" to "HSBC Cashback",
            "travelone" to "HSBC TravelOne",
            "premier" to "HSBC Premier",
            "visa platinum" to "HSBC Platinum"
        )
        BankIssuer.SCB -> listOf(
            "smart credit card" to "SC Smart",
            "ultimate" to "SC Ultimate",
            "easemytrip" to "SC EaseMyTrip",
            "rewards credit card" to "SC Rewards"
        )
        BankIssuer.YES_BANK -> listOf(
            "kiwi" to "YES Bank Kiwi",
            "marquee" to "YES Bank Marquee",
            "reserv" to "YES Bank Reserv",
            "finbooster" to "YES Bank FinBooster"
        )
        BankIssuer.AU_BANK -> listOf(
            "ixigo" to "AU ixigo",
            "zenith+" to "AU Zenith+",
            "zenith" to "AU Zenith",
            "vetta" to "AU Vetta",
            "lit credit card" to "AU LIT"
        )
        BankIssuer.BOB -> listOf(
            "eterna" to "BOB Eterna",
            "premier" to "BOB Premier",
            "snapdeal" to "BOB Snapdeal",
            "easy credit card" to "BOB Easy"
        )
        else -> emptyList()
    }
}
