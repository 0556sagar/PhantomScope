package io.github.phantomscope.xposed.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.phantomscope.xposed.core.ConfigManager
import io.github.phantomscope.xposed.core.PhantomConfig
import io.github.phantomscope.xposed.native.NativeBridge
import io.github.phantomscope.xposed.ui.screens.AuditAndSettingsScreen
import io.github.phantomscope.xposed.ui.screens.DashboardScreen
import io.github.phantomscope.xposed.ui.screens.HideRulesScreen
import io.github.phantomscope.xposed.ui.screens.SelfTestScreen
import io.github.phantomscope.xposed.ui.screens.TargetAppsScreen
import io.github.phantomscope.xposed.ui.theme.PhantomScopeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NativeBridge.loadLibrary()

        setContent {
            PhantomScopeTheme {
                PhantomScopeMainUi()
            }
        }
    }
}

@Composable
private fun PhantomScopeMainUi() {
    var selectedTab by remember { mutableIntStateOf(0) }
    var config by remember { mutableStateOf(ConfigManager.getConfig()) }

    val updateConfig: (PhantomConfig) -> Unit = { updated ->
        config = updated
        ConfigManager.saveConfig(updated)
    }

    val navItems = listOf(
        Pair("Home", Icons.Default.Dashboard),
        Pair("Targets", Icons.Default.Apps),
        Pair("Rules", Icons.Default.VisibilityOff),
        Pair("Test", Icons.Default.BugReport),
        Pair("Logs", Icons.Default.History)
    )

    Scaffold(
        bottomBar = {
            NavigationBar {
                navItems.forEachIndexed { index, (label, icon) ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            when (selectedTab) {
                0 -> DashboardScreen(config = config, onUpdateConfig = updateConfig)
                1 -> TargetAppsScreen(config = config, onUpdateConfig = updateConfig)
                2 -> HideRulesScreen(config = config, onUpdateConfig = updateConfig)
                3 -> SelfTestScreen(config = config)
                4 -> AuditAndSettingsScreen(config = config, onUpdateConfig = updateConfig)
            }
        }
    }
}
