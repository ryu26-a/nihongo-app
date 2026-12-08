#!/usr/bin/env python3
"""
Prove del microfono di Nihongo: un solo tasto per l'italiano e il giapponese, anche nella stessa frase, come li usa
Giuseppe in classe. Voci sintetiche scritte e generate qui: l'italiano con Pico (pico2wave, it-IT), il giapponese con
OpenJTalk. Ci sono frasi giapponesi lette dalla voce italiana (come le dice chi impara, con l'accento italiano),
frasi miste e risposte cortissime.

  python3 tools/asr/voce_prova.py genera DIR            -> DIR/*.wav, DIR/lista.tsv (per "prova --voce"), DIR/verita.tsv
  python3 tools/asr/voce_prova.py valuta DIR r.tsv NOME  -> lingua scelta, errori sui caratteri, tempi

Errori sui caratteri (CER): l'italiano senza maiuscole, punteggiatura e spazi; il giapponese sulla lettura in katakana
data da OpenJTalk, cosi' 私 e わたし valgono uguale.
"""
import os
import re
import subprocess
import sys
import tempfile
import unicodedata
import wave

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

SR = 16000

# nome, lingua attesa ("it", "ja", "mista" = si guarda solo il testo, "ja/it" = vanno bene tutte e due),
# lingua che Misaki si aspetta ("-" = nessuna), pezzi [(voce, testo)], pausa fra i pezzi (s), testo atteso
FRASI = [
    ("it1", "it", "it", [("it", "Come si dice grazie in giapponese?")], 0, "Come si dice grazie in giapponese?"),
    ("it2", "it", "ja", [("it", "Non ho capito la differenza tra wa e ga, me la rispieghi?")], 0,
     "Non ho capito la differenza tra wa e ga, me la rispieghi?"),
    ("it3", "it", "it", [("it", "Va bene, andiamo avanti con la lezione.")], 0, "Va bene, andiamo avanti con la lezione."),
    ("it4", "it", "-", [("it", "Perché qui si usa desu e non masu?")], 0, "Perché qui si usa desu e non masu?"),
    ("it5", "it", "ja", [("it", "Scusa, puoi ripetere più lentamente?")], 0, "Scusa, puoi ripetere più lentamente?"),
    ("it6", "it", "ja", [("it", "Sì.")], 0, "Sì."),
    ("ja1", "ja", "ja", [("ja", "はい、わかりました。")], 0, "はい、わかりました。"),
    ("ja2", "ja", "ja", [("ja", "わたしはジュゼッペです。イタリアから来ました。")], 0, "わたしはジュゼッペです。イタリアから来ました。"),
    ("ja3", "ja", "it", [("ja", "コーヒーを一つください。")], 0, "コーヒーを一つください。"),
    ("ja4", "ja", "-", [("ja", "駅はどこですか。")], 0, "駅はどこですか。"),
    ("ja5", "ja", "ja", [("ja", "昨日、友達と映画を見ました。")], 0, "昨日、友達と映画を見ました。"),
    ("ja6", "ja", "ja", [("ja", "はい。")], 0, "はい。"),
    ("ja7", "ja", "it", [("ja", "すみません、もう一度お願いします。")], 0, "すみません、もう一度お願いします。"),
    # giapponese detto con l'accento italiano (la voce italiana legge il romaji)
    ("acc1", "ja/it", "ja", [("it", "Watashi wa Giuseppe desu.")], 0, "わたしはジュゼッペです。"),
    ("acc2", "ja/it", "ja", [("it", "Arigatou gozaimasu.")], 0, "ありがとうございます。"),
    ("acc3", "ja/it", "ja", [("it", "Kore wa ikura desu ka?")], 0, "これはいくらですか。"),
    # italiano con una parola giapponese dentro
    ("itja", "it", "it", [("it", "Come si dice arigatou in italiano?")], 0, "Come si dice arigatou in italiano?"),
    # tutte e due le lingue nello stesso turno: con una pausa corta restano un tratto solo, con una lunga sono due
    ("mista1", "mista", "ja", [("it", "Allora, provo a dirlo."), ("ja", "おはようございます。")], 0.5,
     "Allora, provo a dirlo. おはようございます。"),
    ("mista2", "mista", "ja", [("ja", "すみません。"), ("it", "Scusa, non ricordo come continua.")], 0.5,
     "すみません。 Scusa, non ricordo come continua."),
    ("mista3", "mista", "-", [("it", "La risposta è questa."), ("ja", "東京に行きたいです。")], 2.6,
     "La risposta è questa. 東京に行きたいです。"),
]


def pico(testo):
    with tempfile.TemporaryDirectory() as d:
        p = os.path.join(d, "x.wav")
        subprocess.run(["pico2wave", "-l", "it-IT", "-w", p, testo], check=True)
        with wave.open(p) as w:
            assert w.getframerate() == SR and w.getnchannels() == 1 and w.getsampwidth() == 2, "pico2wave: formato inatteso"
            return np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float64)


def openjtalk(testo):
    import pyopenjtalk
    from audio_prova import ricampiona_48_16, SR_TTS

    x, sr = pyopenjtalk.tts(testo)
    assert sr == SR_TTS
    return ricampiona_48_16(x)


