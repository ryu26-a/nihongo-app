// Trascrizione dell'audio degli episodi con whisper.cpp (modello Anime Whisper), sul telefono.
// Questo file non sa nulla di Android: lo usano sia il ponte JNI dell'app sia il banco di prova
// (tools/asr/prova.cpp), cosi' quello che si prova in CI e' lo stesso codice che gira sul Pixel.
//
// Come lavora (scelto con il banco di prova, vedi docs/SVILUPPO.md): Silero VAD trova dove si parla;
// i tratti di parlato vicini si raggruppano (pochi secondi); ogni gruppo si fa ascoltare da solo al
// modello, senza tempi. Anime Whisper e' addestrato su battute singole: su finestre lunghe di 30 s salta
// pezzi e scrive caratteri strani all'inizio, battuta per battuta invece sbaglia pochissimo.
#pragma once

#include <cstdint>
#include <functional>
#include <string>
#include <vector>

struct whisper_context;

namespace nasr {

// Un gruppo di parlato trascritto, con i tempi sulla linea del tempo del pezzo d'audio.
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
    int beam = 0;                // 0 = greedy, 2..8 = beam search
    float soglia_vad = 0.5f;
    int silenzio_vad_ms = 100;   // pausa minima che chiude un tratto di parlato per il VAD
    float max_parlato_s = 15.0f; // il VAD spezza il parlato continuo piu' lungo di cosi'
    int unisci_ms = 300;         // tratti separati da una pausa piu' corta di cosi' finiscono nello stesso gruppo...
    float max_gruppo_s = 10.0f;  // ...purche' il gruppo non superi questa durata
};

struct Esito {
    std::vector<Segmento> segmenti;
    std::vector<Voce> voci;
    int passate = 0;             // gruppi fatti ascoltare al modello (una passata dell'encoder ciascuno)
    double ms_encoder = 0, ms_decoder = 0, ms_totale = 0;
    std::string errore;
};

// Il risultato in righe di testo (una per segmento "S", una per tratto di parlato "V", misure in "#"):
// la stessa forma la legge SottotitoliAudio.leggi() in Java, nell'app e nel banco di prova.
std::string in_tsv(const Esito & e, double durata_s);

// Toglie in fondo a s l'inizio di un carattere UTF-8 rimasto a meta' (whisper lavora a pezzi di byte:
// se si ferma a meta' di un kanji, il pezzo finale non e' testo valido).
void togli_coda_monca(std::string & s);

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
    whisper_context * ctx = nullptr;
    std::string vad_path;
};

}  // namespace nasr
