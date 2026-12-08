package app.nihongo.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.nihongo.core.Curriculum
import app.nihongo.core.Progress
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Stato di una tappa del percorso. */
class TappaStato(
    var stato: String = "da_fare", // da_fare, in_corso, fatto
    var verifica: Boolean = false,
    val esiti: MutableList<Progress.Result> = mutableListOf(),
    var fattaIl: Long = 0,
)

class ErroreRicorrente(val testo: String, var volte: Int, var ultimo: Long, val tappa: String)

class ParolaQuaderno(val jp: String, val lettura: String, val it: String, val fonte: String, val quando: Long)

/** Una frase salvata: da un episodio (con i tempi per riascoltarla) o da una lezione. */
class FraseSalvata(
    val id: String,
    val jp: String,
    val it: String?,
    val episodio: String?,
    val titolo: String?,
    val inizioMs: Long,
    val fineMs: Long,
    val parola: String?,
    val quando: Long,
)

class NotaDiario(val quando: Long, val testo: String)

/** Quello che Misaki scrive nella riga REGISTRO in fondo a ogni risposta. */
class Registro(val esito: String, val errore: String?, val parole: List<ParolaQuaderno>, val nota: String?)

/**
 * Il quaderno dei progressi di Giuseppe, salvato sul telefono. Decide il CODICE se si va avanti
 * (regola in core/Progress.java), non l'AI: Misaki registra solo l'esito di ogni risposta.
 */
object Quaderno {
    val tappe = LinkedHashMap<String, TappaStato>()
    var attuale: String = Curriculum.TAPPE[0].id
        private set
    val errori = LinkedHashMap<String, ErroreRicorrente>()
    val parole = mutableListOf<ParolaQuaderno>()
    val frasi = mutableListOf<FraseSalvata>()
    val diario = mutableListOf<NotaDiario>()

    /** Tappa appena superata, da annunciare a Misaki al turno dopo (poi si azzera). */
    var appenaSuperata: String? = null

    /** Cambia a ogni modifica: le schermate lo leggono per ridisegnarsi. */
    var versione by mutableIntStateOf(0)
        private set

    private var caricato = false

    private fun file(ctx: Context) = File(ctx.filesDir, "quaderno.json")

    @Synchronized
    fun carica(ctx: Context) {
        if (caricato) return
        caricato = true
        Curriculum.TAPPE.forEach { tappe[it.id] = TappaStato() }
        val f = file(ctx)
        if (f.exists()) {
            try {
                val o = JSONObject(f.readText(Charsets.UTF_8))
                o.optJSONObject("tappe")?.let { jt ->
                    jt.keys().forEach { id ->
                        val t = jt.getJSONObject(id)
                        val st = TappaStato(
                            stato = t.optString("stato", "da_fare"),
                            verifica = t.optBoolean("verifica", false),
                            fattaIl = t.optLong("fattaIl", 0),
                        )
                        t.optJSONArray("esiti")?.let { a ->
                            for (i in 0 until a.length()) {
                                val e = a.getJSONObject(i)
                                st.esiti.add(Progress.Result(e.getLong("t"), e.getBoolean("ok")))
                            }
                        }
                        if (tappe.containsKey(id)) tappe[id] = st
                    }
                }
                attuale = o.optString("attuale", attuale).takeIf { tappe.containsKey(it) } ?: attuale
                appenaSuperata = o.optString("appenaSuperata", "").ifBlank { null }
                o.optJSONArray("errori")?.let { a ->
                    for (i in 0 until a.length()) {
                        val e = a.getJSONObject(i)
                        val er = ErroreRicorrente(e.getString("testo"), e.optInt("volte", 1), e.optLong("ultimo", 0), e.optString("tappa", ""))
                        errori[chiave(er.testo)] = er
                    }
                }
                o.optJSONArray("parole")?.let { a ->
                    for (i in 0 until a.length()) {
                        val p = a.getJSONObject(i)
                        parole.add(ParolaQuaderno(p.getString("jp"), p.optString("lettura", ""), p.optString("it", ""), p.optString("fonte", "lezione"), p.optLong("quando", 0)))
                    }
                }
                o.optJSONArray("frasi")?.let { a ->
                    for (i in 0 until a.length()) {
                        val p = a.getJSONObject(i)
                        frasi.add(
                            FraseSalvata(
                                id = p.optString("id", UUID.randomUUID().toString()),
                                jp = p.getString("jp"),
                                it = p.optString("it", "").ifBlank { null },
                                episodio = p.optString("episodio", "").ifBlank { null },
                                titolo = p.optString("titolo", "").ifBlank { null },
                                inizioMs = p.optLong("inizioMs", 0),
                                fineMs = p.optLong("fineMs", 0),
                                parola = p.optString("parola", "").ifBlank { null },
                                quando = p.optLong("quando", 0),
                            )
                        )
                    }
                }
                o.optJSONArray("diario")?.let { a ->
                    for (i in 0 until a.length()) {
                        val p = a.getJSONObject(i)
                        diario.add(NotaDiario(p.getLong("quando"), p.getString("testo")))
                    }
                }
            } catch (e: Exception) {
                // file rovinato: si riparte, ma lo si conserva da parte per non perderlo
                f.copyTo(File(ctx.filesDir, "quaderno_rovinato_${System.currentTimeMillis()}.json"), overwrite = true)
            }
        }
        if (tappe[attuale]?.stato == "da_fare") tappe[attuale]?.stato = "in_corso"
    }

