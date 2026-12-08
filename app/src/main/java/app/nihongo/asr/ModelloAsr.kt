package app.nihongo.asr

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import java.io.File
import java.security.MessageDigest

/**
 * Il modello che ascolta gli episodi (Anime Whisper, convertito per whisper.cpp) e il VAD che trova dove
 * si parla. Il modello e' grosso: si scarica una volta da Hugging Face, a una revisione fissa, e si
 * controlla l'impronta SHA-256 prima di usarlo. Il VAD (meno di 1 MB) e' dentro l'APK.
 */
object ModelloAsr {
    class Info(val nome: String, val file: String, val url: String, val byte: Long, val sha256: String) {
        /** In MB "da telefono" (1 MB = 1.000.000 byte), come li mostra Android. */
        val mb: Long get() = (byte + 500_000) / 1_000_000
    }

    /**
     * Anime Whisper (litagin, MIT), da kotoba-whisper-v2.0; conversione ggml di Aratako, quantizzata a 8 bit:
     * quasi la stessa precisione dell'originale, e sui core del Pixel (i8mm) e' anche la piu' veloce.
     * Revisione e impronta fissate: se su Hugging Face il file cambiasse, l'app se ne accorge e non lo usa.
     */
    val ANIME = Info(
        nome = "Anime Whisper",
        file = "anime-whisper-q8_0.bin",
        url = "https://huggingface.co/Aratako/anime-whisper-ggml/resolve/35b467f144c62a3ab2d84bfbb517d6af5135444a/ggml-anime-whisper-q8_0.bin",
        byte = 818_305_955L,
        sha256 = "6a04b7460bdcf2a16aa568c96dd670070abe553936c82fbbff86fc41d02ac3f3",
    )
    val attuale: Info get() = ANIME

    private const val VAD_ASSET = "asr/silero-v6.2.0.bin"
    /** Dimensione del VAD nell'APK (gli asset sono compressi: la si confronta con il file gia' copiato). */
    private const val VAD_BYTE = 885098L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("asr", Context.MODE_PRIVATE)

    fun cartella(ctx: Context): File =
        (ctx.getExternalFilesDir("modelli") ?: File(ctx.filesDir, "modelli")).apply { mkdirs() }

    fun file(ctx: Context): File = File(cartella(ctx), attuale.file)
    private fun parziale(ctx: Context): File = File(cartella(ctx), attuale.file + ".part")

    /** Il file del VAD, copiato dall'APK la prima volta (whisper.cpp vuole un percorso). */
    fun vad(ctx: Context): File {
        val f = File(ctx.filesDir, VAD_ASSET)
        if (f.length() != VAD_BYTE) {
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            ctx.assets.open(VAD_ASSET).use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            if (!tmp.renameTo(f)) {
                tmp.copyTo(f, overwrite = true)
                tmp.delete()
            }
        }
        return f
    }

    sealed class Stato {
        object Assente : Stato()
        /** Scaricamento in corso; [pausa] = perche' e' fermo (rete assente, attesa del Wi-Fi...), se lo e'. */
        class Scarica(val fatti: Long, val totale: Long, val pausa: String?) : Stato()
        object DaVerificare : Stato()
        object Pronto : Stato()
        class Errore(val messaggio: String) : Stato()
    }

    /** Pronto da usare (scaricato e controllato)? Veloce: non rilegge il file. */
    fun pronto(ctx: Context): Boolean {
        val f = file(ctx)
        return f.length() == attuale.byte && prefs(ctx).getString("verificato", null) == firma(f)
    }

    private fun firma(f: File) = "${attuale.sha256}|${f.length()}|${f.lastModified()}"

