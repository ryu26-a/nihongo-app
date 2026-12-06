package app.nihongo.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Piccoli attrezzi per il testo giapponese: riconoscere kana e kanji, furigana allineati. */
public final class JapaneseText {
    private JapaneseText() {}

    public static boolean isHiragana(char c) {
        return c >= 'ぁ' && c <= 'ゟ';
    }

    public static boolean isKatakana(char c) {
        return (c >= '゠' && c <= 'ヿ') || (c >= 'ㇰ' && c <= 'ㇿ') || (c >= 'ｦ' && c <= 'ﾝ');
    }

    public static boolean isKana(char c) {
        return isHiragana(c) || isKatakana(c);
    }

    /** Kanji, piu' 々 (ripetizione) e ヶ/ヵ quando stanno dentro una parola (一ヶ月). */
    public static boolean isKanji(char c) {
        return (c >= '一' && c <= '鿿') || (c >= '㐀' && c <= '䶿')
            || (c >= '豈' && c <= '﫿') || c == '々' || c == 'ヶ' || c == 'ヵ';
    }

    public static boolean hasKanji(String s) {
        for (int i = 0; i < s.length(); i++) if (isKanji(s.charAt(i))) return true;
        return false;
    }

    public static boolean hasKana(String s) {
        for (int i = 0; i < s.length(); i++) if (isKana(s.charAt(i))) return true;
        return false;
    }

    /** Ha caratteri giapponesi (kana o kanji)? */
    public static boolean hasJapanese(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (isKana(c) || isKanji(c)) return true;
        }
        return false;
    }

    /** Quota delle battute che contengono kana: e' il modo piu' sicuro per riconoscere una traccia giapponese. */
    public static double kanaRatio(List<Cue> cues) {
        if (cues == null || cues.isEmpty()) return 0;
        int n = 0, k = 0;
        for (Cue c : cues) {
            n++;
            if (hasKana(c.text)) k++;
            if (n >= 400) break;
        }
        return n == 0 ? 0 : (double) k / n;
    }

    public static String toHiragana(String s) {
        if (s == null) return null;
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'ァ' && c <= 'ヶ') b.append((char) (c - 0x60));
            else b.append(c);
        }
        return b.toString();
    }

    /**
     * Divide una parola in pezzi {testo, lettura}: la lettura (in hiragana) va solo sopra i kanji.
     * Esempio: 食べ物 + タベモノ -> [食|た] [べ|null] [物|もの]. Se l'allineamento non riesce,
     * la lettura va sopra la parola intera. Senza kanji o senza lettura: un solo pezzo senza furigana.
     */
    public static List<String[]> furigana(String surface, String reading) {
        List<String[]> out = new ArrayList<String[]>();
        if (surface == null || surface.isEmpty()) return out;
        String r = reading == null ? "" : toHiragana(reading.trim());
        if (!hasKanji(surface) || r.isEmpty() || r.equals("*")) {
            out.add(new String[] {surface, null});
            return out;
        }
        // Spezza la parola in tratti di kanji e tratti di kana
        List<String> parts = new ArrayList<String>();
        List<Boolean> kanji = new ArrayList<Boolean>();
        int i = 0;
        while (i < surface.length()) {
            boolean k = isKanji(surface.charAt(i));
            int j = i + 1;
            while (j < surface.length() && isKanji(surface.charAt(j)) == k) j++;
            parts.add(surface.substring(i, j));
            kanji.add(k);
            i = j;
        }
        StringBuilder re = new StringBuilder("^");
        for (int p = 0; p < parts.size(); p++) {
            if (kanji.get(p)) re.append("(.+?)");
            else re.append(Pattern.quote(toHiragana(parts.get(p))));
        }
        re.append("$");
        Matcher m = Pattern.compile(re.toString()).matcher(r);
        if (!m.matches()) {
            out.add(new String[] {surface, r});
            return out;
        }
        int g = 1;
        for (int p = 0; p < parts.size(); p++) {
            if (kanji.get(p)) out.add(new String[] {parts.get(p), m.group(g++)});
            else out.add(new String[] {parts.get(p), null});
        }
        return out;
    }
}
