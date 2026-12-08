package app.nihongo.ai

import app.nihongo.core.Lezioni
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ProfessoressaTest {
    @Test
    fun ilPromptContieneIlProgrammaDellaLezione() {
        val l = Lezioni.byId("presentarsi1")!!
        val p = Professoressa.systemPrompt(l, null, "Presentarsi", listOf("«Salutare secondo l'ora»: saluti fatti"), "QUADERNO DI PROVA")
        assertTrue(p.contains("Lezione 7 di ${Lezioni.TUTTE.size}"))
        assertTrue(p.contains("«Io sono Giuseppe: A は B です»"))
        assertTrue(p.contains("tappa del percorso: «Presentarsi»"))
        l.punti.forEachIndexed { i, punto -> assertTrue(p.contains("${i + 1}. $punto")) }
        assertTrue(p.contains("- «Salutare secondo l'ora»: saluti fatti"))
        assertTrue(p.trimEnd().endsWith("QUADERNO DI PROVA"))
        assertTrue(p.contains("[LAVAGNA]") && p.contains("[/LAVAGNA]"))
        // il prompt non cambia da un minuto all'altro: niente data e ora dentro (stanno nei messaggi dell'app)
        assertFalse(p.contains("Data e ora di Giuseppe"))
    }

    @Test
    fun lezioneLiberaSenzaLezioniPrecedenti() {
        val p = Professoressa.systemPrompt(null, "  il keigo  ", null, emptyList(), "Q")
        assertTrue(p.contains("Lezione libera: l'argomento l'ha scelto Giuseppe: «il keigo»."))
        assertTrue(p.contains("Prepara tu un programma di 3-5 punti"))
        assertTrue(p.contains("e' la sua prima lezione in classe"))
    }

    @Test
    fun lezioneSuUnEpisodio() {
        val ep = Professoressa.LezioneSuEpisodio("Frieren 1", listOf("行（い）くぞ！" to "Andiamo!", "ありがとう" to null), generati = true)
        val p = Professoressa.systemPrompt(null, null, null, emptyList(), "Q", ep)
        assertTrue(p.contains("Lezione su un episodio che Giuseppe ha guardato: «Frieren 1»."))
        assertTrue(p.contains("- 行（い）くぞ！ → Andiamo!\n"))
        assertTrue(p.contains("- ありがとう\n"))
        assertTrue(p.contains("possono avere errori"))
        assertFalse(p.contains("Lezione libera"))
        assertTrue(p.contains("COLLEGA TUTTO"))
    }

    @Test
    fun messaggiDellAppConDataEOra() {
        val sera = ZonedDateTime.of(2026, 12, 8, 19, 30, 0, 0, ZoneId.of("Europe/Rome"))
        val inizio = Professoressa.messaggioInizio(sera)
        assertTrue(inizio.startsWith(Professoressa.INIZIO))
        assertTrue(inizio.contains("martedì 8 dicembre 2026, ore 19:30"))
        assertTrue(inizio.contains("こんばんは"))
        assertTrue(Professoressa.messaggioApp(inizio))
        assertTrue(Professoressa.messaggioApp(Professoressa.messaggioRipresa(sera)))
        assertTrue(Professoressa.messaggioApp(Professoressa.messaggioChiusura()))
        assertFalse(Professoressa.messaggioApp("Non ho capito"))
    }

    @Test
    fun leggeIlRegistroDiClasse() {
        val r = Professoressa.leggiRegistro(
            "Bene!\nREGISTRO {\"fase\":\"Spiegazione\",\"punto\":2,\"risposta\":\"JA\",\"parole\":[{\"jp\":\"妻\",\"lettura\":\"つま\",\"it\":\"moglie\"},{\"jp\":\"\"}],\"errore\":\"manca です\",\"fine\":false,\"riassunto\":\"\"}"
        )
        assertNotNull(r)
        r!!
        assertEquals("spiegazione", r.fase)
        assertEquals(2, r.punto)
        assertEquals("ja", r.risposta)
        assertEquals(listOf(Triple("妻", "つま", "moglie")), r.parole)
        assertEquals("manca です", r.errore)
        assertFalse(r.fine)
        assertNull(r.riassunto)

        val fine = Professoressa.leggiRegistro("Ciao!\nREGISTRO {\"fase\":\"chiusura\",\"punto\":4,\"parole\":[],\"errore\":\"\",\"fine\":true,\"riassunto\":\"Fatti i saluti.\"}")!!
        assertTrue(fine.fine)
        assertNull(fine.risposta)
        assertEquals("Fatti i saluti.", fine.riassunto)
        assertNull(fine.errore)

        assertEquals("", Professoressa.leggiRegistro("REGISTRO {\"fase\":\"boh\"}")!!.fase)
        assertNull(Professoressa.leggiRegistro("niente registro"))
        assertNull(Professoressa.leggiRegistro("REGISTRO {rotto"))
    }

    @Test
    fun divideLaRispostaInBlocchiConLaLavagna() {
        val testo = """
            Oggi impariamo a presentarci.

            [LAVAGNA]
            私（わたし）はジュゼッペです。
            → Io sono Giuseppe.
            [/LAVAGNA]
            Prova tu: come ti presenti?
            REGISTRO {"fase":"spiegazione","punto":1,"parole":[],"errore":"","fine":false,"riassunto":""}
        """.trimIndent()
        val b = Parlato.blocchi(testo)
        assertEquals(3, b.size)
        assertEquals(Parlato.Blocco(false, listOf("Oggi impariamo a presentarci.")), b[0])
        assertEquals(Parlato.Blocco(true, listOf("私（わたし）はジュゼッペです。", "→ Io sono Giuseppe.")), b[1])
        assertEquals(Parlato.Blocco(false, listOf("Prova tu: come ti presenti?")), b[2])
    }

    @Test
    fun lavagnaSenzaChiusuraArrivaInFondo() {
        val b = Parlato.blocchi("Ecco:\n[lavagna]\nA は B です: A e' B")
        assertEquals(2, b.size)
        assertTrue(b[1].lavagna)
        assertEquals(listOf("A は B です: A e' B"), b[1].righe)
    }

    @Test
    fun furiganaSopraIKanji() {
        assertEquals(listOf("日本" to "にほん", "に" to null, "行" to "い", "きます。" to null), Parlato.rubyPezzi("日本（にほん）に行（い）きます。"))
        assertEquals(listOf("見" to "み", "せて" to null, "ください" to null), Parlato.rubyPezzi("見せて（みせて）ください"))
        assertEquals(listOf("お" to null, "辞儀" to "じぎ"), Parlato.rubyPezzi("お辞儀（じぎ）"))
        assertEquals(listOf("すみません" to null), Parlato.rubyPezzi("すみません"))
        // una parentesi di sola kana senza kanji prima resta testo
        assertEquals(listOf("（はい）" to null), Parlato.rubyPezzi("（はい）"))
    }

    @Test
    fun laVoceLeggeItalianoEGiapponeseAlleLoroVoci() {
        val testo = """
            Si dice così:
            [LAVAGNA]
            私（わたし）はイタリア人（じん）です。
            → Sono italiano.
            [/LAVAGNA]
            ✎ La particella は (wa) indica il tema.
            REGISTRO {"fase":"spiegazione"}
        """.trimIndent()
        assertEquals(
            listOf(
                "it" to "Si dice così:",
                "ja" to "私はイタリア人です。",
                "it" to "Sono italiano. La particella",
                "ja" to "は",
                "it" to "indica il tema.",
            ),
            Parlato.partiDaLeggere(testo),
        )
    }

    @Test
    fun laVoceLeggeUnaFraseAllaVolta() {
        assertEquals(
            listOf(
                "it" to "Bene.",
                "it" to "Ora proviamo insieme!",
                "ja" to "こんにちは。",
                "ja" to "元気ですか？",
                "ja" to "はい",
                "it" to "Il prezzo è 3.500 yen",
            ),
            Parlato.frasiDaLeggere(
                listOf(
                    "it" to "Bene. Ora proviamo insieme!",
                    "ja" to "こんにちは。元気ですか？\nはい",
                    "it" to "Il prezzo è 3.500 yen",
                    "ja" to "。、",
                )
            ),
        )
    }

    @Test
    fun laVoceSaltaIRomajiDopoIlGiapponese() {
        assertEquals(listOf("ja" to "こんにちは。"), Parlato.partiDaLeggere("こんにちは。(konnichiwa)"))
        assertEquals(listOf("ja" to "三時です。"), Parlato.partiDaLeggere("3時（さんじ）です。").map { it.first to it.second.replace("3", "三") })
    }
}
