package app.nihongo.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.nihongo.ai.Professoressa
import app.nihongo.core.Curriculum
import app.nihongo.core.Lezioni
import app.nihongo.core.SubtitlePick
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Come sta una lezione in classe. */
class StatoLezione(
    var stato: String = "da_fare", // da_fare, in_corso, fatta
    var fase: String = "",
    var punto: Int = 0,
    var iniziataIl: Long = 0,
    var fattaIl: Long = 0,
    var riassunto: String = "",
)

/**
 * Una lezione fuori programma: libera (l'argomento l'ha scelto Giuseppe) oppure su un episodio della Libreria
 * ([episodio] = id dell'episodio, [argomento] = titolo, [righe] = le battute scelte quando e' nata la lezione).
 */
class LezioneLibera(
    val id: String,
    val argomento: String,
    val creataIl: Long,
    val episodio: String? = null,
    val righe: List<Pair<String, String?>> = emptyList(),
    val generati: Boolean = false,
)

/**
 * Il registro di classe: a che punto e' ogni lezione, le lezioni libere e i riassunti di Misaki. Le conversazioni
 * delle lezioni stanno a parte, una per lezione (ChatStore, "classe/<id>").
 */
object Classe {
    const val PREFISSO_LIBERA = "libera_"

    val lezioni = LinkedHashMap<String, StatoLezione>()
    val libere = mutableListOf<LezioneLibera>()

    /** Cambia a ogni modifica: le schermate lo leggono per ridisegnarsi. */
    var versione by mutableIntStateOf(0)
        private set

    private var caricato = false

    private fun file(ctx: Context) = File(ctx.filesDir, "classe.json")

    fun nomeChat(id: String) = "classe/$id"

    @Synchronized
    fun carica(ctx: Context) {
        if (caricato) return
        caricato = true
        val f = file(ctx)
        if (!f.exists()) return
        try {
            val o = JSONObject(f.readText(Charsets.UTF_8))
            o.optJSONObject("lezioni")?.let { jl ->
                jl.keys().forEach { id ->
                    val l = jl.getJSONObject(id)
                    lezioni[id] = StatoLezione(
                        stato = l.optString("stato", "da_fare"),
                        fase = l.optString("fase", ""),
                        punto = l.optInt("punto", 0),
                        iniziataIl = l.optLong("iniziataIl", 0),
                        fattaIl = l.optLong("fattaIl", 0),
                        riassunto = l.optString("riassunto", ""),
                    )
                }
            }
            o.optJSONArray("libere")?.let { a ->
                for (i in 0 until a.length()) {
                    val l = a.getJSONObject(i)
                    val righe = ArrayList<Pair<String, String?>>()
                    l.optJSONArray("righe")?.let { r ->
                        for (k in 0 until r.length()) {
                            val coppia = r.optJSONArray(k) ?: continue
                            val ja = coppia.optString(0, "")
                            if (ja.isNotBlank()) righe.add(ja to coppia.optString(1, "").ifBlank { null })
                        }
                    }
                    libere.add(
                        LezioneLibera(
                            id = l.getString("id"),
                            argomento = l.optString("argomento", ""),
                            creataIl = l.optLong("creataIl", 0),
                            episodio = l.optString("episodio", "").ifBlank { null },
                            righe = righe,
                            generati = l.optBoolean("generati", false),
                        )
                    )
                }
            }
        } catch (e: Exception) {
            // file rovinato: si riparte, ma lo si conserva da parte per non perderlo
            f.copyTo(File(ctx.filesDir, "classe_rovinato_${System.currentTimeMillis()}.json"), overwrite = true)
        }
    }

    @Synchronized
    private fun salva(ctx: Context) {
        val jl = JSONObject()
        lezioni.forEach { (id, l) ->
            jl.put(
                id,
                JSONObject().put("stato", l.stato).put("fase", l.fase).put("punto", l.punto)
                    .put("iniziataIl", l.iniziataIl).put("fattaIl", l.fattaIl).put("riassunto", l.riassunto),
            )
        }
        val a = JSONArray()
        libere.forEach { l ->
            val righe = JSONArray()
            l.righe.forEach { (ja, tr) -> righe.put(JSONArray().put(ja).put(tr ?: "")) }
            a.put(
                JSONObject().put("id", l.id).put("argomento", l.argomento).put("creataIl", l.creataIl)
                    .put("episodio", l.episodio ?: "").put("righe", righe).put("generati", l.generati)
            )
        }
        val o = JSONObject().put("versione", 1).put("lezioni", jl).put("libere", a)
        val f = file(ctx)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(o.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(o.toString(), Charsets.UTF_8)
            tmp.delete()
        }
        versione++
    }

