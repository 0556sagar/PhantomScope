package io.github.phantomscope.xposed.ui.screens

import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import io.github.phantomscope.xposed.core.PhantomConfig
import io.github.phantomscope.xposed.core.TargetAppConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TargetAppsScreen(config: PhantomConfig, onUpdateConfig: (PhantomConfig) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var showTargetedOnly by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(config.targetPackages) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val flags = PackageManager.GET_META_DATA or
                PackageManager.MATCH_DISABLED_COMPONENTS or
                PackageManager.MATCH_UNINSTALLED_PACKAGES
            val installedMap = mutableMapOf<String, String>()
            pm.getInstalledApplications(flags).forEach {
                installedMap[it.packageName] = pm.getApplicationLabel(it).toString()
            }
            config.targetPackages.keys.forEach { pkg ->
                if (pkg !in installedMap) {
                    installedMap[pkg] = pkg
                }
            }
            installedMap.entries.map { it.value to it.key }.sortedBy { it.first.lowercase() }
        }
    }
    val filtered = remember(apps, query, showTargetedOnly, config.targetPackages) {
        apps.filter { (_, pkg) ->
            val matchesQuery = query.isBlank() || apps.any { it.second == pkg && (it.first.contains(query, true) || it.second.contains(query, true)) }
            matchesQuery && (!showTargetedOnly || pkg in config.targetPackages)
        }.sortedByDescending { (_, pkg) ->
            config.targetPackages[pkg]?.enabled == true || pkg in config.targetPackages
        }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("Target Apps") }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Search apps...") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true
            )
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !showTargetedOnly, onClick = { showTargetedOnly = false }, label = { Text("All") })
                FilterChip(
                    selected = showTargetedOnly,
                    onClick = { showTargetedOnly = true },
                    label = { Text("Targeted (${config.targetPackages.size})") }
                )
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(filtered, key = { it.second }) { (label, pkg) ->
                    val cfg = config.targetPackages[pkg]
                    val enabled = cfg?.enabled == true
                    val isTargeted = pkg in config.targetPackages
                    val icon = remember(pkg) { runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull() }
                    ListItem(
                        headlineContent = { Text(label) },
                        supportingContent = {
                            Text(
                                when {
                                    enabled -> "$pkg • Targeted"
                                    isTargeted -> "$pkg • Scoped"
                                    else -> pkg
                                }
                            )
                        },
                        leadingContent = {
                            if (icon != null) Image(rememberDrawablePainter(icon), null, Modifier.size(40.dp))
                        },
                        trailingContent = {
                            Switch(checked = enabled, onCheckedChange = { on ->
                                val next = config.targetPackages.toMutableMap()
                                if (on) next[pkg] = (cfg ?: TargetAppConfig()).copy(enabled = true)
                                else next.remove(pkg)
                                onUpdateConfig(config.copy(targetPackages = next))
                            })
                        },
                        modifier = Modifier.clickable {
                            val next = config.targetPackages.toMutableMap()
                            if (!enabled) next[pkg] = (cfg ?: TargetAppConfig()).copy(enabled = true)
                            else next.remove(pkg)
                            onUpdateConfig(config.copy(targetPackages = next))
                        }
                    )
                }
            }
        }
    }
}
