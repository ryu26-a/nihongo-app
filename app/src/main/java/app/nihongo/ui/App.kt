package app.nihongo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nihongo.data.Classe
import app.nihongo.data.Libreria
import app.nihongo.ui.screens.ClasseScreen
import app.nihongo.ui.screens.ImpostazioniScreen
import app.nihongo.ui.screens.KanjiRipassoScreen
import app.nihongo.ui.screens.KanjiSchedaScreen
import app.nihongo.ui.screens.KanjiScreen
import app.nihongo.ui.screens.LezioneScreen
import app.nihongo.ui.screens.LibreriaScreen
import app.nihongo.ui.screens.PercorsoScreen
import app.nihongo.ui.screens.PlayerScreen
import app.nihongo.ui.screens.RipassoScreen
import app.nihongo.ui.screens.SenseiScreen
import app.nihongo.ui.screens.SenseiViewModel
import app.nihongo.ui.screens.VoceScreen
import app.nihongo.ui.screens.righeDaInterrogare

/** Le schede in basso. Kanji ha come icona il kanji 漢, come nella bozza. */
enum class Tab(val label: String, val icon: ImageVector?, val glifo: String? = null) {
    Libreria("Libreria", Icons.Outlined.VideoLibrary),
    Kanji("Kanji", null, "漢"),
    Ripasso("Ripasso", Icons.Outlined.Style),
    InClasse("Classe", Icons.Outlined.School),
    Sensei("Sensei", Icons.Outlined.ChatBubbleOutline),
    Impostazioni("Impostaz.", Icons.Outlined.Settings),
}

/**
 * Schermate a tutto schermo sopra le schede, in pila (indietro torna alla precedente):
 * "percorso", "voce", "player|<id>|<ms>", "kanji|<kanji>", "kanjiripasso|<sessione>", "classe|<lezione>".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun App() {
    var tab by rememberSaveable { mutableStateOf(Tab.Sensei) }
    var pila by rememberSaveable { mutableStateOf("") }
    val sensei: SenseiViewModel = viewModel()
    val ctx = LocalContext.current

    val schermate = pila.split('\n').filter { it.isNotEmpty() }
    fun apri(s: String) {
        pila = (schermate + s).joinToString("\n")
    }
    fun indietro() {
        pila = schermate.dropLast(1).joinToString("\n")
    }
    fun chiudiTutto() {
        pila = ""
    }

    BackHandler(enabled = schermate.isNotEmpty()) { indietro() }

    /** Lezione in classe sulle battute di un episodio (dalla Libreria o dal player). */
    fun lezioneSuEpisodio(episodioId: String, titolo: String, righe: List<Pair<String, String?>>) {
        if (righe.isEmpty()) return
        val generati = Libreria.trova(ctx, episodioId)?.subOrigine == "generati"
        apri("classe|" + Classe.nuovaSuEpisodio(ctx, episodioId, titolo, righe, generati))
    }

    val s = schermate.lastOrNull()
    when {
        s != null && s.startsWith("classe|") -> {
            LezioneScreen(
                id = s.removePrefix("classe|"),
                onBack = { indietro() },
                onApriImpostazioni = {
                    chiudiTutto()
                    tab = Tab.Impostazioni
                },
            )
            return
        }
        s == "percorso" -> {
            PercorsoScreen(
                onBack = { indietro() },
                onVerifica = {
                    chiudiTutto()
                    tab = Tab.Sensei
                    sensei.startVerifica()
                },
            )
            return
        }
        s == "voce" -> {
            VoceScreen(onBack = { indietro() })
            return
        }
        s != null && s.startsWith("player|") -> {
            val parti = s.split("|")
            PlayerScreen(
                episodioId = parti.getOrElse(1) { "" },
                inizioMs = parti.getOrNull(2)?.toLongOrNull() ?: -1L,
                onBack = { indietro() },
                onChiediMisaki = { testo ->
                    chiudiTutto()
                    tab = Tab.Sensei
                    sensei.send(testo)
                },
                onApriKanji = { k -> apri("kanji|$k") },
                onInterrogami = { titolo, righe ->
                    val generati = Libreria.trova(ctx, parti.getOrElse(1) { "" })?.subOrigine == "generati"
                    chiudiTutto()
                    tab = Tab.Sensei
                    sensei.interrogaEpisodio(titolo, righe, generati)
                },
                onLezione = { titolo, righe -> lezioneSuEpisodio(parti.getOrElse(1) { "" }, titolo, righe) },
                onSpiegaInClasse = { argomento -> apri("classe|" + Classe.nuovaLibera(ctx, argomento)) },
            )
            return
        }
        s != null && s.startsWith("kanji|") -> {
            KanjiSchedaScreen(
                kanji = s.removePrefix("kanji|"),
                onBack = { indietro() },
                onRiascolta = { id, ms -> apri("player|$id|$ms") },
            )
            return
        }
        s != null && s.startsWith("kanjiripasso|") -> {
            KanjiRipassoScreen(
                sessione = s.removePrefix("kanjiripasso|"),
                onBack = { indietro() },
                onApri = { k -> apri("kanji|$k") },
            )
            return
        }
    }

    Scaffold(
        containerColor = Pal.Bg,
        bottomBar = {
            NavigationBar(containerColor = Pal.Nav) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = {
                            if (t.icon != null) Icon(t.icon, contentDescription = null)
                            else Text(t.glifo ?: "", fontSize = 20.sp)
                        },
                        label = { Text(t.label, maxLines = 1, overflow = TextOverflow.Clip) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Pal.Accent,
                            selectedTextColor = Pal.Accent,
                            indicatorColor = Pal.AccentSoft,
                            unselectedIconColor = Pal.Muted,
                            unselectedTextColor = Pal.Muted,
                        ),
                    )
                }
            }
        },
    ) { pad ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .consumeWindowInsets(pad)
        ) {
            when (tab) {
                Tab.Libreria -> LibreriaScreen(
                    onPlay = { id -> apri("player|$id|-1") },
                    onInterroga = { ep ->
                        val righe = righeDaInterrogare(Libreria.battute(ctx, ep.id, "ja"), Libreria.battute(ctx, ep.id, "tr"), null)
                        tab = Tab.Sensei
                        sensei.interrogaEpisodio(ep.titolo, righe, ep.subOrigine == "generati")
                    },
                    onImpostazioni = { tab = Tab.Impostazioni },
                    onLezione = { ep ->
                        val righe = righeDaInterrogare(Libreria.battute(ctx, ep.id, "ja"), Libreria.battute(ctx, ep.id, "tr"), null)
                        lezioneSuEpisodio(ep.id, ep.titolo, righe)
                    },
                )
                Tab.Kanji -> KanjiScreen(
                    onApri = { k -> apri("kanji|$k") },
                    onRipasso = { apri("kanjiripasso|${System.currentTimeMillis()}") },
                )
                Tab.Ripasso -> RipassoScreen(onAscolta = { id, ms -> apri("player|$id|$ms") })
                Tab.InClasse -> ClasseScreen(onApri = { id -> apri("classe|$id") })
                Tab.Sensei -> SenseiScreen(
                    onOpenSettings = { tab = Tab.Impostazioni },
                    onOpenPercorso = { apri("percorso") },
                )
                Tab.Impostazioni -> ImpostazioniScreen(onControlloVoce = { apri("voce") })
            }
        }
    }
}
