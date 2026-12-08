package app.nihongo.ui.screens

import android.app.Application
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nihongo.ai.TraduzioneEpisodio
import app.nihongo.asr.TrascrizioneService
import app.nihongo.asr.durataBreve
import app.nihongo.data.Episodio
import app.nihongo.data.Libreria
import app.nihongo.media.Importer
import app.nihongo.ui.Pal
import app.nihongo.ui.ScreenTitle
import app.nihongo.ui.SectionLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibreriaViewModel(app: Application) : AndroidViewModel(app) {
    val episodi = mutableStateListOf<Episodio>().apply { addAll(Libreria.carica(app)) }
    /** Avanzamento dell'analisi per episodio (0..1). */
    val analisi = mutableStateMapOf<String, Float>()
    var messaggio by mutableStateOf<String?>(null)

    private val ctx get() = getApplication<Application>()

    fun ricarica() {
        episodi.clear()
        episodi.addAll(Libreria.carica(ctx))
    }

    private fun metti(ep: Episodio) {
        Libreria.aggiorna(ctx, ep)
        val i = episodi.indexOfFirst { it.id == ep.id }
        if (i >= 0) episodi[i] = ep else episodi.add(0, ep)
    }

    fun aggiungi(uri: Uri) {
        viewModelScope.launch {
            val ep = try {
                withContext(Dispatchers.IO) { Importer.nuovoEpisodio(ctx, uri) }
            } catch (e: Exception) {
                messaggio = "Non riesco ad aggiungere il file: ${e.message ?: "errore sconosciuto"}"
                return@launch
            }
            if (episodi.any { it.uri == ep.uri }) {
                messaggio = "Questo episodio è già nella libreria."
                return@launch
            }
            metti(ep)
            analizza(ep)
        }
    }

    fun analizza(ep: Episodio) {
        if (analisi.containsKey(ep.id)) return
        analisi[ep.id] = 0f
        metti(ep.copy(stato = "analisi"))
        viewModelScope.launch {
            val esito = try {
                withContext(Dispatchers.IO) {
                    val r = Importer.analizza(ctx, ep) { f ->
                        analisi[ep.id] = f
                        true
                    }
                    Importer.copertina(ctx, r)
                    r
                }
            } catch (e: Exception) {
                ep.copy(
                    stato = "errore",
                    nota = "Non riesco a leggere il file (${e.message ?: e.javaClass.simpleName}). " +
                        "Se è su un servizio cloud, copialo prima nella memoria del telefono.",
                )
            }
            analisi.remove(ep.id)
            metti(esito)
        }
    }

    fun sottotitoli(ep: Episodio, uri: Uri, tipo: String) {
        viewModelScope.launch {
            val (nuovo, msg) = try {
                withContext(Dispatchers.IO) { Importer.sottotitoliDaFile(ctx, ep, uri, tipo) }
            } catch (e: Exception) {
                ep to "Non riesco a leggere il file: ${e.message ?: "errore"}"
            }
            metti(nuovo)
            messaggio = msg
        }
    }

    /** Traduzioni in italiano in corso (0..1), fatte da Claude per gli episodi che non ne hanno una. */
    val traduzioni = mutableStateMapOf<String, Float>()

    fun traduci(ep: Episodio) {
        if (traduzioni.containsKey(ep.id)) return
        traduzioni[ep.id] = 0f
        viewModelScope.launch {
            val msg = try {
                val n = TraduzioneEpisodio.traduci(ctx, ep.id) { f -> traduzioni[ep.id] = f }
                Libreria.trova(ctx, ep.id)?.let { metti(it) }
                "Traduzione in italiano pronta: $n battute."
            } catch (e: kotlinx.coroutines.CancellationException) {
                traduzioni.remove(ep.id)
                throw e
            } catch (e: Exception) {
                "Traduzione non riuscita: ${e.message ?: "errore"}"
            }
            traduzioni.remove(ep.id)
            messaggio = msg
        }
    }

    fun togliTraduzione(ep: Episodio) {
        Libreria.togliBattute(ctx, ep.id, "tr")
        metti(ep.copy(traduzione = ""))
    }

    fun togli(ep: Episodio) {
        try {
            ctx.contentResolver.releasePersistableUriPermission(Uri.parse(ep.uri), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) {
            // permesso gia' perso: niente da fare
        }
        Libreria.togli(ctx, ep.id)
        TrascrizioneService.dimentica(ctx, ep.id)
        episodi.removeAll { it.id == ep.id }
    }
}

fun durata(ms: Long): String {
    if (ms <= 0) return "--:--"
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val ss = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, ss) else "%d:%02d".format(m, ss)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibreriaScreen(
    onPlay: (String) -> Unit,
    onInterroga: (Episodio) -> Unit,
    onImpostazioni: () -> Unit,
    onLezione: (Episodio) -> Unit,
) {
    val vm: LibreriaViewModel = viewModel()
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf<Episodio?>(null) }
    var subTipo by remember { mutableStateOf("ja") }
    var subPer by remember { mutableStateOf<Episodio?>(null) }
    var conferma by remember { mutableStateOf<Episodio?>(null) }
    // quando finisce una trascrizione, la libreria si rilegge (il servizio ha aggiornato l'episodio)
    val lavoro = TrascrizioneService.stato.value
    LaunchedEffect(lavoro?.fase) {
        if (lavoro != null && !lavoro.inCorso) {
            vm.ricarica()
            menu = menu?.let { m -> vm.episodi.firstOrNull { it.id == m.id } }
        }
    }

    val sceltaVideo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.aggiungi(uri)
    }
    val sceltaSub = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val ep = subPer
        if (uri != null && ep != null) vm.sottotitoli(ep, uri, subTipo)
        subPer = null
    }
    val apriVideo = { sceltaVideo.launch(arrayOf("video/*", "application/x-matroska", "application/octet-stream")) }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(Modifier.weight(1f)) { ScreenTitle("Libreria", kicker = "日本語") }
            IconButton(
                onClick = apriVideo,
                modifier = Modifier
                    .padding(end = 16.dp, top = 12.dp)
                    .size(44.dp)
                    .background(Pal.Accent, CircleShape),
            ) { Icon(Icons.Filled.Add, contentDescription = "Aggiungi episodio", tint = Pal.Bg) }
        }

        vm.messaggio?.let { m ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp)
                    .background(Pal.Surface2, RoundedCornerShape(12.dp))
                    .clickable { vm.messaggio = null }
                    .padding(12.dp),
            ) {
                Text(m, color = Pal.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text("ok", color = Pal.Muted, fontSize = 12.sp)
            }
        }

        if (vm.episodi.isEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
                    .background(Pal.Surface, RoundedCornerShape(18.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Carica il primo episodio", color = Pal.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Va bene un file .mkv o .mp4 con l'audio giapponese, salvato nel telefono. " +
                        "Il video resta dov'è: l'app ricorda solo dove si trova.",
                    color = Pal.Muted, fontSize = 14.sp, lineHeight = 20.sp,
                )
                Text(
                    "Se dentro il .mkv ci sono i sottotitoli giapponesi, l'app li trova da sola (e anche quelli italiani o " +
                        "inglesi, come traduzione). Altrimenti potrai scegliere un file .srt, .ass o .vtt a parte, " +
                        "oppure farli scrivere dall'app ascoltando l'audio.",
                    color = Pal.Muted, fontSize = 14.sp, lineHeight = 20.sp,
                )
                Button(onClick = apriVideo, colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg)) {
                    Text("Scegli un episodio", fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(vm.episodi, key = { it.id }) { ep ->
                    EpisodioCard(
                        ep = ep,
                        avanzamento = vm.analisi[ep.id],
                        lavoro = lavoro?.takeIf { it.episodioId == ep.id && it.inCorso },
                        traduzione = vm.traduzioni[ep.id],
                        onClick = {
                            when (ep.stato) {
                                "pronto" -> onPlay(ep.id)
                                "analisi" -> {}
                                else -> menu = ep
                            }
                        },
                        onMenu = { menu = ep },
                    )
                }
            }
        }
    }

    menu?.let { m ->
        // sempre l'episodio aggiornato (traduzione o sottotitoli possono arrivare mentre la scheda e' aperta)
        val ep = vm.episodi.firstOrNull { it.id == m.id } ?: m
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { menu = null }, sheetState = sheet, containerColor = Pal.Surface) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(ep.titolo, color = Pal.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(
                        durata(ep.durataMs),
                        if (ep.dimensione > 0) "%.0f MB".format(ep.dimensione / 1048576.0) else null,
                        ep.nomeFile.substringAfterLast('.', "").uppercase().ifBlank { null },
                    ).joinToString(" · "),
                    color = Pal.Muted, fontSize = 13.sp,
                )
                SectionLabel("Cosa c'è nel file", Modifier.padding(top = 6.dp))
                Column(Modifier.fillMaxWidth().background(Pal.Surface2, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 4.dp)) {
                    RigaInfo(
                        "Audio giapponese",
                        when (ep.audioJa) {
                            true -> "trovato"
                            false -> "non indicato come giapponese"
                            null -> "lingua non indicata"
                        },
                        when (ep.audioJa) { true -> Pal.Green; false -> Pal.Yellow; null -> Pal.Muted },
                    )
                    RigaInfo(
                        "Sottotitoli giapponesi",
                        if (ep.stato == "pronto") "${ep.battute} battute · ${ep.subOrigine}" else "mancano",
                        if (ep.stato == "pronto") Pal.Green else Pal.Yellow,
                    )
                    RigaInfo("Traduzione", ep.traduzione.ifBlank { "nessuna" }, if (ep.traduzione.isBlank()) Pal.Muted else Pal.Green)
                }
                if (ep.nota.isNotBlank()) Text(ep.nota, color = Pal.Yellow, fontSize = 13.sp, lineHeight = 18.sp)
                if (ep.subDettaglio.isNotBlank()) Text("Traccia giapponese: ${ep.subDettaglio}", color = Pal.Muted, fontSize = 12.sp)

                if (ep.stato == "pronto") {
                    Button(
                        onClick = { menu = null; onPlay(ep.id) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
                    ) { Text("Guarda e studia", fontWeight = FontWeight.SemiBold) }
                    OutlinedButton(
                        onClick = { menu = null; onLezione(ep) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Lezione in classe su questo episodio", color = Pal.Text) }
                    OutlinedButton(
                        onClick = { menu = null; onInterroga(ep) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Fatti interrogare da Misaki", color = Pal.Text) }
                }
                AzioneSheet("Sottotitoli giapponesi da un file (.srt, .ass, .vtt)") {
                    subTipo = "ja"; subPer = ep; menu = null
                    sceltaSub.launch(arrayOf("*/*"))
                }
                AzioneSheet("Traduzione da un file (italiano o inglese)") {
                    subTipo = "tr"; subPer = ep; menu = null
                    sceltaSub.launch(arrayOf("*/*"))
                }
                val traduceIlServizio = lavoro != null && lavoro.episodioId == ep.id && lavoro.fase == TrascrizioneService.Fase.TRADUZIONE
                val traducendo = vm.traduzioni[ep.id]
                if (ep.stato == "pronto" && ep.traduzione.isBlank() && !traduceIlServizio) {
                    if (traducendo != null) {
                        Text("Traduco in italiano con Claude… ${(traducendo * 100).toInt()}%", color = Pal.Text, fontSize = 14.sp)
                        LinearProgressIndicator(
                            progress = { traducendo },
                            modifier = Modifier.fillMaxWidth(),
                            color = Pal.Accent,
                            trackColor = Pal.Surface2,
                        )
                    } else {
                        AzioneSheet("Traduci in italiano con Claude") { vm.traduci(ep) }
                    }
                }
                if (ep.traduzione.isNotBlank()) AzioneSheet("Togli la traduzione") { vm.togliTraduzione(ep); menu = null }
                SezioneSottotitoliAudio(ep, onApriImpostazioni = { menu = null; onImpostazioni() })
                AzioneSheet("Rileggi il file") { vm.analizza(ep); menu = null }
                AzioneSheet("Togli dalla libreria", colore = Pal.Red) { conferma = ep; menu = null }
            }
        }
    }

    conferma?.let { ep ->
        AlertDialog(
            onDismissRequest = { conferma = null },
            title = { Text("Togliere l'episodio?") },
            text = { Text("Il file video resta nel telefono: l'app dimentica solo i sottotitoli letti e la posizione. Le frasi salvate restano.") },
            confirmButton = { TextButton(onClick = { vm.togli(ep); conferma = null }) { Text("Togli", color = Pal.Accent) } },
            dismissButton = { TextButton(onClick = { conferma = null }) { Text("Annulla") } },
            containerColor = Pal.Surface,
        )
    }
}

@Composable
private fun RigaInfo(etichetta: String, valore: String, colore: androidx.compose.ui.graphics.Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(etichetta, color = Pal.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(valore, color = colore, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun AzioneSheet(testo: String, colore: androidx.compose.ui.graphics.Color = Pal.Text, onClick: () -> Unit) {
    Text(
        testo,
        color = colore,
        fontSize = 15.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
    )
}

@Composable
private fun EpisodioCard(
    ep: Episodio,
    avanzamento: Float?,
    lavoro: TrascrizioneService.Stato?,
    traduzione: Float?,
    onClick: () -> Unit,
    onMenu: () -> Unit,
) {
    val ctx = LocalContext.current
    val copertina = remember(ep.id, ep.stato) {
        val f = Libreria.thumb(ctx, ep.id)
        if (f.exists()) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Pal.Surface)
            .clickable(onClick = onClick)
    ) {
        Box(Modifier.fillMaxWidth().height(150.dp).background(Pal.Surface2), contentAlignment = Alignment.Center) {
            if (copertina != null) {
                Image(copertina, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (ep.stato == "pronto") {
                Box(Modifier.size(56.dp).background(Pal.Bg.copy(alpha = 0.75f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Guarda", tint = Pal.Text, modifier = Modifier.size(30.dp))
                }
            }
        }
        if (ep.durataMs > 0 && ep.posizioneMs > 0) {
            Box(Modifier.fillMaxWidth().height(4.dp).background(Pal.Surface2)) {
                Box(Modifier.fillMaxWidth((ep.posizioneMs.toFloat() / ep.durataMs).coerceIn(0f, 1f)).height(4.dp).background(Pal.Accent))
            }
        }
        Row(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(ep.titolo, color = Pal.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                when {
                    lavoro != null -> {
                        Text(
                            if (lavoro.fase == TrascrizioneService.Fase.TRADUZIONE) lavoro.dettaglio
                            else "Sottotitoli dall'audio… ${(lavoro.progresso * 100).toInt()}%" +
                                (if (lavoro.restanteMs > 0) " · ancora circa ${durataBreve(lavoro.restanteMs)}" else ""),
                            color = Pal.Muted, fontSize = 13.sp,
                        )
                        LinearProgressIndicator(
                            progress = { lavoro.progresso },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, end = 14.dp),
                            color = Pal.Accent,
                            trackColor = Pal.Surface2,
                        )
                    }
                    traduzione != null -> {
                        Text("Traduco in italiano con Claude… ${(traduzione * 100).toInt()}%", color = Pal.Muted, fontSize = 13.sp)
                        LinearProgressIndicator(
                            progress = { traduzione },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, end = 14.dp),
                            color = Pal.Accent,
                            trackColor = Pal.Surface2,
                        )
                    }
                    ep.stato == "analisi" -> {
                        Text("Leggo il file… ${((avanzamento ?: 0f) * 100).toInt()}%", color = Pal.Muted, fontSize = 13.sp)
                        LinearProgressIndicator(
                            progress = { avanzamento ?: 0f },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, end = 14.dp),
                            color = Pal.Accent,
                            trackColor = Pal.Surface2,
                        )
                    }
                    ep.stato == "pronto" -> Text(
                        "${durata(ep.durataMs)} · sottotitoli giapponesi: ${ep.battute} battute" +
                            (if (ep.subOrigine == "generati") " (generati)" else "") +
                            (if (ep.traduzione.isNotBlank()) " · con traduzione" else ""),
                        color = Pal.Green, fontSize = 13.sp,
                    )
                    ep.stato == "errore" -> Text("Non riesco a leggerlo — tocca per i dettagli", color = Pal.Red, fontSize = 13.sp)
                    else -> Text("Mancano i sottotitoli giapponesi — tocca per sceglierli o generarli", color = Pal.Yellow, fontSize = 13.sp)
                }
            }
            IconButton(onClick = onMenu) { Icon(Icons.Filled.MoreVert, contentDescription = "Opzioni", tint = Pal.Muted) }
        }
    }
    Spacer(Modifier.width(0.dp))
}
