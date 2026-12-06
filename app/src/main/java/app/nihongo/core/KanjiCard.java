package app.nihongo.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * La scheda di un kanji: significato in italiano, letture, parole utili, pezzi e trucco per ricordarlo.
 * Le schede dei kanji pratici vengono da assets/kanji/pratici.tsv; quelle dei kanji degli episodi le prepara Claude.
 */
public final class KanjiCard {
    public static final class Parola {
        public final String jp;
        public final String lettura;
        public final String it;

        public Parola(String jp, String lettura, String it) {
            this.jp = jp;
            this.lettura = lettura;
            this.it = it;
        }
    }

    public final String kanji;
    public final String significato;
    /** Letture on in katakana. */
    public final List<String> on;
    /** Letture kun in hiragana, con il punto prima dell'okurigana (た.べる). */
    public final List<String> kun;
    public final List<Parola> parole;
    /** Pezzi riconoscibili, es. "馬 cavallo · 尺 misura, tratto"; vuoto se non ce ne sono. */
    public final String parti;
    public final String trucco;
    /** Dove lo si incontra nella vita reale; vuoto se non c'e'. */
    public final String nota;
    /** Id del gruppo dei pratici; vuoto per i kanji degli episodi. */
    public final String gruppo;

    public KanjiCard(String kanji, String significato, List<String> on, List<String> kun, List<Parola> parole,
                     String parti, String trucco, String nota, String gruppo) {
        this.kanji = kanji;
        this.significato = significato == null ? "" : significato;
        this.on = Collections.unmodifiableList(new ArrayList<String>(on == null ? Collections.<String>emptyList() : on));
        this.kun = Collections.unmodifiableList(new ArrayList<String>(kun == null ? Collections.<String>emptyList() : kun));
        this.parole = Collections.unmodifiableList(new ArrayList<Parola>(parole == null ? Collections.<Parola>emptyList() : parole));
        this.parti = parti == null ? "" : parti;
        this.trucco = trucco == null ? "" : trucco;
        this.nota = nota == null ? "" : nota;
        this.gruppo = gruppo == null ? "" : gruppo;
    }

    public boolean pratico() {
        return !gruppo.isEmpty();
    }

    /** Una lettura kun da mostrare: た.べる -> た(べる). */
    public static String kunDaVedere(String kun) {
        int p = kun.indexOf('.');
        if (p < 0) return kun;
        return kun.substring(0, p) + "(" + kun.substring(p + 1) + ")";
    }

    /** Le letture kun da mostrare, separate da " · ". */
    public String kunDaVedere() {
        StringBuilder b = new StringBuilder();
        for (String k : kun) {
            if (b.length() > 0) b.append(" · ");
            b.append(kunDaVedere(k));
        }
        return b.toString();
    }

    public String onDaVedere() {
        StringBuilder b = new StringBuilder();
        for (String o : on) {
            if (b.length() > 0) b.append(" · ");
            b.append(o);
        }
        return b.toString();
    }

    /** "ショク / た(べる)": la prima lettura on e la prima kun, quelle che servono di piu'. */
    public String letturaBreve() {
        String o = on.isEmpty() ? "" : on.get(0);
        String k = kun.isEmpty() ? "" : kunDaVedere(kun.get(0));
        if (o.isEmpty()) return k;
        if (k.isEmpty()) return o;
        return o + " / " + k;
    }
}
