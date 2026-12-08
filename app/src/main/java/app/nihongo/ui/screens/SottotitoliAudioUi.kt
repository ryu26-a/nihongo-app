package app.nihongo.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.nihongo.asr.ModelloAsr
import app.nihongo.asr.TrascrizioneService
import app.nihongo.asr.WhisperNativo
import app.nihongo.asr.durataBreve
import app.nihongo.data.Episodio
import app.nihongo.data.Settings
import app.nihongo.ui.Pal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Stato del modello [m] (di solito quello dei sottotitoli), aggiornato mentre la schermata e' aperta e controllato
 * appena finisce di scaricarsi. [iniziale]: lo stato da mostrare prima del primo controllo.
 */
@Composable
fun rememberStatoModello(
    versione: Int = 0,
    m: ModelloAsr.Info = ModelloAsr.attuale,
    iniziale: ModelloAsr.Stato = ModelloAsr.Stato.Assente,
): State<ModelloAsr.Stato> {
    val ctx = LocalContext.current
    val stato = remember(m) { mutableStateOf(iniziale) }
    LaunchedEffect(versione, m) {
        while (true) {
            val s = withContext(Dispatchers.IO) { ModelloAsr.stato(ctx, m) }
            stato.value = s
            if (s is ModelloAsr.Stato.DaVerificare) stato.value = withContext(Dispatchers.IO) { ModelloAsr.verifica(ctx, m) }
            delay(if (s is ModelloAsr.Stato.Scarica) 1000L else 4000L)
        }
    }
    return stato
}

private fun mb(b: Long) = (b + 500_000) / 1_000_000

/** Riga di stato del modello [m], con la barra mentre si scarica. */
@Composable
fun RigaModello(s: ModelloAsr.Stato, m: ModelloAsr.Info = ModelloAsr.attuale) {
    when (s) {
        ModelloAsr.Stato.Assente -> Text("Modello non ancora scaricato (${m.mb} MB).", color = Pal.Yellow, fontSize = 13.sp)
        is ModelloAsr.Stato.Scarica -> {
            Text(
                "Scarico il modello… ${mb(s.fatti)} di ${mb(s.totale)} MB" + (s.pausa?.let { " ($it)" } ?: ""),
                color = Pal.Text, fontSize = 13.sp,
            )
            LinearProgressIndicator(
                progress = { if (s.totale > 0) (s.fatti.toFloat() / s.totale).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth(),
                color = Pal.Accent,
                trackColor = Pal.Surface2,
            )
        }
        ModelloAsr.Stato.DaVerificare -> Text("Scaricato: controllo che il file sia integro…", color = Pal.Text, fontSize = 13.sp)
        ModelloAsr.Stato.Pronto -> Text("Modello pronto: ${m.nome} (${m.mb} MB), funziona senza internet.", color = Pal.Green, fontSize = 13.sp)
        is ModelloAsr.Stato.Errore -> Text(s.messaggio, color = Pal.Red, fontSize = 13.sp)
    }
}

/** La scheda delle Impostazioni: modello, scaricamento, eliminazione, crediti. */
@Composable
fun SchedaSottotitoliAudio() {
    val ctx = LocalContext.current
    var versione by remember { mutableIntStateOf(0) }
    val s by rememberStatoModello(versione)
    var confermaElimina by remember { mutableStateOf(false) }
    Text("Sottotitoli dall'audio", color = Pal.Text, fontSize = 15.sp)
    Text(
        "Per gli episodi senza sottotitoli giapponesi: ${ModelloAsr.attuale.nome} ascolta l'audio e li scrive, " +
            "sul telefono e senza internet. È un modello addestrato proprio sulle voci in stile anime. " +
            "Ci vuole un po' (il telefono lavora a pieno e si scalda): puoi intanto usare altro, avvisa con una notifica. " +
            "Se il file non ha una traduzione, alla fine Claude la fa in italiano (serve internet).",
        color = Pal.Muted, fontSize = 12.sp, lineHeight = 17.sp,
    )
    val motivo = WhisperNativo.motivoNonDisponibile
    if (motivo != null) {
        Text("Su questo telefono non si può: $motivo.", color = Pal.Red, fontSize = 13.sp)
        return
    }
    RigaModello(s)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when (s) {
            ModelloAsr.Stato.Assente, is ModelloAsr.Stato.Errore -> Button(
                onClick = {
                    ModelloAsr.scarica(ctx)
                    versione++
                },
                colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
            ) { Text("Scarica il modello (${ModelloAsr.attuale.mb} MB)") }
            is ModelloAsr.Stato.Scarica -> OutlinedButton(onClick = {
                ModelloAsr.annullaScaricamento(ctx)
                versione++
            }) { Text("Annulla lo scaricamento", color = Pal.Text) }
            ModelloAsr.Stato.Pronto -> TextButton(onClick = { confermaElimina = true }) {
                Text("Elimina il modello", color = Pal.Red, fontSize = 13.sp)
            }
            else -> {}
        }
    }
    if (confermaElimina) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confermaElimina = false },
            title = { Text("Eliminare il modello?") },
            text = { Text("Liberi ${ModelloAsr.attuale.mb} MB. I sottotitoli già generati restano; per generarne altri andrà riscaricato.") },
            confirmButton = {
                TextButton(onClick = {
                    ModelloAsr.elimina(ctx)
                    confermaElimina = false
                    versione++
                }) { Text("Elimina", color = Pal.Accent) }
            },
            dismissButton = { TextButton(onClick = { confermaElimina = false }) { Text("Annulla") } },
            containerColor = Pal.Surface,
        )
    }
    Text(
        "Si scarica da Hugging Face (meglio col Wi-Fi). Anime Whisper di litagin (licenza MIT), costruito su " +
            "kotoba-whisper e Whisper di OpenAI; motore whisper.cpp e Silero VAD (licenza MIT).",
        color = Pal.Faint, fontSize = 11.sp, lineHeight = 15.sp,
    )
}

