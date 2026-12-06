package app.nihongo.ui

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
import app.nihongo.ui.screens.ImpostazioniScreen
import app.nihongo.ui.screens.LibreriaScreen
import app.nihongo.ui.screens.RipassoScreen
import app.nihongo.ui.screens.SenseiScreen

enum class Tab(val label: String, val icon: ImageVector) {
    Libreria("Libreria", Icons.Outlined.VideoLibrary),
    Ripasso("Ripasso", Icons.Outlined.Style),
    Sensei("Sensei", Icons.Outlined.ChatBubbleOutline),
    Impostazioni("Impostazioni", Icons.Outlined.Settings),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun App() {
    var tab by rememberSaveable { mutableStateOf(Tab.Sensei) }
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
                Tab.Libreria -> LibreriaScreen()
                Tab.Ripasso -> RipassoScreen()
                Tab.Sensei -> SenseiScreen(onOpenSettings = { tab = Tab.Impostazioni })
                Tab.Impostazioni -> ImpostazioniScreen()
            }
        }
    }
}
