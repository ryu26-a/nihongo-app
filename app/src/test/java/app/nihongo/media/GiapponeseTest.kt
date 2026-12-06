package app.nihongo.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kuromoji vero (stesso jar dell'app): divisione in parole, forme base, furigana sopra i soli kanji. */
class GiapponeseTest {
    @Test
    fun divideInParoleConLetture() {
        assertTrue("dizionario non caricato: ${Giapponese.errore}", Giapponese.prepara())
        val righe = Giapponese.analizza("今日は何を食べる？\nラーメンにしよう。")
        assertEquals(2, righe.size)
        val prima = righe[0]
        assertEquals("今日は何を食べる？", prima.joinToString("") { it.superficie })
        val taberu = prima.first { it.superficie == "食べる" }
        assertEquals("食べる", taberu.base)
        assertEquals("たべる", taberu.lettura)
        assertEquals("verbo", taberu.tipo)
        assertEquals(listOf("食" to "た", "べる" to null), taberu.pezzi)
        val wa = prima.first { it.superficie == "は" }
        assertEquals("particella", wa.tipo)
        val punto = prima.last()
        assertTrue("il punto interrogativo non deve essere toccabile", !punto.toccabile)
        val ramen = righe[1].first { it.superficie == "ラーメン" }
        assertEquals(listOf("ラーメン" to null), ramen.pezzi)
    }
}
