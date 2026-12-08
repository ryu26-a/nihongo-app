#include "asr_core.h"

#include "whisper.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <sstream>

namespace nasr {

namespace {

struct Richiami {
    const std::function<void(float)> * progresso = nullptr;
    const std::function<bool()> * annulla = nullptr;
    int encoder = 0;     // passate dell'encoder (una ogni finestra di audio)
    float base = 0;      // strategia 1: progresso gia' fatto
    float peso = 1;      // strategia 1: quota del pezzo in corso
};

bool fermati(void * ud) {
    auto * r = static_cast<Richiami *>(ud);
    return r->annulla && *r->annulla && (*r->annulla)();
}

void avanza(Richiami * r, float f) {
    if (r->progresso && *r->progresso) (*r->progresso)(std::min(1.0f, std::max(0.0f, f)));
}

bool prima_dell_encoder(whisper_context *, whisper_state *, void * ud) {
    auto * r = static_cast<Richiami *>(ud);
    r->encoder++;
    return !fermati(ud);
}

whisper_full_params parametri(const Opzioni & o) {
    whisper_full_params p = whisper_full_default_params(o.beam > 1 ? WHISPER_SAMPLING_BEAM_SEARCH : WHISPER_SAMPLING_GREEDY);
    p.n_threads = std::max(1, o.threads);
    p.language = "ja";
    p.detect_language = false;
    p.translate = false;
    // La scheda di Anime Whisper avverte: con un prompt iniziale inventa frasi. Quindi niente testo
    // precedente come contesto, e nessun prompt.
    p.no_context = true;
    p.initial_prompt = nullptr;
    p.print_progress = false;
    p.print_realtime = false;
    p.print_timestamps = false;
    p.print_special = false;
    p.suppress_blank = true;
    if (o.beam > 1) p.beam_search.beam_size = o.beam;
    return p;
}

double ms_da(std::chrono::steady_clock::time_point t) {
    return std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t).count();
}

// Testo del segmento i e somma delle probabilita' dei suoi token di testo (i token speciali e i tempi
// hanno id >= eot e restano fuori).
void testo_e_probabilita(whisper_context * ctx, int i, std::string & testo, double & somma, int & conta) {
    const char * s = whisper_full_get_segment_text(ctx, i);
    if (s) testo += s;
    const whisper_token eot = whisper_token_eot(ctx);
    const int nt = whisper_full_n_tokens(ctx, i);
    for (int j = 0; j < nt; ++j) {
        if (whisper_full_get_token_id(ctx, i, j) >= eot) continue;
        somma += whisper_full_get_token_p(ctx, i, j);
        ++conta;
    }
}

// Quanti byte in fondo a s sono l'inizio di un carattere UTF-8 non finito.
size_t coda_monca(const std::string & s) {
    const size_t n = s.size();
    for (size_t k = 1; k <= 3 && k <= n; ++k) {
        const unsigned char c = static_cast<unsigned char>(s[n - k]);
        if ((c & 0xC0) == 0x80) continue;           // byte di continuazione: si guarda piu' indietro
        size_t serve = 1;
        if ((c & 0xE0) == 0xC0) serve = 2;
        else if ((c & 0xF0) == 0xE0) serve = 3;
        else if ((c & 0xF8) == 0xF0) serve = 4;
        return serve > k ? k : 0;
    }
    return 0;
}

// I token di whisper sono pezzi di byte: un kanji puo' finire a cavallo di due segmenti. Si sposta la
// coda monca all'inizio del segmento dopo, cosi' ogni testo e' UTF-8 intero.
void ricuci_utf8(std::vector<Segmento> & v) {
    for (size_t i = 0; i + 1 < v.size(); ++i) {
        const size_t k = coda_monca(v[i].testo);
        if (k == 0) continue;
        v[i + 1].testo.insert(0, v[i].testo, v[i].testo.size() - k, k);
        v[i].testo.resize(v[i].testo.size() - k);
    }
}

}  // namespace

std::string in_tsv(const Esito & e, double durata_s) {
    std::ostringstream o;
    char buf[256];
    std::snprintf(buf, sizeof buf, "# audio_s=%.1f totale_ms=%.0f encoder_ms=%.0f decoder_ms=%.0f passate=%d segmenti=%zu voci=%zu\n",
                  durata_s, e.ms_totale, e.ms_encoder, e.ms_decoder, e.passate, e.segmenti.size(), e.voci.size());
    o << buf;
    for (const auto & s : e.segmenti) {
        std::string testo = s.testo;
        for (char & c : testo) if (c == '\t' || c == '\n' || c == '\r') c = ' ';
        std::snprintf(buf, sizeof buf, "S\t%lld\t%lld\t%.3f\t", static_cast<long long>(s.t0), static_cast<long long>(s.t1), s.p);
        o << buf << testo << '\n';
    }
    for (const auto & v : e.voci) {
        std::snprintf(buf, sizeof buf, "V\t%lld\t%lld\n", static_cast<long long>(v.t0), static_cast<long long>(v.t1));
        o << buf;
    }
    return o.str();
}

