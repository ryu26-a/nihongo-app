package app.nihongo.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * I kanji pratici (in gruppi, nell'ordine in cui si imparano) e i cartelli veri usati nelle domande.
 * Legge i due file di assets/kanji, scritti da tools/kanji/genera.py (righe separate da TAB).
 */
public final class KanjiData {
    public static final class Gruppo {
        public final String id;
        public final String nome;
        public final List<KanjiCard> kanji;

        Gruppo(String id, String nome, List<KanjiCard> kanji) {
            this.id = id;
            this.nome = nome;
            this.kanji = Collections.unmodifiableList(kanji);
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

    private KanjiData(List<Gruppo> gruppi, List<Cartello> cartelli) {
        this.gruppi = Collections.unmodifiableList(gruppi);
        this.cartelli = Collections.unmodifiableList(cartelli);
        Map<String, KanjiCard> m = new LinkedHashMap<String, KanjiCard>();
        for (Gruppo g : gruppi) for (KanjiCard c : g.kanji) m.put(c.kanji, c);
        this.perKanji = m;
        Map<String, Cartello> pc = new LinkedHashMap<String, Cartello>();
        for (Cartello c : cartelli) pc.put(c.parola, c);
        this.perParola = pc;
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
        List<Gruppo> gruppi = new ArrayList<Gruppo>();
        String gid = null;
        String gnome = null;
        List<KanjiCard> lista = null;
        for (String raw : pratici.split("\n")) {
            String riga = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            if (riga.trim().isEmpty()) continue;
            if (riga.startsWith("## ")) {
                if (lista != null) gruppi.add(new Gruppo(gid, gnome, lista));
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
        if (lista != null) gruppi.add(new Gruppo(gid, gnome, lista));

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
        return new KanjiData(gruppi, cs);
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
