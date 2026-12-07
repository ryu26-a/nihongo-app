import app.nihongo.core.Cue;
import app.nihongo.core.JapaneseText;
import app.nihongo.core.KanjiBase;
import app.nihongo.core.KanjiCard;
import app.nihongo.core.KanjiCount;
import app.nihongo.core.KanjiData;
import app.nihongo.core.KanjiQuiz;
import app.nihongo.core.KanjiSrs;
import app.nihongo.core.MkvReader;
import app.nihongo.core.Progress;
import app.nihongo.core.Romaji;
import app.nihongo.core.SubtitleParser;
import app.nihongo.core.SubtitlePick;
import app.nihongo.core.TextDecoder;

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
