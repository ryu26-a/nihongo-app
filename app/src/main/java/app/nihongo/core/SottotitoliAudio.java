package app.nihongo.core;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Dai pezzi di testo del modello di trascrizione ai sottotitoli dell'episodio: testo ripulito, frasi
 * "inventate" tolte (le classiche di Whisper sul silenzio), ripetizioni a raffica ridotte, tempi agganciati
 * al parlato vero (quello che sente il VAD), battute troppo lunghe spezzate, niente sovrapposizioni.
 */
public final class SottotitoliAudio {
    private SottotitoliAudio() {}

    /** Un pezzo trascritto, con i tempi in millisecondi e la probabilita' media dei suoi token. */
    public static final class Segmento {
        public final long t0, t1;
        public final float p;
        public final String testo;

        public Segmento(long t0, long t1, float p, String testo) {
            this.t0 = t0;
            this.t1 = t1;
            this.p = p;
            this.testo = testo == null ? "" : testo;
        }
    }

    /** Un tratto in cui il VAD sente parlare. */
    public static final class Voce {
        public final long t0, t1;

        public Voce(long t0, long t1) {
            this.t0 = t0;
            this.t1 = t1;
        }
    }

    /** Quello che restituisce il trascrittore nativo (o il banco di prova), letto dalle sue righe di testo. */
    public static final class Risultato {
        public final List<Segmento> segmenti = new ArrayList<Segmento>();
        public final List<Voce> voci = new ArrayList<Voce>();
        /** La riga "#" con le misure (durata, tempi, passate), per i registri. */
        public String misure = "";
    }

    /** Legge le righe "S", "V" e "#" scritte da asr_core.cpp (in_tsv). Le righe rovinate si saltano. */
    public static Risultato leggi(String tsv) {
        Risultato r = new Risultato();
        if (tsv == null) return r;
        for (String riga : tsv.split("\n")) {
            if (riga.startsWith("#")) {
                r.misure = riga.substring(1).trim();
                continue;
            }
            String[] c = riga.split("\t", -1);
            try {
                if (c[0].equals("S") && c.length >= 5) {
                    r.segmenti.add(new Segmento(Long.parseLong(c[1]), Long.parseLong(c[2]), Float.parseFloat(c[3]), c[4]));
                } else if (c[0].equals("V") && c.length >= 3) {
                    r.voci.add(new Voce(Long.parseLong(c[1]), Long.parseLong(c[2])));
                }
            } catch (NumberFormatException e) {
                // riga rovinata: si salta
            }
        }
        return r;
    }

    /** Oltre questi caratteri (o millisecondi) una battuta si spezza alle pause della frase. */
    static final int MAX_CARATTERI = 38;
    static final long MAX_DURATA = 7000;
    static final long ANTICIPO = 120;   // la battuta compare un attimo prima della voce
    static final long CODA = 300;       // e resta un attimo dopo

    /** Frasi che Whisper scrive sul silenzio o sulla musica (imparate dai sottotitoli di YouTube). */
    private static final String[] INVENTATE = {
        "ご視聴ありがとうございました", "ご視聴ありがとうございます", "最後までご視聴いただきありがとうございました",
        "チャンネル登録よろしくお願いします", "チャンネル登録お願いします", "チャンネル登録よろしくお願いいたします",
        "高評価よろしくお願いします", "おやすみなさいませご視聴ありがとうございました",
    };

