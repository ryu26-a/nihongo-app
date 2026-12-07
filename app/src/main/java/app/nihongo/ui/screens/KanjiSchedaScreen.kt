package app.nihongo.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nihongo.ai.SchedaKanji
import app.nihongo.core.KanjiCard
import app.nihongo.core.Romaji
import app.nihongo.data.KanjiStore
import app.nihongo.data.Libreria
import app.nihongo.media.VoceMisaki
import app.nihongo.ui.Pal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** La scheda di un kanji: significato, letture, trucco, parole (da ascoltare), dove l'hai sentito. */
@Composable
fun KanjiSchedaScreen(kanji: String, onBack: () -> Unit, onRiascolta: (String, Long) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val v = KanjiStore.versione
    val dati = remember { KanjiStore.dati(ctx) }
    var card by remember(kanji) { mutableStateOf<KanjiCard?>(KanjiStore.scheda(ctx, kanji)) }
    var preparando by remember { mutableStateOf(false) }
    var errore by remember { mutableStateOf<String?>(null) }
    val conteggio = KanjiStore.conteggio
    val esempio = conteggio?.esempio(kanji)

    fun prepara() {
        if (preparando) return
        preparando = true
        errore = null
        scope.launch {
            try {
                card = withContext(Dispatchers.IO) { SchedaKanji.prepara(ctx, kanji, listOfNotNull(esempio?.testo)) }
            } catch (e: Exception) {
                errore = e.message ?: "Non sono riuscito a preparare la scheda: controlla internet e riprova."
            }
            preparando = false
        }
    }

    LaunchedEffect(kanji) {
        KanjiStore.carica(ctx)
        if (KanjiStore.conteggio == null) {
            val c = withContext(Dispatchers.IO) { KanjiStore.contaNegliEpisodi(ctx) }
            KanjiStore.impostaConteggio(c)
        }
        if (card == null) prepara()
    }
    DisposableEffect(Unit) { onDispose { VoceMisaki.ferma() } }

    val c = card
    val base = dati.base(kanji)
    val gruppo = dati.gruppoDi(kanji)
    val titolo = gruppo?.nome ?: "Dai tuoi episodi"
    val sottotitolo = listOfNotNull(
        gruppo?.let { "kanji ${it.elenco.indexOf(kanji) + 1} di ${it.elenco.size}" },
        conteggio?.conta(kanji)?.takeIf { it > 0 }?.let { "×$it nei tuoi sottotitoli" },
    ).joinToString(" · ")
    val stato = KanjiStore.stato(kanji)
    val etichetta = KanjiStore.etichetta(kanji)

    Column(
        Modifier
            .fillMaxSize()
            .background(Pal.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro", tint = Pal.Text) }
            Column {
                Text(titolo, color = Pal.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                if (sottotitolo.isNotEmpty()) Text(sottotitolo, color = Pal.Muted, fontSize = 12.sp)
            }
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(128.dp)
                        .background(Pal.Surface, RoundedCornerShape(22.dp)),
                    contentAlignment = Alignment.Center,
                ) { Text(kanji, color = Pal.Text, fontSize = 84.sp) }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    if (c != null) {
                        Text(c.significato, color = Pal.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp)
                        Spacer(Modifier.height(8.dp))
                        Lettura("lettura on", c.on.take(2))
                        Spacer(Modifier.height(4.dp))
                        Lettura("lettura kun", c.kun.take(2).map { KanjiCard.kunDaVedere(it) })
                        if (c.nota.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(c.nota, color = Pal.Faint, fontSize = 12.sp, lineHeight = 16.sp)
                        }
                    } else if (preparando) {
                        if (base != null) {
                            Lettura("lettura on", base.on.take(2))
                            Spacer(Modifier.height(4.dp))
                            Lettura("lettura kun", base.kun.take(2).map { KanjiCard.kunDaVedere(it) })
                            Spacer(Modifier.height(10.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(16.dp), color = Pal.Accent, strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Claude prepara la scheda in italiano…", color = Pal.Muted, fontSize = 13.sp)
                        }
                    } else {
                        Text(errore ?: "Scheda non ancora pronta.", color = Pal.Yellow, fontSize = 13.sp, lineHeight = 18.sp)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { prepara() }) { Text("Riprova", color = Pal.Text) }
                    }
                }
            }

            if (c != null && c.trucco.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().background(Pal.YellowSoft, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Text("TRUCCO PER RICORDARLO", color = Pal.Yellow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(c.trucco, color = Pal.Text, fontSize = 14.sp, lineHeight = 21.sp)
                    if (c.parti.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("Pezzi: ${c.parti}", color = Color(0xFFCFB277), fontSize = 12.sp, lineHeight = 17.sp)
                    }
                }
            }

            if (c != null && c.parole.isNotEmpty()) {
                Column {
                    Text("PAROLE CON QUESTO KANJI · tocca per ascoltare", color = Pal.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.fillMaxWidth().background(Pal.Surface, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp)) {
                        c.parole.forEachIndexed { i, w ->
                            if (i > 0) HorizontalDivider(color = Pal.Surface2, thickness = 1.dp)
                            val id = "kw" + w.jp + w.lettura
                            val attiva = VoceMisaki.inCorso.value == id
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { if (attiva) VoceMisaki.ferma() else VoceMisaki.parla(ctx, id, w.lettura) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null,
                                    tint = if (attiva) Pal.Accent else Pal.Faint, modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(w.jp, color = Pal.Text, fontSize = 17.sp)
                                Text("（${w.lettura}）", color = Pal.Muted, fontSize = 12.sp)
                                Spacer(Modifier.width(8.dp))
                                Text(w.it, color = Pal.TextSoft, fontSize = 13.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                            }
                        }
                    }
                }
            }

            if (esempio != null) {
                val ep = remember(esempio.episodio) { Libreria.trova(ctx, esempio.episodio) }
                Row(
                    Modifier.fillMaxWidth().background(Pal.Surface, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Visto nei tuoi episodi" + (ep?.let { " · ${it.titolo}, ${durata(esempio.inizio)}" } ?: ""),
                            color = Pal.Muted, fontSize = 12.sp,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(esempio.testo, color = Pal.Text, fontSize = 17.sp, lineHeight = 24.sp)
                    }
                    if (ep != null) {
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier
                                .height(40.dp)
                                .border(1.dp, Pal.Line, RoundedCornerShape(20.dp))
                                .clickable { onRiascolta(ep.id, (esempio.inizio - 500).coerceAtLeast(0)) }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text("Riascolta", color = Pal.Text, fontSize = 13.sp) }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }

        // Stato e azioni
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (etichetta) {
                "nuovo" -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { KanjiStore.loSoGia(ctx, kanji) },
                        enabled = c != null,
                        modifier = Modifier.weight(1f).height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Lo so già", color = Pal.Text, fontSize = 15.sp) }
                    Button(
                        onClick = { KanjiStore.aggiungi(ctx, kanji) },
                        enabled = c != null,
                        modifier = Modifier.weight(1.4f).height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
                    ) { Text("Aggiungi al ripasso", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                }
                "ripasso" -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "In ripasso · prossimo ripasso ${quandoRipasso(stato)}",
                        color = Pal.Yellow, fontSize = 14.sp, modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = { KanjiStore.loSoGia(ctx, kanji) }, shape = RoundedCornerShape(14.dp)) {
                        Text("Lo so già", color = Pal.Text)
                    }
                }
                else -> Text(
                    "Imparato · prossimo ripasso ${quandoRipasso(stato)}",
                    color = Pal.Green, fontSize = 14.sp,
                )
            }
        }
    }
}

@Composable
private fun Lettura(etichetta: String, letture: List<String>) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(etichetta, color = Pal.Muted, fontSize = 13.sp)
        Spacer(Modifier.width(8.dp))
        if (letture.isEmpty()) {
            Text("—", color = Pal.Text, fontSize = 14.sp)
        } else {
            Text(letture.joinToString(" · "), color = Pal.Text, fontSize = 15.sp)
            Text("  ${letture.joinToString(" · ") { Romaji.daKana(it.replace("(", "").replace(")", "")) }}", color = Pal.Muted, fontSize = 13.sp)
        }
    }
}
