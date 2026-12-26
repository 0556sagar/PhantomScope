package io.github.phantomscope.xposed.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import io.github.phantomscope.xposed.core.ConfigManager
import io.github.phantomscope.xposed.core.PhantomConfig
import io.github.phantomscope.xposed.native.NativeBridge
import io.github.phantomscope.xposed.ui.screens.*
import io.github.phantomscope.xposed.ui.theme.PhantomScopeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NativeBridge.loadLibrary()
        setContent { PhantomScopeTheme { PhantomScopeMainUi() } }
    }
}

@Composable
private fun PhantomScopeMainUi() {
    var tab by remember { mutableIntStateOf(0) }
    var config by remember { mutableStateOf(ConfigManager.getConfig()) }
    val update: (PhantomConfig) -> Unit = { config = it; ConfigManager.saveConfig(it) }

    val items = listOf(
        "Home" to Icons.Default.Dashboard,
        "Targets" to Icons.Default.Apps,
        "Rules" to Icons.Default.VisibilityOff,
        "Test" to Icons.Default.BugReport,
        "Logs" to Icons.Default.History
    )

    Scaffold(
        bottomBar = {
            NavigationBar {
                items.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { pad ->
        Box(modifier = Modifier.padding(pad)) {
            when (tab) {
                0 -> DashboardScreen(config, update)
                1 -> TargetAppsScreen(config, update)
                2 -> HideRulesScreen(config, update)
                3 -> SelfTestScreen(config)
                4 -> AuditAndSettingsScreen(config, update)
            }
        }
    }
}