    /**
     * Costruisce le battute. [spostamentoMs] si aggiunge a tutti i tempi (per i pezzi d'episodio trascritti
     * uno alla volta). Le battute escono in ordine e senza sovrapporsi.
     */
    public static List<Cue> costruisci(List<Segmento> segmenti, List<Voce> voci, long spostamentoMs) {
        List<Segmento> segs = new ArrayList<Segmento>();
        for (Segmento s : segmenti) {
            String t = senzaRipetizioni(pulisci(s.testo));
            if (t.isEmpty() || inventata(t)) continue;
            long a = Math.min(s.t0, s.t1), b = Math.max(s.t0, s.t1);
            segs.add(new Segmento(a, b, s.p, t));
        }
        Collections.sort(segs, new Comparator<Segmento>() {
            public int compare(Segmento x, Segmento y) {
                return x.t0 < y.t0 ? -1 : x.t0 > y.t0 ? 1 : 0;
            }
        });
        List<Voce> vs = new ArrayList<Voce>(voci);
        Collections.sort(vs, new Comparator<Voce>() {
            public int compare(Voce x, Voce y) {
                return x.t0 < y.t0 ? -1 : x.t0 > y.t0 ? 1 : 0;
            }
        });

        // Ogni tratto di parlato va al pezzo di testo che lo copre di piu'.
        List<List<Voce>> assegnate = new ArrayList<List<Voce>>();
        for (int i = 0; i < segs.size(); i++) assegnate.add(new ArrayList<Voce>());
        for (Voce v : vs) {
            int migliore = -1;
            long sovrapp = 0;
            for (int i = 0; i < segs.size(); i++) {
                Segmento s = segs.get(i);
                if (s.t0 > v.t1) break;
                long o = Math.min(s.t1, v.t1) - Math.max(s.t0, v.t0);
                if (o > sovrapp) {
                    sovrapp = o;
                    migliore = i;
                }
            }
            if (migliore >= 0) assegnate.get(migliore).add(v);
        }

        List<Cue> grezze = new ArrayList<Cue>();
        for (int i = 0; i < segs.size(); i++) {
            Segmento s = segs.get(i);
            List<Voce> mie = assegnate.get(i);
            if (mie.isEmpty() && !vs.isEmpty() && !tocca(s, vs)) continue;  // testo dove non parla nessuno: inventato
            long a = s.t0, b = s.t1;
            if (!mie.isEmpty()) {
                a = mie.get(0).t0;
                b = mie.get(mie.size() - 1).t1;
            }
            spezza(s.testo, a, b, mie, grezze);
        }
        return rifinisci(grezze, spostamentoMs);
    }

    /**
     * Le stesse battute (testo e tempi), nello stesso ordine? Rigenerando i sottotitoli, la traduzione fatta da Claude
     * sulle battute di prima vale ancora solo se sono rimaste identiche.
     */
    public static boolean stesse(List<Cue> a, List<Cue> b) {
        if (a == null || b == null || a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            Cue x = a.get(i);
            Cue y = b.get(i);
            if (x.start != y.start || x.end != y.end || !x.text.equals(y.text)) return false;
        }
        return true;
    }

    /**
     * Le battute dei pezzi d'episodio trascritti uno alla volta, in fila: in ordine e senza che una battuta
     * alla fine di un pezzo copra la prima del pezzo dopo.
     */
    public static List<Cue> unisciPezzi(List<List<Cue>> pezzi) {
        List<Cue> tutte = new ArrayList<Cue>();
        for (List<Cue> p : pezzi) tutte.addAll(p);
        Collections.sort(tutte);
        List<Cue> out = new ArrayList<Cue>();
        for (int i = 0; i < tutte.size(); i++) {
            Cue c = tutte.get(i);
            if (i + 1 < tutte.size()) {
                long dopo = tutte.get(i + 1).start;
                if (c.end > dopo - 40) c = c.withEnd(Math.max(Math.min(c.end, c.start + 300), dopo - 40));
            }
            out.add(c);
        }
        return out;
    }

    /** Il pezzo tocca almeno un po' di parlato? */
    private static boolean tocca(Segmento s, List<Voce> vs) {
        for (Voce v : vs) if (Math.min(s.t1, v.t1) > Math.max(s.t0, v.t0)) return true;
        return false;
    }

    /** Spezza una battuta lunga alle pause della frase; i tempi seguono il parlato (se il VAD l'ha sentito). */
    static void spezza(String testo, long a, long b, List<Voce> voci, List<Cue> out) {
        // Un gruppo con piu' tratti di parlato: le pause del parlato e la punteggiatura del testo dicono dove
        // finisce una battuta e comincia l'altra.
        List<int[]> tagli = allinea(testo, voci);
        if (!tagli.isEmpty()) {
            int da = 0, primaVoce = 0;
            for (int k = 0; k <= tagli.size(); k++) {
                int fineTesto = k < tagli.size() ? tagli.get(k)[0] : testo.length();
                int ultimaVoce = k < tagli.size() ? tagli.get(k)[1] : voci.size() - 1;
                String parte = testo.substring(da, fineTesto).trim();
                List<Voce> sue = voci.subList(primaVoce, ultimaVoce + 1);
                if (!parte.isEmpty()) spezzaLunga(parte, sue.get(0).t0, sue.get(sue.size() - 1).t1, sue, out);
                da = fineTesto;
                primaVoce = ultimaVoce + 1;
            }
            return;
        }
        spezzaLunga(testo, a, b, voci, out);
    }

