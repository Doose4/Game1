package com.example.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object BillingCatalog {
    const val PRODUCT_TIP_SMALL = "veiled_compass_tip_small"
    const val PRODUCT_TIP_GENEROUS = "veiled_compass_tip_generous"
    const val PRODUCT_SUPPORTER_PASS = "veiled_compass_supporter_pass"

    val ALL_INAPP_IDS: List<String> = listOf(
        PRODUCT_TIP_SMALL,
        PRODUCT_TIP_GENEROUS,
        PRODUCT_SUPPORTER_PASS
    )

    fun isConsumable(productId: String): Boolean =
        productId == PRODUCT_TIP_SMALL || productId == PRODUCT_TIP_GENEROUS
}

enum class BillingConnectionStatus {
    CONNECTING,
    READY,
    UNAVAILABLE
}

enum class PurchaseDisposition {
    CONSUME_AND_REWARD_TIP,
    ACKNOWLEDGE_AND_UNLOCK_PASS,
    RESTORE_PASS_ONLY,
    PENDING,
    IGNORE
}

data class BillingProductOffer(
    val productId: String,
    val title: String,
    val description: String,
    val formattedPrice: String,
    val isConsumable: Boolean
)

data class BillingUiState(
    val connectionStatus: BillingConnectionStatus = BillingConnectionStatus.CONNECTING,
    val offers: List<BillingProductOffer> = emptyList(),
    val supporterPassOwned: Boolean = false,
    val tipsCount: Int = 0,
    val hasPendingPurchase: Boolean = false,
    val lastMessage: String? = null
) {
    val isSupporter: Boolean
        get() = supporterPassOwned || tipsCount > 0
}

internal fun classifyPurchaseDisposition(
    purchaseState: Int,
    productId: String,
    isAcknowledged: Boolean,
    alreadyProcessed: Boolean
): PurchaseDisposition {
    if (alreadyProcessed) return PurchaseDisposition.IGNORE
    return when (purchaseState) {
        Purchase.PurchaseState.PENDING -> PurchaseDisposition.PENDING
        Purchase.PurchaseState.PURCHASED -> {
            if (BillingCatalog.isConsumable(productId)) {
                PurchaseDisposition.CONSUME_AND_REWARD_TIP
            } else if (!isAcknowledged) {
                PurchaseDisposition.ACKNOWLEDGE_AND_UNLOCK_PASS
            } else {
                PurchaseDisposition.RESTORE_PASS_ONLY
            }
        }
        else -> PurchaseDisposition.IGNORE
    }
}

