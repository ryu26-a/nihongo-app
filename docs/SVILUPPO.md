# Nihongo - note di sviluppo

Stato al 06/12/2026: versione 0.2. Funzionano la conversazione con Misaki-sensei con il quaderno dei progressi,
la Libreria (episodi caricati da Giuseppe, sottotitoli dagli .mkv o da file), il player con furigana e parola toccata,
e l'elenco delle frasi salvate. Le bozze delle schermate approvate da Giuseppe sono sulla tela
"Nihongo — bozze app" su claude.ai.

## Decisioni prese con Giuseppe (06/12/2026)

- App Android vera (Kotlin + Compose), stesso metodo del Salvadanaio: APK da GitHub Actions, Obtainium.
- Gli episodi li carica Giuseppe (file .mkv / .mp4 con audio giapponese). Nessun servizio di streaming:
  i video protetti (Crunchyroll, Netflix, YouTube) non si possono leggere da un'altra app.
- Se il file non ha sottotitoli giapponesi, in futuro l'app li generera' dall'audio con un riconoscimento vocale che
  gira sul telefono; Claude poi lavorera' solo sul testo. Le battute generate saranno segnate come "automatiche".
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
  `Romaji`.
- `ai/`: `Claude` (chiamata alle API), `Misaki` (personaggio, formato, data e ora), `Significati` (parola toccata, Haiku, cache),
  `SchedaKanji` (schede dei kanji degli episodi preparate da Claude Sonnet, controllate e salvate),
  `Parlato` (righe giapponesi da leggere ad alta voce, nomi leggibili delle voci; senza Android, `ParlatoTest`).
- `data/`: `SecureStore` (chiave API cifrata con il Keystore), `Settings`, `ChatStore` (conversazione),
  `Quaderno` (progressi, errori, parole, frasi, diario in `files/quaderno.json`), `Libreria` (episodi in
  `files/libreria.json`, battute in `files/sottotitoli/<id>_ja.json` e `_tr.json`, copertine in `files/copertine/`).
- `media/`: `Importer` (permesso persistente sul file, durata, analisi .mkv, copertina, sottotitoli da file),
  `Giapponese` (Kuromoji: parole, letture, tipo in italiano), `VoceCheck` (controllo voce), `VoceMisaki` (la voce di Misaki).
- `ui/`: `Theme` (colori `Pal`), `App` (schede + schermate sopra: percorso e player), `Components`.
- `ui/screens/`: `SenseiScreen` (+ `SenseiViewModel`), `PercorsoScreen`, `LibreriaScreen` (+ `LibreriaViewModel`),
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
  MODALITA' VOCE ATTIVA (esercizi da dire, una richiesta chiara, far ripetere la frase giusta).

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

## Prossimi passi

1. **Whisper sul telefono** per l'ascolto senza internet (e senza Google), poi per i sottotitoli.
2. Kanji: eventuali ritocchi dopo l'uso vero (velocita' dei nuovi, gruppi, trucchi).
3. **Generazione dei sottotitoli** dall'audio degli episodi (Whisper).
4. **Ripasso** con ripetizione dilazionata (flashcard dalle frasi salvate, voce originale dall'episodio).
5. Possibili: traccia di sottotitoli interna agli .mp4 (tx3g), schermo intero orizzontale nel player.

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
