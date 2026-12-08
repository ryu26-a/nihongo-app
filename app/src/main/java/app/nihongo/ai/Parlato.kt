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

    private val NOME_GOOGLE = Regex("^[a-z]{2,3}-[a-z]{2}-x-([a-z0-9]+)-(local|network)$", RegexOption.IGNORE_CASE)

    /** Nome leggibile di una voce: ja-jp-x-htm-local -> "Voce HTM", ja-JP-language -> "Predefinita". */
    fun etichettaVoce(nome: String): String {
        if (nome.endsWith("-language", ignoreCase = true)) return "Predefinita"
        val m = NOME_GOOGLE.find(nome) ?: return nome
        return "Voce " + m.groupValues[1].uppercase()
    }
}
