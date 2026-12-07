package app.nihongo.ui.screens

import android.app.Application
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nihongo.ai.SchedaKanji
import app.nihongo.core.KanjiCard
import app.nihongo.core.KanjiQuiz
import app.nihongo.data.KanjiStore
import app.nihongo.media.VoceMisaki
import app.nihongo.ui.Pal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Random

/** Un passo del ripasso: presentare un kanji nuovo oppure fare una domanda. */
sealed class PassoKanji {
    abstract val kanji: String

    data class Presenta(override val kanji: String) : PassoKanji()

    /** [ripresa] = domanda rifatta in fondo dopo un errore (non cambia il ripasso dilazionato). */
    data class Chiedi(override val kanji: String, val ripresa: Boolean) : PassoKanji()
}

class KanjiRipassoViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private val rnd = Random()

    val passi = mutableStateListOf<PassoKanji>()
    var indice by mutableIntStateOf(0)
        private set
    var domanda by mutableStateOf<KanjiQuiz.Domanda?>(null)
        private set
    var scelta by mutableStateOf<Int?>(null)
        private set
    var preparando by mutableStateOf<String?>(null)
        private set
    var pronto by mutableStateOf(false)
        private set
    var giuste by mutableIntStateOf(0)
        private set
    var risposte by mutableIntStateOf(0)
        private set
    var nuoviVisti by mutableIntStateOf(0)
        private set
    /** Kanji nuovi rimandati perche' Claude non ha potuto preparare la scheda (niente internet o niente chiave). */
    var saltati by mutableIntStateOf(0)
        private set

    private val ripresi = HashSet<String>()
    private val risposti = HashSet<String>()
    private var avviato = false

    val finito: Boolean get() = pronto && indice >= passi.size

    fun avvia() {
        if (avviato) return
        avviato = true
        viewModelScope.launch {
            KanjiStore.carica(ctx)
            if (KanjiStore.conteggio == null) {
                KanjiStore.impostaConteggio(withContext(Dispatchers.IO) { KanjiStore.contaNegliEpisodi(ctx) })
            }
            val daRipassare = KanjiStore.daRipassare(ctx).filter { KanjiStore.scheda(ctx, it) != null }
            var nuovi = KanjiStore.prossimiNuovi(ctx, KanjiStore.nuoviConcessi(ctx))
            val daPreparare = nuovi.filter { KanjiStore.scheda(ctx, it) == null }
            if (daPreparare.isNotEmpty()) {
                preparando = "Claude prepara le schede dei kanji nuovi…"
                SchedaKanji.preparaMolte(ctx, daPreparare) { pronte, totale ->
                    viewModelScope.launch { preparando = "Claude prepara le schede dei kanji nuovi ($pronte di $totale)…" }
                }
                preparando = null
                // senza internet o senza chiave si fanno i ripassi e i nuovi che hanno gia' la scheda
                nuovi = nuovi.filter { KanjiStore.scheda(ctx, it) != null }
                saltati = daPreparare.count { KanjiStore.scheda(ctx, it) == null }
            }
            costruisci(daRipassare, nuovi)
            pronto = true
            mostra()
        }
    }

    /** Prima un paio di ripassi per scaldarsi, poi ogni nuovo: presentazione, un ripasso in mezzo, la sua domanda. */
    private fun costruisci(daRipassare: List<String>, nuovi: List<String>) {
        val coda = ArrayDeque(daRipassare)
        repeat(2) { coda.removeFirstOrNull()?.let { passi.add(PassoKanji.Chiedi(it, false)) } }
        for (n in nuovi) {
            passi.add(PassoKanji.Presenta(n))
            coda.removeFirstOrNull()?.let { passi.add(PassoKanji.Chiedi(it, false)) }
            passi.add(PassoKanji.Chiedi(n, false))
        }
        while (coda.isNotEmpty()) passi.add(PassoKanji.Chiedi(coda.removeFirst(), false))
    }

    private fun mostra() {
        scelta = null
        domanda = null
        when (val p = passi.getOrNull(indice)) {
            is PassoKanji.Presenta -> {
                KanjiStore.presenta(ctx, p.kanji)
                nuoviVisti++
            }
            is PassoKanji.Chiedi -> {
                val card = KanjiStore.scheda(ctx, p.kanji)
                if (card == null) {
                    avanti()
                    return
                }
                val livello = KanjiStore.stato(p.kanji)?.livello ?: 0
                val dati = KanjiStore.dati(ctx)
                val tipo = KanjiQuiz.scegli(card, livello, dati, rnd)
                domanda = KanjiQuiz.crea(card, tipo, KanjiStore.tutteLeSchede(ctx), dati, rnd)
            }
            null -> Unit
        }
    }

    fun rispondi(i: Int) {
        val q = domanda ?: return
        if (scelta != null) return
        val p = passi.getOrNull(indice) as? PassoKanji.Chiedi ?: return
        scelta = i
        val giusta = i == q.giusta
        risposte++
        if (giusta) giuste++
        if (!p.ripresa && risposti.add(p.kanji)) KanjiStore.risposta(ctx, p.kanji, giusta)
        if (!giusta && ripresi.add(p.kanji)) passi.add(PassoKanji.Chiedi(p.kanji, true))
    }

    fun avanti() {
        VoceMisaki.ferma()
        if (indice < passi.size) indice++
        mostra()
    }

    /** "Altri N nuovi" alla fine: si concede di piu' per oggi e si riparte. */
    fun ancora() {
        KanjiStore.altriNuovi(ctx)
        passi.clear()
        indice = 0
        giuste = 0
        risposte = 0
        nuoviVisti = 0
        saltati = 0
        ripresi.clear()
        risposti.clear()
        pronto = false
        avviato = false
        avvia()
    }

    fun altriDisponibili(): Boolean = KanjiStore.prossimiNuovi(ctx, 1).isNotEmpty()

    fun quantiAlGiorno(): Int = KanjiStore.nuoviAlGiorno(ctx)

    /** Finito il ripasso: le schede dei prossimi nuovi si preparano subito in sottofondo, per domani. */
    fun preparaDomani() {
        SchedaKanji.preparaInAnticipo(ctx, KanjiStore.prossimiNuovi(ctx, KanjiStore.nuoviConcessi(ctx) + KanjiStore.nuoviAlGiorno(ctx)))
    }
}

