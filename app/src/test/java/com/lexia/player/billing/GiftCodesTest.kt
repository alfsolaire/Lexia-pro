package com.lexia.player.billing

import com.lexia.player.billing.GiftCodes.Parse
import com.lexia.player.billing.GiftCodes.Type
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import java.util.Calendar
import java.util.TimeZone

class GiftCodesTest {
    private val key = Ed25519PrivateKeyParameters(SecureRandom())
    private val pub = key.generatePublicKey().encoded

    private fun sign(message: ByteArray): ByteArray {
        val s = Ed25519Signer()
        s.init(true, key)
        s.update(message, 0, message.size)
        return s.generateSignature()
    }

    private fun code(type: Type = Type.YEAR, renewable: Boolean = false, id: Int = 12345) =
        GiftCodes.build(type, renewable, 1000, id, ::sign)

    private fun ok(input: String, k: ByteArray = pub): GiftCodes.Code {
        val p = GiftCodes.parse(input, k)
        assertTrue("attendu Ok, obtenu $p", p is Parse.Ok)
        return (p as Parse.Ok).code
    }

    private fun utc(y: Int, m: Int, d: Int): Long = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(y, m - 1, d)
    }.timeInMillis

    // ---------- Format et signature ----------

    @Test fun validCodeRoundTrip() {
        val c = ok(code(Type.QUARTER, renewable = true, id = 0xABCDE))
        assertEquals(Type.QUARTER, c.type)
        assertTrue(c.renewable)
        assertEquals(1000, c.issuedDay)
        assertEquals(GiftCodes.idString(0xABCDE), c.id)
    }

    @Test fun allTypes() {
        for (t in Type.entries) assertEquals(t, ok(code(t)).type)
    }

    @Test fun formatHasPrefixAndGroupsOfFive() {
        val c = code()
        assertTrue(c.startsWith("ALF-"))
        val groups = c.removePrefix("ALF-").split("-")
        assertEquals(23, groups.size)
        assertTrue(groups.all { it.length == 5 })
        assertTrue(c.none { it in "01IO" })
    }

    @Test fun inputWithSpacesLowercaseAndWithoutDashes() {
        val c = code()
        ok(c.lowercase())
        ok(c.replace("-", " "))
        ok(c.replace("-", ""))
        ok(c.removePrefix("ALF-"))
        ok("  " + c.replace("-", "  -  ").lowercase() + "\n")
    }

    @Test fun alteredSignatureIsRejected() {
        val n = GiftCodes.normalize(code())
        // On change un caractère au milieu de la signature : le contrôle le voit (faute de frappe).
        val i = 60
        val swapped = n.substring(0, i) + (if (n[i] == 'A') 'B' else 'A') + n.substring(i + 1)
        val r = GiftCodes.parse(swapped, pub)
        assertTrue(r is Parse.Typo || r is Parse.Forged)
    }

    @Test fun forgedCodeWithValidChecksumIsRejected() {
        // Signé par une autre clé : le contrôle est juste, la signature non.
        val other = Ed25519PrivateKeyParameters(SecureRandom())
        val forged = GiftCodes.build(Type.LIFETIME, false, 1000, 1) { m ->
            Ed25519Signer().run { init(true, other); update(m, 0, m.size); generateSignature() }
        }
        assertEquals(Parse.Forged, GiftCodes.parse(forged, pub))
    }

    @Test fun lengthAndCharacterErrors() {
        val n = GiftCodes.normalize(code())
        assertTrue(GiftCodes.parse(n.dropLast(1), pub) is Parse.WrongLength)
        assertTrue(GiftCodes.parse(n + "A", pub) is Parse.WrongLength)
        assertEquals(Parse.BadChar('0'), GiftCodes.parse("0" + n.drop(1), pub))
        assertEquals(Parse.BadChar('I'), GiftCodes.parse(n.dropLast(1) + "i", pub))
    }

    /** Codes produits par outils/code-cadeau.mjs (clé de test) : même format des deux côtés. */
    @Test fun codesFromTheMacGenerator() {
        val testKey = hex("03a9fd90e0a7ac07eb56a713e8420d11f6b34fce5d0942ad97481ee1e0bb4cc7")
        val a = ok(
            "ALF-7J45U-PRV3Q-YQXT4-5LY8F-SD9WH-ZTZXU-GMLCN-AKV49-T9LEW-P3E6S-YC6CU-M6688-D68QX-RWNFD-6X49X-XW993-" +
                "KRR6A-VC6SN-474HX-FXN23-VPF79-URUXW-SG3DQ",
            testKey,
        )
        assertEquals(Type.YEAR, a.type)
        assertTrue(a.renewable)
        assertEquals("7FYSF", a.id)
        val t = ok(
            "alf-9245v-qtjtp-j948e-ewka3-ru63v-bexan-tj2vy-hcaph-zgz39-nhthz-c3hm9-rq6tw-b7gqw-s5ups-aymb6-mbwpx-" +
                "kzrw4-lvlgc-9p4gs-ebket-v5efs-bvbd7-j6n93",
            testKey,
        )
        assertEquals(Type.QUARTER, t.type)
        assertFalse(t.renewable)
        assertEquals("FQE8F", t.id)
        // Avec la clé de production, ces codes de test sont refusés.
        assertEquals(Parse.Forged, GiftCodes.parse(a.normalized))
    }

    // ---------- Durées ----------

    @Test fun nonRenewableExpiresAfterOnePeriod() {
        val start = utc(2026, 1, 31)
        val month = GiftCodes.State(ok(code(Type.MONTH)), start)
        assertEquals(utc(2026, 2, 28), GiftCodes.expiry(month, start))
        assertTrue(GiftCodes.isActive(month, utc(2026, 2, 27)))
        assertFalse(GiftCodes.isActive(month, utc(2026, 3, 1)))

        val quarter = GiftCodes.State(ok(code(Type.QUARTER)), utc(2026, 1, 15))
        assertEquals(utc(2026, 4, 15), GiftCodes.expiry(quarter, utc(2026, 2, 1)))

        val year = GiftCodes.State(ok(code(Type.YEAR)), utc(2026, 3, 10))
        assertEquals(utc(2027, 3, 10), GiftCodes.expiry(year, utc(2026, 6, 1)))
        assertFalse(GiftCodes.isActive(year, utc(2027, 3, 11)))
    }

    @Test fun lifetimeNeverExpires() {
        val s = GiftCodes.State(ok(code(Type.LIFETIME)), utc(2026, 1, 1))
        assertEquals(Long.MAX_VALUE, GiftCodes.expiry(s, utc(2090, 1, 1)))
        assertTrue(GiftCodes.isActive(s, utc(2090, 1, 1)))
    }

    @Test fun renewableRollsOverByItself() {
        val s = GiftCodes.State(ok(code(Type.MONTH, renewable = true)), utc(2026, 1, 10))
        assertEquals(utc(2026, 2, 10), GiftCodes.expiry(s, utc(2026, 1, 20)))
        assertEquals(utc(2026, 6, 10), GiftCodes.expiry(s, utc(2026, 5, 10)))
        assertTrue(GiftCodes.isActive(s, utc(2030, 1, 1)))
        assertTrue(GiftCodes.renewsAutomatically(s))
    }

    // ---------- Arrêt ----------

    @Test fun stoppedRenewableEndsAtEndOfCurrentPeriod() {
        val c = ok(code(Type.YEAR, renewable = true, id = 777))
        val s = GiftCodes.State(c, utc(2026, 3, 1))
        val now = utc(2027, 8, 15) // 2e période : 01/03/2027 → 01/03/2028
        val stopped = GiftCodes.applyStopList(s, setOf(c.id), now)
        assertEquals(utc(2028, 3, 1), stopped.stoppedAt)
        assertTrue(GiftCodes.isActive(stopped, utc(2028, 2, 28)))
        assertFalse(GiftCodes.isActive(stopped, utc(2028, 3, 2)))
        assertFalse(GiftCodes.renewsAutomatically(stopped))
        // Une fois fixée, la fin ne bouge plus (même liste relue plus tard).
        assertEquals(stopped, GiftCodes.applyStopList(stopped, setOf(c.id), utc(2028, 1, 1)))
    }

    @Test fun stopListIgnoresOtherIdsAndNonRenewable() {
        val r = GiftCodes.State(ok(code(Type.MONTH, renewable = true, id = 1)), utc(2026, 1, 1))
        assertEquals(r, GiftCodes.applyStopList(r, setOf("ZZZZZ"), utc(2026, 5, 1)))
        val once = GiftCodes.State(ok(code(Type.MONTH, renewable = false, id = 2)), utc(2026, 1, 1))
        assertEquals(once, GiftCodes.applyStopList(once, setOf(once.code.id), utc(2026, 1, 5)))
    }

    @Test fun stoppedLifetimeEndsNow() {
        val c = ok(code(Type.LIFETIME, id = 9))
        val s = GiftCodes.applyStopList(GiftCodes.State(c, utc(2026, 1, 1)), setOf(c.id), utc(2026, 6, 1))
        assertFalse(GiftCodes.isActive(s, utc(2026, 6, 2)))
    }

    @Test fun parseStopList() {
        assertEquals(setOf("ABCDE", "7FYSF"), GiftCodes.parseStopList("""{"arretes": ["ABCDE", "7FYSF"], "maj": "x"}"""))
        assertEquals(emptySet<String>(), GiftCodes.parseStopList("""{"arretes": []}"""))
        assertEquals(emptySet<String>(), GiftCodes.parseStopList("<html>Not Found</html>"))
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
}
