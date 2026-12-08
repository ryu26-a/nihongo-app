package app.nihongo.core;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Righe del rapporto dei "sottotitoli dall'audio", da copiare e mandare a Claude: quanto costa ogni passata
 * del modello sul telefono e se il calore lo rallenta, pezzo per pezzo. Solo testo, niente Android.
 */
public final class RapportoAsr {
    private RapportoAsr() {}

    private static final Locale IT = Locale.ITALY;

    /** La riga "#" di asr_core ("audio_s=60.3 totale_ms=48000 ...") come nome → numero. Le parti rovinate si saltano. */
    public static Map<String, Double> numeri(String misure) {
        Map<String, Double> m = new LinkedHashMap<String, Double>();
        if (misure == null) return m;
        for (String parte : misure.trim().split("\\s+")) {
            int i = parte.indexOf('=');
            if (i <= 0 || i == parte.length() - 1) continue;
            try {
                m.put(parte.substring(0, i), Double.parseDouble(parte.substring(i + 1)));
            } catch (NumberFormatException e) {
                // si salta
            }
        }
        return m;
    }

    /** "8,1 s", "2 min 05 s", "1 h 02 min"; "?" se non si sa. */
    public static String tempo(long ms) {
        if (ms < 0) return "?";
        if (ms < 59950) return String.format(IT, "%.1f s", ms / 1000.0);
        long s = (ms + 500) / 1000;
        if (s < 3600) return String.format(IT, "%d min %02d s", s / 60, s % 60);
        return String.format(IT, "%d h %02d min", s / 3600, (s % 3600) / 60);
    }

    /** Stato termico di Android (PowerManager.THERMAL_STATUS_*: 0 nessuno ... 6 spegnimento). */
    public static String calore(int stato) {
        switch (stato) {
            case 0: return "nessuno";
            case 1: return "leggero";
            case 2: return "moderato";
            case 3: return "forte";
            case 4: return "critico";
            case 5: return "emergenza";
            case 6: return "spegnimento";
            default: return "?";
        }
    }

    /** "36,5 °C, calore leggero, margine 0,71": gradi della batteria e margine termico (NaN = non si sa). */
    public static String ambiente(float gradi, int calore, float margine) {
        StringBuilder b = new StringBuilder();
        if (!Float.isNaN(gradi)) b.append(String.format(IT, "%.1f °C, ", gradi));
        b.append("calore ").append(calore(calore));
        if (!Float.isNaN(margine)) b.append(String.format(IT, ", margine %.2f", margine));
        return b.toString();
    }

    /**
     * Una riga per pezzo: "2/6 · audio 240 s · 41 passate in 5 min 32 s · 8,1 s a passata (encoder 7,9 s)".
     * [muroMs] e' il tempo vero misurato dall'app, [misure] la riga "#" del pezzo (passate, encoder).
     */
    public static String pezzo(int numero, int di, double audioS, long muroMs, String misure) {
        Map<String, Double> m = numeri(misure);
        StringBuilder b = new StringBuilder();
        b.append(numero).append('/').append(di);
        b.append(String.format(IT, " · audio %.0f s", audioS));
        Double p = m.get("passate");
        int passate = p == null ? 0 : (int) Math.round(p);
        b.append(" · ").append(passate).append(passate == 1 ? " passata" : " passate").append(" in ").append(tempo(muroMs));
        if (passate > 0) {
            b.append(" · ").append(tempo(muroMs / passate)).append(" a passata");
            Double enc = m.get("encoder_ms");
            if (enc != null) b.append(" (encoder ").append(tempo(Math.round(enc / passate))).append(')');
        }
        return b.toString();
    }

    /**
     * Dal registro di whisper.cpp, le righe dell'ultimo caricamento del modello che dicono come e' andato
     * (tipo, pesi riordinati per i8mm, memoria, flash attention). Al massimo [max] righe.
     */
    public static String caricamento(String registro, int max) {
        if (registro == null) return "";
        int i = registro.lastIndexOf("loading model from");
        String r = i >= 0 ? registro.substring(i) : registro;
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (String riga : r.split("\n")) {
            String t = riga.trim();
            if (t.isEmpty()) continue;
            if (t.contains("total size") || t.contains("model size") || t.contains("compute buffer")
                || t.contains("flash attn") || t.contains(": type ")) {
                b.append(t).append('\n');
                if (++n >= max) break;
            }
        }
        return b.toString();
    }
}
