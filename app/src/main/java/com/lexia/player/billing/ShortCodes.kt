package com.lexia.player.billing

import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.bouncycastle.util.encoders.Base64
import org.json.JSONObject

/**
 * Codes cadeaux courts « ALF-7K3Q-9XMP », vérifiés en ligne par le serveur de Loyer Malin
 * (console de gestion). Le serveur répond par un jeton signé en Ed25519, gardé par l'appli :
 * l'accès reste valable hors ligne jusqu'à sa fin (à vie : toujours).
 *
 * - POST [URL] {"code","appareil"} → 200 {"ok":true,"jeton":"<charge>.<signature>"}
 *   charge = base64url d'un JSON {"code","appareil","type","renouvelable","fin","emis"} (secondes) ;
 *   signature = base64url Ed25519 sur le texte base64url de la charge.
 * - Erreurs : {"ok":false,"erreur":"inconnu|arrete|expire|trop_appareils|trop_essais"} (404, 410, 410, 409, 429).
 *
 * Rien d'Android ici : testé sur la JVM (src/test).
 */
object ShortCodes {
    const val URL = "https://gestion.loyermalin.fr/api/alftv/code"

    /**
     * Clé publique du serveur (GET /api/alftv/cle → {"cle":"…"}), 32 octets en base64url.
     * Relevée le 22/12/2026 (Registre 7.14.31). Vide : aucun code court n'est accepté.
     */
    const val SERVER_PUBLIC_KEY = "unBK-DD2X9EMQ8XtMSKhx8mWHGUv-qYmihLGiWwGUSg"

    /** Sans 0/O, 1/I/L. */
    const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    const val LENGTH = 8

    data class Token(
        val raw: String,
        val code: String,
        val device: String,
        val type: GiftCodes.Type,
        val renewable: Boolean,
        /** Fin en millisecondes, null = à vie. */
        val endMs: Long?,
        val issuedMs: Long,
    ) {
        fun isActive(now: Long): Boolean = endMs == null || endMs > now
        val expiry: Long get() = endMs ?: Long.MAX_VALUE
    }

    /** « ALF-7K3Q-9XMP » → « 7K3Q9XMP » : majuscules, sans espaces, tirets ni préfixe. */
    fun normalize(input: String): String {
        val s = input.uppercase().filter { !it.isWhitespace() && it != '-' && it != '_' && it != '.' }
        return if (s.startsWith("ALF") && s.length == LENGTH + 3) s.substring(3) else s
    }

    /** Une saisie courte (au plus quelques caractères de plus que 8) est un code court, sinon un code long. */
    fun looksShort(input: String): Boolean = normalize(input).length <= LENGTH + 4

    fun format(normalized: String): String = "ALF-" + normalized.take(4) + "-" + normalized.drop(4)

    sealed interface Check {
        data class Ok(val normalized: String) : Check
        data class WrongLength(val chars: Int) : Check
        data class BadChar(val char: Char) : Check
    }

    fun check(input: String): Check {
        val s = normalize(input)
        s.firstOrNull { it !in ALPHABET }?.let { return Check.BadChar(it) }
        if (s.length != LENGTH) return Check.WrongLength(s.length)
        return Check.Ok(s)
    }

