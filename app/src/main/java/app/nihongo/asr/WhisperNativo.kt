package app.nihongo.asr

import java.io.File
import java.nio.ByteBuffer

/**
 * Il motore nativo dei sottotitoli dall'audio (whisper.cpp, in libnihongo_asr.so). E' compilato per i
 * processori ARM con dotprod, i8mm e fp16 (il Pixel 10 Pro li ha): prima di caricarlo si controlla, perche'
 * su un processore senza quelle istruzioni l'app si chiuderebbe di colpo.
 *
 * Le funzioni sono bloccanti: si chiamano fuori dal thread principale. I testi tornano come byte UTF-8.
 */
object WhisperNativo {
    /** null = si puo' usare; altrimenti il motivo, da mostrare a Giuseppe. */
    val motivoNonDisponibile: String? by lazy { verifica() }

    val disponibile: Boolean get() = motivoNonDisponibile == null

    private fun verifica(): String? {
        if (android.os.Build.SUPPORTED_64_BIT_ABIS.none { it == "arm64-v8a" }) return "serve un processore ARM a 64 bit"
        val caratteristiche = try {
            File("/proc/cpuinfo").readLines()
                .firstOrNull { it.startsWith("Features") }
                ?.substringAfter(':')?.trim()?.split(Regex("\\s+"))?.toSet()
        } catch (e: Exception) {
            null  // se il sistema non lascia leggere, si prova lo stesso: il Pixel le ha
        }
        if (caratteristiche != null) {
            val mancano = listOf("asimddp" to "dotprod", "i8mm" to "i8mm", "asimdhp" to "fp16")
                .filter { it.first !in caratteristiche }.map { it.second }
            if (mancano.isNotEmpty()) return "il processore non ha le istruzioni ${mancano.joinToString(", ")}"
        }
        return try {
            System.loadLibrary("nihongo_asr")
            null
        } catch (e: Throwable) {
            "libreria nativa non caricata (${e.message ?: e.javaClass.simpleName})"
        }
    }

    @JvmStatic external fun apri(modello: String, vad: String): Long
    @JvmStatic external fun erroreApertura(): ByteArray
    @JvmStatic external fun registro(): ByteArray
    @JvmStatic external fun info(h: Long): ByteArray

    /**
     * pcm: ByteBuffer diretto con n float in ordine nativo (mono, 16 kHz). Il VAD trova il parlato, i tratti
     * separati da meno di [unisciMs] si raggruppano (fino a [maxGruppoS] secondi) e ogni gruppo si trascrive da
     * solo. null = errore o annullato (vedi errore()).
     */
    @JvmStatic external fun trascrivi(
        h: Long, pcm: ByteBuffer, n: Int, threads: Int, beam: Int, sogliaVad: Float, silenzioMs: Int,
        maxParlatoS: Float, unisciMs: Int, maxGruppoS: Float,
    ): ByteArray?

    /**
     * Il microfono: pcm come sopra. Il VAD trova i tratti di parlato; per ognuno il modello (multilingue) sceglie la
     * lingua fra [lingue] (codici separati da virgola, "it,ja") e lo trascrive. [preferita]: la lingua attesa, presa
     * quando il modello e' incerto ("" = nessuna). Righe "D" e "#" (vedi core.VoceMicrofono); null = errore o annullato.
     */
    @JvmStatic external fun ascolta(h: Long, pcm: ByteBuffer, n: Int, threads: Int, lingue: String, preferita: String): ByteArray?

    /** Avanzamento del lavoro in corso, da 0 a 1000. */
    @JvmStatic external fun progresso(h: Long): Int
    @JvmStatic external fun annulla(h: Long)
    @JvmStatic external fun errore(h: Long): ByteArray
    @JvmStatic external fun chiudi(h: Long)

    fun testo(b: ByteArray?): String = if (b == null) "" else String(b, Charsets.UTF_8)
}
