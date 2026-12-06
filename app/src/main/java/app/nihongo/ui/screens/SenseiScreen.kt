package app.nihongo.ui.screens

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nihongo.ai.Claude
import app.nihongo.ai.Misaki
import app.nihongo.data.ChatMsg
import app.nihongo.data.ChatStore
import app.nihongo.data.SecureStore
import app.nihongo.data.Settings
import app.nihongo.ui.MisakiAvatar
import app.nihongo.ui.Pal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Quanti messaggi recenti mandare a Claude a ogni turno (il quaderno dei progressi arrivera' dopo). */
private const val HISTORY_LIMIT = 40

class SenseiViewModel(app: Application) : AndroidViewModel(app) {
    val msgs = mutableStateListOf<ChatMsg>().apply { addAll(ChatStore.load(app)) }
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var needsKey by mutableStateOf(false)
        private set

    private val ctx get() = getApplication<Application>()

    fun send(text: String, hidden: Boolean = false) {
        val t = text.trim()
        if (t.isEmpty() || busy) return
        msgs.add(ChatMsg("user", t, hidden))
        ChatStore.save(ctx, msgs)
        ask()
    }

    fun startLesson() = send(Misaki.START_LESSON, hidden = true)

    /** Riprova dopo un errore: l'ultimo messaggio di Giuseppe e' gia' salvato. */
    fun retry() {
        if (!busy && msgs.lastOrNull()?.role == "user") ask()
    }

    fun newConversation() {
        if (busy) return
        msgs.clear()
        ChatStore.clear(ctx)
        error = null
    }

    private fun ask() {
        val key = SecureStore.loadApiKey(ctx)
        if (key.isNullOrBlank()) {
            needsKey = true
            error = "Manca la chiave API di Claude: inseriscila nelle Impostazioni."
            return
        }
        needsKey = false
        error = null
        busy = true
        val model = Settings.senseiModel(ctx)
        val history = Claude.normalize(msgs.takeLast(HISTORY_LIMIT).map { Claude.Msg(it.role, it.text) })
        viewModelScope.launch {
            try {
                val reply = withContext(Dispatchers.IO) {
                    Claude.send(key, model, Misaki.systemPrompt(), history)
                }
                msgs.add(ChatMsg("assistant", reply.ifBlank { "…" }))
                ChatStore.save(ctx, msgs)
            } catch (e: Claude.ApiError) {
                error = e.message
            } catch (e: Exception) {
                error = "Collegamento non riuscito: controlla internet e riprova."
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun SenseiScreen(onOpenSettings: () -> Unit) {
    val vm: SenseiViewModel = viewModel()
    val ctx = LocalContext.current
    val showTranslation = remember { Settings.showTranslation(ctx) }
    var input by rememberSaveable { mutableStateOf("") }
    var confirmNew by remember { mutableStateOf(false) }
    val visible = vm.msgs.filter { !it.hidden }
    val listState = rememberLazyListState()

    LaunchedEffect(visible.size, vm.busy) {
        val last = visible.size + (if (vm.busy) 1 else 0) - 1
        if (last >= 0) listState.animateScrollToItem(last)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        // Intestazione
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MisakiAvatar(48.dp)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text("Misaki-sensei", color = Pal.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text("Conversazione scritta · la voce arriva piu' avanti", color = Pal.Muted, fontSize = 12.sp)
            }
            IconButton(onClick = { confirmNew = true }, enabled = vm.msgs.isNotEmpty() && !vm.busy) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Nuova conversazione", tint = Pal.Muted)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Pal.Surface2))

        // Messaggi
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (visible.isEmpty() && !vm.busy) {
                Column(
                    Modifier.fillMaxSize().padding(28.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    MisakiAvatar(72.dp)
                    Spacer(Modifier.height(16.dp))
                    Text("こんにちは", color = Pal.Text, fontSize = 22.sp)
                    Text("Sono Misaki, la tua insegnante.", color = Pal.Muted, fontSize = 14.sp)
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = { vm.startLesson() },
                        colors = ButtonDefaults.buttonColors(containerColor = Pal.Accent, contentColor = Pal.Bg),
                    ) { Text("Inizia la lezione", fontWeight = FontWeight.SemiBold) }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(visible) { m ->
                        if (m.role == "assistant") MisakiBubble(m.text, showTranslation) else UserBubble(m.text)
                    }
                    if (vm.busy) item(key = "typing") { TypingBubble() }
                }
            }
        }

        // Errore
        vm.error?.let { err ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .background(Pal.YellowSoft, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(err, color = Pal.Yellow, fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (vm.needsKey) {
                    TextButton(onClick = onOpenSettings) { Text("Impostazioni", color = Pal.Text) }
                } else {
                    TextButton(onClick = { vm.retry() }) { Text("Riprova", color = Pal.Text) }
                }
            }
        }

        // Scrittura
        Row(
            Modifier
                .fillMaxWidth()
                .background(Pal.Nav)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Scrivi in giapponese…", color = Pal.Faint) },
                maxLines = 4,
                shape = RoundedCornerShape(22.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Pal.Accent,
                    unfocusedBorderColor = Pal.Line,
                    focusedContainerColor = Pal.Surface,
                    unfocusedContainerColor = Pal.Surface,
                    cursorColor = Pal.Accent,
                ),
            )
            Spacer(Modifier.size(8.dp))
            Box(
                Modifier
                    .size(48.dp)
                    .background(if (input.isBlank() || vm.busy) Pal.Surface2 else Pal.Accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                IconButton(
                    onClick = {
                        vm.send(input)
                        input = ""
                    },
                    enabled = input.isNotBlank() && !vm.busy,
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Invia",
                        tint = if (input.isBlank() || vm.busy) Pal.Faint else Pal.Bg,
                    )
                }
            }
        }
    }

    if (confirmNew) {
        AlertDialog(
            onDismissRequest = { confirmNew = false },
            title = { Text("Nuova conversazione?") },
            text = { Text("La conversazione attuale viene cancellata da questo telefono.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.newConversation()
                    confirmNew = false
                }) { Text("Cancella", color = Pal.Accent) }
            },
            dismissButton = { TextButton(onClick = { confirmNew = false }) { Text("Annulla") } },
            containerColor = Pal.Surface,
        )
    }
}

/** Le righe di Misaki: normali (giapponese), "→ " traduzione, "✎ " correzione. */
@Composable
private fun MisakiBubble(text: String, showTranslation: Boolean) {
    Row(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .widthIn(max = 320.dp)
                .background(Pal.Surface, RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    text.lines().map { it.trimEnd() }.filter { it.isNotBlank() }.forEach { line ->
                        when {
                            line.startsWith(Misaki.TRANSLATION_PREFIX.trim()) -> if (showTranslation) {
                                Text(
                                    line.removePrefix(Misaki.TRANSLATION_PREFIX.trim()).trim(),
                                    color = Pal.Muted,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                )
                            }
                            line.startsWith(Misaki.NOTE_PREFIX.trim()) -> Text(
                                line.removePrefix(Misaki.NOTE_PREFIX.trim()).trim(),
                                color = Pal.Yellow,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Pal.YellowSoft, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                            else -> Text(line, color = Pal.Text, fontSize = 18.sp, lineHeight = 26.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        SelectionContainer {
            Text(
                text,
                color = Pal.Text,
                fontSize = 17.sp,
                lineHeight = 24.sp,
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .background(Pal.AccentSoft, RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp))
                    .border(1.dp, Pal.AccentLine, RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun TypingBubble() {
    Row(
        Modifier
            .background(Pal.Surface, RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(16.dp), color = Pal.Accent, strokeWidth = 2.dp)
        Spacer(Modifier.size(10.dp))
        Text("Misaki sta scrivendo…", color = Pal.Muted, fontSize = 13.sp)
    }
}
