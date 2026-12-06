package app.nihongo.core;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Ripasso dilazionato dei kanji (a scatole, tipo Leitner).
 * Livello 0 = appena presentato; ogni risposta giusta sale di un livello e allontana il ripasso
 * (1, 3, 7, 14, 30, 60 giorni); una sbagliata fa scendere e lo ripropone dopo 10 minuti.
 * "Imparato" da livello 3 in su: ha superato i ripassi a 1 e a 3 giorni.
 * I ripassi "fra N giorni" scattano dalle 4 del mattino di quel giorno, cosi' si trovano al risveglio.
 */
public final class KanjiSrs {
    private KanjiSrs() {}

    public static final int IMPARATO = 3;
    public static final int MASSIMO = 6;
    private static final int[] GIORNI = {0, 1, 3, 7, 14, 30, 60};
    public static final long RIPROVA_MS = 10L * 60 * 1000;
    private static final int ORA_DEL_GIORNO = 4;

    public static final class Stato {
        public final int livello;
        /** Da quando va ripassato (millisecondi). */
        public final long prossimo;
        public final int giuste;
        public final int sbagliate;
        /** Ultima risposta (millisecondi), 0 se ancora nessuna. */
        public final long ultimo;

        public Stato(int livello, long prossimo, int giuste, int sbagliate, long ultimo) {
            this.livello = livello;
            this.prossimo = prossimo;
            this.giuste = giuste;
            this.sbagliate = sbagliate;
            this.ultimo = ultimo;
        }
    }

    /** Presentato o aggiunto al ripasso: livello 0, da fare subito. */
    public static Stato nuovo(long ora) {
        return new Stato(0, ora, 0, 0, 0);
    }

    /** "Lo so gia'": conta come imparato; il ripasso fra una settimana dira' se e' vero. */
    public static Stato loSoGia(Stato s, long ora, ZoneId zona) {
        int g = s == null ? 0 : s.giuste;
        int b = s == null ? 0 : s.sbagliate;
        return new Stato(IMPARATO, fraGiorni(ora, GIORNI[IMPARATO], zona), g, b, ora);
    }

    public static Stato risposta(Stato s, boolean giusta, long ora, ZoneId zona) {
        if (s == null) s = nuovo(ora);
        if (giusta) {
            int l = Math.min(MASSIMO, s.livello + 1);
            return new Stato(l, fraGiorni(ora, GIORNI[l], zona), s.giuste + 1, s.sbagliate, ora);
        }
        int l = s.livello <= 1 ? s.livello : Math.max(1, s.livello - 2);
        return new Stato(l, ora + RIPROVA_MS, s.giuste, s.sbagliate + 1, ora);
    }

    public static boolean daRipassare(Stato s, long ora) {
        return s != null && s.prossimo <= ora;
    }

    /** "nuovo" (mai visto), "ripasso" o "imparato". */
    public static String etichetta(Stato s) {
        if (s == null) return "nuovo";
        return s.livello >= IMPARATO ? "imparato" : "ripasso";
    }

    /** Fra quanti giorni di calendario tocca (0 = oggi o gia' scaduto). */
    public static int giorniAlRipasso(Stato s, long ora, ZoneId zona) {
        if (s == null || s.prossimo <= ora) return 0;
        LocalDate oggi = giornoDi(ora, zona);
        LocalDate quando = giornoDi(s.prossimo, zona);
        return (int) Math.max(0, quando.toEpochDay() - oggi.toEpochDay());
    }

    /** I kanji da ripassare adesso, prima quelli scaduti da piu' tempo. */
    public static List<String> daFare(Map<String, Stato> stati, long ora) {
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, Stato> e : stati.entrySet()) if (daRipassare(e.getValue(), ora)) out.add(e.getKey());
        final Map<String, Stato> m = stati;
        Collections.sort(out, new Comparator<String>() {
            public int compare(String a, String b) {
                int c = Long.compare(m.get(a).prossimo, m.get(b).prossimo);
                return c != 0 ? c : a.compareTo(b);
            }
        });
        return out;
    }

    /** Il giorno di calendario, contando che fino alle 4 del mattino e' ancora "ieri". */
    public static LocalDate giornoDi(long ms, ZoneId zona) {
        return Instant.ofEpochMilli(ms).atZone(zona).minusHours(ORA_DEL_GIORNO).toLocalDate();
    }

    static long fraGiorni(long ora, int giorni, ZoneId zona) {
        if (giorni <= 0) return ora;
        LocalDate d = giornoDi(ora, zona).plusDays(giorni);
        return d.atStartOfDay(zona).plusHours(ORA_DEL_GIORNO).toInstant().toEpochMilli();
    }
}
