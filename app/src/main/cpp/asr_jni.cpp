// Ponte fra Kotlin (app.nihongo.asr.WhisperNativo) e il trascrittore C++.
// Niente richiami da C++ verso Java: l'avanzamento si legge a intervalli (progresso), l'annullamento e'
// un flag atomico (annulla). I testi tornano come byte UTF-8: li decodifica Kotlin, cosi' un carattere
// strano non manda in crash la JVM.
#include <jni.h>

#include <atomic>
#include <cstring>
#include <mutex>
#include <string>

#include "asr_core.h"
#include "whisper.h"

namespace {

struct Maniglia {
    nasr::Trascrittore t;
    std::atomic<bool> stop{false};
    std::atomic<int> millesimi{0};
    std::string errore;
};

std::mutex g_mutex;
std::string g_errore_apertura;
std::string g_registro;  // ultime righe di log di whisper.cpp, per i rapporti d'errore

void registra(enum ggml_log_level, const char * testo, void *) {
    if (!testo) return;
    std::lock_guard<std::mutex> l(g_mutex);
    g_registro += testo;
    if (g_registro.size() > 24000) g_registro.erase(0, g_registro.size() - 16000);
}

std::string stringa(JNIEnv * env, jstring s) {
    if (!s) return "";
    const char * c = env->GetStringUTFChars(s, nullptr);
    std::string r = c ? c : "";
    if (c) env->ReleaseStringUTFChars(s, c);
    return r;
}

jbyteArray byte_utf8(JNIEnv * env, const std::string & s) {
    jbyteArray a = env->NewByteArray(static_cast<jsize>(s.size()));
    if (a && !s.empty()) env->SetByteArrayRegion(a, 0, static_cast<jsize>(s.size()), reinterpret_cast<const jbyte *>(s.data()));
    return a;
}

Maniglia * maniglia(jlong h) {
    return reinterpret_cast<Maniglia *>(h);
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_app_nihongo_asr_WhisperNativo_apri(JNIEnv * env, jclass, jstring modello, jstring vad) {
    whisper_log_set(registra, nullptr);
    auto * m = new Maniglia();
    std::string err;
    if (!m->t.apri(stringa(env, modello), stringa(env, vad), err)) {
        {
            std::lock_guard<std::mutex> l(g_mutex);
            g_errore_apertura = err;
        }
        delete m;
        return 0;
    }
    return reinterpret_cast<jlong>(m);
}

JNIEXPORT jbyteArray JNICALL Java_app_nihongo_asr_WhisperNativo_erroreApertura(JNIEnv * env, jclass) {
    std::lock_guard<std::mutex> l(g_mutex);
    return byte_utf8(env, g_errore_apertura);
}

JNIEXPORT jbyteArray JNICALL Java_app_nihongo_asr_WhisperNativo_registro(JNIEnv * env, jclass) {
    std::lock_guard<std::mutex> l(g_mutex);
    return byte_utf8(env, g_registro);
}

JNIEXPORT jbyteArray JNICALL Java_app_nihongo_asr_WhisperNativo_info(JNIEnv * env, jclass, jlong h) {
    Maniglia * m = maniglia(h);
    return byte_utf8(env, m ? m->t.info() : std::string("nessun modello"));
}

// pcm: ByteBuffer diretto con n float (ordine nativo), mono, 16 kHz.
JNIEXPORT jbyteArray JNICALL Java_app_nihongo_asr_WhisperNativo_trascrivi(
        JNIEnv * env, jclass, jlong h, jobject pcm, jint n,
        jint threads, jint beam, jfloat soglia_vad, jint silenzio_ms, jfloat max_parlato_s,
        jint unisci_ms, jfloat max_gruppo_s) {
    Maniglia * m = maniglia(h);
    if (!m) return nullptr;
    m->stop = false;
    m->millesimi = 0;
    m->errore.clear();
    const auto * dati = static_cast<const float *>(env->GetDirectBufferAddress(pcm));
    const jlong cap = env->GetDirectBufferCapacity(pcm);
    if (!dati || n < 0 || cap < static_cast<jlong>(n) * 4) {
        m->errore = "buffer audio non valido";
        return nullptr;
    }
    nasr::Opzioni o;
    o.threads = threads;
    o.beam = beam;
    o.soglia_vad = soglia_vad;
    o.silenzio_vad_ms = silenzio_ms;
    o.max_parlato_s = max_parlato_s;
    o.unisci_ms = unisci_ms;
    o.max_gruppo_s = max_gruppo_s;
    nasr::Esito e;
    const bool ok = m->t.trascrivi(dati, n, o,
        [m](float f) { m->millesimi = static_cast<int>(f * 1000); },
        [m]() { return m->stop.load(); },
        e);
    if (!ok) {
        m->errore = e.errore;
        return nullptr;
    }
    return byte_utf8(env, nasr::in_tsv(e, n / 16000.0));
}

// Quello che Giuseppe ha detto al microfono. pcm come sopra; lingue: codici separati da virgola ("it,ja");
// preferita: la lingua che Misaki si aspetta ("" = nessuna), scelta quando il modello e' incerto.
JNIEXPORT jbyteArray JNICALL Java_app_nihongo_asr_WhisperNativo_ascolta(
        JNIEnv * env, jclass, jlong h, jobject pcm, jint n, jint threads, jstring lingue, jstring preferita) {
    Maniglia * m = maniglia(h);
    if (!m) return nullptr;
    m->stop = false;
    m->millesimi = 0;
    m->errore.clear();
    const auto * dati = static_cast<const float *>(env->GetDirectBufferAddress(pcm));
    const jlong cap = env->GetDirectBufferCapacity(pcm);
    if (!dati || n < 0 || cap < static_cast<jlong>(n) * 4) {
        m->errore = "buffer audio non valido";
        return nullptr;
    }
    nasr::OpzioniVoce o;
    o.threads = threads;
    o.lingue.clear();
    const std::string elenco = stringa(env, lingue);
    for (size_t a = 0; a <= elenco.size();) {
        size_t z = elenco.find(',', a);
        if (z == std::string::npos) z = elenco.size();
        if (z > a) o.lingue.push_back(elenco.substr(a, z - a));
        a = z + 1;
    }
    o.preferita = stringa(env, preferita);
    nasr::EsitoVoce e;
    const bool ok = m->t.ascolta(dati, n, o, [m]() { return m->stop.load(); }, e);
    if (!ok) {
        m->errore = e.errore;
        return nullptr;
    }
    return byte_utf8(env, nasr::in_tsv(e, n / 16000.0));
}

JNIEXPORT jint JNICALL Java_app_nihongo_asr_WhisperNativo_progresso(JNIEnv *, jclass, jlong h) {
    Maniglia * m = maniglia(h);
    return m ? m->millesimi.load() : 0;
}

JNIEXPORT void JNICALL Java_app_nihongo_asr_WhisperNativo_annulla(JNIEnv *, jclass, jlong h) {
    Maniglia * m = maniglia(h);
    if (m) m->stop = true;
}

JNIEXPORT jbyteArray JNICALL Java_app_nihongo_asr_WhisperNativo_errore(JNIEnv * env, jclass, jlong h) {
    Maniglia * m = maniglia(h);
    return byte_utf8(env, m ? m->errore : std::string());
}

JNIEXPORT void JNICALL Java_app_nihongo_asr_WhisperNativo_chiudi(JNIEnv *, jclass, jlong h) {
    delete maniglia(h);
}

}  // extern "C"
