// Trascrizione dell'audio degli episodi con whisper.cpp (modello Anime Whisper), sul telefono.
// Questo file non sa nulla di Android: lo usano sia il ponte JNI dell'app sia il banco di prova
// (tools/asr/prova.cpp), cosi' quello che si prova in CI e' lo stesso codice che gira sul Pixel.
#pragma once

#include <cstdint>
#include <functional>
#include <string>
#include <vector>

struct whisper_context;

namespace nasr {

// Un pezzo di testo trascritto, con i tempi sulla linea del tempo originale del pezzo d'audio.
struct Segmento {
    int64_t t0 = 0;      // ms
    int64_t t1 = 0;      // ms
    float p = 0;         // probabilita' media dei token di testo (0..1): bassa = il modello tirava a indovinare
    std::string testo;
};

// Dove il VAD (Silero) sente parlare.
struct Voce {
    int64_t t0 = 0;      // ms
    int64_t t1 = 0;      // ms
};

struct Opzioni {
    int threads = 4;
    // 0 = VAD dentro whisper.cpp e tempi chiesti al modello (finestre di 30 s sul solo parlato);
    // 1 = una battuta del VAD alla volta, senza tempi del modello (i tempi sono quelli del VAD).
    int strategia = 0;
    bool tempi = true;           // solo strategia 0
    int audio_ctx = 0;           // solo strategia 1: 0 = finestra intera, -1 = proporzionale alla battuta
    int beam = 0;                // 0 = greedy, 2..8 = beam search
    float soglia_vad = 0.5f;
    int silenzio_vad_ms = 100;   // pausa minima che chiude una battuta per il VAD
    int unisci_ms = 0;           // solo strategia 1: battute piu' vicine di cosi' diventano una
    float max_battuta_s = 20.0f; // il VAD spezza il parlato continuo piu' lungo di cosi'
};

struct Esito {
    std::vector<Segmento> segmenti;
    std::vector<Voce> voci;
    int passate = 0;             // chiamate a whisper_full
    double ms_encoder = 0, ms_decoder = 0, ms_totale = 0;
    std::string errore;
};

// Il risultato in righe di testo (una per segmento "S", una per tratto di parlato "V", misure in "#"):
// la stessa forma la legge SottotitoliAudio.leggi() in Java, nell'app e nel banco di prova.
std::string in_tsv(const Esito & e, double durata_s);

class Trascrittore {
public:
    Trascrittore() = default;
    ~Trascrittore();
    Trascrittore(const Trascrittore &) = delete;
    Trascrittore & operator=(const Trascrittore &) = delete;

    // modello = file ggml di whisper; vad = file ggml di Silero VAD.
    bool apri(const std::string & modello, const std::string & vad, std::string & errore);

    // pcm: mono, 16 kHz, float in [-1, 1]. progresso riceve 0..1; annulla() == true ferma il lavoro.
    bool trascrivi(const float * pcm, int n, const Opzioni & o,
                   const std::function<void(float)> & progresso,
                   const std::function<bool()> & annulla,
                   Esito & esito);

    // Descrizione del modello caricato (tipo, strati, quantizzazione), per i registri.
    std::string info() const;

private:
    bool strategia0(const float * pcm, int n, const Opzioni & o, Esito & esito, void * cb);
    bool strategia1(const float * pcm, int n, const Opzioni & o, Esito & esito, void * cb);

    whisper_context * ctx = nullptr;
    std::string vad_path;
};

}  // namespace nasr