    @Synchronized
    private fun salva(ctx: Context) {
        val o = JSONObject()
        val jt = JSONObject()
        tappe.forEach { (id, t) ->
            val a = JSONArray()
            t.esiti.takeLast(60).forEach { a.put(JSONObject().put("t", it.time).put("ok", it.ok)) }
            jt.put(id, JSONObject().put("stato", t.stato).put("verifica", t.verifica).put("fattaIl", t.fattaIl).put("esiti", a))
        }
        o.put("versione", 1).put("tappe", jt).put("attuale", attuale).put("appenaSuperata", appenaSuperata ?: "")
        o.put("errori", JSONArray().apply {
            errori.values.forEach { put(JSONObject().put("testo", it.testo).put("volte", it.volte).put("ultimo", it.ultimo).put("tappa", it.tappa)) }
        })
        o.put("parole", JSONArray().apply {
            parole.forEach { put(JSONObject().put("jp", it.jp).put("lettura", it.lettura).put("it", it.it).put("fonte", it.fonte).put("quando", it.quando)) }
        })
        o.put("frasi", JSONArray().apply {
            frasi.forEach {
                put(
                    JSONObject().put("id", it.id).put("jp", it.jp).put("it", it.it ?: "").put("episodio", it.episodio ?: "")
                        .put("titolo", it.titolo ?: "").put("inizioMs", it.inizioMs).put("fineMs", it.fineMs)
                        .put("parola", it.parola ?: "").put("quando", it.quando)
                )
            }
        })
        o.put("diario", JSONArray().apply { diario.takeLast(40).forEach { put(JSONObject().put("quando", it.quando).put("testo", it.testo)) } })
        val f = file(ctx)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(o.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(o.toString(), Charsets.UTF_8)
            tmp.delete()
        }
        versione++
    }

    private fun chiave(s: String) = s.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()

    fun tappaAttuale(): Curriculum.Tappa = Curriculum.byId(attuale) ?: Curriculum.TAPPE[0]

    fun statoTappa(id: String): Progress.Status {
        val t = tappe[id] ?: TappaStato()
        return Progress.evaluate(t.esiti, t.verifica)
    }

