package app.nihongo.ui.screens

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nihongo.ai.Claude
import app.nihongo.ai.Misaki
import app.nihongo.ai.Parlato
import app.nihongo.core.Curriculum
import app.nihongo.data.ChatMsg
import app.nihongo.data.ChatStore
import app.nihongo.data.Quaderno
import app.nihongo.data.SecureStore
import app.nihongo.data.Settings
import app.nihongo.asr.ModelloAsr
import app.nihongo.asr.VoceWhisper
import app.nihongo.asr.WhisperNativo
import app.nihongo.media.AscoltoWhisper
import app.nihongo.media.Ascoltatore
import app.nihongo.media.VoceMisaki
import app.nihongo.ui.ControlliVoce
import app.nihongo.ui.MisakiAvatar
import app.nihongo.ui.Pal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Quanti messaggi recenti mandare a Claude a ogni turno (il resto lo ricorda il quaderno). */
private const val HISTORY_LIMIT = 40

class SenseiViewModel(app: Application) : AndroidViewModel(app) {
    val msgs = mutableStateListOf<ChatMsg>().apply { addAll(ChatStore.load(app)) }
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var needsKey by mutableStateOf(false)
        private set
    /** Messaggio verde quando una tappa viene superata. */
    var annuncio by mutableStateOf<String?>(null)
    /** Risposta di Misaki appena arrivata: in modalita' voce la schermata la legge ad alta voce. */
    var nuovaRisposta by mutableStateOf<ChatMsg?>(null)

    private val ctx get() = getApplication<Application>()

    init {
        Quaderno.carica(app)
    }

    fun send(text: String, hidden: Boolean = false) {
        val t = text.trim()
        if (t.isEmpty() || busy) return
        msgs.add(ChatMsg("user", t, hidden))
        ChatStore.save(ctx, msgs)
        ask()
    }

    fun startLesson() = send(Misaki.START_LESSON, hidden = true)

    /**
     * Interrogazione su un episodio: titolo e battute (giapponese, traduzione) arrivano a Misaki in un messaggio
     * nascosto. [generati] = sottotitoli scritti dall'app ascoltando l'audio (possono avere errori).
     */
    fun interrogaEpisodio(titolo: String, righe: List<Pair<String, String?>>, generati: Boolean = false) {
        if (righe.isEmpty()) return
        val testo = buildString {
            append(Misaki.START_EPISODIO).append(" «").append(titolo).append("»")
            if (generati) append(" ").append(Misaki.SUB_GENERATI)
            append("\n")
            righe.forEach { (ja, tr) ->
                append("- ").append(ja)
                if (!tr.isNullOrBlank()) append(" → ").append(tr)
                append('\n')
            }
        }
        send(testo, hidden = true)
    }

    fun startVerifica() {
        if (busy) return
        Quaderno.avviaVerifica(ctx)
        send(Misaki.START_VERIFICA, hidden = true)
    }

    /** Riprova dopo un errore: l'ultimo messaggio di Giuseppe e' gia' salvato. */
    fun retry() {
        if (!busy && msgs.lastOrNull()?.role == "user") ask()
    }

    fun newConversation() {
        if (busy) return
        msgs.clear()
        ChatStore.clear(ctx)
        error = null
        annuncio = null
    }

