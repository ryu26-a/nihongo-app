// Trascrizione con whisper.cpp, sul telefono: l'audio degli episodi (modello Anime Whisper) e quello che dice
// Giuseppe al microfono (un Whisper multilingue, italiano e giapponese anche nella stessa frase).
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
    float max_parlato_s = 12.0f; // il VAD spezza il parlato continuo piu' lungo di cosi'
    int unisci_ms = 1500;        // tratti separati da una pausa piu' corta di cosi' finiscono nello stesso gruppo...
    float max_gruppo_s = 12.0f;  // ...purche' il gruppo non superi questa durata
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

// --- Microfono: quello che dice Giuseppe, in italiano o in giapponese, anche mescolati ---
//
// Ogni tratto di parlato si ascolta con una passata sola dell'encoder (la parte che costa) e poi si legge in tutte le
// lingue ammesse, un decoder per lingua (costa poco): cosi' si sa quanto il modello sente ciascuna lingua e quanto e'
// convinta ciascuna lettura, e si sceglie. Se la scelta e' incerta (accento forte, lingue mescolate), anche l'altra
// lettura va a Misaki, che capisce dal senso.

// Una lettura di un tratto in una lingua.
struct Detto {
    int64_t t0 = 0;        // ms nell'audio registrato
    int64_t t1 = 0;        // ms
    std::string lingua;    // codice di whisper ("it", "ja")
    float p_lingua = 0;    // quanto il modello sente questa lingua, fra le sole lingue ammesse (0..1)
    float p = 0;           // probabilita' media dei token di questa lettura (0..1)
    bool valida = false;   // la scrittura torna con la lingua (kana/kanji per il giapponese, lettere latine per l'italiano)
    std::string testo;
};

// Un tratto: la lettura scelta, le altre e se la scelta e' incerta (allora le altre vanno mostrate a Misaki).
struct Tratto {
    Detto scelto;
    std::vector<Detto> altre;
    bool dubbio = false;
};

struct OpzioniVoce {
    int threads = 4;
    std::vector<std::string> lingue{"it", "ja"};  // in quali lingue leggere
    std::string preferita;        // la lingua che Misaki si aspetta: vince a parita'
    float sicura = 0.9f;          // da qui in su la lingua sentita dal modello e' certa...
    float buona = 0.6f;           // ...se anche la sua lettura e' convinta (probabilita' media dei token)
    float soglia_vad = 0.5f;
    int silenzio_vad_ms = 300;
    int unisci_ms = 2000;         // pause piu' corte di cosi' restano nello stesso tratto...
    float max_tratto_s = 25.0f;   // ...che pero' sta sempre in una finestra dell'encoder (30 s)
};

struct EsitoVoce {
    std::vector<Tratto> tratti;
    int passate = 0;              // passate dell'encoder (una per tratto)
    double ms_vad = 0, ms_encoder = 0, ms_decoder = 0, ms_totale = 0;
    std::string errore;
};

// La lettura scelta in righe "D<TAB>t0<TAB>t1<TAB>lingua<TAB>p_lingua<TAB>p<TAB>testo", le altre in righe
// "A<TAB>t0<TAB>t1<TAB>lingua<TAB>p_lingua<TAB>p<TAB>mostra<TAB>testo" (mostra = 1 se la scelta era incerta) e le
// misure in "#": le legge VoceMicrofono in Java.
std::string in_tsv(const EsitoVoce & e, double durata_s);

// La scrittura torna con la lingua? Giapponese: almeno un kana o un kanji; italiano: lettere latine e niente kana/kanji.
bool scrittura_giusta(const std::string & lingua, const std::string & testo);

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

    // Quello che e' stato detto al microfono (pcm come sopra): il VAD trova i tratti di parlato; ognuno si ascolta con
    // una passata dell'encoder e si legge in tutte le lingue di o.lingue, poi si sceglie la lettura (vedi sopra).
    // Niente parlato = esito vuoto, non un errore. annulla() == true ferma il lavoro.
    bool ascolta(const float * pcm, int n, const OpzioniVoce & o,
                 const std::function<bool()> & annulla,
                 EsitoVoce & esito);

    // Descrizione del modello caricato (tipo, strati, quantizzazione), per i registri.
    std::string info() const;

private:
    whisper_context * ctx = nullptr;
    std::string vad_path;
};

}  // namespace nasr