    fun stato(id: String): StatoLezione = lezioni[id] ?: StatoLezione()

    fun libera(id: String): LezioneLibera? = libere.firstOrNull { it.id == id }

    /** Il titolo da mostrare: "Lezione 7 · Presentarsi…" oppure "Lezione libera · argomento". */
    fun titolo(id: String): String {
        Lezioni.byId(id)?.let { return "Lezione ${Lezioni.indexOf(id) + 1} · ${it.titolo}" }
        libera(id)?.let { return (if (it.episodio != null) "Lezione sull'episodio · " else "Lezione libera · ") + it.argomento }
        return "Lezione"
    }

    /** Fatta almeno una volta (resta fatta anche se la si rifa' da capo). */
    fun fatta(id: String): Boolean = stato(id).fattaIl > 0

    /** In corso: cominciata e non ancora chiusa. */
    fun inCorso(id: String): Boolean = stato(id).stato == "in_corso"

    /** La prossima lezione del programma: la prima mai fatta (se sono tutte fatte, l'ultima). */
    fun prossima(): Lezioni.Lezione = Lezioni.TUTTE.firstOrNull { !fatta(it.id) } ?: Lezioni.TUTTE.last()

    fun fatte(): Int = Lezioni.TUTTE.count { fatta(it.id) }

    /** Nuova lezione libera sull'argomento scelto; restituisce il suo id. */
    @Synchronized
    fun nuovaLibera(ctx: Context, argomento: String, now: Long = System.currentTimeMillis()): String {
        carica(ctx)
        val id = PREFISSO_LIBERA + now
        libere.add(0, LezioneLibera(id, argomento.trim().take(400), now))
        while (libere.size > 30) {
            val vecchia = libere.removeAt(libere.lastIndex)
            lezioni.remove(vecchia.id)
            ChatStore.clear(ctx, nomeChat(vecchia.id))
        }
        salva(ctx)
        return id
    }

    /** Nuova lezione sulle battute di un episodio; restituisce il suo id. */
    @Synchronized
    fun nuovaSuEpisodio(
        ctx: Context,
        episodio: String,
        titolo: String,
        righe: List<Pair<String, String?>>,
        generati: Boolean,
        now: Long = System.currentTimeMillis(),
    ): String {
        carica(ctx)
        val id = PREFISSO_LIBERA + now
        libere.add(0, LezioneLibera(id, titolo.trim().take(120), now, episodio, righe.take(80), generati))
        while (libere.size > 30) {
            val vecchia = libere.removeAt(libere.lastIndex)
            lezioni.remove(vecchia.id)
            ChatStore.clear(ctx, nomeChat(vecchia.id))
        }
        salva(ctx)
        return id
    }

    @Synchronized
    fun togliLibera(ctx: Context, id: String) {
        carica(ctx)
        libere.removeAll { it.id == id }
        lezioni.remove(id)
        ChatStore.clear(ctx, nomeChat(id))
        salva(ctx)
    }

    /** La lezione e' cominciata (primo messaggio dell'app). */
    @Synchronized
    fun inizia(ctx: Context, id: String, now: Long = System.currentTimeMillis()) {
        carica(ctx)
        val l = lezioni.getOrPut(id) { StatoLezione() }
        l.stato = "in_corso"
        if (l.iniziataIl == 0L) l.iniziataIl = now
        salva(ctx)
    }

    /** Si ricomincia da capo: conversazione cancellata, lezione di nuovo da fare (se era fatta, resta fatta). */
    @Synchronized
    fun ricomincia(ctx: Context, id: String) {
        carica(ctx)
        ChatStore.clear(ctx, nomeChat(id))
        val l = lezioni.getOrPut(id) { StatoLezione() }
        l.stato = "da_fare"
        l.fase = ""
        l.punto = 0
        l.iniziataIl = 0
        salva(ctx)
    }

    /**
     * Applica il registro di una risposta di Misaki in classe. Le parole nuove e gli errori vanno nel quaderno (cosi'
     * la scheda Sensei li fa esercitare), ma non contano per superare le tappe. Restituisce true se la lezione si e'
     * appena chiusa.
     */
    @Synchronized
    fun applica(ctx: Context, id: String, reg: Professoressa.Registro, now: Long = System.currentTimeMillis()): Boolean {
        carica(ctx)
        val l = lezioni.getOrPut(id) { StatoLezione() }
        if (l.stato == "da_fare") l.stato = "in_corso"
        if (reg.fase.isNotEmpty()) l.fase = reg.fase
        if (reg.punto > 0) l.punto = reg.punto
        val chiusa = reg.fine
        if (reg.fine) {
            l.stato = "fatta"
            l.fattaIl = now
            l.fase = "chiusura"
            reg.riassunto?.let { l.riassunto = it.take(300) }
        }
        salva(ctx)
        val parole = reg.parole.map { (jp, lettura, significato) -> ParolaQuaderno(jp, lettura, significato, "classe", now) }
        val nota = if (reg.fine) "In classe: «${titoloBreve(id)}»" + (reg.riassunto?.let { " - $it" } ?: "") else null
        Quaderno.daClasse(ctx, parole, reg.errore, nota, now)
        return chiusa
    }

