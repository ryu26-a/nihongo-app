#!/usr/bin/env python3
"""
I 2136 kanji jōyō per Nihongo: i 2016 che non sono tra i 120 pratici (tools/kanji/genera.py),
presi dai dizionari liberi KANJIDIC2 e JMdict dell'EDRDG (licenza CC BY-SA 4.0, https://www.edrdg.org/edrdg/licence.html).

Per ogni kanji: frequenza (classifica dei giornali), grado scolastico, tratti, letture on/kun, significati in inglese
e fino a 8 parole comuni (con lettura e glossa inglese) tra cui Claude, sul telefono, sceglie quelle della scheda
e scrive significato e trucco in italiano. Le letture vengono sempre da qui: Claude non le inventa.

Scrive app/src/main/assets/kanji/joyo.tsv (in ordine di frequenza, 8 gruppi da 252).

Uso:
  pip download jamdict-data --no-deps -d /tmp/jd && cd /tmp/jd && tar -xzf jamdict_data-*.tar.gz
  xz -dkc /tmp/jd/jamdict_data-*/jamdict_data/jamdict.db.xz > /tmp/jd/jamdict.db
  python3 tools/kanji/joyo.py /tmp/jd/jamdict.db
"""
import importlib.util
import os
import re
import sqlite3
import sys

QUI = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(QUI))
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "kanji", "joyo.tsv")
GRUPPI = 8
PAROLE = 8

spec = importlib.util.spec_from_file_location("genera", os.path.join(QUI, "genera.py"))
genera = importlib.util.module_from_spec(spec)
spec.loader.exec_module(genera)
PRATICI = [k["kanji"] for _, _, lista in genera.GRUPPI for k in lista]

PRIORITA_1 = {"news1", "ichi1", "spec1", "gai1"}
PRIORITA_2 = {"news2", "spec2", "gai2"}


def is_kanji(c):
    o = ord(c)
    return 0x4E00 <= o <= 0x9FFF or 0x3400 <= o <= 0x4DBF or 0xF900 <= o <= 0xFAFF


def is_kana(c):
    return "ぁ" <= c <= "ヿ"


def pulito(s):
    return re.sub(r"[\t\n;=]+", ", ", s).strip()


