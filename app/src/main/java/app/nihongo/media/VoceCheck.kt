package app.nihongo.media

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.StatFs
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.annotation.RequiresApi
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Controllo di cosa c'e' sul telefono per la parte parlata: riconoscimento vocale, voci, risorse per Whisper.
 * Niente esce dal telefono: si interrogano solo i servizi installati.
 */
object VoceCheck {
    data class Servizio(val pacchetto: String, val nome: String)

    /** Le app che offrono il riconoscimento vocale ad altre app (RecognitionService). */
    fun serviziRiconoscimento(ctx: Context): List<Servizio> {
        val pm = ctx.packageManager
        val intent = Intent(RecognitionService.SERVICE_INTERFACE)
        val list = try {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentServices(intent, 0)
            }
        } catch (e: Exception) {
            emptyList()
        }
        return list.map { Servizio(it.serviceInfo.packageName, it.loadLabel(pm).toString()) }.distinctBy { it.pacchetto }
    }

    /** Il servizio di riconoscimento scelto nelle impostazioni del telefono (se leggibile). */
    fun servizioPredefinito(ctx: Context): String? = try {
        android.provider.Settings.Secure.getString(ctx.contentResolver, "voice_recognition_service")?.substringBefore('/')
    } catch (e: Exception) {
        null
    }

    fun intentGiapponese(): Intent = intentLingua("ja-JP")

    /** Riconoscimento nella lingua chiesta ("ja-JP", "it-IT"), con piu' trascrizioni possibili. */
    fun intentLingua(lingua: String): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, lingua)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
    }

    /**
     * Chiede al riconoscitore quali lingue sa (Android 13+). Restituisce una descrizione leggibile,
     * oppure null se non risponde entro 6 secondi.
     */
    @RequiresApi(33)
    suspend fun supportoLingue(ctx: Context, sulTelefono: Boolean): String? = withTimeoutOrNull(6000) {
        suspendCancellableCoroutine { cont ->
            val rec = try {
                if (sulTelefono) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else SpeechRecognizer.createSpeechRecognizer(ctx)
            } catch (e: Exception) {
                cont.resume("non si apre (${e.javaClass.simpleName})")
                return@suspendCancellableCoroutine
            }
            cont.invokeOnCancellation { runCatching { rec.destroy() } }
            try {
                rec.checkRecognitionSupport(intentGiapponese(), ctx.mainExecutor, object : RecognitionSupportCallback {
                    override fun onSupportResult(s: RecognitionSupport) {
                        val inst = s.installedOnDeviceLanguages
                        val online = s.onlineLanguages
                        val scaricabili = s.supportedOnDeviceLanguages
                        val inArrivo = s.pendingOnDeviceLanguages
                        fun ja(l: List<String>) = l.any { it.lowercase(Locale.ROOT).startsWith("ja") }
                        val testo = when {
                            ja(inst) -> "giapponese INSTALLATO sul telefono"
                            ja(online) -> "giapponese solo ONLINE"
                            ja(inArrivo) -> "giapponese in download"
                            ja(scaricabili) -> "giapponese scaricabile (non ancora installato)"
                            inst.isEmpty() && online.isEmpty() && scaricabili.isEmpty() -> "non dichiara le lingue che sa"
                            else -> "giapponese NON tra le lingue (" + (inst + online).take(6).joinToString(", ") + ")"
                        }
                        runCatching { rec.destroy() }
                        if (cont.isActive) cont.resume(testo)
                    }

                    override fun onError(error: Int) {
                        runCatching { rec.destroy() }
                        if (cont.isActive) cont.resume("non risponde (${nomeErrore(error)})")
                    }
                })
            } catch (e: Exception) {
                runCatching { rec.destroy() }
                if (cont.isActive) cont.resume("controllo non riuscito (${e.javaClass.simpleName})")
            }
        }
    }

    /** Apre un motore di voce (null = quello predefinito). Null se non parte entro 8 secondi. */
    suspend fun apriTts(ctx: Context, motore: String?): TextToSpeech? {
        val holder = arrayOfNulls<TextToSpeech>(1)
        val ok = withTimeoutOrNull(8000) {
            suspendCancellableCoroutine<Boolean> { cont ->
                holder[0] = TextToSpeech(ctx, { status -> if (cont.isActive) cont.resume(status == TextToSpeech.SUCCESS) }, motore)
            }
        }
        return if (ok == true) {
            holder[0]
        } else {
            runCatching { holder[0]?.shutdown() }
            null
        }
    }

    /** Le voci giapponesi di un motore: prima quelle pronte senza internet, poi quelle online, poi da scaricare. */
    fun vociGiapponesi(tts: TextToSpeech): List<Voice> = try {
        tts.voices?.filter { it.locale.language == "ja" }?.sortedWith(compareBy<Voice>({ gruppo(it) }, { it.name }))
            ?: emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    fun daScaricare(v: Voice): Boolean = v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true

    fun prontaOffline(v: Voice): Boolean = !v.isNetworkConnectionRequired && !daScaricare(v)

    /** 0 pronta senza internet, 1 solo online, 2 da scaricare. */
    fun gruppo(v: Voice): Int = when {
        daScaricare(v) -> 2
        v.isNetworkConnectionRequired -> 1
        else -> 0
    }

    fun linguaGiapponese(tts: TextToSpeech): Int = try {
        tts.isLanguageAvailable(Locale.JAPAN)
    } catch (e: Exception) {
        TextToSpeech.LANG_NOT_SUPPORTED
    }

    fun descriviLingua(code: Int): String = when (code) {
        TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE, TextToSpeech.LANG_COUNTRY_AVAILABLE, TextToSpeech.LANG_AVAILABLE -> "giapponese disponibile"
        TextToSpeech.LANG_MISSING_DATA -> "giapponese da scaricare"
        TextToSpeech.LANG_NOT_SUPPORTED -> "giapponese non supportato"
        else -> "risposta sconosciuta ($code)"
    }

    fun descriviVoce(v: Voice): String = buildString {
        append(v.name)
        append(" · qualità ").append(qualita(v.quality))
        append(if (v.isNetworkConnectionRequired) " · online" else " · offline")
        if (daScaricare(v)) append(" · da scaricare")
    }

    private fun qualita(q: Int): String = when {
        q >= Voice.QUALITY_VERY_HIGH -> "molto alta"
        q >= Voice.QUALITY_HIGH -> "alta"
        q >= Voice.QUALITY_NORMAL -> "normale"
        q >= Voice.QUALITY_LOW -> "bassa"
        else -> "molto bassa"
    }

    fun nomeErrore(code: Int): String = when (code) {
        1 -> "rete lenta"
        2 -> "errore di rete"
        3 -> "errore del microfono"
        4 -> "errore del server"
        5 -> "errore del servizio sul telefono"
        6 -> "non ho sentito parlare"
        7 -> "nessuna parola riconosciuta"
        8 -> "riconoscitore occupato"
        9 -> "permesso del microfono mancante"
        10 -> "troppe richieste"
        11 -> "server disconnesso"
        12 -> "lingua non supportata"
        13 -> "lingua non disponibile (va scaricata)"
        14 -> "non sa dire quali lingue supporta"
        else -> "codice $code"
    }

    data class Telefono(val modello: String, val android: String, val abi: String, val ramGb: Double, val liberoGb: Double, val core: Int) {
        /** Whisper (modello "small", circa 0,5 GB) regge su arm64 con almeno 4 GB di RAM e 2 GB liberi. */
        val reggeWhisper: Boolean get() = abi.contains("arm64") && ramGb >= 4 && liberoGb >= 2
    }

    fun telefono(ctx: Context): Telefono {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val libero = try {
            StatFs(ctx.filesDir.absolutePath).availableBytes
        } catch (e: Exception) {
            -1L
        }
        return Telefono(
            modello = "${Build.MANUFACTURER} ${Build.MODEL}",
            android = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            abi = Build.SUPPORTED_ABIS.joinToString(", "),
            ramGb = mi.totalMem / 1073741824.0,
            liberoGb = libero / 1073741824.0,
            core = Runtime.getRuntime().availableProcessors(),
        )
    }
}