    /** Vérifie la signature du jeton et qu'il est bien pour cet appareil ; null sinon. */
    fun verifyToken(raw: String, device: String, publicKey: ByteArray? = defaultKey()): Token? = runCatching {
        if (publicKey == null || publicKey.size != 32) return null
        val dot = raw.indexOf('.')
        if (dot <= 0 || dot != raw.lastIndexOf('.')) return null
        val payloadText = raw.substring(0, dot)
        val signature = b64url(raw.substring(dot + 1))
        val signer = Ed25519Signer()
        signer.init(false, Ed25519PublicKeyParameters(publicKey, 0))
        val message = payloadText.toByteArray(Charsets.US_ASCII)
        signer.update(message, 0, message.size)
        if (!signer.verifySignature(signature)) return null
        val json = JSONObject(String(b64url(payloadText), Charsets.UTF_8))
        val appareil = json.getString("appareil")
        if (appareil != device) return null
        val type = when (json.getString("type")) {
            "M" -> GiftCodes.Type.MONTH
            "T" -> GiftCodes.Type.QUARTER
            "A" -> GiftCodes.Type.YEAR
            "V" -> GiftCodes.Type.LIFETIME
            else -> return null
        }
        val end = if (json.isNull("fin")) null else json.getLong("fin") * 1000
        Token(
            raw = raw,
            code = normalize(json.getString("code")),
            device = appareil,
            type = type,
            renewable = json.optBoolean("renouvelable", false),
            endMs = end,
            issuedMs = json.optLong("emis", 0L) * 1000,
        )
    }.getOrNull()

    // ---------- Réponses du serveur ----------

    /** Réponse HTTP brute, ou échec réseau (pas d'Internet, délai dépassé…). */
    sealed interface Response {
        data class Http(val status: Int, val body: String) : Response
        data object NetworkError : Response
    }

    sealed interface Answer {
        data class Granted(val token: Token) : Answer
        /** Refus définitif, confirmé par le bon code HTTP : inconnu (404), arrete/expire (410). */
        data class Revoked(val reason: String) : Answer
        /** Refus à la saisie qui ne retire rien : trop_appareils (409), trop_essais (429). */
        data class Refused(val reason: String) : Answer
        data object Offline : Answer
        /** Serveur en panne, réponse illisible ou jeton non valide. */
        data object ServerError : Answer
        data object BadToken : Answer
    }

    fun interpret(response: Response, device: String, publicKey: ByteArray? = defaultKey()): Answer {
        val http = response as? Response.Http ?: return Answer.Offline
        val json = runCatching { JSONObject(http.body) }.getOrNull() ?: return Answer.ServerError
        if (http.status == 200 && json.optBoolean("ok", false)) {
            val token = verifyToken(json.optString("jeton"), device, publicKey) ?: return Answer.BadToken
            return Answer.Granted(token)
        }
        val error = json.optString("erreur")
        return when {
            error == "inconnu" && http.status == 404 -> Answer.Revoked(error)
            (error == "arrete" || error == "expire") && http.status == 410 -> Answer.Revoked(error)
            error == "trop_appareils" && http.status == 409 -> Answer.Refused(error)
            error == "trop_essais" && http.status == 429 -> Answer.Refused(error)
            else -> Answer.ServerError
        }
    }

    /**
     * Revérification quotidienne, en silence : nouveau jeton valide → il remplace l'ancien (nouvelle fin) ;
     * refus définitif signé par le bon code HTTP → l'accès cadeau s'arrête (null) ; tout le reste → rien ne change.
     */
    fun recheck(current: Token, response: Response, publicKey: ByteArray? = defaultKey()): Token? =
        when (val a = interpret(response, current.device, publicKey)) {
            is Answer.Granted -> if (a.token.code == current.code) a.token else current
            is Answer.Revoked -> null
            // Appareil déjà enregistré qui reçoit 409 : il a été libéré dans la console, le code sert ailleurs.
            is Answer.Refused -> if (a.reason == "trop_appareils") null else current
            else -> current
        }

    fun requestBody(normalized: String, device: String): String =
        JSONObject().put("code", format(normalized)).put("appareil", device).toString()

    private fun b64url(s: String): ByteArray {
        val std = s.trim().replace('-', '+').replace('_', '/')
        return Base64.decode(std + "=".repeat((4 - std.length % 4) % 4))
    }

    fun decodeKey(b64: String): ByteArray? = if (b64.isBlank()) null else runCatching { b64url(b64) }.getOrNull()

    fun defaultKey(): ByteArray? = decodeKey(SERVER_PUBLIC_KEY)
}
