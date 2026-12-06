package app.nihongo.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Legge i sottotitoli nei formati piu' comuni (SRT, WebVTT, ASS/SSA) e li ripulisce:
 * via i tag di formattazione, via i disegni e i cartelli, battute doppie unite.
 */
public final class SubtitleParser {
    private SubtitleParser() {}

    private static final Pattern SRT_TIME = Pattern.compile(
        "(\\d{1,2}):(\\d{1,2}):(\\d{1,2})[,.](\\d{1,3})\\s*-->\\s*(\\d{1,2}):(\\d{1,2}):(\\d{1,2})[,.](\\d{1,3})");
    private static final Pattern VTT_TIME = Pattern.compile(
        "(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{1,2})\\.(\\d{1,3})\\s*-->\\s*(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{1,2})\\.(\\d{1,3})");
    private static final Pattern ASS_TIME = Pattern.compile("(\\d+):(\\d{1,2}):(\\d{1,2})[.:](\\d{1,3})");
    private static final Pattern HTML_TAG = Pattern.compile("<[^>]*>");
    private static final Pattern RT_TAG = Pattern.compile("(?is)<rt>.*?</rt>|<rp>.*?</rp>");
    private static final Pattern ASS_OVERRIDE = Pattern.compile("\\{[^}]*\\}");
    private static final Pattern ASS_DRAWING = Pattern.compile("\\\\p[1-9]");
    /** Stili tipici dei cartelli e delle sigle negli anime: non sono dialoghi. */
    private static final Pattern NON_DIALOGUE_STYLE = Pattern.compile(
        "(?i)(\\bsign|^op\\b|^ed\\b|^op[ _-]|^ed[ _-]|opening|ending|kara|\\bsong|lyric|\\btitle|\\blogo|^ttl|\\binsert|\\bnote|cartell)");

    /** Sceglie il formato dal nome del file o dal contenuto. */
    public static List<Cue> parse(String fileName, String text) {
        String name = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        String head = text.length() > 2000 ? text.substring(0, 2000) : text;
        List<Cue> cues;
        if (name.endsWith(".ass") || name.endsWith(".ssa") || head.contains("[Script Info]") || head.contains("[Events]")) {
            cues = parseAss(text);
        } else if (name.endsWith(".vtt") || head.trim().startsWith("WEBVTT")) {
            cues = parseVtt(text);
        } else {
            cues = parseSrt(text);
        }
        return tidy(cues);
    }

    public static List<Cue> parseSrt(String text) {
        List<Cue> out = new ArrayList<Cue>();
        String[] lines = normalizeNewlines(text).split("\n", -1);
        int i = 0;
        while (i < lines.length) {
            Matcher m = SRT_TIME.matcher(lines[i]);
            if (!m.find()) {
                i++;
                continue;
            }
            long start = ms(m.group(1), m.group(2), m.group(3), m.group(4));
            long end = ms(m.group(5), m.group(6), m.group(7), m.group(8));
            i++;
            StringBuilder sb = new StringBuilder();
            while (i < lines.length && !lines[i].trim().isEmpty()) {
                // un numero da solo seguito da un orario e' l'inizio della battuta successiva (file senza riga vuota)
                if (i + 1 < lines.length && lines[i].trim().matches("\\d+") && SRT_TIME.matcher(lines[i + 1]).find()) break;
                if (SRT_TIME.matcher(lines[i]).find()) break;
                if (sb.length() > 0) sb.append('\n');
                sb.append(lines[i]);
                i++;
            }
            String t = cleanMarkup(sb.toString());
            if (!t.isEmpty()) out.add(new Cue(start, end, t));
        }
        return out;
    }

