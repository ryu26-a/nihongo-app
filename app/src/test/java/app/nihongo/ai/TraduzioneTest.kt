package app.nihongo.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TraduzioneTest {
    @Test
    fun domandaConContestoENumeri() {
        val d = TraduzioneEpisodio.domanda(listOf("おはよう。"), listOf("今日は早いね", "うん、駅で待ち合わせなの。"))
        assertTrue(d.contains("solo per il contesto"))
        assertTrue(d.contains("- おはよう。"))
        assertTrue(d.contains("Da tradurre (2 battute):"))
        assertTrue(d.contains("1. 今日は早いね\n2. うん、駅で待ち合わせなの。"))
        assertTrue(!TraduzioneEpisodio.domanda(emptyList(), listOf("はい")).contains("contesto"))
    }

    @Test
    fun rispostaGiustaSbagliataOSporca() {
        assertEquals(
            listOf("Sei mattiniero oggi", "Sì, ho un appuntamento alla stazione."),
            TraduzioneEpisodio.leggi("""{"t":["Sei mattiniero oggi","Sì, ho un appuntamento alla stazione."]}""", 2),
        )
        // con il recinto del codice e virgolette in piu': si pulisce
        assertEquals(
            listOf("Ciao", "Grazie"),
            TraduzioneEpisodio.leggi("```json\n{\"t\":[\"«Ciao»\",\" Grazie \"]}\n```", 2),
        )
        assertNull(TraduzioneEpisodio.leggi("""{"t":["solo una"]}""", 2))      // numero sbagliato
        assertNull(TraduzioneEpisodio.leggi("Non posso tradurre.", 1))          // niente JSON
        assertNull(TraduzioneEpisodio.leggi("""{"x":["a"]}""", 1))              // chiave sbagliata
    }
}
