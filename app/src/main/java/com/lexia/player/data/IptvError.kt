package com.lexia.player.data

import java.io.IOException

/**
 * Problème identifié avec la source IPTV, pour afficher un message clair à l'utilisateur
 * (le problème, puis quoi faire) et un code technique en petit ([detail]).
 */
class IptvError(val kind: Kind, val detail: String, val expiry: Long? = null) : IOException("$kind: $detail") {
    enum class Kind {
        /** Serveur injoignable ou délai dépassé. */
        UNREACHABLE,
        /** Lien introuvable (404) : hors service ou modifié. */
        NOT_FOUND,
        /** Abonnement terminé ([expiry] en secondes, si connue). */
        EXPIRED,
        /** Identifiant ou mot de passe refusé (401/403, auth=0). */
        ACCESS_DENIED,
        /** Compte suspendu ou désactivé par le fournisseur. */
        DISABLED,
        /** Trop d'appareils connectés en même temps. */
        TOO_MANY_CONNECTIONS,
        /** La réponse n'est pas une liste de chaînes (page HTML, fichier vide, pas de #EXTM3U). */
        NOT_PLAYLIST,
        /** Liste valide mais vide. */
        EMPTY,
        /** Certificat HTTPS refusé. */
        CERTIFICATE,
        /** Panne du serveur du fournisseur (5xx, autre code HTTP). */
        SERVER_ERROR,
    }

    companion object {
        fun fromHttp(code: Int): IptvError = when (code) {
            401, 403 -> IptvError(Kind.ACCESS_DENIED, "HTTP $code")
            404, 410 -> IptvError(Kind.NOT_FOUND, "HTTP $code")
            429, 458, 509 -> IptvError(Kind.TOO_MANY_CONNECTIONS, "HTTP $code")
            else -> IptvError(Kind.SERVER_ERROR, "HTTP $code")
        }
    }
}
