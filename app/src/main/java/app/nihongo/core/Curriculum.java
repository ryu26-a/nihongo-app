package app.nihongo.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Le tappe del percorso di Giuseppe: giapponese pratico per il mese in Giappone (marzo 2027)
 * e per un eventuale trasferimento con la famiglia. L'ordine conta: ogni tappa usa le precedenti.
 * Gli id non vanno mai cambiati (sono le chiavi del quaderno salvato sul telefono).
 */
public final class Curriculum {
    private Curriculum() {}

    public static final class Tappa {
        public final String id;
        public final String titolo;
        public final String obiettivo;

        Tappa(String id, String titolo, String obiettivo) {
            this.id = id;
            this.titolo = titolo;
            this.obiettivo = obiettivo;
        }
    }

    public static final List<Tappa> TAPPE = Collections.unmodifiableList(Arrays.asList(
        new Tappa("kana", "Leggere hiragana e katakana",
            "Leggere ad alta voce parole semplici in hiragana e katakana (anche i nomi stranieri: イタリア, ジュゼッペ)."),
        new Tappa("saluti", "Saluti e cortesia",
            "おはようございます / こんにちは / こんばんは secondo l'ora, ありがとうございます, すみません (scusi / mi scusi), お願いします, はい / いいえ."),
        new Tappa("presentarsi", "Presentarsi",
            "わたしは〜です, イタリア人です, イタリアから来ました, 〜と申します (formale), よろしくお願いします; presentare moglie e figlio."),
        new Tappa("numeri", "Numeri, prezzi e orari",
            "Numeri fino a 10.000, 〜円, いくらですか, 〜時〜分, 何時ですか."),
        new Tappa("kudasai", "Chiedere cose",
            "〜をください, 〜をお願いします, 〜はありますか, これでいいです; quantita' con つ (ひとつ, ふたつ)."),
        new Tappa("kosoado", "Questo, quello, dove",
            "これ・それ・あれ, この・その・あの + nome, 〜はどこですか, ここ・そこ・あそこ, 〜はなんですか."),
        new Tappa("masu", "Verbi in forma ます",
            "Presente e negativo cortese (行きます / 行きません, 食べます, 飲みます, 見ます, します, 来ます), domande con か."),
        new Tappa("mashita", "Il passato cortese",
            "〜ました / 〜ませんでした, 昨日・今日・明日, raccontare cosa si e' fatto."),
        new Tappa("particelle", "Le particelle に, で, へ, を",
            "Luogo dell'azione (で), destinazione (に / へ), complemento oggetto (を), mezzo (電車で), tempo (〜時に)."),
        new Tappa("wa_ga", "Le particelle は e が",
            "Tema (は) contro informazione nuova o soggetto messo in evidenza (が); domande con 誰が / 何が."),
        new Tappa("aggettivi", "Aggettivi in い e in な",
            "高い / 安い / おいしい / きれい / 静か: forma cortese, negativo e passato (高くないです, 高かったです)."),
        new Tappa("volere", "Volere e desiderare",
            "〜がほしいです, 〜たいです (食べたい, 行きたい), 〜はどうですか per proporre."),
        new Tappa("te_kudasai", "Forma て e chiedere favori",
            "Coniugazione in て dei verbi comuni, 〜てください, 〜てもいいですか (posso...?), 〜てはいけません."),
        new Tappa("konbini", "Al konbini e nei negozi",
            "袋はご利用ですか, 温めますか, ポイントカードはお持ちですか, レシート, カードで払えますか: capire e rispondere."),
        new Tappa("ristorante", "Al ristorante",
            "何名様ですか, 三人です, 子ども用の椅子, メニュー, 注文, おすすめは何ですか, アレルギー, お会計お願いします."),
        new Tappa("stazione", "In stazione e in treno",
            "切符, 〜行き, 何番線, 乗り換え, 次の駅, ICカード, 〜まで行きたいです; chiedere indicazioni."),
        new Tappa("casa", "Cercare casa",
            "不動産屋, 家賃, 敷金・礼金, 駅から近い, 何LDK, 内見したいです, ペット・子ども可."),
        new Tappa("famiglia", "Famiglia, bambini e salute",
            "子ども・息子, 一歳半, 保育園, 病院, 薬局, 熱があります, どこが痛いですか, 予約したいです.")
    ));

    public static Tappa byId(String id) {
        for (Tappa t : TAPPE) if (t.id.equals(id)) return t;
        return null;
    }

    public static int indexOf(String id) {
        for (int i = 0; i < TAPPE.size(); i++) if (TAPPE.get(i).id.equals(id)) return i;
        return -1;
    }
}
