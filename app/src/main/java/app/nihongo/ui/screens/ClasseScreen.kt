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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nihongo.ai.Claude
import app.nihongo.ai.Misaki
import app.nihongo.ai.Parlato
import app.nihongo.ai.Professoressa
import app.nihongo.core.Curriculum
import app.nihongo.core.Lezioni
import app.nihongo.data.ChatMsg
import app.nihongo.data.ChatStore
import app.nihongo.data.Classe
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
import app.nihongo.ui.ScreenTitle
import app.nihongo.ui.SectionLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Quanti messaggi della lezione mandare a Claude (una lezione intera ci sta; il prompt e la storia vanno in cache). */
private const val LIMITE_STORIA = 100

/** Dopo quanto tempo fermo si propone "Riprendi da dove eravamo". */
private const val PAUSA_LUNGA_MS = 2 * 60 * 60 * 1000L

/** I colori della lavagna: ardesia verde, cornice di legno, gesso. */
private val Ardesia = Color(0xFF1F3A30)
private val Cornice = Color(0xFF6B4E2E)
private val Gesso = Color(0xFFF2F0E6)
private val GessoTenue = Color(0xFFB9C7BE)

class ClasseViewModel(app: Application) : AndroidViewModel(app) {
    /** La lezione aperta. */
    var lezioneId by mutableStateOf<String?>(null)
        private set
    val msgs = mutableStateListOf<ChatMsg>()
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var needsKey by mutableStateOf(false)
        private set
    /** Risposta di Misaki appena arrivata: la schermata la legge ad alta voce. */
    var nuovaRisposta by mutableStateOf<ChatMsg?>(null)
    /** La lingua in cui Misaki aspetta la risposta ("it" o "ja", dal suo REGISTRO): il microfono ascolta in quella. */
    var linguaAttesa by mutableStateOf("ja")
        private set

    /** Il prompt di questa sessione: resta identico finche' la lezione e' aperta, cosi' Claude lo tiene in cache. */
    @Volatile private var system: String? = null
    private val ctx get() = getApplication<Application>()

    fun apri(id: String) {
        if (lezioneId == id) return
        lezioneId = id
        msgs.clear()
        msgs.addAll(ChatStore.load(ctx, Classe.nomeChat(id)))
        system = null
        error = null
        linguaAttesa = msgs.lastOrNull { it.role == "assistant" }
            ?.let { Professoressa.leggiRegistro(it.text)?.risposta } ?: "ja"
    }

    fun inizia() {
        val id = lezioneId ?: return
        if (busy) return
        Classe.inizia(ctx, id)
        send(Professoressa.messaggioInizio(), hidden = true)
    }

    fun riprendi() = send(Professoressa.messaggioRipresa(), hidden = true)

    fun chiudi() = send(Professoressa.messaggioChiusura(), hidden = true)

    /** Si ricomincia la lezione da capo (la conversazione si cancella). */
    fun rifai() {
        val id = lezioneId ?: return
        if (busy) return
        Classe.ricomincia(ctx, id)
        msgs.clear()
        system = null
        error = null
        linguaAttesa = "ja"
    }

    fun send(text: String, hidden: Boolean = false) {
        val id = lezioneId ?: return
        val t = text.trim()
        if (t.isEmpty() || busy) return
        msgs.add(ChatMsg("user", t, hidden))
        ChatStore.save(ctx, Classe.nomeChat(id), msgs)
        ask(id)
    }

    /** Riprova dopo un errore: l'ultimo messaggio di Giuseppe e' gia' salvato. */
    fun retry() {
        val id = lezioneId ?: return
        if (!busy && msgs.lastOrNull()?.role == "user") ask(id)
    }

    private fun prompt(id: String): String = system ?: run {
        Classe.carica(ctx)
        val speciale = Classe.libera(id)
        val episodio = speciale?.takeIf { it.episodio != null }?.let {
            Professoressa.LezioneSuEpisodio(it.argomento, it.righe, it.generati)
        }
        Professoressa.systemPrompt(
            lezione = Lezioni.byId(id),
            argomento = speciale?.argomento,
            titoloTappa = Classe.titoloTappa(id),
            precedenti = Classe.riassunti(3, tranne = id),
            quaderno = Classe.contesto(ctx),
            episodio = episodio,
        ).also { system = it }
    }

