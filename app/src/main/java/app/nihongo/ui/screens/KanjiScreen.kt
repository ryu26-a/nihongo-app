package app.nihongo.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nihongo.ai.SchedaKanji
import app.nihongo.core.KanjiData
import app.nihongo.data.KanjiStore
import app.nihongo.ui.Pal
import app.nihongo.ui.ScreenTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Quanti kanji si vedono in un gruppo chiuso (gli altri dietro "+N"). */
private const val VISIBILI = 7

/** La scheda Kanji: ripasso di oggi, i 120 pratici a gruppi, i kanji dei tuoi episodi, gli altri jōyō per frequenza. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KanjiScreen(onApri: (String) -> Unit, onRipasso: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        KanjiStore.carica(ctx)
        val c = withContext(Dispatchers.IO) { KanjiStore.contaNegliEpisodi(ctx) }
        KanjiStore.impostaConteggio(c)
        // le schede dei nuovi di oggi e di domani, in sottofondo: cosi' il ripasso parte subito
        SchedaKanji.preparaInAnticipo(ctx, KanjiStore.prossimiNuovi(ctx, KanjiStore.nuoviConcessi(ctx) + KanjiStore.nuoviAlGiorno(ctx)))
    }
    @Suppress("UNUSED_VARIABLE") val v = KanjiStore.versione
    val dati = remember { KanjiStore.dati(ctx) }
    val tutti = remember(dati) { dati.ordine() }
    val daRipassare = KanjiStore.daRipassare(ctx).size
    val nuovi = KanjiStore.prossimiNuovi(ctx, KanjiStore.nuoviConcessi(ctx)).size
    val altriDisponibili = KanjiStore.prossimiNuovi(ctx, 1).isNotEmpty()
    val imparati = KanjiStore.imparati(tutti)
    val alGiorno = KanjiStore.nuoviAlGiorno(ctx)
    var aperti by rememberSaveable { mutableStateOf("") }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenTitle("Kanji", kicker = "漢字") }

        // Ripasso di oggi
        item {
            Riquadro {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        if (daRipassare + nuovi > 0) {
                            Text("Ripasso di oggi", color = Pal.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                listOfNotNull(
                                    if (daRipassare > 0) "$daRipassare kanji da ripassare" else null,
                                    if (nuovi > 0) "$nuovi ${if (nuovi == 1) "nuovo" else "nuovi"}" else null,
                                ).joinToString(" · "),
                                color = Pal.Muted, fontSize = 13.sp,
                            )
                        } else {
                            Text("Per oggi hai finito", color = Pal.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (altriDisponibili) "Se hai voglia, puoi aggiungerne altri." else "Hai già presentato tutti i kanji disponibili.",
                                color = Pal.Muted, fontSize = 13.sp,
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    if (daRipassare + nuovi > 0) {
                        Button(
                            onClick = onRipasso,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
                        ) { Text("Inizia", fontWeight = FontWeight.SemiBold) }
                    } else if (altriDisponibili) {
                        Button(
                            onClick = {
                                KanjiStore.altriNuovi(ctx)
                                onRipasso()
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Pal.Surface2, contentColor = Pal.Text),
                        ) { Text("Altri $alGiorno nuovi") }
                    }
                }
            }
        }

        // Kanji imparati (tutti i jōyō)
        item {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Row {
                    Text("Kanji imparati", color = Pal.TextSoft, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text("$imparati di ${tutti.size}", color = Pal.Muted, fontSize = 13.sp)
                }
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(6.dp).background(Pal.Surface2, RoundedCornerShape(3.dp))) {
                    if (imparati > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth((imparati.toFloat() / tutti.size).coerceAtLeast(0.01f))
                                .height(6.dp)
                                .background(Pal.Green, RoundedCornerShape(3.dp))
                        )
                    }
                }
            }
        }

        // Gruppi dei pratici
        items(dati.gruppi.filter { it.pratico() }, key = { it.id }) { g ->
            val aperto = aperti.split(',').contains(g.id)
            Gruppo(g, aperto, onApri = onApri, onAltri = {
                aperti = if (aperto) aperti.split(',').filter { it != g.id && it.isNotEmpty() }.joinToString(",")
                else (aperti.split(',').filter { it.isNotEmpty() } + g.id).joinToString(",")
            })
        }

        // Dai tuoi episodi
        item {
            val conteggio = KanjiStore.conteggio
            val apertoEp = aperti.split(',').contains("episodi")
            val lista = if (conteggio == null) emptyList() else KanjiStore.kanjiDegliEpisodi(ctx, if (apertoEp) 40 else 12)
            Riquadro {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Dai tuoi episodi", color = Pal.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (!KanjiStore.praticiFiniti(ctx)) Text("dopo i pratici", color = Pal.Muted, fontSize = 12.sp)
                }
                Text(
                    "I più frequenti nei sottotitoli che hai caricato. Dopo i 120 pratici arrivano prima questi, " +
                        "poi gli altri jōyō in ordine di frequenza. Toccane uno per vederlo o aggiungerlo subito.",
                    color = Pal.Muted, fontSize = 12.sp, lineHeight = 17.sp,
                )
                Spacer(Modifier.height(10.dp))
                when {
                    conteggio == null -> Text("Conto i kanji dei tuoi episodi…", color = Pal.Muted, fontSize = 13.sp)
                    lista.isEmpty() -> Text(
                        "Carica un episodio con i sottotitoli giapponesi: qui compariranno i kanji che senti di più.",
                        color = Pal.TextSoft, fontSize = 13.sp, lineHeight = 18.sp,
                    )
                    else -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            lista.forEach { k ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    KanjiTile(k, KanjiStore.etichetta(k), size = 38.dp, fontSize = 20.sp) { onApri(k) }
                                    Spacer(Modifier.height(3.dp))
                                    Text("×${conteggio.conta(k)}", color = Pal.Muted, fontSize = 10.sp)
                                }
                            }
                        }
                        if (KanjiStore.kanjiDegliEpisodi(ctx, 13).size > 12) {
                            Text(
                                if (apertoEp) "Mostrane meno" else "Mostrane di più",
                                color = Pal.Accent, fontSize = 13.sp,
                                modifier = Modifier
                                    .padding(top = 10.dp)
                                    .clickable {
                                        aperti = if (apertoEp) aperti.split(',').filter { it != "episodi" && it.isNotEmpty() }.joinToString(",")
                                        else (aperti.split(',').filter { it.isNotEmpty() } + "episodi").joinToString(",")
                                    },
                            )
                        }
                    }
                }
            }
        }

        // Gli altri jōyō, a gruppi per frequenza
        item {
            Text(
                "TUTTI I KANJI D'USO COMUNE (JŌYŌ), DAL PIÙ FREQUENTE",
                color = Pal.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp),
            )
        }
        items(dati.gruppi.filter { !it.pratico() }, key = { it.id }) { g ->
            val aperto = aperti.split(',').contains(g.id)
            Gruppo(g, aperto, onApri = onApri, onAltri = {
                aperti = if (aperto) aperti.split(',').filter { it != g.id && it.isNotEmpty() }.joinToString(",")
                else (aperti.split(',').filter { it.isNotEmpty() } + g.id).joinToString(",")
            })
        }

        item { Box(Modifier.padding(horizontal = 20.dp)) { LegendaKanji() } }
        item {
            Text(
                "Letture e parole dei jōyō: KANJIDIC2 e JMdict (EDRDG), licenza CC BY-SA 4.0.",
                color = Pal.Faint, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Gruppo(g: KanjiData.Gruppo, aperto: Boolean, onApri: (String) -> Unit, onAltri: () -> Unit) {
    val kanji = g.elenco
    Riquadro {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(g.nome, color = Pal.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("${KanjiStore.imparati(kanji)} di ${kanji.size}", color = Pal.Muted, fontSize = 12.sp)
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            val mostrati = if (aperto || kanji.size <= VISIBILI + 1) kanji else kanji.take(VISIBILI)
            mostrati.forEach { k -> KanjiTile(k, KanjiStore.etichetta(k)) { onApri(k) } }
            if (kanji.size > VISIBILI + 1) {
                Box(
                    Modifier
                        .size(36.dp)
                        .background(Pal.Bg, RoundedCornerShape(10.dp))
                        .clickable(onClick = onAltri),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (aperto) "−" else "+${kanji.size - VISIBILI}", color = Pal.Muted, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun Riquadro(content: @Composable () -> Unit) {
    Column(
        Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .background(Pal.Surface, RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) { content() }
}
