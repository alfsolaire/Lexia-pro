package com.lexia.player

import com.lexia.player.player.swipeStep
import com.lexia.player.ui.screenFactor
import org.junit.Assert.assertEquals
import org.junit.Test

/** 1.21.0 : téléphone et tablette Android, au doigt. */
class TouchTest {
    @Test fun glisserChangeDeChaine() {
        assertEquals(1, swipeStep(-300f, 40f, 160f))
        assertEquals(-1, swipeStep(300f, -40f, 160f))
        assertEquals(0, swipeStep(-100f, 0f, 160f))
        assertEquals(0, swipeStep(-300f, 280f, 160f))
    }

    @Test fun lesTelesNeSontPasReduites() {
        assertEquals(1f, screenFactor(540)); assertEquals(1f, screenFactor(720)); assertEquals(1f, screenFactor(0))
        assertEquals(400 / 520f, screenFactor(400)); assertEquals(0.6f, screenFactor(200))
    }
}