    private fun ask(id: String) {
        val key = SecureStore.loadApiKey(ctx)
        if (key.isNullOrBlank()) {
            needsKey = true
            error = "Manca la chiave API di Claude: inseriscila nelle Impostazioni."
            return
        }
        needsKey = false
        error = null
        busy = true
        val nome = Classe.nomeChat(id)
        val model = Settings.senseiModel(ctx)
        val history = Claude.normalize(msgs.takeLast(LIMITE_STORIA).map { Claude.Msg(it.role, it.text) })
        viewModelScope.launch {
            try {
                val reply = withContext(Dispatchers.IO) {
                    // il contesto legge episodi, battute e kanji: fuori dal thread principale
                    val sys = prompt(id)
                    Claude.send(key, model, sys, history, maxTokens = 2000, cache = true)
                }
                val risposta = ChatMsg("assistant", reply.ifBlank { "…" })
                if (lezioneId == id) {
                    msgs.add(risposta)
                    ChatStore.save(ctx, nome, msgs)
                    nuovaRisposta = risposta
                } else {
                    // nel frattempo e' stata aperta un'altra lezione: la risposta va comunque nella sua
                    ChatStore.save(ctx, nome, ChatStore.load(ctx, nome) + risposta)
                }
                Professoressa.leggiRegistro(reply)?.let { reg ->
                    if (lezioneId == id) reg.risposta?.let { linguaAttesa = it }
                    Classe.applica(ctx, id, reg)
                }
            } catch (e: Claude.ApiError) {
                error = e.message
            } catch (e: Exception) {
                error = "Collegamento non riuscito: controlla internet e riprova."
            } finally {
                busy = false
            }
        }
    }
}

private fun giorno(ms: Long) = SimpleDateFormat("dd/MM", Locale.ITALIAN).format(Date(ms))

/** Come sta una lezione, in una riga: "fatta il 08/12", "in corso · spiegazione", "". */
private fun statoBreve(id: String): String {
    val s = Classe.stato(id)
    return when {
        s.stato == "in_corso" -> "in corso" + if (s.fase.isNotEmpty()) " · ${nomeFase(s.fase)}" else ""
        s.fattaIl > 0 -> "fatta il ${giorno(s.fattaIl)}"
        else -> ""
    }
}

private fun nomeFase(fase: String) = when (fase) {
    "apertura" -> "ripasso"
    "spiegazione" -> "spiegazione"
    "pratica" -> "pratica"
    "chiusura" -> "riepilogo"
    else -> fase
}

