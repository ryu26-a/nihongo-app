package app.nihongo.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Il programma delle lezioni "in classe" (08/12/2026, Giuseppe: "Misaki dev'essere una professoressa a tutti gli
 * effetti, con delle lezioni"). Ogni lezione appartiene a una tappa del Curriculum e ne spiega un pezzo; i punti sono
 * il programma che Misaki segue, nell'ordine. Gli id non vanno mai cambiati (sono le chiavi del registro di classe
 * salvato sul telefono). Le letture dei kanji sono tra parentesi, come nelle risposte di Misaki.
 */
public final class Lezioni {
    private Lezioni() {}

    public static final class Lezione {
        public final String id;
        public final String tappa;
        public final String titolo;
        public final List<String> punti;

        Lezione(String id, String tappa, String titolo, String... punti) {
            this.id = id;
            this.tappa = tappa;
            this.titolo = titolo;
            this.punti = Collections.unmodifiableList(Arrays.asList(punti));
        }
    }

    public static final List<Lezione> TUTTE = Collections.unmodifiableList(Arrays.asList(
        // --- Tappa: leggere hiragana e katakana ---
        new Lezione("kana1", "kana", "Come si scrive il giapponese",
            "I tre sistemi di scrittura: hiragana, katakana e kanji, e a cosa serve ciascuno, con una frase che li usa tutti e tre.",
            "Le cinque vocali あ い う え お e come si pronunciano (quasi come in italiano).",
            "La riga か: か き く け こ; come sono fatte le sillabe (consonante + vocale).",
            "Leggere le prime parole: あい, いえ, かお, ここ, えき."),
        new Lezione("kana2", "kana", "Hiragana: le righe さ, た, な, は, ま",
            "さ し す せ そ e た ち つ て と: attenzione a し (shi), ち (chi) e つ (tsu).",
            "な に ぬ ね の, は ひ ふ へ ほ, ま み む め も: ふ (fu) e は che come particella si legge wa.",
            "Leggere parole vere: すし, ねこ, ひと, なまえ, たかい."),
        new Lezione("kana3", "kana", "Hiragana: le ultime righe e i suoni speciali",
            "や ゆ よ, ら り る れ ろ (la r giapponese, a meta' tra r e l), わ を ん.",
            "I suoni sonori con ゛ e ゜: が ざ だ ば ぱ.",
            "Le sillabe composte きゃ きゅ きょ, la っ piccola (consonante doppia) e le vocali lunghe: おかあさん, がっこう."),
        new Lezione("kana4", "kana", "Katakana e parole straniere",
            "A cosa serve il katakana: parole straniere, nomi, onomatopee.",
            "Le forme che si confondono: シ e ツ, ソ e ン, ク e ケ.",
            "La lineetta ー delle vocali lunghe: コーヒー, ケーキ, スーパー.",
            "Scrivere il proprio nome e il proprio paese: ジュゼッペ, イタリア."),

        // --- Tappa: saluti e cortesia ---
        new Lezione("saluti1", "saluti", "Salutare secondo l'ora",
            "おはようございます, こんにちは, こんばんは, おやすみなさい: quando si usano.",
            "La forma corta おはよう e quella lunga: con chi si usa l'una o l'altra.",
            "L'inchino, お辞儀（じぎ）: quando e quanto.",
            "Congedarsi davvero: さようなら, では、また, 失礼（しつれい）します."),
        new Lezione("saluti2", "saluti", "Grazie, scusi, per favore",
            "ありがとうございます e ありがとうございました (per una cosa gia' fatta); どうも.",
            "すみません: scusi, mi scusi e anche grazie; ごめんなさい per chiedere perdono.",
            "お願（ねが）いします e どうぞ: chiedere e offrire.",
            "はい e いいえ, e il no gentile: いいえ、大丈夫（だいじょうぶ）です."),

        // --- Tappa: presentarsi ---
        new Lezione("presentarsi1", "presentarsi", "Io sono Giuseppe: A は B です",
            "La struttura A は B です (A e' B): は si legge wa, です rende la frase cortese.",
            "はじめまして、ジュゼッペです。よろしくお願（ねが）いします。: la presentazione standard.",
            "Nazionalita' e provenienza: イタリア人（じん）です, イタリアから来（き）ました.",
            "Fare domande con か: お名前（なまえ）は？, どちらから来（き）ましたか."),
        new Lezione("presentarsi2", "presentarsi", "La famiglia e il lavoro",
            "La propria famiglia: 妻（つま）, 息子（むすこ）, 家族（かぞく）.",
            "La famiglia degli altri: 奥（おく）さん, 息子（むすこ）さん, e perche' si usano parole diverse.",
            "Il proprio lavoro: 仕事（しごと）は〜です (Misaki gli chiede il suo e gli insegna a dirlo).",
            "La forma molto cortese 〜と申（もう）します e quando usarla."),

        // --- Tappa: numeri, prezzi e orari ---
        new Lezione("numeri1", "numeri", "Contare da 1 a 100",
            "Da 1 a 10: いち, に, さん, よん/し, ご, ろく, なな/しち, はち, きゅう/く, じゅう; perche' alcuni numeri hanno due letture.",
            "Le decine fino a 百（ひゃく）: じゅういち, にじゅう, さんじゅうご.",
            "Numero di telefono ed eta': 電話番号（でんわばんごう）, 何歳（なんさい）ですか, 一歳半（いっさいはん）."),
        new Lezione("numeri2", "numeri", "Prezzi: 円 e i numeri grandi",
            "百, 千, 万 e i cambi di suono: さんびゃく, ろっぴゃく, はっぴゃく, さんぜん, はっせん.",
            "万 come unita' (diecimila): いちまん, にまん; perche' 100.000 e' じゅうまん.",
            "いくらですか e leggere un prezzo: 三千五百円（さんぜんごひゃくえん）."),
        new Lezione("numeri3", "numeri", "Che ore sono? Orari e appuntamenti",
            "〜時（じ）, 〜分（ふん/ぷん）, 半（はん）; 何時（なんじ）ですか.",
            "Le letture speciali: よじ, しちじ, くじ; いっぷん, さんぷん, じゅっぷん.",
            "午前（ごぜん）, 午後（ごご） e gli orari di treni e negozi: 〜から〜まで."),

        // --- Tappa: chiedere cose ---
        new Lezione("kudasai1", "kudasai", "Chiedere: 〜をください e 〜をお願いします",
            "これをください, コーヒーをください: を indica la cosa chiesta.",
            "〜をお願（ねが）いします: piu' morbido, va bene anche per i servizi (お会計（かいけい）をお願いします).",
            "〜はありますか: chiedere se c'e' (トイレはありますか)."),
        new Lezione("kudasai2", "kudasai", "Quantita': ひとつ, ふたつ e il numero giusto",
            "Contare gli oggetti: ひとつ, ふたつ, みっつ … とお.",
            "Dove va la quantita' nella frase: これをふたつください.",
            "Rispondere alla cassa: これでいいです, 大丈夫（だいじょうぶ）です, 以上（いじょう）です."),

        // --- Tappa: questo, quello, dove ---
        new Lezione("kosoado1", "kosoado", "Questo, codesto, quello: これ, それ, あれ",
            "これ (vicino a me), それ (vicino a te), あれ (lontano da tutti e due), どれ (quale?).",
            "この, その, あの, どの + nome: このかばん, そのラーメン.",
            "Chiedere che cos'e': これはなんですか — それは〜です."),
        new Lezione("kosoado2", "kosoado", "Dove? ここ, そこ, あそこ",
            "ここ, そこ, あそこ, どこ e la domanda 〜はどこですか.",
            "Le risposte: 右（みぎ）, 左（ひだり）, まっすぐ, となり, 前（まえ）, 後（うし）ろ.",
            "Chiedere la strada con garbo: すみません、駅（えき）はどこですか."),

        // --- Tappa: verbi in forma ます ---
        new Lezione("masu1", "masu", "Il verbo giapponese e la forma ます",
            "Il verbo va in fondo alla frase e non cambia con la persona (io, tu, lui).",
            "行（い）きます, 来（き）ます, 帰（かえ）ります: andare, venire, tornare (dove: 〜に).",
            "Domanda con か e risposta: 行きますか — はい、行きます / いいえ、行きません."),
        new Lezione("masu2", "masu", "Mangiare, bere, comprare: l'oggetto con を",
            "食（た）べます, 飲（の）みます, 見（み）ます, 買（か）います, します.",
            "Il complemento oggetto con を: すしを食べます.",
            "Il negativo cortese 〜ません e あまり〜ません (non molto)."),
        new Lezione("masu3", "masu", "Le tre famiglie di verbi",
            "Verbi in -u, verbi in -ru e i due irregolari する e 来（く）る.",
            "Dalla forma del dizionario alla forma ます: 書（か）く→書きます, 食（た）べる→食べます, する→します.",
            "Perche' serve saperlo: la forma て e la forma たい delle prossime lezioni."),

        // --- Tappa: il passato cortese ---
        new Lezione("mashita1", "mashita", "Il passato: 〜ました",
            "〜ました e 〜ませんでした.",
            "昨日（きのう）, 今日（きょう）, 明日（あした）, 先週（せんしゅう）, 来週（らいしゅう）.",
            "Raccontare la giornata: 朝（あさ）、コーヒーを飲（の）みました。"),
        new Lezione("mashita2", "mashita", "Giorni, settimana e abitudini",
            "I giorni della settimana: 月曜日（げつようび） … 日曜日（にちようび）.",
            "La frequenza: 毎日（まいにち）, 毎朝（まいあさ）, よく, ときどき.",
            "Chiedere che cosa ha fatto qualcuno: 週末（しゅうまつ）に何（なに）をしましたか."),

        // --- Tappa: le particelle に, で, へ, を ---
        new Lezione("particelle1", "particelle", "を e で: che cosa e dove",
            "を: l'oggetto dell'azione (パンを買（か）います).",
            "で: il luogo dove si fa l'azione (コンビニで買います) e il mezzo (電車（でんしゃ）で行（い）きます, はしで食（た）べます).",
            "Tutto insieme: 駅（えき）で切符（きっぷ）を買います."),
        new Lezione("particelle2", "particelle", "に e へ: verso dove e quando",
            "に e へ per la destinazione (東京（とうきょう）に行（い）きます) e la differenza di sfumatura.",
            "に per l'ora e il giorno: 七時（しちじ）に起（お）きます; quando non si usa (今日, 明日).",
            "に o で? 公園（こうえん）にいます contro 公園で遊（あそ）びます: esserci contro fare."),

        // --- Tappa: le particelle は e が ---
        new Lezione("wa_ga1", "wa_ga", "は: di che cosa stiamo parlando",
            "は segna il tema (quanto a…): per questo si traduce in tanti modi.",
            "は per il contrasto: 肉（にく）は食（た）べますが、魚（さかな）は食べません.",
            "Il tema sottinteso: perche' i giapponesi non ripetono 私（わたし）は."),
        new Lezione("wa_ga2", "wa_ga", "が: l'informazione nuova",
            "が per l'informazione nuova o la risposta: 誰（だれ）が来（き）ましたか — 田中（たなか）さんが来ました.",
            "あります e います con が (猫（ねこ）がいます); 好（す）きです e わかります con が.",
            "は o が? Coppie di frasi a confronto e una regola pratica."),

        // --- Tappa: aggettivi in い e in な ---
        new Lezione("aggettivi1", "aggettivi", "Gli aggettivi in い",
            "高（たか）い, 安（やす）い, おいしい, 大（おお）きい: davanti al nome e in fondo con です.",
            "Negativo 高くないです, passato 高かったです, passato negativo 高くなかったです.",
            "L'eccezione いい: よくないです, よかったです."),
        new Lezione("aggettivi2", "aggettivi", "Gli aggettivi in な",
            "きれい, 静（しず）か, 元気（げんき）, 有名（ゆうめい）: きれいな部屋（へや）.",
            "Negativo じゃないです / ではありません; passato でした.",
            "La trappola: きれい e きらい finiscono in い ma sono aggettivi in な."),

        // --- Tappa: volere e desiderare ---
        new Lezione("volere1", "volere", "Voglio…: 〜がほしい e 〜たい",
            "〜がほしいです: volere una cosa.",
            "〜たいです: voler fare (食（た）べたい, 行（い）きたい); il negativo 〜たくないです.",
            "Perche' non si chiede \"vuoi…?\" come in italiano: 〜はいかがですか."),
        new Lezione("volere2", "volere", "Proporre e invitare",
            "〜ませんか: l'invito gentile (一緒（いっしょ）に行（い）きませんか).",
            "〜ましょう e 〜ましょうか: facciamo…, vuoi che…?",
            "Accettare e rifiutare con garbo: いいですね, ちょっと…"),

        // --- Tappa: forma て e chiedere favori ---
        new Lezione("te_kudasai1", "te_kudasai", "La forma て",
            "A che cosa serve la forma て: richieste, permessi, azioni in sequenza, azioni in corso.",
            "Verbi in -u: う, つ, る → って; む, ぶ, ぬ → んで; く → いて; ぐ → いで; す → して; l'eccezione 行（い）く → 行って.",
            "Verbi in -ru (食（た）べる → 食べて) e irregolari (する → して, 来（く）る → 来（き）て)."),
        new Lezione("te_kudasai2", "te_kudasai", "Per favore: 〜てください",
            "〜てください per chiedere un'azione: ちょっと待（ま）ってください.",
            "Le frasi di sopravvivenza: ゆっくり話（はな）してください, もう一度（いちど）言（い）ってください, 書（か）いてください.",
            "Quando 〜てください e' troppo diretto e come addolcirlo: 〜てくださいませんか."),
        new Lezione("te_kudasai3", "te_kudasai", "Posso? Non si puo': 〜てもいいですか e 〜てはいけません",
            "〜てもいいですか per chiedere il permesso: 写真（しゃしん）を撮（と）ってもいいですか.",
            "Le risposte: どうぞ, すみません、ちょっと…",
            "〜てはいけません e i cartelli dei divieti; 〜ています per l'azione in corso: 今（いま）、食（た）べています."),

        // --- Tappa: al konbini e nei negozi ---
        new Lezione("konbini1", "konbini", "Al konbini: che cosa ti chiede il commesso",
            "いらっしゃいませ (non si risponde) e il saluto all'uscita.",
            "袋（ふくろ）はご利用（りよう）ですか, 温（あたた）めますか, お箸（はし）はお付（つ）けしますか, ポイントカードはお持（も）ちですか.",
            "Rispondere: はい、お願（ねが）いします, いいえ、大丈夫（だいじょうぶ）です, 結構（けっこう）です."),
        new Lezione("konbini2", "konbini", "Pagare e comprare nei negozi",
            "カードで払（はら）えますか, 現金（げんきん）, 電子（でんし）マネー, レシート.",
            "Nei negozi: 試着（しちゃく）してもいいですか, サイズ, もう少（すこ）し大（おお）きいの.",
            "Il linguaggio onorifico dei commessi (お〜ですか, 〜でございます): capirlo senza doverlo usare."),

        // --- Tappa: al ristorante ---
        new Lezione("ristorante1", "ristorante", "Entrare al ristorante e ordinare",
            "何名様（なんめいさま）ですか — 三人（さんにん）です; 子（こ）ども用（よう）の椅子（いす）はありますか.",
            "メニューをください, 英語（えいご）のメニューはありますか; il campanello e すみません per chiamare.",
            "Ordinare: これをひとつと、これをふたつお願（ねが）いします; おすすめは何（なん）ですか."),
        new Lezione("ristorante2", "ristorante", "Allergie, a tavola e il conto",
            "アレルギーがあります; 卵（たまご）, 小麦（こむぎ）, えび; 〜は入（はい）っていますか.",
            "いただきます e ごちそうさまでした: quando e perche'.",
            "Il conto: お会計（かいけい）お願いします; si paga alla cassa e niente mancia."),

        // --- Tappa: in stazione e in treno ---
        new Lezione("stazione1", "stazione", "Biglietti, carta IC e binari",
            "切符（きっぷ）, 〜まで, la carta IC (Suica, PASMO) e チャージ.",
            "何番線（なんばんせん）ですか, 〜行（ゆ）き, 次（つぎ）の電車（でんしゃ）.",
            "I cartelli: 改札（かいさつ）, 出口（でぐち）, 乗（の）り場（ば）."),
        new Lezione("stazione2", "stazione", "Muoversi e chiedere la strada",
            "乗（の）り換（か）え, 各駅停車（かくえきていしゃ）, 快速（かいそく）, 特急（とっきゅう）.",
            "Gli annunci: 次（つぎ）は〜です, ドアが閉（し）まります.",
            "Chiedere: 〜へはどう行（い）けばいいですか, この電車（でんしゃ）は〜に止（と）まりますか."),

        // --- Tappa: cercare casa ---
        new Lezione("casa1", "casa", "Le parole dell'affitto",
            "不動産屋（ふどうさんや）, 家賃（やちん）, 管理費（かんりひ）, 敷金（しききん） e 礼金（れいきん）.",
            "Leggere un annuncio: 2LDK, 駅（えき）から徒歩（とほ）10分（じゅっぷん）, 築年数（ちくねんすう）.",
            "Le spese iniziali e il garante: 保証人（ほしょうにん）, 保証会社（ほしょうがいしゃ）."),
        new Lezione("casa2", "casa", "Visitare una casa e fare domande",
            "内見（ないけん）したいです; 子（こ）ども可（か）, ペット可.",
            "Domande utili: 日当（ひあ）たりはいいですか, 近（ちか）くにスーパーはありますか, 保育園（ほいくえん）は近いですか.",
            "Il contratto: 契約（けいやく）, 更新料（こうしんりょう）, 何年（なんねん）契約ですか."),

        // --- Tappa: famiglia, bambini e salute ---
        new Lezione("famiglia1", "famiglia", "Bambini, asilo e scuola",
            "保育園（ほいくえん） e 幼稚園（ようちえん）: le differenze; 一歳半（いっさいはん）の息子（むすこ）がいます.",
            "Iscriversi: 申（もう）し込（こ）み, 区役所（くやくしょ）, 市役所（しやくしょ）.",
            "Parlare con le maestre: よろしくお願（ねが）いします, お迎（むか）え, 熱（ねつ）があります."),
        new Lezione("famiglia2", "famiglia", "Dal medico e in farmacia",
            "病院（びょういん）, クリニック, 薬局（やっきょく）; 予約（よやく）したいです.",
            "I sintomi: 熱（ねつ）があります, 頭（あたま）が痛（いた）いです, お腹（なか）が痛いです, 咳（せき）が出（で）ます.",
            "保険証（ほけんしょう）, 処方箋（しょほうせん）; le emergenze: 119 e 救急車（きゅうきゅうしゃ）.")
    ));

    public static Lezione byId(String id) {
        if (id == null) return null;
        for (Lezione l : TUTTE) if (l.id.equals(id)) return l;
        return null;
    }

    public static int indexOf(String id) {
        for (int i = 0; i < TUTTE.size(); i++) if (TUTTE.get(i).id.equals(id)) return i;
        return -1;
    }

    /** Le lezioni di una tappa, nell'ordine del programma. */
    public static List<Lezione> diTappa(String tappa) {
        List<Lezione> out = new ArrayList<Lezione>();
        for (Lezione l : TUTTE) if (l.tappa.equals(tappa)) out.add(l);
        return out;
    }
}
