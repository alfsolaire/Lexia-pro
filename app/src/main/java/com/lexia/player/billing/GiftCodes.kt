package com.lexia.player.billing

import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.security.MessageDigest
import java.util.Calendar
import java.util.TimeZone

/**
 * Codes cadeaux signés en Ed25519 et vérifiés hors ligne (seule la clé publique est dans l'appli).
 * Générés sur le Mac par `outils/code-cadeau.mjs`, qui suit exactement le même format :
 *
 * - charge utile (6 octets) : version (3 bits) | type (2 bits) | renouvelable (1 bit) | 2 bits à 0,
 *   jour d'émission (16 bits, jours depuis le 01/01/2024), identifiant (24 bits) ;
 * - signature Ed25519 (64 octets) de « ALFTV-CODE-1 » + charge utile ;
 * - contrôle (15 bits) : début du SHA-256 des 70 octets, pour distinguer une faute de frappe d'un faux code.
 *
 * Le tout en base 32 sans 0/O/1/I (115 caractères), affiché « ALF-XXXXX-XXXXX-… ».
 * Ce fichier n'utilise rien d'Android : il est testé sur la JVM (src/test).
 */
object GiftCodes {
    /** Clé publique de ~/.alftv/cle-codes.pem (32 octets, en hexadécimal). */
    const val PUBLIC_KEY_HEX = "1df6ea583f2c5d67ddd61081dbb99dd7b7e6e4203d82757d3949796344180656"

    const val ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    const val PREFIX = "ALF"
    private const val DOMAIN = "ALFTV-CODE-1"
    private const val PAYLOAD_LEN = 6
    private const val SIG_LEN = 64
    private const val CHECK_CHARS = 3
    /** 70 octets = 560 bits = 112 caractères, plus 3 caractères de contrôle. */
    const val CODE_CHARS = ((PAYLOAD_LEN + SIG_LEN) * 8 + 4) / 5 + CHECK_CHARS
    private const val EPOCH_2024_MS = 1_704_067_200_000L
    private const val DAY_MS = 86_400_000L

    enum class Type(val letter: Char, val bits: Int) {
        MONTH('M', 0), YEAR('A', 1), LIFETIME('V', 2), QUARTER('T', 3);

        companion object {
            fun fromBits(b: Int) = entries.first { it.bits == b }
        }
    }

    data class Code(
        val type: Type,
        val renewable: Boolean,
        val issuedDay: Int,
        val id: String,
        /** Forme normalisée (115 caractères, sans préfixe ni tirets). */
        val normalized: String,
    ) {
        val issuedAtMs: Long get() = EPOCH_2024_MS + issuedDay * DAY_MS
    }

    sealed interface Parse {
        data class Ok(val code: Code) : Parse
        /** Trop court ou trop long (caractères manquants ou en trop). */
        data class WrongLength(val chars: Int) : Parse
        /** Caractère hors alphabet (0, O, 1, I…). */
        data class BadChar(val char: Char) : Parse
        /** Contrôle faux : faute de frappe. */
        data object Typo : Parse
        /** Contrôle juste mais signature fausse : code non authentique. */
        data object Forged : Parse
    }

    /** Majuscules, sans espaces ni tirets, sans le préfixe « ALF ». */
    fun normalize(input: String): String {
        val s = input.uppercase().filter { !it.isWhitespace() && it != '-' && it != '_' && it != '.' }
        return if (s.length == CODE_CHARS + PREFIX.length && s.startsWith(PREFIX)) s.substring(PREFIX.length) else s
    }

    fun parse(input: String, publicKey: ByteArray = defaultKey()): Parse {
        val s = normalize(input)
        s.firstOrNull { it !in ALPHABET }?.let { return Parse.BadChar(it) }
        if (s.length != CODE_CHARS) return Parse.WrongLength(s.length)
        val dataChars = s.substring(0, CODE_CHARS - CHECK_CHARS)
        val bytes = decode(dataChars, PAYLOAD_LEN + SIG_LEN)
        if (s.substring(CODE_CHARS - CHECK_CHARS) != checkChars(bytes)) return Parse.Typo
        val payload = bytes.copyOfRange(0, PAYLOAD_LEN)
        val signature = bytes.copyOfRange(PAYLOAD_LEN, PAYLOAD_LEN + SIG_LEN)
        if (!verify(payload, signature, publicKey)) return Parse.Forged
        val head = payload[0].toInt() and 0xFF
        if (head ushr 5 != 1) return Parse.Forged
        val type = Type.fromBits((head ushr 3) and 3)
        val renewable = (head ushr 2) and 1 == 1
        val day = ((payload[1].toInt() and 0xFF) shl 8) or (payload[2].toInt() and 0xFF)
        val idNum = ((payload[3].toInt() and 0xFF) shl 16) or ((payload[4].toInt() and 0xFF) shl 8) or
            (payload[5].toInt() and 0xFF)
        return Parse.Ok(Code(type, renewable, day, idString(idNum), s))
    }

    /** Fabrique un code (utilisé par les tests ; le Mac a son propre générateur). */
    fun build(type: Type, renewable: Boolean, issuedDay: Int, idNum: Int, sign: (ByteArray) -> ByteArray): String {
        val head = (1 shl 5) or (type.bits shl 3) or ((if (renewable) 1 else 0) shl 2)
        val payload = byteArrayOf(
            head.toByte(), (issuedDay ushr 8).toByte(), issuedDay.toByte(),
            (idNum ushr 16).toByte(), (idNum ushr 8).toByte(), idNum.toByte(),
        )
        val bytes = payload + sign(DOMAIN.toByteArray(Charsets.US_ASCII) + payload)
        return format(encode(bytes) + checkChars(bytes))
    }

