package app.nihongo.core;

/**
 * Cambia la frequenza di campionamento di un audio mono (per esempio 48 kHz → 16 kHz, quella che vuole
 * il modello di trascrizione) a flusso: si passano i campioni a blocchi man mano che il decoder li da'.
 * Filtro sinc con finestra di Blackman, tabulato: niente aliasing udibile, abbastanza veloce sul telefono.
 */
public final class Ricampionatore {
    private static final int PASSI = 512;   // punti della tabella per ogni campione d'ingresso
    private static final int ZERI = 8;      // attraversamenti dello zero del sinc per lato

    private final boolean uguale;
    private final double rapporto;          // campioni d'ingresso per campione d'uscita
    private final int mezza;                // semiampiezza del filtro, in campioni d'ingresso
    private final double scala;             // fattore sulla distanza, per il filtro passa-basso
    private final float[] tabella;          // filtro da distanza 0 a mezza, PASSI punti per campione

    private float[] buf = new float[1 << 15];
    private int lunghezza = 0;              // campioni validi in buf
    private long inizioBuf = 0;             // indice assoluto di buf[0]
    private long prodotti = 0;              // campioni d'uscita gia' prodotti

    public Ricampionatore(int daHz, int aHz) {
        if (daHz <= 0 || aHz <= 0) throw new IllegalArgumentException("frequenze non valide");
        uguale = daHz == aHz;
        rapporto = (double) daHz / aHz;
        // taglio al 90% della Nyquist piu' bassa fra le due, in cicli per campione d'ingresso
        double fc = 0.5 * Math.min(1.0, 1.0 / rapporto) * 0.9;
        scala = 2 * fc;
        mezza = (int) Math.ceil(ZERI / scala);
        tabella = new float[mezza * PASSI + 2];
        for (int i = 0; i < tabella.length; i++) {
            double d = (double) i / PASSI;
            double x = scala * d;
            double sinc = x == 0 ? 1.0 : Math.sin(Math.PI * x) / (Math.PI * x);
            double w = d >= mezza ? 0 : 0.42 + 0.5 * Math.cos(Math.PI * d / mezza) + 0.08 * Math.cos(2 * Math.PI * d / mezza);
            tabella[i] = (float) (scala * sinc * w);
        }
    }

    /** Quanti campioni d'uscita possono uscire, al massimo, da n campioni d'ingresso (per dimensionare out). */
    public int massimoUscita(int n) {
        return (int) Math.ceil((n + mezza + 2) / rapporto) + 2;
    }

    /** Aggiunge n campioni e scrive in out quelli pronti; restituisce quanti ne ha scritti. */
    public int aggiungi(float[] in, int off, int n, float[] out) {
        if (uguale) {
            System.arraycopy(in, off, out, 0, n);
            prodotti += n;
            return n;
        }
        if (lunghezza + n > buf.length) {
            float[] nuovo = new float[Math.max(buf.length * 2, lunghezza + n)];
            System.arraycopy(buf, 0, nuovo, 0, lunghezza);
            buf = nuovo;
        }
        System.arraycopy(in, off, buf, lunghezza, n);
        lunghezza += n;
        return produci(out, false);
    }

    /** Fine dell'audio: escono anche gli ultimi campioni (il filtro vede silenzio dopo la fine). */
    public int fine(float[] out) {
        if (uguale) return 0;
        return produci(out, true);
    }

    private int produci(float[] out, boolean ultimo) {
        long fineIngresso = inizioBuf + lunghezza;   // primo indice che non c'e'
        int k = 0;
        while (true) {
            double centro = prodotti * rapporto;
            if (ultimo) {
                if (centro >= fineIngresso) break;
            } else if ((long) Math.floor(centro) + mezza >= fineIngresso) {
                break;
            }
            long lo = (long) Math.ceil(centro - mezza), hi = (long) Math.floor(centro + mezza);
            double somma = 0;
            for (long j = Math.max(lo, 0); j <= hi; j++) {
                long r = j - inizioBuf;
                if (r < 0 || r >= lunghezza) continue;
                double d = Math.abs(j - centro) * PASSI;
                int i = (int) d;
                if (i >= tabella.length - 1) continue;
                double f = d - i;
                somma += buf[(int) r] * (tabella[i] + (tabella[i + 1] - tabella[i]) * f);
            }
            out[k++] = (float) somma;
            prodotti++;
        }
        // via i campioni che non serviranno piu'
        long serve = (long) Math.ceil(prodotti * rapporto - mezza) - 1;
        int via = (int) Math.max(0, Math.min(lunghezza, serve - inizioBuf));
        if (via > 0) {
            System.arraycopy(buf, via, buf, 0, lunghezza - via);
            lunghezza -= via;
            inizioBuf += via;
        }
        return k;
    }
}
