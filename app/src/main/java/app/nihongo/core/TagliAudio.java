package app.nihongo.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Dove dividere l'audio di un episodio in pezzi da trascrivere uno alla volta (cosi' un'interruzione
 * perde al massimo un pezzo): vicino alla lunghezza voluta, ma nel punto piu' silenzioso dei dintorni,
 * per non tagliare una frase a meta'.
 */
public final class TagliAudio {
    private TagliAudio() {}

    /**
     * Indici di finestra in cui tagliare (esclusi l'inizio e la fine). Il taglio ideale cade ogni
     * [pezzo] finestre; si cerca entro [cerca] finestre la zona di [largo] finestre con meno energia e si
     * taglia nel suo centro. Un ultimo pezzo piu' corto di meta' si unisce al precedente.
     */
    public static int[] tagli(float[] energia, int pezzo, int cerca, int largo) {
        List<Integer> out = new ArrayList<Integer>();
        int n = energia.length;
        int inizio = 0;
        while (n - inizio > pezzo + pezzo / 2) {
            int ideale = inizio + pezzo;
            int da = Math.max(inizio + pezzo / 2, ideale - cerca), a = Math.min(n - pezzo / 2, ideale + cerca);
            int migliore = ideale;
            double minimo = Double.MAX_VALUE;
            for (int c = da; c <= a; c++) {
                double s = 0;
                int conta = 0;
                for (int k = Math.max(0, c - largo / 2); k < Math.min(n, c + largo / 2 + 1); k++) {
                    s += energia[k];
                    conta++;
                }
                double m = s / Math.max(1, conta);
                // a parita' di silenzio, meglio vicino al taglio ideale
                m += 1e-9 * Math.abs(c - ideale);
                if (m < minimo) {
                    minimo = m;
                    migliore = c;
                }
            }
            out.add(migliore);
            inizio = migliore;
        }
        int[] r = new int[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }
}
