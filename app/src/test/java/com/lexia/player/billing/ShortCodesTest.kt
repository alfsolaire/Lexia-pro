package com.lexia.player.billing

import com.lexia.player.billing.ShortCodes.Answer
import com.lexia.player.billing.ShortCodes.Response
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import java.util.Base64

/** Codes courts : jeton du serveur (clé de test, jamais celle du serveur). */
class ShortCodesTest {
    private val key = Ed25519PrivateKeyParameters(SecureRandom())
    private val pub = key.generatePublicKey().encoded
    private val device = "appareil-test-123"
    private val now = System.currentTimeMillis()
    private val inAMonth = now / 1000 + 30 * 86400

    private fun b64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun token(
        code: String = "ALF-7K3Q-9XMP",
        appareil: String = device,
        type: String = "M",
        renewable: Boolean = true,
        fin: Long? = inAMonth,
        signer: Ed25519PrivateKeyParameters = key,
    ): String {
        val json = JSONObject().put("code", code).put("appareil", appareil).put("type", type)
            .put("renouvelable", renewable).put("fin", fin ?: JSONObject.NULL).put("emis", now / 1000)
        val payload = b64(json.toString().toByteArray())
        val msg = payload.toByteArray(Charsets.US_ASCII)
        val sig = Ed25519Signer().run { init(true, signer); update(msg, 0, msg.size); generateSignature() }
        return payload + "." + b64(sig)
    }

    private fun ok(jeton: String) = Response.Http(200, JSONObject().put("ok", true).put("jeton", jeton).toString())
    private fun err(status: Int, e: String) = Response.Http(status, """{"ok":false,"erreur":"$e"}""")

    // ---------- Saisie ----------

    @Test fun inputIsNormalized() {
        for (s in listOf("ALF-7K3Q-9XMP", "alf-7k3q-9xmp", "7k3q 9xmp", "7K3Q9XMP", " ALF 7K3Q-9XMP ")) {
            assertEquals(ShortCodes.Check.Ok("7K3Q9XMP"), ShortCodes.check(s))
            assertTrue(ShortCodes.looksShort(s))
        }
        assertEquals("ALF-7K3Q-9XMP", ShortCodes.format("7K3Q9XMP"))
    }

    @Test fun badInput() {
        assertEquals(ShortCodes.Check.WrongLength(7), ShortCodes.check("7K3Q9XM"))
        assertEquals(ShortCodes.Check.BadChar('L'), ShortCodes.check("7K3Q9XML"))
        assertEquals(ShortCodes.Check.BadChar('0'), ShortCodes.check("7K3Q9X0P"))
        assertEquals(ShortCodes.Check.BadChar('I'), ShortCodes.check("7K3Q9XiP"))
    }

    @Test fun longCodesStillGoToTheLongPath() {
        val long = "ALF-8245U-KS9XH-LU8K6-A728M-L3JUJ-KTYTT-YDH49-TP47L-96C42-6TUAR-WNHF6-EHQVN-RYT3E-Q6JAS-37NGA-" +
            "JDMWL-35RM2-TCQHC-CGV2S-YFZ2F-E62SG-JEYEK-AB4VV"
        assertFalse(ShortCodes.looksShort(long))
        // Le code « à vie » de Frédéric reste reconnu par la clé de production des codes longs.
        assertTrue(GiftCodes.parse(long) is GiftCodes.Parse.Ok)
    }

    // ---------- Jeton ----------

    @Test fun validToken() {
        val a = ShortCodes.interpret(ok(token()), device, pub)
        assertTrue(a is Answer.Granted)
        val t = (a as Answer.Granted).token
        assertEquals("7K3Q9XMP", t.code)
        assertEquals(GiftCodes.Type.MONTH, t.type)
        assertTrue(t.renewable)
        assertEquals(inAMonth * 1000, t.endMs)
        assertTrue(t.isActive(now))
    }

    @Test fun lifetimeToken() {
        val t = ShortCodes.verifyToken(token(type = "V", renewable = false, fin = null), device, pub)!!
        assertNull(t.endMs)
        assertTrue(t.isActive(now + 100L * 365 * 86_400_000))
    }

    @Test fun wrongSignatureIsRejected() {
        val other = Ed25519PrivateKeyParameters(SecureRandom())
        assertEquals(Answer.BadToken, ShortCodes.interpret(ok(token(signer = other)), device, pub))
        // Charge modifiée après signature.
        val t = token()
        val tampered = token(type = "V").substringBefore('.') + "." + t.substringAfter('.')
        assertNull(ShortCodes.verifyToken(tampered, device, pub))
        assertNull(ShortCodes.verifyToken("n'importe quoi", device, pub))
    }

