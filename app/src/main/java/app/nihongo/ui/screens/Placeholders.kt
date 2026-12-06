package app.nihongo.ui.screens

import androidx.compose.runtime.Composable
import app.nihongo.ui.ComingSoon

@Composable
fun LibreriaScreen() {
    ComingSoon(
        title = "Libreria",
        kanji = "映",
        lines = listOf(
            "Qui caricherai i tuoi episodi (.mkv o .mp4) con l'audio giapponese.",
            "Se il file non ha i sottotitoli giapponesi, l'app li generera' dall'audio.",
        ),
    )
}

@Composable
fun RipassoScreen() {
    ComingSoon(
        title = "Ripasso",
        kanji = "復",
        lines = listOf(
            "Qui ripasserai le frasi salvate dagli episodi e dalle lezioni con Misaki,",
            "con voce originale e ripetizione dilazionata.",
        ),
    )
}
