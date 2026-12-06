package app.nihongo.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nihongo.core.Curriculum
import app.nihongo.core.Progress
import app.nihongo.data.Quaderno
import app.nihongo.ui.MisakiAvatar
import app.nihongo.ui.Pal
import app.nihongo.ui.SectionLabel
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Il percorso: decisione di oggi, tappe, errori ricorrenti. Legge tutto dal quaderno. */
@Composable
fun PercorsoScreen(onBack: () -> Unit, onVerifica: () -> Unit) {
    val ctx = LocalContext.current
    Quaderno.carica(ctx)
    @Suppress("UNUSED_VARIABLE") val v = Quaderno.versione
    val tappa = Quaderno.tappaAttuale()
    val st = Quaderno.statoTappa(tappa.id)
    val inVerifica = Quaderno.tappe[tappa.id]?.verifica == true
    var chiediVerifica by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Pal.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro", tint = Pal.Text) }
            Text("Il tuo percorso", color = Pal.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Decisione di oggi
            val (titoloDec, testoDec, colore, sfondo) = decisione(st, inVerifica, tappa.titolo)
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(sfondo, RoundedCornerShape(16.dp))
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MisakiAvatar(32.dp)
                    Spacer(Modifier.width(10.dp))
                    SectionLabel(titoloDec, Modifier)
                }
                Spacer(Modifier.height(8.dp))
                Text(testoDec, color = colore, fontSize = 14.sp, lineHeight = 20.sp)
                if (!inVerifica && st.decision != Progress.Decision.AVANTI) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = { chiediVerifica = true }) {
                        Text("La so già: mettimi alla prova", color = Pal.Text, fontSize = 13.sp)
                    }
                }
            }

            // Tappe
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Le tappe")
                Curriculum.TAPPE.forEachIndexed { i, t ->
                    val stato = Quaderno.tappe[t.id]?.stato ?: "da_fare"
                    val attuale = t.id == tappa.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .alpha(if (stato == "fatto" || attuale) 1f else 0.5f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        when {
                            stato == "fatto" -> Box(
                                Modifier.size(24.dp).background(Pal.GreenSoft, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Filled.Check, contentDescription = "fatta", tint = Pal.Green, modifier = Modifier.size(14.dp)) }
                            attuale -> Box(Modifier.size(24.dp).border(2.dp, Pal.Yellow, CircleShape))
                            else -> Box(Modifier.size(24.dp).border(2.dp, Pal.Line, CircleShape))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${i + 1}. ${t.titolo}",
                                color = Pal.Text,
                                fontSize = 15.sp,
                                fontWeight = if (attuale) FontWeight.SemiBold else FontWeight.Normal,
                            )
                            if (attuale) {
                                val frac = (st.okInWindow.toFloat() / Progress.NEED).coerceIn(0f, 1f)
                                Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(5.dp).background(Pal.Surface2, RoundedCornerShape(3.dp))) {
                                    Box(Modifier.fillMaxWidth(frac).height(5.dp).background(Pal.Yellow, RoundedCornerShape(3.dp)))
                                }
                                Text(
                                    "${st.okInWindow} giuste sulle ultime ${st.windowSize} · lezioni: ${st.lessonsWithOk} di ${Progress.MIN_LESSONS}",
                                    color = Pal.Muted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                        Text(
                            when {
                                stato == "fatto" -> "fatta"
                                attuale && inVerifica -> "verifica"
                                attuale -> "in corso"
                                else -> ""
                            },
                            color = if (stato == "fatto") Pal.Green else Pal.Yellow,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            // Errori ricorrenti
            val ricorrenti = Quaderno.errori.values.sortedByDescending { it.volte }.take(6)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("Errori che ripeti")
                if (ricorrenti.isEmpty()) {
                    Text("Ancora nessuno registrato.", color = Pal.Muted, fontSize = 14.sp)
                } else {
                    Column(Modifier.fillMaxWidth().background(Pal.Surface, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 4.dp)) {
                        ricorrenti.forEachIndexed { i, e ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                                Text(e.testo, color = Pal.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                Text("${e.volte} ${if (e.volte == 1) "volta" else "volte"}", color = if (e.volte >= 3) Pal.Red else Pal.Yellow, fontSize = 13.sp)
                            }
                            if (i < ricorrenti.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(Pal.Surface2))
                        }
                    }
                }
            }

            // Numeri
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Numero(Quaderno.parole.size.toString(), "parole nel quaderno", Modifier.weight(1f))
                Numero(Quaderno.frasi.size.toString(), "frasi salvate", Modifier.weight(1f))
                val giorni = ChronoUnit.DAYS.between(LocalDate.now(), LocalDate.of(2027, 3, 8))
                if (giorni > 0) Numero(giorni.toString(), "giorni al viaggio", Modifier.weight(1f))
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (chiediVerifica) {
        AlertDialog(
            onDismissRequest = { chiediVerifica = false },
            title = { Text("Mettiti alla prova") },
            text = {
                Text(
                    "Misaki ti fa 5 domande secche su «${tappa.titolo}». Se rispondi giusto a tutte e 5, la tappa è superata " +
                        "e passi alla successiva. Al primo errore si torna a lavorarci normalmente."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    chiediVerifica = false
                    onVerifica()
                }) { Text("Iniziamo", color = Pal.Accent) }
            },
            dismissButton = { TextButton(onClick = { chiediVerifica = false }) { Text("Annulla") } },
            containerColor = Pal.Surface,
        )
    }
}

private data class Dec(val titolo: String, val testo: String, val colore: androidx.compose.ui.graphics.Color, val sfondo: androidx.compose.ui.graphics.Color)

private fun decisione(st: Progress.Status, verifica: Boolean, titolo: String): Dec = when {
    verifica -> Dec(
        "Verifica in corso",
        "Stai dimostrando di sapere già «$titolo»: servono 5 risposte giuste di fila. Le domande te le fa Misaki nella chat.",
        Pal.Yellow, Pal.YellowSoft,
    )
    st.decision == Progress.Decision.NUOVA -> Dec(
        "Tappa nuova",
        "Si comincia «$titolo». Misaki te la introduce con calma. Per superarla servono ${Progress.NEED} risposte giuste sulle ultime ${Progress.WINDOW}, in almeno ${Progress.MIN_LESSONS} lezioni diverse.",
        Pal.TextSoft, Pal.Surface,
    )
    st.decision == Progress.Decision.FERMATI -> Dec(
        "Decisione di oggi: ci fermiamo",
        "Le ultime risposte su «$titolo» non sono andate bene: Misaki la riprende con esempi nuovi e più semplici prima di andare avanti. Oggi sei a ${st.okInWindow} giuste su ${st.windowSize}.",
        Pal.Yellow, Pal.YellowSoft,
    )
    else -> {
        val manca = buildString {
            val mancanoGiuste = (Progress.NEED - st.okInWindow).coerceAtLeast(0)
            if (st.windowSize < Progress.WINDOW || mancanoGiuste > 0) append("servono ancora risposte giuste")
            if (st.lessonsWithOk < Progress.MIN_LESSONS) {
                if (isNotEmpty()) append(" e ")
                append("almeno un'altra lezione in un altro momento (più di 3 ore dopo)")
            }
        }
        Dec(
            "Decisione di oggi: continuiamo",
            "Su «$titolo» sei a ${st.okInWindow} giuste sulle ultime ${st.windowSize}" + (if (manca.isNotEmpty()) ": $manca." else "."),
            Pal.TextSoft, Pal.Surface,
        )
    }
}

@Composable
private fun Numero(valore: String, etichetta: String, modifier: Modifier) {
    Column(modifier.background(Pal.Surface, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Text(valore, color = Pal.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(etichetta, color = Pal.Muted, fontSize = 12.sp)
    }
}
