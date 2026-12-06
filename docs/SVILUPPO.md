# Nihongo - note di sviluppo

Stato al 06/12/2026: prima versione (0.1). Funziona la conversazione scritta con Misaki-sensei;
Libreria e Ripasso sono schermate provvisorie. Le bozze delle schermate approvate da Giuseppe sono sulla
tela "Nihongo — bozze app" su claude.ai.

## Decisioni prese con Giuseppe (06/12/2026)

- App Android vera (Kotlin + Compose), stesso metodo del Salvadanaio: APK da GitHub Actions, Obtainium.
- Gli episodi li carica Giuseppe (file .mkv / .mp4 con audio giapponese). Nessun servizio di streaming:
  i video protetti (Crunchyroll, Netflix, YouTube) non si possono leggere da un'altra app.
- Se il file non ha sottotitoli giapponesi, l'app li genera dall'audio con un riconoscimento vocale che gira
  sul telefono; Claude poi lavora solo sul testo (furigana, correzioni). Le battute generate sono "automatiche".
- Centro dell'app: l'insegnante **Misaki-sensei** (美咲), donna, giapponese standard cortese (です/ます),
  carattere a meta' tra estrema pazienza ed estremo rigore. Deve tenere memoria dei progressi per decidere
  se andare avanti o fermarsi ad approfondire.
- Claude via API con la chiave di Giuseppe (piano con crediti API mensili). Sonnet per la conversazione,
  Haiku per le cose rapide (traduzione di una parola nel contesto). Il modello si sceglie nelle Impostazioni.
- Significati delle parole in italiano (online, via Claude).
- Tema scuro, accento rosso torii `#E8573E`, testi in italiano.

## Strumenti

- Kotlin 2.1.0, Android Gradle Plugin 8.7.3, Gradle 8.11.1, JDK 17 (come il Salvadanaio).
- Compose BOM 2024.12.01, Material 3, icone extended; lifecycle-viewmodel-compose 2.8.7; coroutines 1.9.0.
- `minSdk` 26, `targetSdk` / `compileSdk` 35. Pacchetto `app.nihongo`.
- Nessuna libreria di rete: `HttpURLConnection` + `org.json` verso `https://api.anthropic.com/v1/messages`.

## Struttura del codice (`app/src/main/java/app/nihongo/`)

- `MainActivity.kt`, `BuildConfigInfo.kt` (versione letta dal sistema).
- `ui/`: `Theme` (colori `Pal`), `App` (quattro schede: Libreria, Ripasso, Sensei, Impostazioni), `Components`.
- `ui/screens/`: `SenseiScreen` (conversazione + `SenseiViewModel`), `ImpostazioniScreen`, `Placeholders`.
- `ai/`: `Claude` (chiamata alle API, messaggi d'errore in italiano, `normalize` per l'alternanza dei ruoli),
  `Misaki` (personaggio e regole del formato).
- `data/`: `SecureStore` (chiave API cifrata AES-GCM con il Keystore), `Settings`, `ChatStore`
  (conversazione in `files/chat_misaki.json`).

## Formato delle risposte di Misaki

Imposto nel prompt di sistema (`ai/Misaki.kt`) e letto da `SenseiScreen`:
- righe normali = giapponese, con la lettura dei kanji tra parentesi: `日本（にほん）`;
- `→ ` = traduzione italiana (grigia, si puo' nascondere dalle Impostazioni);
- `✎ ` = correzione o spiegazione (riquadro giallo).
Se si cambia il formato in un posto, va cambiato anche nell'altro.

## Prossimi passi (nell'ordine concordato)

1. **Quaderno dei progressi**: Claude aggiorna a fine lezione un riassunto strutturato (tappe, errori ricorrenti,
   parole) salvato sul telefono e rimandato a ogni lezione; schermata "Il percorso" con la decisione
   "avanti / ci fermiamo" (regola: 4 risposte giuste su 5 in due lezioni diverse).
2. **Voce**: riconoscimento vocale del giapponese sul telefono (da verificare cosa regge GrapheneOS senza servizi
   Google, candidato whisper.cpp) e voce femminile per Misaki (prima il motore del telefono, poi eventuale servizio online).
3. **Libreria e player**: import dei file, tracce di sottotitoli dentro gli .mkv, .srt/.ass a parte,
   frase grande con furigana, ripeti / precedente / successiva, 0,75x, pausa a fine frase.
4. **Parola toccata**: lettura, forma base, significato nel contesto (Haiku), salvataggio con audio e fotogramma.
5. **Generazione dei sottotitoli** dall'audio sul telefono.
6. **Ripasso** con ripetizione dilazionata.

## Note pratiche per chi riprende

- Prima di ogni modifica si legge il codice coinvolto; ogni push su `main` diventa un aggiornamento sul telefono.
- Le modifiche che toccano solo la documentazione vanno nel commit con `[skip ci]`.
- Da una sessione di Claude il proxy di GitHub non permette di cancellare release e tag (403): si cancellano a mano.
