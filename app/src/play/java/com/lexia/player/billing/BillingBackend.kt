package com.lexia.player.billing

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClient.ProductType
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.lexia.player.i18n.S
import java.lang.ref.WeakReference

/**
 * Google Play Billing (variante « play », Android TV / Google TV). Produits à créer à l'identique
 * dans la Play Console :
 * - [SKU_YEARLY] : abonnement, un forfait de base annuel (4,99 €) ;
 * - [SKU_LIFETIME] : produit intégré (achat unique, non consommable), 19,99 €.
 * L'essai de 7 jours est géré par l'appli (Licensing), pas par Google.
 * Chaque achat est acquitté (acknowledge), sinon Google le rembourse au bout de 3 jours.
 */
object BillingBackend : PurchasesUpdatedListener {
    const val REQUIRES_PURCHASE = true
    const val NEEDS_TIMEOUT = false
    const val STORE_NAME = "Google Play"
    const val SKU_LIFETIME = "com.alftv.pro.unlock"
    const val SKU_YEARLY = "com.alftv.pro.yearly"

    private var client: BillingClient? = null
    private val details = mutableMapOf<String, ProductDetails>()
    private var activity: WeakReference<Activity>? = null
    private val main = Handler(Looper.getMainLooper())

    private var onEntitlement: (Boolean, Boolean) -> Unit = { _, _ -> }
    private var onPrice: (String, String) -> Unit = { _, _ -> }
    private var onMessage: (String) -> Unit = {}

    fun init(
        context: Context,
        onEntitlement: (lifetime: Boolean, yearly: Boolean) -> Unit,
        onPrice: (sku: String, price: String) -> Unit,
        onMessage: (String) -> Unit,
    ) {
        this.onEntitlement = onEntitlement
        this.onPrice = onPrice
        this.onMessage = onMessage
        (context.applicationContext as? Application)?.registerActivityLifecycleCallbacks(ActivityTracker)
        try {
            client = BillingClient.newBuilder(context.applicationContext)
                .setListener(this)
                .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                .enableAutoServiceReconnection()
                .build()
            connect(explicit = false) {
                queryProducts()
                restore(explicit = false)
            }
        } catch (e: Exception) {
            post { onMessage(S.iapUnavailable(STORE_NAME)) }
        }
    }

