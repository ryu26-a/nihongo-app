package app.nihongo.ai

import android.content.Context
import app.nihongo.core.Cue
import app.nihongo.data.Libreria
import app.nihongo.data.SecureStore
import app.nihongo.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * Traduzione in italiano dei sottotitoli giapponesi di un episodio, fatta da Claude: serve quando il file non ha
 * sottotitoli italiani o inglesi (per esempio dopo averli generati dall'audio). Le battute vanno a blocchi, in ordine,
 * con qualche battuta prima come contesto; ogni traduzione prende i tempi della sua battuta giapponese.
 */
object TraduzioneEpisodio {
    private const val BLOCCO = 40
    private const val CONTESTO = 4
    private const val INSIEME = 3

    class Errore(messaggio: String) : Exception(messaggio)

    /** Come viene salvata la traduzione nella libreria (si vede nella scheda dell'episodio). */
    const val DESCRIZIONE = "italiano, tradotta da Claude"

    private val SYSTEM = """
Traduci in italiano le battute dei sottotitoli giapponesi di un episodio (di solito un anime). Le battute sono
numerate e in ordine; a volte una frase e' divisa in piu' battute, dove chi parla fa una pausa.
- Italiano naturale e parlato, come un buon sottotitolo: breve, fedele al senso e al tono (informale se lo e').
- Una traduzione per ogni battuta, nello stesso ordine e con lo stesso numero di battute. Se una battuta e' il pezzo
  di una frase, traduci quel pezzo in modo che, letto di seguito agli altri, suoni bene.
- I sottotitoli possono essere stati scritti da un riconoscimento vocale e contenere errori: traduci il senso piu'
  probabile. Una battuta senza senso traducila alla lettera, senza inventare.
- Nomi propri: lasciali come sono (in romaji se sono scritti in kana).
- Rispondi SOLO con un oggetto JSON su una riga: {"t":["traduzione 1","traduzione 2",...]}
""".trimIndent()

    /** Il messaggio per un blocco: qualche battuta prima, solo per il contesto, poi quelle da tradurre, numerate. */
    fun domanda(contesto: List<String>, righe: List<String>): String = buildString {
        if (contesto.isNotEmpty()) {
            append("Battute appena prima (solo per il contesto, non tradurle):\n")
            contesto.forEach { append("- ").append(it).append('\n') }
            append('\n')
        }
        append("Da tradurre (").append(righe.size).append(" battute):\n")
        righe.forEachIndexed { i, r -> append(i + 1).append(". ").append(r).append('\n') }
    }

    /** Le traduzioni nella risposta di Claude, solo se sono esattamente [n]; altrimenti null (si riprova). */
    fun leggi(testo: String, n: Int): List<String>? {
        val a = testo.indexOf('{')
        val b = testo.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        val arr = runCatching { JSONObject(testo.substring(a, b + 1)).getJSONArray("t") }.getOrNull() ?: return null
        if (arr.length() != n) return null
        return (0 until arr.length()).map { i ->
            arr.optString(i).trim().removeSurrounding("«", "»").removeSurrounding("\"").trim()
        }
    }

    /**
     * Traduce tutte le battute giapponesi dell'episodio e le salva come sua traduzione. [avanzamento] riceve 0..1.
     * Restituisce quante battute ha tradotto. Lavoro di rete: fuori dal thread principale.
     */
    suspend fun traduci(ctx: Context, id: String, avanzamento: (Float) -> Unit = {}): Int {
        val key = SecureStore.loadApiKey(ctx)
        if (key.isNullOrBlank()) throw Errore("Manca la chiave API di Claude: inseriscila nelle Impostazioni.")
        val ja = Libreria.battute(ctx, id, "ja")
        if (ja.isEmpty()) throw Errore("Non ci sono sottotitoli giapponesi da tradurre.")
        val testi = ja.map { it.text.replace('\n', ' ').trim() }
        val blocchi = testi.indices.chunked(BLOCCO)
        val risultati = arrayOfNulls<List<String>>(blocchi.size)
        val fatti = AtomicInteger(0)
        val modello = Settings.senseiModel(ctx)
        val semaforo = Semaphore(INSIEME)
        avanzamento(0f)
        coroutineScope {
            blocchi.mapIndexed { k, indici ->
                async(Dispatchers.IO) {
                    semaforo.withPermit {
                        val primo = indici.first()
                        val contesto = testi.subList(maxOf(0, primo - CONTESTO), primo)
                        risultati[k] = blocco(key, modello, contesto, indici.map { testi[it] })
                    }
                    avanzamento(fatti.incrementAndGet().toFloat() / blocchi.size)
                }
            }.awaitAll()
        }
        val tradotte = risultati.flatMap { it ?: throw Errore("La traduzione non è venuta bene: riprova.") }
        if (tradotte.size != ja.size) throw Errore("La traduzione non è venuta bene: riprova.")
        Libreria.salvaBattute(ctx, id, "tr", ja.mapIndexed { i, c -> Cue(c.start, c.end, tradotte[i]) })
        Libreria.trova(ctx, id)?.let { Libreria.aggiorna(ctx, it.copy(traduzione = DESCRIZIONE)) }
        return ja.size
    }

    /** Un blocco. Se Claude non rende il numero giusto di righe si riprova, poi lo si divide a meta' (fino a 5). */
    private fun blocco(key: String, modello: String, contesto: List<String>, righe: List<String>): List<String> {
        repeat(2) {
            val testo = Claude.send(key, modello, SYSTEM, listOf(Claude.Msg("user", domanda(contesto, righe))), maxTokens = 4000)
            leggi(testo, righe.size)?.let { return it }
        }
        if (righe.size <= 5) throw Errore("La traduzione non è venuta bene: riprova.")
        val meta = righe.size / 2
        val prima = blocco(key, modello, contesto, righe.subList(0, meta))
        val dopo = blocco(key, modello, (contesto + righe.subList(0, meta)).takeLast(CONTESTO), righe.subList(meta, righe.size))
        return prima + dopo
    }
}
