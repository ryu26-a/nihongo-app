package app.nihongo.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.nihongo.core.KanjiCard
import app.nihongo.core.KanjiCount
import app.nihongo.core.KanjiData
import app.nihongo.core.KanjiSrs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.ZoneId

/**
 * I kanji di Giuseppe: i 120 pratici e gli altri 2016 jōyō (da assets), le schede italiane preparate da Claude
 * per i jōyō e per i kanji degli episodi (files/kanji_schede.json) e i progressi del ripasso dilazionato
 * (files/kanji.json).
 * Si usa dal thread principale (le schede di Claude si salvano anche da un altro thread, per questo
 * quelle funzioni sono sincronizzate); [versione] cambia a ogni modifica, cosi' le schermate si ridisegnano.
 */
object KanjiStore {
    /** Nuovi kanji al giorno (Impostazioni; scelta di Giuseppe: 10, circa 900 prima del viaggio di marzo). */
    fun nuoviAlGiorno(ctx: Context): Int = Settings.kanjiAlGiorno(ctx).coerceIn(1, 50)

    /** Dai kanji degli episodi entrano per primi (dopo i pratici) quelli sentiti almeno tante volte. */
    private const val MIN_VOLTE_EPISODI = 3

    private var dati: KanjiData? = null
    private val stati = HashMap<String, KanjiSrs.Stato>()
    private val schede = LinkedHashMap<String, KanjiCard>()
    private var caricato = false
    private var nuoviGiorno = ""
    private var nuoviFatti = 0
    private var nuoviExtra = 0

    var versione by mutableIntStateOf(0)
        private set

    /** Kanji contati nei sottotitoli degli episodi caricati (null finche' non e' pronto). */
    var conteggio by mutableStateOf<KanjiCount?>(null)
        private set

    val zona: ZoneId get() = ZoneId.systemDefault()

    @Synchronized
    fun dati(ctx: Context): KanjiData {
        dati?.let { return it }
        val a = ctx.applicationContext.assets
        val p = a.open("kanji/pratici.tsv").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val c = a.open("kanji/cartelli.tsv").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val j = a.open("kanji/joyo.tsv").bufferedReader(Charsets.UTF_8).use { it.readText() }
        return KanjiData.parse(p, c, j).also { dati = it }
    }

    private fun file(ctx: Context) = File(ctx.filesDir, "kanji.json")
    private fun fileSchede(ctx: Context) = File(ctx.filesDir, "kanji_schede.json")

    @Synchronized
    fun carica(ctx: Context) {
        if (caricato) return
        caricato = true
        dati(ctx)
        try {
            val f = file(ctx)
            if (f.exists()) {
                val o = JSONObject(f.readText(Charsets.UTF_8))
                val st = o.optJSONObject("stato") ?: JSONObject()
                for (k in st.keys()) {
                    val s = st.getJSONObject(k)
                    stati[k] = KanjiSrs.Stato(s.optInt("l"), s.optLong("p"), s.optInt("g"), s.optInt("s"), s.optLong("u"))
                }
                o.optJSONObject("nuovi")?.let {
                    nuoviGiorno = it.optString("giorno")
                    nuoviFatti = it.optInt("fatti")
                    nuoviExtra = it.optInt("extra")
                }
            }
        } catch (e: Exception) {
            // file rovinato: si tiene da parte e si riparte
            runCatching { file(ctx).renameTo(File(ctx.filesDir, "kanji_rovinato_${System.currentTimeMillis()}.json")) }
            stati.clear()
        }
        try {
            val f = fileSchede(ctx)
            if (f.exists()) {
                val o = JSONObject(f.readText(Charsets.UTF_8))
                for (k in o.keys()) schedaDaJson(k, o.getJSONObject(k))?.let { schede[k] = it }
            }
        } catch (e: Exception) {
            schede.clear()
        }
        versione++
    }

    private fun salva(ctx: Context) {
        val st = JSONObject()
        for ((k, s) in stati) {
            st.put(k, JSONObject().put("l", s.livello).put("p", s.prossimo).put("g", s.giuste).put("s", s.sbagliate).put("u", s.ultimo))
        }
        val o = JSONObject()
            .put("stato", st)
            .put("nuovi", JSONObject().put("giorno", nuoviGiorno).put("fatti", nuoviFatti).put("extra", nuoviExtra))
        scriviSicuro(file(ctx), o.toString())
        versione++
    }

