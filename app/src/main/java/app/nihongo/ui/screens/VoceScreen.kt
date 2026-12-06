package app.nihongo.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.nihongo.core.JapaneseText
import app.nihongo.media.VoceCheck
import app.nihongo.ui.Pal
import app.nihongo.ui.SectionLabel
import java.util.Locale

/** Stato di un motore di voce (sintesi vocale) trovato sul telefono. */
private class MotoreVoce(
    val pacchetto: String,
    val nome: String,
    val predefinito: Boolean,
    val lingua: Int,
    val voci: List<String>,
    val vociOfflinePronte: Int,
    val partito: Boolean,
) {
    val giapponese: Boolean
        get() = lingua == TextToSpeech.LANG_AVAILABLE || lingua == TextToSpeech.LANG_COUNTRY_AVAILABLE ||
            lingua == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE
}

private enum class Esito { OK, ATTENZIONE, NO }

private fun colore(e: Esito): Color = when (e) {
    Esito.OK -> Pal.Green
    Esito.ATTENZIONE -> Pal.Yellow
    Esito.NO -> Pal.Red
}

private const val FRASE_PROVA = "こんばんは、ジュゼッペさん。美咲です。今日も一緒に頑張りましょう。"

@Composable
fun VoceScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current

    var pronto by remember { mutableStateOf(false) }
    var servizi by remember { mutableStateOf<List<VoceCheck.Servizio>>(emptyList()) }
    var predefinito by remember { mutableStateOf<String?>(null) }
    var riconoscimento by remember { mutableStateOf(false) }
    var sulTelefono by remember { mutableStateOf<Boolean?>(null) }
    var supportoServizio by remember { mutableStateOf<String?>(null) }
    var supportoTelefono by remember { mutableStateOf<String?>(null) }
    val motori = remember { mutableStateListOf<MotoreVoce>() }
    val tts = remember { HashMap<String, TextToSpeech>() }
    val telefono = remember { VoceCheck.telefono(ctx) }

    var ascolto by remember { mutableStateOf<String?>(null) } // null, "servizio", "telefono"
    var parziale by remember { mutableStateOf("") }
    var esitoAscolto by remember { mutableStateOf<String?>(null) }
    var giapponeseSentito by remember { mutableStateOf<Boolean?>(null) }
    val rec = remember { arrayOfNulls<SpeechRecognizer>(1) }
    var parlaInCorso by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { rec[0]?.destroy() }
            tts.values.forEach { runCatching { it.stop(); it.shutdown() } }
        }
    }

    LaunchedEffect(Unit) {
        servizi = VoceCheck.serviziRiconoscimento(ctx)
        predefinito = VoceCheck.servizioPredefinito(ctx)
        riconoscimento = SpeechRecognizer.isRecognitionAvailable(ctx)
        if (Build.VERSION.SDK_INT >= 31) sulTelefono = SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)
        if (Build.VERSION.SDK_INT >= 33) {
            if (riconoscimento) supportoServizio = VoceCheck.supportoLingue(ctx, false) ?: "non ha risposto"
            if (sulTelefono == true) supportoTelefono = VoceCheck.supportoLingue(ctx, true) ?: "non ha risposto"
        }
        // Motori di voce: la lista si legge da un motore qualunque, poi si apre ognuno per vedere il giapponese
        val sonda = VoceCheck.apriTts(ctx, null)
        val elenco = sonda?.engines ?: emptyList()
        val pred = sonda?.defaultEngine
        runCatching { sonda?.shutdown() }
        for (e in elenco) {
            val t = VoceCheck.apriTts(ctx, e.name)
            if (t == null) {
                motori.add(MotoreVoce(e.name, e.label, e.name == pred, TextToSpeech.LANG_NOT_SUPPORTED, emptyList(), 0, false))
                continue
            }
            tts[e.name] = t
            val voci = VoceCheck.vociGiapponesi(t)
            motori.add(
                MotoreVoce(
                    pacchetto = e.name,
                    nome = e.label,
                    predefinito = e.name == pred,
                    lingua = VoceCheck.linguaGiapponese(t),
                    voci = voci.map { VoceCheck.descriviVoce(it) },
                    vociOfflinePronte = voci.count { !it.isNetworkConnectionRequired && !VoceCheck.daScaricare(it) },
                    partito = true,
                )
            )
        }
        pronto = true
    }

    fun fineAscolto() {
        runCatching { rec[0]?.destroy() }
        rec[0] = null
        ascolto = null
    }

    fun avviaAscolto(suTelefono: Boolean) {
        fineAscolto()
        esitoAscolto = null
        parziale = ""
        val r = try {
            if (suTelefono && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
            else SpeechRecognizer.createSpeechRecognizer(ctx)
        } catch (e: Exception) {
            esitoAscolto = "Il riconoscitore non si apre (${e.javaClass.simpleName})"
            return
        }
        rec[0] = r
        ascolto = if (suTelefono) "telefono" else "servizio"
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                esitoAscolto = "Errore: " + VoceCheck.nomeErrore(error)
                if (giapponeseSentito != true) giapponeseSentito = false
                fineAscolto()
            }

            override fun onResults(results: Bundle?) {
                val testo = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                esitoAscolto = if (testo.isBlank()) "Non ha riconosciuto niente" else "Ha capito: «$testo»"
                val ja = JapaneseText.hasJapanese(testo)
                if (giapponeseSentito != true) giapponeseSentito = ja
                fineAscolto()
            }

            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { parziale = it }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        try {
            r.startListening(VoceCheck.intentGiapponese())
        } catch (e: Exception) {
            esitoAscolto = "Non riesco ad ascoltare (${e.javaClass.simpleName})"
            fineAscolto()
        }
    }

    var dopoPermesso by remember { mutableStateOf<Boolean?>(null) }
    val permesso = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val suTelefono = dopoPermesso
        dopoPermesso = null
        if (ok && suTelefono != null) avviaAscolto(suTelefono)
        else if (!ok) esitoAscolto = "Permesso del microfono negato: senza, la parte parlata non può funzionare."
    }

    fun ascolta(suTelefono: Boolean) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            avviaAscolto(suTelefono)
        } else {
            dopoPermesso = suTelefono
            permesso.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun parla(m: MotoreVoce) {
        val t = tts[m.pacchetto] ?: return
        runCatching {
            val voce = VoceCheck.vociGiapponesi(t).firstOrNull { !it.isNetworkConnectionRequired && !VoceCheck.daScaricare(it) }
            if (voce != null) t.voice = voce else t.language = Locale.JAPAN
            t.speak(FRASE_PROVA, TextToSpeech.QUEUE_FLUSH, null, "prova")
            parlaInCorso = m.pacchetto
        }
    }

    // --- Verdetti ---
    val (vRic, tRic) = when {
        giapponeseSentito == true -> Esito.OK to "Il telefono capisce il giapponese parlato (prova d'ascolto riuscita)."
        !riconoscimento && servizi.isEmpty() && sulTelefono != true ->
            Esito.NO to "Nessun riconoscimento vocale sul telefono: per la parte parlata serve Whisper dentro l'app."
        (supportoServizio ?: "").contains("INSTALLATO") || (supportoTelefono ?: "").contains("INSTALLATO") ->
            Esito.ATTENZIONE to "Dichiara il giapponese installato: fai la prova d'ascolto per esserne sicuri."
        giapponeseSentito == false ->
            Esito.NO to "Il riconoscimento c'è, ma con il giapponese non ha funzionato: serve Whisper dentro l'app."
        else -> Esito.ATTENZIONE to "C'è un riconoscimento vocale: fai la prova d'ascolto qui sotto per vedere se capisce il giapponese."
    }
    val conGiapponese = motori.filter { it.giapponese }
    val (vVoce, tVoce) = when {
        !pronto -> Esito.ATTENZIONE to "Controllo in corso…"
        motori.isEmpty() -> Esito.NO to "Nessun motore di voce installato: la voce di Misaki dovrà stare dentro l'app o arrivare da un servizio online."
        conGiapponese.any { it.vociOfflinePronte > 0 } -> Esito.OK to "C'è una voce giapponese che funziona senza internet: ascolta la prova e giudica se è troppo robotica."
        conGiapponese.isNotEmpty() -> Esito.ATTENZIONE to "Il giapponese c'è ma va scaricato dalle impostazioni del motore di voce, oppure è solo online."
        motori.any { it.lingua == TextToSpeech.LANG_MISSING_DATA } -> Esito.ATTENZIONE to "Un motore ha il giapponese ma i dati non sono scaricati."
        else -> Esito.NO to "Nessuna voce giapponese sul telefono: servirà una voce dentro l'app o un servizio online."
    }
    val vWhisper = if (telefono.reggeWhisper) Esito.OK else Esito.ATTENZIONE
    val tWhisper = if (telefono.reggeWhisper) {
        "Il telefono regge Whisper senza problemi (%.0f GB di RAM, %.0f GB liberi).".format(telefono.ramGb, telefono.liberoGb)
    } else {
        "Risorse al limite per Whisper (%.1f GB di RAM, %.1f GB liberi).".format(telefono.ramGb, telefono.liberoGb)
    }

    fun rapporto(): String = buildString {
        appendLine("CONTROLLO VOCE - Nihongo")
        appendLine("Telefono: ${telefono.modello}, ${telefono.android}")
        appendLine("ABI: ${telefono.abi} | RAM: %.1f GB | libero: %.1f GB | core: %d".format(telefono.ramGb, telefono.liberoGb, telefono.core))
        appendLine()
        appendLine("RICONOSCIMENTO VOCALE")
        appendLine("Disponibile per le app: ${if (riconoscimento) "si" else "no"}")
        appendLine("Servizi installati: ${if (servizi.isEmpty()) "nessuno" else servizi.joinToString { "${it.nome} (${it.pacchetto})" }}")
        appendLine("Predefinito: ${predefinito ?: "non leggibile"}")
        appendLine("Riconoscimento sul telefono (offline): ${when (sulTelefono) { true -> "si"; false -> "no"; null -> "non verificabile" }}")
        supportoServizio?.let { appendLine("Lingue del servizio: $it") }
        supportoTelefono?.let { appendLine("Lingue sul telefono: $it") }
        appendLine("Prova d'ascolto: ${esitoAscolto ?: "non fatta"}")
        appendLine()
        appendLine("VOCI (sintesi vocale)")
        if (motori.isEmpty()) appendLine("Nessun motore di voce")
        motori.forEach { m ->
            appendLine("- ${m.nome} (${m.pacchetto})${if (m.predefinito) " [predefinito]" else ""}: " +
                (if (!m.partito) "non parte" else VoceCheck.descriviLingua(m.lingua)) +
                ", voci giapponesi: ${m.voci.size}, pronte offline: ${m.vociOfflinePronte}")
            m.voci.take(4).forEach { appendLine("    $it") }
        }
        appendLine()
        appendLine("VERDETTI")
        appendLine("Ascolto: $tRic")
        appendLine("Voce: $tVoce")
        appendLine("Whisper: $tWhisper")
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Pal.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro", tint = Pal.Text) }
            Text("Controllo voce", color = Pal.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "Verifico cosa c'è sul telefono per la parte parlata. Non viene inviato niente da nessuna parte.",
                color = Pal.Muted, fontSize = 13.sp, lineHeight = 18.sp,
            )

            // In breve
            Column(Modifier.fillMaxWidth().background(Pal.Surface, RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("In breve")
                if (!pronto) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = Pal.Accent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Controllo in corso…", color = Pal.Muted, fontSize = 13.sp)
                    }
                }
                Verdetto("Capire la tua voce", tRic, vRic)
                Verdetto("Voce di Misaki", tVoce, vVoce)
                Verdetto("Whisper dentro l'app", tWhisper, vWhisper)
            }

            // Riconoscimento
            SectionLabel("Riconoscimento vocale")
            Column(Modifier.fillMaxWidth().background(Pal.Surface, RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Riga("Disponibile per le app", if (riconoscimento) "sì" else "no")
                Riga("Servizi installati", if (servizi.isEmpty()) "nessuno" else servizi.joinToString { it.nome })
                Riga("Riconoscimento offline", when (sulTelefono) { true -> "sì"; false -> "no"; null -> "non verificabile" })
                supportoServizio?.let { Riga("Lingue del servizio", it) }
                supportoTelefono?.let { Riga("Lingue offline", it) }
                Spacer(Modifier.height(6.dp))
                Text("Prova d'ascolto: tocca, poi di' ad alta voce «こんにちは» (konnichiwa).", color = Pal.TextSoft, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { if (ascolto == null) ascolta(false) else fineAscolto() },
                        enabled = riconoscimento || servizi.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
                    ) { Text(if (ascolto == "servizio") "Ferma" else "Ascoltami") }
                    if (sulTelefono == true) {
                        OutlinedButton(onClick = { if (ascolto == null) ascolta(true) else fineAscolto() }) {
                            Text(if (ascolto == "telefono") "Ferma" else "Ascoltami offline", color = Pal.Text)
                        }
                    }
                }
                if (ascolto != null) Text("Sto ascoltando… ${parziale}", color = Pal.Yellow, fontSize = 14.sp)
                esitoAscolto?.let { Text(it, color = if (giapponeseSentito == true) Pal.Green else Pal.Yellow, fontSize = 14.sp) }
                if (!riconoscimento && servizi.isEmpty()) {
                    Text("Nessun servizio installato: la prova d'ascolto non è possibile.", color = Pal.Muted, fontSize = 12.sp)
                }
            }

            // Voci
            SectionLabel("Voci (sintesi vocale)")
            if (pronto && motori.isEmpty()) {
                Text("Nessun motore di voce installato sul telefono.", color = Pal.Muted, fontSize = 14.sp)
            }
            motori.forEach { m ->
                Column(Modifier.fillMaxWidth().background(Pal.Surface, RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(m.nome + if (m.predefinito) " · predefinito" else "", color = Pal.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (!m.partito) "Non parte" else VoceCheck.descriviLingua(m.lingua),
                        color = if (m.giapponese) Pal.Green else Pal.Yellow, fontSize = 13.sp,
                    )
                    m.voci.take(4).forEach { Text(it, color = Pal.Muted, fontSize = 12.sp) }
                    if (m.giapponese) {
                        OutlinedButton(onClick = { parla(m) }) {
                            Text(if (parlaInCorso == m.pacchetto) "Ascolta di nuovo" else "Ascolta la prova", color = Pal.Text)
                        }
                    }
                }
            }

            // Telefono
            SectionLabel("Telefono")
            Column(Modifier.fillMaxWidth().background(Pal.Surface, RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Riga("Modello", telefono.modello)
                Riga("Sistema", telefono.android)
                Riga("Memoria", "%.1f GB di RAM · %.1f GB liberi".format(telefono.ramGb, telefono.liberoGb))
                Riga("Processore", "${telefono.core} core · ${telefono.abi}")
            }

            Button(
                onClick = { copia(ctx, rapporto()) },
                enabled = pronto,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
            ) { Text("Copia il rapporto", fontWeight = FontWeight.SemiBold) }
            Text(
                "Fai prima la prova d'ascolto, poi copia il rapporto e incollalo nella chat con Claude: si sceglie la strada da lì.",
                color = Pal.Muted, fontSize = 12.sp, lineHeight = 17.sp,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun copia(ctx: Context, testo: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Controllo voce", testo))
}

@Composable
private fun Verdetto(titolo: String, testo: String, esito: Esito) {
    Column {
        Text(titolo, color = colore(esito), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(testo, color = Pal.TextSoft, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
private fun Riga(etichetta: String, valore: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(etichetta, color = Pal.Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(valore, color = Pal.Text, fontSize = 13.sp, modifier = Modifier.weight(1.3f))
    }
}
