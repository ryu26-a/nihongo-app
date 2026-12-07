package app.nihongo.ai

import android.content.Context
import app.nihongo.core.JapaneseText
import app.nihongo.core.KanjiBase
import app.nihongo.core.KanjiCard
import app.nihongo.data.KanjiStore
import app.nihongo.data.SecureStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * Schede italiane dei kanji che non sono tra i 120 pratici: le prepara Claude una volta sola, poi restano
 * salvate sul telefono (KanjiStore).
 * - Jōyō: Claude parte dai dati del dizionario (KANJIDIC2 e JMdict). Le letture e le parole vengono da li':
 *   Claude sceglie le parole tra quelle date e scrive solo significato, traduzioni, pezzi, trucco e nota.
 * - Kanji fuori dai jōyō (dagli episodi): scheda completa da Claude, controllata.
 */
object SchedaKanji {
    class Errore(msg: String) : Exception(msg)

    private val sottofondo = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val blocchi = HashMap<String, Mutex>()
    private fun blocco(kanji: String): Mutex = synchronized(blocchi) { blocchi.getOrPut(kanji) { Mutex() } }

    private val PERSONA = """
Prepari schede di kanji in italiano per Giuseppe, italiano principiante che impara il giapponese per vivere in
Giappone con la famiglia (riconoscere e leggere, non scrivere).
""".trimIndent()

    private val SYSTEM_DIZIONARIO = PERSONA + "\n" + """
Ti do i dati del dizionario: letture, significati in inglese e un elenco numerato di parole con lettura e significato
inglese. Rispondi SOLO con un oggetto JSON su una riga, senza altro testo:
{"significato":"","parole":[{"n":1,"it":""}],"parti":"","trucco":"","nota":""}
Regole:
- significato: in italiano, breve (massimo 4 parole), il senso piu' comune, ricavato dai significati inglesi.
- parole: scegli da 2 a 4 parole DALL'ELENCO, le piu' utili nella vita reale, prima la piu' comune; per ognuna il
  numero (n) e il significato in italiano (it), breve. Non aggiungere parole che non sono nell'elenco.
- parti: i pezzi riconoscibili del kanji con il loro significato, es. "馬 cavallo · 尺 misura"; "" se non ce ne sono.
- trucco: una storiella originale in italiano di una o due frasi che leghi la forma al significato.
- nota: dove lo si incontra nella vita reale (cartelli, negozi, uffici, scuola, anime), una riga; "" se non serve.
""".trimIndent()

    private val SYSTEM_LIBERO = PERSONA + "\n" + """
Rispondi SOLO con un oggetto JSON su una riga, senza altro testo, con questi campi:
{"significato":"","on":[],"kun":[],"parole":[{"jp":"","lettura":"","it":""}],"parti":"","trucco":"","nota":""}
Regole:
- significato: in italiano, breve (massimo 4 parole), il senso piu' comune.
- on: letture on in katakana; kun: letture kun in hiragana con un punto prima dell'okurigana (es. た.べる).
  Solo le letture comuni (massimo 3 per tipo). Liste vuote se non ce ne sono.
- parole: da 2 a 4 parole utili nella vita reale che CONTENGONO il kanji, la piu' comune per prima;
  lettura in hiragana (katakana solo per le parti straniere); it = significato in italiano.
- parti: i pezzi riconoscibili con il loro significato, es. "馬 cavallo · 尺 misura"; "" se non ce ne sono.
- trucco: una storiella originale in italiano di una o due frasi che leghi la forma al significato.
- nota: dove lo si incontra nella vita reale o negli anime, una riga; "" se non c'e' niente di utile.
""".trimIndent()

    /** Prepara e salva la scheda (una sola chiamata alla volta per kanji). [esempi] = battute degli episodi. */
    suspend fun prepara(ctx: Context, kanji: String, esempi: List<String>): KanjiCard = blocco(kanji).withLock {
        KanjiStore.scheda(ctx, kanji)?.let { return@withLock it }
        val key = SecureStore.loadApiKey(ctx)
        if (key.isNullOrBlank()) throw Errore("Manca la chiave API di Claude: inseriscila nelle Impostazioni.")
        val base = KanjiStore.dati(ctx).base(kanji)
        val battute = esempi.map { it.replace('\n', ' ').trim() }.filter { it.isNotEmpty() }.distinct().take(3)
        val card = withContext(Dispatchers.IO) {
            if (base != null) {
                val testo = Claude.send(key, Claude.SONNET, SYSTEM_DIZIONARIO, listOf(Claude.Msg("user", domanda(base, battute))), maxTokens = 700)
                leggiConBase(base, testo)
            } else {
                val testo = Claude.send(key, Claude.SONNET, SYSTEM_LIBERO, listOf(Claude.Msg("user", domandaLibera(kanji, battute))), maxTokens = 800)
                leggi(kanji, testo)
            }
        } ?: throw Errore("La scheda di $kanji non è venuta bene: riprova.")
        KanjiStore.salvaScheda(ctx, card)
        card
    }