/** [sessione] cambia a ogni "Inizia": un ripasso nuovo; tornando da una scheda aperta in mezzo, si riprende da dove si era. */
@Composable
fun KanjiRipassoScreen(sessione: String, onBack: () -> Unit, onApri: (String) -> Unit) {
    val vm: KanjiRipassoViewModel = viewModel(key = "kanjiripasso-$sessione")
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.avvia() }
    DisposableEffect(Unit) { onDispose { VoceMisaki.ferma() } }

    Column(
        Modifier
            .fillMaxSize()
            .background(Pal.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Intestazione: chiudi, barra di avanzamento, "3 di 8"
        Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Filled.Close, contentDescription = "Chiudi", tint = Pal.Text) }
            Column(Modifier.weight(1f)) {
                Text("Ripasso kanji", color = Pal.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(7.dp))
                val totale = vm.passi.size.coerceAtLeast(1)
                Box(Modifier.fillMaxWidth().padding(end = 14.dp).height(5.dp).background(Pal.Surface2, RoundedCornerShape(3.dp))) {
                    val f = (vm.indice.coerceAtMost(vm.passi.size).toFloat() / totale).coerceIn(0f, 1f)
                    if (f > 0f) Box(Modifier.fillMaxWidth(f).height(5.dp).background(Pal.Accent, RoundedCornerShape(3.dp)))
                }
            }
            if (vm.passi.isNotEmpty() && !vm.finito) {
                Text("${(vm.indice + 1).coerceAtMost(vm.passi.size)} di ${vm.passi.size}", color = Pal.Muted, fontSize = 13.sp)
            }
        }

        val passo = vm.passi.getOrNull(vm.indice)
        when {
            !vm.pronto -> Centro {
                CircularProgressIndicator(color = Pal.Accent)
                Spacer(Modifier.height(14.dp))
                Text(vm.preparando ?: "Preparo il ripasso…", color = Pal.Muted, fontSize = 14.sp, textAlign = TextAlign.Center)
            }
            vm.finito -> Fine(vm, onBack)
            passo is PassoKanji.Presenta -> Presentazione(passo.kanji, onApri) { vm.avanti() }
            else -> vm.domanda?.let { q -> DomandaKanji(q, vm.scelta, onRispondi = { vm.rispondi(it) }, onAvanti = { vm.avanti() }) }
        }
    }
}