    private static final String FORTI = "。！？!?…♪";
    private static final String DEBOLI = "、,";
    private static final String CHIUSURE = "」』）)】";
    /** Una virgola diventa un taglio solo se tutte e due le parti hanno almeno tanti caratteri... */
    private static final int MIN_DEBOLE = 5;
    /** ...e solo se la pausa e' lunga: dopo una virgola chi parla di solito riprende subito (stessa battuta). */
    private static final long PAUSA_DEBOLE = 500;

    /**
     * Quanto "dura" un carattere detto ad alta voce, piu' o meno: un kanji vale quasi due kana, una cifra si legge
     * lunga (七時 e 7時 durano uguale), la punteggiatura non si sente. Serve a stimare in che punto del testo cade
     * una pausa del parlato.
     */
    static double pesoParlato(char c) {
        if (JapaneseText.isKanji(c)) return 1.8;
        if (JapaneseText.isKana(c)) return c == 'ー' ? 0.6 : (c == 'ゃ' || c == 'ゅ' || c == 'ょ' || c == 'ャ' || c == 'ュ' || c == 'ョ') ? 0.3 : 1.0;
        if (Character.isDigit(c)) return 2.0;
        if (Character.isLetter(c)) return 0.7;
        return 0.0;
    }

    /**
     * Dove tagliare il testo di un gruppo perche' ogni pezzo stia sul suo tratto di parlato: per ogni pausa fra
     * due tratti si stima, a proporzione della durata, in che punto del testo dovrebbe cadere, e si sceglie la
     * punteggiatura piu' vicina (meglio una fine di frase che una virgola). Se non ce n'e' abbastanza vicina,
     * in quella pausa non si taglia. Restituisce coppie {posizione nel testo, indice della pausa}.
     */
    static List<int[]> allinea(String testo, List<Voce> voci) {
        List<int[]> out = new ArrayList<int[]>();
        int n = testo.length(), k = voci.size();
        if (k < 2 || n < 2) return out;
        // peso parlato cumulato fino a ogni posizione del testo
        double[] cum = new double[n + 1];
        for (int i = 0; i < n; i++) cum[i + 1] = cum[i] + pesoParlato(testo.charAt(i));
        double totPeso = cum[n];
        if (totPeso <= 0) return out;
        List<Integer> pos = new ArrayList<Integer>();
        List<Boolean> forte = new ArrayList<Boolean>();
        for (int i = 0; i < n; i++) {
            char c = testo.charAt(i);
            boolean f = FORTI.indexOf(c) >= 0;
            if (!f && DEBOLI.indexOf(c) < 0) continue;
            int j = i + 1;
            while (j < n) {
                char d = testo.charAt(j);
                if (FORTI.indexOf(d) >= 0) f = true;
                else if (DEBOLI.indexOf(d) < 0 && CHIUSURE.indexOf(d) < 0 && !Character.isWhitespace(d)) break;
                j++;
            }
            if (j < n) {
                pos.add(j);
                forte.add(f);
            }
            i = j - 1;
        }
        if (pos.isEmpty()) return out;
        long[] dur = new long[k];
        long tot = 0;
        for (int i = 0; i < k; i++) {
            dur[i] = Math.max(1, voci.get(i).t1 - voci.get(i).t0);
            tot += dur[i];
        }
        long prima = 0;
        int ultimo = 0, libero = 0;
        for (int g = 0; g + 1 < k; g++) {
            prima += dur[g];
            long pausa = voci.get(g + 1).t0 - voci.get(g).t1;
            double atteso = totPeso * prima / tot;                       // in peso parlato
            double raggio = Math.max(2.0, 0.5 * totPeso * Math.min(dur[g], dur[g + 1]) / tot);
            int scelto = -1;
            double costo = Double.MAX_VALUE;
            for (int c = libero; c < pos.size(); c++) {
                int p = pos.get(c);
                if (p <= ultimo) continue;
                double d = Math.abs(cum[p] - atteso);
                if (d > raggio) {
                    if (cum[p] > atteso) break;
                    continue;
                }
                boolean f = forte.get(c);
                if (!f && (pausa < PAUSA_DEBOLE || p - ultimo < MIN_DEBOLE || n - p < MIN_DEBOLE)) continue;
                double cc = d * (f ? 1.0 : 2.0);
                if (cc < costo) {
                    costo = cc;
                    scelto = c;
                }
            }
            if (scelto >= 0) {
                out.add(new int[]{pos.get(scelto), g});
                ultimo = pos.get(scelto);
                libero = scelto + 1;
            }
        }
        return out;
    }