    private fun scriviSicuro(f: File, testo: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(testo, Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(testo, Charsets.UTF_8)
            tmp.delete()
        }
    }

    // --- Schede ---

    /** La scheda di un kanji: pratico, oppure preparata da Claude e salvata; null se ancora da preparare. */
    @Synchronized
    fun scheda(ctx: Context, kanji: String): KanjiCard? {
        carica(ctx)
        return dati(ctx).scheda(kanji) ?: schede[kanji]
    }

    @Synchronized
    fun salvaScheda(ctx: Context, card: KanjiCard) {
        carica(ctx)
        schede[card.kanji] = card
        val o = JSONObject()
        for ((k, c) in schede) o.put(k, schedaInJson(c))
        scriviSicuro(fileSchede(ctx), o.toString())
        versione++
    }

    /** Tutte le schede note: per le risposte sbagliate delle domande. */
    @Synchronized
    fun tutteLeSchede(ctx: Context): List<KanjiCard> {
        carica(ctx)
        return dati(ctx).inOrdine() + schede.values.filter { !dati(ctx).pratico(it.kanji) }
    }

    fun schedaInJson(c: KanjiCard): JSONObject {
        val parole = JSONArray()
        c.parole.forEach { parole.put(JSONObject().put("jp", it.jp).put("lettura", it.lettura).put("it", it.it)) }
        return JSONObject()
            .put("significato", c.significato)
            .put("on", JSONArray(c.on))
            .put("kun", JSONArray(c.kun))
            .put("parole", parole)
            .put("parti", c.parti)
            .put("trucco", c.trucco)
            .put("nota", c.nota)
            .put("gruppo", c.gruppo)
    }

    fun schedaDaJson(kanji: String, o: JSONObject): KanjiCard? {
        val significato = o.optString("significato").trim()
        if (significato.isEmpty()) return null
        fun lista(nome: String): List<String> {
            val a = o.optJSONArray(nome) ?: return emptyList()
            return (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }
        }
        val parole = mutableListOf<KanjiCard.Parola>()
        o.optJSONArray("parole")?.let { a ->
            for (i in 0 until a.length()) {
                val p = a.optJSONObject(i) ?: continue
                val jp = p.optString("jp").trim()
                val lettura = p.optString("lettura").trim()
                if (jp.isNotEmpty() && lettura.isNotEmpty()) parole.add(KanjiCard.Parola(jp, lettura, p.optString("it").trim()))
            }
        }
        return KanjiCard(kanji, significato, lista("on"), lista("kun"), parole,
            o.optString("parti").trim(), o.optString("trucco").trim(), o.optString("nota").trim(), o.optString("gruppo").trim())
    }

    // --- Progressi ---

    fun stato(kanji: String): KanjiSrs.Stato? = stati[kanji]

    /** "nuovo", "ripasso" o "imparato". */
    fun etichetta(kanji: String): String = KanjiSrs.etichetta(stati[kanji])

    /**
     * Per Misaki in classe: quanti kanji sono nel percorso, quanti sono imparati e gli ultimi studiati (dal piu'
     * recente), con il significato quando la scheda c'e'.
     */
    fun perClasse(ctx: Context, quanti: Int = 15): Triple<Int, Int, List<String>> {
        carica(ctx)
        val imparati = stati.values.count { KanjiSrs.etichetta(it) == "imparato" }
        val recenti = stati.entries
            .sortedByDescending { it.value.ultimo }
            .take(quanti)
            .map { (k, _) -> scheda(ctx, k)?.significato?.takeIf { it.isNotBlank() }?.let { "$k ($it)" } ?: k }
        return Triple(stati.size, imparati, recenti)
    }

    private fun oggi(): String = KanjiSrs.giornoDi(System.currentTimeMillis(), zona).toString()

    private fun allineaGiorno() {
        val g = oggi()
        if (g != nuoviGiorno) {
            nuoviGiorno = g
            nuoviFatti = 0
            nuoviExtra = 0
        }
    }

