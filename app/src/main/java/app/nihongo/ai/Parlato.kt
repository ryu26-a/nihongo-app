package app.nihongo.ai

import app.nihongo.core.JapaneseText

/**
 * Cosa Misaki pronuncia ad alta voce e come si chiamano le voci.
 * Niente Android qui dentro: si prova sulla JVM (ParlatoTest).
 */
object Parlato {
    /** Piu' lettere latine che caratteri giapponesi: e' una riga di istruzioni in italiano. */
    fun rigaItaliana(line: String): Boolean {
        var latin = 0
        var jp = 0
        for (c in line) {
            if (c in 'a'..'z' || c in 'A'..'Z' || c in "àèéìòù") latin++
            else if (JapaneseText.isKana(c) || JapaneseText.isKanji(c)) jp++
        }
        return latin > jp
    }

    /**
     * Lettura tra parentesi subito dopo una parola con kanji: 日本（にほん）, 行（い）きます, 見せて（みせて）.
     * Una parentesi di sola kana senza kanji prima (es. （はい）) resta: e' una risposta d'esempio, non una lettura.
     */
    private val LETTURA = Regex(
        "(?<=[\\u3400-\\u9FFF\\uF900-\\uFAFF々〆ヶ][\\u3041-\\u309F]{0,4})[（(][\\u3041-\\u309F\\u30A0-\\u30FFー・\\s]+[）)]"
    )

    /** Parentesi senza giapponese dentro: romaji o note in italiano, es. (konnichiwa). */
    private val SENZA_GIAPPONESE = Regex("[（(][^（）()\\u3040-\\u30FF\\u3400-\\u9FFF\\uF900-\\uFAFF々]*[）)]")

    /** Segni di formattazione che la voce leggerebbe o che non servono. */
    private val MARCATORI = Regex("[*_#`>|]")

    /** Punto elenco o numero all'inizio della riga. */
    private val ELENCO = Regex("^\\s*(?:[-•・]|\\d+[.)])\\s+")

    private val SPAZI = Regex("\\s{2,}")

    /** Una riga giapponese pronta per la voce: senza letture tra parentesi, romaji e formattazione. */
    fun pulisci(riga: String): String = riga
        .replace(ELENCO, "")
        .replace(LETTURA, "")
        .replace(SENZA_GIAPPONESE, "")
        .replace(MARCATORI, "")
        .replace(SPAZI, " ")
        .trim()

    /**
     * Le righe giapponesi di una risposta di Misaki, nell'ordine, pulite per la sintesi vocale.
     * Restano fuori le traduzioni (→), le correzioni (✎), le istruzioni in italiano e la riga REGISTRO.
     */
    fun testoParlato(messaggio: String): String = messaggio.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .filterNot {
            it.startsWith(Misaki.REGISTRO_PREFIX) || it.startsWith(Misaki.TRANSLATION_PREFIX) ||
                it.startsWith(Misaki.NOTE_PREFIX)
        }
        .filterNot { rigaItaliana(it) }
        .map { pulisci(it) }
        .filter { JapaneseText.hasJapanese(it) }
        .joinToString("\n")

    /**
     * Il testo da mandare a Misaki per una risposta detta a voce. [alternative]: altre trascrizioni possibili del
     * riconoscimento vocale (al massimo due, su una riga a parte): Misaki sceglie quella che ha senso nel discorso.
     */
    fun messaggioVocale(trascrizione: String, alternative: List<String> = emptyList()): String {
        val t = trascrizione.trim()
        val alt = alternative.map { it.trim() }.filter { it.isNotBlank() && it != t }.distinct().take(2)
        return Misaki.VOICE_PREFIX + " " + t + if (alt.isEmpty()) "" else "\n[forse: " + alt.joinToString(" | ") + "]"
    }