    /** Una battuta troppo lunga (caratteri o durata) si spezza alle fini di frase, con i tempi dentro il parlato. */
    static void spezzaLunga(String testo, long a, long b, List<Voce> voci, List<Cue> out) {
        if (testo.length() <= MAX_CARATTERI && b - a <= MAX_DURATA) {
            out.add(new Cue(a, b, testo));
            return;
        }
        List<String> parti = parti(testo);
        if (parti.size() < 2) {
            out.add(new Cue(a, b, testo));
            return;
        }
        int totale = 0;
        for (String p : parti) totale += peso(p);
        // linea del tempo del solo parlato (senza i silenzi in mezzo), oppure tutto l'intervallo
        List<Voce> tratti = voci.isEmpty() ? Collections.singletonList(new Voce(a, b)) : voci;
        long parlato = 0;
        for (Voce v : tratti) parlato += Math.max(1, v.t1 - v.t0);
        long inizio = a;
        int fatto = 0;
        for (int k = 0; k < parti.size(); k++) {
            fatto += peso(parti.get(k));
            long fine = k == parti.size() - 1 ? b
                : agganciaAllaPausa(tempoNelParlato(tratti, parlato * fatto / totale), tratti, inizio, b);
            if (fine <= inizio) fine = inizio + 1;
            out.add(new Cue(inizio, Math.min(fine, b), parti.get(k)));
            inizio = Math.min(fine, b);
            // la battuta dopo comincia quando riprende la voce, non nel silenzio
            for (Voce v : tratti) {
                if (v.t0 >= inizio) {
                    if (v.t0 - inizio < 1500) inizio = v.t0;
                    break;
                }
                if (v.t1 > inizio) break;
            }
        }
    }

    private static int peso(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (!Character.isWhitespace(s.charAt(i))) n++;
        return Math.max(1, n);
    }

    /** Il momento in cui e' passato [dentro] ms di solo parlato. */
    private static long tempoNelParlato(List<Voce> tratti, long dentro) {
        long resto = dentro;
        for (Voce v : tratti) {
            long d = Math.max(1, v.t1 - v.t0);
            if (resto <= d) return v.t0 + resto;
            resto -= d;
        }
        return tratti.get(tratti.size() - 1).t1;
    }

    /**
     * Se fra [da] e [a] c'e' una pausa del parlato abbastanza vicina alla stima (entro 1,5 s, o un quarto
     * della battuta se e' lunga), il taglio va li': la stima a proporzione dei caratteri e' solo indicativa.
     */
    private static long agganciaAllaPausa(long t, List<Voce> tratti, long da, long a) {
        long raggio = Math.max(1500, (a - da) / 4);
        long migliore = t, dist = Long.MAX_VALUE;
        for (int i = 0; i + 1 < tratti.size(); i++) {
            long fine = tratti.get(i).t1;
            if (fine <= da || fine >= a) continue;
            long d = Math.abs(fine - t);
            if (d <= raggio && d < dist) {
                dist = d;
                migliore = fine;
            }
        }
        return migliore;
    }

    /** Divide alle fini di frase (e, se serve, alle virgole) in parti di al massimo MAX_CARATTERI circa. */
    static List<String> parti(String testo) {
        List<String> frasi = taglia(testo, "。！？!?…♪");
        List<String> fini = new ArrayList<String>();
        for (String f : frasi) {
            if (f.length() > MAX_CARATTERI) fini.addAll(taglia(f, "、,"));
            else fini.add(f);
        }
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        for (String f : fini) {
            if (cur.length() > 0 && cur.length() + f.length() > MAX_CARATTERI) {
                out.add(cur.toString().trim());
                cur.setLength(0);
            }
            cur.append(f);
        }
        if (cur.toString().trim().length() > 0) out.add(cur.toString().trim());
        // una coda minuscola ("ね。") si riattacca alla parte prima
        if (out.size() >= 2 && out.get(out.size() - 1).length() <= 2) {
            String ultima = out.remove(out.size() - 1);
            out.set(out.size() - 1, out.get(out.size() - 1) + ultima);
        }
        return out;
    }

