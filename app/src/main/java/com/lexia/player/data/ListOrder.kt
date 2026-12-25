package com.lexia.player.data

/** Ordre des listes favorites. */
object ListOrder {
    /**
     * Déplace [id] de [by] rangs parmi les listes visibles ([visible], dans l'ordre affiché).
     * Celles qu'on ne voit pas (masquées par le code parental, absentes du fournisseur) restent enregistrées, à la fin.
     */
    fun move(order: List<String>, visible: List<String>, id: String, by: Int): List<String> {
        val from = visible.indexOf(id)
        val to = from + by
        if (from < 0 || to !in visible.indices) return order
        val moved = visible.toMutableList().apply { add(to, removeAt(from)) }
        return moved + order.filter { it !in visible }
    }
}
