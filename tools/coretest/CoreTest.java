import app.nihongo.core.Cue;
import app.nihongo.core.JapaneseText;
import app.nihongo.core.MkvReader;
import app.nihongo.core.Progress;
import app.nihongo.core.SubtitleParser;
import app.nihongo.core.SubtitlePick;
import app.nihongo.core.TextDecoder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.Deflater;

/**
 * Test del motore (sottotitoli, Matroska, furigana, regola dei progressi) senza Android.
 * Uso: java -cp build/coretest CoreTest tools/coretest/data [file.mkv grande facoltativo]
 */
public class CoreTest {
    static int fails = 0, passes = 0;

    static void check(boolean cond, String what) {
        if (cond) passes++;
        else {
            fails++;
            System.out.println("FALLITO: " + what);
        }
    }

    static void eq(Object a, Object b, String what) {
        boolean ok = a == null ? b == null : a.equals(b);
        if (!ok) what = what + " (atteso <" + b + ">, ottenuto <" + a + ">)";
        check(ok, what);
    }

    static String read(File f) throws IOException {
        return TextDecoder.decode(Files.readAllBytes(f.toPath()));
    }

    static MkvReader.Source source(final File f) throws IOException {
        final RandomAccessFile raf = new RandomAccessFile(f, "r");
        return new MkvReader.Source() {
            public long size() throws IOException { return raf.length(); }
            public int read(long pos, byte[] b, int off, int len) throws IOException {
                raf.seek(pos);
                return raf.read(b, off, len);
            }
        };
    }

    static MkvReader.Source source(final byte[] data) {
        return new MkvReader.Source() {
            public long size() { return data.length; }
            public int read(long pos, byte[] b, int off, int len) {
                if (pos >= data.length) return -1;
                int n = (int) Math.min(len, data.length - pos);
                System.arraycopy(data, (int) pos, b, off, n);
                return n;
            }
        };
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "tools/coretest/data");

        // --- SRT, codifiche ---
        List<Cue> ja = SubtitleParser.parse("ja.srt", read(new File(dir, "ja.srt")));
        eq(ja.size(), 5, "SRT: numero battute");
        eq(ja.get(0).start, 1000L, "SRT: inizio");
        eq(ja.get(0).end, 3500L, "SRT: fine");
        eq(ja.get(0).text, "今日は何を食べる？", "SRT: testo");
        eq(ja.get(1).text, "ラーメンにしよう。", "SRT: tag <i> tolti");
        eq(ja.get(2).text, "また？\n昨日も食べたじゃん。", "SRT: due righe");
        List<Cue> sjis = SubtitleParser.parse("ja_sjis.srt", read(new File(dir, "ja_sjis.srt")));
        eq(sjis.size(), 5, "Shift_JIS: battute");
        eq(sjis.get(4).text, "ジュゼッペさん、こんばんは。", "Shift_JIS: testo");
        List<Cue> u16 = SubtitleParser.parse("ja_utf16.srt", read(new File(dir, "ja_utf16.srt")));
        eq(u16.size(), 5, "UTF-16: battute");
        eq(u16.get(3).text, "いいじゃん、好きなんだから。", "UTF-16: testo");

        // --- ASS ---
        List<Cue> ass = SubtitleParser.parse("signs.ass", read(new File(dir, "signs.ass")));
        eq(ass.size(), 3, "ASS: cartello, disegno, commento e doppione tolti");
        eq(ass.get(0).text, "今日は何を食べる？", "ASS: override tolti");
        eq(ass.get(1).text, "ラーメンに\nしよう。", "ASS: \\N a capo");
        eq(ass.get(2).text, "いいじゃん、 好きなんだから。", "ASS: \\h spazio");

        // --- VTT con ruby ---
        List<Cue> vtt = SubtitleParser.parse("ruby.vtt", read(new File(dir, "ruby.vtt")));
        eq(vtt.size(), 2, "VTT: battute");
        eq(vtt.get(0).text, "今日は何を食べる？", "VTT: ruby e classi tolti");
        eq(vtt.get(0).start, 1000L, "VTT: orario senza ore");