    @Test fun otherDeviceIsRejected() {
        assertEquals(Answer.BadToken, ShortCodes.interpret(ok(token(appareil = "autre-appareil")), device, pub))
    }

    @Test fun noKeyMeansNoShortCode() {
        assertNull(ShortCodes.verifyToken(token(), device, null))
    }

    @Test fun expiredToken() {
        val t = ShortCodes.verifyToken(token(fin = now / 1000 - 60), device, pub)!!
        assertFalse(t.isActive(now))
    }

    // ---------- Erreurs du serveur ----------

    @Test fun serverErrors() {
        assertEquals(Answer.Revoked("inconnu"), ShortCodes.interpret(err(404, "inconnu"), device, pub))
        assertEquals(Answer.Revoked("arrete"), ShortCodes.interpret(err(410, "arrete"), device, pub))
        assertEquals(Answer.Revoked("expire"), ShortCodes.interpret(err(410, "expire"), device, pub))
        assertEquals(Answer.Refused("trop_appareils"), ShortCodes.interpret(err(409, "trop_appareils"), device, pub))
        assertEquals(Answer.Refused("trop_essais"), ShortCodes.interpret(err(429, "trop_essais"), device, pub))
        assertEquals(Answer.Offline, ShortCodes.interpret(Response.NetworkError, device, pub))
        assertEquals(Answer.ServerError, ShortCodes.interpret(Response.Http(502, "<html>Bad gateway</html>"), device, pub))
        // « arrete » sans le bon code HTTP (proxy, portail Wi-Fi…) : pas un vrai arrêt.
        assertEquals(Answer.ServerError, ShortCodes.interpret(err(200, "arrete"), device, pub))
    }

    // ---------- Revérification quotidienne ----------

    @Test fun renewedTokenReplacesTheOldEnd() {
        val current = ShortCodes.verifyToken(token(), device, pub)!!
        val later = inAMonth + 30 * 86400
        val updated = ShortCodes.recheck(current, ok(token(fin = later)), pub)!!
        assertEquals(later * 1000, updated.endMs)
    }

    @Test fun stoppedOrExpiredOrUnknownEndsTheGift() {
        val current = ShortCodes.verifyToken(token(), device, pub)!!
        assertNull(ShortCodes.recheck(current, err(410, "arrete"), pub))
        assertNull(ShortCodes.recheck(current, err(410, "expire"), pub))
        assertNull(ShortCodes.recheck(current, err(404, "inconnu"), pub))
        // Box libérée dans la console : le serveur répond 409, l'accès cadeau s'arrête.
        assertNull(ShortCodes.recheck(current, err(409, "trop_appareils"), pub))
        // Pannes et réponses de service : rien ne change.
        for ((st, e) in listOf(400 to "requete", 405 to "methode", 503 to "indisponible"))
            assertSame(current, ShortCodes.recheck(current, err(st, e), pub))
    }

    @Test fun offlineOrServerDownChangesNothing() {
        val current = ShortCodes.verifyToken(token(), device, pub)!!
        assertSame(current, ShortCodes.recheck(current, Response.NetworkError, pub))
        assertSame(current, ShortCodes.recheck(current, Response.Http(500, "erreur"), pub))
        assertSame(current, ShortCodes.recheck(current, err(429, "trop_essais"), pub))
        assertSame(current, ShortCodes.recheck(current, err(404, "arrete"), pub))
        // Jeton faux ou pour un autre code : on garde l'ancien.
        val other = Ed25519PrivateKeyParameters(SecureRandom())
        assertSame(current, ShortCodes.recheck(current, ok(token(signer = other)), pub))
        assertSame(current, ShortCodes.recheck(current, ok(token(code = "ALF-AAAA-BBBB")), pub))
        // Hors ligne, il reste valable jusqu'à sa fin.
        assertTrue(current.isActive(now))
        assertFalse(current.isActive(inAMonth * 1000 + 1))
    }

    @Test fun requestBody() {
        val json = JSONObject(ShortCodes.requestBody("7K3Q9XMP", device))
        assertEquals("ALF-7K3Q-9XMP", json.getString("code"))
        assertEquals(device, json.getString("appareil"))
        assertNotNull(ShortCodes.decodeKey(b64(pub)))
    }
}
