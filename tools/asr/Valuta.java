import app.nihongo.core.Cue;
import app.nihongo.core.SottotitoliAudio;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Confronta la trascrizione con la verita' nota dell'audio di prova: errori sui caratteri (CER), tempi
 * delle battute, battute perse e battute inventate. Le battute passano dallo stesso SottotitoliAudio
 * dell'app. Uso: java -cp build/coretest:build/asr-java Valuta verita.tsv risultato.tsv [nome]
 * (con verita.tsv "-" stampa solo le battute: per l'audio vero senza trascrizione nota).
 */
public class Valuta {
    public static void main(String[] args) throws Exception {
        String nome = args.length > 2 ? args[2] : args[1];
        List<SottotitoliAudio.Segmento> segs = new ArrayList<SottotitoliAudio.Segmento>();
        List<SottotitoliAudio.Voce> voci = new ArrayList<SottotitoliAudio.Voce>();
        String misure = "";
        for (String r : Files.readAllLines(new File(args[1]).toPath(), StandardCharsets.UTF_8)) {
            if (r.startsWith("#")) misure = r.substring(1).trim();
            String[] c = r.split("\t", -1);
            if (c[0].equals("S") && c.length >= 5) {
                segs.add(new SottotitoliAudio.Segmento(Long.parseLong(c[1]), Long.parseLong(c[2]), Float.parseFloat(c[3]), c[4]));
            } else if (c[0].equals("V") && c.length >= 3) {
                voci.add(new SottotitoliAudio.Voce(Long.parseLong(c[1]), Long.parseLong(c[2])));
            }
        }
        List<Cue> cues = SottotitoliAudio.costruisci(segs, voci, 0);
        System.out.println("=== " + nome + " ===");
        System.out.println("misure: " + misure);
        if (args[0].equals("-")) {
            for (Cue c : cues) System.out.println(ms(c.start) + " → " + ms(c.end) + "  " + c.text);
            return;
        }
        List<Cue> ver = new ArrayList<Cue>();
        for (String r : Files.readAllLines(new File(args[0]).toPath(), StandardCharsets.UTF_8)) {
            String[] c = r.split("\t", -1);
            if (c.length >= 3) ver.add(new Cue(Long.parseLong(c[0]), Long.parseLong(c[1]), c[2]));
        }

        StringBuilder rif = new StringBuilder(), ipo = new StringBuilder(), ipoGrezza = new StringBuilder();
        for (Cue c : ver) rif.append(c.text);
        for (Cue c : cues) ipo.append(c.text);
        for (SottotitoliAudio.Segmento s : segs) ipoGrezza.append(s.testo);
        double cer = cer(norma(rif.toString()), norma(ipo.toString()));
        double cerGrezzo = cer(norma(rif.toString()), norma(ipoGrezza.toString()));

        int coperte = 0;
        List<Long> dInizio = new ArrayList<Long>(), dFine = new ArrayList<Long>();
        StringBuilder righe = new StringBuilder();
        for (Cue v : ver) {
            Cue migliore = null;
            long best = 0;
            StringBuilder testi = new StringBuilder();
            for (Cue c : cues) {
                long o = Math.min(c.end, v.end) - Math.max(c.start, v.start);
                if (o > 0) testi.append(testi.length() > 0 ? " | " : "").append(c.text);
                if (o > best) {
                    best = o;
                    migliore = c;
                }
            }
            if (migliore != null && best >= (v.end - v.start) / 2) coperte++;
            if (migliore != null) {
                dInizio.add(migliore.start - v.start);
                dFine.add(migliore.end - v.end);
            }
            righe.append(String.format("  %s  %s%n             %s%n", ms(v.start), v.text, testi.length() > 0 ? testi : "(niente)"));
        }
        int inventate = 0;
        StringBuilder extra = new StringBuilder();
        for (Cue c : cues) {
            boolean tocca = false;
            for (Cue v : ver) if (Math.min(c.end, v.end) - Math.max(c.start, v.start) > 0) tocca = true;
            if (!tocca) {
                inventate++;
                extra.append("  in piu': ").append(ms(c.start)).append("  ").append(c.text).append('\n');
            }
        }
        System.out.printf("CER %.1f%% (grezzo %.1f%%) · battute vere coperte %d/%d · battute in piu' %d · battute fatte %d%n",
            100 * cer, 100 * cerGrezzo, coperte, ver.size(), inventate, cues.size());
        System.out.printf("inizio: scarto medio %+d ms (assoluto %d) · fine: medio %+d ms (assoluto %d)%n",
            media(dInizio, false), media(dInizio, true), media(dFine, false), media(dFine, true));
        System.out.print(righe);
        System.out.print(extra);
    }

    static String ms(long t) {
        return String.format("%02d:%02d.%01d", t / 60000, (t / 1000) % 60, (t % 1000) / 100);
    }

    static long media(List<Long> v, boolean assoluto) {
        if (v.isEmpty()) return 0;
        long s = 0;
        for (long x : v) s += assoluto ? Math.abs(x) : x;
        return s / v.size();
    }

    /** Solo lettere e cifre, numeri in kanji scritti in cifre: "十五分" e "15分" contano uguali. */
    static String norma(String s) {
        String t = SottotitoliAudio.soloLettere(s);
        StringBuilder b = new StringBuilder();
        int i = 0;
        while (i < t.length()) {
            int j = i;
            while (j < t.length() && "〇零一二三四五六七八九十百千万".indexOf(t.charAt(j)) >= 0) j++;
            if (j > i) {
                b.append(kanjiNumero(t.substring(i, j)));
                i = j;
            } else {
                b.append(t.charAt(i++));
            }
        }
        return b.toString();
    }

    static long kanjiNumero(String s) {
        long totale = 0, sezione = 0;
        int cifra = -1;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int d = "〇一二三四五六七八九".indexOf(c);
            if (c == '零') d = 0;
            if (d >= 0) {
                cifra = d;
            } else if (c == '十' || c == '百' || c == '千') {
                int u = c == '十' ? 10 : c == '百' ? 100 : 1000;
                sezione += (cifra < 0 ? 1 : cifra) * u;
                cifra = -1;
            } else if (c == '万') {
                sezione += Math.max(cifra, 0);
                totale += (sezione == 0 ? 1 : sezione) * 10000L;
                sezione = 0;
                cifra = -1;
            }
        }
        return totale + sezione + Math.max(cifra, 0);
    }

    static double cer(String r, String h) {
        int n = r.length(), m = h.length();
        if (n == 0) return m == 0 ? 0 : 1;
        int[] prev = new int[m + 1], cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            for (int j = 1; j <= m; j++) {
                int c = r.charAt(i - 1) == h.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + c);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return (double) prev[m] / n;
    }
}
