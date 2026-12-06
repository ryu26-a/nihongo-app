package app.nihongo.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Le domande del ripasso dei kanji. Quattro tipi che si alternano:
 * il cartello (cosa vuol dire, come in una stazione vera), cosa vuol dire il kanji,
 * come si legge una parola, quale kanji corrisponde a un significato.
 */
public final class KanjiQuiz {
    private KanjiQuiz() {}

    public enum Tipo { CARTELLO, SIGNIFICATO, LETTURA, QUALE_KANJI }

    public static final class Domanda {
        public final Tipo tipo;
        public final String kanji;
        public final String domanda;
        /** Cosa si mostra in grande: il kanji, la parola, il cartello o il significato. */
        public final String mostra;
        /** Riga sotto, es. "cartello in una stazione"; vuota se non serve. */
        public final String sotto;
        public final List<String> opzioni;
        public final int giusta;
        /** Per LETTURA e CARTELLO: la parola, la sua lettura e il suo significato. */
        public final String parola;
        public final String lettura;
        public final String significatoParola;
        /** Per CARTELLO: il cartello opposto (入口 per 出口), o vuoto. */
        public final String contrario;

        Domanda(Tipo tipo, String kanji, String domanda, String mostra, String sotto, List<String> opzioni, int giusta,
                String parola, String lettura, String significatoParola, String contrario) {
            this.tipo = tipo;
            this.kanji = kanji;
            this.domanda = domanda;
            this.mostra = mostra;
            this.sotto = sotto;
            this.opzioni = Collections.unmodifiableList(opzioni);
            this.giusta = giusta;
            this.parola = parola;
            this.lettura = lettura;
            this.significatoParola = significatoParola;
            this.contrario = contrario;
        }
    }

    /** I tipi possibili per una scheda (il cartello solo se esiste un cartello con quel kanji). */
    public static List<Tipo> tipi(KanjiCard c, KanjiData dati) {
        List<Tipo> out = new ArrayList<Tipo>();
        if (dati != null && !dati.cartelliCon(c.kanji).isEmpty()) out.add(Tipo.CARTELLO);
        out.add(Tipo.SIGNIFICATO);
        if (parolaPerLettura(c, new Random(0)) != null) out.add(Tipo.LETTURA);
        out.add(Tipo.QUALE_KANJI);
        return out;
    }

    /**
     * Il tipo di domanda secondo il livello: appena presentato si chiede cosa vuol dire;
     * poi anche quale kanji e il cartello; dal livello 2 tutti, con il cartello piu' spesso.
     */
    public static Tipo scegli(KanjiCard c, int livello, KanjiData dati, Random rnd) {
        if (livello <= 0) return Tipo.SIGNIFICATO;
        List<Tipo> possibili = tipi(c, dati);
        List<Tipo> urna = new ArrayList<Tipo>();
        for (Tipo t : possibili) {
            if (livello == 1 && t == Tipo.LETTURA) continue;
            urna.add(t);
            if (t == Tipo.CARTELLO) urna.add(t);
        }
        if (urna.isEmpty()) return Tipo.SIGNIFICATO;
        return urna.get(rnd.nextInt(urna.size()));
    }

    /**
     * Crea la domanda. [pool] = tutte le schede da cui prendere le risposte sbagliate
     * (pratici e kanji degli episodi gia' preparati).
     */
    public static Domanda crea(KanjiCard c, Tipo tipo, List<KanjiCard> pool, KanjiData dati, Random rnd) {
        switch (tipo) {
            case CARTELLO: {
                List<KanjiData.Cartello> cs = dati == null ? new ArrayList<KanjiData.Cartello>() : dati.cartelliCon(c.kanji);
                if (cs.isEmpty()) return crea(c, Tipo.SIGNIFICATO, pool, dati, rnd);
                KanjiData.Cartello s = cs.get(rnd.nextInt(cs.size()));
                List<String> preferiti = new ArrayList<String>();
                if (!s.contrario.isEmpty() && dati.cartello(s.contrario) != null) preferiti.add(dati.cartello(s.contrario).significato);
                List<String> stessoPosto = new ArrayList<String>();
                List<String> altri = new ArrayList<String>();
                for (KanjiData.Cartello o : dati.cartelli) {
                    if (o == s) continue;
                    if (o.dove.equals(s.dove)) stessoPosto.add(o.significato);
                    else altri.add(o.significato);
                }
                Collections.shuffle(stessoPosto, rnd);
                Collections.shuffle(altri, rnd);
                preferiti.addAll(stessoPosto);
                preferiti.addAll(altri);
                return finisci(Tipo.CARTELLO, c.kanji, "Cosa vuol dire questo cartello?", s.parola,
                    s.dove.isEmpty() ? "" : "cartello " + s.dove, s.significato, preferiti, rnd,
                    s.parola, s.lettura, s.significato, s.contrario);
            }
            case LETTURA: {
                KanjiCard.Parola w = parolaPerLettura(c, rnd);
                if (w == null) return crea(c, Tipo.SIGNIFICATO, pool, dati, rnd);
                Set<String> valide = letturePossibili(w.jp, pool);
                valide.add(w.lettura);
                List<String> vicine = new ArrayList<String>();
                List<String> lontane = new ArrayList<String>();
                List<KanjiCard> giro = new ArrayList<KanjiCard>(pool);
                Collections.shuffle(giro, rnd);
                // prima le altre parole dello stesso kanji (la parte in comune obbliga a leggere davvero)
                giro.remove(c);
                giro.add(0, c);
                for (KanjiCard k : giro) {
                    for (KanjiCard.Parola p : k.parole) {
                        if (p.jp.equals(w.jp) || valide.contains(p.lettura)) continue;
                        if (Math.abs(p.lettura.length() - w.lettura.length()) <= 2) vicine.add(p.lettura);
                        else lontane.add(p.lettura);
                    }
                }
                List<String> preferiti = new ArrayList<String>(vicine);
                preferiti.addAll(lontane);
                return finisci(Tipo.LETTURA, c.kanji, "Come si legge?", w.jp, "«" + w.it + "»", w.lettura, preferiti, rnd,
                    w.jp, w.lettura, w.it, "");
            }
            case QUALE_KANJI: {
                List<String> preferiti = new ArrayList<String>();
                for (KanjiCard k : stessoGruppoPrima(c, pool, rnd)) {
                    if (!siSovrappone(k.significato, c.significato)) preferiti.add(k.kanji);
                }
                return finisci(Tipo.QUALE_KANJI, c.kanji, "Quale kanji vuol dire…", c.significato, "", c.kanji, preferiti, rnd,
                    "", "", "", "");
            }
            case SIGNIFICATO:
            default: {
                List<String> preferiti = new ArrayList<String>();
                for (KanjiCard k : stessoGruppoPrima(c, pool, rnd)) {
                    if (!siSovrappone(k.significato, c.significato)) preferiti.add(k.significato);
                }
                return finisci(Tipo.SIGNIFICATO, c.kanji, "Cosa vuol dire questo kanji?", c.kanji, "", c.significato, preferiti, rnd,
                    "", "", "", "");
            }
        }
    }

