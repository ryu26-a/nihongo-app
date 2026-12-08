package app.nihongo.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nihongo.media.VoceMisaki

@Composable
fun ScreenTitle(title: String, kicker: String? = null) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp)) {
        if (kicker != null) Text(kicker, color = Pal.Muted, fontSize = 13.sp)
        Text(title, color = Pal.Text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier,
        color = Pal.Muted,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
    )
}

/** Il cerchio con 美 che rappresenta Misaki-sensei. */
@Composable
fun MisakiAvatar(size: Dp = 48.dp) {
    Box(
        Modifier
            .size(size)
            .background(Pal.AccentSoft, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text("美", color = Pal.Accent, fontSize = (size.value * 0.45f).sp, fontWeight = FontWeight.Bold)
    }
}

/** Schermata provvisoria per le parti non ancora costruite: dice chiaramente cosa arrivera'. */
@Composable
fun ComingSoon(title: String, kanji: String, lines: List<String>) {
    Column(Modifier.fillMaxSize()) {
        ScreenTitle(title)
        Column(
            Modifier
                .fillMaxWidth()
                .padding(20.dp)
                .background(Pal.Surface, RoundedCornerShape(18.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(64.dp)
                    .background(Pal.AccentSoft, RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center,
            ) { Text(kanji, color = Pal.Accent, fontSize = 30.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(4.dp))
            Text("In costruzione", color = Pal.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            lines.forEach {
                Text(it, color = Pal.Muted, fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 20.sp)
            }
        }
    }
}

/**
 * Mentre Misaki parla: Pausa (poi Riprendi, dalla frase interrotta) e Ferma, come un piccolo lettore. Compare e sparisce
 * scorrendo, senza far saltare la schermata.
 */
@Composable
fun ControlliVoce(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val parla = VoceMisaki.inCorso.value
    val pausa = VoceMisaki.inPausa.value
    val stato = when {
        parla != null -> 1
        pausa != null -> 2
        else -> 0
    }
    // mentre la barra sparisce si continua a mostrare l'ultimo stato, non "In pausa" per sbaglio
    var ultimo by remember { mutableIntStateOf(1) }
    LaunchedEffect(stato) { if (stato != 0) ultimo = stato }
    val vista = if (stato != 0) stato else ultimo
    AnimatedVisibility(
        visible = stato != 0,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        BarraVoce(modifier, vista == 1) { if (vista == 1) VoceMisaki.pausa() else VoceMisaki.riprendi(ctx) }
    }
}

@Composable
private fun BarraVoce(modifier: Modifier, parla: Boolean, onPausaRiprendi: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .background(Pal.Surface2, RoundedCornerShape(14.dp))
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (parla) Icons.AutoMirrored.Filled.VolumeUp else Icons.Filled.Pause,
            contentDescription = null,
            tint = Pal.Accent,
            modifier = Modifier.size(18.dp),
        )
        Text(
            if (parla) "Misaki sta parlando" else "In pausa",
            color = Pal.TextSoft,
            fontSize = 13.sp,
            modifier = Modifier.padding(start = 8.dp).weight(1f),
        )
        TextButton(onClick = onPausaRiprendi) {
            Icon(
                if (parla) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = if (parla) Pal.Text else Pal.Accent,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(if (parla) "Pausa" else "Riprendi", color = if (parla) Pal.Text else Pal.Accent, fontSize = 13.sp)
        }
        TextButton(onClick = { VoceMisaki.ferma() }) {
            Icon(Icons.Filled.Stop, contentDescription = null, tint = Pal.Muted, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Ferma", color = Pal.Muted, fontSize = 13.sp)
        }
    }
}