    private fun ask() {
        val key = SecureStore.loadApiKey(ctx)
        if (key.isNullOrBlank()) {
            needsKey = true
            error = "Manca la chiave API di Claude: inseriscila nelle Impostazioni."
            return
        }
        needsKey = false
        error = null
        busy = true
        val model = Settings.senseiModel(ctx)
        val annunciava = Quaderno.appenaSuperata != null
        val system = Misaki.systemPrompt(Quaderno.contestoPerMisaki(ctx), voce = Settings.modoVoce(ctx))
        val history = Claude.normalize(msgs.takeLast(HISTORY_LIMIT).map { Claude.Msg(it.role, it.text) })
        viewModelScope.launch {
            var superata: String? = null
            try {
                val reply = withContext(Dispatchers.IO) {
                    Claude.send(key, model, system, history, maxTokens = 1500)
                }
                val risposta = ChatMsg("assistant", reply.ifBlank { "…" })
                msgs.add(risposta)
                ChatStore.save(ctx, msgs)
                nuovaRisposta = risposta
                if (annunciava) Quaderno.annuncioFatto(ctx)
                Quaderno.leggiRegistro(reply)?.let { reg -> superata = Quaderno.applica(ctx, reg) }
            } catch (e: Claude.ApiError) {
                error = e.message
            } catch (e: Exception) {
                error = "Collegamento non riuscito: controlla internet e riprova."
            } finally {
                busy = false
            }
            superata?.let { id ->
                annuncio = "Tappa superata: ${Curriculum.byId(id)?.titolo ?: id}"
                send(Misaki.TAPPA_SUPERATA, hidden = true)
            }
        }
    }
}

