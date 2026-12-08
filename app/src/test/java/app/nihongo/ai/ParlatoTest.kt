package app.nihongo.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParlatoTest {
    @Test
    fun togliLeLettureTraParentesiDopoIKanji() {
        assertEquals("日本に行きます。", Parlato.pulisci("日本（にほん）に行（い）きます。"))
        assertEquals("見せてください。", Parlato.pulisci("見せて（みせて）ください。"))
        assertEquals("東京駅まで", Parlato.pulisci("東京駅（とうきょうえき）まで"))
        assertEquals("行きます", Parlato.pulisci("行きます（いきます）"))
    }

    @Test
    fun unaRispostaDEsempioTraParentesiResta() {
        assertEquals("（はい）", Parlato.pulisci("（はい）"))
    }

    @Test
    fun togliRomajiNoteEFormattazione() {
        assertEquals("こんにちは。", Parlato.pulisci("こんにちは。(konnichiwa)"))
        assertEquals("お茶をください", Parlato.pulisci("お茶（おちゃ）をください (ocha o kudasai)"))
        assertEquals("ジュゼッペさん、元気ですか？", Parlato.pulisci("ジュゼッペさん（Giuseppe）、元気（げんき）ですか？"))
        assertEquals("大事な話", Parlato.pulisci("**大事（だいじ）**な話"))
        assertEquals("私は学生です。", Parlato.pulisci("1. 私（わたし）は学生（がくせい）です。"))
        assertEquals("誰が来ますか？", Parlato.pulisci("- 誰（だれ）が来（き）ますか？"))
    }

    @Test
    fun leggeSoloLeRigheGiapponesi() {
        val messaggio = """
            こんばんは、ジュゼッペさん。
            → Buonasera Giuseppe.
            Ieri hai confuso は e が 3 volte su 5. Rispondimi:
            誰（だれ）が日本（にほん）に行（い）きますか？
            ✎ Ti ho chiesto chi va: la risposta prende が.
            REGISTRO {"esito":"nessuno","errore":"","parole":[],"nota":""}
        """.trimIndent()
        assertEquals("こんばんは、ジュゼッペさん。\n誰が日本に行きますか？", Parlato.testoParlato(messaggio))
    }

    @Test
    fun soloItalianoNienteDaLeggere() {
        assertEquals("", Parlato.testoParlato("Perfetto, Giuseppe. Domani ripassiamo.\n→ Niente da tradurre."))
    }

    @Test
    fun righeItaliane() {
        assertTrue(Parlato.rigaItaliana("Ieri hai confuso は e が 3 volte su 5."))
        assertFalse(Parlato.rigaItaliana("私は日本に行きます。"))
    }

    @Test
    fun messaggioVocaleETrascrizione() {
        val m = Parlato.messaggioVocale("  私は日本に行きます。 ")
        assertEquals("🎤 私は日本に行きます。", m)
        assertEquals("私は日本に行きます。", Parlato.trascrizione(m))
        assertNull(Parlato.trascrizione("私は日本に行きます。"))
        // con le altre trascrizioni possibili: a Misaki vanno tutte, nella bolla solo la prima
        val a = Parlato.messaggioVocale("日本に行きます", listOf("日本に行きます", "二本に行きます", " ", "日本に生きます", "いきます"))
        assertEquals("🎤 日本に行きます\n[forse: 二本に行きます | 日本に生きます]", a)
        assertEquals("日本に行きます", Parlato.trascrizione(a))
    }

    @Test
    fun giriDAscoltoInFila() {
        assertEquals(emptyList<String>(), Parlato.unisciGiri(emptyList()))
        assertEquals(listOf("日本に行きます", "二本に行きます"), Parlato.unisciGiri(listOf(listOf("日本に行きます", " 二本に行きます", ""))))
        assertEquals(
            listOf("来週 日本に行きます", "来週 二本に行きます"),
            Parlato.unisciGiri(listOf(listOf("来週"), listOf(), listOf("日本に行きます", "二本に行きます"))),
        )
    }

    @Test
    fun promptDiMisakiConLaVoce() {
        assertTrue(Misaki.systemPrompt("Q", voce = true).contains("MODALITA' VOCE ATTIVA: COLLOQUIO"))
        assertTrue(Misaki.systemPrompt("Q", voce = true).contains("non un dettato"))
        assertFalse(Misaki.systemPrompt("Q").contains("MODALITA' VOCE ATTIVA"))
        assertTrue(Misaki.systemPrompt("Q").contains("RISPOSTE A VOCE"))
        assertTrue(Misaki.systemPrompt("Q").contains("Sii flessibile"))
    }

    @Test
    fun nomiDelleVoci() {
        assertEquals("Voce HTM", Parlato.etichettaVoce("ja-jp-x-htm-local"))
        assertEquals("Voce STAR04", Parlato.etichettaVoce("ja-jp-x-star04-local"))
        assertEquals("Voce STAR04", Parlato.etichettaVoce("ja-jp-x-star04-network"))
        assertEquals("Predefinita", Parlato.etichettaVoce("ja-JP-language"))
        assertEquals("qualcosa-di-strano", Parlato.etichettaVoce("qualcosa-di-strano"))
    }
}