        // --- Matroska vero (ffmpeg) ---
        MkvReader.Result r = MkvReader.read(source(new File(dir, "small.mkv")), null);
        eq(r.textSubtitleTracks().size(), 3, "MKV: tre tracce di testo");
        eq(r.audioTracks().size(), 1, "MKV: una traccia audio");
        eq(r.audioTracks().get(0).lang(), "jpn", "MKV: lingua dell'audio");
        check(r.durationMs > 19000 && r.durationMs < 21000, "MKV: durata ~20s (" + r.durationMs + ")");
        List<SubtitlePick.Candidate> cands = new ArrayList<SubtitlePick.Candidate>();
        for (MkvReader.Track t : r.textSubtitleTracks()) {
            List<Cue> c = SubtitleParser.tidy(r.cues.get(t.number));
            cands.add(new SubtitlePick.Candidate(t.lang(), t.name, c));
        }
        int iJa = SubtitlePick.pickJapanese(cands);
        int iTr = SubtitlePick.pickTranslation(cands, iJa);
        eq(iJa, 0, "MKV: traccia giapponese scelta");
        eq(iTr, 1, "MKV: traduzione italiana scelta");
        List<Cue> mja = cands.get(0).cues;
        eq(mja.size(), 5, "MKV: battute giapponesi");
        eq(mja.get(2).text, "また？\n昨日も食べたじゃん。", "MKV: testo con a capo");
        eq(mja.get(0).start, 1000L, "MKV: inizio battuta");
        eq(mja.get(0).end, 3500L, "MKV: fine battuta (BlockDuration)");
        eq(SubtitlePick.translationFor(mja.get(2), cands.get(1).cues), "Di nuovo? L'abbiamo mangiato anche ieri.", "Allineamento traduzione");
        List<Cue> mass = cands.get(2).cues;
        eq(mass.size(), 3, "MKV ASS: cartello e disegno tolti, doppione unito");

        // --- Matroska con compressione zlib e header stripping (scritto qui) ---
        byte[] z = buildMkv(0, null);
        MkvReader.Result rz = MkvReader.read(source(z), null);
        List<Cue> cz = rz.cues.get(1);
        eq(cz == null ? 0 : cz.size(), 2, "MKV zlib: battute");
        if (cz != null && cz.size() == 2) {
            eq(cz.get(0).text, "水をください。", "MKV zlib: testo decompresso");
            eq(cz.get(1).end, 9000L, "MKV zlib: fine dalla durata");
        }
        byte[] hs = buildMkv(3, "水を".getBytes("UTF-8"));
        MkvReader.Result rh = MkvReader.read(source(hs), null);
        List<Cue> ch = rh.cues.get(1);
        eq(ch == null ? "" : ch.get(0).text, "水をください。", "MKV header stripping: testo ricomposto");
        eq(rh.durationMs, 10000L, "MKV costruito: durata");
        boolean notMkv = false;
        try {
            MkvReader.read(source("ciao".getBytes("UTF-8")), null);
        } catch (MkvReader.NotMatroskaException e) {
            notMkv = true;
        }
        check(notMkv, "File non Matroska riconosciuto");
        // file troncato: niente eccezione, battute lette fin li'
        byte[] full = Files.readAllBytes(new File(dir, "small.mkv").toPath());
        byte[] cut = java.util.Arrays.copyOf(full, full.length * 2 / 3);
        MkvReader.Result rc = MkvReader.read(source(cut), null);
        check(rc.textSubtitleTracks().size() == 3, "MKV troncato: tracce lette");

        // --- Furigana ---
        eq(furi("食べ物", "タベモノ"), "[食|た][べ][物|もの]", "Furigana: okurigana in mezzo");
        eq(furi("食べる", "タベル"), "[食|た][べる]", "Furigana: okurigana finale");
        eq(furi("お茶", "オチャ"), "[お][茶|ちゃ]", "Furigana: prefisso お");
        eq(furi("日本", "ニッポン"), "[日本|にっぽん]", "Furigana: solo kanji");
        eq(furi("ラーメン", "ラーメン"), "[ラーメン]", "Furigana: niente sopra il katakana");
        eq(furi("一ヶ月", "イッカゲツ"), "[一ヶ月|いっかげつ]", "Furigana: ヶ dentro la parola");
        eq(furi("今日", null), "[今日]", "Furigana: lettura mancante");
        check(JapaneseText.kanaRatio(mja) > 0.9, "Rapporto kana della traccia giapponese");

