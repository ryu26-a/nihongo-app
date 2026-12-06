package app.nihongo.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Quante volte compare ogni kanji nei sottotitoli giapponesi degli episodi caricati,
 * con una battuta d'esempio per ciascuno (per "Visto nei tuoi episodi" e per le schede preparate da Claude).
 */
public final class KanjiCount {
    public static final class Esempio {
        public final String episodio;
        public final long inizio;
        public final String testo;

        public Esempio(String episodio, long inizio, String testo) {
            this.episodio = episodio;
            this.inizio = inizio;
            this.testo = testo;
        }
    }

    private final Map<Character, int[]> conti = new HashMap<Character, int[]>();
    private final Map<Character, Esempio> esempi = new HashMap<Character, Esempio>();

    public void aggiungi(String episodio, List<Cue> battute) {
        for (Cue c : battute) {
            String t = c.text.replace('\n', ' ').trim();
            Set<Character> qui = new HashSet<Character>();
            for (int i = 0; i < t.length(); i++) {
                char ch = t.charAt(i);
                if (!vero(ch)) continue;
                int[] n = conti.get(ch);
                if (n == null) conti.put(ch, n = new int[1]);
                n[0]++;
                if (qui.add(ch)) {
                    Esempio e = esempi.get(ch);
                    if (e == null || meglio(t, e.testo)) esempi.put(ch, new Esempio(episodio, c.start, t));
                }
            }
        }
    }

    public int conta(String kanji) {
        if (kanji == null || kanji.length() != 1) return 0;
        int[] n = conti.get(kanji.charAt(0));
        return n == null ? 0 : n[0];
    }

    public Esempio esempio(String kanji) {
        if (kanji == null || kanji.length() != 1) return null;
        return esempi.get(kanji.charAt(0));
    }

    public int diversi() {
        return conti.size();
    }

    /** I piu' frequenti, esclusi quelli indicati (es. i pratici). A parita', l'ordine del codice. */
    public List<String> piuFrequenti(int n, Collection<String> esclusi) {
        List<Character> ks = new ArrayList<Character>(conti.keySet());
        Collections.sort(ks, new Comparator<Character>() {
            public int compare(Character a, Character b) {
                int c = Integer.compare(conti.get(b)[0], conti.get(a)[0]);
                return c != 0 ? c : Character.compare(a, b);
            }
        });
        List<String> out = new ArrayList<String>();
        for (Character k : ks) {
            String s = String.valueOf(k);
            if (esclusi != null && esclusi.contains(s)) continue;
            out.add(s);
            if (out.size() >= n) break;
        }
        return out;
    }

    /** Kanji veri: niente 々 (ripetizione) ne' ヶ/ヵ. */
    static boolean vero(char ch) {
        return JapaneseText.isKanji(ch) && ch != '々' && ch != 'ヶ' && ch != 'ヵ';
    }

    /** Battuta d'esempio migliore: corta ma non cortissima (da 5 caratteri in su vince la piu' corta). */
    static boolean meglio(String nuovo, String vecchio) {
        int a = nuovo.length();
        int b = vecchio.length();
        if (a >= 5 && b >= 5) return a < b;
        if (a >= 5) return true;
        if (b >= 5) return false;
        return a > b;
    }
}
