package app.nihongo.media

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.mutableStateOf
import app.nihongo.data.Settings
import java.util.Locale

/**
 * La voce di Misaki: un solo motore di sintesi aperto per tutta l'app, con la voce scelta nel Controllo voce.
 * Senza una scelta usa il motore di Google (se manca, quello predefinito) con la voce giapponese di base.
 * Il motore predefinito del telefono non si tocca: il motore giusto si chiede per nome.
 */
object VoceMisaki {
    const val GOOGLE = "com.google.android.tts"

    /** Un filo piu' lenta del normale: chi impara segue meglio. Vale anche per le prove del Controllo voce. */
    const val VELOCITA = 0.9f

    /** Id del messaggio che Misaki sta leggendo, per mostrare "Ferma" sul tasto giusto. */
    val inCorso = mutableStateOf<String?>(null)

    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var pronto = false
    private var inAttesa: Pair<String, String>? = null

    /** Legge il testo con la voce di Misaki. Se il motore non e' ancora aperto lo apre e legge appena pronto. */
    fun parla(ctx: Context, id: String, testo: String) {
        if (testo.isBlank()) return
        val t = tts
        if (t != null && pronto) {
            dici(t, id, testo)
            return
        }
        inAttesa = id to testo
        inCorso.value = id
        if (t == null) apri(ctx.applicationContext)
    }

    fun ferma() {
        inAttesa = null
        runCatching { tts?.stop() }
        inCorso.value = null
    }

    /** Da chiamare quando cambia la voce scelta: alla prossima lettura si riapre il motore giusto. */
    fun ricarica() {
        ferma()
        runCatching { tts?.shutdown() }
        tts = null
        pronto = false
    }

    private fun apri(app: Context) {
        val motore = Settings.misakiMotore(app) ?: GOOGLE
        pronto = false
        val creato = arrayOfNulls<TextToSpeech>(1)
        // Se il motore chiesto non c'e', Android ripiega da solo su quello predefinito.
        val nuovo = TextToSpeech(app, { status ->
            main.post {
                val t = creato[0] ?: return@post
                if (tts !== t) return@post // nel frattempo e' stata scelta un'altra voce
                if (status == TextToSpeech.SUCCESS) {
                    pronto = true
                    applicaVoce(app, t)
                    val attesa = inAttesa
                    inAttesa = null
                    if (attesa != null) dici(t, attesa.first, attesa.second)
                } else {
                    inAttesa = null
                    inCorso.value = null
                    runCatching { t.shutdown() }
                    tts = null
                }
            }
        }, motore)
        nuovo.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = finito(utteranceId)

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = finito(utteranceId)
            override fun onError(utteranceId: String?, errorCode: Int) = finito(utteranceId)
            override fun onStop(utteranceId: String?, interrupted: Boolean) = finito(utteranceId)
        })
        creato[0] = nuovo
        tts = nuovo
    }

    private fun applicaVoce(app: Context, t: TextToSpeech) {
        val nome = Settings.misakiVoceNome(app)
        val voce = nome?.let { n -> runCatching { t.voices?.firstOrNull { it.name == n } }.getOrNull() }
        runCatching { if (voce != null) t.voice = voce else t.language = Locale.JAPAN }
        runCatching { t.setSpeechRate(VELOCITA) }
    }

    private fun dici(t: TextToSpeech, id: String, testo: String) {
        inCorso.value = id
        val esito = runCatching { t.speak(testo, TextToSpeech.QUEUE_FLUSH, null, id) }.getOrDefault(TextToSpeech.ERROR)
        if (esito != TextToSpeech.SUCCESS) inCorso.value = null
    }

    private fun finito(id: String?) {
        main.post { if (inCorso.value == id) inCorso.value = null }
    }
}
