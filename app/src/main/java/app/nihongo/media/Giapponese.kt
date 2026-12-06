package app.nihongo.media

import app.nihongo.core.JapaneseText
import com.atilika.kuromoji.ipadic.Tokenizer

/** Una parola di una battuta, gia' divisa e con la lettura in hiragana sopra i kanji. */
data class ParolaFrase(
    val superficie: String,
    val base: String,
    val lettura: String, // hiragana, vuota se sconosciuta
    val tipo: String, // categoria grammaticale in italiano
    val pezzi: List<Pair<String, String?>>, // testo e furigana (null = niente furigana)
    val toccabile: Boolean,
)

/**
 * Divide il giapponese in parole con Kuromoji (dizionario IPADIC dentro l'app, funziona senza internet).
 * La prima preparazione richiede qualche secondo: va fatta fuori dal thread principale.
 */
object Giapponese {
    @Volatile
    private var tokenizer: Tokenizer? = null

    @Volatile
    var errore: String? = null
        private set

    val pronto: Boolean get() = tokenizer != null

    fun prepara(): Boolean {
        if (tokenizer != null) return true
        synchronized(this) {
            if (tokenizer == null) {
                try {
                    tokenizer = Tokenizer()
                } catch (t: Throwable) {
                    errore = t.javaClass.simpleName + ": " + (t.message ?: "")
                    return false
                }
            }
        }
        return true
    }

    private val TIPI = mapOf(
        "名詞" to "nome",
        "動詞" to "verbo",
        "形容詞" to "aggettivo",
        "副詞" to "avverbio",
        "助詞" to "particella",
        "助動詞" to "ausiliare",
        "連体詞" to "determinante",
        "接続詞" to "congiunzione",
        "感動詞" to "esclamazione",
        "接頭詞" to "prefisso",
        "記号" to "simbolo",
        "フィラー" to "intercalare",
    )

    /** Una lista di parole per ogni riga della battuta. Senza dizionario: ogni riga resta una parola sola. */
    fun analizza(testo: String): List<List<ParolaFrase>> {
        val tk = tokenizer
        return testo.split('\n').filter { it.isNotBlank() }.map { riga ->
            if (tk == null) {
                listOf(ParolaFrase(riga, riga, "", "", listOf(riga to null), true))
            } else {
                tk.tokenize(riga).map { t ->
                    val sup = t.surface
                    val lettura = t.reading?.takeIf { it != "*" }?.let { JapaneseText.toHiragana(it) } ?: ""
                    val pos = t.partOfSpeechLevel1 ?: ""
                    val base = t.baseForm?.takeIf { it != "*" } ?: sup
                    val pezzi = JapaneseText.furigana(sup, lettura).map { arr -> arr[0] to arr[1] }
                    val toccabile = pos != "記号" && sup.isNotBlank() && (JapaneseText.hasJapanese(sup) || sup.any { it.isLetterOrDigit() })
                    ParolaFrase(sup, base, lettura, TIPI[pos] ?: "parola", pezzi, toccabile)
                }
            }
        }
    }
}
