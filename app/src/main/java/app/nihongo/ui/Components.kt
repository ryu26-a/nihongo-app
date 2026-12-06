package app.nihongo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
