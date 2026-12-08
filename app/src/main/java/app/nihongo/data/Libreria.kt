package app.nihongo.data

import android.content.Context
import app.nihongo.core.Cue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Un episodio caricato da Giuseppe. Il video resta dov'e': l'app tiene solo il permesso di leggerlo. */
data class Episodio(
    val id: String,
    val uri: String,
    val titolo: String,
    val nomeFile: String,
    val dimensione: Long,
    val durataMs: Long,
    val aggiunto: Long,
    val posizioneMs: Long = 0,
    /** pronto (sottotitoli giapponesi presenti), senza_sub, analisi, errore */
    val stato: String = "analisi",
    /** Da dove vengono i sottotitoli giapponesi: "dentro il file", "file a parte", "generati". */
    val subOrigine: String = "",
    val subDettaglio: String = "",
    val battute: Int = 0,
    val traduzione: String = "",
    /** true = audio giapponese trovato, false = audio in un'altra lingua, null = non indicato nel file. */
    val audioJa: Boolean? = null,
    val nota: String = "",
    /** Ultima volta che l'ha guardato (millisecondi), 0 se mai: serve a Misaki in classe. */
    val vistoIl: Long = 0,
)

object Libreria {
    private fun file(ctx: Context) = File(ctx.filesDir, "libreria.json")
    private fun subDir(ctx: Context) = File(ctx.filesDir, "sottotitoli").apply { mkdirs() }
    private fun thumbDir(ctx: Context) = File(ctx.filesDir, "copertine").apply { mkdirs() }

    fun thumb(ctx: Context, id: String) = File(thumbDir(ctx), "$id.jpg")

    @Synchronized
    fun carica(ctx: Context): List<Episodio> {
        val f = file(ctx)
        if (!f.exists()) return emptyList()
        return try {
            val a = JSONArray(f.readText(Charsets.UTF_8))
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Episodio(
                    id = o.getString("id"),
                    uri = o.getString("uri"),
                    titolo = o.optString("titolo"),
                    nomeFile = o.optString("nomeFile"),
                    dimensione = o.optLong("dimensione"),
                    durataMs = o.optLong("durataMs"),
                    aggiunto = o.optLong("aggiunto"),
                    posizioneMs = o.optLong("posizioneMs"),
                    stato = o.optString("stato", "senza_sub").let { if (it == "analisi") "senza_sub" else it },
                    subOrigine = o.optString("subOrigine"),
                    subDettaglio = o.optString("subDettaglio"),
                    battute = o.optInt("battute"),
                    traduzione = o.optString("traduzione"),
                    audioJa = if (o.has("audioJa") && !o.isNull("audioJa")) o.getBoolean("audioJa") else null,
                    nota = o.optString("nota"),
                    vistoIl = o.optLong("vistoIl", 0),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun salva(ctx: Context, lista: List<Episodio>) {
        val a = JSONArray()
        lista.forEach { e ->
            a.put(
                JSONObject()
                    .put("id", e.id).put("uri", e.uri).put("titolo", e.titolo).put("nomeFile", e.nomeFile)
                    .put("dimensione", e.dimensione).put("durataMs", e.durataMs).put("aggiunto", e.aggiunto)
                    .put("posizioneMs", e.posizioneMs).put("stato", e.stato).put("subOrigine", e.subOrigine)
                    .put("subDettaglio", e.subDettaglio).put("battute", e.battute).put("traduzione", e.traduzione)
                    .put("audioJa", e.audioJa ?: JSONObject.NULL).put("nota", e.nota).put("vistoIl", e.vistoIl)
            )
        }
        val f = file(ctx)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(a.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(a.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    @Synchronized
    fun aggiorna(ctx: Context, ep: Episodio) {
        val lista = carica(ctx).toMutableList()
        val i = lista.indexOfFirst { it.id == ep.id }
        if (i >= 0) lista[i] = ep else lista.add(0, ep)
        salva(ctx, lista)
    }

    @Synchronized
    fun togli(ctx: Context, id: String) {
        salva(ctx, carica(ctx).filter { it.id != id })
        File(subDir(ctx), "${id}_ja.json").delete()
        File(subDir(ctx), "${id}_tr.json").delete()
        thumb(ctx, id).delete()
    }

    fun trova(ctx: Context, id: String): Episodio? = carica(ctx).firstOrNull { it.id == id }

    @Synchronized
    fun salvaPosizione(ctx: Context, id: String, ms: Long) {
        val lista = carica(ctx)
        val ep = lista.firstOrNull { it.id == id } ?: return
        if (kotlin.math.abs(ep.posizioneMs - ms) < 1000) return
        val ora = System.currentTimeMillis()
        salva(ctx, lista.map { if (it.id == id) it.copy(posizioneMs = ms, vistoIl = ora) else it })
    }

    /** tipo = "ja" (sottotitoli giapponesi) oppure "tr" (traduzione). */
    fun salvaBattute(ctx: Context, id: String, tipo: String, cues: List<Cue>) {
        val a = JSONArray()
        cues.forEach { a.put(JSONArray().put(it.start).put(it.end).put(it.text)) }
        File(subDir(ctx), "${id}_$tipo.json").writeText(a.toString(), Charsets.UTF_8)
    }

    fun togliBattute(ctx: Context, id: String, tipo: String) {
        File(subDir(ctx), "${id}_$tipo.json").delete()
    }

    fun battute(ctx: Context, id: String, tipo: String): List<Cue> {
        val f = File(subDir(ctx), "${id}_$tipo.json")
        if (!f.exists()) return emptyList()
        return try {
            val a = JSONArray(f.readText(Charsets.UTF_8))
            (0 until a.length()).map { i ->
                val c = a.getJSONArray(i)
                Cue(c.getLong(0), c.getLong(1), c.getString(2))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