    fun purchase(sku: String) {
        connect(explicit = true) {
            val product = details[sku]
            if (product == null) {
                queryProducts()
                post { onMessage(S.purchaseProductUnavailable(STORE_NAME)) }
                return@connect
            }
            val act = activity?.get()
            if (act == null || act.isFinishing) {
                post { onMessage(S.purchaseOpenFailed(STORE_NAME)) }
                return@connect
            }
            val params = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(product)
            val offerToken = if (product.productType == ProductType.SUBS) {
                product.subscriptionOfferDetails?.firstOrNull()?.offerToken
            } else {
                product.oneTimePurchaseOfferDetailsList?.firstOrNull()?.offerToken
            }
            offerToken?.let { params.setOfferToken(it) }
            val flow = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(params.build())).build()
            post {
                val result = client?.launchBillingFlow(act, flow)
                if (result != null && result.responseCode != BillingResponseCode.OK) report(result, explicit = true)
            }
        }
    }

    fun restore(explicit: Boolean = true) {
        connect(explicit) {
            val c = client ?: return@connect
            var lifetime = false
            var yearly = false
            var pending = 2
            var failure: BillingResult? = null
            fun done() {
                if (--pending > 0) return
                val err = failure
                if (err != null && !lifetime && !yearly) {
                    if (explicit) post { report(err, explicit = true) }
                    return
                }
                post { onEntitlement(lifetime, yearly) }
            }
            for (type in listOf(ProductType.INAPP, ProductType.SUBS)) {
                c.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build()) { result, purchases ->
                    if (result.responseCode == BillingResponseCode.OK) {
                        purchases.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }.forEach { p ->
                            acknowledge(p)
                            if (SKU_LIFETIME in p.products) lifetime = true
                            if (SKU_YEARLY in p.products) yearly = true
                        }
                    } else {
                        failure = result
                    }
                    main.post { done() }
                }
            }
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingResponseCode.OK -> {
                var lifetime = false
                var yearly = false
                var waiting = false
                purchases.orEmpty().forEach { p ->
                    when (p.purchaseState) {
                        Purchase.PurchaseState.PURCHASED -> {
                            acknowledge(p)
                            if (SKU_LIFETIME in p.products) lifetime = true
                            if (SKU_YEARLY in p.products) yearly = true
                        }
                        Purchase.PurchaseState.PENDING -> waiting = true
                    }
                }
                post {
                    if (lifetime || yearly) {
                        onEntitlement(lifetime, yearly)
                        onMessage(S.thanksUnlocked)
                        restore(explicit = false) // Combine avec les autres achats éventuels.
                    } else if (waiting) {
                        onMessage(S.purchasePending(STORE_NAME))
                    }
                }
            }
            BillingResponseCode.ITEM_ALREADY_OWNED -> post {
                onMessage(S.alreadyPurchased)
                restore()
            }
            else -> post { report(result, explicit = true) }
        }
    }

    private fun acknowledge(p: Purchase) {
        if (p.isAcknowledged) return
        val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()
        client?.acknowledgePurchase(params) { /* Nouvelle tentative au prochain démarrage si besoin. */ }
    }

    private fun queryProducts() {
        val c = client ?: return
        for ((type, sku) in listOf(ProductType.SUBS to SKU_YEARLY, ProductType.INAPP to SKU_LIFETIME)) {
            val product = QueryProductDetailsParams.Product.newBuilder().setProductId(sku).setProductType(type).build()
            val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()
            c.queryProductDetailsAsync(params) { result, found ->
                if (result.responseCode != BillingResponseCode.OK) return@queryProductDetailsAsync
                found.productDetailsList.forEach { d ->
                    val price = if (d.productType == ProductType.SUBS) {
                        d.subscriptionOfferDetails?.firstOrNull()?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
                    } else {
                        d.oneTimePurchaseOfferDetails?.formattedPrice
                    }
                    post {
                        details[d.productId] = d
                        price?.let { onPrice(d.productId, it) }
                    }
                }
            }
        }
    }

    private fun connect(explicit: Boolean, then: () -> Unit) {
        val c = client ?: run {
            if (explicit) post { onMessage(S.iapUnavailable(STORE_NAME)) }
            return
        }
        if (c.isReady) {
            then()
            return
        }
        c.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingResponseCode.OK) post(then)
                else if (explicit) post { report(result, explicit = true) }
            }

            override fun onBillingServiceDisconnected() = Unit // Reconnexion automatique.
        })
    }

    /** Dit simplement pourquoi l'achat échoue. */
    private fun report(result: BillingResult, explicit: Boolean) {
        if (!explicit) return
        onMessage(
            when (result.responseCode) {
                BillingResponseCode.USER_CANCELED -> S.purchaseCancelled(STORE_NAME)
                BillingResponseCode.BILLING_UNAVAILABLE,
                BillingResponseCode.FEATURE_NOT_SUPPORTED -> S.iapUnavailable(STORE_NAME)
                BillingResponseCode.ITEM_UNAVAILABLE -> S.purchaseProductUnavailable(STORE_NAME)
                BillingResponseCode.SERVICE_UNAVAILABLE,
                BillingResponseCode.SERVICE_DISCONNECTED,
                BillingResponseCode.NETWORK_ERROR -> S.purchaseNetwork(STORE_NAME)
                // DEVELOPER_ERROR : appli pas installée depuis Google Play, ou produit mal configuré.
                BillingResponseCode.DEVELOPER_ERROR -> S.storeUnavailable(STORE_NAME)
                else -> S.purchaseStoreError(STORE_NAME, result.responseCode)
            },
        )
    }

    private fun post(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    /** Activité au premier plan, nécessaire pour ouvrir la fenêtre d'achat de Google Play. */
    private object ActivityTracker : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(a: Activity) { activity = WeakReference(a) }
        override fun onActivityCreated(a: Activity, b: Bundle?) { activity = WeakReference(a) }
        override fun onActivityStarted(a: Activity) = Unit
        override fun onActivityPaused(a: Activity) = Unit
        override fun onActivityStopped(a: Activity) = Unit
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
        override fun onActivityDestroyed(a: Activity) {
            if (activity?.get() === a) activity = null
        }
    }
}
