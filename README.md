# Nihongo

App Android personale di Giuseppe per imparare il giapponese dagli anime, con l'insegnante
**Misaki-sensei** (Claude). Pensata per il Pixel 10 Pro con GrapheneOS.

## Installazione e aggiornamenti

- Ogni push su `main` fa partire GitHub Actions (`.github/workflows/build.yml`), che compila l'APK,
  lo firma e pubblica una release `v0.1.N`.
- Sul telefono l'app si installa e si aggiorna con **Obtainium**, puntato a questo repository.
  Il repo e' privato: Obtainium ha bisogno di un token GitHub di sola lettura.

## Firma (da non toccare)

- La chiave e' `signing/release.p12`: la crea GitHub Actions alla prima compilazione con il secret
  `SIGNING_PASSWORD`, la cui password conosce solo Giuseppe.
- **Non va mai cancellata ne' rigenerata**: con una chiave diversa il telefono rifiuta gli aggiornamenti
  e bisognerebbe disinstallare l'app (perdendo i dati).
- Senza il secret l'APK viene firmato con una chiave di prova e non esce nessuna release.

## Chiave di Claude

- La chiave API si inserisce nell'app (Impostazioni) e resta cifrata sul telefono con il Keystore di Android.
- Non passa mai dal repository ne' dalla chat.

Dettagli tecnici e stato del lavoro: [docs/SVILUPPO.md](docs/SVILUPPO.md). Versioni: [CHANGELOG.md](CHANGELOG.md).