    /** Legge la riga REGISTRO di una risposta di Misaki; null se manca o non e' valida. */
    fun leggiRegistro(testo: String): Registro? {
        val riga = testo.lines().lastOrNull { it.trimStart().startsWith("REGISTRO") } ?: return null
        val a = riga.indexOf('{')
        val b = riga.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        return try {
            val o = JSONObject(riga.substring(a, b + 1))
            val parole = mutableListOf<ParolaQuaderno>()
            o.optJSONArray("parole")?.let { arr ->
                for (i in 0 until minOf(arr.length(), 5)) {
                    val p = arr.optJSONObject(i) ?: continue
                    val jp = p.optString("jp").trim()
                    if (jp.isNotEmpty()) parole.add(ParolaQuaderno(jp, p.optString("lettura").trim(), p.optString("it").trim(), "lezione", System.currentTimeMillis()))
                }
            }
            Registro(
                esito = o.optString("esito", "nessuno").lowercase(Locale.ROOT).trim(),
                errore = o.optString("errore", "").trim().ifBlank { null },
                parole = parole,
                nota = o.optString("nota", "").trim().ifBlank { null },
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Applica il registro di Misaki. Restituisce l'id della tappa superata in questo momento (se succede).
     */
    @Synchronized
    fun applica(ctx: Context, reg: Registro, now: Long = System.currentTimeMillis()): String? {
        carica(ctx)
        val id = attuale
        val t = tappe.getOrPut(id) { TappaStato() }
        if (t.stato == "da_fare") t.stato = "in_corso"
        var superata: String? = null
        if (reg.esito == "giusto" || reg.esito == "sbagliato") {
            val ok = reg.esito == "giusto"
            t.esiti.add(Progress.Result(now, ok))
            if (!ok) {
                reg.errore?.let { testo ->
                    val k = chiave(testo)
                    val e = errori[k]
                    if (e != null) {
                        e.volte++
                        e.ultimo = now
                    } else {
                        errori[k] = ErroreRicorrente(testo.take(60), 1, now, id)
                    }
                }
                if (t.verifica) t.verifica = false // verifica non superata: si torna alla regola normale
            }
            val st = Progress.evaluate(t.esiti, t.verifica)
            if (st.passed) {
                t.stato = "fatto"
                t.fattaIl = now
                t.verifica = false
                superata = id
                appenaSuperata = id
                avanzaDa(id)
            }
        }
        reg.parole.forEach { aggiungiParolaInterno(it) }
        reg.nota?.let { diario.add(NotaDiario(now, it.take(200))) }
        salva(ctx)
        return superata
    }

    private fun avanzaDa(id: String) {
        val idx = Curriculum.indexOf(id)
        val next = Curriculum.TAPPE.drop(idx + 1).firstOrNull { tappe[it.id]?.stato != "fatto" }
            ?: Curriculum.TAPPE.firstOrNull { tappe[it.id]?.stato != "fatto" }
        if (next != null) {
            attuale = next.id
            val nt = tappe.getOrPut(next.id) { TappaStato() }
            if (nt.stato != "fatto") nt.stato = "in_corso"
        }
    }

    @Synchronized
    fun annuncioFatto(ctx: Context) {
        if (appenaSuperata != null) {
            appenaSuperata = null
            salva(ctx)
        }
    }

    @Synchronized
    fun avviaVerifica(ctx: Context) {
        carica(ctx)
        tappe.getOrPut(attuale) { TappaStato() }.verifica = true
        salva(ctx)
    }

    @Synchronized
    fun annullaVerifica(ctx: Context) {
        tappe[attuale]?.verifica = false
        salva(ctx)
    }

    /**
     * Quello che Misaki ha notato durante una lezione in classe: parole nuove, un errore, la nota di fine lezione.
     * Non conta per superare le tappe (lo decidono solo gli esercizi della scheda Sensei).
     */
    @Synchronized
    fun daClasse(ctx: Context, nuove: List<ParolaQuaderno>, errore: String?, nota: String?, now: Long = System.currentTimeMillis()) {
        carica(ctx)
        if (nuove.isEmpty() && errore == null && nota == null) return
        nuove.forEach { aggiungiParolaInterno(it) }
        errore?.let { testo ->
            val k = chiave(testo)
            val e = errori[k]
            if (e != null) {
                e.volte++
                e.ultimo = now
            } else {
                errori[k] = ErroreRicorrente(testo.take(60), 1, now, attuale)
            }
        }
        nota?.let { diario.add(NotaDiario(now, it.take(200))) }
        salva(ctx)
    }

    private fun aggiungiParolaInterno(p: ParolaQuaderno) {
        if (parole.any { it.jp == p.jp }) return
        parole.add(p)
        if (parole.size > 1500) parole.removeAt(0)
    }

    @Synchronized
    fun salvaFrase(ctx: Context, f: FraseSalvata, parola: ParolaQuaderno?) {
        carica(ctx)
        if (frasi.none { it.jp == f.jp && it.episodio == f.episodio && it.inizioMs == f.inizioMs }) frasi.add(f)
        parola?.let { aggiungiParolaInterno(it) }
        salva(ctx)
    }

    @Synchronized
    fun togliFrase(ctx: Context, id: String) {
        frasi.removeAll { it.id == id }
        salva(ctx)
    }

    private fun data(ms: Long) = SimpleDateFormat("dd/MM", Locale.ITALIAN).format(Date(ms))

    /**
     * Il riassunto per la professoressa in classe: chi e' Giuseppe a che punto e' del percorso, senza le istruzioni
     * sugli esercizi della scheda Sensei. Si calcola all'inizio della lezione e resta uguale (prompt in cache).
     */
    fun contestoPerClasse(ctx: Context): String {
        carica(ctx)
        val tappa = tappaAttuale()
        val idx = Curriculum.indexOf(tappa.id) + 1
        val sb = StringBuilder()
        sb.append("QUADERNO DI GIUSEPPE (lo tiene l'app: e' la verita' sui suoi progressi)\n")
        sb.append("Negli esercizi della scheda Sensei e' alla tappa $idx di ${Curriculum.TAPPE.size}: \"${tappa.titolo}\".\n")
        val fatte = Curriculum.TAPPE.filter { tappe[it.id]?.stato == "fatto" }.map { it.titolo }
        sb.append("Tappe gia' superate: ${if (fatte.isEmpty()) "nessuna" else fatte.joinToString(", ")}.\n")
        val ricorrenti = errori.values.sortedWith(compareByDescending<ErroreRicorrente> { it.volte }.thenByDescending { it.ultimo }).take(5)
        if (ricorrenti.isNotEmpty()) {
            sb.append("I suoi errori ricorrenti: ")
            sb.append(ricorrenti.joinToString("; ") { "\"${it.testo}\" x${it.volte}" })
            sb.append(".\n")
        }
        val recenti = parole.takeLast(15)
        if (recenti.isNotEmpty()) {
            sb.append("Parole che ha incontrato di recente (usale negli esempi quando c'entrano): ")
            sb.append(recenti.joinToString(", ") { it.jp + (if (it.it.isNotBlank()) " ${it.it}" else "") })
            sb.append(".\n")
        }
        return sb.toString()
    }

    /** Il riassunto che Misaki riceve a ogni turno: e' la sua memoria dei progressi. */
    fun contestoPerMisaki(ctx: Context): String {
        carica(ctx)
        val tappa = tappaAttuale()
        val idx = Curriculum.indexOf(tappa.id) + 1
        val t = tappe[tappa.id] ?: TappaStato()
        val st = Progress.evaluate(t.esiti, t.verifica)
        val sb = StringBuilder()
        sb.append("QUADERNO DI GIUSEPPE (lo tiene l'app: e' la verita' sui suoi progressi, non contraddirlo)\n")
        sb.append("Tappa attuale: $idx di ${Curriculum.TAPPE.size} - \"${tappa.titolo}\". Obiettivo: ${tappa.obiettivo}\n")
        sb.append(
            "Stato della tappa: risposte registrate ${st.total}; giuste nelle ultime ${st.windowSize}: ${st.okInWindow}; " +
                "lezioni diverse con risposte giuste: ${st.lessonsWithOk}. " +
                "Per superarla servono almeno ${Progress.NEED} giuste sulle ultime ${Progress.WINDOW}, in almeno ${Progress.MIN_LESSONS} lezioni diverse.\n"
        )
        if (t.verifica) {
            sb.append(
                "MODALITA' VERIFICA: Giuseppe dice di saperla gia'. Fai 5 domande secche e varie su questa tappa, " +
                    "una alla volta, senza spiegarle prima. Servono 5 giuste di fila; al primo errore la verifica finisce " +
                    "e si torna a lavorare normalmente sulla tappa (diglielo con garbo).\n"
            )
        }
        val superata = appenaSuperata?.let { Curriculum.byId(it) }
        val decisione = when {
            superata != null -> "AVANTI: ha appena superato \"${superata.titolo}\". Diglielo in una riga, poi introduci la nuova tappa \"${tappa.titolo}\" partendo da zero."
            st.decision == Progress.Decision.NUOVA -> "TAPPA NUOVA: introducila con calma, con un esempio pratico della vita in Giappone, poi il primo esercizio."
            st.decision == Progress.Decision.FERMATI -> "CI FERMIAMO AD APPROFONDIRE: le ultime risposte sono andate male. Rispiega il punto in modo diverso, con esempi nuovi e piu' semplici, poi esercizi facili. Niente argomenti nuovi."
            else -> "CONTINUA: esercizi su questa tappa, variando frasi e situazioni; ripassa ogni tanto le tappe gia' fatte."
        }
        sb.append("Decisione dell'app: $decisione\n")
        val fatte = Curriculum.TAPPE.filter { tappe[it.id]?.stato == "fatto" }.map { it.titolo }
        sb.append("Tappe gia' superate: ${if (fatte.isEmpty()) "nessuna" else fatte.joinToString(", ")}.\n")
        val ricorrenti = errori.values.sortedWith(compareByDescending<ErroreRicorrente> { it.volte }.thenByDescending { it.ultimo }).take(5)
        if (ricorrenti.isNotEmpty()) {
            sb.append("Errori ricorrenti (riprendili quando capita): ")
            sb.append(ricorrenti.joinToString("; ") { "\"${it.testo}\" x${it.volte} (ultima volta ${data(it.ultimo)})" })
            sb.append(".\n")
        }
        val daEpisodi = parole.filter { it.fonte == "episodio" }.takeLast(8)
        val daLezioni = parole.filter { it.fonte != "episodio" }.takeLast(8)
        if (daEpisodi.isNotEmpty()) {
            sb.append("Parole che ha salvato dagli anime (usale negli esempi quando c'entrano): ")
            sb.append(daEpisodi.joinToString(", ") { it.jp + (if (it.lettura.isNotBlank() && it.lettura != it.jp) "（${it.lettura}）" else "") + (if (it.it.isNotBlank()) " ${it.it}" else "") })
            sb.append(".\n")
        }
        if (daLezioni.isNotEmpty()) {
            sb.append("Parole gia' insegnate da te (riusale): ")
            sb.append(daLezioni.joinToString(", ") { it.jp + (if (it.it.isNotBlank()) " ${it.it}" else "") })
            sb.append(".\n")
        }
        Classe.carica(ctx)
        val classe = Classe.riassunti(2)
        if (classe.isNotEmpty()) {
            sb.append("Ultime lezioni fatte con te in classe (puoi esercitarlo su quelle): ")
            sb.append(classe.joinToString("; "))
            sb.append(".\n")
        }
        val note = diario.takeLast(3)
        if (note.isNotEmpty()) {
            sb.append("Ultime note del diario: ")
            sb.append(note.joinToString("; ") { "${data(it.quando)}: ${it.testo}" })
            sb.append(".\n")
        }
        val frasiRecenti = frasi.takeLast(3)
        if (frasiRecenti.isNotEmpty()) {
            sb.append("Ultime frasi salvate dagli episodi: ")
            sb.append(frasiRecenti.joinToString("; ") { "\"${it.jp.replace('\n', ' ')}\"" })
            sb.append(".\n")
        }
        return sb.toString()
    }
}
