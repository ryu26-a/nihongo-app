package app.nihongo.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nihongo.ai.SchedaKanji
import app.nihongo.core.JapaneseText
import app.nihongo.core.KanjiCard
import app.nihongo.core.KanjiQuiz
import app.nihongo.core.KanjiSrs
import app.nihongo.data.KanjiStore
import app.nihongo.ui.Pal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Colori di un kanji secondo lo stato, come nella bozza: imparato verde, in ripasso giallo, nuovo neutro. */
fun coloriKanji(etichetta: String): Pair<Color, Color> = when (etichetta) {
    "imparato" -> Pal.GreenSoft to Pal.Green
    "ripasso" -> Pal.YellowSoft to Pal.Yellow
    else -> Pal.Surface2 to Pal.Text
}

@Composable
fun KanjiTile(kanji: String, etichetta: String, size: Dp = 36.dp, fontSize: TextUnit = 19.sp, onClick: (() -> Unit)? = null) {
    val (sfondo, testo) = coloriKanji(etichetta)
    val m = Modifier
        .size(size)
        .background(sfondo, RoundedCornerShape(10.dp))
    Box(if (onClick != null) m.clickable(onClick = onClick) else m, contentAlignment = Alignment.Center) {
        Text(kanji, color = testo, fontSize = fontSize)
    }
}

@Composable
fun LegendaKanji() {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf("imparato" to Pal.Green, "in ripasso" to Pal.Yellow, "nuovo" to Pal.Line).forEach { (testo, colore) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(colore, RoundedCornerShape(3.dp)))
                Spacer(Modifier.width(5.dp))
                Text(testo, color = Pal.Muted, fontSize = 12.sp)
            }
        }
    }
}

/** Kanji veri di una parola (niente 々, ヶ), senza doppioni. */
fun kanjiDi(parola: String): List<String> =
    parola.filter { JapaneseText.isKanji(it) && it != '々' && it != 'ヶ' && it != 'ヵ' }.map { it.toString() }.distinct()

/** "出 uscire + 口 bocca, apertura": i kanji della parola con il loro significato (quelli che hanno una scheda). */
fun pezziDellaParola(ctx: Context, parola: String): String =
    kanjiDi(parola).mapNotNull { k -> KanjiStore.scheda(ctx, k)?.let { "$k ${it.significato}" } }.joinToString(" + ")

/** Quando tocca il prossimo ripasso, in parole. */
fun quandoRipasso(s: KanjiSrs.Stato?): String {
    if (s == null) return ""
    return when (val g = KanjiSrs.giorniAlRipasso(s, System.currentTimeMillis(), KanjiStore.zona)) {
        0 -> "oggi"
        1 -> "domani"
        else -> "fra $g giorni"
    }
}

/** La spiegazione dopo una risposta del ripasso. */
fun spiegazione(ctx: Context, q: KanjiQuiz.Domanda, card: KanjiCard): String = when (q.tipo) {
    KanjiQuiz.Tipo.CARTELLO -> buildString {
        val pezzi = pezziDellaParola(ctx, q.parola)
        if (pezzi.isNotEmpty() && q.parola.length > 1) append(pezzi).append(" = ")
        append(q.parola).append("（").append(q.lettura).append("）, ").append(q.significatoParola.lowercase()).append('.')
        val c = KanjiStore.dati(ctx).cartello(q.contrario)
        if (c != null) append(" Il contrario è ").append(c.parola).append("（").append(c.lettura).append("）, ")
            .append(c.significato.lowercase()).append('.')
    }
    KanjiQuiz.Tipo.LETTURA -> buildString {
        append(q.parola).append("（").append(q.lettura).append("）: ").append(q.significatoParola).append('.')
        val pezzi = pezziDellaParola(ctx, q.parola)
        if (pezzi.contains("+")) append(" ").append(pezzi).append('.')
    }
    else -> buildString {
        append(card.kanji).append(" = ").append(card.significato)
        if (card.letturaBreve().isNotEmpty()) append(" · ").append(card.letturaBreve())
        append(". ").append(card.trucco)
    }
}

/** Cosa far dire alla voce dopo una risposta: la parola della domanda, o la prima parola del kanji. */
fun daAscoltare(q: KanjiQuiz.Domanda, card: KanjiCard): String =
    q.lettura.ifEmpty { card.parole.firstOrNull()?.lettura ?: card.kun.firstOrNull()?.replace(".", "") ?: card.on.firstOrNull() ?: card.kanji }

/** Nel foglio della parola del player: i kanji della parola, con stato e "Aggiungi al ripasso". */
@Composable
fun KanjiDellaParola(parola: String, frase: String, onApri: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val v = KanjiStore.versione
    val kanji = remember(parola) { kanjiDi(parola) }
    if (kanji.isEmpty()) return
    var preparando by remember { mutableStateOf<String?>(null) }
    var errore by remember { mutableStateOf<String?>(null) }
    val dati = remember { KanjiStore.dati(ctx) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("I KANJI DI QUESTA PAROLA", color = Pal.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        kanji.forEach { k ->
            val card = KanjiStore.scheda(ctx, k)
            val base = dati.base(k)
            val et = KanjiStore.etichetta(k)
            val gruppo = dati.gruppoDi(k)?.nome
            val (_, coloreStato) = coloriKanji(et)
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Pal.Surface2, RoundedCornerShape(14.dp))
                    .clickable { onApri(k) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KanjiTile(k, et, size = 52.dp, fontSize = 30.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            card != null -> "${card.significato} · ${card.letturaBreve()}"
                            base != null -> listOfNotNull(base.on.firstOrNull(), base.kun.firstOrNull()?.let { KanjiCard.kunDaVedere(it) })
                                .joinToString(" / ") + " · scheda da preparare"
                            else -> "scheda ancora da preparare"
                        },
                        color = Pal.Text, fontSize = 15.sp,
                    )
                    Text(
                        when (et) {
                            "imparato" -> "imparato" + (gruppo?.let { " · gruppo $it" } ?: "")
                            "ripasso" -> "in ripasso · prossimo ${quandoRipasso(KanjiStore.stato(k))}"
                            else -> if (gruppo != null) "nuovo · nel gruppo $gruppo" else "non ancora nel tuo percorso"
                        },
                        color = if (et == "nuovo") Pal.Muted else coloreStato, fontSize = 12.sp,
                    )
                }
                when {
                    preparando == k -> CircularProgressIndicator(Modifier.size(18.dp), color = Pal.Accent, strokeWidth = 2.dp)
                    et == "nuovo" -> TextButton(onClick = {
                        errore = null
                        if (card != null) {
                            KanjiStore.aggiungi(ctx, k)
                        } else {
                            preparando = k
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { SchedaKanji.prepara(ctx, k, listOf(frase)) }
                                    KanjiStore.aggiungi(ctx, k)
                                } catch (e: Exception) {
                                    errore = e.message ?: "Non sono riuscito a preparare la scheda: riprova."
                                }
                                preparando = null
                            }
                        }
                    }) { Text("Aggiungi", color = Pal.Accent) }
                    else -> Text("›", color = Pal.Muted, fontSize = 18.sp)
                }
            }
        }
        errore?.let { Text(it, color = Pal.Yellow, fontSize = 12.sp) }
        if (kanji.any { KanjiStore.etichetta(it) == "nuovo" }) {
            Text(
                "Se un kanji non è ancora nel tuo percorso, da qui lo aggiungi al ripasso: è così che entrano i kanji «dai tuoi episodi».",
                color = Pal.Muted, fontSize = 12.sp, lineHeight = 17.sp,
            )
        }
    }
}
