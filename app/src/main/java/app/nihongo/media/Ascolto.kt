package app.nihongo.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import app.nihongo.ai.Parlato

/**
 * Ascolto della risposta a voce di Giuseppe (tieni premuto e parla), in giapponese.
 * Usa il riconoscimento di Google (solo online sul Pixel con GrapheneOS, verificato nel Controllo voce):
 * se il predefinito del telefono fosse un altro servizio, Google si chiede per nome.
 *
 * Per sentire meglio chi sta imparando:
 * - il turno resta aperto finche' non lo chiude Giuseppe (dito alzato, oppure secondo tocco se ha solo toccato il
 *   tasto): se Google chiude da solo a una pausa (lo fa, anche quando gli si chiede di aspettare), si riparte subito e
 *   alla fine i pezzi si mettono in fila. Si chiude da solo dopo 3 minuti o dopo circa mezzo minuto di silenzio;
 * - lasciato il dito, si ascolta ancora un attimo, per non tagliare l'ultima parola;
 * - si chiedono piu' trascrizioni possibili e si suggeriscono al riconoscitore le frasi appena dette da Misaki
 *   (Android 13+): una risposta che le riprende viene capita meglio anche con l'accento italiano.
 */
class Ascoltatore(
    private val ctx: Context,
    /** Il riconoscitore e' pronto: da qui in poi si puo' parlare (solo la prima volta). */
    private val onPronto: () -> Unit,
    /** Trascrizione provvisoria mentre parla (tutto quello capito finora). */
    private val onParziale: (String) -> Unit,
    /** Volume della voce, da 0 a 1, per far vedere che il microfono sente. */
    private val onLivello: (Float) -> Unit,
    /**
     * Fine dell'ascolto: le trascrizioni possibili, dalla piu' probabile (vuota se non ha capito) e, se non ha capito,
     * il motivo.
     */
    private val onFine: (trascrizioni: List<String>, errore: String?) -> Unit,
) {
    private var rec: SpeechRecognizer? = null
    private val mano = Handler(Looper.getMainLooper())
    /** Il dito e' ancora sul tasto. */
    private var tenuto = false
    /** Un ascolto e' in corso e non ha ancora dato il risultato (onFine si chiama una volta sola). */
    private var inCorso = false
    private var pronto = false
    private var giri = 0
    /** Giri di fila senza parole: tanti di seguito vogliono dire che ha finito (o si e' dimenticato il tasto). */
    private var vuoti = 0
    private var inizioMs = 0L
    /** Le trascrizioni di ogni giro d'ascolto (si riparte a ogni pausa finche' il dito resta giu'). */
    private val pezzi = mutableListOf<List<String>>()
    private var suggerimenti = arrayListOf<String>()
    /** Lingua dell'ascolto: giapponese (risposte) o italiano (domande in classe). */
    private var lingua = GIAPPONESE
    private val fermaDopoCoda = Runnable { runCatching { rec?.stopListening() } }

    val attivo: Boolean get() = rec != null

    /**
     * Il dito si e' appoggiato. [frasiMisaki]: frasi giapponesi appena dette da Misaki, da suggerire al riconoscitore
     * (solo quando si ascolta in giapponese). [lingua]: GIAPPONESE o ITALIANO.
     */
    fun inizia(frasiMisaki: List<String> = emptyList(), lingua: String = GIAPPONESE) {
        mano.removeCallbacks(fermaDopoCoda)
        chiudi()
        pezzi.clear()
        giri = 0
        vuoti = 0
        inizioMs = System.currentTimeMillis()
        pronto = false
        tenuto = true
        inCorso = true
        this.lingua = lingua
        suggerimenti = if (lingua == GIAPPONESE) {
            ArrayList(frasiMisaki.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(12))
        } else {
            arrayListOf()
        }
        avvia()
    }

    /** Apre un riconoscitore nuovo e comincia ad ascoltare. */
    private fun avvia() {
        val r = try {
            crea()
        } catch (e: Exception) {
            termina("il riconoscimento vocale non si apre")
            return
        }
        rec = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (rec !== r || pronto) return
                pronto = true
                onPronto()
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {
                if (rec !== r) return
                // Google da' circa da -2 (silenzio) a 10 (voce forte)
                onLivello(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
            }

            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (rec !== r) return
                val nienteSentito = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                val occupato = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT
                if (nienteSentito) vuoti++
                when {
                    // il turno e' ancora aperto: una pausa non e' la fine, si torna subito ad ascoltare
                    tenuto && nienteSentito && ancora() -> riascolta(r)
                    // il riconoscitore si e' inceppato ripartendo: se ne apre uno nuovo
                    tenuto && occupato && ancora() -> {
                        chiudi()
                        avvia()
                    }
                    pezzi.isNotEmpty() -> consegna()
                    else -> termina(VoceCheck.nomeErrore(error))
                }
            }

            override fun onResults(results: Bundle?) {
                if (rec !== r) return
                val tutte = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    .filter { it.isNotBlank() }
                if (tutte.isNotEmpty()) {
                    pezzi.add(tutte)
                    vuoti = 0
                } else {
                    vuoti++
                }
                if (tenuto && ancora()) {
                    onParziale(Parlato.unisciGiri(pezzi).firstOrNull().orEmpty())
                    riascolta(r)
                } else {
                    consegna()
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (rec !== r) return
                val ora = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.takeIf { it.isNotBlank() } ?: return
                onParziale(Parlato.unisciGiri(pezzi + listOf(listOf(ora))).firstOrNull().orEmpty())
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        ascolta(r)
    }

    private fun ascolta(r: SpeechRecognizer) {
        giri++
        try {
            r.startListening(intent())
        } catch (e: Exception) {
            chiudi()
            if (pezzi.isNotEmpty()) consegna() else termina("non riesco ad ascoltare")
        }
    }

    /** Dopo una pausa si riparte con lo stesso riconoscitore, subito: tra un giro e l'altro si perde meno voce. */
    private fun riascolta(r: SpeechRecognizer) {
        mano.post { if (rec === r && inCorso) ascolta(r) }
    }

    /** Si puo' riaprire l'ascolto dopo una pausa? No dopo troppi giri, troppo silenzio o troppo tempo. */
    private fun ancora(): Boolean =
        giri < MAX_GIRI && vuoti < MAX_VUOTI && System.currentTimeMillis() - inizioMs < MAX_DURATA_MS

    /** Il turno e' finito (dito alzato o secondo tocco): ancora un attimo d'ascolto (l'ultima parola), poi il risultato. */
    fun finisci() {
        tenuto = false
        if (!inCorso) return
        if (rec == null) {
            // fra un giro e l'altro: si consegna quello che c'e'
            if (pezzi.isNotEmpty()) consegna() else termina(null)
            return
        }
        mano.removeCallbacks(fermaDopoCoda)
        mano.postDelayed(fermaDopoCoda, CODA_MS)
    }

    /** Ascolto buttato via, senza risultato. */
    fun annulla() {
        tenuto = false
        inCorso = false
        mano.removeCallbacks(fermaDopoCoda)
        pezzi.clear()
        chiudi()
    }

    private fun consegna() {
        mano.removeCallbacks(fermaDopoCoda)
        chiudi()
        if (!inCorso) return
        inCorso = false
        val testi = Parlato.unisciGiri(pezzi)
        pezzi.clear()
        tenuto = false
        onLivello(0f)
        if (testi.isEmpty()) onFine(emptyList(), null) else onFine(testi, null)
    }

    private fun termina(errore: String?) {
        mano.removeCallbacks(fermaDopoCoda)
        chiudi()
        if (!inCorso) return
        inCorso = false
        pezzi.clear()
        tenuto = false
        onLivello(0f)
        onFine(emptyList(), errore)
    }

    private fun chiudi() {
        val r = rec
        rec = null
        runCatching { r?.destroy() }
    }

    private fun crea(): SpeechRecognizer {
        val google = componenteGoogle(ctx)
        val predefinito = VoceCheck.servizioPredefinito(ctx)
        return if (google == null || predefinito == google.packageName) {
            SpeechRecognizer.createSpeechRecognizer(ctx)
        } else {
            SpeechRecognizer.createSpeechRecognizer(ctx, google)
        }
    }

    private fun intent(): Intent = VoceCheck.intentLingua(lingua).apply {
        // Chi impara si ferma a pensare: si chiede di non chiudere l'ascolto alle prime pause (Google puo' ignorarlo:
        // per questo, finche' il dito e' giu', si riparte da soli).
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 2000L)
        if (Build.VERSION.SDK_INT >= 33 && suggerimenti.isNotEmpty()) {
            putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, suggerimenti)
        }
    }

    companion object {
        const val GIAPPONESE = "ja-JP"
        const val ITALIANO = "it-IT"

        /** Ripartenze massime in un solo turno (una ogni pausa lunga). */
        private const val MAX_GIRI = 40
        /** Giri di fila senza parole prima di chiudere da soli (ognuno dura qualche secondo di silenzio). */
        private const val MAX_VUOTI = 4
        /** Un turno non dura piu' di 3 minuti. */
        private const val MAX_DURATA_MS = 3 * 60 * 1000L
        /** Dopo aver alzato il dito si ascolta ancora un attimo. */
        private const val CODA_MS = 450L

        /** Il servizio di riconoscimento dentro l'app di Google (stesso pacchetto della voce di Misaki). */
        fun componenteGoogle(ctx: Context): ComponentName? = try {
            val intent = Intent(RecognitionService.SERVICE_INTERFACE).setPackage(VoceMisaki.GOOGLE)
            val pm = ctx.packageManager
            val list = if (Build.VERSION.SDK_INT >= 33) {
                pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentServices(intent, 0)
            }
            list.firstOrNull()?.serviceInfo?.let { ComponentName(it.packageName, it.name) }
        } catch (e: Exception) {
            null
        }
    }
}