    /** « ALF-XXXXX-XXXXX-… » */
    fun format(normalized: String): String = PREFIX + "-" + normalized.chunked(5).joinToString("-")

    fun idString(n: Int): String = buildString {
        for (shift in intArrayOf(20, 15, 10, 5, 0)) append(ALPHABET[(n ushr shift) and 31])
    }

    // ---------- Durée de validité ----------

    /** État du code sur cet appareil. [stoppedAt] : fin fixée après un arrêt (liste publique). */
    data class State(val code: Code, val activatedAt: Long, val stoppedAt: Long? = null)

    /** Fin de la [n]-ième période à partir de [start] (mois et années calendaires, en UTC). */
    fun addPeriods(start: Long, type: Type, n: Int): Long {
        if (type == Type.LIFETIME) return Long.MAX_VALUE
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        c.timeInMillis = start
        when (type) {
            Type.MONTH -> c.add(Calendar.MONTH, n)
            Type.QUARTER -> c.add(Calendar.MONTH, 3 * n)
            Type.YEAR -> c.add(Calendar.YEAR, n)
            Type.LIFETIME -> Unit
        }
        return c.timeInMillis
    }

    /** Fin de la période en cours à [now] (la première si le code n'est pas renouvelable). */
    fun currentPeriodEnd(state: State, now: Long): Long {
        val type = state.code.type
        if (type == Type.LIFETIME) return Long.MAX_VALUE
        if (!state.code.renewable) return addPeriods(state.activatedAt, type, 1)
        var n = 1
        var end = addPeriods(state.activatedAt, type, n)
        while (end <= now) {
            n++
            end = addPeriods(state.activatedAt, type, n)
        }
        return end
    }

    /** Date de fin connue à [now] ; Long.MAX_VALUE = à vie. Le code est actif si elle est > now. */
    fun expiry(state: State, now: Long): Long = state.stoppedAt ?: currentPeriodEnd(state, now)

    fun isActive(state: State, now: Long): Boolean = expiry(state, now) > now

    /** Le code tourne seul de période en période (renouvelable, pas encore arrêté). */
    fun renewsAutomatically(state: State): Boolean =
        state.code.renewable && state.code.type != Type.LIFETIME && state.stoppedAt == null

    /**
     * Applique la liste des codes arrêtés : un code renouvelable s'arrête à la fin de la période en cours,
     * un code « à vie » tout de suite. Un code non renouvelable n'est pas touché (il s'arrête de lui-même).
     */
    fun applyStopList(state: State, stopped: Set<String>, now: Long): State {
        if (state.stoppedAt != null || state.code.id !in stopped) return state
        return when {
            state.code.type == Type.LIFETIME -> state.copy(stoppedAt = now)
            state.code.renewable -> state.copy(stoppedAt = currentPeriodEnd(state, now))
            else -> state
        }
    }

    /** Lit `codes-arretes.json` : {"arretes": ["ABCDE", …]}. Tolérant : ignore tout le reste. */
    fun parseStopList(json: String): Set<String> {
        val array = Regex("\"arretes\"\\s*:\\s*\\[([^\\]]*)\\]").find(json)?.groupValues?.get(1) ?: return emptySet()
        return Regex("\"([$ALPHABET]{5})\"").findAll(array).map { it.groupValues[1] }.toSet()
    }

    // ---------- Base 32, contrôle, signature ----------

    private fun encode(bytes: ByteArray): String = buildString {
        var buffer = 0
        var bits = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bits += 8
            while (bits >= 5) {
                append(ALPHABET[(buffer ushr (bits - 5)) and 31])
                bits -= 5
            }
            buffer = buffer and ((1 shl bits) - 1)
        }
        if (bits > 0) append(ALPHABET[(buffer shl (5 - bits)) and 31])
    }

    private fun decode(chars: String, length: Int): ByteArray {
        val out = ByteArray(length)
        var buffer = 0
        var bits = 0
        var i = 0
        for (ch in chars) {
            buffer = (buffer shl 5) or ALPHABET.indexOf(ch)
            bits += 5
            if (bits >= 8) {
                if (i < length) out[i++] = (buffer ushr (bits - 8)).toByte()
                bits -= 8
            }
            buffer = buffer and ((1 shl bits) - 1)
        }
        return out
    }

    private fun checkChars(bytes: ByteArray): String {
        val h = MessageDigest.getInstance("SHA-256").digest(bytes)
        val v = ((h[0].toInt() and 0xFF) shl 8) or (h[1].toInt() and 0xFF)
        return buildString { for (shift in intArrayOf(10, 5, 0)) append(ALPHABET[(v ushr (shift + 1)) and 31]) }
    }

    private fun verify(payload: ByteArray, signature: ByteArray, publicKey: ByteArray): Boolean = runCatching {
        val signer = Ed25519Signer()
        signer.init(false, Ed25519PublicKeyParameters(publicKey, 0))
        val message = DOMAIN.toByteArray(Charsets.US_ASCII) + payload
        signer.update(message, 0, message.size)
        signer.verifySignature(signature)
    }.getOrDefault(false)

    fun defaultKey(): ByteArray = ByteArray(PUBLIC_KEY_HEX.length / 2) {
        PUBLIC_KEY_HEX.substring(2 * it, 2 * it + 2).toInt(16).toByte()
    }
}