    /**
     * Mette in fila i giri d'ascolto (il riconoscitore riparte a ogni pausa finche' il dito resta giu'): la prima
     * trascrizione e' quella piu' probabile di ogni giro, unite con uno spazio; le alternative cambiano un giro alla
     * volta con la sua seconda trascrizione (al massimo due).
     */
    fun unisciGiri(giri: List<List<String>>): List<String> {
        val puliti = giri.map { g -> g.map { it.trim() }.filter { it.isNotEmpty() }.distinct() }.filter { it.isNotEmpty() }
        if (puliti.isEmpty()) return emptyList()
        if (puliti.size == 1) return puliti[0]
        val principale = puliti.joinToString(" ") { it[0] }
        val alternative = puliti.indices.filter { puliti[it].size > 1 }.take(2).map { k ->
            puliti.mapIndexed { i, g -> if (i == k) g[1] else g[0] }.joinToString(" ")
        }
        return (listOf(principale) + alternative).distinct()
    }

    /** La trascrizione principale (senza la riga delle alternative), se il messaggio e' stato detto a voce. */
    fun trascrizione(messaggio: String): String? =
        if (messaggio.startsWith(Misaki.VOICE_PREFIX)) {
            messaggio.removePrefix(Misaki.VOICE_PREFIX).trim().lineSequence().first().trim()
        } else {
            null
        }

    // --- Lezioni in classe (Professoressa) ---

    /** Un pezzo di una risposta in classe: righe normali oppure le righe scritte alla lavagna. */
    data class Blocco(val lavagna: Boolean, val righe: List<String>)

    private fun marcatoreLavagna(riga: String): Int {
        val t = riga.trim().uppercase()
        return when (t) {
            Professoressa.LAVAGNA -> 1
            Professoressa.FINE_LAVAGNA -> -1
            else -> 0
        }
    }

    /**
     * Divide una risposta di Misaki in classe in blocchi: righe normali e lavagna (tra [LAVAGNA] e [/LAVAGNA]; se la
     * chiusura manca, la lavagna arriva fino in fondo). Spariscono le righe vuote e la riga REGISTRO.
     */
    fun blocchi(messaggio: String): List<Blocco> {
        val out = ArrayList<Blocco>()
        var lavagna = false
        val righe = ArrayList<String>()
        fun chiudi() {
            if (righe.isNotEmpty()) out.add(Blocco(lavagna, righe.toList()))
            righe.clear()
        }
        for (raw in messaggio.lines()) {
            val riga = raw.trimEnd()
            if (riga.isBlank() || riga.trimStart().startsWith(Misaki.REGISTRO_PREFIX)) continue
            when (marcatoreLavagna(riga)) {
                1 -> { chiudi(); lavagna = true }
                -1 -> { chiudi(); lavagna = false }
                else -> righe.add(riga.trim())
            }
        }
        chiudi()
        return out
    }

    private const val KANJI = "\\u3400-\\u9FFF\\uF900-\\uFAFF々〆ヶ"
    private const val HIRAGANA = "\\u3041-\\u309F"

    /** Parola con kanji, eventuale coda in hiragana e lettura tra parentesi: 日本（にほん）, 見せて（みせて）. */
    private val RUBY = Regex("([$KANJI]+)([$HIRAGANA]{0,4})[（(]([$HIRAGANA\\u30A0-\\u30FFー]+)[）)]")

    /**
     * Una riga giapponese in pezzi (testo, furigana): le letture tra parentesi vanno sopra i kanji, la coda in
     * hiragana resta sotto senza furigana. 行（い）きます → [行/い, きます]; 見せて（みせて） → [見/み, せて].
     */
    fun rubyPezzi(riga: String): List<Pair<String, String?>> {
        val out = ArrayList<Pair<String, String?>>()
        var i = 0
        for (m in RUBY.findAll(riga)) {
            if (m.range.first > i) out.add(riga.substring(i, m.range.first) to null)
            val kanji = m.groupValues[1]
            val coda = m.groupValues[2]
            val lettura = m.groupValues[3]
            when {
                coda.isEmpty() -> out.add(kanji to lettura)
                lettura.endsWith(coda) && lettura.length > coda.length -> {
                    out.add(kanji to lettura.dropLast(coda.length))
                    out.add(coda to null)
                }
                else -> out.add((kanji + coda) to lettura)
            }
            i = m.range.last + 1
        }
        if (i < riga.length) out.add(riga.substring(i) to null)
        return out
    }