/** La scheda «Classe»: la prossima lezione, la lezione libera, le lezioni su episodi e il programma completo. */
@Composable
fun ClasseScreen(onApri: (String) -> Unit) {
    val ctx = LocalContext.current
    remember { Classe.carica(ctx); 0 }
    @Suppress("UNUSED_VARIABLE") val v = Classe.versione // ridisegna quando cambia il registro
    var argomento by rememberSaveable { mutableStateOf("") }
    var daTogliere by remember { mutableStateOf<String?>(null) }
    val prossima = Classe.prossima()
    val speciali = Classe.libere.take(8)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { ScreenTitle("In classe", kicker = "教室") }

        // Prossima lezione del programma
        item {
            Column(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .background(Pal.Surface, RoundedCornerShape(18.dp))
                    .border(1.dp, Pal.AccentLine, RoundedCornerShape(18.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MisakiAvatar(40.dp)
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        SectionLabel("Prossima lezione")
                        Text(
                            Classe.titolo(prossima.id),
                            color = Pal.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp,
                        )
                    }
                }
                Curriculum.byId(prossima.tappa)?.let { t ->
                    Text("Tappa: ${t.titolo}", color = Pal.Muted, fontSize = 13.sp)
                }
                prossima.punti.forEach { p ->
                    Text("· $p", color = Pal.TextSoft, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = { onApri(prossima.id) },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
                ) {
                    Text(if (Classe.inCorso(prossima.id)) "Continua la lezione" else "Entra in classe", fontWeight = FontWeight.SemiBold)
                }
                Text(
                    "${Classe.fatte()} lezioni fatte su ${Lezioni.TUTTE.size}. Puoi interrompere Misaki quando vuoi, " +
                        "per fare domande in italiano o in giapponese.",
                    color = Pal.Faint, fontSize = 12.sp, lineHeight = 17.sp,
                )
            }
        }

        // Lezione libera
        item {
            Column(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp)
                    .fillMaxWidth()
                    .background(Pal.Surface, RoundedCornerShape(18.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SectionLabel("Lezione libera")
                Text(
                    "Scegli tu l'argomento: Misaki prepara una lezione su quello.",
                    color = Pal.TextSoft, fontSize = 14.sp, lineHeight = 19.sp,
                )
                OutlinedTextField(
                    value = argomento,
                    onValueChange = { argomento = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Es. il keigo, i verbi di movimento, ordinare un ramen", color = Pal.Faint, fontSize = 14.sp) },
                    maxLines = 3,
                    shape = RoundedCornerShape(14.dp),
                    colors = campoColori(),
                )
                Button(
                    onClick = {
                        val id = Classe.nuovaLibera(ctx, argomento)
                        argomento = ""
                        onApri(id)
                    },
                    enabled = argomento.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
                ) { Text("Inizia la lezione libera", fontWeight = FontWeight.SemiBold) }
                Text(
                    "Una lezione su un episodio la apri dalla Libreria (scheda dell'episodio) o dal player.",
                    color = Pal.Faint, fontSize = 12.sp, lineHeight = 17.sp,
                )
            }
        }

        // Lezioni fuori programma (libere ed episodi)
        if (speciali.isNotEmpty()) {
            item { SectionLabel("Le tue lezioni fuori programma", Modifier.padding(start = 20.dp, top = 22.dp, bottom = 6.dp)) }
            items(speciali, key = { it.id }) { l ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onApri(l.id) }
                        .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Bollino(l.id, if (l.episodio != null) "▶" else "?")
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(Classe.titolo(l.id), color = Pal.Text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val st = statoBreve(l.id)
                        Text(if (st.isEmpty()) "creata il ${giorno(l.creataIl)}" else st, color = Pal.Muted, fontSize = 12.sp)
                    }
                    IconButton(onClick = { daTogliere = l.id }) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Togli", tint = Pal.Faint)
                    }
                }
            }
        }

        // Il programma, tappa per tappa
        item { SectionLabel("Il programma", Modifier.padding(start = 20.dp, top = 22.dp, bottom = 2.dp)) }
        Curriculum.TAPPE.forEachIndexed { i, tappa ->
            val lezioni = Lezioni.diTappa(tappa.id)
            if (lezioni.isNotEmpty()) {
                item(key = "tappa_${tappa.id}") {
                    Text(
                        "Tappa ${i + 1} · ${tappa.titolo}",
                        color = Pal.Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 2.dp),
                    )
                }
                items(lezioni, key = { it.id }) { l ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onApri(l.id) }
                            .padding(horizontal = 20.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Bollino(l.id, "${Lezioni.indexOf(l.id) + 1}", prossima = l.id == prossima.id)
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(l.titolo, color = Pal.Text, fontSize = 15.sp, lineHeight = 20.sp)
                            val st = statoBreve(l.id)
                            if (st.isNotEmpty()) Text(st, color = Pal.Muted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    daTogliere?.let { id ->
        AlertDialog(
            onDismissRequest = { daTogliere = null },
            title = { Text("Togliere la lezione?") },
            text = { Text("«${Classe.titolo(id)}» e la sua conversazione vengono cancellate da questo telefono.") },
            confirmButton = {
                TextButton(onClick = {
                    Classe.togliLibera(ctx, id)
                    daTogliere = null
                }) { Text("Togli", color = Pal.Accent) }
            },
            dismissButton = { TextButton(onClick = { daTogliere = null }) { Text("Annulla") } },
            containerColor = Pal.Surface,
        )
    }
}

/** Il tondino davanti a una lezione: ✓ fatta, pieno se in corso, bordato se e' la prossima. */
@Composable
private fun Bollino(id: String, testo: String, prossima: Boolean = false) {
    val fatta = Classe.fatta(id)
    val inCorso = Classe.inCorso(id)
    Box(
        Modifier
            .size(34.dp)
            .background(
                when {
                    inCorso -> Pal.AccentSoft
                    fatta -> Pal.GreenSoft
                    else -> Pal.Surface2
                },
                CircleShape,
            )
            .border(1.dp, if (inCorso || prossima) Pal.Accent else Color.Transparent, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (fatta && !inCorso) {
            Icon(Icons.Filled.Check, contentDescription = "Fatta", tint = Pal.Green, modifier = Modifier.size(18.dp))
        } else {
            Text(testo, color = if (inCorso) Pal.Accent else Pal.TextSoft, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun campoColori() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Pal.Accent,
    unfocusedBorderColor = Pal.Line,
    focusedContainerColor = Pal.Surface,
    unfocusedContainerColor = Pal.Surface,
    cursorColor = Pal.Accent,
)

/**
 * La lezione, a tutto schermo: Misaki spiega, scrive alla lavagna e fa domande; Giuseppe la interrompe quando vuole,
 * scrivendo o parlando in italiano o in giapponese.
 */
@Composable
fun LezioneScreen(id: String, onBack: () -> Unit, onApriImpostazioni: () -> Unit) {
    val vm: ClasseViewModel = viewModel()
    val ctx = LocalContext.current
    LaunchedEffect(id) { vm.apri(id) }
    remember { Classe.carica(ctx); 0 }
    @Suppress("UNUSED_VARIABLE") val v = Classe.versione
    val stato = Classe.stato(id)
    val lezione = Lezioni.byId(id)
    val speciale = Classe.libera(id)
    val aperta = vm.lezioneId == id
    val visibili = if (aperta) vm.msgs.filter { !it.hidden } else emptyList()
    val listState = rememberLazyListState()
    var input by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var confermaRifai by remember { mutableStateOf(false) }
    var voce by remember { mutableStateOf(Settings.classeVoce(ctx)) }
    val showTranslation = remember { Settings.showTranslation(ctx) }

    LaunchedEffect(visibili.size, vm.busy) {
        val ultimo = visibili.size + (if (vm.busy) 1 else 0) - 1
        if (ultimo >= 0) listState.animateScrollToItem(ultimo)
    }

    // --- Voce: un solo microfono. Con il modello del microfono (Whisper sul telefono) capisce l'italiano e il
    // giapponese insieme; senza, ascolta con Google nella lingua che Misaki si aspetta (si cambia mentre ascolta). ---
    var registrando by remember { mutableStateOf(false) }
    /** Turno aperto con un tocco: resta aperto finche' non si tocca di nuovo il microfono. */
    var aperto by remember { mutableStateOf(false) }
    var linguaAscolto by remember { mutableStateOf(Ascoltatore.GIAPPONESE) }
    var prontoAscolto by remember { mutableStateOf(false) }
    var parziale by remember { mutableStateOf("") }
    var livello by remember { mutableStateOf(0f) }
    var avvisoVoce by remember { mutableStateOf<String?>(null) }
    /** Turno chiuso: Whisper sta trascrivendo. */
    var trascrive by remember { mutableStateOf(false) }
    /** Il turno in corso usa il microfono bilingue (Whisper), non Google. */
    var turnoBilingue by remember { mutableStateOf(false) }
    var versioneMicrofono by remember { mutableIntStateOf(0) }
    val microfonoPronto = remember { if (VoceWhisper.pronto(ctx)) ModelloAsr.Stato.Pronto else ModelloAsr.Stato.Assente }
    val statoMicrofono by rememberStatoModello(versioneMicrofono, ModelloAsr.voce(ctx), microfonoPronto)
    val bilingue = statoMicrofono is ModelloAsr.Stato.Pronto && WhisperNativo.disponibile
    val vibra = LocalHapticFeedback.current

    /** Fine di un turno (Google o Whisper): la frase va a Misaki, oppure si dice cosa non ha funzionato. */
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
        avvisoVoce = if (ok) "Microfono concesso: ora tocca il microfono e parla." else "Senza microfono si puo' solo scrivere."
    }

    fun inizioAscolto(lingua: String): Boolean {
        if (!aperta || vm.busy) return false
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permessoMicrofono.launch(Manifest.permission.RECORD_AUDIO)
            return false
        }
        val conWhisper = bilingue
        if (!conWhisper && !SpeechRecognizer.isRecognitionAvailable(ctx)) {
            avvisoVoce = "Il riconoscimento vocale non è disponibile: apri il Controllo voce nelle Impostazioni."
            return false
        }
        VoceMisaki.ferma() // il microfono non deve sentire Misaki
        avvisoVoce = null
        parziale = ""
        livello = 0f
        prontoAscolto = false
        trascrive = false
        linguaAscolto = lingua
        turnoBilingue = conWhisper
        registrando = true
        if (conWhisper) {
            // italiano e giapponese insieme; se il modello e' incerto vince la lingua che Misaki si aspetta
            ascoltoBilingue.inizia(vm.linguaAttesa)
        } else {
            val ultimaMisaki = vm.msgs.lastOrNull { it.role == "assistant" }?.text.orEmpty()
            ascoltatore.inizia(Parlato.testoParlato(ultimaMisaki).lines(), lingua)
        }
        return true
    }

    /** Il turno e' finito (secondo tocco o dito alzato): parte la frase. */
    fun finisciAscolto() {
        if (turnoBilingue) ascoltoBilingue.finisci() else ascoltatore.finisci()
    }

    /** La lingua del microfono: quella che Misaki si aspetta (si cambia mentre ascolta). */
    val linguaMicrofono = if (vm.linguaAttesa == "it") Ascoltatore.ITALIANO else Ascoltatore.GIAPPONESE

    /**
     * Dito giu' sul microfono. Se un turno e' gia' aperto (era bastato un tocco), questo tocco lo chiude e la frase
     * parte; altrimenti comincia l'ascolto nella lingua [lingua]. True se e' cominciato un ascolto.
     */
    fun premuto(lingua: String): Boolean {
        if (registrando) {
            if (aperto && !trascrive) {
                aperto = false
                finisciAscolto()
            }
            return false
        }
        return inizioAscolto(lingua)
    }

    /** Dito su: dopo un tocco il turno resta aperto; dopo averlo tenuto premuto, si invia. */
    fun rilasciato(durataMs: Long) {
        when {
            !registrando -> aperto = false // l'ascolto e' gia' finito da solo
            durataMs < 400 -> aperto = true
            else -> finisciAscolto()
        }
    }

    fun annullaAscolto() {
        ascoltatore.annulla()
        ascoltoBilingue.annulla()
        registrando = false
        aperto = false
        prontoAscolto = false
        trascrive = false
        parziale = ""
    }

    /** Misaki si aspettava l'altra lingua: si riascolta da capo nella lingua giusta (il turno resta aperto o tenuto). */
    fun cambiaLingua() {
        val altra = if (linguaAscolto == Ascoltatore.ITALIANO) Ascoltatore.GIAPPONESE else Ascoltatore.ITALIANO
        val eraAperto = aperto
        ascoltatore.annulla()
        registrando = false
        if (inizioAscolto(altra)) aperto = eraAperto
    }

    LaunchedEffect(prontoAscolto) {
        if (prontoAscolto && registrando) vibra.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    // Uscendo dalla lezione Misaki smette di parlare e di ascoltare.
    DisposableEffect(Unit) {
        onDispose {
            VoceMisaki.ferma()
            ascoltatore.annulla()
            ascoltoBilingue.annulla()
        }
    }

    // Il modello del microfono si carica appena si entra (il primo ascolto non aspetta) e si libera dopo.
    DisposableEffect(bilingue) {
        if (bilingue) VoceWhisper.usa(ctx)
        onDispose { if (bilingue) VoceWhisper.lascia() }
    }

    // Misaki legge da sola la risposta appena arrivata (italiano e giapponese, ciascuno con la sua voce).
    LaunchedEffect(vm.nuovaRisposta) {
        val m = vm.nuovaRisposta ?: return@LaunchedEffect
        vm.nuovaRisposta = null
        // mai sopra il microfono: se sta gia' ascoltando, la risposta resta da leggere col tasto Ascolta
        if (voce && !registrando && System.currentTimeMillis() - m.time < 60_000) {
            VoceMisaki.parlaParti(ctx, "c" + m.text.hashCode(), Parlato.partiDaLeggere(m.text))
        }
    }

    /** Si scrive o si tocca una domanda lampo: Misaki smette di leggere e risponde. */
    fun invia(testo: String) {
        VoceMisaki.ferma()
        vm.send(testo)
    }

    val faseTesto = when {
        visibili.isEmpty() -> "Non ancora iniziata"
        stato.stato == "fatta" -> "Lezione completata"
        stato.fase == "spiegazione" && lezione != null && stato.punto > 0 -> "Spiegazione · punto ${stato.punto} di ${lezione.punti.size}"
        stato.fase == "spiegazione" && stato.punto > 0 -> "Spiegazione · punto ${stato.punto}"
        stato.fase.isNotEmpty() -> nomeFase(stato.fase).replaceFirstChar { it.uppercase() }
        else -> "In corso"
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Pal.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Barra in alto
        Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro", tint = Pal.Text) }
            Column(Modifier.weight(1f)) {
                Text(Classe.titolo(id), color = Pal.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(faseTesto, color = if (stato.stato == "fatta") Pal.Green else Pal.Muted, fontSize = 12.sp)
            }
            IconButton(onClick = {
                voce = !voce
                Settings.setClasseVoce(ctx, voce)
                if (!voce) VoceMisaki.ferma()
            }) {
                Icon(
                    if (voce) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                    contentDescription = if (voce) "Misaki legge ad alta voce" else "Voce spenta",
                    tint = if (voce) Pal.Accent else Pal.Muted,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Altro", tint = Pal.Muted) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Chiudi la lezione (riepilogo)") },
                        enabled = visibili.isNotEmpty() && !vm.busy && stato.stato != "fatta",
                        onClick = {
                            menu = false
                            vm.chiudi()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Rifai la lezione da capo") },
                        enabled = visibili.isNotEmpty() && !vm.busy,
                        onClick = {
                            menu = false
                            confermaRifai = true
                        },
                    )
                }
            }
        }
        Fasi(if (visibili.isEmpty()) "" else if (stato.stato == "fatta") "fatta" else stato.fase)
        Box(Modifier.fillMaxWidth().height(1.dp).background(Pal.Surface2))

        // La lezione
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (aperta && visibili.isEmpty() && !vm.busy) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    MisakiAvatar(64.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        lezione?.titolo ?: speciale?.argomento ?: "Lezione",
                        color = Pal.Text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, lineHeight = 25.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    when {
                        lezione != null -> {
                            Text("Programma di oggi", color = Pal.Muted, fontSize = 13.sp)
                            lezione.punti.forEachIndexed { i, p ->
                                Text("${i + 1}. $p", color = Pal.TextSoft, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                        speciale?.episodio != null -> Text(
                            "Misaki prepara una lezione sulle ${speciale?.righe?.size ?: 0} battute dell'episodio che hai scelto.",
                            color = Pal.TextSoft, fontSize = 14.sp, lineHeight = 19.sp,
                        )
                        else -> Text(
                            "Misaki prepara un programma su questo argomento e te lo presenta all'inizio.",
                            color = Pal.TextSoft, fontSize = 14.sp, lineHeight = 19.sp,
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = { vm.inizia() },
                        colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
                    ) { Text("Inizia la lezione", fontWeight = FontWeight.SemiBold) }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Interrompila quando vuoi: scrivi, oppure tocca il microfono, parla e toccalo di nuovo.",
                        color = Pal.Faint, fontSize = 12.sp, lineHeight = 17.sp,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(visibili) { m ->
                        if (m.role == "assistant") {
                            BollaProfessoressa(m.text, showTranslation)
                        } else {
                            BollaStudente(m.text)
                        }
                    }
                    if (vm.busy) item(key = "scrive") { Scrive() }
                    val ultimo = visibili.lastOrNull()
                    if (!vm.busy && ultimo != null && stato.stato != "fatta" &&
                        System.currentTimeMillis() - ultimo.time > PAUSA_LUNGA_MS
                    ) {
                        item(key = "riprendi") {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Button(
                                    onClick = { vm.riprendi() },
                                    colors = ButtonDefaults.buttonColors(containerColor = Pal.AccentSoft, contentColor = Pal.Accent),
                                ) { Text("Riprendi da dove eravamo") }
                            }
                        }
                    }
                    if (stato.stato == "fatta" && !vm.busy) {
                        item(key = "fatta") {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .background(Pal.GreenSoft, RoundedCornerShape(14.dp))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("✓ Lezione completata", color = Pal.Green, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                if (stato.riassunto.isNotBlank()) Text(stato.riassunto, color = Pal.TextSoft, fontSize = 13.sp, lineHeight = 18.sp)
                                Text(
                                    "Le parole nuove sono nel quaderno: Misaki te le fa esercitare nella scheda Sensei. " +
                                        "Puoi ancora farle domande qui sotto.",
                                    color = Pal.Muted, fontSize = 12.sp, lineHeight = 17.sp,
                                )
                                TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) { Text("Torna al programma", color = Pal.Green) }
                            }
                        }
                    }
                }
            }
        }

        // Errore
        vm.error?.let { err ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .background(Pal.YellowSoft, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(err, color = Pal.Yellow, fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (vm.needsKey) {
                    TextButton(onClick = onApriImpostazioni) { Text("Impostazioni", color = Pal.Text) }
                } else {
                    TextButton(onClick = { vm.retry() }) { Text("Riprova", color = Pal.Text) }
                }
            }
        }

        // Sta ascoltando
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
                                "Ti ascolto, in italiano o in giapponese: quando hai finito tocca di nuovo il microfono"
                            turnoBilingue -> "Ti ascolto, in italiano o in giapponese: lascia il tasto quando hai finito"
                            linguaAscolto == Ascoltatore.ITALIANO && aperto ->
                                "Misaki ti ascolta in italiano: parla con calma, poi tocca di nuovo il microfono"
                            linguaAscolto == Ascoltatore.ITALIANO -> "Misaki ti ascolta in italiano: parla pure"
                            aperto -> "Misaki ti ascolta in giapponese: parla con calma, poi tocca di nuovo il microfono"
                            else -> "Misaki ti ascolta in giapponese: parla pure, anche con calma"
                        },
                        color = Pal.Text, fontSize = 14.sp, lineHeight = 19.sp,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { annullaAscolto() }) { Text("Annulla", color = Pal.Muted, fontSize = 13.sp) }
                }
                // con Google la lingua l'ha scelta Misaki; per parlare nell'altra, un tocco qui e si riascolta da capo
                if (!turnoBilingue) {
                    TextButton(onClick = { cambiaLingua() }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                        Text(
                            if (linguaAscolto == Ascoltatore.ITALIANO) "Voglio parlare in giapponese" else "Voglio parlare in italiano",
                            color = Pal.Accent, fontSize = 13.sp,
                        )
                    }
                }
                if (trascrive) {
                    LinearProgressIndicator(
                        modifier = Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp),
                        color = Pal.Accent,
                        trackColor = Pal.Surface2,
                    )
                } else {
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

        // Finche' manca il modello del microfono: una riga per scaricarlo (poi il microfono capisce le due lingue)
        if (!bilingue && !registrando) {
            RigaScaricaMicrofono(
                statoMicrofono,
                onScarica = {
                    ModelloAsr.scarica(ctx, ModelloAsr.voce(ctx))
                    versioneMicrofono++
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Pal.Nav)
                    .padding(start = 18.dp, end = 8.dp, top = 6.dp),
            )
        }

        // Domande lampo, come alzare la mano in classe
        val pronta = aperta && visibili.isNotEmpty() && !vm.busy
        Row(
            Modifier
                .fillMaxWidth()
                .background(Pal.Nav)
                .horizontalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Lampo("Non ho capito", pronta) { invia("Non ho capito, me lo spieghi in un altro modo?") }
            Lampo("Un altro esempio", pronta) { invia("Mi fai un altro esempio?") }
            Lampo("Approfondisci", pronta) { invia("Puoi approfondire questo punto? Voglio capirlo bene.") }
            Lampo("Andiamo avanti", pronta) { invia("Ho capito, andiamo avanti.") }
        }

        // Microfono e scrittura
        Row(
            Modifier
                .fillMaxWidth()
                .background(Pal.Nav)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // un solo microfono: con Whisper italiano e giapponese insieme; con Google la lingua che Misaki si
            // aspetta (scritta sotto), che si cambia mentre ascolta
            TastoMicrofono(
                etichetta = when {
                    (if (registrando) turnoBilingue else bilingue) -> "IT·日本"
                    (if (registrando) linguaAscolto else linguaMicrofono) == Ascoltatore.ITALIANO -> "IT"
                    else -> "日本"
                },
                abilitato = aperta && !vm.busy && !trascrive,
                inUso = registrando,
                aperto = aperto,
                onPremuto = { premuto(linguaMicrofono) },
                onRilasciato = { rilasciato(it) },
            )
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Scrivi una domanda o una risposta…", color = Pal.Faint, fontSize = 14.sp) },
                maxLines = 4,
                shape = RoundedCornerShape(22.dp),
                colors = campoColori(),
                trailingIcon = {
                    IconButton(
                        onClick = {
                            invia(input)
                            input = ""
                        },
                        enabled = input.isNotBlank() && aperta && !vm.busy && visibili.isNotEmpty(),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Invia",
                            tint = if (input.isBlank() || vm.busy || visibili.isEmpty()) Pal.Faint else Pal.Accent,
                        )
                    }
                },
            )
        }
    }

    if (confermaRifai) {
        AlertDialog(
            onDismissRequest = { confermaRifai = false },
            title = { Text("Rifare la lezione da capo?") },
            text = { Text("La conversazione di questa lezione viene cancellata. Le parole già salvate nel quaderno restano.") },
            confirmButton = {
                TextButton(onClick = {
                    VoceMisaki.ferma()
                    vm.rifai()
                    confermaRifai = false
                }) { Text("Rifai", color = Pal.Accent) }
            },
            dismissButton = { TextButton(onClick = { confermaRifai = false }) { Text("Annulla") } },
            containerColor = Pal.Surface,
        )
    }
}

