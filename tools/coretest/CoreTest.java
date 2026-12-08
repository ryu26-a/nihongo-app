import app.nihongo.core.Cue;
import app.nihongo.core.JapaneseText;
import app.nihongo.core.KanjiBase;
import app.nihongo.core.KanjiCard;
import app.nihongo.core.KanjiCount;
import app.nihongo.core.KanjiData;
import app.nihongo.core.KanjiQuiz;
import app.nihongo.core.KanjiSrs;
import app.nihongo.core.Lezioni;
import app.nihongo.core.MkvReader;
import app.nihongo.core.Progress;
import app.nihongo.core.RapportoAsr;
import app.nihongo.core.Ricampionatore;
import app.nihongo.core.Romaji;
import app.nihongo.core.SottotitoliAudio;
import app.nihongo.core.SubtitleParser;
import app.nihongo.core.SubtitlePick;
import app.nihongo.core.TagliAudio;
import app.nihongo.core.TextDecoder;
import app.nihongo.core.VoceMicrofono;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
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

        kanji(new File("app/src/main/assets/kanji"));
        sottotitoliDaAudio();
        rapportoAsr();
        lezioni();
        voceMicrofono();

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

    // ---------- sottotitoli dall'audio: post-processing, ricampionamento, tagli ----------

    static SottotitoliAudio.Segmento seg(long a, long b, String t) {
        return new SottotitoliAudio.Segmento(a, b, 0.9f, t);
    }

    static SottotitoliAudio.Voce voce(long a, long b) {
        return new SottotitoliAudio.Voce(a, b);
    }

    static void voceMicrofono() {
        String tsv = "# audio_s=6.2 totale_ms=2310 vad_ms=40 lingua_ms=1100 testo_ms=1170 passate=4 detti=2\n"
            + "D\t500\t2900\tit\t0.982\t0.871\t Allora, provo a dirlo.\n"
            + "D\t3600\t5800\tja\t0.640\t0.702\tおはようございます。\n";
        VoceMicrofono.Risultato r = VoceMicrofono.leggi(tsv);
        eq(r.detti.size(), 2, "microfono: due tratti");
        eq(r.testo(), "Allora, provo a dirlo. おはようございます。", "microfono: testo in fila, spazi ai bordi tolti");
        eq(r.lingue().toString(), "[it, ja]", "microfono: lingue nell'ordine");
        eq(r.ms(), 2310L, "microfono: millisecondi dalle misure");
        eq(r.detti.get(1).t0, 3600L, "microfono: tempi");
        check(Math.abs(r.detti.get(0).sicura - 0.982f) < 1e-6, "microfono: sicurezza sulla lingua");
        check(r.misure.startsWith("audio_s=6.2"), "microfono: misure");

        r = VoceMicrofono.leggi("# audio_s=3.0 totale_ms=900 passate=2 detti=1\nD\t0\t2000\tit\t0.9\t0.4\tSottotitoli creati dalla comunità Amara.org\n");
        eq(r.detti.size(), 0, "microfono: frase inventata in italiano tolta");
        eq(r.testo(), "", "microfono: niente testo");
        r = VoceMicrofono.leggi("D\t0\t2000\tja\t0.9\t0.4\tご視聴ありがとうございました\nD\t0\t2000\tit\t0.9\t0.4\tGrazie per la visione!\n");
        eq(r.detti.size(), 0, "microfono: frasi inventate tolte (giapponese e italiano)");
        r = VoceMicrofono.leggi("D\t0\t2000\tja\t0.9\t0.4\tはいはいはいはいはいはいはい\n");
        eq(r.testo(), "はいはい", "microfono: ripetizioni a raffica ridotte");
        r = VoceMicrofono.leggi("D\tx\t2000\tja\t0.9\t0.4\tはい\nD\t0\t2000\tja\nD\t0\t900\tJA\t0.9\t0.4\t はい。 \n");
        eq(r.detti.size(), 1, "microfono: righe rovinate saltate");
        eq(r.detti.get(0).lingua, "ja", "microfono: lingua in minuscolo");
        eq(r.testo(), "はい。", "microfono: testo pulito");
        eq(VoceMicrofono.leggi(null).detti.size(), 0, "microfono: null");
        eq(VoceMicrofono.leggi("").ms(), -1L, "microfono: senza misure");
        // letture nelle altre lingue: solo quelle da mostrare (scelta incerta) entrano nell'alternativa
        r = VoceMicrofono.leggi("# audio_s=9.0 totale_ms=1800 passate=2 tratti=2\n"
            + "D\t300\t2500\tit\t0.700\t0.610\tScusa, non ricordo come continua.\n"
            + "A\t300\t2500\tja\t0.300\t0.580\t1\tすみません。すくさ、何を記憶していないのか。\n"
            + "D\t5000\t7000\tit\t0.990\t0.900\tVa bene.\n"
            + "A\t5000\t7000\tja\t0.010\t0.400\t0\tバベネ\n");
        eq(r.detti.size(), 2, "microfono: due tratti scelti");
        eq(r.altre.size(), 1, "microfono: solo l'altra lettura da mostrare");
        eq(r.testo(), "Scusa, non ricordo come continua. Va bene.", "microfono: testo scelto");
        eq(r.alternativa(), "すみません。すくさ、何を記憶していないのか。 Va bene.", "microfono: alternativa (tratto incerto cambiato)");
        r = VoceMicrofono.leggi("D\t0\t900\tja\t0.95\t0.8\tはい\nA\t0\t900\tit\t0.05\t0.2\t0\tHai\n");
        eq(r.alternativa(), "", "microfono: scelta sicura, niente alternativa");
        r = VoceMicrofono.leggi("D\t0\t900\tja\t0.6\t0.5\tはい\nA\t0\t900\tit\t0.4\t0.3\t1\tGrazie per la visione\n");
        eq(r.alternativa(), "", "microfono: alternativa inventata scartata");
        r = VoceMicrofono.leggi("A\t0\t900\tit\t0.4\t0.3\t1\n");
        eq(r.altre.size(), 0, "microfono: riga A rovinata saltata");
        check(!VoceMicrofono.inventata("Cosa dicono i sottotitoli?"), "microfono: 'sottotitoli' da solo non e' inventato");
        check(!VoceMicrofono.inventata("Grazie per l'aiuto"), "microfono: un grazie vero resta");
    }

    static void rapportoAsr() {
        java.util.Map<String, Double> m = RapportoAsr.numeri(" audio_s=60.3 totale_ms=48512 encoder_ms=47100 rotto=x =3 passate=6 ");
        eq(m.get("audio_s"), 60.3, "rapporto: audio_s");
        eq(m.get("passate"), 6.0, "rapporto: passate");
        check(!m.containsKey("rotto"), "rapporto: parte rovinata saltata");
        eq(m.size(), 4, "rapporto: quattro numeri");
        eq(RapportoAsr.numeri(null).size(), 0, "rapporto: null");
        eq(RapportoAsr.tempo(8149), "8,1 s", "rapporto: secondi con la virgola");
        eq(RapportoAsr.tempo(53200), "53,2 s", "rapporto: sotto il minuto");
        eq(RapportoAsr.tempo(59990), "1 min 00 s", "rapporto: 59,99 s non diventa 60,0 s");
        eq(RapportoAsr.tempo(332000), "5 min 32 s", "rapporto: minuti e secondi");
        eq(RapportoAsr.tempo(3725000), "1 h 02 min", "rapporto: ore");
        eq(RapportoAsr.tempo(-1), "?", "rapporto: tempo sconosciuto");
        eq(RapportoAsr.calore(0), "nessuno", "rapporto: calore 0");
        eq(RapportoAsr.calore(3), "forte", "rapporto: calore 3");
        eq(RapportoAsr.calore(-1), "?", "rapporto: calore sconosciuto");
        eq(RapportoAsr.ambiente(36.5f, 1, 0.712f), "36,5 °C, calore leggero, margine 0,71", "rapporto: ambiente completo");
        eq(RapportoAsr.ambiente(Float.NaN, 0, Float.NaN), "calore nessuno", "rapporto: ambiente senza numeri");
        eq(RapportoAsr.pezzo(2, 6, 240.2, 332000, "audio_s=240.2 totale_ms=331900 encoder_ms=323800 decoder_ms=8100 passate=41 segmenti=40 voci=95"),
            "2/6 · audio 240 s · 41 passate in 5 min 32 s · 8,1 s a passata (encoder 7,9 s)", "rapporto: riga del pezzo");
        eq(RapportoAsr.pezzo(1, 1, 3.0, 900, "audio_s=3.0 passate=1"), "1/1 · audio 3 s · 1 passata in 0,9 s · 0,9 s a passata",
            "rapporto: una passata, senza encoder");
        eq(RapportoAsr.pezzo(1, 1, 5.0, 300, ""), "1/1 · audio 5 s · 0 passate in 0,3 s", "rapporto: nessuna passata");
        String reg = "whisper_init_from_file_with_params_no_state: loading model from 'vecchio'\n"
            + "whisper_model_load: type          = 4 (medium)\n"
            + "whisper_vad_init_from_file_with_params: loading VAD model from 'vad'\n"
            + "whisper_init_from_file_with_params_no_state: loading model from 'nuovo'\n"
            + "whisper_init_with_params_no_state: flash attn = 1\n"
            + "whisper_model_load: ftype         = 7\n"
            + "whisper_model_load: type          = 5 (large v3)\n"
            + "whisper_model_load:   CPU_REPACK total size =   650.00 MB\n"
            + "whisper_model_load:          CPU total size =   168.30 MB\n"
            + "whisper_model_load: model size    =  818.30 MB\n"
            + "whisper_init_state: compute buffer (encode) =   85.80 MB\n";
        String car = RapportoAsr.caricamento(reg, 20);
        check(car.startsWith("whisper_init_with_params_no_state: flash attn = 1\n"), "rapporto: caricamento dall'ultimo modello");
        check(car.contains("type          = 5 (large v3)") && !car.contains("medium"), "rapporto: tipo del modello nuovo");
        check(car.contains("CPU_REPACK total size") && car.contains("model size") && car.contains("compute buffer (encode)"),
            "rapporto: pesi riordinati, memoria");
        check(!car.contains("ftype"), "rapporto: ftype non serve");
        eq(RapportoAsr.caricamento(reg, 2).split("\n").length, 2, "rapporto: al massimo n righe");
        eq(RapportoAsr.caricamento(null, 5), "", "rapporto: registro vuoto");
        java.util.List<Cue> uno = java.util.Arrays.asList(new Cue(1000, 2500, "おはよう。"), new Cue(3000, 4200, "今日は早いね。"));
        java.util.List<Cue> due = java.util.Arrays.asList(new Cue(1000, 2500, "おはよう。"), new Cue(3000, 4200, "今日は早いね。", "stile"));
        check(SottotitoliAudio.stesse(uno, due), "rigenerati: battute uguali (lo stile non conta)");
        check(!SottotitoliAudio.stesse(uno, java.util.Arrays.asList(new Cue(1000, 2500, "おはよう。"), new Cue(3000, 4300, "今日は早いね。"))),
            "rigenerati: tempi diversi");
        check(!SottotitoliAudio.stesse(uno, java.util.Arrays.asList(new Cue(1000, 2500, "おはよう。"), new Cue(3000, 4200, "今日は速いね。"))),
            "rigenerati: testo diverso");
        check(!SottotitoliAudio.stesse(uno, uno.subList(0, 1)), "rigenerati: numero diverso");
        check(!SottotitoliAudio.stesse(new java.util.ArrayList<Cue>(), uno), "rigenerati: prima non c'erano");
        check(!SottotitoliAudio.stesse(null, uno), "rigenerati: null");
    }

    static void lezioni() {
        java.util.Set<String> ids = new java.util.HashSet<String>();
        int ultimaTappa = -1;
        for (Lezioni.Lezione l : Lezioni.TUTTE) {
            check(ids.add(l.id), "lezioni: id unico " + l.id);
            int t = app.nihongo.core.Curriculum.indexOf(l.tappa);
            check(t >= 0, "lezioni: tappa esistente per " + l.id);
            check(t >= ultimaTappa, "lezioni: in ordine di tappa " + l.id);
            ultimaTappa = Math.max(ultimaTappa, t);
            check(!l.titolo.trim().isEmpty(), "lezioni: titolo " + l.id);
            check(l.punti.size() >= 3 && l.punti.size() <= 5, "lezioni: 3-5 punti " + l.id);
            for (String p : l.punti) {
                check(p.trim().length() > 10, "lezioni: punto non vuoto " + l.id);
                int aperte = 0;
                boolean ok = true;
                for (char c : p.toCharArray()) {
                    if (c == '（') aperte++;
                    if (c == '）') { aperte--; if (aperte < 0) ok = false; }
                }
                check(ok && aperte == 0, "lezioni: parentesi delle letture chiuse in " + l.id + ": " + p);
            }
        }
        for (app.nihongo.core.Curriculum.Tappa t : app.nihongo.core.Curriculum.TAPPE) {
            check(!Lezioni.diTappa(t.id).isEmpty(), "lezioni: ogni tappa ha almeno una lezione (" + t.id + ")");
        }
        check(Lezioni.TUTTE.size() >= 36, "lezioni: programma completo");
        eq(Lezioni.byId("presentarsi1").tappa, "presentarsi", "lezioni: byId");
        eq(Lezioni.indexOf("kana1"), 0, "lezioni: prima lezione");
        eq(Lezioni.indexOf("non-esiste"), -1, "lezioni: id sconosciuto");
        check(Lezioni.byId(null) == null, "lezioni: byId null");
        eq(Lezioni.diTappa("kana").size(), 4, "lezioni: quattro lezioni sui kana");
    }

    static void sottotitoliDaAudio() {
        // pulizia del testo
        eq(SottotitoliAudio.pulisci("  、今日は  いい天気だね。 "), "今日は いい天気だね。", "ASR: spazi e punteggiatura in testa");
        eq(SottotitoliAudio.pulisci("��おはよう"), "おはよう", "ASR: caratteri rotti tolti");
        eq(SottotitoliAudio.pulisci("…！？"), "", "ASR: solo punteggiatura = niente");
        eq(SottotitoliAudio.pulisci(null), "", "ASR: null");
        eq(SottotitoliAudio.senzaRipetizioni("ありがとうありがとうありがとうありがとうありがとう"), "ありがとうありがとう",
            "ASR: giro di ripetizioni ridotto a due");
        eq(SottotitoliAudio.senzaRipetizioni("あああああああ！"), "ああ！", "ASR: ripetizione di un carattere");
        eq(SottotitoliAudio.senzaRipetizioni("はいはい、わかった"), "はいはい、わかった", "ASR: due ripetizioni restano");
        check(SottotitoliAudio.inventata("ご視聴ありがとうございました。"), "ASR: frase inventata classica");
        check(SottotitoliAudio.inventata("字幕作成: 誰か"), "ASR: crediti dei sottotitoli");
        check(!SottotitoliAudio.inventata("ありがとうございました。"), "ASR: ringraziamento vero resta");

        // lettura delle righe del trascrittore
        SottotitoliAudio.Risultato r = SottotitoliAudio.leggi(
            "# audio_s=10.0 passate=1\nS\t1000\t2500\t0.912\tおはよう。\nV\t1100\t2300\nS\trotto\nV\t3000\t3500\n");
        eq(r.segmenti.size(), 1, "ASR leggi: un segmento");
        eq(r.voci.size(), 2, "ASR leggi: due tratti di parlato");
        eq(r.segmenti.get(0).testo, "おはよう。", "ASR leggi: testo");
        eq(r.misure, "audio_s=10.0 passate=1", "ASR leggi: misure");

        // tempi agganciati al parlato: il modello sbaglia di qualche centinaio di ms, il VAD no
        List<SottotitoliAudio.Segmento> segs = new ArrayList<SottotitoliAudio.Segmento>();
        segs.add(seg(800, 3600, "おはよう。"));
        segs.add(seg(3600, 7400, "今日は早いね。"));
        segs.add(seg(20000, 22000, "ご視聴ありがとうございました"));
        segs.add(seg(30000, 31000, "誰もいない"));    // nessun parlato li': inventato
        List<SottotitoliAudio.Voce> voci = new ArrayList<SottotitoliAudio.Voce>();
        voci.add(voce(1200, 3000));
        voci.add(voce(4000, 6800));
        List<Cue> c = SottotitoliAudio.costruisci(segs, voci, 0);
        eq(c.size(), 2, "ASR: frasi inventate e testo nel silenzio tolti");
        eq(c.get(0).text, "おはよう。", "ASR: prima battuta");
        eq(c.get(0).start, 1200 - 120L, "ASR: inizio agganciato alla voce (meno l'anticipo)");
        eq(c.get(0).end, 3000 + 300L, "ASR: fine agganciata alla voce (piu' la coda)");
        eq(c.get(1).start, 4000 - 120L, "ASR: seconda battuta agganciata");
        // spostamento del pezzo
        List<Cue> sp = SottotitoliAudio.costruisci(segs, voci, 60000);
        eq(sp.get(0).start, 61080L, "ASR: spostamento del pezzo");

        // battuta lunga spezzata alle fini di frase, tempi dentro il parlato
        segs.clear();
        voci.clear();
        segs.add(seg(0, 12000, "今日は朝から雨が降っていて、駅まで歩くのが大変だった。でも電車は空いていたから、座って本を読めたよ。"));
        voci.add(voce(200, 5600));
        voci.add(voce(6200, 11800));
        c = SottotitoliAudio.costruisci(segs, voci, 0);
        check(c.size() >= 2, "ASR: battuta lunga spezzata (" + c.size() + ")");
        check(c.get(0).text.endsWith("。"), "ASR: taglio a fine frase (" + c.get(0).text + ")");
        boolean ordinate = true;
        for (int i = 1; i < c.size(); i++) if (c.get(i).start < c.get(i - 1).end) ordinate = false;
        check(ordinate, "ASR: battute spezzate senza sovrapposizioni");
        check(Math.abs(c.get(0).end - 300 - 5600) <= 700, "ASR: il taglio cade nella pausa del parlato (" + c.get(0).end + ")");

        // niente sovrapposizioni e durata minima leggibile
        segs.clear();
        voci.clear();
        segs.add(seg(1000, 1200, "えっ"));
        segs.add(seg(1300, 2500, "本当に？"));
        c = SottotitoliAudio.costruisci(segs, voci, 0);
        eq(c.size(), 2, "ASR: due battute vicine");
        check(c.get(0).end <= c.get(1).start, "ASR: la prima finisce prima della seconda");
        check(c.get(0).end - c.get(0).start >= 300, "ASR: durata minima");
        // stesso testo ripetuto al bordo di due finestre: una battuta sola
        segs.clear();
        segs.add(seg(1000, 2000, "行こう！"));
        segs.add(seg(2100, 2600, "行こう！"));
        c = SottotitoliAudio.costruisci(segs, voci, 0);
        eq(c.size(), 1, "ASR: doppione unito");

        // un gruppo di tre battute ascoltato in una volta: i tagli vanno nelle pause del parlato
        segs.clear();
        voci.clear();
        segs.add(seg(4300, 12600, "駅で友達と待ち合わせなの。どこに行くの?新宿で映画を観て、それから買い物。"));
        voci.add(voce(4300, 6800));     // 駅で友達と待ち合わせなの
        voci.add(voce(7600, 8400));     // どこに行くの
        voci.add(voce(9600, 12600));    // 新宿で映画を観て、それから買い物
        c = SottotitoliAudio.costruisci(segs, voci, 0);
        eq(c.size(), 3, "ASR gruppo: tre battute");
        eq(c.get(0).text, "駅で友達と待ち合わせなの。", "ASR gruppo: prima battuta");
        eq(c.get(1).text, "どこに行くの?", "ASR gruppo: seconda battuta");
        eq(c.get(2).text, "新宿で映画を観て、それから買い物。", "ASR gruppo: la virgola dentro un tratto non taglia");
        eq(c.get(1).start, 7600 - 120L, "ASR gruppo: la seconda comincia con la sua voce");
        eq(c.get(2).start, 9600 - 120L, "ASR gruppo: la terza comincia con la sua voce");
        check(c.get(0).end <= 7600, "ASR gruppo: la prima finisce prima della seconda voce (" + c.get(0).end + ")");
        // due tratti separati solo da una virgola: si taglia se la pausa e' lunga, non se e' un respiro
        segs.clear();
        voci.clear();
        segs.add(seg(1200, 3300, "おはよう、今日は早いね"));
        voci.add(voce(1200, 1900));
        voci.add(voce(2500, 3300));
        c = SottotitoliAudio.costruisci(segs, voci, 0);
        eq(c.size(), 2, "ASR gruppo: virgola con pausa lunga = taglio");
        eq(c.get(0).text, "おはよう、", "ASR gruppo: parte prima della virgola");
        voci.clear();
        voci.add(voce(1200, 1900));
        voci.add(voce(2200, 3300));
        c = SottotitoliAudio.costruisci(segs, voci, 0);
        eq(c.size(), 1, "ASR gruppo: virgola con un respiro = stessa battuta");
        voci.clear();
        voci.add(voce(1200, 1900));
        voci.add(voce(2500, 3100));
        // senza punteggiatura non si inventano tagli
        segs.clear();
        segs.add(seg(1200, 3100, "おはよう今日は早いね"));
        // (le cifre pesano come le parole dette: 7時 dura come しちじ)
        c = SottotitoliAudio.costruisci(segs, voci, 0);
        eq(c.size(), 1, "ASR gruppo: senza punteggiatura una battuta sola");
        // una virgola lontana dalla pausa non taglia (resta la fine di frase giusta)
        segs.clear();
        voci.clear();
        segs.add(seg(0, 6000, "ありがとう、本当に助かった。また明日ね。"));
        voci.add(voce(0, 3400));        // ありがとう、本当に助かった
        voci.add(voce(4000, 6000));     // また明日ね
        c = SottotitoliAudio.costruisci(segs, voci, 0);
        eq(c.size(), 2, "ASR gruppo: due battute");
        eq(c.get(0).text, "ありがとう、本当に助かった。", "ASR gruppo: taglio alla fine di frase, non alla virgola");

        // pezzi d'episodio uniti: in ordine, senza sovrapposizioni al bordo
        List<List<Cue>> pezzi = new ArrayList<List<Cue>>();
        pezzi.add(Arrays.asList(new Cue(1000, 2000, "a"), new Cue(239000, 240300, "b")));
        pezzi.add(Arrays.asList(new Cue(240100, 242000, "c")));
        List<Cue> uniti = SottotitoliAudio.unisciPezzi(pezzi);
        eq(uniti.size(), 3, "ASR pezzi: tre battute");
        eq(uniti.get(1).end, 240060L, "ASR pezzi: la battuta al bordo finisce prima della successiva");
        eq(uniti.get(2).text, "c", "ASR pezzi: ordine");

        // ricampionamento 48 kHz -> 16 kHz: un la a 440 Hz resta 440 Hz, un 10 kHz sparisce (niente aliasing)
        eq(ricampiona(48000, 16000, 440, 48000).length, 16000, "Ricampionatore: 1 s a 48 kHz = 16000 campioni");
        float[] la = ricampiona(48000, 16000, 440, 48000);
        check(Math.abs(attraversamenti(la, 2000, 14000) / 2.0 / 0.75 - 440) < 3, "Ricampionatore: frequenza conservata");
        check(Math.abs(picco(la, 2000, 14000) - 0.5) < 0.02, "Ricampionatore: ampiezza conservata (" + picco(la, 2000, 14000) + ")");
        float[] alto = ricampiona(48000, 16000, 10000, 48000);
        check(picco(alto, 2000, 14000) < 0.005, "Ricampionatore: 10 kHz filtrato (" + picco(alto, 2000, 14000) + ")");
        float[] cd = ricampiona(44100, 16000, 1000, 44100 * 2);
        check(Math.abs(cd.length - 32000) <= 1, "Ricampionatore: 44.1 kHz -> 16 kHz, lunghezza (" + cd.length + ")");
        check(Math.abs(attraversamenti(cd, 4000, 28000) / 2.0 / 1.5 - 1000) < 5, "Ricampionatore: 44.1 kHz frequenza conservata");
        eq(ricampiona(16000, 16000, 440, 16000).length, 16000, "Ricampionatore: stessa frequenza");
        check(Math.abs(attraversamenti(ricampiona(8000, 16000, 440, 8000), 2000, 14000) / 2.0 / 0.75 - 440) < 3,
            "Ricampionatore: 8 kHz -> 16 kHz");

        // tagli nei silenzi
        float[] en = new float[3600];
        Arrays.fill(en, 0.3f);
        for (int i = 1180; i < 1190; i++) en[i] = 0.001f;   // pausa vicino al taglio ideale (1200)
        for (int i = 2450; i < 2460; i++) en[i] = 0.001f;   // pausa vicino al secondo (2400)
        int[] t = TagliAudio.tagli(en, 1200, 200, 5);
        eq(t.length, 2, "Tagli: due tagli in 3600 finestre");
        check(t.length == 2 && t[0] >= 1180 && t[0] < 1190, "Tagli: il primo nella pausa (" + (t.length > 0 ? t[0] : -1) + ")");
        check(t.length == 2 && t[1] >= 2450 && t[1] < 2460, "Tagli: il secondo nella pausa (" + (t.length > 1 ? t[1] : -1) + ")");
        eq(TagliAudio.tagli(Arrays.copyOf(en, 2000), 1200, 200, 5).length, 1, "Tagli: 2000 finestre, un taglio");
        eq(TagliAudio.tagli(Arrays.copyOf(en, 1700), 1200, 200, 5).length, 0, "Tagli: un ultimo pezzo corto non si fa");
        int[] t2 = TagliAudio.tagli(new float[100], 1200, 200, 5);
        eq(t2.length, 0, "Tagli: audio corto, nessun taglio");
    }

    /** Un seno di [hz] lungo n campioni a [da] Hz, ricampionato a [a] Hz passando blocchi di 1000 campioni. */
    static float[] ricampiona(int da, int a, double hz, int n) {
        Ricampionatore r = new Ricampionatore(da, a);
        float[] in = new float[n];
        for (int i = 0; i < n; i++) in[i] = (float) (0.5 * Math.sin(2 * Math.PI * hz * i / da));
        float[] out = new float[r.massimoUscita(n) + r.massimoUscita(0)];
        float[] blocco = new float[r.massimoUscita(1000)];
        int k = 0;
        for (int i = 0; i < n; i += 1000) {
            int m = r.aggiungi(in, i, Math.min(1000, n - i), blocco);
            System.arraycopy(blocco, 0, out, k, m);
            k += m;
        }
        float[] coda = new float[r.massimoUscita(0)];
        int m = r.fine(coda);
        System.arraycopy(coda, 0, out, k, m);
        k += m;
        return Arrays.copyOf(out, k);
    }

    static int attraversamenti(float[] x, int da, int a) {
        int n = 0;
        for (int i = da + 1; i < a; i++) if ((x[i - 1] < 0) != (x[i] < 0)) n++;
        return n;
    }

    static double picco(float[] x, int da, int a) {
        double m = 0;
        for (int i = da; i < a; i++) m = Math.max(m, Math.abs(x[i]));
        return m;
    }

    // ---------- kanji: dati, ripasso dilazionato, domande, frequenze, romaji ----------

    static void kanji(File dir) throws IOException {
        String pratici = new String(Files.readAllBytes(new File(dir, "pratici.tsv").toPath()), "UTF-8");
        String cartelli = new String(Files.readAllBytes(new File(dir, "cartelli.tsv").toPath()), "UTF-8");
        KanjiData d = KanjiData.parse(pratici, cartelli);
        eq(d.gruppi.size(), 8, "Kanji: 8 gruppi");
        eq(d.inOrdine().size(), 120, "Kanji: 120 pratici");
        eq(d.gruppi.get(0).id, "cartelli", "Kanji: si parte dai cartelli");
        eq(d.inOrdine().get(0).kanji, "入", "Kanji: il primo e' 入");
        Set<String> visti = new HashSet<String>();
        for (KanjiCard c : d.inOrdine()) {
            check(visti.add(c.kanji), "Kanji: nessun doppione (" + c.kanji + ")");
            check(!c.significato.isEmpty() && !c.trucco.isEmpty(), "Kanji: significato e trucco (" + c.kanji + ")");
            check(!(c.on.isEmpty() && c.kun.isEmpty()), "Kanji: almeno una lettura (" + c.kanji + ")");
            check(c.parole.size() >= 2, "Kanji: almeno due parole (" + c.kanji + ")");
            for (KanjiCard.Parola w : c.parole) {
                check(w.jp.contains(c.kanji), "Kanji: la parola contiene il kanji (" + w.jp + ")");
                check(!w.lettura.isEmpty() && !JapaneseText.hasKanji(w.lettura), "Kanji: lettura in kana (" + w.jp + ")");
            }
        }
        KanjiCard eki = d.scheda("駅");
        eq(eki.significato, "stazione", "Kanji: 駅 = stazione");
        eq(eki.onDaVedere(), "エキ", "Kanji: 駅 si legge エキ");
        check(eki.kun.isEmpty(), "Kanji: 駅 non ha letture kun");
        eq(eki.parole.get(1).jp, "駅前", "Kanji: seconda parola di 駅");
        eq(eki.parti, "馬 cavallo · 尺 misura, tratto", "Kanji: pezzi di 駅");
        eq(eki.gruppo, "stazione", "Kanji: gruppo di 駅");
        eq(d.scheda("食").letturaBreve(), "ショク / た(べる)", "Kanji: lettura breve di 食");
        eq(KanjiCard.kunDaVedere("あたら.しい"), "あたら(しい)", "Kanji: okurigana tra parentesi");
        eq(d.cartelli.size(), 51, "Cartelli: 51");
        eq(d.cartello("出口").contrario, "入口", "Cartelli: il contrario di 出口");
        eq(d.cartello("出口").dove, "in una stazione", "Cartelli: dove sta 出口");
        check(d.cartelliCon("口").size() >= 6, "Cartelli: quelli con 口");
        check(d.cartelliCon("父").isEmpty(), "Cartelli: nessuno con 父");

        // tutti i jōyō: i 120 pratici in testa, poi i 2016 del dizionario per frequenza
        String joyo = new String(Files.readAllBytes(new File(dir, "joyo.tsv").toPath()), "UTF-8");
        KanjiData dj = KanjiData.parse(pratici, cartelli, joyo);
        eq(dj.totale(), 2136, "Jōyō: 2136 in tutto");
        eq(dj.gruppi.size(), 16, "Jōyō: 8 gruppi pratici + 8 jōyō");
        eq(dj.ordine().get(0), "入", "Jōyō: si parte dai pratici");
        eq(dj.ordine().get(120), "国", "Jōyō: dopo i pratici il piu' frequente");
        eq(new HashSet<String>(dj.ordine()).size(), 2136, "Jōyō: nessun doppione");
        check(dj.base("駅") == null && dj.scheda("駅") != null, "Jōyō: i pratici hanno la scheda, non la base");
        KanjiBase kb = dj.base("本");
        check(kb != null && kb.on.contains("ホン"), "Jōyō: 本 si legge ホン");
        eq(dj.gruppoDi("本").id, "joyo1", "Jōyō: 本 nel primo gruppo");
        eq(dj.gruppoDi("駅").id, "stazione", "Jōyō: 駅 resta nei pratici");
        boolean ho = false;
        for (KanjiCard.Parola w : kb.candidati) if (w.jp.equals("本") && w.lettura.equals("ほん")) ho = true;
        check(ho, "Jōyō: tra le parole di 本 c'e' ほん (libro)");
        int senzaParole = 0;
        int prima = 0;
        for (String k : dj.ordine()) {
            KanjiBase b = dj.base(k);
            if (b == null) continue;
            check(!(b.on.isEmpty() && b.kun.isEmpty()), "Jōyō: letture di " + k);
            check(!b.significatiEn.isEmpty(), "Jōyō: significato di " + k);
            if (b.candidati.isEmpty()) senzaParole++;
            for (KanjiCard.Parola w : b.candidati) {
                check(w.jp.contains(k), "Jōyō: la parola " + w.jp + " contiene " + k);
                check(!JapaneseText.hasKanji(w.lettura), "Jōyō: lettura in kana di " + w.jp);
            }
            if (b.frequenza > 0) {
                check(b.frequenza >= prima, "Jōyō: ordine di frequenza (" + k + ")");
                prima = b.frequenza;
            }
            check(dj.gruppoDi(k) != null && dj.gruppoDi(k).elenco.contains(k), "Jōyō: gruppo di " + k);
        }
        eq(senzaParole, 0, "Jōyō: tutti hanno parole d'esempio");

        // romaji
        eq(Romaji.daKana("エキ"), "eki", "Romaji: エキ");
        eq(Romaji.daKana("がっこう"), "gakkou", "Romaji: raddoppio");
        eq(Romaji.daKana("きゃく"), "kyaku", "Romaji: kya");
        eq(Romaji.daKana("まっちゃ"), "matcha", "Romaji: tch");
        eq(Romaji.daKana("ラーメン"), "raamen", "Romaji: vocale lunga");
        eq(Romaji.daKana("た.べる"), "taberu", "Romaji: punto delle letture kun");
        eq(Romaji.daKana("ジュゼッペ"), "juzeppe", "Romaji: ジュゼッペ");
        eq(Romaji.daKana("ちゅうしゃじょう"), "chuushajou", "Romaji: chu sha jo");

        // ripasso dilazionato (orari di Roma)
        ZoneId roma = ZoneId.of("Europe/Rome");
        long sera = ZonedDateTime.of(2026, 12, 6, 22, 0, 0, 0, roma).toInstant().toEpochMilli();
        long domani4 = ZonedDateTime.of(2026, 12, 7, 4, 0, 0, 0, roma).toInstant().toEpochMilli();
        KanjiSrs.Stato s0 = KanjiSrs.nuovo(sera);
        check(KanjiSrs.daRipassare(s0, sera), "Ripasso: appena presentato si fa subito");
        eq(KanjiSrs.etichetta(null), "nuovo", "Ripasso: mai visto = nuovo");
        eq(KanjiSrs.etichetta(s0), "ripasso", "Ripasso: presentato = in ripasso");
        KanjiSrs.Stato s1 = KanjiSrs.risposta(s0, true, sera, roma);
        eq(s1.livello, 1, "Ripasso: giusta -> livello 1");
        eq(s1.prossimo, domani4, "Ripasso: domani dalle 4");
        eq(KanjiSrs.giorniAlRipasso(s1, sera, roma), 1, "Ripasso: fra 1 giorno");
        long notte = ZonedDateTime.of(2026, 12, 7, 2, 0, 0, 0, roma).toInstant().toEpochMilli();
        eq(KanjiSrs.risposta(s0, true, notte, roma).prossimo, domani4, "Ripasso: alle 2 di notte e' ancora ieri");
        KanjiSrs.Stato s2 = KanjiSrs.risposta(s1, true, domani4, roma);
        eq(s2.livello, 2, "Ripasso: livello 2");
        eq(s2.prossimo, ZonedDateTime.of(2026, 12, 10, 4, 0, 0, 0, roma).toInstant().toEpochMilli(), "Ripasso: fra 3 giorni");
        KanjiSrs.Stato sb = KanjiSrs.risposta(s2, false, domani4, roma);
        eq(sb.livello, 1, "Ripasso: sbagliata a livello 2 -> 1");
        eq(sb.prossimo, domani4 + KanjiSrs.RIPROVA_MS, "Ripasso: sbagliata -> fra 10 minuti");
        eq(sb.sbagliate, 1, "Ripasso: conta le sbagliate");
        KanjiSrs.Stato s5 = new KanjiSrs.Stato(5, sera, 9, 0, sera);
        eq(KanjiSrs.risposta(s5, false, sera, roma).livello, 3, "Ripasso: da 5 sbagliando si scende a 3");
        eq(KanjiSrs.risposta(new KanjiSrs.Stato(6, sera, 9, 0, sera), true, sera, roma).livello, 6, "Ripasso: massimo 6");
        KanjiSrs.Stato lsg = KanjiSrs.loSoGia(null, sera, roma);
        eq(KanjiSrs.etichetta(lsg), "imparato", "Ripasso: lo so gia' = imparato");
        eq(KanjiSrs.giorniAlRipasso(lsg, sera, roma), 7, "Ripasso: lo so gia' -> fra una settimana");
        Map<String, KanjiSrs.Stato> stati = new HashMap<String, KanjiSrs.Stato>();
        stati.put("A", new KanjiSrs.Stato(1, sera - 1000, 1, 0, 0));
        stati.put("B", new KanjiSrs.Stato(1, sera - 5000, 1, 0, 0));
        stati.put("C", new KanjiSrs.Stato(1, sera + 5000, 1, 0, 0));
        eq(KanjiSrs.daFare(stati, sera), Arrays.asList("B", "A"), "Ripasso: da fare, prima i piu' vecchi");

        // domande
        List<KanjiCard> pool = d.inOrdine();
        Random rnd = new Random(7);
        int domande = 0;
        for (KanjiCard c : pool) {
            for (KanjiQuiz.Tipo t : KanjiQuiz.tipi(c, d)) {
                for (int k = 0; k < 3; k++) {
                    KanjiQuiz.Domanda q = KanjiQuiz.crea(c, t, pool, d, rnd);
                    domande++;
                    String cosa = "Domanda " + t + " su " + c.kanji;
                    eq(q.tipo, t, cosa + ": tipo");
                    eq(q.opzioni.size(), 4, cosa + ": 4 risposte");
                    eq(new HashSet<String>(q.opzioni).size(), q.opzioni.size(), cosa + ": risposte diverse");
                    check(q.giusta >= 0 && q.giusta < q.opzioni.size(), cosa + ": indice della giusta");
                    String g = q.opzioni.get(q.giusta);
                    if (t == KanjiQuiz.Tipo.SIGNIFICATO) eq(g, c.significato, cosa + ": giusta");
                    if (t == KanjiQuiz.Tipo.QUALE_KANJI) eq(g, c.kanji, cosa + ": giusta");
                    if (t == KanjiQuiz.Tipo.LETTURA) {
                        check(q.mostra.contains(c.kanji), cosa + ": parola con il kanji");
                        eq(g, q.lettura, cosa + ": giusta");
                    }
                    if (t == KanjiQuiz.Tipo.CARTELLO) {
                        check(q.mostra.contains(c.kanji), cosa + ": cartello con il kanji");
                        eq(g, d.cartello(q.mostra).significato, cosa + ": giusta");
                    }
                    if (t == KanjiQuiz.Tipo.QUALE_KANJI) {
                        for (String o : q.opzioni) {
                            if (!o.equals(c.kanji)) check(!d.scheda(o).significato.contains("famiglia") || !c.significato.contains("famiglia"),
                                cosa + ": niente significati che si sovrappongono");
                        }
                    }
                }
            }
        }
        check(domande > 900, "Domande: ne sono state create " + domande);
        for (int k = 0; k < 20; k++) {
            KanjiQuiz.Domanda q = KanjiQuiz.crea(d.scheda("辛"), KanjiQuiz.Tipo.LETTURA, pool, d, rnd);
            eq(q.mostra, "辛口", "Domande: 辛い si legge in due modi, quindi si chiede 辛口");
        }
        eq(KanjiQuiz.scegli(eki, 0, d, rnd), KanjiQuiz.Tipo.SIGNIFICATO, "Domande: appena presentato -> cosa vuol dire");
        check(KanjiQuiz.tipi(d.scheda("口"), d).contains(KanjiQuiz.Tipo.CARTELLO), "Domande: 口 ha il cartello");
        check(!KanjiQuiz.tipi(d.scheda("父"), d).contains(KanjiQuiz.Tipo.CARTELLO), "Domande: 父 senza cartello");
        KanjiQuiz.Domanda qe = KanjiQuiz.crea(d.scheda("出"), KanjiQuiz.Tipo.CARTELLO, pool, d, new Random(1));
        check(qe.mostra.contains("出"), "Domande: cartello con 出");

        // frequenze negli episodi
        KanjiCount kc = new KanjiCount();
        kc.aggiungi("ep1", Arrays.asList(new Cue(1000, 2000, "今日は何を食べる？"), new Cue(3000, 4000, "何？"),
            new Cue(5000, 6000, "駅まで走ろう！"), new Cue(7000, 8000, "人々")));
        eq(kc.conta("何"), 2, "Frequenze: 何 due volte");
        eq(kc.esempio("何").testo, "今日は何を食べる？", "Frequenze: esempio non cortissimo");
        eq(kc.esempio("駅").inizio, 5000L, "Frequenze: dove si vede 駅");
        eq(kc.conta("々"), 0, "Frequenze: 々 non e' un kanji");
        eq(kc.piuFrequenti(2, Arrays.asList("今")), Arrays.asList("何", "人"), "Frequenze: i piu' frequenti senza gli esclusi");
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
