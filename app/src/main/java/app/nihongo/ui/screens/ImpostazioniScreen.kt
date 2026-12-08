package app.nihongo.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nihongo.BuildConfigInfo
import app.nihongo.ai.Claude
import app.nihongo.ai.Parlato
import app.nihongo.data.SecureStore
import app.nihongo.data.Settings
import app.nihongo.ui.Pal
import app.nihongo.ui.ScreenTitle
import app.nihongo.ui.SectionLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ImpostazioniScreen(onControlloVoce: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tail by remember { mutableStateOf(SecureStore.maskedTail(ctx)) }
    var keyInput by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(Settings.senseiModel(ctx)) }
    var translation by remember { mutableStateOf(Settings.showTranslation(ctx)) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val voceMisaki = remember { Settings.misakiVoceNome(ctx) }
    var kanjiAlGiorno by remember { mutableStateOf(Settings.kanjiAlGiorno(ctx)) }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
    ) {
        ScreenTitle("Impostazioni")

        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("Claude")
            Card {
                Text("Chiave API", color = Pal.Text, fontSize = 15.sp)
                Text(
                    if (tail != null) "Salvata e cifrata sul telefono (finisce con …$tail)"
                    else "Non ancora inserita. La crei nella Claude Console.",
                    color = if (tail != null) Pal.Green else Pal.Yellow,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(if (tail != null) "Incolla una chiave nuova" else "Incolla qui la chiave", color = Pal.Faint) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    colors = fieldColors(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            SecureStore.saveApiKey(ctx, keyInput)
                            keyInput = ""
                            tail = SecureStore.maskedTail(ctx)
                            testResult = null
                        },
                        enabled = keyInput.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
                    ) { Text("Salva") }
                    OutlinedButton(
                        onClick = {
                            val key = SecureStore.loadApiKey(ctx)
                            if (key == null) {
                                testResult = false to "Non riesco a leggere la chiave salvata: inseriscila di nuovo."
                                tail = null
                            } else {
                            testing = true
                            testResult = null
                            scope.launch {
                                testResult = try {
                                    withContext(Dispatchers.IO) {
                                        Claude.send(key, Claude.HAIKU, "Rispondi solo con: OK", listOf(Claude.Msg("user", "ping")), 10)
                                    }
                                    true to "Collegamento riuscito."
                                } catch (e: Claude.ApiError) {
                                    false to (e.message ?: "Errore")
                                } catch (e: Exception) {
                                    false to "Nessuna risposta: controlla internet."
                                }
                                testing = false
                            }
                            }
                        },
                        enabled = tail != null && !testing,
                    ) { Text(if (testing) "Provo…" else "Prova collegamento", color = Pal.Text) }
                }
                testResult?.let { (ok, msg) ->
                    Text(msg, color = if (ok) Pal.Green else Pal.Yellow, fontSize = 13.sp)
                }
                if (tail != null) {
                    TextButton(onClick = {
                        SecureStore.clearApiKey(ctx)
                        tail = null
                        testResult = null
                    }) { Text("Cancella la chiave salvata", color = Pal.Red, fontSize = 13.sp) }
                }
            }

            Card {
                Text("Modello per parlare con Misaki", color = Pal.Text, fontSize = 15.sp)
                Text("Sonnet sbaglia meno sulle sfumature; Haiku e' piu' rapido ed economico.", color = Pal.Muted, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Claude.SONNET to "Sonnet", Claude.HAIKU to "Haiku").forEach { (id, label) ->
                        FilterChip(
                            selected = model == id,
                            onClick = {
                                model = id
                                Settings.setSenseiModel(ctx, id)
                            },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Pal.AccentSoft,
                                selectedLabelColor = Pal.Text,
                                labelColor = Pal.Muted,
                            ),
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            SectionLabel("Lezioni")
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Traduzione italiana sotto le frasi", color = Pal.Text, fontSize = 15.sp)
                        Text("Vale dalla prossima apertura della scheda Sensei.", color = Pal.Muted, fontSize = 12.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = translation,
                        onCheckedChange = {
                            translation = it
                            Settings.setShowTranslation(ctx, it)
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = Pal.Accent, checkedThumbColor = Pal.Bg),
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            SectionLabel("Kanji")
            Card {
                Text("Kanji nuovi al giorno", color = Pal.Text, fontSize = 15.sp)
                Text(
                    "Più nuovi vuol dire anche più ripassi nei giorni dopo: con 10 sono circa 20-25 minuti al giorno.",
                    color = Pal.Muted, fontSize = 12.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 15).forEach { n ->
                        FilterChip(
                            selected = kanjiAlGiorno == n,
                            onClick = {
                                kanjiAlGiorno = n
                                Settings.setKanjiAlGiorno(ctx, n)
                            },
                            label = { Text("$n") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Pal.AccentSoft,
                                selectedLabelColor = Pal.Text,
                                labelColor = Pal.Muted,
                            ),
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            SectionLabel("Episodi")
            Card { SchedaSottotitoliAudio() }

            Spacer(Modifier.height(6.dp))
            SectionLabel("Voce")
            Card { SchedaMicrofono() }
            Card {
                Text("Voce di Misaki", color = Pal.Text, fontSize = 15.sp)
                Text(
                    if (voceMisaki != null) "Scelta: ${Parlato.etichettaVoce(voceMisaki)}"
                    else "Non ancora scelta: per ora legge con la voce giapponese di base di Google.",
                    color = if (voceMisaki != null) Pal.Green else Pal.Yellow,
                    fontSize = 12.sp,
                )
                Text(
                    "Nel controllo voce ascolti le voci giapponesi del telefono e scegli quella di Misaki. " +
                        "Lì verifichi anche che il telefono capisca il giapponese parlato.",
                    color = Pal.Muted, fontSize = 12.sp,
                )
                OutlinedButton(onClick = onControlloVoce) { Text("Scegli la voce e controlla", color = Pal.Text) }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                "Versione ${BuildConfigInfo.versionName(ctx)}. La conversazione e la chiave restano sul telefono: " +
                    "a Claude arrivano solo i messaggi della lezione.",
                color = Pal.Faint,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Pal.Surface, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Pal.Accent,
    unfocusedBorderColor = Pal.Line,
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    cursorColor = Pal.Accent,
)
