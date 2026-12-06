package app.nihongo.core;

import java.util.ArrayList;
import java.util.List;

/**
 * La regola per decidere se andare avanti o fermarsi, scritta nel codice (non decisa dall'AI).
 * Regola scelta con Giuseppe: una tappa si supera con almeno 4 risposte giuste sulle ultime 5,
 * e le risposte giuste devono venire da almeno 2 lezioni diverse.
 * In modalita' "verifica" (la so gia', mettimi alla prova) servono 5 giuste di fila, anche in una lezione sola.
 */
public final class Progress {
    private Progress() {}

    public static final int WINDOW = 5;
    public static final int NEED = 4;
    public static final int MIN_LESSONS = 2;
    /** Due risposte a piu' di 3 ore di distanza appartengono a lezioni diverse. */
    public static final long LESSON_GAP_MS = 3L * 60 * 60 * 1000;

    public static final class Result {
        public final long time;
        public final boolean ok;

        public Result(long time, boolean ok) {
            this.time = time;
            this.ok = ok;
        }
    }

    public enum Decision { AVANTI, CONTINUA, FERMATI, NUOVA }

    public static final class Status {
        public final int total;
        public final int okInWindow;
        public final int windowSize;
        public final int lessonsWithOk;
        public final boolean passed;
        public final Decision decision;

        Status(int total, int okInWindow, int windowSize, int lessonsWithOk, boolean passed, Decision decision) {
            this.total = total;
            this.okInWindow = okInWindow;
            this.windowSize = windowSize;
            this.lessonsWithOk = lessonsWithOk;
            this.passed = passed;
            this.decision = decision;
        }
    }

    public static Status evaluate(List<Result> all, boolean verifica) {
        List<Result> results = new ArrayList<Result>(all);
        int n = results.size();
        if (n == 0) return new Status(0, 0, 0, 0, false, Decision.NUOVA);
        List<Result> window = results.subList(Math.max(0, n - WINDOW), n);
        int ok = 0;
        for (Result r : window) if (r.ok) ok++;
        int lessons = lessonsAmong(window);
        boolean passed;
        if (verifica) {
            passed = window.size() == WINDOW && ok == WINDOW;
        } else {
            passed = window.size() == WINDOW && ok >= NEED && lessons >= MIN_LESSONS;
        }
        Decision d;
        if (passed) d = Decision.AVANTI;
        else if (window.size() >= 3 && ok * 2 < window.size()) d = Decision.FERMATI; // meno della meta' giuste
        else if (lastTwoWrong(window)) d = Decision.FERMATI;
        else d = Decision.CONTINUA;
        return new Status(n, ok, window.size(), lessons, passed, d);
    }

    private static boolean lastTwoWrong(List<Result> w) {
        int n = w.size();
        return n >= 2 && !w.get(n - 1).ok && !w.get(n - 2).ok;
    }

    /** Quante lezioni diverse compaiono fra le risposte GIUSTE (raggruppate per pause di oltre 3 ore). */
    public static int lessonsAmong(List<Result> window) {
        List<Long> times = new ArrayList<Long>();
        for (Result r : window) if (r.ok) times.add(r.time);
        if (times.isEmpty()) return 0;
        java.util.Collections.sort(times);
        int lessons = 1;
        for (int i = 1; i < times.size(); i++) {
            if (times.get(i) - times.get(i - 1) > LESSON_GAP_MS) lessons++;
        }
        return lessons;
    }
}
