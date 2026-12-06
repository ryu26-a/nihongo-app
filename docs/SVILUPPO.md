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
  gli id non si cambiano mai: sono le chiavi del quaderno).
- `ai/`: `Claude` (chiamata alle API), `Misaki` (personaggio, formato, data e ora), `Significati` (parola toccata, Haiku, cache).
- `data/`: `SecureStore` (chiave API cifrata con il Keystore), `Settings`, `ChatStore` (conversazione),
  `Quaderno` (progressi, errori, parole, frasi, diario in `files/quaderno.json`), `Libreria` (episodi in
  `files/libreria.json`, battute in `files/sottotitoli/<id>_ja.json` e `_tr.json`, copertine in `files/copertine/`).
- `media/`: `Importer` (permesso persistente sul file, durata, analisi .mkv, copertina, sottotitoli da file),
  `Giapponese` (Kuromoji: parole, letture, tipo in italiano).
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

## Prossimi passi

1. **Voce**: riconoscimento vocale del giapponese sul telefono (da verificare cosa regge GrapheneOS senza servizi
   Google, candidato whisper.cpp) e voce femminile per Misaki; interrogazione a voce.
2. **Generazione dei sottotitoli** dall'audio degli episodi (stesso motore della voce).
3. **Ripasso** con ripetizione dilazionata (flashcard dalle frasi salvate, voce originale dall'episodio).
4. Possibili: traccia di sottotitoli interna agli .mp4 (tx3g), schermo intero orizzontale nel player.

## Note pratiche per chi riprende

- Prima di ogni modifica si legge il codice coinvolto; ogni push su `main` diventa un aggiornamento sul telefono.
- Le prove di compilazione si fanno su un ramo (es. `lavoro`) lanciando il workflow a mano: dai rami non esce nessuna release.
- Il motore in `core/` si prova anche in locale: `javac --release 8 -d build/coretest app/src/main/java/app/nihongo/core/*.java tools/coretest/CoreTest.java && java -cp build/coretest CoreTest tools/coretest/data`.
- Le modifiche che toccano solo la documentazione vanno nel commit con `[skip ci]`.
- Da una sessione di Claude il proxy di GitHub non permette di cancellare release e tag (403): si cancellano a mano.
