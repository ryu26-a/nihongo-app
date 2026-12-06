package app.nihongo.core;

import java.util.List;
import java.util.Locale;

/**
 * Sceglie, fra le tracce di sottotitoli di un file, quella giapponese e quella da usare come traduzione.
 * Il contenuto conta piu' delle etichette: molti file hanno lingue sbagliate o mancanti.
 */
public final class SubtitlePick {
    private SubtitlePick() {}

    /** Una traccia candidata: etichette e battute gia' lette. */
    public static final class Candidate {
        public final String language;
        public final String name;
        public final List<Cue> cues;

        public Candidate(String language, String name, List<Cue> cues) {
            this.language = language == null ? "" : language.toLowerCase(Locale.ROOT);
            this.name = name == null ? "" : name.toLowerCase(Locale.ROOT);
            this.cues = cues;
        }
    }

    public static boolean labelledJapanese(String lang, String name) {
        String l = lang == null ? "" : lang.toLowerCase(Locale.ROOT);
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return l.equals("jpn") || l.equals("ja") || l.startsWith("ja-") || l.equals("jp")
            || n.contains("japanese") || n.contains("日本語") || n.contains("jpn") || n.contains("giappon");
    }

    static int translationRank(Candidate c) {
        String l = c.language, n = c.name;
        if (l.equals("ita") || l.equals("it") || l.startsWith("it-") || n.contains("ital")) return 2;
        if (l.equals("eng") || l.equals("en") || l.startsWith("en-") || n.contains("engl")) return 1;
        return 0;
    }

    /**
     * Indice della traccia giapponese, oppure -1. Serve che almeno il 30% delle battute contenga kana;
     * a parita', vince chi ha l'etichetta giusta e piu' battute (le tracce "solo cartelli" ne hanno poche).
     */
    public static int pickJapanese(List<Candidate> list) {
        int best = -1;
        double bestScore = 0;
        for (int i = 0; i < list.size(); i++) {
            Candidate c = list.get(i);
            if (c.cues == null || c.cues.isEmpty()) continue;
            double ratio = JapaneseText.kanaRatio(c.cues);
            if (ratio < 0.3) continue;
            double score = ratio * 2 + (labelledJapanese(c.language, c.name) ? 1 : 0)
                + Math.min(1.0, c.cues.size() / 200.0) - (c.name.contains("sign") || c.name.contains("forced") ? 1.5 : 0);
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }

    /** Indice della traccia di traduzione (italiano, poi inglese, poi qualunque non giapponese), oppure -1. */
    public static int pickTranslation(List<Candidate> list, int japanese) {
        int best = -1;
        double bestScore = 0;
        for (int i = 0; i < list.size(); i++) {
            if (i == japanese) continue;
            Candidate c = list.get(i);
            if (c.cues == null || c.cues.size() < 10) continue;
            if (JapaneseText.kanaRatio(c.cues) > 0.1) continue;
            double score = translationRank(c) * 10 + Math.min(1.0, c.cues.size() / 200.0)
                - (c.name.contains("sign") || c.name.contains("forced") ? 5 : 0);
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }

    /** Per una battuta giapponese, la traduzione che si sovrappone di piu' nel tempo (o null). */
    public static String translationFor(Cue jp, List<Cue> tr) {
        if (tr == null || tr.isEmpty()) return null;
        int lo = 0, hi = tr.size();
        while (lo < hi) { // prima battuta che finisce dopo l'inizio di quella giapponese
            int mid = (lo + hi) >>> 1;
            if (tr.get(mid).end <= jp.start) lo = mid + 1;
            else hi = mid;
        }
        if (lo >= tr.size()) return null;
        int start = lo;
        StringBuilder sb = new StringBuilder();
        long need = Math.max(1, (jp.end - jp.start) / 4);
        for (int i = start; i < tr.size(); i++) {
            Cue t = tr.get(i);
            if (t.start >= jp.end) break;
            long overlap = Math.min(t.end, jp.end) - Math.max(t.start, jp.start);
            long tlen = Math.max(1, t.end - t.start);
            if (overlap >= need || overlap >= tlen / 2) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(t.text.replace('\n', ' '));
            }
        }
        return sb.length() == 0 ? null : sb.toString();
    }
}
