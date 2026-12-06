package app.nihongo.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nihongo.data.Quaderno
import app.nihongo.ui.Pal
import app.nihongo.ui.ScreenTitle

/**
 * Le frasi salvate dagli episodi. Per ora un elenco da riascoltare;
 * la ripetizione dilazionata (flashcard) arriva in una prossima versione.
 */
@Composable
fun RipassoScreen(onAscolta: (episodio: String, inizioMs: Long) -> Unit) {
    val ctx = LocalContext.current
    Quaderno.carica(ctx)
    @Suppress("UNUSED_VARIABLE") val v = Quaderno.versione
    val frasi = Quaderno.frasi.reversed()

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Ripasso")
        Text(
            "Le frasi che salvi negli episodi finiscono qui. Le flashcard con la ripetizione dilazionata arrivano nella prossima versione.",
            color = Pal.Muted, fontSize = 13.sp, lineHeight = 18.sp,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        if (frasi.isEmpty()) {
            Text(
                "Ancora nessuna frase salvata: nel player tocca il segnalibro accanto alla battuta, o una parola e poi «Salva».",
                color = Pal.TextSoft, fontSize = 14.sp, lineHeight = 20.sp,
                modifier = Modifier.padding(20.dp).fillMaxWidth().background(Pal.Surface, RoundedCornerShape(16.dp)).padding(16.dp),
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(frasi, key = { it.id }) { f ->
                    Column(Modifier.fillMaxWidth().background(Pal.Surface, RoundedCornerShape(16.dp)).padding(start = 14.dp, top = 12.dp, bottom = 6.dp, end = 4.dp)) {
                        Text(f.jp, color = Pal.Text, fontSize = 19.sp, lineHeight = 27.sp, modifier = Modifier.padding(end = 10.dp))
                        if (!f.it.isNullOrBlank()) Text("«${f.it}»", color = Pal.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, end = 10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                listOfNotNull(f.titolo, if (f.episodio != null) durata(f.inizioMs) else null, f.parola?.let { "parola: $it" }).joinToString(" · "),
                                color = Pal.Faint, fontSize = 12.sp, modifier = Modifier.weight(1f),
                            )
                            if (f.episodio != null) {
                                TextButton(onClick = { onAscolta(f.episodio, (f.inizioMs - 300).coerceAtLeast(0)) }) {
                                    Text("Riascolta", color = Pal.Accent, fontSize = 13.sp)
                                }
                            }
                            IconButton(onClick = { Quaderno.togliFrase(ctx, f.id) }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Togli", tint = Pal.Faint)
                            }
                        }
                    }
                }
            }
        }
    }
}
