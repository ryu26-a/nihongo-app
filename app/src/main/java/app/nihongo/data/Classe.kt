package app.nihongo.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.nihongo.ai.Professoressa
import app.nihongo.core.Curriculum
import app.nihongo.core.Lezioni
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Come sta una lezione in classe. */
class StatoLezione(
    var stato: String = "da_fare", // da_fare, in_corso, fatta
    var fase: String = "",
    var punto: Int = 0,
    var iniziataIl: Long = 0,
    var fattaIl: Long = 0,
    var riassunto: String = "",
)

/** Una lezione libera: l'argomento l'ha scelto Giuseppe. */
class LezioneLibera(val id: String, val argomento: String, val creataIl: Long)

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
                    libere.add(LezioneLibera(l.getString("id"), l.optString("argomento", ""), l.optLong("creataIl", 0)))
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
        libere.forEach { a.put(JSONObject().put("id", it.id).put("argomento", it.argomento).put("creataIl", it.creataIl)) }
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
        libera(id)?.let { return "Lezione libera · ${it.argomento}" }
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
        libere.add(0, LezioneLibera(id, argomento.trim().take(120), now))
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

    private fun titoloBreve(id: String) = Lezioni.byId(id)?.titolo ?: libera(id)?.argomento ?: id

    /** Le ultime lezioni chiuse, come righe "«titolo»: riassunto" (per Misaki), dalla piu' recente. */
    fun riassunti(n: Int, tranne: String? = null): List<String> =
        lezioni.entries
            .filter { it.key != tranne && it.value.fattaIl > 0 }
            .sortedByDescending { it.value.fattaIl }
            .take(n)
            .map { (id, l) -> "«${titoloBreve(id)}»" + if (l.riassunto.isNotBlank()) ": ${l.riassunto}" else "" }

    /** Il titolo della tappa a cui appartiene una lezione del programma. */
    fun titoloTappa(id: String): String? = Lezioni.byId(id)?.let { Curriculum.byId(it.tappa)?.titolo }
}
