package app.nihongo.core;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Quello che Giuseppe ha detto al microfono (un solo tasto per l'italiano e il giapponese), dal risultato del motore
 * nativo (asr_core.cpp, ascolta) al testo da mandare a Misaki: per ogni tratto di parlato la lettura scelta (righe
 * "D") e le letture nelle altre lingue (righe "A", da mostrare a Misaki quando la scelta era incerta); pezzi ripuliti,
 * frasi che Whisper inventa sul silenzio o sul rumore tolte (in giapponese e in italiano), ripetizioni ridotte.
 */
public final class VoceMicrofono {
    private VoceMicrofono() {}

    /** Un tratto di parlato trascritto, nella lingua scelta per lui. */
    public static final class Detto {
        public final long t0, t1;
        /** Codice della lingua ("it" o "ja"). */
        public final String lingua;
        /** Quanto il modello era sicuro della lingua, fra le sole lingue ammesse (0..1). */
        public final float sicura;
        /** Probabilita' media dei token del testo (0..1): bassa = il modello tirava a indovinare. */
        public final float p;
        public final String testo;

        public Detto(long t0, long t1, String lingua, float sicura, float p, String testo) {
            this.t0 = t0;
            this.t1 = t1;
            this.lingua = lingua == null ? "" : lingua;
            this.sicura = sicura;
            this.p = p;
            this.testo = testo == null ? "" : testo;
        }
    }

    public static final class Risultato {
        /** Le letture scelte, una per tratto, nell'ordine. */
        public final List<Detto> detti = new ArrayList<Detto>();
        /** Le letture nelle altre lingue da mostrare a Misaki (scelta incerta), con i tempi del loro tratto. */
        public final List<Detto> altre = new ArrayList<Detto>();
        /** La riga "#" con le misure (durata, tempi, passate), per i registri. */
        public String misure = "";

        /** Il testo da mandare a Misaki: i tratti in fila, separati da uno spazio. Vuoto se non ha sentito niente. */
        public String testo() {
            StringBuilder b = new StringBuilder();
            for (Detto d : detti) {
                if (b.length() > 0) b.append(' ');
                b.append(d.testo);
            }
            return b.toString();
        }

        /**
         * La stessa voce letta nelle altre lingue, per i tratti in cui la scelta era incerta (gli altri restano come
         * sono): va a Misaki come trascrizione possibile, per recuperare un pezzo detto nell'altra lingua. Vuota se in
         * ogni tratto la scelta era sicura.
         */
        public String alternativa() {
            if (altre.isEmpty()) return "";
            StringBuilder b = new StringBuilder();
            boolean cambiata = false;
            for (Detto d : detti) {
                String t = d.testo;
                for (Detto a : altre) {
                    if (a.t0 == d.t0 && a.t1 == d.t1) {
                        t = a.testo;
                        cambiata = true;
                        break;
                    }
                }
                if (b.length() > 0) b.append(' ');
                b.append(t);
            }
            return cambiata ? b.toString() : "";
        }

        /** Le lingue sentite, nell'ordine e senza ripetizioni. */
        public List<String> lingue() {
            List<String> l = new ArrayList<String>();
            for (Detto d : detti) if (!d.lingua.isEmpty() && !l.contains(d.lingua)) l.add(d.lingua);
            return l;
        }

        /** Millisecondi di lavoro del motore (dalle misure), -1 se mancano. */
        public long ms() {
            Double v = RapportoAsr.numeri(misure).get("totale_ms");
            return v == null ? -1 : Math.round(v);
        }
    }

    /**
     * Pezzi delle frasi che Whisper scrive in italiano sul silenzio o sul rumore (imparate dai sottotitoli dei video):
     * confrontati sul testo in minuscolo, senza spazi ne' punteggiatura.
     */
    private static final String[] INVENTATE_IT = {
        "amaraorg", "qtss", "sottotitolicreati", "sottotitoliacuradi", "sottotitoliarevisione", "sottotitolierevisione",
        "revisioneacuradi", "iscrivitialcanale", "grazieperlavisione",
    };

    /**
     * Legge le righe "D", "A" e "#" scritte da asr_core.cpp (in_tsv dell'ascolto). Le righe rovinate si saltano; delle
     * righe "A" restano solo quelle da mostrare (scelta incerta).
     */
    public static Risultato leggi(String tsv) {
        Risultato r = new Risultato();
        if (tsv == null) return r;
        for (String riga : tsv.split("\n")) {
            if (riga.startsWith("#")) {
                r.misure = riga.substring(1).trim();
                continue;
            }
            String[] c = riga.split("\t", -1);
            boolean scelta = c[0].equals("D");
            boolean altra = c[0].equals("A");
            if ((!scelta && !altra) || c.length < (scelta ? 7 : 8)) continue;
            try {
                long t0 = Long.parseLong(c[1].trim());
                long t1 = Long.parseLong(c[2].trim());
                float sicura = Float.parseFloat(c[4].trim());
                float p = Float.parseFloat(c[5].trim());
                int da = 6;
                if (altra) {
                    if (!c[6].trim().equals("1")) continue;  // scelta sicura: l'altra lettura non serve a Misaki
                    da = 7;
                }
                StringBuilder testo = new StringBuilder(c[da]);
                for (int i = da + 1; i < c.length; i++) testo.append(' ').append(c[i]);
                String t = SottotitoliAudio.senzaRipetizioni(SottotitoliAudio.pulisci(testo.toString()));
                if (t.isEmpty() || inventata(t)) continue;
                Detto d = new Detto(t0, t1, c[3].trim().toLowerCase(Locale.ROOT), sicura, p, t);
                if (scelta) r.detti.add(d);
                else r.altre.add(d);
            } catch (NumberFormatException e) {
                // riga rovinata: si salta
            }
        }
        return r;
    }

    /** Una delle frasi che Whisper inventa sul silenzio (giapponese o italiano)? */
    public static boolean inventata(String testo) {
        if (SottotitoliAudio.inventata(testo)) return true;
        String n = Normalizer.normalize(SottotitoliAudio.soloLettere(testo).toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "");
        for (String f : INVENTATE_IT) if (n.contains(f)) return true;
        return false;
    }
}
