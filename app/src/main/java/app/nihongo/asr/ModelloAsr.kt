package app.nihongo.asr

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import java.io.File
import java.security.MessageDigest

/**
 * I modelli di whisper.cpp sul telefono: quello che ascolta gli episodi (Anime Whisper) e quello del microfono
 * (un Whisper multilingue, per l'italiano e il giapponese insieme), piu' il VAD che trova dove si parla. I modelli
 * sono grossi: si scaricano una volta da Hugging Face, a una revisione fissa, e si controlla l'impronta SHA-256
 * prima di usarli. Il VAD (meno di 1 MB) e' dentro l'APK. Ogni funzione vale per il modello indicato (di solito
 * quello dei sottotitoli, [attuale]).
 */
object ModelloAsr {
    /** [chiave]: prefisso delle sue voci nelle preferenze ("" = quelle storiche, del modello dei sottotitoli). */
    class Info(
        val nome: String,
        val file: String,
        val url: String,
        val byte: Long,
        val sha256: String,
        val chiave: String = "",
        val titolo: String = "Nihongo · modello per i sottotitoli",
    ) {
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

    /**
     * Il microfono, versione precisa (predefinita): Whisper medium di OpenAI (multilingue, licenza MIT), conversione
     * ggml di whisper.cpp quantizzata a 8 bit. Sul banco di prova capisce molto meglio di small il giapponese detto con
     * l'accento italiano; costa qualche secondo in piu' a ogni risposta (vedi docs/SVILUPPO.md).
     */
    val VOCE_PRECISA = Info(
        nome = "Whisper medium",
        file = "whisper-medium-q8_0.bin",
        url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-medium-q8_0.bin",
        byte = 823_369_779L,
        sha256 = "42a1ffcbe4167d224232443396968db4d02d4e8e87e213d3ee2e03095dea6502",
        chiave = "voce_medium",
        titolo = "Nihongo · modello per il microfono",
    )

    /** Il microfono, versione veloce: Whisper small (stessa provenienza), piu' rapido ma meno bravo con l'accento. */
    val VOCE_VELOCE = Info(
        nome = "Whisper small",
        file = "whisper-small-q8_0.bin",
        url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-small-q8_0.bin",
        byte = 264_464_607L,
        sha256 = "49c8fb02b65e6049d5fa6c04f81f53b867b5ec9540406812c643f177317f779f",
        chiave = "voce_small",
        titolo = "Nihongo · modello per il microfono",
    )

    /** Il modello del microfono scelto nelle Impostazioni (preciso, se non si e' scelto altro). */
    fun voce(ctx: Context): Info = if (app.nihongo.data.Settings.microfonoVeloce(ctx)) VOCE_VELOCE else VOCE_PRECISA

    private const val VAD_ASSET = "asr/silero-v6.2.0.bin"
    /** Dimensione del VAD nell'APK (gli asset sono compressi: la si confronta con il file gia' copiato). */
    private const val VAD_BYTE = 885098L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("asr", Context.MODE_PRIVATE)

    fun cartella(ctx: Context): File =
        (ctx.getExternalFilesDir("modelli") ?: File(ctx.filesDir, "modelli")).apply { mkdirs() }

    fun file(ctx: Context, m: Info = attuale): File = File(cartella(ctx), m.file)
    private fun parziale(ctx: Context, m: Info): File = File(cartella(ctx), m.file + ".part")

    /** Nome della voce [nome] nelle preferenze per il modello [m]. */
    private fun k(m: Info, nome: String) = if (m.chiave.isEmpty()) nome else "${m.chiave}.$nome"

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
    fun pronto(ctx: Context, m: Info = attuale): Boolean {
        val f = file(ctx, m)
        return f.length() == m.byte && prefs(ctx).getString(k(m, "verificato"), null) == firma(m, f)
    }

    private fun firma(m: Info, f: File) = "${m.sha256}|${f.length()}|${f.lastModified()}"

    /** Lo stato da mostrare. Non fa lavori lunghi (la verifica e' in verifica()). */
    @Synchronized
    fun stato(ctx: Context, m: Info = attuale): Stato {
        if (pronto(ctx, m)) return Stato.Pronto
        prefs(ctx).getString(k(m, "errore"), null)?.let { return Stato.Errore(it) }
        val id = prefs(ctx).getLong(k(m, "download"), -1L)
        if (id < 0) return Stato.Assente
        val dm = ctx.getSystemService(DownloadManager::class.java) ?: return Stato.Assente
        dm.query(DownloadManager.Query().setFilterById(id)).use { c ->
            if (!c.moveToFirst()) {
                prefs(ctx).edit().remove(k(m, "download")).apply()
                return Stato.Assente
            }
            val stato = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val fatti = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val totale = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)).let { if (it > 0) it else m.byte }
            val motivo = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            return when (stato) {
                DownloadManager.STATUS_SUCCESSFUL -> Stato.DaVerificare
                DownloadManager.STATUS_FAILED -> {
                    dm.remove(id)
                    prefs(ctx).edit().remove(k(m, "download")).apply()
                    parziale(ctx, m).delete()
                    Stato.Errore(erroreScaricamento(motivo, m))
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

    private fun erroreScaricamento(motivo: Int, m: Info) = when (motivo) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Spazio insufficiente sul telefono (servono ${m.mb} MB)."
        DownloadManager.ERROR_CANNOT_RESUME -> "Lo scaricamento si è interrotto e non può riprendere: riprova."
        DownloadManager.ERROR_HTTP_DATA_ERROR, DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "Il server non ha risposto bene ($motivo): riprova più tardi."
        else -> "Scaricamento non riuscito (codice $motivo): riprova."
    }

    /** Fa partire lo scaricamento con il gestore di Android (continua anche se l'app si chiude). */
    @Synchronized
    fun scarica(ctx: Context, m: Info = attuale) {
        annullaScaricamento(ctx, m)
        prefs(ctx).edit().remove(k(m, "errore")).remove(k(m, "verificato")).apply()
        file(ctx, m).delete()
        parziale(ctx, m).delete()
        val dm = ctx.getSystemService(DownloadManager::class.java) ?: return
        val req = DownloadManager.Request(Uri.parse(m.url))
            .setTitle(m.titolo)
            .setDescription("${m.nome}, ${m.mb} MB")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(ctx, "modelli", m.file + ".part")
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
        prefs(ctx).edit().putLong(k(m, "download"), dm.enqueue(req)).apply()
    }

    @Synchronized
    fun annullaScaricamento(ctx: Context, m: Info = attuale) {
        val id = prefs(ctx).getLong(k(m, "download"), -1L)
        if (id >= 0) ctx.getSystemService(DownloadManager::class.java)?.remove(id)
        prefs(ctx).edit().remove(k(m, "download")).apply()
        parziale(ctx, m).delete()
    }

    @Synchronized
    fun elimina(ctx: Context, m: Info = attuale) {
        annullaScaricamento(ctx, m)
        file(ctx, m).delete()
        prefs(ctx).edit().remove(k(m, "verificato")).remove(k(m, "errore")).apply()
    }

    fun dimenticaErrore(ctx: Context, m: Info = attuale) {
        prefs(ctx).edit().remove(k(m, "errore")).apply()
    }

    /**
     * Se lo scaricamento e' finito, controlla dimensione e impronta e mette il file al suo posto.
     * Lavoro lungo (legge tutto il file): fuori dal thread principale. Una verifica alla volta.
     */
    @Synchronized
    fun verifica(ctx: Context, m: Info = attuale): Stato {
        val prima = stato(ctx, m)
        if (prima !is Stato.DaVerificare) return prima
        val p = parziale(ctx, m)
        val id = prefs(ctx).getLong(k(m, "download"), -1L)
        val esito = when {
            !p.exists() -> "Il file scaricato non si trova: riprova."
            p.length() != m.byte -> "Il file scaricato ha una dimensione diversa da quella attesa: riprova."
            sha256(p) != m.sha256 -> "Il file scaricato non corrisponde all'originale (impronta diversa): riprova."
            else -> null
        }
        val dm = ctx.getSystemService(DownloadManager::class.java)
        prefs(ctx).edit().remove(k(m, "download")).apply()
        if (esito != null) {
            if (id >= 0) dm?.remove(id)
            p.delete()
            prefs(ctx).edit().putString(k(m, "errore"), esito).apply()
            return Stato.Errore(esito)
        }
        val f = file(ctx, m)
        f.delete()
        if (!p.renameTo(f)) {
            p.copyTo(f, overwrite = true)
            p.delete()
        }
        // via dall'elenco degli scaricamenti: il file al vecchio percorso non c'e' piu', quindi non si cancella nulla
        if (id >= 0) dm?.remove(id)
        prefs(ctx).edit().putString(k(m, "verificato"), firma(m, f)).apply()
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
