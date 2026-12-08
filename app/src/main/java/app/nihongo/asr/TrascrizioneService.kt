package app.nihongo.asr

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.nihongo.BuildConfigInfo
import app.nihongo.MainActivity
import app.nihongo.R
import app.nihongo.ai.TraduzioneEpisodio
import app.nihongo.core.Cue
import app.nihongo.core.JapaneseText
import app.nihongo.core.RapportoAsr
import app.nihongo.core.SottotitoliAudio
import app.nihongo.core.TagliAudio
import app.nihongo.data.Libreria
import app.nihongo.data.SecureStore
import app.nihongo.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException

/**
 * Genera i sottotitoli giapponesi di un episodio dal suo audio, sul telefono, senza internet: decodifica
 * l'audio, lo divide in pezzi di qualche minuto (tagliati nei silenzi) e li fa ascoltare ad Anime Whisper
 * uno alla volta. Gira come servizio in primo piano (notifica con avanzamento e "Annulla") e tiene sveglio
 * il processore. Se viene interrotto, la volta dopo riparte dai pezzi gia' fatti.
 */
class TrascrizioneService : Service() {

    enum class Fase { AUDIO, MODELLO, ASCOLTO, TRADUZIONE, FINITO, ERRORE, ANNULLATO }

    data class Stato(
        val episodioId: String,
        val titolo: String,
        val fase: Fase,
        /** 0..1 su tutto il lavoro. */
        val progresso: Float = 0f,
        val dettaglio: String = "",
        /** Stima del tempo che manca, -1 se non si sa ancora. */
        val restanteMs: Long = -1,
        val errore: String? = null,
        /** Testo da copiare e mandare a Claude: tempi, calore, motore (e l'errore, se c'e'). */
        val rapporto: String = "",
    ) {
        val inCorso: Boolean get() = fase == Fase.AUDIO || fase == Fase.MODELLO || fase == Fase.ASCOLTO || fase == Fase.TRADUZIONE
    }

    private class Annullato : Exception("annullato")
    private class Problema(messaggio: String) : Exception(messaggio)

    /** Batteria e calore in un momento del lavoro (per capire se il telefono rallenta scaldandosi). */
    private class Ambiente(val batteria: Int, val inCarica: Boolean, val gradi: Float, val calore: Int, val margine: Float) {
        fun breve(): String = RapportoAsr.ambiente(gradi, calore, margine)
        fun lungo(): String =
            (if (batteria >= 0) "batteria $batteria%, " else "") + (if (inCarica) "in carica, " else "non in carica, ") + breve()
    }

    /** Tempi di un lavoro, per il rapporto. -1 = fase non fatta (o riusata da un lavoro interrotto). */
    private class Misure {
        var inizio: Ambiente? = null
        var fine: Ambiente? = null
        var audioMs = -1L
        var modelloMs = -1L
        var ascoltoMs = -1L
        var totaleMs = -1L
        var durataS = 0.0
        var pezziPrima = 0
        val pezzi = ArrayList<String>()
        var traduzione = ""
        var motore = ""
        var caricamento = ""
    }