/** Le fasi della lezione in fila: quella in corso e' accesa. */
@Composable
private fun Fasi(fase: String) {
    val nomi = listOf("apertura" to "Ripasso", "spiegazione" to "Spiegazione", "pratica" to "Pratica", "chiusura" to "Riepilogo")
    val attuale = Professoressa.FASI.indexOf(fase)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        nomi.forEachIndexed { i, (_, nome) ->
            val colore = when {
                fase == "fatta" -> Pal.Green
                i == attuale -> Pal.Accent
                attuale >= 0 && i < attuale -> Pal.TextSoft
                else -> Pal.Faint
            }
            Column(Modifier.weight(1f)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(if (fase == "fatta" || (attuale >= 0 && i <= attuale)) colore else Pal.Surface2, RoundedCornerShape(2.dp))
                )
                Text(nome, color = colore, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp), maxLines = 1)
            }
        }
    }
}

/** Una domanda lampo: si tocca e parte, come alzare la mano. */
@Composable
private fun Lampo(testo: String, abilitato: Boolean, onClick: () -> Unit) {
    Text(
        testo,
        color = if (abilitato) Pal.Text else Pal.Faint,
        fontSize = 13.sp,
        modifier = Modifier
            .background(Pal.Surface, RoundedCornerShape(18.dp))
            .border(1.dp, if (abilitato) Pal.Line else Pal.Surface2, RoundedCornerShape(18.dp))
            .clickable(enabled = abilitato, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/**
 * Microfono con la lingua scritta sotto: un tocco apre il turno e un altro tocco lo chiude e invia; oppure lo si tiene
 * premuto mentre si parla e si lascia per inviare.
 */
@Composable
private fun TastoMicrofono(
    etichetta: String,
    abilitato: Boolean,
    inUso: Boolean,
    aperto: Boolean,
    onPremuto: () -> Boolean,
    onRilasciato: (Long) -> Unit,
) {
    // il gesto resta lo stesso finche' non cambia "abilitato": le azioni si leggono sempre aggiornate
    val premutoAggiornato by rememberUpdatedState(onPremuto)
    val rilasciatoAggiornato by rememberUpdatedState(onRilasciato)
    Box(
        Modifier
            .size(54.dp)
            .background(
                when {
                    inUso -> Pal.AccentSoft
                    abilitato -> Pal.Accent
                    else -> Pal.Surface2
                },
                CircleShape,
            )
            .border(1.dp, if (inUso) Pal.Accent else Color.Transparent, CircleShape)
            .pointerInput(abilitato) {
                detectTapGestures(onPress = {
                    if (!abilitato) return@detectTapGestures
                    if (!premutoAggiornato()) return@detectTapGestures
                    val inizio = System.currentTimeMillis()
                    tryAwaitRelease()
                    rilasciatoAggiornato(System.currentTimeMillis() - inizio)
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        val colore = when {
            inUso -> Pal.Accent
            abilitato -> Pal.Bg
            else -> Pal.Faint
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                if (inUso && aperto) Icons.Filled.Stop else Icons.Filled.Mic,
                contentDescription = if (inUso && aperto) "Tocca per inviare" else "Tocca e parla ($etichetta)",
                tint = colore,
                modifier = Modifier.size(20.dp),
            )
            Text(etichetta, color = colore, fontSize = 10.sp, fontWeight = FontWeight.Bold, lineHeight = 11.sp)
        }
    }
}

/** Una risposta della professoressa: testo, lavagna, correzioni; le righe giapponesi si toccano per ascoltarle. */
@Composable
private fun BollaProfessoressa(text: String, showTranslation: Boolean) {
    val ctx = LocalContext.current
    val blocchi = remember(text) { Parlato.blocchi(text) }
    val parti = remember(text) { Parlato.partiDaLeggere(text) }
    val id = remember(text) { "c" + text.hashCode() }
    val ascolta: (String) -> Unit = { riga ->
        val pulita = Parlato.pulisci(riga)
        if (pulita.isNotBlank()) VoceMisaki.parla(ctx, "r" + pulita.hashCode(), pulita)
    }
    Row(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .widthIn(max = 340.dp)
                .background(Pal.Surface, RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            blocchi.forEach { b ->
                if (b.lavagna) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .background(Ardesia, RoundedCornerShape(12.dp))
                            .border(3.dp, Cornice, RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("LAVAGNA", color = GessoTenue, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                        b.righe.forEach { RigaClasse(it, lavagna = true, showTranslation = showTranslation, onAscolta = ascolta) }
                    }
                } else {
                    b.righe.forEach { RigaClasse(it, lavagna = false, showTranslation = showTranslation, onAscolta = ascolta) }
                }
            }
            if (parti.isNotEmpty()) {
                val attivo = VoceMisaki.inCorso.value == id
                TextButton(
                    onClick = { if (attivo) VoceMisaki.ferma() else VoceMisaki.parlaParti(ctx, id, parti) },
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

/** Una riga di una risposta in classe, con i colori della bolla o della lavagna. */
@Composable
private fun RigaClasse(riga: String, lavagna: Boolean, showTranslation: Boolean, onAscolta: (String) -> Unit) {
    when {
        riga.startsWith(Misaki.TRANSLATION_PREFIX) -> if (showTranslation || lavagna) {
            Text(
                riga.removePrefix(Misaki.TRANSLATION_PREFIX).trim(),
                color = if (lavagna) GessoTenue else Pal.Muted,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
        }
        riga.startsWith(Misaki.NOTE_PREFIX) -> Text(
            riga.removePrefix(Misaki.NOTE_PREFIX).trim(),
            color = Pal.Yellow,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            modifier = Modifier
                .fillMaxWidth()
                .background(Pal.YellowSoft, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
        Parlato.rigaItaliana(riga) -> Text(
            riga,
            color = if (lavagna) Gesso else Pal.TextSoft,
            fontSize = if (lavagna) 14.sp else 15.sp,
            lineHeight = 21.sp,
        )
        else -> RigaGiapponese(riga, lavagna, onClick = { onAscolta(riga) })
    }
}

/** Una riga giapponese con le letture sopra i kanji (furigana); un tocco la fa leggere a Misaki. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RigaGiapponese(riga: String, lavagna: Boolean, onClick: () -> Unit) {
    val pezzi = remember(riga) { Parlato.rubyPezzi(riga) }
    val colore = if (lavagna) Gesso else Pal.Text
    val grandezza = if (lavagna) 21.sp else 19.sp
    if (pezzi.none { it.second != null }) {
        Text(riga, color = colore, fontSize = grandezza, lineHeight = 28.sp, modifier = Modifier.clickable(onClick = onClick))
        return
    }
    // ogni carattere senza lettura va da solo, cosi' la riga puo' andare a capo ovunque, come il giapponese
    val unita = remember(pezzi) {
        pezzi.flatMap { (testo, lettura) -> if (lettura == null) testo.map { it.toString() to null } else listOf(testo to lettura) }
    }
    FlowRow(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        unita.forEach { (testo, lettura) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(lettura ?: " ", color = if (lavagna) GessoTenue else Pal.Muted, fontSize = 10.sp, lineHeight = 12.sp)
                Text(testo, color = colore, fontSize = grandezza, lineHeight = 26.sp)
            }
        }
    }
}

@Composable
private fun BollaStudente(text: String) {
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
                Text(trascrizione, color = Pal.TextSoft, fontSize = 15.sp, lineHeight = 21.sp)
            } else {
                Text(text, color = Pal.Text, fontSize = 16.sp, lineHeight = 22.sp)
            }
        }
    }
}

@Composable
private fun Scrive() {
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