    /**
     * Prepara le schede che mancano, al massimo 4 alla volta. Quelle che non riescono si saltano.
     * [avanzamento] riceve (pronte, totale) dopo ognuna. Ritorna quante sono pronte.
     */
    suspend fun preparaMolte(ctx: Context, kanji: List<String>, avanzamento: (Int, Int) -> Unit = { _, _ -> }): Int {
        val mancanti = kanji.distinct().filter { KanjiStore.scheda(ctx, it) == null }
        if (mancanti.isEmpty()) return 0
        val fatte = AtomicInteger(0)
        val semaforo = Semaphore(4)
        coroutineScope {
            mancanti.map { k ->
                async(Dispatchers.IO) {
                    semaforo.withPermit {
                        val esempio = KanjiStore.conteggio?.esempio(k)?.testo
                        runCatching { prepara(ctx, k, listOfNotNull(esempio)) }
                    }
                    avanzamento(fatte.incrementAndGet(), mancanti.size)
                }
            }.awaitAll()
        }
        return mancanti.count { KanjiStore.scheda(ctx, it) != null }
    }

    /** In sottofondo, senza disturbare: le schede dei prossimi kanji, cosi' il ripasso parte subito anche senza internet. */
    fun preparaInAnticipo(ctx: Context, kanji: List<String>) {
        val app = ctx.applicationContext
        if (kanji.isEmpty() || SecureStore.loadApiKey(app).isNullOrBlank()) return
        if (kanji.all { KanjiStore.scheda(app, it) != null }) return
        sottofondo.launch { runCatching { preparaMolte(app, kanji) } }
    }

    private fun domanda(b: KanjiBase, battute: List<String>): String = buildString {
        append("Kanji: ").append(b.kanji).append('\n')
        append("Letture on: ").append(b.on.joinToString(" ").ifEmpty { "-" }).append('\n')
        append("Letture kun: ").append(b.kun.joinToString(" ").ifEmpty { "-" }).append('\n')
        append("Significati (inglese): ").append(b.significatiEn.joinToString("; ")).append('\n')
        append("Parole:\n")
        b.candidati.forEachIndexed { i, p -> append(i + 1).append(". ").append(p.jp).append("（").append(p.lettura).append("） ").append(p.it).append('\n') }
        if (battute.isNotEmpty()) {
            append("Battute degli anime di Giuseppe dove compare:\n")
            battute.forEach { append("- ").append(it).append('\n') }
        }
    }

    private fun domandaLibera(kanji: String, battute: List<String>): String = buildString {
        append("Kanji: ").append(kanji)
        if (battute.isNotEmpty()) {
            append("\nBattute degli anime di Giuseppe dove compare:\n")
            battute.forEach { append("- ").append(it).append('\n') }
        }
    }

    private fun json(testo: String): JSONObject? {
        val i = testo.indexOf('{')
        val j = testo.lastIndexOf('}')
        if (i < 0 || j <= i) return null
        return try {
            JSONObject(testo.substring(i, j + 1))
        } catch (e: Exception) {
            null
        }
    }

    /** Jōyō: letture e parole dal dizionario, testi italiani da Claude. Null se la risposta non va. */
    fun leggiConBase(b: KanjiBase, testo: String): KanjiCard? {
        val o = json(testo) ?: return null
        val significato = o.optString("significato").trim()
        if (significato.isEmpty()) return null
        val parole = mutableListOf<KanjiCard.Parola>()
        o.optJSONArray("parole")?.let { a ->
            for (i in 0 until a.length()) {
                val p = a.optJSONObject(i) ?: continue
                val c = b.candidati.getOrNull(p.optInt("n", 0) - 1) ?: continue
                val traduzione = p.optString("it").trim()
                if (traduzione.isEmpty() || parole.any { w -> w.jp == c.jp && w.lettura == c.lettura }) continue
                parole.add(KanjiCard.Parola(c.jp, c.lettura, traduzione))
            }
        }
        return KanjiCard(b.kanji, significato, b.on, b.kun, parole.take(4),
            o.optString("parti").trim(), o.optString("trucco").trim(), o.optString("nota").trim(), b.gruppo)
    }

    /** Kanji fuori dai jōyō: legge e controlla la scheda completa di Claude; null se non va. */
    fun leggi(kanji: String, testo: String): KanjiCard? {
        val o = json(testo) ?: return null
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