@Composable
fun SenseiScreen(onOpenSettings: () -> Unit, onOpenPercorso: () -> Unit) {
    val vm: SenseiViewModel = viewModel()
    val ctx = LocalContext.current
    val showTranslation = remember { Settings.showTranslation(ctx) }
    var input by rememberSaveable { mutableStateOf("") }
    var confirmNew by remember { mutableStateOf(false) }
    val visible = vm.msgs.filter { !it.hidden }
    val listState = rememberLazyListState()
    @Suppress("UNUSED_VARIABLE") val v = Quaderno.versione // ridisegna l'intestazione quando cambia il quaderno
    val tappa = Quaderno.tappaAttuale()
    val numero = Curriculum.indexOf(tappa.id) + 1
    val inVerifica = Quaderno.tappe[tappa.id]?.verifica == true

    LaunchedEffect(visible.size, vm.busy) {
        val last = visible.size + (if (vm.busy) 1 else 0) - 1
        if (last >= 0) listState.animateScrollToItem(last)
    }

    // --- Interrogazione a voce ---
    var modoVoce by remember { mutableStateOf(Settings.modoVoce(ctx)) }
    var registrando by remember { mutableStateOf(false) }
    /** Turno aperto con un tocco: resta aperto finche' non si tocca di nuovo il tasto. */
    var aperto by remember { mutableStateOf(false) }
    var prontoAscolto by remember { mutableStateOf(false) }
    var parziale by remember { mutableStateOf("") }
    var livello by remember { mutableStateOf(0f) }
    var avvisoVoce by remember { mutableStateOf<String?>(null) }
    /** Turno chiuso: Whisper sta trascrivendo. */
    var trascrive by remember { mutableStateOf(false) }
    /** Il turno in corso usa il microfono bilingue (Whisper), non Google. */
    var turnoBilingue by remember { mutableStateOf(false) }
    // con il modello del microfono si risponde in giapponese o si chiede in italiano con lo stesso tasto
    val microfonoPronto = remember { if (VoceWhisper.pronto(ctx)) ModelloAsr.Stato.Pronto else ModelloAsr.Stato.Assente }
    val statoMicrofono by rememberStatoModello(0, ModelloAsr.voce(ctx), microfonoPronto)
    val bilingue = statoMicrofono is ModelloAsr.Stato.Pronto && WhisperNativo.disponibile
    val vibra = LocalHapticFeedback.current

    /** Fine di un turno (Google o Whisper): la risposta va a Misaki, oppure si dice cosa non ha funzionato. */
    val fineAscolto: (List<String>, String?) -> Unit = { trascrizioni, errore ->
        registrando = false
        aperto = false
        prontoAscolto = false
        trascrive = false
        parziale = ""
        if (trascrizioni.isNotEmpty()) {
            vm.send(Parlato.messaggioVocale(trascrizioni.first(), trascrizioni.drop(1)))
        } else {
            avvisoVoce = if (errore != null) "Non ho capito ($errore): riprova." else "Non ho sentito niente: riprova."
        }
    }
    val ascoltatore = remember {
        Ascoltatore(
            ctx = ctx,
            onPronto = { prontoAscolto = true },
            onParziale = { parziale = it },
            onLivello = { livello = it },
            onFine = fineAscolto,
        )
    }
    val ascoltoBilingue = remember {
        AscoltoWhisper(
            ctx = ctx,
            onPronto = { prontoAscolto = true },
            onLivello = { livello = it },
            onTrascrive = { trascrive = true },
            onFine = fineAscolto,
        )
    }
    val permessoMicrofono = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        avvisoVoce = if (ok) "Microfono concesso: ora tocca il tasto e parla." else "Senza microfono la risposta a voce non funziona."
    }

    fun avviaRegistrazione() {
        VoceMisaki.ferma() // il microfono non deve sentire Misaki
        avvisoVoce = null
        parziale = ""
        livello = 0f
        prontoAscolto = false
        trascrive = false
        // letto qui e non dallo stato della schermata: il gesto del tasto puo' tenere una copia vecchia
        turnoBilingue = VoceWhisper.pronto(ctx)
        registrando = true
        if (turnoBilingue) {
            // in Sensei si risponde in giapponese: e' la lingua che vince quando il modello e' incerto
            ascoltoBilingue.inizia("ja")
        } else {
            // le frasi giapponesi dell'ultimo messaggio di Misaki: chi risponde le riprende, il riconoscitore le aspetta
            val ultimaMisaki = vm.msgs.lastOrNull { it.role == "assistant" }?.text.orEmpty()
            ascoltatore.inizia(Parlato.testoParlato(ultimaMisaki).lines())
        }
    }

    /** Il turno e' finito (secondo tocco o dito alzato): parte la risposta. */
    fun finisciRegistrazione() {
        if (turnoBilingue) ascoltoBilingue.finisci() else ascoltatore.finisci()
    }

    // Quando il microfono e' pronto, una vibrazione corta: si puo' parlare.
    LaunchedEffect(prontoAscolto) {
        if (prontoAscolto && registrando) vibra.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun annullaRegistrazione(avviso: String?) {
        ascoltatore.annulla()
        ascoltoBilingue.annulla()
        registrando = false
        aperto = false
        prontoAscolto = false
        trascrive = false
        parziale = ""
        avvisoVoce = avviso
    }

    // Uscendo dalla scheda Misaki smette di parlare e di ascoltare.
    DisposableEffect(Unit) {
        onDispose {
            VoceMisaki.ferma()
            ascoltatore.annulla()
            ascoltoBilingue.annulla()
        }
    }

    // Il modello del microfono si carica appena serve (in modalita' voce) e si libera dopo.
    DisposableEffect(bilingue && modoVoce) {
        val usa = bilingue && modoVoce
        if (usa) VoceWhisper.usa(ctx)
        onDispose { if (usa) VoceWhisper.lascia() }
    }

    // In modalita' voce Misaki legge da sola la risposta appena arrivata.
    LaunchedEffect(vm.nuovaRisposta) {
        val m = vm.nuovaRisposta ?: return@LaunchedEffect
        vm.nuovaRisposta = null
        if (modoVoce && !registrando && System.currentTimeMillis() - m.time < 60_000) {
            VoceMisaki.parla(ctx, "m" + m.text.hashCode(), Parlato.testoParlato(m.text))
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        // Intestazione
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MisakiAvatar(48.dp)
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 12.dp)
                    .clickable { onOpenPercorso() }
            ) {
                Text("Misaki-sensei", color = Pal.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    (if (inVerifica) "Verifica · " else "Tappa $numero di ${Curriculum.TAPPE.size} · ") + tappa.titolo,
                    color = if (inVerifica) Pal.Yellow else Pal.Muted,
                    fontSize = 12.sp,
                    maxLines = 1,
                )
            }
            TextButton(onClick = onOpenPercorso) { Text("Percorso", color = Pal.Text, fontSize = 13.sp) }
            IconButton(onClick = { confirmNew = true }, enabled = vm.msgs.isNotEmpty() && !vm.busy) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Nuova conversazione", tint = Pal.Muted)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Pal.Surface2))

        vm.annuncio?.let { a ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .background(Pal.GreenSoft, RoundedCornerShape(12.dp))
                    .clickable { vm.annuncio = null }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("✓ $a", color = Pal.Green, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("ok", color = Pal.Muted, fontSize = 12.sp)
            }
        }

        // Messaggi
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (visible.isEmpty() && !vm.busy) {
                Column(
                    Modifier.fillMaxSize().padding(28.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    MisakiAvatar(72.dp)
                    Spacer(Modifier.height(16.dp))
                    Text("こんにちは", color = Pal.Text, fontSize = 22.sp)
                    Text("Sono Misaki, la tua insegnante.", color = Pal.Muted, fontSize = 14.sp)
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = { vm.startLesson() },
                        colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
                    ) { Text("Inizia la lezione", fontWeight = FontWeight.SemiBold) }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(visible) { m ->
                        if (m.role == "assistant") MisakiBubble(m.text, showTranslation) else UserBubble(m.text)
                    }
                    if (vm.busy) item(key = "typing") { TypingBubble() }
                }
            }
        }

        // Errore
        vm.error?.let { err ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .background(Pal.YellowSoft, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(err, color = Pal.Yellow, fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (vm.needsKey) {
                    TextButton(onClick = onOpenSettings) { Text("Impostazioni", color = Pal.Text) }
                } else {
                    TextButton(onClick = { vm.retry() }) { Text("Riprova", color = Pal.Text) }
                }
            }
        }

        // Scrittura oppure risposta a voce
        if (registrando) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Pal.Nav)
                    .padding(start = 18.dp, end = 18.dp, top = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            turnoBilingue && trascrive -> "Trascrivo quello che hai detto…"
                            !prontoAscolto -> "Un attimo…"
                            turnoBilingue && aperto ->
                                "Misaki ti ascolta, in giapponese o in italiano: quando hai finito tocca di nuovo il tasto"
                            turnoBilingue -> "Misaki ti ascolta, in giapponese o in italiano: lascia il tasto quando hai finito"
                            aperto -> "Misaki ti ascolta: parla con calma, poi tocca di nuovo il tasto"
                            else -> "Misaki ti ascolta: parla pure, anche con calma"
                        },
                        color = Pal.Text, fontSize = 14.sp, lineHeight = 19.sp,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { annullaRegistrazione(null) }) { Text("Annulla", color = Pal.Muted, fontSize = 13.sp) }
                }
                if (trascrive) {
                    LinearProgressIndicator(
                        modifier = Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp),
                        color = Pal.Accent,
                        trackColor = Pal.Surface2,
                    )
                } else {
                    // quanto forte arriva la voce: se la barra resta bassa, avvicina il telefono
                    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).background(Pal.Surface2, RoundedCornerShape(2.dp))) {
                        Box(
                            Modifier
                                .fillMaxWidth(if (prontoAscolto) livello.coerceIn(0.03f, 1f) else 0f)
                                .height(4.dp)
                                .background(Pal.Accent, RoundedCornerShape(2.dp))
                        )
                    }
                }
                if (parziale.isNotEmpty()) {
                    Text(parziale, color = Pal.Muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, modifier = Modifier.padding(top = 4.dp))
                }
            }
        } else if (avvisoVoce != null) {
            Text(
                avvisoVoce.orEmpty(),
                color = Pal.Yellow,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Pal.Nav)
                    .clickable { avvisoVoce = null }
                    .padding(start = 18.dp, end = 18.dp, top = 10.dp),
            )
        }
        // Pausa e Ferma mentre Misaki parla
        ControlliVoce(Modifier.background(Pal.Nav).padding(top = 6.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .background(Pal.Nav)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    if (registrando) annullaRegistrazione("Ascolto annullato.")
                    modoVoce = !modoVoce
                    Settings.setModoVoce(ctx, modoVoce)
                    avvisoVoce = if (modoVoce) {
                        "Tocca il tasto e parla, poi toccalo di nuovo per inviare (oppure tienilo premuto e lascia). " +
                            "Misaki ti legge le domande."
                    } else {
                        null
                    }
                },
            ) {
                Icon(
                    if (modoVoce) Icons.Outlined.Keyboard else Icons.Filled.Mic,
                    contentDescription = if (modoVoce) "Scrivi" else "Rispondi a voce",
                    tint = if (modoVoce) Pal.Muted else Pal.Accent,
                )
            }
            if (modoVoce) {
                val attivo = !vm.busy && !trascrive
                Box(
                    Modifier
                        .weight(1f)
                        .height(52.dp)
                        .background(
                            when {
                                registrando -> Pal.AccentSoft
                                attivo -> Pal.Accent
                                else -> Pal.Surface2
                            },
                            RoundedCornerShape(26.dp),
                        )
                        .border(1.dp, if (registrando) Pal.Accent else Pal.Nav, RoundedCornerShape(26.dp))
                        .pointerInput(attivo) {
                            detectTapGestures(onPress = {
                                if (!attivo) return@detectTapGestures
                                if (registrando) {
                                    // secondo tocco: il turno aperto si chiude e parte la risposta
                                    if (aperto && !trascrive) {
                                        aperto = false
                                        finisciRegistrazione()
                                    }
                                    return@detectTapGestures
                                }
                                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) !=
                                    PackageManager.PERMISSION_GRANTED
                                ) {
                                    permessoMicrofono.launch(Manifest.permission.RECORD_AUDIO)
                                    return@detectTapGestures
                                }
                                if (!VoceWhisper.pronto(ctx) && !SpeechRecognizer.isRecognitionAvailable(ctx)) {
                                    avvisoVoce = "Il riconoscimento vocale non è disponibile: apri il Controllo voce nelle Impostazioni."
                                    return@detectTapGestures
                                }
                                val inizio = System.currentTimeMillis()
                                avviaRegistrazione()
                                tryAwaitRelease()
                                when {
                                    !registrando -> aperto = false // l'ascolto e' gia' finito da solo
                                    // un tocco: il turno resta aperto finche' non si tocca di nuovo
                                    System.currentTimeMillis() - inizio < 400 -> aperto = true
                                    // tenuto premuto: lasciando il dito si invia
                                    else -> finisciRegistrazione()
                                }
                            })
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (registrando && aperto) Icons.Filled.Stop else Icons.Filled.Mic,
                            contentDescription = null,
                            tint = when {
                                registrando -> Pal.Accent
                                attivo -> Pal.Bg
                                else -> Pal.Faint
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                trascrive -> "Trascrivo…"
                                registrando && aperto -> "Tocca per inviare"
                                registrando -> "Lascia per inviare"
                                attivo -> "Tocca e parla"
                                else -> "Misaki sta scrivendo…"
                            },
                            color = when {
                                registrando -> Pal.Accent
                                attivo -> Pal.Bg
                                else -> Pal.Faint
                            },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            } else {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Scrivi in giapponese…", color = Pal.Faint) },
                    maxLines = 4,
                    shape = RoundedCornerShape(22.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Pal.Accent,
                        unfocusedBorderColor = Pal.Line,
                        focusedContainerColor = Pal.Surface,
                        unfocusedContainerColor = Pal.Surface,
                        cursorColor = Pal.Accent,
                    ),
                )
                Spacer(Modifier.size(8.dp))
                Box(
                    Modifier
                        .size(48.dp)
                        .background(if (input.isBlank() || vm.busy) Pal.Surface2 else Pal.Accent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    IconButton(
                        onClick = {
                            VoceMisaki.ferma()
                            vm.send(input)
                            input = ""
                        },
                        enabled = input.isNotBlank() && !vm.busy,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Invia",
                            tint = if (input.isBlank() || vm.busy) Pal.Faint else Pal.Bg,
                        )
                    }
                }
            }
        }
    }

    if (confirmNew) {
        AlertDialog(
            onDismissRequest = { confirmNew = false },
            title = { Text("Nuova conversazione?") },
            text = { Text("La conversazione attuale viene cancellata da questo telefono. Il quaderno dei progressi resta.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.newConversation()
                    confirmNew = false
                }) { Text("Cancella", color = Pal.Accent) }
            },
            dismissButton = { TextButton(onClick = { confirmNew = false }) { Text("Annulla") } },
            containerColor = Pal.Surface,
        )
    }
}