    private static List<String> taglia(String s, String segni) {
        List<String> out = new ArrayList<String>();
        int inizio = 0;
        for (int i = 0; i < s.length(); i++) {
            if (segni.indexOf(s.charAt(i)) < 0) continue;
            int j = i + 1;
            while (j < s.length() && (segni.indexOf(s.charAt(j)) >= 0 || s.charAt(j) == '」' || s.charAt(j) == '』')) j++;
            out.add(s.substring(inizio, j));
            inizio = j;
            i = j - 1;
        }
        if (inizio < s.length()) out.add(s.substring(inizio));
        return out;
    }

    /** Ordine, piccoli anticipi e code per la lettura, durata minima, nessuna sovrapposizione. */
    static List<Cue> rifinisci(List<Cue> in, long spostamento) {
        List<Cue> c = new ArrayList<Cue>(in);
        Collections.sort(c);
        List<Cue> out = new ArrayList<Cue>();
        for (int i = 0; i < c.size(); i++) {
            Cue x = c.get(i);
            long prossimo = i + 1 < c.size() ? c.get(i + 1).start : Long.MAX_VALUE;
            long precedente = out.isEmpty() ? Long.MIN_VALUE : out.get(out.size() - 1).end;
            long a = Math.max(x.start - ANTICIPO, Math.max(0, precedente));
            long minima = Math.min(4000, Math.max(800, 80L * peso(x.text)));
            long b = Math.max(x.end + CODA, a + minima);
            if (b > prossimo - 40) b = Math.max(prossimo - 40, x.end);
            if (b <= a) b = a + 300;
            if (!out.isEmpty() && out.get(out.size() - 1).text.equals(x.text) && a - precedente < 1500) {
                // lo stesso testo due volte di fila (succede al bordo delle finestre): una battuta sola
                Cue p = out.remove(out.size() - 1);
                out.add(new Cue(p.start, Math.max(p.end, b), p.text));
                continue;
            }
            out.add(new Cue(a, b, x.text));
        }
        if (spostamento != 0) {
            List<Cue> sp = new ArrayList<Cue>();
            for (Cue x : out) sp.add(new Cue(x.start + spostamento, x.end + spostamento, x.text));
            return sp;
        }
        return out;
    }

    /** Testo ripulito: niente caratteri rotti, spazi doppi, punteggiatura in testa. Vuoto se non resta niente. */
    public static String pulisci(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        boolean spazio = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '�' || (Character.isISOControl(c) && c != '\n')) continue;
            if (Character.isWhitespace(c) || c == '　') {
                spazio = b.length() > 0;
                continue;
            }
            if (spazio) b.append(' ');
            spazio = false;
            b.append(c);
        }
        String t = b.toString();
        int k = 0;
        while (k < t.length() && "、。,.・…!！?？ ".indexOf(t.charAt(k)) >= 0) k++;
        t = t.substring(k).trim();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isLetterOrDigit(c) || JapaneseText.isKana(c) || JapaneseText.isKanji(c)) return t;
        }
        return "";
    }

    /** Una delle frasi che Whisper inventa sul silenzio? */
    public static boolean inventata(String testo) {
        String n = soloLettere(testo);
        if (n.isEmpty()) return true;
        for (String f : INVENTATE) if (n.equals(f)) return true;
        return n.startsWith("字幕") && n.length() < 30;
    }

    /** Solo lettere, cifre e caratteri giapponesi (forma NFKC): per confronti che ignorano punteggiatura e spazi. */
    public static String soloLettere(String s) {
        String t = Normalizer.normalize(s, Normalizer.Form.NFKC);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isLetterOrDigit(c) || JapaneseText.isKana(c) || JapaneseText.isKanji(c)) b.append(c);
        }
        return b.toString();
    }

    /**
     * Un'unita' di 1-12 caratteri ripetuta di fila 4 volte o piu' (il "giro" in cui Whisper a volte si
     * incastra) resta ripetuta solo due volte.
     */
    public static String senzaRipetizioni(String s) {
        String t = s;
        for (int len = 1; len <= 12; len++) {
            int i = 0;
            while (i + 4 * len <= t.length()) {
                String u = t.substring(i, i + len);
                int k = i + len, rip = 1;
                while (k + len <= t.length() && t.regionMatches(k, u, 0, len)) {
                    rip++;
                    k += len;
                }
                if (rip >= 4 && u.trim().length() > 0) {
                    t = t.substring(0, i + 2 * len) + t.substring(k);
                    i += 2 * len;
                } else {
                    i++;
                }
            }
        }
        return t;
    }
}
