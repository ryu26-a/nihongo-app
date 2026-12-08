package app.nihongo.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.nihongo.ai.Significati
import app.nihongo.core.Cue
import app.nihongo.core.SubtitlePick
import app.nihongo.data.FraseSalvata
import app.nihongo.data.Libreria
import app.nihongo.data.ParolaQuaderno
import app.nihongo.data.Quaderno
import app.nihongo.data.SecureStore
import app.nihongo.data.Settings
import app.nihongo.media.Giapponese
import app.nihongo.media.ParolaFrase
import app.nihongo.ui.Pal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Indice dell'ultima battuta iniziata entro [pos] (-1 se siamo prima della prima). */
private fun indiceA(cues: List<Cue>, pos: Long): Int {
    var lo = 0
    var hi = cues.size - 1
    var ans = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (cues[mid].start <= pos) {
            ans = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return ans
}

@androidx.annotation.OptIn(UnstableApi::class)
private fun creaVista(ctx: Context, player: Player): PlayerView = PlayerView(ctx).apply {
    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    useController = false
    this.player = player
    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    setShutterBackgroundColor(android.graphics.Color.BLACK)
    subtitleView?.visibility = View.GONE
    keepScreenOn = true
}

private val VELOCITA = listOf(1f, 0.85f, 0.75f, 0.6f)

@SuppressLint("UnusedBoxWithConstraintsScope")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(
    episodioId: String,
    inizioMs: Long,
    onBack: () -> Unit,
    onChiediMisaki: (String) -> Unit,
    onApriKanji: (String) -> Unit,
    onInterrogami: (String, List<Pair<String, String?>>) -> Unit,
    /** Lezione in classe sulle battute viste fin qui (titolo, battute). */
    onLezione: (String, List<Pair<String, String?>>) -> Unit,
    /** Lezione libera in classe su una battuta (l'argomento, gia' scritto). */
    onSpiegaInClasse: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val ep = remember(episodioId) { Libreria.trova(ctx, episodioId) }
    if (ep == null) {
        Column(Modifier.fillMaxSize().background(Pal.Bg).statusBarsPadding().padding(20.dp)) {
            Text("Episodio non trovato.", color = Pal.Text)
            OutlinedButton(onClick = onBack) { Text("Indietro", color = Pal.Text) }
        }
        return
    }
    val cues = remember(episodioId) { Libreria.battute(ctx, episodioId, "ja") }
    val trad = remember(episodioId) { Libreria.battute(ctx, episodioId, "tr") }

    var furigana by remember { mutableStateOf(Settings.playerFurigana(ctx)) }
    var mostraTrad by remember { mutableStateOf(Settings.playerTraduzione(ctx)) }
    var pausaFrase by remember { mutableStateOf(Settings.playerPausaFrase(ctx)) }
    var velocita by remember { mutableFloatStateOf(Settings.playerVelocita(ctx)) }
    var pos by remember { mutableLongStateOf(0L) }
    var durataMs by remember { mutableLongStateOf(ep.durataMs) }
    var inRiproduzione by remember { mutableStateOf(false) }
    var indice by remember { mutableIntStateOf(-1) }
    var errore by remember { mutableStateOf<String?>(null) }
    var trascina by remember { mutableStateOf<Float?>(null) }
    var dizionarioPronto by remember { mutableStateOf(Giapponese.pronto) }
    var parolaScelta by remember { mutableStateOf<Pair<ParolaFrase, Int>?>(null) }
    var salvate by remember { mutableIntStateOf(0) }
    var pausaFattaPer by remember { mutableIntStateOf(-1) }

    val player = remember(episodioId) {
        ExoPlayer.Builder(ctx).build().apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredAudioLanguage("ja")
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            setMediaItem(MediaItem.fromUri(Uri.parse(ep.uri)))
            prepare()
            val start = if (inizioMs >= 0) inizioMs else ep.posizioneMs
            if (start > 0) seekTo(start)
            setPlaybackSpeed(velocita)
            playWhenReady = true
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                errore = "Non riesco a riprodurre il file (${error.errorCodeName}). Forse è stato spostato o cancellato, " +
                    "oppure il telefono non sa leggere questo formato audio/video."
            }
        }
        player.addListener(listener)
        onDispose {
            Libreria.salvaPosizione(ctx, episodioId, player.currentPosition)
            player.removeListener(listener)
            player.release()
        }
    }

    // In pausa quando l'app va in secondo piano
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_PAUSE) {
                player.pause()
                Libreria.salvaPosizione(ctx, episodioId, player.currentPosition)
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(Unit) {
        if (!Giapponese.pronto) {
            withContext(Dispatchers.Default) { Giapponese.prepara() }
            dizionarioPronto = Giapponese.pronto
        }
    }

    // Orologio: posizione, battuta corrente, pausa a fine frase
    LaunchedEffect(player) {
        var ultimoSalvataggio = 0L
        while (isActive) {
            val p = player.currentPosition
            pos = p
            inRiproduzione = player.isPlaying
            if (player.duration > 0) durataMs = player.duration
            val i = indiceA(cues, p)
            if (i != indice) indice = i
            if (pausaFrase && player.isPlaying && i >= 0 && pausaFattaPer != i && p >= cues[i].end - 40) {
                player.pause()
                pausaFattaPer = i
            }
            if (System.currentTimeMillis() - ultimoSalvataggio > 15_000) {
                ultimoSalvataggio = System.currentTimeMillis()
                withContext(Dispatchers.IO) { Libreria.salvaPosizione(ctx, episodioId, p) }
            }
            delay(60)
        }
    }

    fun vaiA(i: Int, play: Boolean = true) {
        if (cues.isEmpty()) return
        val j = i.coerceIn(0, cues.size - 1)
        pausaFattaPer = -1
        player.seekTo(cues[j].start)
        indice = j
        if (play) player.play()
    }

    val battuta = cues.getOrNull(indice)
    val righe = remember(indice, dizionarioPronto) { battuta?.let { Giapponese.analizza(it.text) } ?: emptyList() }
    val traduzione = remember(indice) { battuta?.let { SubtitlePick.translationFor(it, trad) } }
    val giaSalvata = remember(indice, salvate, Quaderno.versione) {
        battuta != null && Quaderno.frasi.any { it.episodio == episodioId && it.inizioMs == battuta.start }
    }

    fun salvaFrase(parola: ParolaFrase?) {
        val b = battuta ?: return
        Quaderno.salvaFrase(
            ctx,
            FraseSalvata(
                id = UUID.randomUUID().toString(),
                jp = b.text,
                it = traduzione,
                episodio = episodioId,
                titolo = ep.titolo,
                inizioMs = b.start,
                fineMs = b.end,
                parola = parola?.superficie,
                quando = System.currentTimeMillis(),
            ),
            parola?.let { ParolaQuaderno(it.base, it.lettura, "", "episodio", System.currentTimeMillis()) },
        )
        salvate++
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Pal.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Barra in alto
        Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro", tint = Pal.Text) }
            Column(Modifier.weight(1f)) {
                Text(ep.titolo, color = Pal.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(
                    if (cues.isEmpty()) "nessun sottotitolo" else "frase ${(indice + 1).coerceAtLeast(0)} di ${cues.size}",
                    color = Pal.Muted, fontSize = 12.sp,
                )
            }
            if (cues.isNotEmpty()) {
                // lezione in classe sulle battute viste fin qui (tutto l'episodio se non e' ancora partito)
                Box(
                    Modifier
                        .background(Pal.Surface, RoundedCornerShape(18.dp))
                        .border(1.dp, Pal.Line, RoundedCornerShape(18.dp))
                        .clickable {
                            player.pause()
                            onLezione(ep.titolo, righeDaInterrogare(cues, trad, indice.takeIf { it >= 0 }))
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) { Text("In classe", color = Pal.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                Spacer(Modifier.width(6.dp))
                // Misaki interroga sulle battute viste fin qui (tutto l'episodio se non e' ancora partito)
                Box(
                    Modifier
                        .background(Pal.AccentSoft, RoundedCornerShape(18.dp))
                        .border(1.dp, Pal.AccentLine, RoundedCornerShape(18.dp))
                        .clickable {
                            player.pause()
                            onInterrogami(ep.titolo, righeDaInterrogare(cues, trad, indice.takeIf { it >= 0 }))
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) { Text("Interrogami", color = Pal.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
        }

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val orizzontale = maxWidth > maxHeight && maxHeight.value > 0
            val video = if (orizzontale) Modifier.fillMaxWidth().height(maxHeight * 0.6f) else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            Box(video.background(androidx.compose.ui.graphics.Color.Black)) {
                AndroidView(factory = { c -> creaVista(c, player) }, modifier = Modifier.fillMaxSize())
                // strato trasparente sopra il video: un tocco mette in pausa o riprende
                Box(
                    Modifier
                        .matchParentSize()
                        .clickable { if (player.isPlaying) player.pause() else { pausaFattaPer = indice; player.play() } }
                )
            }
        }

        // Barra del tempo
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(durata(trascina?.toLong() ?: pos), color = Pal.Muted, fontSize = 11.sp)
            Slider(
                value = (trascina ?: pos.toFloat()).coerceIn(0f, durataMs.coerceAtLeast(1L).toFloat()),
                onValueChange = { trascina = it },
                onValueChangeFinished = {
                    trascina?.let { player.seekTo(it.toLong()); pausaFattaPer = -1 }
                    trascina = null
                },
                valueRange = 0f..durataMs.coerceAtLeast(1L).toFloat(),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                colors = SliderDefaults.colors(thumbColor = Pal.Accent, activeTrackColor = Pal.Accent, inactiveTrackColor = Pal.Surface2),
            )
            Text(durata(durataMs), color = Pal.Muted, fontSize = 11.sp)
        }

        errore?.let {
            Text(
                it, color = Pal.Yellow, fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                    .background(Pal.YellowSoft, RoundedCornerShape(10.dp)).padding(10.dp),
            )
        }

        // La frase
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (battuta == null) {
                Text(
                    if (cues.isEmpty()) "Questo episodio non ha sottotitoli giapponesi." else "Le battute iniziano tra poco…",
                    color = Pal.Muted, fontSize = 15.sp, textAlign = TextAlign.Center,
                )
            } else {
                val attiva = pos < battuta.end + 200
                righe.forEachIndexed { r, riga ->
                    FlowRow(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                        riga.forEachIndexed { k, p ->
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = p.toccabile) {
                                        player.pause()
                                        parolaScelta = p to (r * 1000 + k)
                                    }
                                    .padding(horizontal = 1.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                p.pezzi.forEach { (testo, ruby) ->
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            if (furigana && ruby != null) ruby else " ",
                                            color = Pal.Muted, fontSize = 11.sp, lineHeight = 13.sp,
                                        )
                                        Text(
                                            testo,
                                            color = if (attiva) Pal.Text else Pal.Faint,
                                            fontSize = 25.sp, lineHeight = 32.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (mostraTrad && traduzione != null) {
                    Text("«$traduzione»", color = Pal.Muted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    Text(
                        if (dizionarioPronto) "tocca una parola per capirla" else "preparo il dizionario…",
                        color = Pal.Faint, fontSize = 12.sp,
                    )
                    IconButton(onClick = { if (!giaSalvata) salvaFrase(null) }) {
                        Icon(
                            if (giaSalvata) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                            contentDescription = if (giaSalvata) "Frase salvata" else "Salva la frase",
                            tint = if (giaSalvata) Pal.Accent else Pal.Muted,
                        )
                    }
                }
            }
        }

        // Comandi
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Tondo(Icons.Filled.SkipPrevious, "Frase precedente", 52) { vaiA(if (indice >= 0 && pos - (battuta?.start ?: 0) > 1500) indice else indice - 1) }
            Spacer(Modifier.width(14.dp))
            Box(
                Modifier.size(68.dp).clip(CircleShape).background(Pal.Accent).clickable { vaiA(if (indice < 0) 0 else indice) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Replay, contentDescription = "Ripeti la frase", tint = Pal.Bg, modifier = Modifier.size(30.dp)) }
            Spacer(Modifier.width(14.dp))
            Tondo(Icons.Filled.SkipNext, "Frase successiva", 52) { vaiA(indice + 1) }
            Spacer(Modifier.width(14.dp))
            Tondo(if (inRiproduzione) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (inRiproduzione) "Pausa" else "Riproduci", 52) {
                if (player.isPlaying) player.pause() else { pausaFattaPer = indice; player.play() }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Chip(if (velocita == 1f) "Velocità 1×" else "Velocità ${velocita.toString().replace('.', ',')}×", velocita != 1f) {
                val i = VELOCITA.indexOf(velocita)
                velocita = VELOCITA[(i + 1).mod(VELOCITA.size)]
                player.setPlaybackSpeed(velocita)
                Settings.setPlayerVelocita(ctx, velocita)
            }
            Chip("Pausa a fine frase", pausaFrase) {
                pausaFrase = !pausaFrase
                pausaFattaPer = indice
                Settings.setPlayerPausaFrase(ctx, pausaFrase)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Chip("Furigana", furigana) { furigana = !furigana; Settings.setPlayerFurigana(ctx, furigana) }
            if (trad.isNotEmpty()) Chip("Traduzione", mostraTrad) { mostraTrad = !mostraTrad; Settings.setPlayerTraduzione(ctx, mostraTrad) }
        }

        // Prossime battute
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(top = 10.dp).background(Pal.Nav),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val dopo = if (indice + 1 < cues.size) cues.subList(indice + 1, minOf(cues.size, indice + 31)) else emptyList()
            itemsIndexed(dopo) { k, c ->
                Row(Modifier.fillMaxWidth().clickable { vaiA(indice + 1 + k) }, verticalAlignment = Alignment.Top) {
                    Text(durata(c.start), color = Pal.Faint, fontSize = 12.sp, modifier = Modifier.width(48.dp).padding(top = 3.dp))
                    Text(c.text.replace('\n', ' '), color = Pal.TextSoft, fontSize = 16.sp)
                }
            }
        }
    }

    parolaScelta?.let { (p, idx) ->
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var significato by remember(p, idx) { mutableStateOf<String?>(null) }
        var caricamento by remember(p, idx) { mutableStateOf(false) }
        val frase = battuta?.text ?: ""
        LaunchedEffect(p, idx) {
            significato = Significati.salvato(ctx, frase, p.superficie, idx)
        }
        ModalBottomSheet(onDismissRequest = { parolaScelta = null }, sheetState = sheet, containerColor = Pal.Surface) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(p.superficie, color = Pal.Text, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        if (p.lettura.isNotBlank() && p.lettura != p.superficie) Text(p.lettura, color = Pal.Text, fontSize = 17.sp)
                        Text(
                            listOfNotNull(p.tipo.ifBlank { null }, if (p.base != p.superficie) "forma base ${p.base}" else null).joinToString(" · "),
                            color = Pal.Muted, fontSize = 13.sp,
                        )
                    }
                }
                Column(Modifier.fillMaxWidth().background(Pal.Surface2, RoundedCornerShape(14.dp)).padding(14.dp)) {
                    Text("IN QUESTA SCENA", color = Pal.Yellow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    when {
                        significato != null -> Text(significato ?: "", color = Pal.Text, fontSize = 14.sp, lineHeight = 20.sp)
                        caricamento -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(16.dp), color = Pal.Accent, strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Chiedo a Claude…", color = Pal.Muted, fontSize = 13.sp)
                        }
                        else -> OutlinedButton(onClick = {
                            val key = SecureStore.loadApiKey(ctx)
                            if (key.isNullOrBlank()) {
                                significato = "Manca la chiave API di Claude: inseriscila nelle Impostazioni."
                            } else {
                                caricamento = true
                                scope.launch {
                                    significato = try {
                                        withContext(Dispatchers.IO) {
                                            Significati.chiedi(ctx, key, frase, p.superficie, p.base, p.lettura, p.tipo, idx, traduzione)
                                        }
                                    } catch (e: Exception) {
                                        "Non ci sono riuscito: ${e.message ?: "controlla internet"}"
                                    }
                                    caricamento = false
                                }
                            }
                        }) { Text("Significato in italiano", color = Pal.Text) }
                    }
                }
                if (traduzione != null) Text("Sottotitolo: «$traduzione»", color = Pal.Muted, fontSize = 13.sp)
                KanjiDellaParola(p.superficie, frase) { k ->
                    parolaScelta = null
                    onApriKanji(k)
                }
                Button(
                    onClick = { salvaFrase(p); parolaScelta = null },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
                ) { Text("Salva la frase e la parola", fontWeight = FontWeight.SemiBold) }
                OutlinedButton(
                    onClick = {
                        val testo = buildString {
                            append("Nell'episodio «").append(ep.titolo).append("» ho sentito: «").append(frase.replace('\n', ' ')).append("»")
                            if (traduzione != null) append(" (sottotitolo: «").append(traduzione).append("»)")
                            append(". Cosa vuol dire «").append(p.superficie).append("» qui? Spiegamelo e poi fammi esercitare.")
                        }
                        parolaScelta = null
                        onChiediMisaki(testo)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Chiedi a Misaki di questa frase", color = Pal.Text) }
                OutlinedButton(
                    onClick = {
                        val argomento = buildString {
                            append("la battuta «").append(frase.replace('\n', ' ')).append("» dell'episodio «").append(ep.titolo).append("»")
                            if (traduzione != null) append(" (sottotitolo: «").append(traduzione).append("»)")
                            append(", con la parola «").append(p.superficie).append("»: che cosa vuol dire, la grammatica che c'e' dentro e come si direbbe nella vita reale")
                        }
                        parolaScelta = null
                        player.pause()
                        onSpiegaInClasse(argomento)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Spiegamela in classe", color = Pal.Text) }
            }
        }
    }
}

@Composable
private fun Tondo(icon: androidx.compose.ui.graphics.vector.ImageVector, descr: String, size: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Pal.Surface).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = descr, tint = Pal.Text) }
}

@Composable
private fun Chip(testo: String, acceso: Boolean, onClick: () -> Unit) {
    Text(
        testo,
        color = Pal.Text,
        fontSize = 12.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (acceso) Pal.AccentSoft else androidx.compose.ui.graphics.Color.Transparent)
            .border(1.dp, if (acceso) Pal.Accent else Pal.Line, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    )
}