def main(db_path):
    db = sqlite3.connect(db_path)
    righe = db.execute(
        "select ID, literal, grade, freq, stroke_count from character where grade in ('1','2','3','4','5','6','8')"
    ).fetchall()
    joyo = {lit for _, lit, _, _, _ in righe}
    if len(joyo) != 2136:
        sys.exit(f"jōyō trovati {len(joyo)} invece di 2136")
    fuori = [k for k in PRATICI if k not in joyo]
    if fuori:
        sys.exit(f"pratici non jōyō: {fuori}")

    # parole comuni di JMdict: forma in kanji -> (priorita', lettura, glossa)
    forme = {}
    for kid, idseq, testo, pri in db.execute(
        "select k.ID, k.idseq, k.text, group_concat(p.text) from Kanji k left join KJP p on p.kid = k.ID group by k.ID"
    ):
        tags = set((pri or "").split(","))
        # prima il lessico generale (ichi1, spec1), poi quello dei giornali (news1), poi il resto
        if tags & {"ichi1", "spec1"}:
            livello = 1
        elif tags & PRIORITA_1:
            livello = 2
        elif tags & PRIORITA_2:
            livello = 3
        else:
            continue
        nf = min([int(t[2:]) for t in tags if re.fullmatch(r"nf\d\d", t)] or [60])
        if not all(is_kanji(c) and c in joyo or is_kana(c) or c in "々ー" for c in testo):
            continue
        forme.setdefault(testo, []).append((livello * 100 + nf, idseq))

    letture_cache = {}

    def lettura(idseq, forma):
        chiave = (idseq, forma)
        if chiave in letture_cache:
            return letture_cache[chiave]
        kanas = db.execute("select ID, text, nokanji from Kana where idseq = ? order by ID", (idseq,)).fetchall()
        scelta = None
        for kid, testo, nokanji in kanas:
            if nokanji:
                continue
            restr = [r[0] for r in db.execute("select text from KNR where kid = ?", (kid,))]
            if restr and forma not in restr:
                continue
            scelta = testo
            break
        letture_cache[chiave] = scelta
        return scelta

    def glossa(idseq):
        sid = db.execute("select ID from Sense where idseq = ? order by ID limit 1", (idseq,)).fetchone()
        if not sid:
            return ""
        gl = [r[0] for r in db.execute("select text from SenseGloss where sid = ? and lang in ('eng', '') order by rowid", (sid[0],))]
        testo = ", ".join(gl[:2])
        return pulito(testo[:60])

    # parole per kanji (indice inverso); una stessa scrittura puo' avere piu' voci con letture diverse (本 ほん / もと)
    per_kanji = {}
    for forma, voci in forme.items():
        for punteggio, idseq in sorted(voci):
            for c in set(forma):
                if c in joyo:
                    per_kanji.setdefault(c, []).append((punteggio, forma, idseq))

    def candidati(k):
        voci = per_kanji.get(k, [])
        voci.sort(key=lambda v: (0 if v[1] == k else 1, v[0] // 100, len(v[1]) != 2, v[0] % 100, len(v[1]), v[1]))
        if not voci:
            # kanji rari: qualunque parola del dizionario che lo contenga, le piu' corte
            voci = [(900, f, i) for i, f in db.execute(
                "select idseq, text from Kanji where text like ? order by length(text), text limit 40", (f"%{k}%",)
            )]
        out = []
        viste = set()
        for punteggio, forma, idseq in voci:
            if len(forma) > 5:
                continue
            r = lettura(idseq, forma)
            g = glossa(idseq)
            if not r or not g or not all(is_kana(c) or c == "ー" for c in r) or (forma, r) in viste:
                continue
            viste.add((forma, r))
            out.append((forma, r, g))
            if len(out) >= PAROLE:
                break
        return out

    def info(cid):
        on, kun = [], []
        for tipo, valore in db.execute(
            "select r.r_type, r.value from reading r join rm_group g on r.gid = g.ID where g.cid = ? order by r.rowid", (cid,)
        ):
            if tipo == "ja_on":
                on.append(valore)
            elif tipo == "ja_kun":
                kun.append(valore)
        sig = [pulito(r[0]) for r in db.execute(
            "select m.value from meaning m join rm_group g on m.gid = g.ID where g.cid = ? and m.m_lang = '' order by m.rowid", (cid,)
        )]
        return on[:4], kun[:5], sig[:5]

    voci = []
    for cid, lit, grado, freq, tratti in righe:
        if lit in PRATICI:
            continue
        voci.append((int(freq) if freq else 9999, int(grado), int(tratti or 0), lit, cid))
    voci.sort()

    errori = []
    out = [
        "# I kanji jōyō oltre ai 120 pratici, in ordine di frequenza. Generato da tools/kanji/joyo.py: non modificare a mano.",
        "# Dati: KANJIDIC2 e JMdict, Electronic Dictionary Research and Development Group (EDRDG), licenza CC BY-SA 4.0.",
        "# kanji\tfrequenza\tgrado\ttratti\ton\tkun\tsignificati (inglese)\tparole candidate (scrittura=lettura=glossa;...)",
    ]
    per_gruppo = len(voci) // GRUPPI
    for i, (freq, grado, tratti, lit, cid) in enumerate(voci):
        if i % per_gruppo == 0 and i // per_gruppo < GRUPPI:
            n = i // per_gruppo + 1
            nome = f"Jōyō {n}" + (" · i più usati" if n == 1 else " · i più rari" if n == GRUPPI else "")
            out.append(f"## joyo{n}\t{nome}")
        on, kun, sig = info(cid)
        if not on and not kun:
            errori.append(f"{lit}: nessuna lettura")
        if not sig:
            errori.append(f"{lit}: nessun significato")
        par = candidati(lit)
        if not par:
            errori.append(f"{lit}: nessuna parola")
        out.append("\t".join([
            lit, str(freq if freq != 9999 else 0), str(grado), str(tratti),
            " ".join(on) or "-", " ".join(kun) or "-", ";".join(sig) or "-",
            ";".join(f"{f}={r}={g}" for f, r, g in par) or "-",
        ]))
    senza_parole = [e for e in errori if "nessuna parola" in e]
    gravi = [e for e in errori if "nessuna parola" not in e]
    if gravi:
        print("ERRORI:")
        for e in gravi:
            print(" -", e)
        sys.exit(1)
    with open(OUT, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(out) + "\n")
    print(f"OK: {len(voci)} kanji in {GRUPPI} gruppi -> {OUT}")
    print(f"senza parole comuni: {len(senza_parole)}", [e.split(':')[0] for e in senza_parole][:40])


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    main(sys.argv[1])
