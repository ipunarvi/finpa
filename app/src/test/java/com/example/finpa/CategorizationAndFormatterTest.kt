package com.example.finpa

import com.example.finpa.data.local.CategoryEntity
import com.example.finpa.data.local.MerchantRuleEntity
import com.example.finpa.domain.CategorizationEngine
import com.example.finpa.domain.model.ExpenseType
import com.example.finpa.domain.model.FinanceFormatter
import com.example.finpa.domain.model.TransactionDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class CategorizationAndFormatterTest {

    private val engine = CategorizationEngine()
    private val sampleCategories = listOf(
        CategoryEntity(id = 1, name = "Food & Dining", iconName = "restaurant", colorHex = 0xFFE57373),
        CategoryEntity(id = 2, name = "Groceries", iconName = "local_grocery_store", colorHex = 0xFF81C784),
        CategoryEntity(id = 3, name = "Shopping", iconName = "shopping_bag", colorHex = 0xFFBA68C8),
        CategoryEntity(id = 4, name = "Other", iconName = "category", colorHex = 0xFF78909C)
    )

    @Test
    fun formatsIndianCurrencyProperly() {
        assertEquals("₹450", FinanceFormatter.formatInr(45000L))
        assertEquals("₹1,23,456.78", FinanceFormatter.formatInr(12345678L))
        assertEquals("+₹25,000", FinanceFormatter.formatInr(2500000L, showSign = true, isCredit = true))
        assertEquals("-₹999.50", FinanceFormatter.formatInr(99950L, showSign = true, isCredit = false))
    }

    @Test
    fun categorizesByBuiltInRulesAndRespectsUserOverrides() {
        val swiggyCat = engine.resolveCategoryId(
            merchantRaw = "UPI-SWIGGY@AXISBANK",
            merchantNormalized = engine.normalizeMerchant("UPI-SWIGGY@AXISBANK"),
            expenseType = ExpenseType.PURCHASE,
            direction = TransactionDirection.DEBIT,
            categories = sampleCategories,
            userRules = emptyList()
        )
        assertEquals(1L, swiggyCat)

        // User overrides Swiggy to Groceries (e.g., Swiggy Instamart)
        val overrideRules = listOf(
            MerchantRuleEntity(id = 1, merchantPattern = "swiggy", categoryId = 2L, isUserOverride = true)
        )
        val overriddenCat = engine.resolveCategoryId(
            merchantRaw = "UPI-SWIGGY@AXISBANK",
            merchantNormalized = engine.normalizeMerchant("UPI-SWIGGY@AXISBANK"),
            expenseType = ExpenseType.PURCHASE,
            direction = TransactionDirection.DEBIT,
            categories = sampleCategories,
            userRules = overrideRules
        )
        assertEquals(2L, overriddenCat)
    }
}
