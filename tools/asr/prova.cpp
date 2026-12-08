// Banco di prova della trascrizione: lo stesso asr_core.cpp dell'app, su un WAV a 16 kHz.
// Uso: prova --modello m.bin --vad vad.bin --audio a.wav --out r.tsv [--strategia 0|1] [--tempi 0|1]
//            [--ctx 0|-1|N] [--beam N] [--threads N] [--soglia 0.5] [--silenzio 100] [--unisci 0]
// Scrive in r.tsv: righe "S<TAB>t0<TAB>t1<TAB>p<TAB>testo" (segmenti), "V<TAB>t0<TAB>t1" (parlato del VAD)
// e "#" con le misure (tempi, passate dell'encoder).
#include "asr_core.h"

#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <string>
#include <vector>

static bool leggi_wav(const std::string & path, std::vector<float> & out) {
    std::ifstream f(path, std::ios::binary);
    if (!f) return false;
    std::vector<char> b((std::istreambuf_iterator<char>(f)), std::istreambuf_iterator<char>());
    if (b.size() < 44 || std::memcmp(b.data(), "RIFF", 4) != 0 || std::memcmp(b.data() + 8, "WAVE", 4) != 0) return false;
    size_t pos = 12;
    int canali = 0, bits = 0, sr = 0;
    while (pos + 8 <= b.size()) {
        const char * id = b.data() + pos;
        uint32_t len;
        std::memcpy(&len, b.data() + pos + 4, 4);
        pos += 8;
        if (std::memcmp(id, "fmt ", 4) == 0) {
            uint16_t ch, bps;
            uint32_t rate;
            std::memcpy(&ch, b.data() + pos + 2, 2);
            std::memcpy(&rate, b.data() + pos + 4, 4);
            std::memcpy(&bps, b.data() + pos + 14, 2);
            canali = ch;
            sr = static_cast<int>(rate);
            bits = bps;
        } else if (std::memcmp(id, "data", 4) == 0) {
            if (canali != 1 || bits != 16 || sr != 16000) {
                std::fprintf(stderr, "serve un WAV mono 16 bit 16 kHz (trovato %d canali, %d bit, %d Hz)\n", canali, bits, sr);
                return false;
            }
            const size_t n = std::min<size_t>(len, b.size() - pos) / 2;
            out.resize(n);
            for (size_t i = 0; i < n; ++i) {
                int16_t v;
                std::memcpy(&v, b.data() + pos + 2 * i, 2);
                out[i] = v / 32768.0f;
            }
            return true;
        }
        pos += len + (len & 1);
    }
    return false;
}

int main(int argc, char ** argv) {
    std::string modello, vad, audio, out = "risultato.tsv";
    nasr::Opzioni o;
    for (int i = 1; i + 1 < argc; i += 2) {
        const std::string k = argv[i], v = argv[i + 1];
        if (k == "--modello") modello = v;
        else if (k == "--vad") vad = v;
        else if (k == "--audio") audio = v;
        else if (k == "--out") out = v;
        else if (k == "--strategia") o.strategia = std::atoi(v.c_str());
        else if (k == "--tempi") o.tempi = std::atoi(v.c_str()) != 0;
        else if (k == "--ctx") o.audio_ctx = std::atoi(v.c_str());
        else if (k == "--beam") o.beam = std::atoi(v.c_str());
        else if (k == "--threads") o.threads = std::atoi(v.c_str());
        else if (k == "--soglia") o.soglia_vad = static_cast<float>(std::atof(v.c_str()));
        else if (k == "--silenzio") o.silenzio_vad_ms = std::atoi(v.c_str());
        else if (k == "--unisci") o.unisci_ms = std::atoi(v.c_str());
        else {
            std::fprintf(stderr, "opzione sconosciuta: %s\n", k.c_str());
            return 2;
        }
    }
    std::vector<float> pcm;
    if (!leggi_wav(audio, pcm)) {
        std::fprintf(stderr, "non riesco a leggere %s\n", audio.c_str());
        return 1;
    }
    nasr::Trascrittore t;
    std::string err;
    const auto t0 = std::chrono::steady_clock::now();
    if (!t.apri(modello, vad, err)) {
        std::fprintf(stderr, "%s\n", err.c_str());
        return 1;
    }
    const double ms_apri = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
    std::fprintf(stderr, "modello: %s\n", t.info().c_str());

    int ultimo = -1;
    nasr::Esito e;
    const bool ok = t.trascrivi(pcm.data(), static_cast<int>(pcm.size()), o,
        [&](float f) {
            const int pc = static_cast<int>(f * 100);
            if (pc / 10 != ultimo / 10) {
                std::fprintf(stderr, "  %d%%\n", pc);
                ultimo = pc;
            }
        },
        [] { return false; }, e);
    if (!ok) {
        std::fprintf(stderr, "errore: %s\n", e.errore.c_str());
        return 1;
    }
    FILE * f = std::fopen(out.c_str(), "w");
    if (!f) return 1;
    const double durata = pcm.size() / 16000.0;
    std::fprintf(f, "# audio_s=%.1f apri_ms=%.0f totale_ms=%.0f encoder_ms=%.0f decoder_ms=%.0f passate=%d segmenti=%zu voci=%zu\n",
                 durata, ms_apri, e.ms_totale, e.ms_encoder, e.ms_decoder, e.passate, e.segmenti.size(), e.voci.size());
    for (const auto & s : e.segmenti) {
        std::string testo = s.testo;
        for (char & c : testo) if (c == '\t' || c == '\n' || c == '\r') c = ' ';
        std::fprintf(f, "S\t%lld\t%lld\t%.3f\t%s\n", static_cast<long long>(s.t0), static_cast<long long>(s.t1), s.p, testo.c_str());
    }
    for (const auto & v : e.voci) {
        std::fprintf(f, "V\t%lld\t%lld\n", static_cast<long long>(v.t0), static_cast<long long>(v.t1));
    }
    std::fclose(f);
    std::fprintf(stderr, "fatto: %.1f s di audio in %.1f s (encoder %.1f s, %d passate)\n",
                 durata, e.ms_totale / 1000, e.ms_encoder / 1000, e.passate);
    return 0;
}