def taglia(x):
    """Via il silenzio ai lati (le voci sintetiche ne hanno un po')."""
    soglia = np.max(np.abs(x)) * 0.02
    idx = np.nonzero(np.abs(x) > soglia)[0]
    return x if len(idx) == 0 else x[idx[0]: idx[-1] + 1]


def genera(out):
    os.makedirs(out, exist_ok=True)
    rng = np.random.default_rng(11)
    with open(os.path.join(out, "lista.tsv"), "w", encoding="utf-8") as lista, \
            open(os.path.join(out, "verita.tsv"), "w", encoding="utf-8") as verita:
        for nome, attesa, preferita, pezzi, pausa, testo in FRASI:
            parti = [np.zeros(int(0.5 * SR))]
            for k, (voce, t) in enumerate(pezzi):
                if k:
                    parti.append(np.zeros(int(pausa * SR)))
                x = taglia(pico(t) if voce == "it" else openjtalk(t))
                parti.append(x / (np.max(np.abs(x)) + 1e-9) * 20000.0)
            parti.append(np.zeros(int(0.6 * SR)))
            audio = np.concatenate(parti)
            audio += rng.standard_normal(len(audio)) * 60.0  # fruscio leggero, come un microfono vero (~ -55 dB)
            audio = np.clip(audio, -32768, 32767).astype(np.int16)
            p = os.path.join(out, nome + ".wav")
            with wave.open(p, "wb") as w:
                w.setnchannels(1)
                w.setsampwidth(2)
                w.setframerate(SR)
                w.writeframes(audio.tobytes())
            lista.write(f"{nome}\t{os.path.abspath(p)}\t{preferita}\n")
            verita.write(f"{nome}\t{attesa}\t{preferita}\t{testo}\n")
    print(f"OK: {len(FRASI)} audio in {out}")


def distanza(a, b):
    if not a:
        return len(b)
    prima = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        ora = [i]
        for j, cb in enumerate(b, 1):
            ora.append(min(prima[j] + 1, ora[j - 1] + 1, prima[j - 1] + (ca != cb)))
        prima = ora
    return prima[-1]


def norm_it(s):
    s = unicodedata.normalize("NFC", s.lower())
    return re.sub(r"[\W_]+", "", s)


def lettura(s):
    import pyopenjtalk
    k = pyopenjtalk.g2p(s, kana=True)
    return re.sub(r"[^ァ-ヴー]", "", k)


def cer(attesa, testo, verita):
    if attesa == "it":
        v, t = norm_it(verita), norm_it(testo)
    else:
        v, t = lettura(verita), lettura(testo)
    return distanza(t, v) / max(1, len(v))


def valuta(cartella, risultati, nome):
    verita = {}
    with open(os.path.join(cartella, "verita.tsv"), encoding="utf-8") as f:
        for r in f:
            n, attesa, preferita, testo = r.rstrip("\n").split("\t")
            verita[n] = (attesa, preferita, testo)
    righe = []
    with open(risultati, encoding="utf-8") as f:
        for r in f:
            c = r.rstrip("\n").split("\t")
            if len(c) >= 6:
                righe.append(c)
    giuste = totale = 0
    cer_it, cer_ja, ms = [], [], []
    print(f"--- {nome} ---")
    print(f"{'audio':8} {'attesa':6} {'pref':4} {'scelta':7} {'sicura':6} {'p':>5} {'ms':>6} {'CER':>5}  testo  || altre letture")
    dubbi = 0
    for c in righe:
        n, lingue, sicura, tempo, passate, testo = c[:6]
        p = float(c[6]) if len(c) > 6 else float("nan")
        dubbio = len(c) > 7 and c[7] == "1"
        altre = f"  || {'MOSTRATA ' if dubbio else ''}{c[8]} p{c[9]}: {c[10]}" if len(c) > 10 and c[8] != "-" else ""
        dubbi += dubbio
        attesa, preferita, vero = verita.get(n, ("?", "?", ""))
        ms.append(float(tempo))
        segno = ""
        c = None
        if attesa in ("it", "ja"):
            totale += 1
            if lingue == attesa:
                giuste += 1
            else:
                segno = " <- lingua"
            c = cer(attesa, testo, vero)
            (cer_it if attesa == "it" else cer_ja).append(c)
        elif attesa == "ja/it" and lingue == "ja":
            c = cer("ja", testo, vero)
        print(f"{n:8} {attesa:6} {preferita:4} {lingue:7} {float(sicura):6.2f} {p:5.2f} {float(tempo):6.0f} "
              f"{('%.2f' % c) if c is not None else '  -  ':>5}  {testo}{segno}{altre}")
    media = lambda v: sum(v) / len(v) if v else float("nan")
    print(f"RIASSUNTO {nome}: lingua giusta {giuste}/{totale} · CER italiano {media(cer_it):.3f} · "
          f"CER giapponese {media(cer_ja):.3f} · tempo medio {media(ms):.0f} ms (max {max(ms) if ms else 0:.0f}) · "
          f"altre letture mostrate {dubbi}/{len(righe)}")


if __name__ == "__main__":
    if len(sys.argv) >= 3 and sys.argv[1] == "genera":
        genera(sys.argv[2])
    elif len(sys.argv) >= 4 and sys.argv[1] == "valuta":
        valuta(sys.argv[2], sys.argv[3], sys.argv[4] if len(sys.argv) > 4 else sys.argv[3])
    else:
        print(__doc__)
        sys.exit(2)