Trascrittore::~Trascrittore() {
    if (ctx) whisper_free(ctx);
}

bool Trascrittore::apri(const std::string & modello, const std::string & vad, std::string & errore) {
    if (ctx) {
        whisper_free(ctx);
        ctx = nullptr;
    }
    FILE * f = std::fopen(vad.c_str(), "rb");
    if (!f) {
        errore = "manca il file del VAD: " + vad;
        return false;
    }
    std::fclose(f);
    whisper_context_params cp = whisper_context_default_params();
    cp.use_gpu = false;
    cp.flash_attn = true;
    ctx = whisper_init_from_file_with_params(modello.c_str(), cp);
    if (!ctx) {
        errore = "non riesco a caricare il modello: " + modello;
        return false;
    }
    vad_path = vad;
    return true;
}

std::string Trascrittore::info() const {
    if (!ctx) return "nessun modello";
    std::ostringstream s;
    s << whisper_model_type_readable(ctx)
      << " · strati encoder " << whisper_model_n_audio_layer(ctx)
      << " · decoder " << whisper_model_n_text_layer(ctx)
      << " · vocabolario " << whisper_model_n_vocab(ctx)
      << " · ftype " << whisper_model_ftype(ctx)
      << " · " << whisper_print_system_info();
    return s.str();
}

bool Trascrittore::trascrivi(const float * pcm, int n, const Opzioni & o,
                             const std::function<void(float)> & progresso,
                             const std::function<bool()> & annulla,
                             Esito & esito) {
    esito = Esito();
    if (!ctx) {
        esito.errore = "modello non aperto";
        return false;
    }
    if (n <= 0) return true;
    Richiami cb;
    cb.progresso = &progresso;
    cb.annulla = &annulla;
    whisper_reset_timings(ctx);
    const auto t = std::chrono::steady_clock::now();
    const bool ok = o.strategia == 1 ? strategia1(pcm, n, o, esito, &cb) : strategia0(pcm, n, o, esito, &cb);
    esito.ms_totale = ms_da(t);
    if (whisper_timings * tm = whisper_get_timings(ctx)) {
        // sono medie per passata: si riportano al totale con il numero di passate dell'encoder
        esito.ms_encoder = tm->encode_ms * cb.encoder;
        esito.ms_decoder = esito.ms_totale - esito.ms_encoder;
        delete tm;
    }
    esito.passate = cb.encoder;
    ricuci_utf8(esito.segmenti);
    if (ok) avanza(&cb, 1.0f);
    return ok;
}

bool Trascrittore::strategia0(const float * pcm, int n, const Opzioni & o, Esito & esito, void * cbp) {
    auto * cb = static_cast<Richiami *>(cbp);
    whisper_full_params p = parametri(o);
    p.no_timestamps = !o.tempi;
    p.vad = true;
    p.vad_model_path = vad_path.c_str();
    p.vad_params = whisper_vad_default_params();
    p.vad_params.threshold = o.soglia_vad;
    p.vad_params.min_silence_duration_ms = o.silenzio_vad_ms;
    p.vad_params.max_speech_duration_s = o.max_battuta_s;
    p.progress_callback = [](whisper_context *, whisper_state *, int prog, void * ud) {
        avanza(static_cast<Richiami *>(ud), prog / 100.0f);
    };
    p.progress_callback_user_data = cb;
    p.abort_callback = fermati;
    p.abort_callback_user_data = cb;
    p.encoder_begin_callback = prima_dell_encoder;
    p.encoder_begin_callback_user_data = cb;

    const int r = whisper_full(ctx, p, pcm, n);
    if (fermati(cb)) {
        esito.errore = "annullato";
        return false;
    }
    if (r != 0) {
        esito.errore = "whisper_full: errore " + std::to_string(r);
        return false;
    }
    const int ns = whisper_full_n_segments(ctx);
    for (int i = 0; i < ns; ++i) {
        Segmento s;
        s.t0 = whisper_full_get_segment_t0(ctx, i) * 10;
        s.t1 = whisper_full_get_segment_t1(ctx, i) * 10;
        double somma = 0;
        int conta = 0;
        testo_e_probabilita(ctx, i, s.testo, somma, conta);
        s.p = conta ? static_cast<float>(somma / conta) : 0.0f;
        esito.segmenti.push_back(s);
    }
    const int nv = whisper_full_n_vad_segments(ctx);
    for (int i = 0; i < nv; ++i) {
        esito.voci.push_back({whisper_full_get_vad_segment_t0(ctx, i) * 10, whisper_full_get_vad_segment_t1(ctx, i) * 10});
    }
    return true;
}

