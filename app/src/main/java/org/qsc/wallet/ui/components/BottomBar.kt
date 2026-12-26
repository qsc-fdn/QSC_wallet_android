package org.qsc.wallet.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import org.qsc.wallet.ui.i18n.str
import org.qsc.wallet.ui.theme.QscGold
import org.qsc.wallet.ui.theme.QscMuted
import org.qsc.wallet.ui.theme.QscSurface

@Composable
fun QscBottomBar(currentRoute: String, onNavigate: (String) -> Unit) {
    NavigationBar(containerColor = QscSurface) {
        NavigationBarItem(
            selected = currentRoute == "home",
            onClick = { onNavigate("home") },
            icon = { Icon(Icons.Outlined.Home, contentDescription = null) },
            label = { Text(str("Wallet")) },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = QscGold,
                selectedTextColor = QscGold,
                unselectedIconColor = QscMuted,
                unselectedTextColor = QscMuted,
                indicatorColor = QscGold.copy(alpha = 0.12f),
            ),
        )
        NavigationBarItem(
            selected = currentRoute == "settings",
            onClick = { onNavigate("settings") },
            icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
            label = { Text(str("Settings")) },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = QscGold,
                selectedTextColor = QscGold,
                unselectedIconColor = QscMuted,
                unselectedTextColor = QscMuted,
                indicatorColor = QscGold.copy(alpha = 0.12f),
            ),
        )
    }
}
