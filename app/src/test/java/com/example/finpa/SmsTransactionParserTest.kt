package com.example.finpa

import com.example.finpa.data.ai.SmsContextAiAnalysis
import com.example.finpa.data.sms.RawSms
import com.example.finpa.data.sms.SmsTransactionParser
import com.example.finpa.domain.model.BankIssuer
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.PaymentMode
import com.example.finpa.domain.model.TransactionDirection
import com.example.finpa.domain.model.TransactionTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SmsTransactionParserTest {

    private val parser = SmsTransactionParser()

    @Test
    fun parsesHdfcUpiDebitSms() {
        val sms = RawSms(
            id = 1L,
            sender = "VM-HDFCBK",
            body = "Sent Rs.450.50 From HDFC Bank A/C *1234 To SWIGGY On 12/12/26 Ref 634512345678. Not You? Call 18002586161",
            timestampMillis = 1765500000000L
        )
        val parsed = parser.parse(sms)
        assertNotNull(parsed)
        assertEquals(TransactionTrack.BANK_UPI, parsed!!.track)
        assertEquals(BankIssuer.HDFC, parsed.issuer)
        assertEquals("1234", parsed.accountLast4)
        assertEquals(45050L, parsed.amountPaise)
        assertEquals(TransactionDirection.DEBIT, parsed.direction)
        assertEquals("634512345678", parsed.referenceNumber)
        assertEquals("SWIGGY", parsed.merchantNormalized)
    }

    @Test
    fun parsesIciciImpsDebitSms() {
        val sms = RawSms(
            id = 2L,
            sender = "AX-ICICIB",
            body = "ICICI Bank Acct XX9012 debited for Rs 15,000.00 on 10-Dec-26; IMPS Ref 432198765432. Info: IMPS/LANDLORD RENT",
            timestampMillis = 1765400000000L
        )
        val parsed = parser.parse(sms)
        assertNotNull(parsed)
        assertEquals(TransactionTrack.BANK_UPI, parsed!!.track)
        assertEquals(BankIssuer.ICICI, parsed.issuer)
        assertEquals(PaymentMode.IMPS, parsed.paymentMode)
        assertEquals(ExpenseType.TRANSFER, parsed.expenseType)
        assertEquals(1500000L, parsed.amountPaise)
        assertEquals("9012", parsed.accountLast4)
        assertEquals("432198765432", parsed.referenceNumber)
    }

    @Test
    fun parsesFederalScapiaCreditCardSpendSms() {
        val sms = RawSms(
            id = 3L,
            sender = "AD-FEDBNK",
            body = "INR 3,450.00 spent on your Federal Bank Scapia Credit Card ending 4321 at INDIGO AIRLINES on 11-12-26. Avl limit Rs 1,80,000.",
            timestampMillis = 1765450000000L
        )
        val parsed = parser.parse(sms)
        assertNotNull(parsed)
        assertEquals(TransactionTrack.CREDIT_CARD, parsed!!.track)
        assertEquals(BankIssuer.FEDERAL_SCAPIA, parsed.issuer)
        assertEquals(PaymentMode.CREDIT_CARD, parsed.paymentMode)
        assertEquals("4321", parsed.accountLast4)
        assertEquals(345000L, parsed.amountPaise)
        assertEquals("INDIGO AIRLINES", parsed.merchantNormalized)
    }

    @Test
    fun parsesAxisCreditCardSpendSms() {
        val sms = RawSms(
            id = 4L,
            sender = "JK-AXISBK",
            body = "Spent INR 1,299.00 on Axis Bank Credit Card no. XX5678 at AMAZON PAY INDIA on 11-12-26.",
            timestampMillis = 1765455000000L
        )
        val parsed = parser.parse(sms)
        assertNotNull(parsed)
        assertEquals(TransactionTrack.CREDIT_CARD, parsed!!.track)
        assertEquals(BankIssuer.AXIS, parsed.issuer)
        assertEquals("5678", parsed.accountLast4)
        assertEquals(129900L, parsed.amountPaise)
        assertEquals("AMAZON PAY INDIA", parsed.merchantNormalized)
    }

    @Test
    fun parsesBankCreditSalaryNeftSms() {
        val sms = RawSms(
            id = 5L,
            sender = "VM-HDFCBK",
            body = "Your HDFC Bank A/c XX1234 is credited with Rs. 1,25,000.00 by ACME CORP SALARY via NEFT Ref NEFT9876543210.",
            timestampMillis = 1765300000000L
        )
        val parsed = parser.parse(sms)
        assertNotNull(parsed)
        assertEquals(TransactionTrack.BANK_UPI, parsed!!.track)
        assertEquals(TransactionDirection.CREDIT, parsed.direction)
        assertEquals(PaymentMode.NEFT, parsed.paymentMode)
        assertEquals(ExpenseType.INCOME, parsed.expenseType)
        assertEquals(12500000L, parsed.amountPaise)
    }

    @Test
    fun tagsCredCreditCardBillPaymentCorrectly() {
        val sms = RawSms(
            id = 6L,
            sender = "VM-HDFCBK",
            body = "Rs. 22,500.00 debited from A/c XX1234 via UPI to cred.club@axisb UPI Ref 554433221100",
            timestampMillis = 1765480000000L
        )
        val parsed = parser.parse(sms)
        assertNotNull(parsed)
        assertEquals(TransactionTrack.BANK_UPI, parsed!!.track)
        assertEquals(PaymentMode.UPI, parsed.paymentMode)
        assertEquals(ExpenseType.BILL_PAYMENT, parsed.expenseType)
        assertEquals(TransactionDirection.DEBIT, parsed.direction)
    }

    @Test
    fun ignoresOtpAndPromotionalMessages() {
        val otp = RawSms(
            id = 7L,
            sender = "VM-HDFCBK",
            body = "Your OTP is 458921 for transaction of Rs. 2,500.00 at Flipkart. Do not share with anyone.",
            timestampMillis = 1765490000000L
        )
        val promo = RawSms(
            id = 8L,
            sender = "AD-AXISBK",
            body = "Congratulations! You have a pre-approved loan offer of Rs. 5,00,000. Apply now!",
            timestampMillis = 1765491000000L
        )
        val personal = RawSms(
            id = 9L,
            sender = "+919876543210",
            body = "Hey I sent Rs. 500 to you via UPI",
            timestampMillis = 1765492000000L
        )
        assertNull(parser.parse(otp))
        assertNull(parser.parse(promo))
        assertNull(parser.parse(personal))
    }

    @Test
    fun parsesScapiaFederalCreditCardPaymentConfirmationSmsAsBillPayment() {
        val sms = RawSms(
            id = 10L,
            sender = "AD-FEDBNK",
            body = "Yay! We've received your payment of ₹3,067.00 towards your Scapia Federal credit card. -Federal Bank",
            timestampMillis = 1797170000000L
        )
        val parsed = parser.parse(sms)
        assertNotNull(parsed)
        assertEquals(TransactionTrack.CREDIT_CARD, parsed!!.track)
        assertEquals(BankIssuer.FEDERAL_SCAPIA, parsed.issuer)
        assertEquals(PaymentMode.CREDIT_CARD, parsed.paymentMode)
        assertEquals(ExpenseType.BILL_PAYMENT, parsed.expenseType)
        assertEquals(TransactionDirection.CREDIT, parsed.direction)
        assertEquals(306700L, parsed.amountPaise)
        assertEquals("Federal Bank (Scapia) Bill Payment", parsed.merchantNormalized)
    }

    @Test
    fun parsesHdfcAndIciciCreditCardPaymentConfirmationSmsAsBillPayment() {
        val hdfc = RawSms(
            id = 11L,
            sender = "VM-HDFCBK",
            body = "Thank you for your payment of Rs. 22,989.00 towards your HDFC Bank Credit Card ending 4410.",
            timestampMillis = 1797170500000L
        )
        val parsedHdfc = parser.parse(hdfc)
        assertNotNull(parsedHdfc)
        assertEquals(TransactionTrack.CREDIT_CARD, parsedHdfc!!.track)
        assertEquals(BankIssuer.HDFC, parsedHdfc.issuer)
        assertEquals("4410", parsedHdfc.accountLast4)
        assertEquals(ExpenseType.BILL_PAYMENT, parsedHdfc.expenseType)
        assertEquals(TransactionDirection.CREDIT, parsedHdfc.direction)
        assertEquals(2298900L, parsedHdfc.amountPaise)

        val icici = RawSms(
            id = 12L,
            sender = "AX-ICICIB",
            body = "Dear Customer, we have received payment of INR 6,490.00 towards your ICICI Bank Credit Card XX2211.",
            timestampMillis = 1797170600000L
        )
        val parsedIcici = parser.parse(icici)
        assertNotNull(parsedIcici)
        assertEquals(TransactionTrack.CREDIT_CARD, parsedIcici!!.track)
        assertEquals(BankIssuer.ICICI, parsedIcici.issuer)
        assertEquals("2211", parsedIcici.accountLast4)
        assertEquals(ExpenseType.BILL_PAYMENT, parsedIcici.expenseType)
        assertEquals(TransactionDirection.CREDIT, parsedIcici.direction)
        assertEquals(649000L, parsedIcici.amountPaise)
    }

    @Test
    fun keepsCreditCardMerchantRefundDistinctFromBillPayment() {
        val refundSms = RawSms(
            id = 13L,
            sender = "VM-HDFCBK",
            body = "Refund of Rs. 899.00 from SWIGGY has been credited to your HDFC Bank Credit Card ending 2288.",
            timestampMillis = 1797170700000L
        )
        val parsed = parser.parse(refundSms)
        assertNotNull(parsed)
        assertEquals(TransactionTrack.CREDIT_CARD, parsed!!.track)
        assertEquals(ExpenseType.REFUND, parsed.expenseType)
        assertEquals(TransactionDirection.CREDIT, parsed.direction)
    }

    @Test
    fun doesNotMisclassifyDirectHdfcCreditCardSpendAsBillPayment() {
        val spendSms = RawSms(
            id = 14L,
            sender = "VM-HDFCBK",
            body = "Spent Rs. 500.00 on your HDFC Credit Card ending 4410 at SWIGGY on 12-12-26.",
            timestampMillis = 1797170800000L
        )
        val parsed = parser.parse(spendSms)
        assertNotNull(parsed)
        assertEquals(TransactionTrack.CREDIT_CARD, parsed!!.track)
        assertEquals(ExpenseType.PURCHASE, parsed.expenseType)
        assertEquals(TransactionDirection.DEBIT, parsed.direction)
    }

    @Test
    fun routesPersonalLoanEmiToBankUpiEvenWhenFooterMentionsCreditCard() {
        val loanSms = RawSms(
            id = 15L,
            sender = "VM-HDFCBK",
            body = "Rs. 46,251.00 debited from your HDFC Bank A/c XX1234 towards Personal Loan EMI. Manage Loans & Credit Cards on NetBanking.",
            timestampMillis = 1797171000000L
        )
        val parsed = parser.parse(loanSms)
        assertNotNull(parsed)
        assertEquals(TransactionTrack.BANK_UPI, parsed!!.track)
        assertEquals(ExpenseType.EMI, parsed.expenseType)
        assertEquals(PaymentMode.AUTOPAY, parsed.paymentMode)
        assertEquals(4625100L, parsed.amountPaise)

        // Even if Lite AI mislabels a personal loan EMI as CC_PURCHASE_SPEND, guardrail keeps it in BANK_UPI
        val aiGuarded = parser.applyAiContextAnalysis(
            sms = loanSms,
            baseParsed = parsed,
            ai = SmsContextAiAnalysis(
                messageType = "CC_PURCHASE_SPEND",
                issuer = "HDFC",
                confidence = "HIGH"
            )
        )
        assertNotNull(aiGuarded)
        assertEquals(TransactionTrack.BANK_UPI, aiGuarded!!.track)
        assertEquals(ExpenseType.EMI, aiGuarded.expenseType)
    }

    @Test
    fun routesJumboLoanAndNachEmiToBankUpiAndIgnoresFutureEmiReminders() {
        val jumboLoanSms = RawSms(
            id = 16L,
            sender = "VM-HDFCBK",
            body = "Your HDFC Bank Insta Jumbo Loan EMI of Rs. 46,251.00 has been debited via NACH for Loan A/c XXXXXX9012.",
            timestampMillis = 1797171100000L
        )
        val parsedLoan = parser.parse(jumboLoanSms)
        assertNotNull(parsedLoan)
        assertEquals(TransactionTrack.BANK_UPI, parsedLoan!!.track)
        assertEquals(ExpenseType.EMI, parsedLoan.expenseType)
        assertEquals(4625100L, parsedLoan.amountPaise)

        val futureReminder = RawSms(
            id = 17L,
            sender = "VM-HDFCBK",
            body = "Reminder: Your Personal Loan EMI of Rs. 46,251.00 will be debited on 05-Dec-26. Maintain sufficient balance in A/c XX1234.",
            timestampMillis = 1797171200000L
        )
        assertNull(parser.parse(futureReminder))
    }
}
