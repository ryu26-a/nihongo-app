#!/usr/bin/env python3
"""
Episodio di prova di Nihongo: un MKV legale, scritto e registrato da zero, per provare tutta l'app
senza anime veri. Audio giapponese sintetico (OpenJTalk), sottotitoli giapponesi e italiani come testo
dentro l'MKV, due scene (alla stazione, al konbini) con le parole dei primi gruppi di kanji.

Uso: pip install pyopenjtalk  (scarica il dizionario da GitHub al primo uso)
     python3 tools/demo/episodio_prova.py /cartella/di/uscita
"""
import os
import subprocess
import sys
import wave

import numpy as np
import pyopenjtalk

# (voce, giapponese, italiano). Voce A = il viaggiatore; B = chi risponde (piu' acuta).
SCENE = [
    ("駅で · Alla stazione", [
        ("A", "すみません、東口はどこですか。", "Scusi, dov'è l'uscita est?"),
        ("B", "東口ですか。この道をまっすぐ行って、右です。", "L'uscita est? Vada dritto per questa strada, è a destra."),
        ("A", "ありがとうございます。それから、新宿に行きたいです。", "Grazie. E poi vorrei andare a Shinjuku."),
        ("B", "新宿なら、山手線ですね。三番線から乗ってください。", "Per Shinjuku c'è la linea Yamanote. Salga dal binario 3."),
        ("A", "何分ぐらいかかりますか。", "Quanto ci vuole, più o meno?"),
        ("B", "十五分ぐらいです。", "Circa quindici minuti."),
        ("A", "わかりました。どうもありがとうございました。", "Ho capito. Grazie mille."),
        ("B", "いいえ。お気をつけて。", "Di niente. Faccia attenzione."),
    ]),
    ("コンビニで · Al konbini", [
        ("B", "いらっしゃいませ。", "Benvenuto."),
        ("A", "すみません、お茶はどこですか。", "Scusi, dov'è il tè?"),
        ("B", "お茶はあちらの冷蔵庫にあります。", "Il tè è in quel frigorifero là."),
        ("A", "これをください。", "Prendo questo."),
        ("B", "百五十円です。袋はご利用ですか。", "Sono 150 yen. Le serve una busta?"),
        ("A", "いいえ、大丈夫です。", "No, va bene così."),
        ("B", "ありがとうございました。", "Grazie."),
    ]),
]

VOCI = {"A": dict(half_tone=0.0, speed=0.95), "B": dict(half_tone=4.0, speed=0.95)}
SR = 48000
PAUSA = 0.8
PAUSA_SCENA = 2.0
INIZIO = 1.5
FONT = "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"


def tempo(s):
    ms = int(round(s * 1000))
    h, ms = divmod(ms, 3600000)
    m, ms = divmod(ms, 60000)
    sec, ms = divmod(ms, 1000)
    return f"{h:02}:{m:02}:{sec:02},{ms:03}"


def main(out):
    os.makedirs(out, exist_ok=True)
    pezzi = [np.zeros(int(INIZIO * SR), dtype=np.float64)]
    t = INIZIO
    ja, it, titoli = [], [], []
    for n, (titolo, battute) in enumerate(SCENE):
        if n > 0:
            pezzi.append(np.zeros(int(PAUSA_SCENA * SR)))
            t += PAUSA_SCENA
        titoli.append((t, titolo))
        for voce, testo_ja, testo_it in battute:
            x, sr = pyopenjtalk.tts(testo_ja, **VOCI[voce])
            assert sr == SR
            durata = len(x) / SR
            ja.append((t, t + durata, testo_ja))
            it.append((t, t + durata, testo_it))
            pezzi.append(x)
            pezzi.append(np.zeros(int(PAUSA * SR)))
            t += durata + PAUSA
    audio = np.clip(np.concatenate(pezzi), -32768, 32767).astype(np.int16)
    totale = len(audio) / SR + 1.0
    with wave.open(os.path.join(out, "audio.wav"), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(audio.tobytes())
    for nome, righe in (("ja.srt", ja), ("it.srt", it)):
        with open(os.path.join(out, nome), "w", encoding="utf-8") as f:
            for i, (a, b, testo) in enumerate(righe, 1):
                f.write(f"{i}\n{tempo(a)} --> {tempo(b)}\n{testo}\n\n")
    # video: sfondo scuro, titolo della scena che cambia, nome dell'app in basso
    filtri = []
    for i, (inizio, titolo) in enumerate(titoli):
        fine = titoli[i + 1][0] if i + 1 < len(titoli) else totale + 1
        filtri.append(
            f"drawtext=fontfile={FONT}:text='{titolo}':fontcolor=0xF2EFE8:fontsize=56:"
            f"x=(w-text_w)/2:y=(h-text_h)/2-30:enable='between(t,{inizio:.2f},{fine:.2f})'"
        )
    filtri.append(
        f"drawtext=fontfile={FONT}:text='Nihongo · episodio di prova':fontcolor=0xA3A7B3:fontsize=26:"
        f"x=(w-text_w)/2:y=h-90"
    )
    mkv = os.path.join(out, "Nihongo - episodio di prova.mkv")
    cmd = [
        "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
        "-f", "lavfi", "-i", f"color=c=0x121318:s=1280x720:r=24:d={totale:.2f}",
        "-i", os.path.join(out, "audio.wav"),
        "-i", os.path.join(out, "ja.srt"),
        "-i", os.path.join(out, "it.srt"),
        "-map", "0:v", "-map", "1:a", "-map", "2", "-map", "3",
        "-vf", ",".join(filtri),
        "-c:v", "libx264", "-preset", "veryfast", "-crf", "30", "-pix_fmt", "yuv420p",
        "-c:a", "aac", "-b:a", "96k",
        "-c:s", "srt",
        "-metadata", "title=Nihongo - episodio di prova",
        "-metadata:s:a:0", "language=jpn",
        "-metadata:s:s:0", "language=jpn", "-metadata:s:s:0", "title=日本語",
        "-metadata:s:s:1", "language=ita", "-metadata:s:s:1", "title=Italiano",
        "-shortest", mkv,
    ]
    subprocess.run(cmd, check=True)
    print(f"OK: {mkv} ({totale:.1f} s, {len(ja)} battute)")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "/tmp/demo")
