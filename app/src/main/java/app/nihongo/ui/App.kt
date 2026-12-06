package app.nihongo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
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
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nihongo.ui.screens.ImpostazioniScreen
import app.nihongo.ui.screens.LibreriaScreen
import app.nihongo.ui.screens.PercorsoScreen
import app.nihongo.ui.screens.PlayerScreen
import app.nihongo.ui.screens.RipassoScreen
import app.nihongo.ui.screens.SenseiScreen
import app.nihongo.ui.screens.SenseiViewModel
import app.nihongo.ui.screens.VoceScreen

enum class Tab(val label: String, val icon: ImageVector) {
    Libreria("Libreria", Icons.Outlined.VideoLibrary),
    Ripasso("Ripasso", Icons.Outlined.Style),
    Sensei("Sensei", Icons.Outlined.ChatBubbleOutline),
    Impostazioni("Impostazioni", Icons.Outlined.Settings),
}

/** Schermate a tutto schermo sopra le schede: "percorso", "voce" oppure "player|<id>|<ms>". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun App() {
    var tab by rememberSaveable { mutableStateOf(Tab.Sensei) }
    var sopra by rememberSaveable { mutableStateOf<String?>(null) }
    val sensei: SenseiViewModel = viewModel()

    BackHandler(enabled = sopra != null) { sopra = null }

    val s = sopra
    when {
        s == "percorso" -> {
            PercorsoScreen(
                onBack = { sopra = null },
                onVerifica = {
                    sopra = null
                    tab = Tab.Sensei
                    sensei.startVerifica()
                },
            )
            return
        }
        s == "voce" -> {
            VoceScreen(onBack = { sopra = null })
            return
        }
        s != null && s.startsWith("player|") -> {
            val parti = s.split("|")
            PlayerScreen(
                episodioId = parti.getOrElse(1) { "" },
                inizioMs = parti.getOrNull(2)?.toLongOrNull() ?: -1L,
                onBack = { sopra = null },
                onChiediMisaki = { testo ->
                    sopra = null
                    tab = Tab.Sensei
                    sensei.send(testo)
                },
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
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label) },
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
                Tab.Libreria -> LibreriaScreen(onPlay = { id -> sopra = "player|$id|-1" })
                Tab.Ripasso -> RipassoScreen(onAscolta = { id, ms -> sopra = "player|$id|$ms" })
                Tab.Sensei -> SenseiScreen(
                    onOpenSettings = { tab = Tab.Impostazioni },
                    onOpenPercorso = { sopra = "percorso" },
                )
                Tab.Impostazioni -> ImpostazioniScreen(onControlloVoce = { sopra = "voce" })
            }
        }
    }
}
