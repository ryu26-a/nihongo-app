#!/usr/bin/env python3
"""
Audio di prova per la trascrizione (sottotitoli dall'audio): dialoghi giapponesi sintetici (OpenJTalk)
con tempi e testo noti, pause di lunghezza diversa, un tratto con musica sotto il parlato e un intermezzo
di sola musica (dove un modello debole "inventa" frasi). Tutto scritto e generato da zero: niente audio altrui.

Uscita: <dir>/prova.wav (16 kHz, mono, 16 bit) e <dir>/verita.tsv (inizio_ms, fine_ms, testo).

Uso: pip install pyopenjtalk numpy
     python3 tools/asr/audio_prova.py /cartella/di/uscita
"""
import os
import sys
import wave

import numpy as np
import pyopenjtalk

SR_TTS = 48000
SR = 16000

VOCI = {
    "A": dict(half_tone=0.0, speed=1.0),    # ragazzo
    "B": dict(half_tone=4.0, speed=1.0),    # ragazza
    "C": dict(half_tone=7.0, speed=1.12),   # bambina, veloce
}

# (voce, testo, pausa dopo in secondi). "MUSICA" = intermezzo di sola musica; "SOTTO"/"FINE_SOTTO" = musica
# sotto il parlato da li' in poi.
COPIONE = [
    ("A", "おはよう。今日は早いね。", 0.6),
    ("B", "うん、駅で友達と待ち合わせなの。", 0.3),
    ("A", "どこに行くの？", 0.5),
    ("B", "新宿で映画を見て、それから買い物。", 0.25),
    ("C", "ねえねえ、私も行きたい！", 0.4),
    ("B", "だめだよ、今日は宿題があるでしょう。", 0.8),
    ("C", "えー、ずるい！", 1.2),
    ("A", "まあまあ、来週みんなで行こうか。", 0.5),
    ("C", "本当？約束だよ！", 0.3),
    ("A", "うん、約束。", 1.5),
    ("SOTTO", "", 0.0),
    ("B", "あ、もうこんな時間。電車に遅れちゃう。", 0.4),
    ("A", "気をつけてね。雨が降るかもしれないから、傘を持っていって。", 0.6),
    ("B", "ありがとう。じゃあ、行ってきます！", 0.3),
    ("A", "行ってらっしゃい。", 1.0),
    ("FINE_SOTTO", "", 0.0),
    ("MUSICA", "", 15.0),
    ("A", "すみません、東口はどこですか。", 0.8),
    ("B", "東口ですか。この道をまっすぐ行って、右です。", 0.8),
    ("A", "ありがとうございます。それから、新宿に行きたいです。", 0.8),
    ("B", "新宿なら、山手線ですね。三番線から乗ってください。", 0.8),
    ("A", "何分ぐらいかかりますか。", 0.4),
    ("B", "十五分ぐらいです。", 0.8),
    ("A", "わかりました。どうもありがとうございました。", 2.5),
    ("B", "いらっしゃいませ。", 0.8),
    ("A", "すみません、お茶はどこですか。", 0.6),
    ("B", "お茶はあちらの冷蔵庫にあります。", 0.8),
    ("A", "これをください。", 0.5),
    ("B", "百五十円です。袋はご利用ですか。", 0.6),
    ("A", "いいえ、大丈夫です。", 0.4),
    ("B", "ありがとうございました。", 2.0),
    ("C", "お兄ちゃん、お腹すいた。", 0.5),
    ("A", "晩ご飯は七時だよ。", 0.4),
    ("C", "待てない。何か食べたい。", 0.6),
    ("A", "しょうがないな。りんごでも食べる？", 0.3),
    ("C", "うん！ありがとう！", 1.5),
]


def musica(secondi, sr, volume):
    """Accordi morbidi che cambiano ogni 2 secondi, piu' un fruscio leggero: basta a disturbare il VAD."""
    n = int(secondi * sr)
    t = np.arange(n) / sr
    accordi = [(220.0, 277.18, 329.63), (196.0, 246.94, 293.66), (174.61, 220.0, 261.63), (196.0, 246.94, 311.13)]
    x = np.zeros(n)
    for i in range(0, n, 2 * sr):
        j = min(n, i + 2 * sr)
        tt = t[i:j] - t[i]
        inviluppo = np.minimum(1.0, tt * 8) * np.exp(-tt * 0.6)
        for f in accordi[(i // (2 * sr)) % len(accordi)]:
            x[i:j] += np.sin(2 * np.pi * f * t[i:j]) * inviluppo
            x[i:j] += 0.3 * np.sin(2 * np.pi * 2 * f * t[i:j]) * inviluppo
    rng = np.random.default_rng(7)
    x = x / (np.max(np.abs(x)) + 1e-9) + 0.15 * rng.standard_normal(n)
    return x / (np.max(np.abs(x)) + 1e-9) * volume


def ricampiona_48_16(x):
    """48 kHz -> 16 kHz: passa-basso (sinc finestrato, taglio 7.2 kHz) e uno su tre."""
    taps = 129
    m = np.arange(taps) - (taps - 1) / 2
    fc = 7200.0 / SR_TTS
    h = 2 * fc * np.sinc(2 * fc * m) * np.blackman(taps)
    h /= h.sum()
    y = np.convolve(x, h, mode="same")
    return y[::3]


def bordi_parlato(x, sr):
    """Inizio e fine del parlato vero dentro l'audio di OpenJTalk (che ha un po' di silenzio ai lati)."""
    soglia = np.max(np.abs(x)) * 0.02
    idx = np.nonzero(np.abs(x) > soglia)[0]
    if len(idx) == 0:
        return 0, len(x)
    return int(idx[0]), int(idx[-1]) + 1


def main(out):
    os.makedirs(out, exist_ok=True)
    pezzi = [np.zeros(int(1.0 * SR_TTS))]
    t = 1.0
    verita = []
    sotto = None  # (inizio in campioni a 48k) del tratto con musica sotto
    tratti_sotto = []
    for voce, testo, pausa in COPIONE:
        if voce == "SOTTO":
            sotto = int(round(t * SR_TTS))
            continue
        if voce == "FINE_SOTTO":
            tratti_sotto.append((sotto, int(round(t * SR_TTS))))
            sotto = None
            continue
        if voce == "MUSICA":
            pezzi.append(musica(pausa, SR_TTS, 9000.0))
            t += pausa
            continue
        x, sr = pyopenjtalk.tts(testo, **VOCI[voce])
        assert sr == SR_TTS
        a, b = bordi_parlato(x, sr)
        verita.append((t + a / sr, t + b / sr, testo))
        pezzi.append(x)
        pezzi.append(np.zeros(int(pausa * SR_TTS)))
        t += len(x) / sr + pausa
    audio = np.concatenate(pezzi)
    for a, b in tratti_sotto:
        audio[a:b] += musica((b - a) / SR_TTS, SR_TTS, 2500.0)[: b - a]
    audio16 = ricampiona_48_16(audio)
    picco = np.max(np.abs(audio16))
    if picco > 29000:  # niente saturazione: picco a circa -1 dB
        audio16 = audio16 * (29000.0 / picco)
    audio16 = np.clip(audio16, -32768, 32767).astype(np.int16)
    with wave.open(os.path.join(out, "prova.wav"), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(audio16.tobytes())
    with open(os.path.join(out, "verita.tsv"), "w", encoding="utf-8") as f:
        for a, b, testo in verita:
            f.write(f"{int(round(a * 1000))}\t{int(round(b * 1000))}\t{testo}\n")
    print(f"OK: {len(audio16) / SR:.1f} s, {len(verita)} battute")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "/tmp/asr-prova")
