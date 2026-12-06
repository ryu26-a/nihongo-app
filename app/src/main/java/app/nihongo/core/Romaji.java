package app.nihongo.core;

import java.util.HashMap;
import java.util.Map;

/**
 * Da kana a romaji (Hepburn semplice), per chi sta ancora imparando a leggere i kana:
 * エキ -> eki, きゃく -> kyaku, がっこう -> gakkou, ラーメン -> raamen.
 * Il punto delle letture kun (た.べる) si toglie; il resto (lettere, segni) passa com'e'.
 */
public final class Romaji {
    private Romaji() {}

    private static final Map<String, String> T = new HashMap<String, String>();

    private static void put(String kana, String r) {
        T.put(kana, r);
    }

    static {
        String[][] base = {
            {"あ", "a"}, {"い", "i"}, {"う", "u"}, {"え", "e"}, {"お", "o"},
            {"か", "ka"}, {"き", "ki"}, {"く", "ku"}, {"け", "ke"}, {"こ", "ko"},
            {"が", "ga"}, {"ぎ", "gi"}, {"ぐ", "gu"}, {"げ", "ge"}, {"ご", "go"},
            {"さ", "sa"}, {"し", "shi"}, {"す", "su"}, {"せ", "se"}, {"そ", "so"},
            {"ざ", "za"}, {"じ", "ji"}, {"ず", "zu"}, {"ぜ", "ze"}, {"ぞ", "zo"},
            {"た", "ta"}, {"ち", "chi"}, {"つ", "tsu"}, {"て", "te"}, {"と", "to"},
            {"だ", "da"}, {"ぢ", "ji"}, {"づ", "zu"}, {"で", "de"}, {"ど", "do"},
            {"な", "na"}, {"に", "ni"}, {"ぬ", "nu"}, {"ね", "ne"}, {"の", "no"},
            {"は", "ha"}, {"ひ", "hi"}, {"ふ", "fu"}, {"へ", "he"}, {"ほ", "ho"},
            {"ば", "ba"}, {"び", "bi"}, {"ぶ", "bu"}, {"べ", "be"}, {"ぼ", "bo"},
            {"ぱ", "pa"}, {"ぴ", "pi"}, {"ぷ", "pu"}, {"ぺ", "pe"}, {"ぽ", "po"},
            {"ま", "ma"}, {"み", "mi"}, {"む", "mu"}, {"め", "me"}, {"も", "mo"},
            {"や", "ya"}, {"ゆ", "yu"}, {"よ", "yo"},
            {"ら", "ra"}, {"り", "ri"}, {"る", "ru"}, {"れ", "re"}, {"ろ", "ro"},
            {"わ", "wa"}, {"ゐ", "i"}, {"ゑ", "e"}, {"を", "o"}, {"ん", "n"}, {"ゔ", "vu"},
            {"ぁ", "a"}, {"ぃ", "i"}, {"ぅ", "u"}, {"ぇ", "e"}, {"ぉ", "o"},
            {"ゃ", "ya"}, {"ゅ", "yu"}, {"ょ", "yo"}, {"ゎ", "wa"},
        };
        for (String[] b : base) put(b[0], b[1]);
        String[][] yoon = {
            {"き", "ky"}, {"ぎ", "gy"}, {"し", "sh"}, {"じ", "j"}, {"ち", "ch"}, {"ぢ", "j"},
            {"に", "ny"}, {"ひ", "hy"}, {"び", "by"}, {"ぴ", "py"}, {"み", "my"}, {"り", "ry"},
        };
        String[][] piccole = {{"ゃ", "a"}, {"ゅ", "u"}, {"ょ", "o"}};
        for (String[] y : yoon) for (String[] p : piccole) put(y[0] + p[0], y[1] + p[1]);
        // suoni stranieri in katakana (scritti qui in hiragana: si converte prima)
        String[][] stranieri = {
            {"ふぁ", "fa"}, {"ふぃ", "fi"}, {"ふぇ", "fe"}, {"ふぉ", "fo"},
            {"てぃ", "ti"}, {"でぃ", "di"}, {"とぅ", "tu"}, {"どぅ", "du"},
            {"うぃ", "wi"}, {"うぇ", "we"}, {"うぉ", "wo"},
            {"しぇ", "she"}, {"じぇ", "je"}, {"ちぇ", "che"},
            {"ゔぁ", "va"}, {"ゔぃ", "vi"}, {"ゔぇ", "ve"}, {"ゔぉ", "vo"},
        };
        for (String[] s : stranieri) put(s[0], s[1]);
    }

    public static String daKana(String testo) {
        if (testo == null || testo.isEmpty()) return "";
        String s = JapaneseText.toHiragana(testo.replace(".", ""));
        StringBuilder out = new StringBuilder();
        boolean raddoppia = false;
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == 'っ') {
                raddoppia = true;
                i++;
                continue;
            }
            if (c == 'ー') {
                char v = ultimaVocale(out);
                if (v != 0) out.append(v);
                i++;
                continue;
            }
            String r = null;
            int len = 1;
            if (i + 1 < s.length()) {
                r = T.get(s.substring(i, i + 2));
                if (r != null) len = 2;
            }
            if (r == null) r = T.get(s.substring(i, i + 1));
            if (r == null) {
                raddoppia = false;
                out.append(c);
                i++;
                continue;
            }
            if (raddoppia) {
                out.append(r.startsWith("ch") ? 't' : r.charAt(0));
                raddoppia = false;
            }
            out.append(r);
            i += len;
        }
        return out.toString();
    }

    private static char ultimaVocale(StringBuilder b) {
        for (int i = b.length() - 1; i >= 0; i--) {
            char c = b.charAt(i);
            if ("aeiou".indexOf(c) >= 0) return c;
            if (Character.isLetter(c)) return 0;
        }
        return 0;
    }
}