bool Trascrittore::strategia1(const float * pcm, int n, const Opzioni & o, Esito & esito, void * cbp) {
    auto * cb = static_cast<Richiami *>(cbp);

    whisper_vad_context_params vcp = whisper_vad_default_context_params();
    vcp.n_threads = std::max(1, o.threads);
    vcp.use_gpu = false;
    whisper_vad_context * vctx = whisper_vad_init_from_file_with_params(vad_path.c_str(), vcp);
    if (!vctx) {
        esito.errore = "non riesco a caricare il VAD";
        return false;
    }
    whisper_vad_params vp = whisper_vad_default_params();
    vp.threshold = o.soglia_vad;
    vp.min_silence_duration_ms = o.silenzio_vad_ms;
    vp.max_speech_duration_s = o.max_battuta_s;
    whisper_vad_segments * vs = whisper_vad_segments_from_samples(vctx, vp, pcm, n);
    std::vector<Voce> battute;
    if (vs) {
        const int nv = whisper_vad_segments_n_segments(vs);
        for (int i = 0; i < nv; ++i) {
            Voce v;
            v.t0 = static_cast<int64_t>(whisper_vad_segments_get_segment_t0(vs, i)) * 10;
            v.t1 = static_cast<int64_t>(whisper_vad_segments_get_segment_t1(vs, i)) * 10;
            esito.voci.push_back(v);
            if (!battute.empty() && v.t0 - battute.back().t1 < o.unisci_ms &&
                v.t1 - battute.back().t0 <= static_cast<int64_t>(o.max_battuta_s * 1000)) {
                battute.back().t1 = v.t1;
            } else {
                battute.push_back(v);
            }
        }
        whisper_vad_free_segments(vs);
    }
    whisper_vad_free(vctx);
    if (!vs) {
        esito.errore = "il VAD non ha funzionato";
        return false;
    }
    avanza(cb, 0.02f);

    whisper_full_params p = parametri(o);
    p.no_timestamps = true;
    p.single_segment = true;
    p.vad = false;
    p.abort_callback = fermati;
    p.abort_callback_user_data = cb;
    p.encoder_begin_callback = prima_dell_encoder;
    p.encoder_begin_callback_user_data = cb;

    std::vector<float> buf;
    const int margine = WHISPER_SAMPLE_RATE / 10;  // 100 ms di respiro prima e dopo la battuta
    for (size_t k = 0; k < battute.size(); ++k) {
        if (fermati(cb)) {
            esito.errore = "annullato";
            return false;
        }
        const Voce & b = battute[k];
        const int a = std::max(0, static_cast<int>(b.t0 * WHISPER_SAMPLE_RATE / 1000) - margine);
        const int z = std::min(n, static_cast<int>(b.t1 * WHISPER_SAMPLE_RATE / 1000) + margine);
        if (z > a) {
            buf.assign(pcm + a, pcm + z);
            // le battute brevissime ("はい") si allungano con un po' di silenzio: sotto 1 s whisper rende male
            if (static_cast<int>(buf.size()) < WHISPER_SAMPLE_RATE) buf.resize(WHISPER_SAMPLE_RATE, 0.0f);
            p.audio_ctx = o.audio_ctx < 0
                ? std::min(1500, static_cast<int>(std::ceil(buf.size() * 50.0 / WHISPER_SAMPLE_RATE)) + 64)
                : o.audio_ctx;
            const int r = whisper_full(ctx, p, buf.data(), static_cast<int>(buf.size()));
            if (fermati(cb)) {
                esito.errore = "annullato";
                return false;
            }
            if (r != 0) {
                esito.errore = "whisper_full: errore " + std::to_string(r);
                return false;
            }
            Segmento s;
            s.t0 = b.t0;
            s.t1 = b.t1;
            double somma = 0;
            int conta = 0;
            const int ns = whisper_full_n_segments(ctx);
            for (int i = 0; i < ns; ++i) testo_e_probabilita(ctx, i, s.testo, somma, conta);
            s.p = conta ? static_cast<float>(somma / conta) : 0.0f;
            if (!s.testo.empty()) esito.segmenti.push_back(s);
        }
        avanza(cb, 0.02f + 0.98f * (k + 1) / battute.size());
    }
    return true;
}

}  // namespace nasr