/**
 * La scheda delle Impostazioni per il microfono: un solo tasto per l'italiano e il giapponese. Due modelli: preciso
 * (predefinito) e veloce; si scarica e si usa quello scelto.
 */
@Composable
fun SchedaMicrofono() {
    val ctx = LocalContext.current
    var veloce by remember { mutableStateOf(Settings.microfonoVeloce(ctx)) }
    val m = if (veloce) ModelloAsr.VOCE_VELOCE else ModelloAsr.VOCE_PRECISA
    val altro = if (veloce) ModelloAsr.VOCE_PRECISA else ModelloAsr.VOCE_VELOCE
    var versione by remember { mutableIntStateOf(0) }
    val s by rememberStatoModello(versione, m)
    val sAltro by rememberStatoModello(versione, altro)
    var daEliminare by remember { mutableStateOf<ModelloAsr.Info?>(null) }
    Text("Microfono: italiano e giapponese insieme", color = Pal.Text, fontSize = 15.sp)
    Text(
        "Con il modello scaricato, il microfono di Classe e Sensei capisce l'italiano e il giapponese, anche nella " +
            "stessa frase, senza scegliere la lingua. Ascolta sul telefono, anche senza internet: il testo arriva quando " +
            "hai finito di parlare. Senza modello resta il riconoscimento di Google, una lingua alla volta.",
        color = Pal.Muted, fontSize = 12.sp, lineHeight = 17.sp,
    )
    val motivo = WhisperNativo.motivoNonDisponibile
    if (motivo != null) {
        Text("Su questo telefono non si può: $motivo.", color = Pal.Red, fontSize = 13.sp)
        return
    }
    OpzioneModello(
        scelta = !veloce,
        titolo = "Preciso · ${ModelloAsr.VOCE_PRECISA.nome}, ${ModelloAsr.VOCE_PRECISA.mb} MB",
        dettaglio = "Capisce molto meglio il giapponese detto con l'accento italiano. Ogni risposta richiede qualche secondo.",
    ) {
        veloce = false
        Settings.setMicrofonoVeloce(ctx, false)
        versione++
    }
    OpzioneModello(
        scelta = veloce,
        titolo = "Veloce · ${ModelloAsr.VOCE_VELOCE.nome}, ${ModelloAsr.VOCE_VELOCE.mb} MB",
        dettaglio = "Risponde prima, ma con l'accento sbaglia di più.",
    ) {
        veloce = true
        Settings.setMicrofonoVeloce(ctx, true)
        versione++
    }
    RigaModello(s, m)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when (s) {
            ModelloAsr.Stato.Assente, is ModelloAsr.Stato.Errore -> Button(
                onClick = {
                    ModelloAsr.scarica(ctx, m)
                    versione++
                },
                colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
            ) { Text("Scarica il modello (${m.mb} MB)") }
            is ModelloAsr.Stato.Scarica -> OutlinedButton(onClick = {
                ModelloAsr.annullaScaricamento(ctx, m)
                versione++
            }) { Text("Annulla lo scaricamento", color = Pal.Text) }
            ModelloAsr.Stato.Pronto -> TextButton(onClick = { daEliminare = m }) {
                Text("Elimina il modello", color = Pal.Red, fontSize = 13.sp)
            }
            else -> {}
        }
    }
    if (sAltro is ModelloAsr.Stato.Pronto) {
        TextButton(onClick = { daEliminare = altro }) {
            Text("Elimina l'altro modello, che non usi (${altro.mb} MB)", color = Pal.Muted, fontSize = 12.sp)
        }
    }
    daEliminare?.let { e ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { daEliminare = null },
            title = { Text("Eliminare ${e.nome}?") },
            text = {
                Text(
                    "Liberi ${e.mb} MB." + if (e === m) " Il microfono torna a quello di Google, una lingua alla volta." else "",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    ModelloAsr.elimina(ctx, e)
                    daEliminare = null
                    versione++
                }) { Text("Elimina", color = Pal.Accent) }
            },
            dismissButton = { TextButton(onClick = { daEliminare = null }) { Text("Annulla") } },
            containerColor = Pal.Surface,
        )
    }
    Text(
        "Si scarica da Hugging Face (meglio col Wi-Fi). Whisper di OpenAI (licenza MIT), motore whisper.cpp.",
        color = Pal.Faint, fontSize = 11.sp, lineHeight = 15.sp,
    )
}

