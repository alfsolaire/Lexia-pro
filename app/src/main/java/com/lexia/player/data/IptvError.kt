package com.lexia.player.data

import java.io.IOException

/** Problème identifié avec la source IPTV, pour afficher un message clair à l'utilisateur. */
class IptvError(val kind: Kind, val expiry: Long? = null) : IOException(kind.name) {
    enum class Kind {
        /** Abonnement terminé ([expiry] en secondes, si connue). */
        EXPIRED,
        /** Compte suspendu ou désactivé par le fournisseur. */
        DISABLED,
        /** Identifiants refusés (ou accès interdit par le serveur). */
        ACCESS_DENIED,
        /** Le lien répond mais ne fonctionne plus (404, 5xx, réponse vide ou illisible). */
        LINK_DEAD,
        /** Trop de connexions simultanées sur l'abonnement. */
        TOO_MANY_CONNECTIONS,
    }

    companion object {
        fun fromHttp(code: Int): IptvError = when (code) {
            401, 403 -> IptvError(Kind.ACCESS_DENIED)
            429, 458, 509 -> IptvError(Kind.TOO_MANY_CONNECTIONS)
            else -> IptvError(Kind.LINK_DEAD)
        }
    }
}