/** Le righe di Misaki: giapponese grande, "→" traduzione, "✎" correzione, istruzioni in italiano piu' piccole. */
@Composable
private fun MisakiBubble(text: String, showTranslation: Boolean) {
    val ctx = LocalContext.current
    val parlato = remember(text) { Parlato.testoParlato(text) }
    val id = remember(text) { "m" + text.hashCode() }
    Row(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .widthIn(max = 320.dp)
                .background(Pal.Surface, RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    text.lines()
                        .map { it.trimEnd() }
                        .filter { it.isNotBlank() && !it.trimStart().startsWith(Misaki.REGISTRO_PREFIX) }
                        .forEach { line ->
                            when {
                                line.startsWith(Misaki.TRANSLATION_PREFIX) -> if (showTranslation) {
                                    Text(
                                        line.removePrefix(Misaki.TRANSLATION_PREFIX).trim(),
                                        color = Pal.Muted,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                    )
                                }
                                line.startsWith(Misaki.NOTE_PREFIX) -> Text(
                                    line.removePrefix(Misaki.NOTE_PREFIX).trim(),
                                    color = Pal.Yellow,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Pal.YellowSoft, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                                Parlato.rigaItaliana(line) -> Text(line, color = Pal.TextSoft, fontSize = 15.sp, lineHeight = 21.sp)
                                else -> Text(line, color = Pal.Text, fontSize = 19.sp, lineHeight = 28.sp)
                            }
                        }
                }
            }
            if (parlato.isNotEmpty()) {
                // Legge ad alta voce solo le righe giapponesi, con la voce scelta nel Controllo voce.
                val attivo = VoceMisaki.inCorso.value == id
                TextButton(
                    onClick = { if (attivo) VoceMisaki.ferma() else VoceMisaki.parla(ctx, id, parlato) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .align(Alignment.End)
                        .height(32.dp),
                ) {
                    Icon(
                        if (attivo) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        tint = if (attivo) Pal.Accent else Pal.Muted,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (attivo) "Ferma" else "Ascolta", color = if (attivo) Pal.Accent else Pal.Muted, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    val trascrizione = Parlato.trascrizione(text)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Column(
            Modifier
                .widthIn(max = 300.dp)
                .background(Pal.AccentSoft, RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp))
                .border(1.dp, Pal.AccentLine, RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            if (trascrizione != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Mic, contentDescription = null, tint = Pal.Accent, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("detto a voce", color = Pal.Muted, fontSize = 11.sp)
                }
            }
            SelectionContainer {
                if (trascrizione != null) {
                    Text(trascrizione, color = Pal.TextSoft, fontSize = 15.sp, lineHeight = 21.sp)
                } else {
                    Text(text, color = Pal.Text, fontSize = 17.sp, lineHeight = 24.sp)
                }
            }
        }
    }
}

@Composable
private fun TypingBubble() {
    Row(
        Modifier
            .background(Pal.Surface, RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(16.dp), color = Pal.Accent, strokeWidth = 2.dp)
        Spacer(Modifier.size(10.dp))
        Text("Misaki sta scrivendo…", color = Pal.Muted, fontSize = 13.sp)
    }
}