        // --- Regola dei progressi ---
        long h = 3600000L, t0 = 1000000000000L;
        List<Progress.Result> res = new ArrayList<Progress.Result>();
        eq(Progress.evaluate(res, false).decision, Progress.Decision.NUOVA, "Progressi: tappa nuova");
        for (int i = 0; i < 5; i++) res.add(new Progress.Result(t0 + i * 60000L, true));
        Progress.Status st = Progress.evaluate(res, false);
        check(!st.passed, "Progressi: 5 giuste in UNA lezione non bastano");
        eq(st.lessonsWithOk, 1, "Progressi: una lezione");
        check(Progress.evaluate(res, true).passed, "Progressi: in verifica 5 su 5 bastano");
        res.add(new Progress.Result(t0 + 5 * h, true));
        st = Progress.evaluate(res, false);
        check(st.passed, "Progressi: giuste in due lezioni -> avanti");
        eq(st.decision, Progress.Decision.AVANTI, "Progressi: decisione AVANTI");
        List<Progress.Result> bad = new ArrayList<Progress.Result>();
        bad.add(new Progress.Result(t0, true));
        bad.add(new Progress.Result(t0 + 1000, false));
        bad.add(new Progress.Result(t0 + 2000, false));
        eq(Progress.evaluate(bad, false).decision, Progress.Decision.FERMATI, "Progressi: due errori di fila -> ci fermiamo");
        List<Progress.Result> mixed = new ArrayList<Progress.Result>();
        mixed.add(new Progress.Result(t0, true));
        mixed.add(new Progress.Result(t0 + 4 * h, false));
        mixed.add(new Progress.Result(t0 + 4 * h + 1, true));
        mixed.add(new Progress.Result(t0 + 4 * h + 2, true));
        mixed.add(new Progress.Result(t0 + 4 * h + 3, true));
        st = Progress.evaluate(mixed, false);
        check(st.passed, "Progressi: 4 su 5 in due lezioni -> avanti");
        List<Progress.Result> three = new ArrayList<Progress.Result>(mixed);
        three.add(new Progress.Result(t0 + 4 * h + 4, false));
        three.add(new Progress.Result(t0 + 4 * h + 5, false));
        st = Progress.evaluate(three, false);
        check(!st.passed, "Progressi: la finestra scorre (solo le ultime 5)");

        // --- Velocita' su un file grande (facoltativo) ---
        if (args.length > 1) {
            File big = new File(args[1]);
            long t = System.nanoTime();
            final int[] calls = {0};
            MkvReader.Result rb = MkvReader.read(source(big), new MkvReader.Progress() {
                public boolean onProgress(double f) { calls[0]++; return true; }
            });
            long msTaken = (System.nanoTime() - t) / 1000000;
            System.out.println("File grande: " + (big.length() >> 20) + " MB in " + msTaken + " ms, battute "
                + rb.cues.values().iterator().next().size() + ", avanzamento chiamato " + calls[0] + " volte");
        }

