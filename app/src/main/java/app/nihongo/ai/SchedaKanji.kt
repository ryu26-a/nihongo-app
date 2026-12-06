package app.nihongo.ai

import android.content.Context
import app.nihongo.core.JapaneseText
import app.nihongo.core.KanjiCard
import app.nihongo.data.KanjiStore
import app.nihongo.data.SecureStore
import org.json.JSONObject

/**
 * Schede dei kanji degli episodi che non sono tra i 120 pratici: le prepara Claude una volta sola,
 * poi restano salvate sul telefono (KanjiStore). Da chiamare fuori dal thread principale.
 */
object SchedaKanji {
    class Errore(msg: String) : Exception(msg)

    private val SYSTEM = """
Prepari schede di kanji per Giuseppe, italiano principiante che impara il giapponese per vivere in Giappone
con la famiglia. Rispondi SOLO con un oggetto JSON su una riga, senza altro testo, con questi campi:
{"significato":"","on":[],"kun":[],"parole":[{"jp":"","lettura":"","it":""}],"parti":"","trucco":"","nota":""}
Regole:
- significato: in italiano, breve (massimo 4 parole), il senso piu' comune.
- on: letture on in katakana; kun: letture kun in hiragana con un punto prima dell'okurigana (es. た.べる).
  Solo le letture comuni (massimo 3 per tipo). Liste vuote se non ce ne sono.
- parole: da 2 a 4 parole utili nella vita reale che CONTENGONO il kanji, la piu' comune per prima;
  lettura in hiragana (katakana solo per le parti straniere); it = significato in italiano.
- parti: i pezzi riconoscibili con il loro significato, es. "馬 cavallo · 尺 misura"; stringa vuota se non ce ne sono.
- trucco: una storiella originale in italiano di una o due frasi che leghi la forma al significato.
- nota: dove lo si incontra nella vita reale o negli anime, una riga; stringa vuota se non c'e' niente di utile.
""".trimIndent()

    /** Prepara e salva la scheda. [esempi] = battute degli episodi dove compare il kanji. */
    fun prepara(ctx: Context, kanji: String, esempi: List<String>): KanjiCard {
        KanjiStore.scheda(ctx, kanji)?.let { return it }
        val key = SecureStore.loadApiKey(ctx)
        if (key.isNullOrBlank()) throw Errore("Manca la chiave API di Claude: inseriscila nelle Impostazioni.")
        val domanda = buildString {
            append("Kanji: ").append(kanji)
            val buone = esempi.map { it.replace('\n', ' ').trim() }.filter { it.isNotEmpty() }.distinct().take(3)
            if (buone.isNotEmpty()) {
                append("\nBattute degli anime di Giuseppe dove compare:\n")
                buone.forEach { append("- ").append(it).append('\n') }
            }
        }
        val testo = Claude.send(key, Claude.SONNET, SYSTEM, listOf(Claude.Msg("user", domanda)), maxTokens = 800)
        val card = leggi(kanji, testo) ?: throw Errore("La scheda di $kanji non è venuta bene: riprova.")
        KanjiStore.salvaScheda(ctx, card)
        return card
    }

    /** Legge e controlla la risposta di Claude; null se non va. */
    fun leggi(kanji: String, testo: String): KanjiCard? {
        val i = testo.indexOf('{')
        val j = testo.lastIndexOf('}')
        if (i < 0 || j <= i) return null
        val o = try {
            JSONObject(testo.substring(i, j + 1))
        } catch (e: Exception) {
            return null
        }
        val grezza = KanjiStore.schedaDaJson(kanji, o) ?: return null
        val on = grezza.on.filter { r -> r.all { JapaneseText.isKatakana(it) } }
        val kun = grezza.kun.filter { r -> r.all { JapaneseText.isHiragana(it) || it == '.' || it == '-' } }
        val parole = grezza.parole.filter { p ->
            p.jp.contains(kanji) && p.lettura.isNotEmpty() && p.lettura.all { JapaneseText.isKana(it) || it == 'ー' }
        }
        if (on.isEmpty() && kun.isEmpty()) return null
        return KanjiCard(kanji, grezza.significato, on, kun, parole, grezza.parti, grezza.trucco, grezza.nota, "")
    }
}