    private fun titoloBreve(id: String) =
        Lezioni.byId(id)?.titolo ?: libera(id)?.let { if (it.episodio != null) "episodio ${it.argomento}" else it.argomento } ?: id

    /** Le ultime lezioni chiuse, come righe "«titolo»: riassunto" (per Misaki), dalla piu' recente. */
    fun riassunti(n: Int, tranne: String? = null): List<String> =
        lezioni.entries
            .filter { it.key != tranne && it.value.fattaIl > 0 }
            .sortedByDescending { it.value.fattaIl }
            .take(n)
            .map { (id, l) -> "«${titoloBreve(id)}»" + if (l.riassunto.isNotBlank()) ": ${l.riassunto}" else "" }

    private fun data(ms: Long) = SimpleDateFormat("dd/MM", Locale.ITALIAN).format(Date(ms))

    /**
     * Tutto quello che Misaki deve sapere di Giuseppe in classe, a 360 gradi: il quaderno (tappa, errori, parole),
     * gli episodi che sta guardando con le ultime battute sentite, le frasi salvate dal player e i kanji che studia.
     * Si calcola all'inizio della lezione (il prompt poi resta uguale e va in cache).
     */
    fun contesto(ctx: Context): String {
        val sb = StringBuilder(Quaderno.contestoPerClasse(ctx))
        // quelli guardati prima che l'app segnasse la data hanno solo la posizione: vengono dopo
        val episodi = Libreria.carica(ctx).filter { it.vistoIl > 0 || it.posizioneMs > 0 }
            .sortedWith(compareByDescending<Episodio> { it.vistoIl }.thenByDescending { it.aggiunto }).take(3)
        if (episodi.isNotEmpty()) {
            sb.append("Episodi che sta guardando (dal piu' recente):\n")
            episodi.forEachIndexed { i, e ->
                sb.append("- «").append(e.titolo).append("»")
                if (e.durataMs > 0) sb.append(", visto fino al ").append((e.posizioneMs * 100 / e.durataMs).coerceIn(0, 100)).append("%")
                if (e.vistoIl > 0) sb.append(" (").append(data(e.vistoIl)).append(")")
                if (e.subOrigine == "generati") sb.append(", sottotitoli generati dall'audio (possono avere errori)")
                sb.append('\n')
                if (i == 0) {
                    // le battute intorno a dove si e' fermato: materiale vero per gli esempi della lezione
                    val ja = Libreria.battute(ctx, e.id, "ja")
                    val tr = Libreria.battute(ctx, e.id, "tr")
                    val fino = ja.indexOfLast { it.start <= e.posizioneMs }
                    if (fino >= 0) {
                        sb.append("  Le ultime battute che ha sentito:\n")
                        ja.subList(maxOf(0, fino - 9), fino + 1).forEach { c ->
                            sb.append("  · ").append(c.text.replace('\n', ' '))
                            val t = if (tr.isEmpty()) null else SubtitlePick.translationFor(c, tr)
                            if (!t.isNullOrBlank()) sb.append(" → ").append(t.replace('\n', ' '))
                            sb.append('\n')
                        }
                    }
                }
            }
        }
        val frasi = Quaderno.frasi.takeLast(6)
        if (frasi.isNotEmpty()) {
            sb.append("Frasi che ha salvato dagli episodi: ")
            sb.append(
                frasi.joinToString("; ") { f ->
                    "«" + f.jp.replace('\n', ' ') + "»" + (f.it?.let { " ($it)" } ?: "") + (f.titolo?.let { " da «$it»" } ?: "")
                }
            )
            sb.append(".\n")
        }
        val (inPercorso, imparati, recenti) = KanjiStore.perClasse(ctx)
        if (inPercorso > 0) {
            sb.append("Kanji: ne sta studiando ").append(inPercorso).append(", di cui ").append(imparati)
                .append(" gia' imparati; gli ultimi: ").append(recenti.joinToString(", ")).append(".\n")
        }
        return sb.toString()
    }

    /** Il titolo della tappa a cui appartiene una lezione del programma. */
    fun titoloTappa(id: String): String? = Lezioni.byId(id)?.let { Curriculum.byId(it.tappa)?.titolo }
}