/** Una delle due scelte del modello del microfono. */
@Composable
private fun OpzioneModello(scelta: Boolean, titolo: String, dettaglio: String, onScegli: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onScegli)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = scelta,
            onClick = onScegli,
            colors = RadioButtonDefaults.colors(selectedColor = Pal.Accent, unselectedColor = Pal.Muted),
        )
        Column(Modifier.weight(1f)) {
            Text(titolo, color = if (scelta) Pal.Text else Pal.TextSoft, fontSize = 14.sp)
            Text(dettaglio, color = Pal.Muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

/**
 * In Classe, finche' il modello del microfono non c'e': una riga per scaricarlo (poi il microfono capisce italiano e
 * giapponese insieme). Sparisce da sola quando il modello e' pronto.
 */
@Composable
fun RigaScaricaMicrofono(s: ModelloAsr.Stato, onScarica: () -> Unit, modifier: Modifier = Modifier) {
    val m = ModelloAsr.voce(LocalContext.current)
    if (s is ModelloAsr.Stato.Pronto || WhisperNativo.motivoNonDisponibile != null) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (s) {
            ModelloAsr.Stato.Assente, is ModelloAsr.Stato.Errore -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (s is ModelloAsr.Stato.Errore) s.messaggio
                        else "Un solo microfono per italiano e giapponese insieme: scarica il modello (${m.mb} MB, meglio col Wi-Fi).",
                        color = if (s is ModelloAsr.Stato.Errore) Pal.Red else Pal.Muted,
                        fontSize = 12.sp, lineHeight = 16.sp,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onScarica) { Text("Scarica", color = Pal.Accent, fontSize = 13.sp) }
                }
            }
            else -> RigaModello(s, m)
        }
    }
}

