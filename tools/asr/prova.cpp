// Banco di prova della trascrizione: lo stesso asr_core.cpp dell'app, su un WAV a 16 kHz.
// Uso: prova --modello m.bin --vad vad.bin --audio a.wav --out r.tsv [--threads N] [--beam N]
//            [--soglia 0.5] [--silenzio 100] [--parlato 15] [--unisci 300] [--gruppo 10]
// Scrive in r.tsv: righe "S<TAB>t0<TAB>t1<TAB>p<TAB>testo" (segmenti), "V<TAB>t0<TAB>t1" (parlato del VAD)
// e "#" con le misure (tempi, passate dell'encoder).
//
// Microfono (italiano e giapponese, come nell'app): prova --modello m.bin --vad vad.bin --voce lista.tsv --out r.tsv
// lista.tsv: una riga per audio "nome<TAB>file.wav<TAB>preferita" (preferita: it, ja o -). In r.tsv una riga per
// audio: "nome<TAB>lingue<TAB>sicurezza<TAB>ms<TAB>passate<TAB>testo<TAB>p<TAB>dubbio<TAB>lingue_altre<TAB>p_altre<TAB>
// testo_altre" (lingue dei tratti unite da +; sicurezza e p del primo tratto; le altre letture come le manderebbe l'app).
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

// Il microfono, un audio dopo l'altro con lo stesso modello aperto (come nell'app durante una lezione).
static int voce(nasr::Trascrittore & t, const std::string & lista, const std::string & out, int threads) {
    std::ifstream f(lista);
    if (!f) {
        std::fprintf(stderr, "non riesco a leggere %s\n", lista.c_str());
        return 1;
    }
    FILE * o = std::fopen(out.c_str(), "w");
    if (!o) return 1;
    std::string riga;
    double totale = 0;
    int quanti = 0;
    while (std::getline(f, riga)) {
        if (riga.empty() || riga[0] == '#') continue;
        const size_t a = riga.find('\t');
        const size_t b = a == std::string::npos ? a : riga.find('\t', a + 1);
        if (b == std::string::npos) continue;
        const std::string nome = riga.substr(0, a), wav = riga.substr(a + 1, b - a - 1), pref = riga.substr(b + 1);
        std::vector<float> pcm;
        if (!leggi_wav(wav, pcm)) {
            std::fprintf(stderr, "non riesco a leggere %s\n", wav.c_str());
            continue;
        }
        nasr::OpzioniVoce ov;
        ov.threads = threads;
        ov.preferita = pref == "-" ? "" : pref;
        nasr::EsitoVoce e;
        if (!t.ascolta(pcm.data(), static_cast<int>(pcm.size()), ov, [] { return false; }, e)) {
            std::fprintf(stderr, "%s: errore %s\n", nome.c_str(), e.errore.c_str());
            std::fprintf(o, "%s\t-\t0\t0\t0\t\n", nome.c_str());
            continue;
        }
        std::string lingue, testo, lingue_a, testo_a, p_a;
        bool dubbio = false;
        for (const auto & tr : e.tratti) {
            lingue += (lingue.empty() ? "" : "+") + tr.scelto.lingua;
            testo += (testo.empty() ? "" : " ") + tr.scelto.testo;
            dubbio = dubbio || tr.dubbio;
            for (const auto & a : tr.altre) {
                char pa[16];
                std::snprintf(pa, sizeof pa, "%.2f", a.p);
                lingue_a += (lingue_a.empty() ? "" : "+") + a.lingua + (a.valida ? "" : "?");
                p_a += (p_a.empty() ? "" : "+") + std::string(pa);
                testo_a += (testo_a.empty() ? "" : " | ") + a.testo;
            }
        }
        for (std::string * x : {&testo, &testo_a}) for (char & c : *x) if (c == '\t' || c == '\n' || c == '\r') c = ' ';
        const float sicura = e.tratti.empty() ? 0.0f : e.tratti[0].scelto.p_lingua;
        const float p = e.tratti.empty() ? 0.0f : e.tratti[0].scelto.p;
        std::fprintf(o, "%s\t%s\t%.3f\t%.0f\t%d\t%s\t%.3f\t%d\t%s\t%s\t%s\n", nome.c_str(), lingue.empty() ? "-" : lingue.c_str(),
                     sicura, e.ms_totale, e.passate, testo.c_str(), p, dubbio ? 1 : 0, lingue_a.empty() ? "-" : lingue_a.c_str(),
                     p_a.empty() ? "-" : p_a.c_str(), testo_a.c_str());
        std::fprintf(stderr, "%-8s %4.1f s audio %5.0f ms (vad %.0f, encoder %.0f, decoder %.0f, %d passate) [%s q%.2f p%.2f%s] %s  || %s p%s: %s\n",
                     nome.c_str(), pcm.size() / 16000.0, e.ms_totale, e.ms_vad, e.ms_encoder, e.ms_decoder, e.passate,
                     lingue.c_str(), sicura, p, dubbio ? " DUBBIO" : "", testo.c_str(), lingue_a.c_str(), p_a.c_str(), testo_a.c_str());
        totale += e.ms_totale;
        ++quanti;
    }
    std::fclose(o);
    std::fprintf(stderr, "fatto: %d audio, %.1f s in tutto, media %.0f ms\n", quanti, totale / 1000, quanti ? totale / quanti : 0.0);
    return 0;
}

int main(int argc, char ** argv) {
    std::string modello, vad, audio, lista, out = "risultato.tsv";
    nasr::Opzioni o;
    for (int i = 1; i + 1 < argc; i += 2) {
        const std::string k = argv[i], v = argv[i + 1];
        if (k == "--modello") modello = v;
        else if (k == "--vad") vad = v;
        else if (k == "--audio") audio = v;
        else if (k == "--voce") lista = v;
        else if (k == "--out") out = v;
        else if (k == "--beam") o.beam = std::atoi(v.c_str());
        else if (k == "--threads") o.threads = std::atoi(v.c_str());
        else if (k == "--soglia") o.soglia_vad = static_cast<float>(std::atof(v.c_str()));
        else if (k == "--silenzio") o.silenzio_vad_ms = std::atoi(v.c_str());
        else if (k == "--unisci") o.unisci_ms = std::atoi(v.c_str());
        else if (k == "--parlato") o.max_parlato_s = static_cast<float>(std::atof(v.c_str()));
        else if (k == "--gruppo") o.max_gruppo_s = static_cast<float>(std::atof(v.c_str()));
        else {
            std::fprintf(stderr, "opzione sconosciuta: %s\n", k.c_str());
            return 2;
        }
    }
    std::vector<float> pcm;
    if (lista.empty() && !leggi_wav(audio, pcm)) {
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
    std::fprintf(stderr, "modello: %s (aperto in %.0f ms)\n", t.info().c_str(), ms_apri);
    if (!lista.empty()) return voce(t, lista, out, o.threads);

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
    const std::string tsv = nasr::in_tsv(e, durata);
    std::fwrite(tsv.data(), 1, tsv.size(), f);
    std::fclose(f);
    std::fprintf(stderr, "fatto: %.1f s di audio in %.1f s (encoder %.1f s, %d passate)\n",
                 durata, e.ms_totale / 1000, e.ms_encoder / 1000, e.passate);
    return 0;
}
