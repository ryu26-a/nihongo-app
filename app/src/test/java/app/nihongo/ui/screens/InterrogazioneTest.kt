package app.nihongo.ui.screens

import app.nihongo.core.Cue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InterrogazioneTest {
    private fun battute(n: Int) = (0 until n).map { Cue(it * 1000L, it * 1000L + 900, "台詞$it") }

    @Test
    fun soloLeBattuteVisteFinQui() {
        val r = righeDaInterrogare(battute(100), emptyList(), 9)
        assertEquals(10, r.size)
        assertEquals("台詞9", r.last().first)
        assertNull(r.first().second)
    }

    @Test
    fun alMassimoLeUltime80() {
        val r = righeDaInterrogare(battute(300), emptyList(), 199)
        assertEquals(80, r.size)
        assertEquals("台詞120", r.first().first)
        assertEquals("台詞199", r.last().first)
    }

    @Test
    fun episodioInteroACampione() {
        val r = righeDaInterrogare(battute(240), emptyList(), null)
        assertEquals(80, r.size)
        assertEquals("台詞0", r.first().first)
    }

    @Test
    fun conLaTraduzione() {
        val tr = listOf(Cue(0, 900, "Battuta zero"))
        val r = righeDaInterrogare(battute(3), tr, null)
        assertEquals("Battuta zero", r.first().second)
    }
}
