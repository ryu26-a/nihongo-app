package app.nihongo.ui.screens

import app.nihongo.core.Cue
import app.nihongo.core.SubtitlePick

/** Quante battute al massimo si mandano a Misaki per un'interrogazione (circa 3-4 mila token). */
private const val MAX_BATTUTE = 80

/**
 * Le battute su cui Misaki interroga: (giapponese, traduzione o null).
 * [fino] = indice dell'ultima battuta vista nel player (le ultime 80 fin li'); null = tutto l'episodio,
 * preso a intervalli regolari se e' piu' lungo di 80 battute.
 */
fun righeDaInterrogare(cues: List<Cue>, trad: List<Cue>, fino: Int?): List<Pair<String, String?>> {
    if (cues.isEmpty()) return emptyList()
    val scelte = if (fino != null && fino >= 0) {
        cues.take(fino + 1).takeLast(MAX_BATTUTE)
    } else if (cues.size <= MAX_BATTUTE) {
        cues
    } else {
        val passo = cues.size.toDouble() / MAX_BATTUTE
        (0 until MAX_BATTUTE).map { cues[(it * passo).toInt().coerceAtMost(cues.size - 1)] }.distinct()
    }
    return scelte.map { c ->
        val tr = if (trad.isEmpty()) null else SubtitlePick.translationFor(c, trad)
        c.text.replace('\n', ' ').trim() to tr?.replace('\n', ' ')?.trim()?.ifEmpty { null }
    }.filter { it.first.isNotEmpty() }
}