class PlayBillingManager(
    context: Context,
    initialSupporterPassOwned: Boolean,
    initialTipsCount: Int,
    private val onEntitlementUpdated: (supporterPassOwned: Boolean, tipIncrement: Int, statusNotice: String?) -> Unit
) : PurchasesUpdatedListener {

    private val _state = MutableStateFlow(
        BillingUiState(
            supporterPassOwned = initialSupporterPassOwned,
            tipsCount = initialTipsCount
        )
    )
    val state: StateFlow<BillingUiState> = _state.asStateFlow()

    private val productDetailsCache = mutableMapOf<String, ProductDetails>()
    private val processedTokens = mutableSetOf<String>()
    private var isReleased = false

    private val billingClient: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build()
        )
        .enableAutoServiceReconnection()
        .build()

    fun start() {
        if (isReleased || billingClient.isReady) {
            if (billingClient.isReady) refreshCatalogAndPurchases()
            return
        }
        _state.update { it.copy(connectionStatus = BillingConnectionStatus.CONNECTING) }
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                if (isReleased) return
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    _state.update { it.copy(connectionStatus = BillingConnectionStatus.READY) }
                    refreshCatalogAndPurchases()
                } else {
                    _state.update {
                        it.copy(
                            connectionStatus = BillingConnectionStatus.UNAVAILABLE,
                            lastMessage = "Google Play Billing unavailable (${billingResult.debugMessage.ifBlank { "code ${billingResult.responseCode}" }})."
                        )
                    }
                }
            }

            override fun onBillingServiceDisconnected() {
                if (!isReleased) {
                    _state.update { it.copy(connectionStatus = BillingConnectionStatus.CONNECTING) }
                }
            }
        })
    }

    fun refreshCatalogAndPurchases() {
        if (isReleased) return
        if (!billingClient.isReady) {
            start()
            return
        }
        queryInAppProducts()
        queryActivePurchases()
    }

    fun launchPurchase(activity: Activity, productId: String): Boolean {
        val details = productDetailsCache[productId]
        if (details == null || !billingClient.isReady) {
            _state.update {
                it.copy(lastMessage = "Product is not loaded from Google Play yet.")
            }
            return false
        }
        val offerParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .build()
        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(offerParams))
            .build()
        val launchResult = billingClient.launchBillingFlow(activity, flowParams)
        if (launchResult.responseCode != BillingClient.BillingResponseCode.OK) {
            _state.update {
                it.copy(lastMessage = "Could not open Google Play checkout (code ${launchResult.responseCode}).")
            }
            return false
        }
        return true
    }

    fun release() {
        isReleased = true
        billingClient.endConnection()
    }

    private fun queryInAppProducts() {
        val productList = BillingCatalog.ALL_INAPP_IDS.map { productId ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(productId)
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        }
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()

        billingClient.queryProductDetailsAsync(params) { billingResult, productDetailsResult ->
            if (isReleased) return@queryProductDetailsAsync
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                val list = productDetailsResult.productDetailsList
                productDetailsCache.clear()
                val mapped = list.mapNotNull { details ->
                    val price = details.oneTimePurchaseOfferDetails?.formattedPrice ?: return@mapNotNull null
                    productDetailsCache[details.productId] = details
                    BillingProductOffer(
                        productId = details.productId,
                        title = details.name,
                        description = details.description,
                        formattedPrice = price,
                        isConsumable = BillingCatalog.isConsumable(details.productId)
                    )
                }.sortedBy { BillingCatalog.ALL_INAPP_IDS.indexOf(it.productId) }

                _state.update {
                    it.copy(
                        offers = mapped,
                        lastMessage = if (mapped.isEmpty()) {
                            "Act I is completely free. Play Console in-app products are not published yet."
                        } else {
                            null
                        }
                    )
                }
            } else {
                _state.update {
                    it.copy(
                        lastMessage = "Unable to fetch Play Store catalog (code ${billingResult.responseCode})."
                    )
                }
            }
        }
    }

    private fun queryActivePurchases() {
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()

        billingClient.queryPurchasesAsync(params) { billingResult, purchases ->
            if (isReleased) return@queryPurchasesAsync
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                handlePurchasesList(purchases, notifyUnrequestedRestores = false)
            }
        }
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: MutableList<Purchase>?) {
        if (isReleased) return
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                if (purchases != null) {
                    handlePurchasesList(purchases, notifyUnrequestedRestores = true)
                }
            }

            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _state.update { it.copy(lastMessage = "Checkout canceled.") }
            }

            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                queryActivePurchases()
                _state.update { it.copy(lastMessage = "Supporter Pass already owned — restored!") }
            }

            else -> {
                val msg = billingResult.debugMessage.ifBlank {
                    "Google Play error code ${billingResult.responseCode}"
                }
                _state.update { it.copy(lastMessage = msg) }
                onEntitlementUpdated(_state.value.supporterPassOwned, 0, msg)
            }
        }
    }

    private fun handlePurchasesList(
        purchases: List<Purchase>,
        notifyUnrequestedRestores: Boolean
    ) {
        var anyPending = false
        for (purchase in purchases) {
            val primaryProductId = purchase.products.firstOrNull() ?: continue
            val tokenKey = "${purchase.purchaseToken}:$primaryProductId"
            val disposition = classifyPurchaseDisposition(
                purchaseState = purchase.purchaseState,
                productId = primaryProductId,
                isAcknowledged = purchase.isAcknowledged,
                alreadyProcessed = tokenKey in processedTokens
            )
            when (disposition) {
                PurchaseDisposition.PENDING -> {
                    anyPending = true
                }

                PurchaseDisposition.CONSUME_AND_REWARD_TIP -> {
                    processedTokens += tokenKey
                    consumeTipPurchase(purchase, tokenKey)
                }

                PurchaseDisposition.ACKNOWLEDGE_AND_UNLOCK_PASS -> {
                    processedTokens += tokenKey
                    acknowledgeSupporterPass(purchase, tokenKey)
                }

                PurchaseDisposition.RESTORE_PASS_ONLY -> {
                    processedTokens += tokenKey
                    val prev = _state.value.supporterPassOwned
                    if (!prev) {
                        _state.update {
                            it.copy(
                                supporterPassOwned = true,
                                lastMessage = if (notifyUnrequestedRestores) "Supporter Pass restored!" else it.lastMessage
                            )
                        }
                        onEntitlementUpdated(
                            true,
                            0,
                            if (notifyUnrequestedRestores) "Supporter Pass restored!" else null
                        )
                    }
                }

                PurchaseDisposition.IGNORE -> Unit
            }
        }

        _state.update { it.copy(hasPendingPurchase = anyPending) }
        if (anyPending && notifyUnrequestedRestores) {
            val msg = "Payment is pending confirmation from Google Play."
            _state.update { it.copy(lastMessage = msg) }
            onEntitlementUpdated(_state.value.supporterPassOwned, 0, msg)
        }
    }

    private fun consumeTipPurchase(purchase: Purchase, tokenKey: String) {
        val consumeParams = ConsumeParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()
        billingClient.consumeAsync(consumeParams) { result, _ ->
            if (isReleased) return@consumeAsync
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                val quantity = purchase.quantity.coerceAtLeast(1)
                val notice = "Thank you for supporting Veiled Compass!"
                _state.update {
                    it.copy(
                        tipsCount = it.tipsCount + quantity,
                        lastMessage = notice
                    )
                }
                onEntitlementUpdated(_state.value.supporterPassOwned, quantity, notice)
            } else {
                processedTokens -= tokenKey
                val err = "Unable to finalize tip (code ${result.responseCode})."
                _state.update { it.copy(lastMessage = err) }
                onEntitlementUpdated(_state.value.supporterPassOwned, 0, err)
            }
        }
    }

    private fun acknowledgeSupporterPass(purchase: Purchase, tokenKey: String) {
        val ackParams = AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()
        billingClient.acknowledgePurchase(ackParams) { result ->
            if (isReleased) return@acknowledgePurchase
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                val notice = "Supporter Pass unlocked! Thank you for backing Part II."
                _state.update {
                    it.copy(
                        supporterPassOwned = true,
                        lastMessage = notice
                    )
                }
                onEntitlementUpdated(true, 0, notice)
            } else {
                processedTokens -= tokenKey
                val err = "Could not acknowledge Supporter Pass (code ${result.responseCode})."
                _state.update { it.copy(lastMessage = err) }
                onEntitlementUpdated(_state.value.supporterPassOwned, 0, err)
            }
        }
    }
}