    /** Lo stato da mostrare. Non fa lavori lunghi (la verifica e' in verifica()). */
    @Synchronized
    fun stato(ctx: Context): Stato {
        if (pronto(ctx)) return Stato.Pronto
        prefs(ctx).getString("errore", null)?.let { return Stato.Errore(it) }
        val id = prefs(ctx).getLong("download", -1L)
        if (id < 0) return Stato.Assente
        val dm = ctx.getSystemService(DownloadManager::class.java) ?: return Stato.Assente
        dm.query(DownloadManager.Query().setFilterById(id)).use { c ->
            if (!c.moveToFirst()) {
                prefs(ctx).edit().remove("download").apply()
                return Stato.Assente
            }
            val stato = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val fatti = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val totale = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)).let { if (it > 0) it else attuale.byte }
            val motivo = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            return when (stato) {
                DownloadManager.STATUS_SUCCESSFUL -> Stato.DaVerificare
                DownloadManager.STATUS_FAILED -> {
                    dm.remove(id)
                    prefs(ctx).edit().remove("download").apply()
                    parziale(ctx).delete()
                    Stato.Errore(erroreScaricamento(motivo))
                }
                DownloadManager.STATUS_PAUSED -> Stato.Scarica(fatti, totale, pausa(motivo))
                else -> Stato.Scarica(fatti, totale, null)
            }
        }
    }

    private fun pausa(motivo: Int) = when (motivo) {
        DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "aspetta il Wi-Fi"
        DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "aspetta la rete"
        DownloadManager.PAUSED_WAITING_TO_RETRY -> "riprova tra poco"
        else -> "in pausa"
    }

    private fun erroreScaricamento(motivo: Int) = when (motivo) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Spazio insufficiente sul telefono (servono ${attuale.mb} MB)."
        DownloadManager.ERROR_CANNOT_RESUME -> "Lo scaricamento si è interrotto e non può riprendere: riprova."
        DownloadManager.ERROR_HTTP_DATA_ERROR, DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "Il server non ha risposto bene ($motivo): riprova più tardi."
        else -> "Scaricamento non riuscito (codice $motivo): riprova."
    }

    /** Fa partire lo scaricamento con il gestore di Android (continua anche se l'app si chiude). */
    @Synchronized
    fun scarica(ctx: Context) {
        annullaScaricamento(ctx)
        prefs(ctx).edit().remove("errore").remove("verificato").apply()
        file(ctx).delete()
        parziale(ctx).delete()
        val dm = ctx.getSystemService(DownloadManager::class.java) ?: return
        val req = DownloadManager.Request(Uri.parse(attuale.url))
            .setTitle("Nihongo · modello per i sottotitoli")
            .setDescription("${attuale.nome}, ${attuale.mb} MB")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(ctx, "modelli", attuale.file + ".part")
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
        prefs(ctx).edit().putLong("download", dm.enqueue(req)).apply()
    }

    @Synchronized
    fun annullaScaricamento(ctx: Context) {
        val id = prefs(ctx).getLong("download", -1L)
        if (id >= 0) ctx.getSystemService(DownloadManager::class.java)?.remove(id)
        prefs(ctx).edit().remove("download").apply()
        parziale(ctx).delete()
    }

    @Synchronized
    fun elimina(ctx: Context) {
        annullaScaricamento(ctx)
        file(ctx).delete()
        prefs(ctx).edit().remove("verificato").remove("errore").apply()
    }

    fun dimenticaErrore(ctx: Context) {
        prefs(ctx).edit().remove("errore").apply()
    }

    /**
     * Se lo scaricamento e' finito, controlla dimensione e impronta e mette il file al suo posto.
     * Lavoro lungo (legge tutto il file): fuori dal thread principale. Una verifica alla volta.
     */
    @Synchronized
    fun verifica(ctx: Context): Stato {
        val prima = stato(ctx)
        if (prima !is Stato.DaVerificare) return prima
        val p = parziale(ctx)
        val id = prefs(ctx).getLong("download", -1L)
        val esito = when {
            !p.exists() -> "Il file scaricato non si trova: riprova."
            p.length() != attuale.byte -> "Il file scaricato ha una dimensione diversa da quella attesa: riprova."
            sha256(p) != attuale.sha256 -> "Il file scaricato non corrisponde all'originale (impronta diversa): riprova."
            else -> null
        }
        val dm = ctx.getSystemService(DownloadManager::class.java)
        prefs(ctx).edit().remove("download").apply()
        if (esito != null) {
            if (id >= 0) dm?.remove(id)
            p.delete()
            prefs(ctx).edit().putString("errore", esito).apply()
            return Stato.Errore(esito)
        }
        val f = file(ctx)
        f.delete()
        if (!p.renameTo(f)) {
            p.copyTo(f, overwrite = true)
            p.delete()
        }
        // via dall'elenco degli scaricamenti: il file al vecchio percorso non c'e' piu', quindi non si cancella nulla
        if (id >= 0) dm?.remove(id)
        prefs(ctx).edit().putString("verificato", firma(f)).apply()
        return Stato.Pronto
    }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i ->
            val b = ByteArray(1 shl 20)
            while (true) {
                val n = i.read(b)
                if (n < 0) break
                md.update(b, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
