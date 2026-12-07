package app.nihongo.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Un kanji jōyō oltre ai 120 pratici, con i dati del dizionario (KANJIDIC2 e JMdict, EDRDG):
 * letture, significati in inglese e parole comuni con lettura e glossa inglese.
 * La scheda italiana (significato, parole scelte, trucco) la prepara Claude partendo da qui:
 * le letture restano sempre quelle del dizionario.
 */
public final class KanjiBase {
    public final String kanji;
    /** Posizione nella classifica di frequenza dei giornali (1 = il piu' frequente), 0 se non c'e'. */
    public final int frequenza;
    public final int grado;
    public final int tratti;
    public final List<String> on;
    public final List<String> kun;
    public final List<String> significatiEn;
    /** Parole candidate: in [KanjiCard.Parola.it] c'e' la glossa inglese. */
    public final List<KanjiCard.Parola> candidati;
    public final String gruppo;

    public KanjiBase(String kanji, int frequenza, int grado, int tratti, List<String> on, List<String> kun,
                     List<String> significatiEn, List<KanjiCard.Parola> candidati, String gruppo) {
        this.kanji = kanji;
        this.frequenza = frequenza;
        this.grado = grado;
        this.tratti = tratti;
        this.on = Collections.unmodifiableList(new ArrayList<String>(on));
        this.kun = Collections.unmodifiableList(new ArrayList<String>(kun));
        this.significatiEn = Collections.unmodifiableList(new ArrayList<String>(significatiEn));
        this.candidati = Collections.unmodifiableList(new ArrayList<KanjiCard.Parola>(candidati));
        this.gruppo = gruppo == null ? "" : gruppo;
    }
}