    /** Presentato per la prima volta in un ripasso: entra nel percorso e conta tra i nuovi di oggi. */
    fun presenta(ctx: Context, kanji: String) {
        carica(ctx)
        if (stati.containsKey(kanji)) return
        allineaGiorno()
        stati[kanji] = KanjiSrs.nuovo(System.currentTimeMillis())
        nuoviFatti++
        salva(ctx)
    }

    /** Aggiunto a mano (dalla scheda o dal player): da ripassare subito, non conta tra i nuovi del giorno. */
    fun aggiungi(ctx: Context, kanji: String) {
        carica(ctx)
        if (stati.containsKey(kanji)) return
        stati[kanji] = KanjiSrs.nuovo(System.currentTimeMillis())
        salva(ctx)
    }

    fun risposta(ctx: Context, kanji: String, giusta: Boolean) {
        carica(ctx)
        stati[kanji] = KanjiSrs.risposta(stati[kanji], giusta, System.currentTimeMillis(), zona)
        salva(ctx)
    }

    fun loSoGia(ctx: Context, kanji: String) {
        carica(ctx)
        stati[kanji] = KanjiSrs.loSoGia(stati[kanji], System.currentTimeMillis(), zona)
        salva(ctx)
    }

    /** Altri nuovi oltre a quelli di oggi (tasto "Altri N nuovi"). */
    fun altriNuovi(ctx: Context, quanti: Int = nuoviAlGiorno(ctx)) {
        carica(ctx)
        allineaGiorno()
        nuoviExtra += quanti
        salva(ctx)
    }

    fun daRipassare(ctx: Context): List<String> {
        carica(ctx)
        return KanjiSrs.daFare(stati, System.currentTimeMillis())
    }

    fun nuoviConcessi(ctx: Context): Int {
        carica(ctx)
        allineaGiorno()
        return (nuoviAlGiorno(ctx) + nuoviExtra - nuoviFatti).coerceAtLeast(0)
    }

    /**
     * I prossimi nuovi da presentare (scelta di Giuseppe: prima i pratici, poi quelli dei suoi episodi):
     * 1) i 120 pratici nell'ordine dei gruppi; 2) i kanji sentiti almeno 3 volte negli episodi, dal piu' frequente;
     * 3) gli altri jōyō in ordine di frequenza. Le schede che mancano le prepara Claude (il ripasso, o in anticipo).
     */
    fun prossimiNuovi(ctx: Context, quanti: Int): List<String> {
        carica(ctx)
        if (quanti <= 0) return emptyList()
        val d = dati(ctx)
        val out = LinkedHashSet<String>()
        for (c in d.inOrdine()) {
            if (out.size >= quanti) return out.toList()
            if (!stati.containsKey(c.kanji)) out.add(c.kanji)
        }
        val cont = conteggio
        if (cont != null) {
            for (k in kanjiDegliEpisodi(ctx, 300)) {
                if (out.size >= quanti) return out.toList()
                if (cont.conta(k) < MIN_VOLTE_EPISODI) break
                if (!stati.containsKey(k)) out.add(k)
            }
        }
        for (k in d.ordine()) {
            if (out.size >= quanti) break
            if (!stati.containsKey(k)) out.add(k)
        }
        return out.toList()
    }

    fun praticiFiniti(ctx: Context): Boolean = dati(ctx).inOrdine().all { stati.containsKey(it.kanji) }

    /** I kanji degli episodi piu' frequenti che non sono tra i pratici. */
    fun kanjiDegliEpisodi(ctx: Context, quanti: Int): List<String> {
        val c = conteggio ?: return emptyList()
        val pratici = dati(ctx).inOrdine().map { it.kanji }.toHashSet()
        return c.piuFrequenti(quanti, pratici)
    }

    fun imparati(kanji: Collection<String>): Int = kanji.count { (stati[it]?.livello ?: -1) >= KanjiSrs.IMPARATO }

    /** Conta i kanji nei sottotitoli giapponesi di tutti gli episodi (da chiamare fuori dal thread principale). */
    fun contaNegliEpisodi(ctx: Context): KanjiCount {
        val c = KanjiCount()
        for (ep in Libreria.carica(ctx)) {
            val cues = Libreria.battute(ctx, ep.id, "ja")
            if (cues.isNotEmpty()) c.aggiungi(ep.id, cues)
        }
        return c
    }

    fun impostaConteggio(c: KanjiCount) {
        conteggio = c
        versione++
    }
}
