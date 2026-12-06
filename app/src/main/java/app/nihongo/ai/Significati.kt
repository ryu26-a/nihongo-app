package app.nihongo.ai

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Significato di una parola toccata nel player, chiesto a Claude (Haiku) con la frase come contesto.
 * Le risposte restano salvate sul telefono: la seconda volta non serve internet.
 */
object Significati {
    private val cache = HashMap<String, String>()
    private var caricata = false

    private fun file(ctx: Context) = File(ctx.filesDir, "significati.json")

    private fun chiave(frase: String, parola: String, indice: Int) = "$frase§$parola§$indice"

    @Synchronized
    private fun carica(ctx: Context) {
        if (caricata) return
        caricata = true
        val f = file(ctx)
        if (!f.exists()) return
        try {
            val o = JSONObject(f.readText(Charsets.UTF_8))
            o.keys().forEach { k -> cache[k] = o.getString(k) }
        } catch (e: Exception) {
            // si ricomincia
        }
    }

    @Synchronized
    fun salvato(ctx: Context, frase: String, parola: String, indice: Int): String? {
        carica(ctx)
        return cache[chiave(frase, parola, indice)]
    }

    @Synchronized
    private fun ricorda(ctx: Context, k: String, v: String) {
        cache[k] = v
        if (cache.size > 3000) cache.keys.take(500).forEach { cache.remove(it) }
        val o = JSONObject()
        cache.forEach { (kk, vv) -> o.put(kk, vv) }
        file(ctx).writeText(o.toString(), Charsets.UTF_8)
    }

    /** Da chiamare fuori dal thread principale. */
    fun chiedi(
        ctx: Context,
        apiKey: String,
        frase: String,
        parola: String,
        base: String,
        lettura: String,
        tipo: String,
        indice: Int,
        traduzione: String?,
    ): String {
        salvato(ctx, frase, parola, indice)?.let { return it }
        val system = "Sei il dizionario di un italiano che impara il giapponese guardando anime. " +
            "Rispondi in italiano, brevissimo, senza markdown, senza elenchi puntati."
        val domanda = buildString {
            append("Frase: «").append(frase.replace('\n', ' ')).append("»\n")
            if (!traduzione.isNullOrBlank()) append("Sottotitolo nella sua lingua (puo' essere libero): «").append(traduzione).append("»\n")
            append("Parola toccata: «").append(parola).append("»")
            if (base.isNotBlank() && base != parola) append(", forma base ").append(base)
            if (lettura.isNotBlank()) append(", lettura ").append(lettura)
            if (tipo.isNotBlank()) append(", ").append(tipo)
            append(".\n")
            append("Scrivi al massimo 3 righe: 1) cosa vuol dire la parola in QUESTA frase; ")
            append("2) cosa vuol dire la frase intera, in italiano naturale; ")
            append("3) solo se serve, una riga sul tono (es. informale, maschile, da anime, cortese).")
        }
        val r = Claude.send(apiKey, Claude.HAIKU, system, listOf(Claude.Msg("user", domanda)), maxTokens = 300)
        ricorda(ctx, chiave(frase, parola, indice), r)
        return r
    }
}