    companion object {
        private const val CANALE = "sottotitoli"
        private const val NOTIFICA = 4201
        private const val NOTIFICA_FINE = 4202
        private const val AVVIA = "app.nihongo.asr.AVVIA"
        private const val ANNULLA = "app.nihongo.asr.ANNULLA"
        private const val EXTRA_ID = "episodio"

        // Parametri scelti con il banco di prova (tools/asr, workflow "Prova trascrizione", 08/12/2026): VAD di
        // Silero, tratti di parlato separati da meno di 1,5 s raggruppati fino a 12 s, ogni gruppo ascoltato da solo.
        // Sull'audio di prova: CER 2,5% con 12 passate dell'encoder (una battuta alla volta: 4,4% con 55 passate),
        // battute tagliate nelle pause con scarti di ~0,2 s all'inizio.
        private const val BEAM = 0
        private const val SOGLIA_VAD = 0.5f
        private const val SILENZIO_MS = 100
        private const val MAX_PARLATO_S = 12f
        private const val UNISCI_MS = 1500
        private const val MAX_GRUPPO_S = 12f
        /** Pezzi di circa 4 minuti (in finestre da 100 ms), tagliati nel punto piu' quieto entro 30 s. */
        private const val PEZZO = 2400
        private const val CERCA = 300
        private const val LARGO = 5

        /** L'ultimo lavoro (in corso o finito): lo guarda la Libreria. */
        val stato = mutableStateOf<Stato?>(null)

        fun avvia(ctx: Context, episodioId: String) {
            val i = Intent(ctx, TrascrizioneService::class.java).setAction(AVVIA).putExtra(EXTRA_ID, episodioId)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun annulla(ctx: Context) {
            ctx.startService(Intent(ctx, TrascrizioneService::class.java).setAction(ANNULLA))
        }

        fun cartellaLavoro(ctx: Context, id: String) = File(ctx.filesDir, "asr/lavori/$id")
        private fun fileAudio(ctx: Context, id: String) = File(ctx.cacheDir, "asr/$id.f32")

        /** C'e' un lavoro interrotto da riprendere per questo episodio? */
        fun inSospeso(ctx: Context, id: String): Boolean = File(cartellaLavoro(ctx, id), "pezzi.json").exists()

        /** Via i file di un lavoro (quando l'episodio esce dalla libreria). */
        fun dimentica(ctx: Context, id: String) {
            cartellaLavoro(ctx, id).deleteRecursively()
            fileAudio(ctx, id).delete()
            fileRapporto(ctx, id).delete()
        }

        private fun fileRapporto(ctx: Context, id: String) = File(ctx.filesDir, "asr/rapporti/$id.txt")

        /** Il rapporto dell'ultima generazione di questo episodio (riuscita o no), se c'e'. */
        fun rapportoSalvato(ctx: Context, id: String): String? =
            try {
                fileRapporto(ctx, id).takeIf { it.exists() }?.readText()?.ifBlank { null }
            } catch (e: Exception) {
                null
            }

        fun threads(): Int = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(2, 6)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lavoro: Job? = null
    @Volatile private var annullato = false
    @Volatile private var maniglia = 0L
    private var sveglia: PowerManager.WakeLock? = null
    private var ultimaNotifica = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ANNULLA -> {
                annullato = true
                val h = maniglia
                if (h != 0L) WhisperNativo.annulla(h)
                if (lavoro?.isActive != true) fermaTutto()
            }
            AVVIA -> {
                val id = intent.getStringExtra(EXTRA_ID)
                primoPiano(notifica("Sottotitoli dall'audio", "Preparo…", -1f))
                if (id == null || lavoro?.isActive == true) return START_NOT_STICKY
                annullato = false
                lavoro = scope.launch { esegui(id) }
            }
            else -> fermaTutto()
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // limite di Android per i servizi di elaborazione (6 ore al giorno): ci si ferma, i pezzi fatti restano
        annullato = true
        val h = maniglia
        if (h != 0L) WhisperNativo.annulla(h)
    }

    override fun onDestroy() {
        scope.cancel()
        sveglia?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun primoPiano(n: android.app.Notification) {
        when {
            Build.VERSION.SDK_INT >= 35 -> startForeground(NOTIFICA, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
            Build.VERSION.SDK_INT >= 29 -> startForeground(NOTIFICA, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else -> startForeground(NOTIFICA, n)
        }
    }

    private fun fermaTutto() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun canale() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CANALE) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CANALE, "Sottotitoli dall'audio", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Avanzamento della trascrizione degli episodi"
                }
            )
        }
    }

    private fun notifica(titolo: String, testo: String, progresso: Float, inCorso: Boolean = true): android.app.Notification {
        canale()
        val apri = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(this, CANALE)
            .setSmallIcon(R.drawable.ic_notifica_sottotitoli)
            .setContentTitle(titolo)
            .setContentText(testo)
            .setStyle(NotificationCompat.BigTextStyle().bigText(testo))
            .setContentIntent(apri)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(inCorso)
        if (inCorso) {
            val stop = PendingIntent.getService(
                this, 1, Intent(this, TrascrizioneService::class.java).setAction(ANNULLA),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            b.addAction(0, "Annulla", stop)
            if (progresso < 0) b.setProgress(0, 0, true) else b.setProgress(1000, (progresso * 1000).toInt(), false)
        } else {
            b.setAutoCancel(true)
        }
        return b.build()
    }

    private fun aggiorna(s: Stato, forza: Boolean = false) {
        stato.value = s
        val ora = SystemClock.elapsedRealtime()
        if (!forza && ora - ultimaNotifica < 1000) return
        ultimaNotifica = ora
        val testo = buildString {
            append(s.dettaglio)
            if (s.restanteMs > 0) append(" · ancora ").append(durataBreve(s.restanteMs))
        }
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICA, notifica("«${s.titolo}»", testo, s.progresso))
    }

    private suspend fun esegui(id: String) {
        val ep = Libreria.trova(this, id)
        if (ep == null) {
            fermaTutto()
            return
        }
        val inizio = SystemClock.elapsedRealtime()
        val misure = Misure().apply { this.inizio = ambiente() }
        var descrizioneAudio = ""
        var pezzoInCorso = -1
        var s = Stato(id, ep.titolo, Fase.AUDIO, 0f, "Preparo l'audio…")
        aggiorna(s, forza = true)
        sveglia = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nihongo:trascrizione").apply { acquire(6 * 60 * 60 * 1000L) }
        try {
            WhisperNativo.motivoNonDisponibile?.let { throw Problema("Su questo telefono non si può: $it.") }
            if (!ModelloAsr.pronto(this)) throw Problema("Prima scarica il modello: Impostazioni → Sottotitoli dall'audio.")
            val dir = cartellaLavoro(this, id).apply { mkdirs() }
            val pcm = fileAudio(this, id).apply { parentFile?.mkdirs() }

            // 1. audio a 16 kHz (si riusa quello di un lavoro interrotto, se c'e' ancora)
            val fPezzi = File(dir, "pezzi.json")
            var pezzi = leggiPezzi(fPezzi)
            val campioniTot = pezzi.lastOrNull()?.second ?: 0L
            if (pezzi.isEmpty() || pcm.length() != campioniTot * 4) {
                val inizioAudio = SystemClock.elapsedRealtime()
                val audio = AudioEpisodio.decodifica(this, Uri.parse(ep.uri), ep.durataMs, pcm) { f ->
                    aggiorna(s.copy(progresso = 0.05f * f, dettaglio = "Preparo l'audio… ${(f * 100).toInt()}%").also { s = it })
                    !annullato
                }
                descrizioneAudio = audio.descrizione
                val tagli = TagliAudio.tagli(audio.energie, PEZZO, CERCA, LARGO)
                val bordi = ArrayList<Long>().apply {
                    add(0L)
                    tagli.forEach { add(it.toLong() * AudioEpisodio.FINESTRA) }
                    add(audio.campioni)
                }
                pezzi = (0 until bordi.size - 1).map { bordi[it] to bordi[it + 1] }.filter { it.second > it.first }
                if (pezzi.isEmpty()) throw Problema("Nel file non ho trovato audio da ascoltare.")
                scriviPezzi(fPezzi, pezzi, audio.descrizione)
                // i pezzi gia' fatti valgono solo con gli stessi tagli: se l'audio e' stato rifatto, si rifanno
                dir.listFiles { f -> f.name.startsWith("pezzo") }?.forEach { it.delete() }
                misure.audioMs = SystemClock.elapsedRealtime() - inizioAudio
            } else {
                descrizioneAudio = JSONObject(fPezzi.readText()).optString("audio")
            }
            if (annullato) throw Annullato()
            val totale = pezzi.last().second.toDouble()
            misure.durataS = totale / AudioEpisodio.HZ

            // 2. modello (qualche secondo: sono centinaia di MB)
            s = s.copy(fase = Fase.MODELLO, progresso = 0.05f, dettaglio = "Carico il modello…")
            aggiorna(s, forza = true)
            val inizioModello = SystemClock.elapsedRealtime()
            val h = WhisperNativo.apri(ModelloAsr.file(this).absolutePath, ModelloAsr.vad(this).absolutePath)
            if (h == 0L) throw Problema("Il modello non si apre: ${WhisperNativo.testo(WhisperNativo.erroreApertura())}")
            maniglia = h
            misure.modelloMs = SystemClock.elapsedRealtime() - inizioModello
            misure.motore = WhisperNativo.testo(WhisperNativo.info(h))
            misure.caricamento = RapportoAsr.caricamento(WhisperNativo.testo(WhisperNativo.registro()), 12)

            // 3. un pezzo alla volta
            val maxCampioni = pezzi.maxOf { it.second - it.first }
            val buf = ByteBuffer.allocateDirect((maxCampioni * 4).toInt()).order(ByteOrder.nativeOrder())
            val inizioAscolto = SystemClock.elapsedRealtime()
            val fattoPrima = pezzi.withIndex().filter { File(dir, "pezzo${it.index}.tsv").exists() }.sumOf { (it.value.second - it.value.first).toDouble() }
            var fattoOra = 0.0
            for ((k, p) in pezzi.withIndex()) {
                val out = File(dir, "pezzo$k.tsv")
                if (out.exists()) {
                    misure.pezziPrima++
                    continue
                }
                if (annullato) throw Annullato()
                pezzoInCorso = k
                val inizioPezzo = SystemClock.elapsedRealtime()
                val n = (p.second - p.first).toInt()
                leggiCampioni(pcm, p.first, n, buf)
                val guardia = scope.launch {
                    while (isActive) {
                        val qui = WhisperNativo.progresso(h) / 1000.0 * n
                        val fatto = (fattoPrima + fattoOra + qui) / totale
                        val trascorso = SystemClock.elapsedRealtime() - inizioAscolto
                        val nuovo = (fattoOra + qui) / totale
                        val restante = if (nuovo > 0.03 && trascorso > 20_000) (trascorso * (1 - fatto) / nuovo).toLong() else -1L
                        s = s.copy(
                            fase = Fase.ASCOLTO,
                            progresso = (0.05 + 0.95 * fatto).toFloat(),
                            dettaglio = "Ascolto l'episodio… ${(fatto * 100).toInt()}% (pezzo ${k + 1} di ${pezzi.size})",
                            restanteMs = restante,
                        )
                        aggiorna(s)
                        delay(500)
                    }
                }
                val risposta = try {
                    WhisperNativo.trascrivi(
                        h, buf, n, threads(), BEAM, SOGLIA_VAD, SILENZIO_MS, MAX_PARLATO_S, UNISCI_MS, MAX_GRUPPO_S,
                    )
                } finally {
                    guardia.cancel()
                }
                if (risposta == null) {
                    if (annullato) throw Annullato()
                    throw Problema("La trascrizione si è fermata: ${WhisperNativo.testo(WhisperNativo.errore(h))}")
                }
                val tmp = File(dir, "pezzo$k.tmp")
                tmp.writeBytes(risposta)
                if (!tmp.renameTo(out)) throw Problema("Non riesco a salvare il pezzo ${k + 1}.")
                fattoOra += n
                val rigaMisure = String(risposta, Charsets.UTF_8).lineSequence().firstOrNull { it.startsWith("#") }?.substring(1) ?: ""
                misure.pezzi += RapportoAsr.pezzo(
                    k + 1, pezzi.size, n.toDouble() / AudioEpisodio.HZ, SystemClock.elapsedRealtime() - inizioPezzo, rigaMisure,
                ) + " · " + ambiente().breve()
            }
            misure.ascoltoMs = SystemClock.elapsedRealtime() - inizioAscolto
            // il modello occupa centinaia di MB: si libera prima della traduzione
            maniglia = 0L
            WhisperNativo.chiudi(h)

            // 4. tutte le battute, nella libreria come i sottotitoli caricati da file
            val perPezzo = pezzi.mapIndexed { k, p ->
                val r = SottotitoliAudio.leggi(File(dir, "pezzo$k.tsv").readText())
                SottotitoliAudio.costruisci(r.segmenti, r.voci, p.first * 1000 / AudioEpisodio.HZ)
            }
            val cues: List<Cue> = SottotitoliAudio.unisciPezzi(perPezzo)
            if (cues.isEmpty()) throw Problema("Non ho sentito parlare nessuno nell'audio ($descrizioneAudio).")
            misure.totaleMs = SystemClock.elapsedRealtime() - inizio
            val audioDurata = durataBreve((misure.durataS * 1000).toLong())
            val tempoFatto = durataBreve(misure.totaleMs)
            val giapponese = JapaneseText.kanaRatio(cues)
            val nota = buildString {
                append("Sottotitoli generati dall'audio: qualche parola può essere sbagliata.")
                if (giapponese < 0.3) append(" Attenzione: le battute non sembrano giapponesi, forse la traccia audio è in un'altra lingua.")
            }
            // la traduzione di Claude segue le battute giapponesi di prima (stessi tempi): se rigenerando sono
            // cambiate, non combacia piu' e va rifatta; una traduzione presa da un file ha tempi suoi e resta
            val stesse = SottotitoliAudio.stesse(Libreria.battute(this, id, "ja"), cues)
            Libreria.salvaBattute(this, id, "ja", cues)
            val prima = Libreria.trova(this, id) ?: ep
            val diClaude = prima.traduzione == TraduzioneEpisodio.DESCRIZIONE
            val superata = diClaude && !stesse
            if (superata) Libreria.togliBattute(this, id, "tr")
            val attuale = prima.copy(
                stato = "pronto",
                subOrigine = "generati",
                subDettaglio = "${ModelloAsr.attuale.nome} sul telefono, $audioDurata di audio in $tempoFatto",
                battute = cues.size,
                nota = nota,
                traduzione = if (superata) "" else prima.traduzione,
            )
            Libreria.aggiorna(this, attuale)
            dir.deleteRecursively()
            pcm.delete()
            val fatto = "$audioDurata di audio in $tempoFatto, ${cues.size} battute"

            // 5. la traduzione in italiano, se il file non ne aveva una (la fa Claude: serve internet e la chiave)
            var traduzione = if (diClaude && stesse) ", uguali a prima: traduzione tenuta" else ""
            if (diClaude && stesse) misure.traduzione = "tenuta quella di prima (battute identiche)"
            if (superata) misure.traduzione = "tolta quella di prima (battute cambiate), senza chiave non si rifa'"
            if (attuale.traduzione.isBlank() && !SecureStore.loadApiKey(this).isNullOrBlank()) {
                s = s.copy(fase = Fase.TRADUZIONE, progresso = 0f, dettaglio = "Traduco in italiano con Claude…", restanteMs = -1)
                aggiorna(s, forza = true)
                val inizioTraduzione = SystemClock.elapsedRealtime()
                traduzione = try {
                    val righe = TraduzioneEpisodio.traduci(this, id) { f ->
                        if (annullato) throw Annullato()
                        aggiorna(s.copy(progresso = f, dettaglio = "Traduco in italiano con Claude… ${(f * 100).toInt()}%").also { s = it })
                    }
                    misure.traduzione = (if (superata) "rifatta (battute cambiate): " else "") +
                        "$righe battute in ${RapportoAsr.tempo(SystemClock.elapsedRealtime() - inizioTraduzione)} " +
                        "(${Settings.senseiModel(this)})"
                    ", con la traduzione in italiano"
                } catch (e: Annullato) {
                    misure.traduzione = "annullata"
                    " (traduzione annullata: si fa dalla scheda dell'episodio)"
                } catch (e: CancellationException) {
                    misure.traduzione = "annullata"
                    " (traduzione annullata: si fa dalla scheda dell'episodio)"
                } catch (e: Exception) {
                    misure.traduzione = "non riuscita: ${e.message ?: e.javaClass.simpleName}"
                    " (traduzione non riuscita: ${e.message ?: "errore"}; si riprova dalla scheda dell'episodio)"
                }
            }
            if (superata && traduzione.isEmpty()) traduzione = " (la traduzione di prima non combaciava più ed è stata tolta)"
            misure.fine = ambiente()
            val rapporto = rapporto(ep.titolo, descrizioneAudio, misure, "Esito: ${cues.size} battute in ${RapportoAsr.tempo(misure.totaleMs)}", false)
            salvaRapporto(id, rapporto)
            s = s.copy(fase = Fase.FINITO, progresso = 1f, dettaglio = fatto + traduzione, restanteMs = -1, rapporto = rapporto)
            stato.value = s
            fine("Sottotitoli pronti", "«${ep.titolo}»: ${cues.size} battute, $audioDurata di audio in $tempoFatto$traduzione.")
        } catch (e: Annullato) {
            // anche annullando si tiene il rapporto: se e' stato per la lentezza, i tempi dei pezzi fatti dicono perche'
            misure.fine = ambiente()
            misure.totaleMs = SystemClock.elapsedRealtime() - inizio
            val dove = if (pezzoInCorso >= 0) " durante il pezzo ${pezzoInCorso + 1}" else ""
            val rapporto = rapporto(ep.titolo, descrizioneAudio, misure, "Annullato dopo ${RapportoAsr.tempo(misure.totaleMs)}$dove", false)
            salvaRapporto(id, rapporto)
            stato.value = s.copy(
                fase = Fase.ANNULLATO, dettaglio = "Annullato: i pezzi già fatti restano, la prossima volta riparte da lì.",
                restanteMs = -1, rapporto = rapporto,
            )
            getSystemService(NotificationManager::class.java)?.cancel(NOTIFICA)
        } catch (e: CancellationException) {
            stato.value = s.copy(fase = Fase.ANNULLATO, dettaglio = "Annullato.", restanteMs = -1)
        } catch (e: Throwable) {
            val messaggio = when (e) {
                is Problema -> e.message ?: "errore"
                is OutOfMemoryError -> "Memoria insufficiente."
                else -> "${e.javaClass.simpleName}: ${e.message ?: ""}"
            }
            misure.fine = ambiente()
            misure.totaleMs = SystemClock.elapsedRealtime() - inizio
            val dove = if (pezzoInCorso >= 0) " (pezzo ${pezzoInCorso + 1})" else ""
            val rapporto = rapporto(ep.titolo, descrizioneAudio, misure, "Errore: $messaggio$dove", true)
            salvaRapporto(id, rapporto)
            stato.value = s.copy(fase = Fase.ERRORE, errore = messaggio, rapporto = rapporto, restanteMs = -1)
            fine("Sottotitoli non riusciti", "«${ep.titolo}»: $messaggio")
        } finally {
            val h = maniglia
            maniglia = 0L
            if (h != 0L) WhisperNativo.chiudi(h)
            sveglia?.let { if (it.isHeld) it.release() }
            sveglia = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun fine(titolo: String, testo: String) {
        getSystemService(NotificationManager::class.java)?.apply {
            cancel(NOTIFICA)
            notify(NOTIFICA_FINE, notifica(titolo, testo, 1f, inCorso = false))
        }
    }

    /** [esito]: la riga con com'e' finita; [conRegistro]: le ultime righe del registro di whisper.cpp (per gli errori). */
    private fun rapporto(titolo: String, audio: String, m: Misure, esito: String, conRegistro: Boolean): String {
        val registro = if (conRegistro && WhisperNativo.disponibile) WhisperNativo.testo(WhisperNativo.registro()).takeLast(4000) else ""
        return buildString {
            appendLine("Rapporto sottotitoli dall'audio (Nihongo ${BuildConfigInfo.versionName(this@TrascrizioneService)})")
            appendLine(
                "Telefono: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · " +
                    "${Runtime.getRuntime().availableProcessors()} core · ${threads()} thread",
            )
            appendLine("Episodio: «$titolo»")
            appendLine("Audio: ${audio.ifBlank { "non letto" }}" + if (m.durataS > 0) " · dura ${RapportoAsr.tempo((m.durataS * 1000).toLong())}" else "")
            appendLine(esito)
            appendLine(
                "Fasi: audio ${if (m.audioMs >= 0) RapportoAsr.tempo(m.audioMs) else "gia' pronto"} · " +
                    "modello ${RapportoAsr.tempo(m.modelloMs)} · ascolto ${RapportoAsr.tempo(m.ascoltoMs)}",
            )
            m.inizio?.let { appendLine("Inizio: ${it.lungo()}") }
            m.fine?.let { appendLine("Fine: ${it.lungo()}") }
            if (m.pezziPrima > 0) appendLine("Pezzi gia' fatti prima dell'interruzione: ${m.pezziPrima}")
            if (m.pezzi.isNotEmpty()) {
                appendLine("Pezzi (alla fine di ognuno: batteria e calore):")
                m.pezzi.forEach { appendLine("  $it") }
            }
            if (m.traduzione.isNotBlank()) appendLine("Traduzione: ${m.traduzione}")
            appendLine("Modello: ${ModelloAsr.attuale.file} · gruppi fino a ${MAX_GRUPPO_S.toInt()} s, pause sotto ${UNISCI_MS} ms")
            if (m.motore.isNotBlank()) appendLine("Motore: ${m.motore}")
            if (m.caricamento.isNotBlank()) {
                appendLine("Caricamento:")
                m.caricamento.lineSequence().filter { it.isNotBlank() }.forEach { appendLine("  $it") }
            }
            if (registro.isNotBlank()) {
                appendLine("--- registro di whisper.cpp ---")
                append(registro)
            }
        }.trimEnd()
    }

    private fun salvaRapporto(id: String, testo: String) {
        try {
            fileRapporto(this, id).apply { parentFile?.mkdirs() }.writeText(testo)
        } catch (e: Exception) {
            // il rapporto e' un aiuto: se non si salva, resta quello in memoria
        }
    }

    /** Batteria (livello, carica, temperatura) e stato termico di Android, adesso. */
    private fun ambiente(): Ambiente {
        val b = try {
            registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (e: Exception) {
            null
        }
        val livello = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scala = b?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val decimi = b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val inCarica = (b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val pm = getSystemService(PowerManager::class.java)
        val calore = if (Build.VERSION.SDK_INT >= 29 && pm != null) pm.currentThermalStatus else -1
        // NaN se non c'e' o se chiesto troppo spesso (piu' di una volta al secondo)
        val margine = if (Build.VERSION.SDK_INT >= 30 && pm != null) pm.getThermalHeadroom(0) else Float.NaN
        return Ambiente(
            batteria = if (livello >= 0 && scala > 0) livello * 100 / scala else -1,
            inCarica = inCarica,
            gradi = if (decimi != Int.MIN_VALUE) decimi / 10f else Float.NaN,
            calore = calore,
            margine = margine,
        )
    }

    private fun leggiPezzi(f: File): List<Pair<Long, Long>> {
        if (!f.exists()) return emptyList()
        return try {
            val a = JSONObject(f.readText()).getJSONArray("pezzi")
            (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getLong(0) to p.getLong(1) } }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun scriviPezzi(f: File, pezzi: List<Pair<Long, Long>>, audio: String) {
        val a = JSONArray()
        pezzi.forEach { a.put(JSONArray().put(it.first).put(it.second)) }
        f.writeText(JSONObject().put("pezzi", a).put("audio", audio).toString())
    }

    private fun leggiCampioni(pcm: File, inizio: Long, n: Int, buf: ByteBuffer) {
        buf.clear()
        buf.limit(n * 4)
        RandomAccessFile(pcm, "r").channel.use { ch ->
            var pos = inizio * 4
            while (buf.hasRemaining()) {
                val letti = ch.read(buf, pos)
                if (letti < 0) throw Problema("Il file dell'audio preparato è più corto del previsto.")
                pos += letti
            }
        }
        buf.flip()
    }
}

/** "12 min", "1 h 05 min", "40 s". */
fun durataBreve(ms: Long): String {
    val s = (ms + 500) / 1000
    return when {
        s < 60 -> "$s s"
        s < 3600 -> "${(s + 30) / 60} min"
        else -> "${s / 3600} h %02d min".format((s % 3600) / 60)
    }
}