    /** Una parola per la domanda di lettura: la scrittura non deve ripetersi nella scheda (辛い si legge in due modi). */
    static KanjiCard.Parola parolaPerLettura(KanjiCard c, Random rnd) {
        Map<String, Integer> volte = new HashMap<String, Integer>();
        for (KanjiCard.Parola p : c.parole) {
            Integer v = volte.get(p.jp);
            volte.put(p.jp, v == null ? 1 : v + 1);
        }
        List<KanjiCard.Parola> buone = new ArrayList<KanjiCard.Parola>();
        for (KanjiCard.Parola p : c.parole) {
            if (volte.get(p.jp) == 1 && p.jp.contains(c.kanji) && !p.lettura.isEmpty()) buone.add(p);
        }
        if (buone.isEmpty()) return null;
        return buone.get(rnd.nextInt(buone.size()));
    }

    /**
     * Due significati che hanno una parola importante in comune (casa, famiglia / famiglia, clan):
     * come risposta sbagliata sarebbero ingiusti, quindi si scartano.
     */
    static boolean siSovrappone(String a, String b) {
        Set<String> pa = parole(a);
        for (String w : parole(b)) if (pa.contains(w)) return true;
        return false;
    }

    private static Set<String> parole(String s) {
        Set<String> out = new HashSet<String>();
        for (String w : s.toLowerCase(java.util.Locale.ITALIAN).split("[,;()\\s'’.]+")) {
            if (w.length() > 2) out.add(w);
        }
        return out;
    }

    private static Set<String> letturePossibili(String jp, List<KanjiCard> pool) {
        Set<String> out = new HashSet<String>();
        for (KanjiCard k : pool) for (KanjiCard.Parola p : k.parole) if (p.jp.equals(jp)) out.add(p.lettura);
        return out;
    }

    private static List<KanjiCard> stessoGruppoPrima(KanjiCard c, List<KanjiCard> pool, Random rnd) {
        List<KanjiCard> stesso = new ArrayList<KanjiCard>();
        List<KanjiCard> altri = new ArrayList<KanjiCard>();
        for (KanjiCard k : pool) {
            if (k.kanji.equals(c.kanji)) continue;
            if (!c.gruppo.isEmpty() && c.gruppo.equals(k.gruppo)) stesso.add(k);
            else altri.add(k);
        }
        Collections.shuffle(stesso, rnd);
        Collections.shuffle(altri, rnd);
        // due dallo stesso gruppo (piu' insidiosi), il resto da fuori
        List<KanjiCard> out = new ArrayList<KanjiCard>();
        for (int i = 0; i < Math.min(2, stesso.size()); i++) out.add(stesso.get(i));
        out.addAll(altri);
        for (int i = 2; i < stesso.size(); i++) out.add(stesso.get(i));
        return out;
    }

    private static Domanda finisci(Tipo tipo, String kanji, String domanda, String mostra, String sotto, String giusta,
                                   List<String> candidati, Random rnd, String parola, String lettura, String sigParola,
                                   String contrario) {
        LinkedHashSet<String> scelte = new LinkedHashSet<String>();
        scelte.add(giusta);
        for (String s : candidati) {
            if (scelte.size() >= 4) break;
            if (s == null || s.trim().isEmpty()) continue;
            scelte.add(s);
        }
        List<String> opzioni = new ArrayList<String>(scelte);
        Collections.shuffle(opzioni, rnd);
        return new Domanda(tipo, kanji, domanda, mostra, sotto, opzioni, opzioni.indexOf(giusta),
            parola, lettura, sigParola, contrario);
    }
}