@Composable
private fun Centro(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

/** Un kanji nuovo: lo si guarda con calma, poi arriva la sua domanda. */
@Composable
private fun Presentazione(kanji: String, onApri: (String) -> Unit, onAvanti: () -> Unit) {
    val ctx = LocalContext.current
    val c = KanjiStore.scheda(ctx, kanji) ?: return
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("NUOVO KANJI", color = Pal.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(120.dp).background(Pal.Surface, RoundedCornerShape(22.dp)), contentAlignment = Alignment.Center) {
                    Text(kanji, color = Pal.Text, fontSize = 80.sp)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.significato, color = Pal.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(c.letturaBreve(), color = Pal.TextSoft, fontSize = 15.sp)
                    if (c.nota.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(c.nota, color = Pal.Faint, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                }
            }
            if (c.trucco.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().background(Pal.YellowSoft, RoundedCornerShape(14.dp)).padding(14.dp)) {
                    Text("TRUCCO PER RICORDARLO", color = Pal.Yellow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(c.trucco, color = Pal.Text, fontSize = 14.sp, lineHeight = 21.sp)
                    if (c.parti.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("Pezzi: ${c.parti}", color = Color(0xFFCFB277), fontSize = 12.sp)
                    }
                }
            }
            c.parole.take(3).forEach { w ->
                val id = "kw" + w.jp + w.lettura
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Pal.Surface, RoundedCornerShape(12.dp))
                        .clickable { VoceMisaki.parla(ctx, id, w.lettura) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = Pal.Faint, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(w.jp, color = Pal.Text, fontSize = 17.sp)
                    Text("（${w.lettura}）", color = Pal.Muted, fontSize = 12.sp)
                    Spacer(Modifier.width(8.dp))
                    Text(w.it, color = Pal.TextSoft, fontSize = 13.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                }
            }
            TextButton(onClick = { onApri(kanji) }) { Text("Apri la scheda completa", color = Pal.Muted) }
        }
        Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 18.dp)) {
            Button(
                onClick = onAvanti,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
            ) { Text("Ho capito, chiedimelo", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun DomandaKanji(q: KanjiQuiz.Domanda, scelta: Int?, onRispondi: (Int) -> Unit, onAvanti: () -> Unit) {
    val ctx = LocalContext.current
    val card: KanjiCard = KanjiStore.scheda(ctx, q.kanji) ?: return
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(q.domanda, color = Pal.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                when (q.tipo) {
                    KanjiQuiz.Tipo.CARTELLO -> Box(
                        Modifier
                            .widthIn(min = 220.dp)
                            .background(Color(0xFF1F5B43), RoundedCornerShape(10.dp))
                            .border(4.dp, Color(0xFF17442F), RoundedCornerShape(10.dp))
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(q.mostra, color = Color.White, fontSize = if (q.mostra.length > 4) 36.sp else 50.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
                    }
                    KanjiQuiz.Tipo.SIGNIFICATO -> Box(
                        Modifier.size(132.dp).background(Pal.Surface, RoundedCornerShape(22.dp)),
                        contentAlignment = Alignment.Center,
                    ) { Text(q.mostra, color = Pal.Text, fontSize = 86.sp) }
                    KanjiQuiz.Tipo.LETTURA -> Text(q.mostra, color = Pal.Text, fontSize = 46.sp)
                    KanjiQuiz.Tipo.QUALE_KANJI -> Box(
                        Modifier.fillMaxWidth().background(Pal.Surface, RoundedCornerShape(16.dp)).padding(vertical = 22.dp, horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("«${q.mostra}»", color = Pal.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
                }
            }
            if (q.sotto.isNotEmpty()) {
                Text(q.sotto, color = Pal.Faint, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }

            // Risposte in due colonne
            q.opzioni.chunked(2).forEachIndexed { r, coppia ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    coppia.forEachIndexed { k, testo ->
                        val i = r * 2 + k
                        val giusta = i == q.giusta
                        val (bordo, sfondo, colore) = when {
                            scelta == null -> Triple(Pal.Line, Color.Transparent, Pal.Text)
                            giusta -> Triple(Pal.Green, Pal.GreenSoft, Pal.Green)
                            i == scelta -> Triple(Pal.Red, Pal.AccentSoft, Pal.Red)
                            else -> Triple(Pal.Line, Color.Transparent, Pal.Faint)
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .height(58.dp)
                                .background(sfondo, RoundedCornerShape(14.dp))
                                .border(if (scelta != null && (giusta || i == scelta)) 2.dp else 1.dp, bordo, RoundedCornerShape(14.dp))
                                .clickable(enabled = scelta == null) { onRispondi(i) }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                testo,
                                color = colore,
                                fontSize = when (q.tipo) {
                                    KanjiQuiz.Tipo.QUALE_KANJI -> 30.sp
                                    KanjiQuiz.Tipo.LETTURA -> 18.sp
                                    else -> if (testo.length > 18) 13.sp else 15.sp
                                },
                                fontWeight = if (scelta != null && giusta) FontWeight.SemiBold else FontWeight.Normal,
                                textAlign = TextAlign.Center,
                                lineHeight = 18.sp,
                            )
                        }
                    }
                    if (coppia.size == 1) Spacer(Modifier.weight(1f))
                }
            }

            // Spiegazione dopo la risposta
            if (scelta != null) {
                val bene = scelta == q.giusta
                val id = "kq" + q.kanji + q.parola
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(if (bene) Pal.GreenSoft else Pal.AccentSoft, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (bene) "GIUSTO" else "ERA: ${q.opzioni[q.giusta]}",
                            color = if (bene) Pal.Green else Pal.Red,
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                        )
                        Row(
                            Modifier.clickable { VoceMisaki.parla(ctx, id, daAscoltare(q, card)) }.padding(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = Pal.Muted, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Ascolta", color = Pal.Muted, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(spiegazione(ctx, q, card), color = Pal.TextSoft, fontSize = 14.sp, lineHeight = 21.sp)
                    if (!bene) {
                        Spacer(Modifier.height(6.dp))
                        Text("Te lo richiedo alla fine.", color = Pal.Muted, fontSize = 12.sp)
                    }
                }
            }
        }
        Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 18.dp)) {
            Button(
                onClick = onAvanti,
                enabled = scelta != null,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg, disabledContainerColor = Pal.Surface2),
            ) { Text("Prossima domanda", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun Fine(vm: KanjiRipassoViewModel, onBack: () -> Unit) {
    val altri = vm.altriDisponibili()
    LaunchedEffect(Unit) { vm.preparaDomani() }
    Centro {
        if (vm.passi.isEmpty()) {
            Text("Niente da ripassare adesso", color = Pal.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(
                "I kanji che hai già visto torneranno quando sarà il momento giusto.",
                color = Pal.Muted, fontSize = 14.sp, textAlign = TextAlign.Center,
            )
        } else {
            Text("Fatto!", color = Pal.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("${vm.giuste} giuste su ${vm.risposte}", color = Pal.TextSoft, fontSize = 17.sp)
            if (vm.nuoviVisti > 0) {
                Spacer(Modifier.height(4.dp))
                Text("${vm.nuoviVisti} ${if (vm.nuoviVisti == 1) "kanji nuovo" else "kanji nuovi"}", color = Pal.Muted, fontSize = 14.sp)
            }
            Spacer(Modifier.height(6.dp))
            Text("Quelli sbagliati tornano tra pochi minuti, gli altri nei prossimi giorni.", color = Pal.Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        if (vm.saltati > 0) {
            Spacer(Modifier.height(10.dp))
            Text(
                "${vm.saltati} kanji nuovi rimandati: Claude non ha potuto preparare la scheda (serve internet e la chiave API).",
                color = Pal.Yellow, fontSize = 13.sp, textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(24.dp))
        if (altri) {
            OutlinedButton(onClick = { vm.ancora() }, shape = RoundedCornerShape(14.dp)) { Text("Altri ${vm.quantiAlGiorno()} nuovi", color = Pal.Text) }
            Spacer(Modifier.height(10.dp))
        }
        Button(
            onClick = onBack,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
        ) { Text("Torna ai kanji", fontWeight = FontWeight.SemiBold) }
    }
}
