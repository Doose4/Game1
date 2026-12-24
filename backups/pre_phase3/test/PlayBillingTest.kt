package com.example

import com.android.billingclient.api.Purchase
import com.example.billing.BillingCatalog
import com.example.billing.PurchaseDisposition
import com.example.billing.classifyPurchaseDisposition
import com.example.data.UserSettings
import com.example.data.UserSettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class PlayBillingTest {

    @Test
    fun billingCatalog_andDispositionClassifyPendingConsumableAndNonConsumableCorrectly() {
        assertTrue(BillingCatalog.isConsumable(BillingCatalog.PRODUCT_TIP_SMALL))
        assertTrue(BillingCatalog.isConsumable(BillingCatalog.PRODUCT_TIP_GENEROUS))
        assertFalse(BillingCatalog.isConsumable(BillingCatalog.PRODUCT_SUPPORTER_PASS))

        // Pending purchases must NEVER grant entitlement prematurely
        assertEquals(
            PurchaseDisposition.PENDING,
            classifyPurchaseDisposition(
                purchaseState = Purchase.PurchaseState.PENDING,
                productId = BillingCatalog.PRODUCT_SUPPORTER_PASS,
                isAcknowledged = false,
                alreadyProcessed = false
            )
        )

        // Consumable tip -> consume & reward tip counter
        assertEquals(
            PurchaseDisposition.CONSUME_AND_REWARD_TIP,
            classifyPurchaseDisposition(
                purchaseState = Purchase.PurchaseState.PURCHASED,
                productId = BillingCatalog.PRODUCT_TIP_SMALL,
                isAcknowledged = false,
                alreadyProcessed = false
            )
        )

        // Non-consumable Supporter Pass -> acknowledge first time, restore if already acknowledged
        assertEquals(
            PurchaseDisposition.ACKNOWLEDGE_AND_UNLOCK_PASS,
            classifyPurchaseDisposition(
                purchaseState = Purchase.PurchaseState.PURCHASED,
                productId = BillingCatalog.PRODUCT_SUPPORTER_PASS,
                isAcknowledged = false,
                alreadyProcessed = false
            )
        )
        assertEquals(
            PurchaseDisposition.RESTORE_PASS_ONLY,
            classifyPurchaseDisposition(
                purchaseState = Purchase.PurchaseState.PURCHASED,
                productId = BillingCatalog.PRODUCT_SUPPORTER_PASS,
                isAcknowledged = true,
                alreadyProcessed = false
            )
        )

        // Duplicate callback token is ignored
        assertEquals(
            PurchaseDisposition.IGNORE,
            classifyPurchaseDisposition(
                purchaseState = Purchase.PurchaseState.PURCHASED,
                productId = BillingCatalog.PRODUCT_TIP_GENEROUS,
                isAcknowledged = false,
                alreadyProcessed = true
            )
        )
    }

    @Test
    fun userSettingsStore_persistsSupporterEntitlementAndTipsCount() {
        val context = RuntimeEnvironment.getApplication()
        val store = UserSettingsStore(context)

        val initial = store.load()
        assertFalse(initial.isSupporter)
        assertEquals(0, initial.tipsCount)

        store.save(initial.copy(supporterPassOwned = true, tipsCount = 2))
        val reloaded = store.load()
        assertTrue(reloaded.supporterPassOwned)
        assertTrue(reloaded.isSupporter)
        assertEquals(2, reloaded.tipsCount)
    }
}