    /** Romaji o note latine tra parentesi subito dopo il giapponese: こんにちは (konnichiwa). Non si leggono. */
    private val ROMAJI_DOPO = Regex("(?<=[\\u3040-\\u30FF$KANJI。、！？」])\\s*[（(][A-Za-zÀ-ÿĀ-ž' .,-]+[）)]")

    /**
     * Quello che la voce legge di una risposta in classe, in pezzi con la lingua: "it" (voce italiana) o "ja" (voce di
     * Misaki). Si leggono anche le traduzioni e le correzioni, come farebbe la professoressa; dentro una riga italiana
     * le parole giapponesi passano alla voce giapponese. Spariscono letture, romaji, marcatori della lavagna e REGISTRO.
     */
    fun partiDaLeggere(messaggio: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        fun aggiungi(lingua: String, testo: String) {
            val t = testo.replace(MARCATORI, "").replace(SPAZI, " ").trim()
            if (t.isEmpty()) return
            if (lingua == "ja" && !JapaneseText.hasJapanese(t)) return
            if (lingua == "it" && t.none { it.isLetterOrDigit() }) return
            if (out.isNotEmpty() && out.last().first == lingua) {
                out[out.lastIndex] = lingua to (out.last().second + (if (lingua == "ja") "\n" else " ") + t)
            } else {
                out.add(lingua to t)
            }
        }
        for (raw in messaggio.lines()) {
            var riga = raw.trim()
            if (riga.isEmpty() || riga.startsWith(Misaki.REGISTRO_PREFIX) || marcatoreLavagna(riga) != 0) continue
            riga = riga.removePrefix(Misaki.TRANSLATION_PREFIX).removePrefix(Misaki.NOTE_PREFIX).trim()
            riga = riga.replace(ELENCO, "").replace(LETTURA, "").replace(ROMAJI_DOPO, "")
            // pezzi per alfabeto: giapponese contro latino; cifre, spazi e punteggiatura restano col pezzo in corso
            val pezzo = StringBuilder()
            var lingua: String? = null
            for (c in riga) {
                val l = when {
                    JapaneseText.isKana(c) || JapaneseText.isKanji(c) -> "ja"
                    c.isLetter() -> "it"
                    else -> null
                }
                if (l != null && lingua != null && l != lingua) {
                    aggiungi(lingua, pezzo.toString())
                    pezzo.setLength(0)
                }
                if (l != null) lingua = l
                pezzo.append(c)
            }
            lingua?.let { aggiungi(it, pezzo.toString()) }
        }
        return out
    }

    private val FINE_FRASE_JA = Regex("(?<=[。！？!?])")
    private val FINE_FRASE_IT = Regex("(?<=[.!?;:])\\s+")

    /**
     * I pezzi da leggere divisi in frasi (una richiesta alla voce per frase): cosi' la lettura si puo' mettere in pausa
     * e riprendere dalla frase interrotta. Spariscono i pezzi senza lettere o cifre.
     */
    fun frasiDaLeggere(parti: List<Pair<String, String>>): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        for ((lingua, testo) in parti) {
            for (riga in testo.split('\n')) {
                val pezzi = if (lingua == "ja") riga.split(FINE_FRASE_JA) else riga.split(FINE_FRASE_IT)
                pezzi.map { it.trim() }.filter { p -> p.any { it.isLetterOrDigit() } }.forEach { out.add(lingua to it) }
            }
        }
        return out
    }

    private val NOME_GOOGLE = Regex("^[a-z]{2,3}-[a-z]{2}-x-([a-z0-9]+)-(local|network)$", RegexOption.IGNORE_CASE)

    /** Nome leggibile di una voce: ja-jp-x-htm-local -> "Voce HTM", ja-JP-language -> "Predefinita". */
    fun etichettaVoce(nome: String): String {
        if (nome.endsWith("-language", ignoreCase = true)) return "Predefinita"
        val m = NOME_GOOGLE.find(nome) ?: return nome
        return "Voce " + m.groupValues[1].uppercase()
    }
}
