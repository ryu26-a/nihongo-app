package app.nihongo.media

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.nihongo.asr.VoceWhisper
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Il microfono con un solo tasto per l'italiano e il giapponese, anche mescolati nella stessa frase. L'audio lo
 * registra l'app stessa, di fila e senza buchi (con Google ogni pausa poteva perdere qualche parola); quando Giuseppe
 * chiude il turno, Whisper sul telefono ([VoceWhisper]) trova dove ha parlato, sceglie la lingua di ogni tratto e lo
 * trascrive. Mentre parla non c'e' testo provvisorio: arriva tutto insieme dopo qualche secondo.
 *
 * Stessi tempi del microfono di Google: il turno resta aperto finche' non lo chiude lui (secondo tocco o dito alzato),
 * con un attimo di coda per l'ultima parola; si chiude da solo dopo 3 minuti o dopo mezzo minuto di silenzio.
 */
class AscoltoWhisper(
    private val ctx: Context,
    /** Il microfono registra: da qui si puo' parlare. */
    private val onPronto: () -> Unit,
    /** Volume della voce, da 0 a 1, per far vedere che il microfono sente. */
    private val onLivello: (Float) -> Unit,
    /** Turno chiuso: Whisper sta trascrivendo. */
    private val onTrascrive: () -> Unit,
    /**
     * Fine: le trascrizioni (la scelta, poi l'eventuale lettura nell'altra lingua; vuote se non ha sentito niente) e,
     * se qualcosa non ha funzionato, il motivo.
     */
    private val onFine: (trascrizioni: List<String>, errore: String?) -> Unit,
) {
    private val mano = Handler(Looper.getMainLooper())

    /** Numero del turno: i risultati di un turno annullato o sostituito si ignorano. */
    @Volatile private var turno = 0
    /** Quando e' stato chiesto di chiudere (0 = turno ancora aperto). */
    @Volatile private var chiudiDal = 0L
    @Volatile private var annullato = false

    /** Dal tocco al risultato (thread principale). */
    var inCorso = false
        private set
    /** Turno chiuso, Whisper sta trascrivendo (thread principale). */
    var trascrive = false
        private set

    /** Comincia un turno. [preferita]: la lingua che Misaki si aspetta ("it", "ja" o null). */
    fun inizia(preferita: String?) {
        annulla()
        val mio = ++turno
        inCorso = true
        trascrive = false
        annullato = false
        chiudiDal = 0L
        Thread({ registra(mio, preferita) }, "registra").start()
    }

    /** Il turno e' finito (dito alzato o secondo tocco): ancora un attimo di registrazione, poi la trascrizione. */
    fun finisci() {
        if (inCorso && !trascrive && chiudiDal == 0L) chiudiDal = SystemClock.elapsedRealtime()
    }

    /** Turno buttato via, senza risultato. */
    fun annulla() {
        if (!inCorso) return
        annullato = true
        turno++
        if (trascrive) VoceWhisper.annulla()
        inCorso = false
        trascrive = false
    }

    @SuppressLint("MissingPermission") // il permesso lo controlla la schermata prima di cominciare
    private fun apriMicrofono(): AudioRecord? {
        val min = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val dimensione = max(if (min > 0) min else 0, SR) // almeno mezzo secondo di audio
        // VOICE_RECOGNITION: pensata per il riconoscimento (niente effetti che rovinano la voce); se manca, MIC
        for (fonte in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            val r = try {
                AudioRecord(fonte, SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, dimensione)
            } catch (e: Exception) {
                null
            } ?: continue
            if (r.state == AudioRecord.STATE_INITIALIZED) return r
            r.release()
        }
        return null
    }

    /** Sul thread di registrazione: legge il microfono fino alla fine del turno, poi passa l'audio a Whisper. */
    private fun registra(mio: Int, preferita: String?) {
        val rec = apriMicrofono()
        if (rec == null) {
            fine(mio, "il microfono non si apre")
            return
        }
        val pezzo = ShortArray(SR / 10) // 100 ms
        var dati = FloatArray(SR * 20)
        var n = 0
        val inizio = SystemClock.elapsedRealtime()
        var ultimaVoce = inizio
        var problema: String? = null
        try {
            rec.startRecording()
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                problema = "il microfono è occupato da un'altra app"
            } else {
                mano.post { if (turno == mio) onPronto() }
                while (turno == mio && !annullato) {
                    val letti = rec.read(pezzo, 0, pezzo.size)
                    if (letti < 0) {
                        problema = "il microfono si è interrotto ($letti)"
                        break
                    }
                    if (n + letti > dati.size) dati = dati.copyOf(max(dati.size * 2, n + letti))
                    var somma = 0.0
                    for (i in 0 until letti) {
                        val v = pezzo[i] / 32768f
                        dati[n + i] = v
                        somma += (v * v).toDouble()
                    }
                    n += letti
                    val db = 20 * log10(sqrt(somma / max(1, letti)) + 1e-9)
                    val ora = SystemClock.elapsedRealtime()
                    if (db > SOGLIA_VOCE_DB) ultimaVoce = ora
                    // da -55 dB (silenzio) a -15 dB (voce forte)
                    val livello = ((db + 55) / 40).coerceIn(0.0, 1.0).toFloat()
                    mano.post { if (turno == mio) onLivello(livello) }
                    val chiudi = chiudiDal
                    if (chiudi != 0L && ora - chiudi >= CODA_MS) break
                    if (ora - inizio >= MAX_DURATA_MS) break
                    // dimenticato aperto: mezzo minuto senza voce
                    if (chiudi == 0L && ora - ultimaVoce >= SILENZIO_MS) break
                }
            }
        } catch (e: Exception) {
            problema = "il microfono non funziona (${e.message ?: e.javaClass.simpleName})"
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
        if (turno != mio || annullato) return
        if (problema != null && n < SR / 2) {
            fine(mio, problema)
            return
        }
        mano.post {
            if (turno != mio || annullato) return@post
            trascrive = true
            onLivello(0f)
            onTrascrive()
        }
        VoceWhisper.trascrivi(ctx, dati, n, preferita) { e ->
            if (turno != mio || annullato) return@trascrivi
            inCorso = false
            trascrive = false
            when {
                e.errore != null -> onFine(emptyList(), e.errore)
                e.testo.isBlank() -> onFine(emptyList(), null)
                // l'altra lettura (scelta incerta) va a Misaki come trascrizione possibile
                else -> onFine(listOf(e.testo) + listOfNotNull(e.alternativa.takeIf { it.isNotBlank() && it != e.testo }), null)
            }
        }
    }

    /** Fine con un errore, dal thread di registrazione. */
    private fun fine(mio: Int, errore: String) {
        mano.post {
            if (turno != mio || annullato) return@post
            inCorso = false
            trascrive = false
            onLivello(0f)
            onFine(emptyList(), errore)
        }
    }

    companion object {
        private const val SR = 16000
        /** Dopo aver chiuso il turno si registra ancora un attimo, per non tagliare l'ultima parola. */
        private const val CODA_MS = 400L
        /** Un turno non dura piu' di 3 minuti. */
        private const val MAX_DURATA_MS = 3 * 60 * 1000L
        /** Mezzo minuto senza voce: il turno si chiude da solo. */
        private const val SILENZIO_MS = 30_000L
        /** Sopra questo volume (dB rispetto al massimo) si considera voce, per il silenzio lungo. */
        private const val SOGLIA_VOCE_DB = -42.0
    }
}
