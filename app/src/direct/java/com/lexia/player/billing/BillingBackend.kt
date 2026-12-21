package com.lexia.player.billing

import android.content.Context

/** Version installée directement : aucun achat requis. */
object BillingBackend {
    /** Pas de réponse au bout de 6 s = appli installée hors boutique. */
    const val NEEDS_TIMEOUT = false
    const val REQUIRES_PURCHASE = false
    const val STORE_NAME = ""
    const val SKU_LIFETIME = "lifetime"
    const val SKU_YEARLY = "yearly"

    fun init(
        context: Context,
        onEntitlement: (lifetime: Boolean, yearly: Boolean) -> Unit,
        onPrice: (sku: String, price: String) -> Unit,
        onMessage: (String) -> Unit,
    ) = Unit

    fun purchase(sku: String) = Unit

    fun restore() = Unit
}
