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
    /** Quello da leggere appena il motore e' pronto. */
    private var inAttesa: ((TextToSpeech) -> Unit)? = null

    /** Legge il testo con la voce di Misaki. Se il motore non e' ancora aperto lo apre e legge appena pronto. */
    fun parla(ctx: Context, id: String, testo: String) {
        if (testo.isBlank()) return
        esegui(ctx, id) { t -> dici(t, id, testo) }
    }

    /**
     * Legge una risposta della professoressa in classe: pezzi in italiano ("it", con una voce italiana a velocita'
     * normale) e in giapponese ("ja", con la voce di Misaki), uno dopo l'altro. Se il telefono non ha la voce
     * italiana, legge solo il giapponese.
     */
    fun parlaParti(ctx: Context, id: String, parti: List<Pair<String, String>>) {
        if (parti.none { it.second.isNotBlank() }) return
        val app = ctx.applicationContext
        esegui(ctx, id) { t -> diciParti(app, t, id, parti) }
    }

    private fun esegui(ctx: Context, id: String, azione: (TextToSpeech) -> Unit) {
        val t = tts
        if (t != null && pronto) {
            azione(t)
            return
        }
        inAttesa = azione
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
                    attesa?.invoke(t)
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

    private fun diciParti(app: Context, t: TextToSpeech, id: String, parti: List<Pair<String, String>>) {
        val italiano = runCatching { t.isLanguageAvailable(Locale.ITALY) >= TextToSpeech.LANG_AVAILABLE }.getOrDefault(false)
        val daDire = parti.filter { it.second.isNotBlank() && (it.first == "ja" || italiano) }
        if (daDire.isEmpty()) {
            inCorso.value = null
            return
        }
        inCorso.value = id
        // voce e velocita' viaggiano con ogni richiesta: si cambiano prima di ogni pezzo e alla fine si torna a Misaki
        var riuscite = 0
        daDire.forEachIndexed { k, (lingua, testo) ->
            runCatching {
                if (lingua == "it") {
                    t.language = Locale.ITALY
                    t.setSpeechRate(1.0f)
                } else {
                    applicaVoce(app, t)
                }
            }
            val u = if (k == daDire.lastIndex) id else "$id~$k"
            val modo = if (k == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val esito = runCatching { t.speak(testo, modo, null, u) }.getOrDefault(TextToSpeech.ERROR)
            if (esito == TextToSpeech.SUCCESS) riuscite++
        }
        runCatching { applicaVoce(app, t) }
        if (riuscite == 0) inCorso.value = null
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