    public static List<Cue> parseVtt(String text) {
        List<Cue> out = new ArrayList<Cue>();
        String[] lines = normalizeNewlines(text).split("\n", -1);
        int i = 0;
        while (i < lines.length) {
            String line = lines[i];
            if (line.startsWith("NOTE") || line.startsWith("STYLE") || line.startsWith("REGION")) {
                while (i < lines.length && !lines[i].trim().isEmpty()) i++;
                continue;
            }
            Matcher m = VTT_TIME.matcher(line);
            if (!m.find()) {
                i++;
                continue;
            }
            long start = ms(m.group(1), m.group(2), m.group(3), m.group(4));
            long end = ms(m.group(5), m.group(6), m.group(7), m.group(8));
            i++;
            StringBuilder sb = new StringBuilder();
            while (i < lines.length && !lines[i].trim().isEmpty()) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(lines[i]);
                i++;
            }
            String t = cleanMarkup(sb.toString());
            if (!t.isEmpty()) out.add(new Cue(start, end, t));
        }
        return out;
    }

    /** File .ass/.ssa completo: legge l'ordine dei campi dalla riga Format della sezione [Events]. */
    public static List<Cue> parseAss(String text) {
        List<Cue> out = new ArrayList<Cue>();
        String[] lines = normalizeNewlines(text).split("\n", -1);
        boolean inEvents = false;
        int nFields = 10, iStart = 1, iEnd = 2, iStyle = 3, iName = 4, iText = 9;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.startsWith("[")) {
                inEvents = line.equalsIgnoreCase("[Events]");
                continue;
            }
            if (!inEvents) continue;
            if (line.regionMatches(true, 0, "Format:", 0, 7)) {
                String[] f = line.substring(7).split(",");
                nFields = f.length;
                for (int k = 0; k < f.length; k++) {
                    String n = f[k].trim().toLowerCase(Locale.ROOT);
                    if (n.equals("start")) iStart = k;
                    else if (n.equals("end")) iEnd = k;
                    else if (n.equals("style")) iStyle = k;
                    else if (n.equals("name") || n.equals("actor")) iName = k;
                    else if (n.equals("text")) iText = k;
                }
                continue;
            }
            if (!line.regionMatches(true, 0, "Dialogue:", 0, 9)) continue;
            String[] f = line.substring(9).split(",", nFields);
            if (f.length < nFields || iText >= f.length) continue;
            Long start = assTime(f[iStart]);
            Long end = assTime(f[iEnd]);
            if (start == null || end == null) continue;
            String style = (iStyle < f.length ? f[iStyle].trim() : "") + "|" + (iName < f.length ? f[iName].trim() : "");
            String t = cleanAss(f[iText]);
            if (t == null || t.isEmpty()) continue;
            out.add(new Cue(start, end, t, style));
        }
        return out;
    }

    /** Il campo Text di una riga ASS: null se e' un disegno. */
    public static String cleanAss(String raw) {
        if (ASS_DRAWING.matcher(raw).find()) return null;
        String t = ASS_OVERRIDE.matcher(raw).replaceAll("");
        t = t.replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ");
        return cleanMarkup(t);
    }

    /** True se lo stile (o il nome del personaggio) indica un cartello o una sigla, non un dialogo. */
    public static boolean isNonDialogueStyle(String style) {
        if (style == null || style.isEmpty()) return false;
        for (String part : style.split("\\|")) {
            if (!part.isEmpty() && NON_DIALOGUE_STYLE.matcher(part.trim()).find()) return true;
        }
        return false;
    }

    static String cleanMarkup(String s) {
        String t = RT_TAG.matcher(s).replaceAll("");
        t = HTML_TAG.matcher(t).replaceAll("");
        t = ASS_OVERRIDE.matcher(t).replaceAll("");
        t = t.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
            .replace("&lrm;", "").replace("&rlm;", "").replace('​', ' ').replace(' ', ' ');
        StringBuilder out = new StringBuilder();
        for (String line : normalizeNewlines(t).split("\n")) {
            String l = line.replaceAll("[ \\t]+", " ").trim();
            if (l.isEmpty()) continue;
            if (out.length() > 0) out.append('\n');
            out.append(l);
        }
        return out.toString();
    }

    /**
     * Ordina, toglie le battute vuote o di durata nulla, scarta cartelli e sigle (se restano dialoghi),
     * unisce i doppioni (stesso testo, tempi che si toccano) e le righe mostrate insieme.
     */
    public static List<Cue> tidy(List<Cue> in) {
        List<Cue> cues = new ArrayList<Cue>();
        for (Cue c : in) {
            if (c.text == null || c.text.trim().isEmpty()) continue;
            if (c.end <= c.start) continue;
            cues.add(c);
        }
        List<Cue> dialogue = new ArrayList<Cue>();
        for (Cue c : cues) if (!isNonDialogueStyle(c.style)) dialogue.add(c);
        if (dialogue.size() >= cues.size() / 3) cues = dialogue; // se quasi tutto sembra "cartello", lo stile non vuol dire niente
        Collections.sort(cues);
        List<Cue> out = new ArrayList<Cue>();
        for (Cue c : cues) {
            if (!out.isEmpty()) {
                Cue last = out.get(out.size() - 1);
                if (last.text.equals(c.text) && c.start <= last.end + 60) {
                    out.set(out.size() - 1, last.withEnd(Math.max(last.end, c.end)));
                    continue;
                }
                if (last.start == c.start && last.end == c.end) {
                    if (!last.text.contains(c.text)) out.set(out.size() - 1, last.withText(last.text + "\n" + c.text));
                    continue;
                }
            }
            out.add(c);
        }
        return out;
    }

    private static String normalizeNewlines(String s) {
        return s.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static long ms(String h, String m, String s, String frac) {
        long hh = h == null ? 0 : Long.parseLong(h);
        long mm = Long.parseLong(m);
        long ss = Long.parseLong(s);
        long f;
        if (frac.length() == 1) f = Long.parseLong(frac) * 100;
        else if (frac.length() == 2) f = Long.parseLong(frac) * 10;
        else f = Long.parseLong(frac.substring(0, 3));
        return ((hh * 60 + mm) * 60 + ss) * 1000 + f;
    }

    private static Long assTime(String s) {
        Matcher m = ASS_TIME.matcher(s.trim());
        if (!m.matches()) return null;
        String frac = m.group(4);
        long f = frac.length() == 2 ? Long.parseLong(frac) * 10 : frac.length() == 1 ? Long.parseLong(frac) * 100 : Long.parseLong(frac.substring(0, 3));
        return ((Long.parseLong(m.group(1)) * 60 + Long.parseLong(m.group(2))) * 60 + Long.parseLong(m.group(3))) * 1000 + f;
    }
}