        System.out.println("Test superati: " + passes + ", falliti: " + fails);
        if (fails > 0) System.exit(1);
    }

    static String furi(String s, String r) {
        StringBuilder b = new StringBuilder();
        for (String[] p : JapaneseText.furigana(s, r)) b.append('[').append(p[0]).append(p[1] == null ? "" : "|" + p[1]).append(']');
        return b.toString();
    }

    // ---------- piccolo scrittore EBML per i casi che ffmpeg non produce ----------

    static byte[] el(int id, byte[]... children) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (byte[] c : children) body.write(c, 0, c.length);
        return el(id, body.toByteArray());
    }

    static byte[] el(int id, byte[] data) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        writeId(o, id);
        writeSize(o, data.length);
        o.write(data, 0, data.length);
        return o.toByteArray();
    }

    static byte[] uint(int id, long v) {
        int n = 1;
        while (n < 8 && (v >>> (8 * n)) != 0) n++;
        byte[] d = new byte[n];
        for (int i = 0; i < n; i++) d[n - 1 - i] = (byte) (v >>> (8 * i));
        return el(id, d);
    }

    static byte[] str(int id, String s) {
        try {
            return el(id, s.getBytes("UTF-8"));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    static void writeId(ByteArrayOutputStream o, int id) {
        if ((id & 0xFF000000) != 0) o.write(id >>> 24);
        if ((id & 0xFFFF0000) != 0) o.write((id >>> 16) & 0xFF);
        if ((id & 0xFFFFFF00) != 0) o.write((id >>> 8) & 0xFF);
        o.write(id & 0xFF);
    }

    static void writeSize(ByteArrayOutputStream o, long size) {
        // sempre 4 byte: 0x10 marcatore
        o.write(0x10 | (int) ((size >>> 24) & 0x0F));
        o.write((int) ((size >>> 16) & 0xFF));
        o.write((int) ((size >>> 8) & 0xFF));
        o.write((int) (size & 0xFF));
    }

    static byte[] block(int track, int rel, byte[] payload) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x80 | track);
        o.write((rel >> 8) & 0xFF);
        o.write(rel & 0xFF);
        o.write(0x00);
        o.write(payload, 0, payload.length);
        return o.toByteArray();
    }

    static byte[] zlib(byte[] in) {
        Deflater d = new Deflater();
        d.setInput(in);
        d.finish();
        byte[] buf = new byte[1024];
        int n = d.deflate(buf);
        d.end();
        return java.util.Arrays.copyOf(buf, n);
    }

    /** Un .mkv minimo: una traccia video finta e una di sottotitoli SRT compressa (algo 0) o con header stripping (3). */
    static byte[] buildMkv(int algo, byte[] stripped) throws Exception {
        byte[] t1 = "水をください。".getBytes("UTF-8");
        byte[] t2 = "お願いします。".getBytes("UTF-8");
        byte[] p1, p2;
        byte[] comp;
        if (algo == 0) {
            p1 = zlib(t1);
            p2 = zlib(t2);
            comp = el(MkvReader_CONTENT_COMPRESSION, uint(0x4254, 0));
        } else {
            p1 = java.util.Arrays.copyOfRange(t1, stripped.length, t1.length);
            p2 = t2; // non inizia coi byte tolti: il lettore li rimette comunque (come prevede la specifica)
            comp = el(MkvReader_CONTENT_COMPRESSION, uint(0x4254, 3), el(0x4255, stripped));
        }
        byte[] encodings = el(0x6D80, el(0x6240, uint(0x5033, 0), comp));
        byte[] video = el(0xAE, uint(0xD7, 2), uint(0x83, 1), str(0x86, "V_MPEG4/ISO/AVC"));
        byte[] subs = el(0xAE, uint(0xD7, 1), uint(0x83, 0x11), str(0x86, "S_TEXT/UTF8"), str(0x22B59C, "jpn"), encodings);
        byte[] tracks = el(0x1654AE6B, video, subs);
        byte[] dur = el(0x4489, new byte[] {0x46, 0x1C, 0x40, 0x00}); // 10000.0f
        byte[] info = el(0x1549A966, uint(0x2AD7B1, 1000000), dur);
        byte[] cluster = el(0x1F43B675,
            uint(0xE7, 5000),
            el(0xA3, block(2, 0, new byte[300])), // blocco video da saltare
            el(0xA0, el(0xA1, block(1, 1000, p1)), uint(0x9B, 1500)),
            el(0xA0, el(0xA1, block(1, 2500, p2)), uint(0x9B, 1500)));
        byte[] segment = el(0x18538067, info, tracks, cluster);
        byte[] header = el(0x1A45DFA3, str(0x4282, "matroska"));
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        all.write(header);
        all.write(segment);
        return all.toByteArray();
    }

    static final int MkvReader_CONTENT_COMPRESSION = 0x5034;
}
