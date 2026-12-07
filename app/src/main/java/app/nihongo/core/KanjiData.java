package app.nihongo.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tutti i kanji del percorso: i 120 pratici (schede complete, in gruppi, nell'ordine in cui si imparano),
 * poi gli altri 2016 jōyō in ordine di frequenza (dati del dizionario: la scheda italiana la prepara Claude),
 * e i cartelli veri usati nelle domande. Legge i file di assets/kanji, scritti da tools/kanji (righe separate da TAB).
 */
public final class KanjiData {
    public static final class Gruppo {
        public final String id;
        public final String nome;
        /** Le schede complete (solo nei gruppi dei pratici; vuota nei gruppi jōyō). */
        public final List<KanjiCard> kanji;
        /** Tutti i kanji del gruppo, in ordine. */
        public final List<String> elenco;

        Gruppo(String id, String nome, List<KanjiCard> kanji, List<String> elenco) {
            this.id = id;
            this.nome = nome;
            this.kanji = Collections.unmodifiableList(kanji);
            this.elenco = Collections.unmodifiableList(elenco);
        }

        public boolean pratico() {
            return !kanji.isEmpty();
        }
    }

    /** Una parola come si legge su un cartello vero: 出口 = Uscita, in una stazione. */
    public static final class Cartello {
        public final String parola;
        public final String lettura;
        public final String significato;
        /** Dove lo si trova, es. "in una stazione". */
        public final String dove;
        /** La parola del cartello opposto (入口 per 出口), o vuoto. */
        public final String contrario;

        public Cartello(String parola, String lettura, String significato, String dove, String contrario) {
            this.parola = parola;
            this.lettura = lettura;
            this.significato = significato;
            this.dove = dove == null ? "" : dove;
            this.contrario = contrario == null ? "" : contrario;
        }
    }

    public final List<Gruppo> gruppi;
    public final List<Cartello> cartelli;
    private final Map<String, KanjiCard> perKanji;
    private final Map<String, Cartello> perParola;
    private final Map<String, KanjiBase> basi;
    private final Map<String, Gruppo> gruppoDi;
    private final List<String> ordine;

    private KanjiData(List<Gruppo> gruppi, List<Cartello> cartelli, Map<String, KanjiBase> basi) {
        this.gruppi = Collections.unmodifiableList(gruppi);
        this.cartelli = Collections.unmodifiableList(cartelli);
        Map<String, KanjiCard> m = new LinkedHashMap<String, KanjiCard>();
        for (Gruppo g : gruppi) for (KanjiCard c : g.kanji) m.put(c.kanji, c);
        this.perKanji = m;
        Map<String, Cartello> pc = new LinkedHashMap<String, Cartello>();
        for (Cartello c : cartelli) pc.put(c.parola, c);
        this.perParola = pc;
        this.basi = basi;
        Map<String, Gruppo> gd = new LinkedHashMap<String, Gruppo>();
        List<String> o = new ArrayList<String>();
        for (Gruppo g : gruppi) {
            for (String k : g.elenco) {
                if (gd.containsKey(k)) continue;
                gd.put(k, g);
                o.add(k);
            }
        }
        this.gruppoDi = gd;
        this.ordine = Collections.unmodifiableList(o);
    }

    /** Tutti i kanji del percorso nell'ordine dei gruppi: prima i pratici, poi i jōyō per frequenza. */
    public List<String> ordine() {
        return ordine;
    }

    public int totale() {
        return ordine.size();
    }

    public boolean nelPercorso(String kanji) {
        return gruppoDi.containsKey(kanji);
    }

    /** I dati del dizionario per un jōyō che non e' tra i pratici; null altrimenti. */
    public KanjiBase base(String kanji) {
        return basi.get(kanji);
    }

    /** Il gruppo in cui sta il kanji (pratici o jōyō), o null. */
    public Gruppo gruppoDi(String kanji) {
        return gruppoDi.get(kanji);
    }

    public KanjiCard scheda(String kanji) {
        return perKanji.get(kanji);
    }

    public boolean pratico(String kanji) {
        return perKanji.containsKey(kanji);
    }

    /** Tutti i pratici nell'ordine in cui si imparano. */
    public List<KanjiCard> inOrdine() {
        return new ArrayList<KanjiCard>(perKanji.values());
    }

    public Gruppo gruppo(String id) {
        for (Gruppo g : gruppi) if (g.id.equals(id)) return g;
        return null;
    }

    public Cartello cartello(String parola) {
        return perParola.get(parola);
    }

    /** I cartelli che contengono il kanji. */
    public List<Cartello> cartelliCon(String kanji) {
        List<Cartello> out = new ArrayList<Cartello>();
        for (Cartello c : cartelli) if (c.parola.contains(kanji)) out.add(c);
        return out;
    }

    public static KanjiData parse(String pratici, String cartelli) {
        return parse(pratici, cartelli, null);
    }

    public static KanjiData parse(String pratici, String cartelli, String joyo) {
        List<Gruppo> gruppi = new ArrayList<Gruppo>();
        String gid = null;
        String gnome = null;
        List<KanjiCard> lista = null;
        for (String raw : pratici.split("\n")) {
            String riga = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            if (riga.trim().isEmpty()) continue;
            if (riga.startsWith("## ")) {
                if (lista != null) gruppi.add(new Gruppo(gid, gnome, lista, kanjiDi(lista)));
                String[] p = riga.substring(3).split("\t", -1);
                gid = p[0].trim();
                gnome = p.length > 1 ? p[1].trim() : gid;
                lista = new ArrayList<KanjiCard>();
                continue;
            }
            if (riga.startsWith("#")) continue;
            if (lista == null) throw new IllegalArgumentException("kanji prima di un gruppo: " + riga);
            String[] f = riga.split("\t", -1);
            if (f.length < 7) throw new IllegalArgumentException("riga incompleta: " + riga);
            List<KanjiCard.Parola> parole = new ArrayList<KanjiCard.Parola>();
            for (String p : f[4].split(";")) {
                if (p.trim().isEmpty()) continue;
                String[] w = p.split("=", -1);
                if (w.length != 3) throw new IllegalArgumentException("parola malformata: " + p);
                parole.add(new KanjiCard.Parola(w[0].trim(), w[1].trim(), w[2].trim()));
            }
            lista.add(new KanjiCard(
                f[0].trim(), f[1].trim(), letture(f[2]), letture(f[3]), parole,
                vuoto(f[5]), f[6].trim(), f.length > 7 ? vuoto(f[7]) : "", gid));
        }
        if (lista != null) gruppi.add(new Gruppo(gid, gnome, lista, kanjiDi(lista)));

        Map<String, KanjiBase> basi = new LinkedHashMap<String, KanjiBase>();
        if (joyo != null) leggiJoyo(joyo, gruppi, basi);

        List<Cartello> cs = new ArrayList<Cartello>();
        if (cartelli != null) {
            for (String raw : cartelli.split("\n")) {
                String riga = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
                if (riga.trim().isEmpty() || riga.startsWith("#")) continue;
                String[] f = riga.split("\t", -1);
                if (f.length < 3) throw new IllegalArgumentException("cartello incompleto: " + riga);
                cs.add(new Cartello(f[0].trim(), f[1].trim(), f[2].trim(),
                    f.length > 3 ? vuoto(f[3]) : "", f.length > 4 ? vuoto(f[4]) : ""));
            }
        }
        return new KanjiData(gruppi, cs, basi);
    }

    private static List<String> kanjiDi(List<KanjiCard> lista) {
        List<String> out = new ArrayList<String>();
        for (KanjiCard c : lista) out.add(c.kanji);
        return out;
    }

    /** kanji, frequenza, grado, tratti, on, kun, significati inglesi (;), parole (scrittura=lettura=glossa;...). */
    private static void leggiJoyo(String testo, List<Gruppo> gruppi, Map<String, KanjiBase> basi) {
        String gid = null;
        String gnome = null;
        List<String> elenco = null;
        for (String raw : testo.split("\n")) {
            String riga = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            if (riga.trim().isEmpty()) continue;
            if (riga.startsWith("## ")) {
                if (elenco != null) gruppi.add(new Gruppo(gid, gnome, new ArrayList<KanjiCard>(), elenco));
                String[] p = riga.substring(3).split("\t", -1);
                gid = p[0].trim();
                gnome = p.length > 1 ? p[1].trim() : gid;
                elenco = new ArrayList<String>();
                continue;
            }
            if (riga.startsWith("#")) continue;
            if (elenco == null) throw new IllegalArgumentException("kanji jōyō prima di un gruppo: " + riga);
            String[] f = riga.split("\t", -1);
            if (f.length < 8) throw new IllegalArgumentException("riga jōyō incompleta: " + riga);
            List<KanjiCard.Parola> parole = new ArrayList<KanjiCard.Parola>();
            String pf = f[7].trim();
            if (!pf.equals("-")) {
                for (String p : pf.split(";")) {
                    String[] w = p.split("=", -1);
                    if (w.length == 3 && !w[0].trim().isEmpty() && !w[1].trim().isEmpty()) {
                        parole.add(new KanjiCard.Parola(w[0].trim(), w[1].trim(), w[2].trim()));
                    }
                }
            }
            List<String> sig = new ArrayList<String>();
            String sf = f[6].trim();
            if (!sf.equals("-")) for (String x : sf.split(";")) if (!x.trim().isEmpty()) sig.add(x.trim());
            String k = f[0].trim();
            basi.put(k, new KanjiBase(k, intero(f[1]), intero(f[2]), intero(f[3]), letture(f[4]), letture(f[5]), sig, parole, gid));
            elenco.add(k);
        }
        if (elenco != null) gruppi.add(new Gruppo(gid, gnome, new ArrayList<KanjiCard>(), elenco));
    }

    private static int intero(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String vuoto(String s) {
        String t = s.trim();
        return t.equals("-") ? "" : t;
    }

    private static List<String> letture(String s) {
        String t = s.trim();
        if (t.isEmpty() || t.equals("-")) return Collections.emptyList();
        return Arrays.asList(t.split("\\s+"));
    }
}
