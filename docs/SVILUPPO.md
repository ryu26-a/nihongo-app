# Nihongo - note di sviluppo

Stato al 08/12/2026: versione 0.2. Funzionano la conversazione con Misaki-sensei con il quaderno dei progressi (anche
a voce, come colloquio), la Libreria (episodi caricati da Giuseppe, sottotitoli dagli .mkv, da file o **generati
dall'audio sul telefono** con Anime Whisper), il player con furigana e parola toccata, la sezione Kanji (2136 jōyō),
l'interrogazione sugli episodi, l'elenco delle frasi salvate e la scheda **Classe** (lezioni vere con Misaki
professoressa, collegate a episodi, kanji ed esercizi). Le bozze delle schermate approvate da Giuseppe sono
sulla tela "Nihongo — bozze app" su claude.ai.

## Decisioni prese con Giuseppe (06/12/2026)

- App Android vera (Kotlin + Compose), stesso metodo del Salvadanaio: APK da GitHub Actions, Obtainium.
- Gli episodi li carica Giuseppe (file .mkv / .mp4 con audio giapponese). Nessun servizio di streaming:
  i video protetti (Crunchyroll, Netflix, YouTube) non si possono leggere da un'altra app.
- Se il file non ha sottotitoli giapponesi, l'app li genera dall'audio con un riconoscimento vocale che gira sul
  telefono (Anime Whisper, dal 08/12/2026); Claude poi lavora solo sul testo. Le battute generate sono segnate come
  "generati".
- Centro dell'app: l'insegnante **Misaki-sensei** (美咲), donna, giapponese standard cortese (です/ます),
  carattere a meta' tra estrema pazienza ed estremo rigore. Tiene memoria dei progressi per decidere se andare
  avanti o fermarsi ad approfondire.
- Claude via API con la chiave di Giuseppe (piano con crediti API mensili). Sonnet per la conversazione,
  Haiku per le cose rapide (significato di una parola nel contesto). Il modello di Misaki si sceglie nelle Impostazioni.
- Significati delle parole in italiano (online, via Claude). Divisione in parole e furigana senza internet (Kuromoji).
- Tema scuro, accento rosso torii `#E8573E`, testi in italiano.

## Strumenti

- Kotlin 2.1.0, Android Gradle Plugin 8.7.3, Gradle 8.11.1, JDK 17 (come il Salvadanaio).
- Compose BOM 2024.12.01, Material 3, icone extended; lifecycle 2.8.7 (viewmodel-compose, runtime-compose); coroutines 1.9.0.
- Media3 1.5.1 (exoplayer + ui) per il player; Kuromoji 0.9.0 con dizionario IPADIC (circa 13 MB nell'APK).
- `minSdk` 26, `targetSdk` / `compileSdk` 35. Pacchetto `app.nihongo`.
- Nessuna libreria di rete: `HttpURLConnection` + `org.json` verso `https://api.anthropic.com/v1/messages`.
- R8: `-keep class com.atilika.kuromoji.**` OBBLIGATORIO (i dizionari si caricano come risorse relative al pacchetto).

## Struttura del codice (`app/src/main/java/app/nihongo/`)

- `core/` — **Java puro, testabile senza Android** (`tools/coretest/CoreTest.java`, gira anche su GitHub Actions):
  `Cue`, `TextDecoder` (UTF-8/16, Shift_JIS, EUC-JP), `SubtitleParser` (SRT, WebVTT con ruby, ASS/SSA; via cartelli,
  sigle, disegni e doppioni), `MkvReader` (legge le tracce di sottotitoli di testo da un Matroska in un passaggio,
  saltando video e audio; zlib e header stripping; file troncati), `SubtitlePick` (traccia giapponese dal contenuto
  — quota di battute con kana — e traduzione ita/eng; allineamento per sovrapposizione dei tempi), `JapaneseText`
  (kana/kanji, furigana allineati sopra i soli kanji), `Progress` (la regola avanti/fermati), `Curriculum` (le 18 tappe;
  gli id non si cambiano mai: sono le chiavi del quaderno), `KanjiCard`/`KanjiData` (schede e cartelli da
  `assets/kanji`), `KanjiSrs` (ripasso dilazionato), `KanjiQuiz` (domande), `KanjiCount` (frequenze negli episodi),
  `Romaji`, `SottotitoliAudio` (dal testo del modello alle battute: pulizia, frasi inventate, tempi agganciati al
  parlato, battute lunghe spezzate), `Ricampionatore` (sinc a finestra, a flusso), `TagliAudio` (pezzi nei silenzi),
  `Lezioni` (il programma delle 41 lezioni in classe, legate alle tappe; id fissi), `RapportoAsr` (righe del rapporto).
- `ai/`: `Claude` (chiamata alle API), `Misaki` (personaggio, formato, data e ora), `Significati` (parola toccata, Haiku, cache),
  `SchedaKanji` (schede dei kanji degli episodi preparate da Claude Sonnet, controllate e salvate),
  `Parlato` (righe giapponesi da leggere ad alta voce, nomi leggibili delle voci, blocchi della lavagna, furigana,
  pezzi italiano/giapponese per la voce in classe; senza Android, `ParlatoTest` e `ProfessoressaTest`),
  `Professoressa` (Misaki in classe: prompt fisso per lezione, messaggi dell'app, registro di classe).
- `data/`: `SecureStore` (chiave API cifrata con il Keystore), `Settings`, `ChatStore` (conversazioni: Sensei e una per
  lezione in `files/classe/<id>.json`), `Classe` (registro di classe in `files/classe.json`: stato delle lezioni,
  lezioni libere e su episodi, riassunti, contesto a 360 gradi per Misaki),
  `Quaderno` (progressi, errori, parole, frasi, diario in `files/quaderno.json`), `Libreria` (episodi in
  `files/libreria.json`, battute in `files/sottotitoli/<id>_ja.json` e `_tr.json`, copertine in `files/copertine/`).
- `media/`: `Importer` (permesso persistente sul file, durata, analisi .mkv, copertina, sottotitoli da file),
  `Giapponese` (Kuromoji: parole, letture, tipo in italiano), `VoceCheck` (controllo voce), `VoceMisaki` (la voce di Misaki).
- `asr/` (sottotitoli dall'audio): `WhisperNativo` (funzioni native, controllo della CPU prima di caricare la libreria),
  `AudioEpisodio` (MediaExtractor+MediaCodec → mono 16 kHz float in un file), `ModelloAsr` (scaricamento con
  DownloadManager, verifica SHA-256, VAD dall'APK; anche i modelli del microfono), `TrascrizioneService` (servizio in
  primo piano, pezzi, ripresa), `VoceWhisper` (modello del microfono aperto, trascrizione su un thread solo).
  In `media/`: `AscoltoWhisper` (registrazione del microfono unico) accanto ad `Ascoltatore` (Google).
  Codice nativo in `app/src/main/cpp/` (`asr_core` senza Android, `asr_jni`, `CMakeLists.txt`).
- `ui/`: `Theme` (colori `Pal`), `App` (schede + schermate sopra: percorso e player), `Components`.
- `ui/screens/`: `SenseiScreen` (+ `SenseiViewModel`), `ClasseScreen` (scheda Classe, `LezioneScreen`,
  `ClasseViewModel`), `PercorsoScreen`, `LibreriaScreen` (+ `LibreriaViewModel`),
  `PlayerScreen`, `Placeholders` (Ripasso: elenco frasi salvate), `ImpostazioniScreen`.

## Formato delle risposte di Misaki

Imposto nel prompt di sistema (`ai/Misaki.kt`), letto da `SenseiScreen` e da `Quaderno.leggiRegistro`:
- righe normali = giapponese (grande), con la lettura dei kanji tra parentesi: `日本（にほん）`;
- righe con piu' lettere latine che caratteri giapponesi = istruzioni in italiano (piu' piccole);
- `→ ` = traduzione italiana (grigia, si puo' nascondere dalle Impostazioni);
- `✎ ` = correzione o spiegazione (riquadro giallo);
- ultima riga `REGISTRO {"esito":"giusto|sbagliato|nessuno","errore":"","parole":[...],"nota":""}`: nascosta a
  Giuseppe, la usa l'app per il quaderno. Resta nella conversazione salvata, cosi' Claude vede lo schema e lo ripete.
- Messaggi nascosti dell'app: `[INIZIO LEZIONE]`, `[VERIFICA]`, `[TAPPA SUPERATA]`.

## Quaderno: come decide

- L'esito di ogni risposta lo giudica Misaki (riga REGISTRO); la decisione la prende il CODICE (`core/Progress`):
  tappa superata con almeno 4 giuste sulle ultime 5, e le giuste devono venire da almeno 2 lezioni diverse
  (risposte a piu' di 3 ore di distanza). "La so già: mettimi alla prova" = modalita' verifica, 5 giuste di fila.
- Decisione mostrata e passata a Misaki: NUOVA, CONTINUA, FERMATI (meno della meta' giuste nella finestra, o due
  errori di fila) e AVANTI. Quando una tappa viene superata l'app manda da sola `[TAPPA SUPERATA]`.
- A ogni turno Misaki riceve il riassunto del quaderno (tappa, stato, decisione, tappe fatte, errori ricorrenti,
  parole dagli episodi e dalle lezioni, diario): e' la sua memoria oltre gli ultimi 40 messaggi.

## Controllo voce (06/12/2026)

- `media/VoceCheck.kt` + `ui/screens/VoceScreen.kt` (Impostazioni › Voce): servizi `RecognitionService` installati,
  `isRecognitionAvailable`, riconoscimento offline (API 31+), lingue dichiarate (`checkRecognitionSupport`, API 33+),
  prova d'ascolto in ja-JP; motori TTS con lingua giapponese e voci (qualita', offline/online, da scaricare) e prova
  di lettura; RAM, spazio libero, ABI per decidere su Whisper. Il rapporto si copia e si incolla in chat.
- Manifest: `RECORD_AUDIO` e `<queries>` per `android.speech.RecognitionService` e `android.intent.action.TTS_SERVICE`
  (senza, da Android 11 i servizi installati risultano invisibili).
- Scopo: scegliere la strada della voce sui fatti del Pixel con GrapheneOS (dove di solito manca il riconoscimento
  di Google) prima di aggiungere un modello Whisper da centinaia di MB.

## Voce di Misaki (06/12/2026)

- Esito del controllo sul Pixel di Giuseppe: il riconoscimento del giapponese funziona con il servizio di Google
  (`com.google.android.tts`, solo online); il motore di voce predefinito e' GrapheneOS Speech Services, senza
  giapponese, e **non va cambiato**; il motore di Google ha 17 voci giapponesi, 5 pronte senza internet. La voce
  di base (`ja-JP-language`) e' maschile: per questo la voce si sceglie a mano.
- `VoceScreen`: tutte le voci giapponesi di ogni motore (prima le pronte offline, poi online, poi da scaricare), ▶ per
  ascoltarle, «Scegli» per Misaki, «Scarica altre voci» (`ACTION_INSTALL_TTS_DATA` verso il pacchetto del motore) e
  rilettura automatica al ritorno; il rapporto elenca tutte le voci e segna quella di Misaki.
- Scelta salvata in `Settings` (`misaki_motore`, `misaki_voce`). `VoceMisaki` apre un solo `TextToSpeech` per l'app
  chiedendo il motore per nome (Google se non c'e' scelta; Android ripiega da solo sul predefinito se manca) e usa la
  voce scelta, velocita' 0,9. `ricarica()` quando cambia la scelta.
- Chat: tasto «Ascolta» sotto ogni risposta di Misaki; legge solo le righe giapponesi (`Parlato.testoParlato`: niente
  traduzioni, correzioni, istruzioni in italiano, riga REGISTRO, letture tra parentesi dopo i kanji, romaji).
  Uscendo dalla scheda smette di parlare.

## Interrogazione a voce (06/12/2026)

- `media/Ascolto.kt` (`Ascoltatore`): `SpeechRecognizer` in ja-JP con risultati parziali; il servizio di Google
  (`com.google.android.tts`) si chiede per nome se il predefinito del telefono e' un altro (sul Pixel c'e' anche
  quello dell'app Claude). Pause lunghe tollerate (2,5 s, se Google lo rispetta).
- `SenseiScreen`: tasto 🎤/⌨ a sinistra del campo; modalita' voce salvata (`Settings.modoVoce`). Tieni premuto =
  ascolto (`detectTapGestures` + `tryAwaitRelease`), lascia = `stopListening` e invio; pressione sotto 0,4 s
  annullata con un avviso. Permesso del microfono chiesto al primo uso. La risposta nuova di Misaki
  (`SenseiViewModel.nuovaRisposta`) si legge da sola in modalita' voce, solo se arrivata da meno di un minuto.
- Messaggio vocale = testo con prefisso `Misaki.VOICE_PREFIX` ("🎤"): resta nella conversazione cosi' Misaki sa che
  e' trascritto; la bolla mostra "detto a voce" e il testo senza prefisso (`Parlato.trascrizione`).
- Prompt: sezione RISPOSTE A VOCE sempre presente; con la modalita' voce `systemPrompt(..., voce = true)` aggiunge
  MODALITA' VOCE ATTIVA.
- 08/12/2026, richiesta di Giuseppe dopo la prova sul telefono: "quando uso il microfono deve essere una specie di
  colloquio con Misaki, non la trascrizione di quello che dico"; "rendere piu' flessibile la pronuncia"; "recepire
  meglio con il microfono". Quindi:
  - MODALITA' VOCE ATTIVA diventa **COLLOQUIO**: Misaki risponde al contenuto, porta avanti il discorso con una
    domanda, frasi brevi, non ripete ne' commenta la trascrizione, corregge riformulando dentro la risposta (niente
    "ripeti" salvo la terza volta). RISPOSTE A VOCE: flessibile sulla pronuncia (suoni simili = detto bene), sceglie
    fra le trascrizioni alternative.
  - `Ascoltatore`: finche' il dito e' giu' riparte da solo quando Google chiude a una pausa (fino a 8 giri) e alla
    fine mette in fila i pezzi (`Parlato.unisciGiri`, testato); dopo il dito alzato ascolta ancora 450 ms (ultima
    parola); suggerisce al riconoscitore le frasi dell'ultimo messaggio di Misaki (`EXTRA_BIASING_STRINGS`,
    Android 13+); passa le 3 trascrizioni possibili, che vanno a Misaki su una riga `[forse: … | …]`
    (`Parlato.messaggioVocale`; nella bolla resta solo la prima).
  - `SenseiScreen`: vibrazione corta quando il microfono e' pronto, barra del volume della voce, "Misaki ti
    ascolta…" al posto della trascrizione grande; la bolla di quello che si e' detto e' piu' piccola.

## Sezione Kanji (06/12/2026)

- Scelte di Giuseppe: riconoscere e leggere (non scrivere), trucchi in italiano; prima i kanji pratici, poi quelli
  dei suoi episodi. Bozze approvate sulla tela (riga 2: Kanji, Scheda, Ripasso, Kanji nella parola toccata).
- **Dati**: `tools/kanji/genera.py` e' la fonte (120 kanji in 8 gruppi da 15, nell'ordine in cui si imparano, e 51
  cartelli veri); lo script controlla tutto (letture in kana, parole che contengono il kanji, niente doppioni) e
  scrive `app/src/main/assets/kanji/pratici.tsv` e `cartelli.tsv`. Si modifica lo script, mai i .tsv a mano.
  Due significati non devono avere parole importanti in comune (le domande li scarterebbero comunque).
- **Progressi**: `data/KanjiStore` in `files/kanji.json` (stato per kanji: livello, prossimo ripasso, giuste,
  sbagliate; nuovi di oggi) e schede di Claude in `files/kanji_schede.json` (con il gruppo). Ripasso: livelli 0-6,
  intervalli 1/3/7/14/30/60 giorni dalle 4 del mattino, sbagliata = scende e torna dopo 10 minuti; imparato da livello 3.
- **Tutti i jōyō (07/12/2026, scelta di Giuseppe: tutti i 2136, 10 nuovi al giorno)**: `tools/kanji/joyo.py` legge
  KANJIDIC2 e JMdict (pacchetto PyPI `jamdict-data`, EDRDG, CC BY-SA 4.0: attribuzione nella scheda Kanji) e scrive
  `assets/kanji/joyo.tsv`: i 2016 jōyō oltre ai pratici, per frequenza, 8 gruppi da 252, con letture, significati
  inglesi e fino a 8 parole comuni (prima il lessico generale ichi1/spec1, poi news1; tutte le letture di una stessa
  scrittura, es. 本 ほん e もと). `KanjiBase` = quei dati; `KanjiData.ordine()` = pratici + jōyō.
  Ordine dei nuovi: pratici, poi kanji sentiti almeno 3 volte negli episodi (dal piu' frequente), poi jōyō per
  frequenza. `SchedaKanji`: per i jōyō Claude riceve i dati del dizionario e sceglie le parole per numero; letture e
  parole restano del dizionario. Preparazione al massimo 4 in parallelo, un blocco per kanji (niente doppie
  chiamate), in anticipo in sottofondo (nuovi di oggi + di domani) aprendo la scheda Kanji e a fine ripasso.
  Nuovi al giorno in `Settings.kanjiAlGiorno` (5/10/15, predefinito 10).
- **Domande**: cartello (il cartello opposto come risposta sbagliata preferita), significato, lettura (mai parole
  con due letture nella stessa scheda, es. 辛い), quale kanji. Risposte sbagliate: due dallo stesso gruppo, il resto
  da fuori, scartando i significati che si sovrappongono.
- **Schermate**: `KanjiScreen` (scheda in basso), `KanjiSchedaScreen`, `KanjiRipassoScreen` (+ ViewModel con chiave
  per sessione), `KanjiUi` (tessere, legenda, spiegazioni, `KanjiDellaParola` nel foglio della parola del player).
  `App`: pila di schermate (`player|..`, `kanji|<k>`, `kanjiripasso|<sessione>`), indietro toglie l'ultima.

## Interrogazione sugli episodi (07/12/2026)

- Giuseppe si aspettava che "la prof" lo interrogasse sull'episodio appena visto. `righeDaInterrogare`
  (ui/screens/Interrogazione.kt, test JVM): dal player le battute fino a quella attuale (ultime 80), dalla Libreria
  tutto l'episodio a campione (80). `SenseiViewModel.interrogaEpisodio` manda a Misaki un messaggio nascosto
  `[INTERROGAZIONE EPISODIO] «titolo»` con "giapponese → traduzione"; regole nel prompt (MESSAGGI SPECIALI): una
  domanda alla volta, livello della tappa, forme cortesi accanto a quelle degli anime, esito "nessuno" (non conta
  per la tappa), parole nuove in "parole", riepilogo e nota dopo 5-6 domande.
- `tools/demo/episodio_prova.py`: episodio legale di un minuto (OpenJTalk via `pip install pyopenjtalk`, due scene,
  sottotitoli jpn + ita come testo nell'MKV) per provare l'app.

## Sottotitoli dall'audio (08/12/2026)

- Richiesta: "procediamo con Whisper, e se c'e' di meglio valutiamolo". Valutati: Whisper large-v3/turbo,
  kotoba-whisper v2 (Whisper distillato per il giapponese), ReazonSpeech k2 v2 e Parakeet TDT-CTC 0.6B ja (via
  sherpa-onnx o whisper.cpp), Anime Whisper. Sul parlato da anime (scheda di Anime Whisper, 5 giochi mai visti,
  CER): Anime Whisper 13,0%, whisper-large-v3 16,5%, Parakeet ja 18,6%, kotoba v2 18,8%, ReazonSpeech nemo v2 23,6%.
  Scelto **Anime Whisper** (litagin, MIT; kotoba-whisper-v2.0 riaddestrato su ~5.300 ore di voci in stile anime),
  conversione ggml di Aratako, **q8_0** (818 MB): su ARM i pesi Q8_0/Q4_0 hanno i kernel veloci (riordino
  4x8 con i8mm e tinyBLAS di llamafile), Q5_0 no.
- **Banco di prova** (`tools/asr/`, workflow "Prova trascrizione", si avvia da solo ai push su `lavoro` che toccano
  `tools/asr/**`): stesso `asr_core.cpp` dell'app e stesso `SottotitoliAudio`, su un audio sintetico con testo e tempi
  noti (`audio_prova.py`, OpenJTalk, 33 battute, musica sotto e intermezzo di sola musica) e su 4 campioni veri.
  `Valuta.java` misura CER, battute coperte, battute inventate, scarti dei tempi. Risultati del primo giro (q8_0):
  finestre di 30 s con VAD e tempi del modello (come fa whisper.cpp) → **CER 57%**, 3 soli segmenti, caratteri
  strani in testa ("mammH回揚…", il problema noto della conversione) e frasi saltate; senza tempi 53%; kotoba con i
  tempi 62% e tempi sballati. **Una battuta del VAD alla volta, finestra intera dell'encoder → CER 4,4%**, nessuna
  frase inventata, tempi dal VAD. Con la finestra dell'encoder accorciata (audio_ctx) il modello si ripete e inventa
  (kotoba 156%): scartato.
- Quindi `asr_core` lavora cosi': Silero VAD (v6.2.0, dentro l'APK) → tratti di parlato vicini raggruppati (pausa
  < `UNISCI_MS`, gruppo <= `MAX_GRUPPO_S`) → ogni gruppo da solo a whisper, `no_timestamps`, `single_segment`,
  niente prompt e niente contesto (la scheda del modello avverte che con un prompt inventa). Ogni gruppo costa una
  passata intera dell'encoder (come 30 s di audio, anche se dura 2 s): raggruppare di piu' = piu' veloce.
  Giro 2 (q8_0, audio di prova): unisci 300 ms/gruppi 10 s → CER 4,4%, 55 passate; 800/10 → 3,7%, 30;
  1500/10 → 2,7%, 14; 1500/15 → 2,5%, 10. Piu' contesto = meno errori, ma i tempi si allargavano (~2 s) perche' un
  gruppo copriva piu' battute. Giro 3: `SottotitoliAudio.allinea` taglia il testo del gruppo alla punteggiatura
  piu' vicina a ogni pausa fra i tratti di parlato (stima a proporzione del "peso parlato" dei caratteri: kanji 1,8,
  kana 1, cifre 2; virgola solo se la pausa e' >= 500 ms): 1500/12 → **CER 2,5%, 12 passate, scarti -100/+424 ms**,
  come battuta per battuta. Scelti per l'app: `UNISCI_MS` 1500, `MAX_GRUPPO_S` 12, `MAX_PARLATO_S` 12.
  Il VAD a soglia 0,5 perde a volte un "うん" corto: accettato (sulla musica non inventa nulla).
- Libreria nativa: whisper.cpp v1.9.6 (commit fissato in `build.yml`, scaricato in `third_party/`), statico, solo
  CPU, `-march=armv8.6-a+dotprod+i8mm+fp16` (il Tensor G5 e' Armv9.2), **OpenMP acceso e incorporato**
  (`-static-openmp`: senza OpenMP ggml crea e distrugge i thread a ogni calcolo e il VAD, un calcolo ogni 32 ms di
  audio, diventa lentissimo), pagine da 16 KB. `WhisperNativo` legge `/proc/cpuinfo` prima di caricarla.
  Il JNI non richiama mai Java: avanzamento letto a intervalli, annullamento con un flag atomico, testi come byte UTF-8.
  `tools/asr/jni/ProvaJni.java` prova il ponte sul computer (stesso `CMakeLists.txt` compilato per Linux).
- Nell'app: `TrascrizioneService` decodifica l'audio (cache), lo divide in pezzi di ~4 minuti tagliati nel punto piu'
  quieto, trascrive un pezzo alla volta salvando il risultato (ripresa dopo un'interruzione), poi
  `SottotitoliAudio.costruisci` + `unisciPezzi` → `Libreria.salvaBattute(id, "ja")`, `subOrigine = "generati"`.
  Rileggendo il file i generati restano. Misaki riceve "(sottotitoli generati dall'audio)" e corregge le battute
  che non tornano.
- Traduzione (08/12/2026, Giuseppe: "non ha la traduzione in italiano"): `ai/TraduzioneEpisodio` manda le battute
  giapponesi a Claude (modello di Misaki) a blocchi di 40, 3 alla volta, con 4 battute prima come contesto, e vuole
  `{"t":[...]}` con lo stesso numero di righe (altrimenti riprova, poi divide il blocco a meta' fino a 5). Le
  traduzioni prendono i tempi delle battute giapponesi e si salvano come traccia "tr" (`traduzione = "italiano,
  tradotta da Claude"`). Parte da sola alla fine della trascrizione (`Fase.TRADUZIONE`, solo se manca una traduzione e
  c'e' la chiave) e a mano dalla scheda dell'episodio ("Traduci in italiano con Claude", `LibreriaViewModel.traduci`).
  `TraduzioneTest` prova richiesta e lettura della risposta (org.json vero solo nei test).
- Prima misura sul Pixel 10 Pro (08/12/2026, v0.2.25): "Nihongo - prova senza sottotitoli" (60 s, OpenJTalk, quasi
  tutto parlato, ~6 gruppi da <= 12 s) → **53 s in tutto** (audio + modello + ascolto), 18 battute. Tolti qualche
  secondo di audio e modello, sono **~7-8 s a passata**: piu' lenta della stima (4-6 s). Sul banco di prova di GitHub
  l'encoder e' il 98-99% del tempo di ogni passata (giro 3: 224 s su 227). Per un episodio di 24 minuti (100-130
  gruppi) la nuova stima e' **15-20 minuti**, di piu' se il telefono si scalda e rallenta. Da misurare su un episodio
  vero, con il rapporto. Seconda prova, stesso file, v0.2.26: **36 s** (1 min di audio in 36 s, 18 battute): se e'
  questo il valore normale sono ~5,5 s a passata e un episodio sta sui 10-15 minuti; la differenza fra le due prove
  (53 → 36 s) e' da capire col rapporto.
- Rigenerando: la traduzione di Claude ha i tempi delle battute giapponesi di prima, quindi `TrascrizioneService`
  la tiene solo se le nuove battute sono identiche (`SottotitoliAudio.stesse`: testo e tempi, nello stesso ordine);
  se sono cambiate toglie la traccia "tr" e la rifa' (o la lascia da rifare dalla scheda, senza chiave). Una
  traduzione presa da un file (tempi suoi) resta sempre.
- Rapporto (`TrascrizioneService.rapporto`, righe da `core/RapportoAsr`, test in CoreTest): si fa sempre (riuscito,
  annullato, errore), sta in `Stato.rapporto` e in `files/asr/rapporti/<id>.txt`, si copia dalla scheda
  dell'episodio. Dentro: telefono, core e thread, durata dell'audio, fasi (audio, modello, ascolto), batteria e
  calore all'inizio e alla fine, **una riga per pezzo** (audio, passate, tempo, secondi a passata ed encoder, poi
  temperatura della batteria, `PowerManager.currentThermalStatus` e `getThermalHeadroom`), traduzione (righe, tempo,
  modello), motore (`whisper_print_system_info`) e righe del caricamento (CPU_REPACK = pesi riordinati per i8mm).
  Il registro di whisper.cpp solo per gli errori. Il modello si chiude prima della traduzione.
- Leve per la velocita', da decidere coi numeri del rapporto: gruppi da 15 s (giro 3: stessa CER 2,5%, 10 passate
  invece di 12, ma battute meno precise: inizio -387 ms invece di -100, fine +700 invece di +424); thread (ora
  core - 2, massimo 6: X4 + 5 A725 sul Tensor G5); audio_ctx gia' scartato (il modello si ripete e inventa).
- Ancora da verificare: i codec audio dei file veri (AC3/DTS potrebbero non avere un decoder).

## In classe (08/12/2026)

- Richiesta di Giuseppe: "manca la parte dove Misaki e' una PROFESSORESSA a tutti gli effetti: lezioni in cui posso
  fare domande e approfondire, come in classe; una sezione In classe dove posso parlare in italiano e in giapponese".
  Poi: "alla fine deve essere tutto concatenato, comprensivo dei video che vedro': lezioni a 360 gradi".
- Scheda **Classe** (tra Ripasso e Sensei): prossima lezione del programma, lezione libera (argomento scelto da lui),
  lezioni fuori programma (libere e su episodi), programma completo per tappe. Nessun blocco: si puo' fare qualsiasi
  lezione; la "prossima" e' la prima mai fatta.
- Programma: `core/Lezioni` (41 lezioni, 2-4 per tappa, 3-5 punti ciascuna). Le tappe e la regola per superarle restano
  della scheda Sensei: le lezioni in classe non contano per le tappe, ma parole ed errori vanno nel quaderno
  (`Quaderno.daClasse`, fonte "classe") e le ultime lezioni chiuse finiscono nel contesto di Sensei, che le fa esercitare.
- Lezione (`LezioneScreen`, rotta "classe|<id>"): fasi apertura (ripasso lampo) → spiegazione (un punto alla volta, con
  domanda di controllo) → pratica → chiusura (riepilogo alla lavagna, compito). Barra delle fasi, "punto N di M" dal
  REGISTRO di classe (`{"fase","punto","parole","errore","fine","riassunto"}`, `Professoressa.leggiRegistro`).
  La lavagna e' un blocco tra `[LAVAGNA]` e `[/LAVAGNA]` (`Parlato.blocchi`), disegnata come ardesia con cornice; le
  righe giapponesi hanno i furigana sopra i kanji (`Parlato.rubyPezzi` dalle letture tra parentesi) e si toccano per
  ascoltarle. Domande lampo: "Non ho capito", "Un altro esempio", "Approfondisci", "Andiamo avanti". Menu: chiudi
  la lezione ([CHIUDI CLASSE] → riepilogo), rifai da capo. Dopo 2 ore di pausa: "Riprendi da dove eravamo".
- Voce: microfono (prima due tasti IT e 日本, poi uno solo: vedi sotto; `Ascoltatore.inizia(frasi, lingua)`,
  suggerimenti solo in giapponese);
  Misaki legge le risposte con `VoceMisaki.parlaParti`: italiano con voce italiana (se il motore ce l'ha) e giapponese
  con la sua voce, a pezzi (`Parlato.partiDaLeggere`: anche dentro una riga italiana le parole giapponesi passano alla
  voce giapponese; letture e romaji tolti). Voce e lingua viaggiano con ogni richiesta di sintesi. Altoparlante in alto
  per spegnerla (`Settings.classeVoce`).
- 360 gradi (`Classe.contesto`): quaderno (tappa, errori ricorrenti, parole recenti), episodi guardati (nuovo
  `Episodio.vistoIl`, aggiornato con la posizione) con le ultime 10 battute sentite del piu' recente, frasi salvate,
  kanji in studio (`KanjiStore.perClasse`). Lezione su un episodio: dalla scheda dell'episodio ("Lezione in classe su
  questo episodio", battute campionate) o dal player ("In classe", battute viste fin qui); le battute si salvano con la
  lezione. Dal foglio della parola nel player: "Spiegamela in classe" (lezione libera sulla battuta).
- Microfono (08/12/2026, Giuseppe: "vorrei avere piu' tempo per parlare o aprire e chiudere la mia parte di dialogo
  con lo stesso tasto"): in Sensei e in Classe un tocco breve (< 400 ms) apre il turno, un secondo tocco su un
  microfono lo chiude e invia; tenuto premuto funziona come prima. `Ascoltatore` riapre l'ascolto a ogni pausa finche'
  il turno e' aperto: fino a 40 giri, 3 minuti, o 4 giri di fila senza parole (circa mezzo minuto di silenzio).
  Limite noto: nella riapertura dopo una pausa (meno di un secondo) qualche parola puo' perdersi.
- Un solo microfono in classe (08/12/2026, Giuseppe: "non si possono unire il pulsante di italiano e quello di
  giapponese?"): il riconoscimento di Google sul Pixel con GrapheneOS e' solo online (Controllo voce) e ascolta una
  lingua per volta; il cambio automatico di lingua di Android 14+ (EXTRA_ENABLE_LANGUAGE_SWITCH) lavora con i modelli
  sul telefono, quindi non ci si puo' contare. Allora Misaki dichiara nel REGISTRO di classe in che lingua aspetta la
  risposta ("risposta":"it|ja", `Professoressa.Registro.risposta`), `ClasseViewModel.linguaAttesa` la tiene (anche
  riaprendo la lezione, dall'ultimo REGISTRO) e il microfono ascolta in quella; mentre ascolta, "Voglio parlare in
  italiano/giapponese" riparte da capo nell'altra lingua (`cambiaLingua`, il turno resta aperto o tenuto).
- Rifinitura (08/12/2026, Giuseppe: "rendi il tutto piu' fluido e pulito, sistema i problemini con il microfono" e
  "vorrei che la prof sia un po' piu' sintetica"): nel prompt di classe "SII SINTETICA" (4-8 righe per passo, lavagna
  2-5, risposte alle domande 3-6, fino a 10-12 solo con "Approfondisci"); `Ascoltatore` riusa lo stesso riconoscitore
  tra un giro e l'altro (`riascolta`, subito sul thread principale) e ne apre uno nuovo solo se risponde occupato o
  errore client; la lettura automatica non parte se il microfono sta gia' ascoltando; scrivere o toccare una domanda
  lampo ferma la voce; la barra della voce entra ed esce animata (`AnimatedVisibility`).
- Pausa (08/12/2026, Giuseppe: "anche il pulsante di pausa mentre mi parla"): `VoceMisaki` legge frase per frase
  (`Parlato.frasiDaLeggere`, una richiesta di sintesi per frase con id "lettura#generazione#indice"), segue la frase in
  corso con `onStart`; `pausa()` ferma e ricorda la frase, `riprendi()` riparte da quella; la generazione cambia a ogni
  lettura/pausa/stop e le notizie del motore su letture vecchie si ignorano. Barra `ControlliVoce` (Pausa/Riprendi,
  Ferma) in Sensei e in Classe. Android non ha una pausa vera della sintesi: si riprende dall'inizio della frase.
- Costi: il prompt della lezione resta identico finche' la lezione e' aperta (data e ora vanno nei messaggi
  dell'app) e `Claude.send(cache = true)` mette in cache prompt e conversazione: dal secondo turno si rilegge a un
  decimo del prezzo. Storia fino a 100 messaggi, risposte fino a 2000 token.

## Microfono unico: italiano e giapponese (08/12/2026)

- Richiesta di Giuseppe (dopo il microfono unico con Google, che ascolta una lingua per volta): "il solo microfono
  pero' deve racchiudere giapponese e italiano". Con il riconoscitore di Google non si puo' (una lingua per sessione;
  il cambio automatico di Android 14 vuole il riconoscimento sul telefono, che su GrapheneOS non c'e'), quindi il
  microfono passa a whisper.cpp, gia' nell'app per i sottotitoli, con un Whisper multilingue.
- Come lavora (`asr_core.cpp`, `Trascrittore::ascolta`): l'app registra lei l'audio (`media/AscoltoWhisper`,
  `AudioRecord` VOICE_RECOGNITION, 16 kHz, di fila: niente parole perse tra le pause, coda di 400 ms, chiusura da sola
  dopo 3 minuti o 30 s senza voce); a fine turno Silero VAD trova i tratti (pause sotto 2 s restano insieme, tratti
  fino a 25 s); per ogni tratto **una sola passata dell'encoder** e poi un decoder greedy per lingua (`leggi_in`, come
  whisper_full con greedy/no_timestamps/suppress_blank ma senza rifare l'encoder): il passo col solo SOT da' quanto il
  modello sente italiano e giapponese (softmax sulle due), poi il tratto si legge in tutte e due. Il decoder costa
  ~10% dell'encoder. Scelta: se la lingua sentita e' sicura (>= 0,9) e la sua lettura convinta (probabilita' media dei
  token >= 0,6) vince lei; se una lettura non torna con la sua scrittura (giapponese senza kana/kanji, italiano con
  kana/kanji) vince l'altra; altrimenti vince la lettura piu' convinta, a parita' (0,05) la lingua che Misaki si
  aspetta (`linguaAttesa` dal REGISTRO; in Sensei il giapponese), e l'altra lettura va a Misaki nella riga
  `[forse: …]` (il prompt spiega che puo' essere una traduzione del trascrittore). Righe "D" (scelta) e "A" (altre,
  con 1 se da mostrare) lette da `core/VoceMicrofono` (frasi inventate tolte anche in italiano, test in CoreTest).
- `asr/VoceWhisper`: modello aperto mentre Classe/Sensei sono aperte (un minuto dopo si chiude), un thread solo,
  thread come per i sottotitoli. `ModelloAsr` gestisce piu' modelli (chiavi delle preferenze per modello, quelle
  storiche restano per Anime Whisper). Senza modello resta Google (lingua che Misaki si aspetta, cambio mentre ascolta).
- Banco di prova (`tools/asr/voce_prova.py`, `prova --voce`): 20 frasi sintetiche (Pico it-IT per l'italiano,
  OpenJTalk per il giapponese, giapponese letto dalla voce italiana come accento forte, frasi miste). Giro 1 (lingua
  scelta e poi whisper_full, due passate): small 13/14 lingue giuste ("Si'" letto come giapponese), medium e turbo
  14/14; giapponese pulito perfetto per tutti; accento: tutti sbagliano la lingua. Giro 2 (una passata, letture in
  entrambe): small 14/14, CER italiano 0,031, accento ancora male (2 su 3 illeggibili); **medium 14/14, CER italiano
  0,019, accento 3 su 3 recuperati** ("私はジュセフです", "これはいくらですか", "Arigatou gozaimasu."); turbo 14/14
  ma accento non meglio di medium. Frase mista con pausa corta: un tratto solo, una lingua; con medium l'altra lettura
  recupera il pezzo ("では、言ってみよう。おはようございます。"); "すみません" + italiano resta perso (limite noto).
  Giro 3 (codice dell'app, soglia 0,6, runner Intel Xeon 6975P, 2 thread): small 1,3 s a turno, medium 4,2 s; stessi
  esiti del giro 2 (medium: accento 3 su 3, CER italiano 0,019; small: 2 accenti illeggibili, con l'altra lettura).
- Tempi: encoder small : medium : turbo = 0,17-0,22 : 0,57-0,70 : 1 sui due runner (Intel con AMX e AMD, tempi
  assoluti molto diversi). Sul Pixel una passata dell'encoder grande vale ~5,5 s (Anime Whisper, stesso encoder di
  turbo): stima per turno **small ~1-1,5 s, medium ~3,5-4,5 s**, turbo ~6 s. Scelto **medium come predefinito**
  (Giuseppe e' principiante con l'accento italiano: e' la cosa che conta), small come "veloce" nelle Impostazioni
  (`Settings.microfonoVeloce`). Da misurare sul telefono vero.
- Possibile leva se medium e' lento: `audio_ctx` ridotto per i turni corti (whisper.cpp non lo espone senza
  whisper_full; con Anime Whisper aveva fatto ripetere e inventare: andrebbe provato sul banco).

## Prossimi passi

1. In classe: prove vere (ritmo delle lezioni, lunghezza dei messaggi, voce italiana disponibile sul telefono, costi).
2. Sottotitoli dall'audio su un episodio vero: tempo, calore e qualita' dal rapporto, poi regolare raggruppamento
   e thread.
3. Kanji: eventuali ritocchi dopo l'uso vero (velocita' dei nuovi, gruppi, trucchi).
4. **Ripasso** con ripetizione dilazionata (flashcard dalle frasi salvate, voce originale dall'episodio).
5. Possibili: traccia di sottotitoli interna agli .mp4 (tx3g), schermo intero orizzontale nel player.
6. Microfono unico (Whisper medium/small sul telefono): misurare tempi veri e capire se l'accento vero di Giuseppe
   viene capito; se medium e' lento, provare audio_ctx ridotto sul banco.

## Note pratiche per chi riprende

- Prima di ogni modifica si legge il codice coinvolto; ogni push su `main` diventa un aggiornamento sul telefono.
- Le prove di compilazione si fanno su un ramo (es. `lavoro`) lanciando il workflow a mano: dai rami non esce nessuna release.
- Il motore in `core/` si prova anche in locale: `javac --release 8 -d build/coretest app/src/main/java/app/nihongo/core/*.java tools/coretest/CoreTest.java && java -cp build/coretest CoreTest tools/coretest/data`.
- Le modifiche che toccano solo la documentazione vanno nel commit con `[skip ci]`.
- Da una sessione di Claude il proxy di GitHub non permette di cancellare release e tag (403): si cancellano a mano.
- Per controllare l'APK di una release da una sessione di Claude: `gh release download` non va (usa GraphQL, bloccato);
  funziona `gh api repos/ryu26-a/nihongo-app/releases/assets/<id> -H "Accept: application/octet-stream" > n.apk`
  (l'id dell'asset da `gh api repos/ryu26-a/nihongo-app/releases/tags/<tag>`). Il digest sha256 e' nella stessa risposta.
- Due APK possono avere la stessa dimensione al byte anche se diversi (allineamento interno): si confronta il digest.
- Gli artefatti dei workflow non si scaricano da una sessione di Claude (blob storage bloccato dal proxy): i risultati
  del banco di prova si leggono dal log (`gh run view <id> --log`), che li stampa tutti.
- Un push su `lavoro` che tocca `tools/asr/**` fa partire il banco di prova (lungo: 30-60 minuti su 2 core).
- Hugging Face non e' raggiungibile dalla sessione di Claude (403): i modelli si provano solo in GitHub Actions.