/** Nella scheda di un episodio: genera i sottotitoli dall'audio, segui l'avanzamento, riprova. */
@Composable
fun SezioneSottotitoliAudio(ep: Episodio, onApriImpostazioni: () -> Unit) {
    val ctx = LocalContext.current
    val lavoro = TrascrizioneService.stato.value
    val mio = lavoro != null && lavoro.episodioId == ep.id
    val mioInCorso = mio && lavoro != null && lavoro.inCorso
    // solo per gli episodi senza sottotitoli veri (quelli dentro il file o da un file sono migliori)
    if (ep.stato == "pronto" && ep.subOrigine != "generati" && !mioInCorso) return
    if (ep.stato == "analisi" || ep.stato == "errore") return

    var versione by remember { mutableIntStateOf(0) }
    val modello by rememberStatoModello(versione)
    val permesso = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // con o senza permesso si parte: senza, la notifica non si vede ma il lavoro va avanti
        TrascrizioneService.avvia(ctx, ep.id)
    }
    val avvia = {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            permesso.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            TrascrizioneService.avvia(ctx, ep.id)
        }
    }

    Column(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        app.nihongo.ui.SectionLabel("Sottotitoli dall'audio")
        val motivo = WhisperNativo.motivoNonDisponibile
        when {
            motivo != null -> Text("Su questo telefono non si può: $motivo.", color = Pal.Muted, fontSize = 13.sp)
            mioInCorso && lavoro != null -> {
                Text(
                    lavoro.dettaglio + (if (lavoro.restanteMs > 0) " · ancora circa ${durataBreve(lavoro.restanteMs)}" else ""),
                    color = Pal.Text, fontSize = 13.sp,
                )
                LinearProgressIndicator(
                    progress = { lavoro.progresso },
                    modifier = Modifier.fillMaxWidth(),
                    color = Pal.Accent,
                    trackColor = Pal.Surface2,
                )
                Text("Puoi chiudere questa scheda e usare il telefono: quando ha finito, arriva una notifica.", color = Pal.Muted, fontSize = 12.sp)
                OutlinedButton(onClick = { TrascrizioneService.annulla(ctx) }) { Text("Annulla", color = Pal.Text) }
            }
            lavoro != null && lavoro.inCorso -> Text("Sta già lavorando su «${lavoro.titolo}»: uno alla volta.", color = Pal.Muted, fontSize = 13.sp)
            modello !is ModelloAsr.Stato.Pronto -> {
                Text(
                    "Anime Whisper può ascoltare l'episodio e scrivere i sottotitoli giapponesi, sul telefono. " +
                        "Prima va scaricato il modello, una volta sola.",
                    color = Pal.Muted, fontSize = 13.sp, lineHeight = 18.sp,
                )
                RigaModello(modello)
                when (modello) {
                    ModelloAsr.Stato.Assente, is ModelloAsr.Stato.Errore -> Button(
                        onClick = {
                            ModelloAsr.scarica(ctx)
                            versione++
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
                    ) { Text("Scarica il modello (${ModelloAsr.attuale.mb} MB)") }
                    else -> {}
                }
                TextButton(onClick = onApriImpostazioni) { Text("Dettagli nelle Impostazioni", color = Pal.Muted, fontSize = 12.sp) }
            }
            else -> {
                // il rapporto (tempi, calore, motore) c'e' sia quando va bene sia quando no; resta anche dopo, in un file
                val salvato = remember(ep.id, lavoro?.fase) { TrascrizioneService.rapportoSalvato(ctx, ep.id) }
                val rapporto = if (mio && lavoro != null && lavoro.rapporto.isNotBlank()) lavoro.rapporto else salvato
                if (mio && lavoro != null && lavoro.fase == TrascrizioneService.Fase.ERRORE) {
                    Text("Non è riuscito: ${lavoro.errore}", color = Pal.Red, fontSize = 13.sp, lineHeight = 18.sp)
                } else if (mio && lavoro != null && lavoro.fase == TrascrizioneService.Fase.ANNULLATO) {
                    Text(lavoro.dettaglio, color = Pal.Muted, fontSize = 13.sp)
                } else if (mio && lavoro != null && lavoro.fase == TrascrizioneService.Fase.FINITO) {
                    Text("Fatto: ${lavoro.dettaglio}.", color = Pal.Green, fontSize = 13.sp, lineHeight = 18.sp)
                }
                if (rapporto != null) {
                    TextButton(onClick = { copia(ctx, rapporto) }) {
                        Text("Copia il rapporto (da incollare a Claude)", color = Pal.Muted, fontSize = 12.sp)
                    }
                }
                val riprende = TrascrizioneService.inSospeso(ctx, ep.id)
                Button(
                    onClick = avvia,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
                ) {
                    Text(
                        when {
                            riprende -> "Riprendi la trascrizione"
                            ep.subOrigine == "generati" -> "Rigenera i sottotitoli dall'audio"
                            else -> "Genera i sottotitoli dall'audio"
                        },
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    "Ascolta tutto l'episodio con il modello sul telefono: ci vuole un po' e il telefono si scalda. " +
                        "Le parole possono avere qualche errore. Se manca la traduzione, alla fine la fa Claude in italiano.",
                    color = Pal.Muted, fontSize = 12.sp, lineHeight = 17.sp,
                )
            }
        }
    }
}

private fun copia(ctx: Context, testo: String) {
    val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Rapporto Nihongo", testo))
}
