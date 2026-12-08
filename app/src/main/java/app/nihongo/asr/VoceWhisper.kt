package app.nihongo.asr

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.nihongo.core.VoceMicrofono
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors

/**
 * Il modello del microfono (Whisper multilingue, quello scelto: [ModelloAsr.voce]): un solo tasto per l'italiano e il giapponese,
 * anche nella stessa frase. Resta aperto mentre si usano Classe e Sensei, cosi' il primo ascolto non aspetta il
 * caricamento; un minuto dopo l'ultima schermata col microfono si libera la memoria. Tutto il lavoro nativo passa da
 * un solo thread, un lavoro alla volta.
 */
object VoceWhisper {
    private val lavoro = Executors.newSingleThreadExecutor { r -> Thread(r, "microfono").apply { isDaemon = true } }
    private val mano = Handler(Looper.getMainLooper())

    /** Maniglia del modello aperto (0 = chiuso) e il suo file. Si toccano solo dal thread del microfono. */
    @Volatile private var h = 0L
    private var fileAperto = ""
    @Volatile private var erroreApertura: String? = null

    /** Schermate aperte che usano il microfono (thread principale). */
    private var utenti = 0
    private val chiudiDopo = Runnable { if (utenti == 0) lavoro.execute { chiudi() } }

    /** Il microfono bilingue si puo' usare: motore nativo disponibile e modello scaricato e controllato. */
    fun pronto(ctx: Context): Boolean = WhisperNativo.disponibile && ModelloAsr.pronto(ctx, ModelloAsr.voce(ctx))

    /** Si apre una schermata col microfono: il modello si carica in sottofondo. Dal thread principale. */
    fun usa(ctx: Context) {
        mano.removeCallbacks(chiudiDopo)
        utenti++
        val app = ctx.applicationContext
        if (pronto(app)) lavoro.execute { apri(app) }
    }

    /** La schermata si chiude: il modello resta aperto ancora un minuto (si torna spesso), poi si chiude. */
    fun lascia() {
        utenti = (utenti - 1).coerceAtLeast(0)
        if (utenti == 0) {
            mano.removeCallbacks(chiudiDopo)
            mano.postDelayed(chiudiDopo, 60_000L)
        }
    }

    private fun apri(ctx: Context): Long {
        val file = ModelloAsr.file(ctx, ModelloAsr.voce(ctx)).absolutePath
        if (h != 0L && file == fileAperto) return h
        chiudi() // nelle Impostazioni si e' scelto l'altro modello
        if (!pronto(ctx)) {
            erroreApertura = "il modello del microfono non è scaricato"
            return 0L
        }
        val nuova = WhisperNativo.apri(file, ModelloAsr.vad(ctx).absolutePath)
        erroreApertura = if (nuova == 0L) WhisperNativo.testo(WhisperNativo.erroreApertura()).ifBlank { "il modello non si apre" } else null
        h = nuova
        fileAperto = if (nuova != 0L) file else ""
        return nuova
    }

    private fun chiudi() {
        val vecchia = h
        h = 0L
        fileAperto = ""
        if (vecchia != 0L) WhisperNativo.chiudi(vecchia)
    }

    /**
     * Il risultato di un ascolto: il testo (vuoto = non ha sentito niente), l'[alternativa] (la stessa voce letta
     * nell'altra lingua, quando la scelta era incerta; vuota se no), le lingue sentite, i millisecondi.
     */
    class Esito(val testo: String, val alternativa: String, val lingue: List<String>, val ms: Long, val errore: String?)

    /**
     * Trascrive [n] campioni di [pcm] (mono, 16 kHz) sul thread del microfono e risponde con [fine] sul thread
     * principale. [preferita]: la lingua che Misaki si aspetta ("it" o "ja"), scelta quando il modello e' incerto.
     */
    fun trascrivi(ctx: Context, pcm: FloatArray, n: Int, preferita: String?, fine: (Esito) -> Unit) {
        val app = ctx.applicationContext
        lavoro.execute {
            val e = try {
                ascolta(app, pcm, n, preferita)
            } catch (t: Throwable) {
                Esito("", "", emptyList(), -1, t.message ?: t.javaClass.simpleName)
            }
            mano.post { fine(e) }
        }
    }

    /** Ferma la trascrizione in corso, se c'e' (il risultato poi si ignora). */
    fun annulla() {
        val m = h
        if (m != 0L) WhisperNativo.annulla(m)
    }

    private fun ascolta(ctx: Context, pcm: FloatArray, n: Int, preferita: String?): Esito {
        val m = apri(ctx)
        if (m == 0L) return Esito("", "", emptyList(), -1, erroreApertura ?: "il modello non si apre")
        val buf = ByteBuffer.allocateDirect(n.coerceAtLeast(1) * 4).order(ByteOrder.nativeOrder())
        buf.asFloatBuffer().put(pcm, 0, n)
        val t0 = SystemClock.elapsedRealtime()
        val r = WhisperNativo.ascolta(m, buf, n, threads(), "it,ja", preferita.orEmpty())
            ?: return Esito("", "", emptyList(), -1, WhisperNativo.testo(WhisperNativo.errore(m)).ifBlank { "non è riuscito" })
        val ris = VoceMicrofono.leggi(WhisperNativo.testo(r))
        return Esito(ris.testo(), ris.alternativa(), ris.lingue(), SystemClock.elapsedRealtime() - t0, null)
    }

    /** Come per i sottotitoli: tutti i core grandi, lasciando liberi i due piccoli (X4 + 5 A725 sul Tensor G5). */
    private fun threads(): Int = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(2, 6)
}
