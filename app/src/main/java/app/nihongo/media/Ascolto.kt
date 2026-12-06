package app.nihongo.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Ascolto della risposta a voce di Giuseppe (tieni premuto e parla), in giapponese.
 * Usa il riconoscimento di Google (solo online sul Pixel con GrapheneOS, verificato nel Controllo voce):
 * se il predefinito del telefono fosse un altro servizio, Google si chiede per nome.
 */
class Ascoltatore(
    private val ctx: Context,
    /** Il riconoscitore e' pronto: da qui in poi si puo' parlare. */
    private val onPronto: () -> Unit,
    /** Trascrizione provvisoria mentre parla. */
    private val onParziale: (String) -> Unit,
    /** Fine dell'ascolto: il testo capito, oppure null e il motivo. */
    private val onFine: (testo: String?, errore: String?) -> Unit,
) {
    private var rec: SpeechRecognizer? = null

    val attivo: Boolean get() = rec != null

    fun inizia() {
        chiudi()
        val r = try {
            crea()
        } catch (e: Exception) {
            onFine(null, "il riconoscimento vocale non si apre")
            return
        }
        rec = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = onPronto()
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                if (rec !== r) return
                chiudi()
                onFine(null, VoceCheck.nomeErrore(error))
            }

            override fun onResults(results: Bundle?) {
                if (rec !== r) return
                val testo = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                chiudi()
                onFine(testo, null)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.takeIf { it.isNotBlank() }?.let(onParziale)
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        try {
            r.startListening(intent())
        } catch (e: Exception) {
            chiudi()
            onFine(null, "non riesco ad ascoltare")
        }
    }

    /** Il dito si e' alzato: il riconoscitore chiude e manda quello che ha capito. */
    fun finisci() {
        runCatching { rec?.stopListening() }
    }

    /** Ascolto buttato via, senza risultato. */
    fun annulla() = chiudi()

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

    private fun intent(): Intent = VoceCheck.intentGiapponese().apply {
        // Chi impara si ferma a pensare: si chiede di non chiudere l'ascolto alle prime pause (Google puo' ignorarlo).
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
    }

    companion object {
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
