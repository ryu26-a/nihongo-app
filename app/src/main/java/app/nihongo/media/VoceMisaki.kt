package app.nihongo.media

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.mutableStateOf
import app.nihongo.ai.Parlato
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

    /** Id della lettura messa in pausa: "Riprendi" ricomincia dalla frase a cui era arrivata. */
    val inPausa = mutableStateOf<String?>(null)

    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var pronto = false
    /** Quello da leggere appena il motore e' pronto. */
    private var inAttesa: ((TextToSpeech) -> Unit)? = null

    /** La lettura in corso (o in pausa), frase per frase: lingua ("it"/"ja") e testo. */
    private var lettura: List<Pair<String, String>> = emptyList()
    private var letturaId: String? = null
    /** La frase che sta leggendo adesso (la dice onStart). */
    private var corrente = 0
    /** Cambia a ogni lettura, pausa o stop: le notizie del motore su letture vecchie si ignorano. */
    private var generazione = 0

    /** Legge il testo con la voce di Misaki. Se il motore non e' ancora aperto lo apre e legge appena pronto. */
    fun parla(ctx: Context, id: String, testo: String) {
        if (testo.isBlank()) return
        parlaParti(ctx, id, listOf("ja" to testo))
    }

    /**
     * Legge pezzi in italiano ("it", con una voce italiana a velocita' normale) e in giapponese ("ja", con la voce di
     * Misaki), uno dopo l'altro e una frase alla volta (cosi' si puo' mettere in pausa e riprendere). Se il telefono
     * non ha la voce italiana, legge solo il giapponese.
     */
    fun parlaParti(ctx: Context, id: String, parti: List<Pair<String, String>>) {
        val frasi = Parlato.frasiDaLeggere(parti)
        if (frasi.isEmpty()) return
        val app = ctx.applicationContext
        inPausa.value = null
        esegui(ctx, id) { t ->
            val italiano = runCatching { t.isLanguageAvailable(Locale.ITALY) >= TextToSpeech.LANG_AVAILABLE }.getOrDefault(false)
            leggi(app, t, id, frasi.filter { it.first == "ja" || italiano }, 0)
        }
    }

    /** Pausa: si ferma subito e ricorda la frase a cui era arrivata. */
    fun pausa() {
        val id = inCorso.value ?: return
        if (id != letturaId || lettura.isEmpty()) {
            ferma()
            return
        }
        generazione++
        inAttesa = null
        runCatching { tts?.stop() }
        inCorso.value = null
        inPausa.value = id
    }

    /** Riprende la lettura in pausa dall'inizio della frase interrotta. */
    fun riprendi(ctx: Context) {
        val id = inPausa.value ?: return
        val frasi = lettura
        inPausa.value = null
        if (frasi.isEmpty()) return
        val da = corrente.coerceIn(0, frasi.lastIndex)
        val app = ctx.applicationContext
        esegui(ctx, id) { t -> leggi(app, t, id, frasi, da) }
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
        generazione++
        inAttesa = null
        runCatching { tts?.stop() }
        inCorso.value = null
        inPausa.value = null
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
            override fun onStart(utteranceId: String?) = iniziata(utteranceId)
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

    /** Legge le frasi da [da] in poi; ogni frase ha un id "lettura#generazione#indice". */
    private fun leggi(app: Context, t: TextToSpeech, id: String, frasi: List<Pair<String, String>>, da: Int) {
        generazione++
        val gen = generazione
        lettura = frasi
        letturaId = id
        corrente = da
        if (da >= frasi.size) {
            inCorso.value = null
            return
        }
        inCorso.value = id
        // voce e velocita' viaggiano con ogni richiesta: si cambiano prima di ogni frase e alla fine si torna a Misaki
        var riuscite = 0
        for (k in da until frasi.size) {
            val (lingua, testo) = frasi[k]
            runCatching {
                if (lingua == "it") {
                    t.language = Locale.ITALY
                    t.setSpeechRate(1.0f)
                } else {
                    applicaVoce(app, t)
                }
            }
            val modo = if (k == da) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val esito = runCatching { t.speak(testo, modo, null, "$id#$gen#$k") }.getOrDefault(TextToSpeech.ERROR)
            if (esito == TextToSpeech.SUCCESS) riuscite++
        }
        runCatching { applicaVoce(app, t) }
        if (riuscite == 0) inCorso.value = null
    }

    /** "lettura#generazione#indice" → (generazione, indice), null se non e' una delle nostre. */
    private fun pezzi(u: String?): Pair<Int, Int>? {
        if (u == null) return null
        val parti = u.split('#')
        if (parti.size < 3) return null
        val gen = parti[parti.size - 2].toIntOrNull() ?: return null
        val k = parti.last().toIntOrNull() ?: return null
        return gen to k
    }

    private fun iniziata(u: String?) {
        val (gen, k) = pezzi(u) ?: return
        main.post { if (gen == generazione) corrente = k }
    }

    private fun finito(u: String?) {
        val (gen, k) = pezzi(u) ?: return
        main.post {
            if (gen == generazione && k >= lettura.lastIndex) inCorso.value = null
        }
    }
}
