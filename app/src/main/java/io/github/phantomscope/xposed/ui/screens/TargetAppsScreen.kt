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
import io.github.phantomscope.xposed.core.TargetAppProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TargetAppsScreen(config: PhantomConfig, onUpdateConfig: (PhantomConfig) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var showTargetedOnly by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(config.targetProfiles) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val flags = PackageManager.GET_META_DATA or
                PackageManager.MATCH_UNINSTALLED_PACKAGES
            pm.getInstalledApplications(flags)
                .filter { it.packageName != context.packageName }
                .map { it.packageName to (pm.getApplicationLabel(it)?.toString() ?: it.packageName) }
                .sortedBy { it.second.lowercase() }
        }
        config.targetProfiles.keys.forEach { pkg ->
            if (apps.none { it.first == pkg }) {
                apps = apps + (pkg to pkg)
            }
        }
    }
    val filtered = remember(apps, query, showTargetedOnly, config) {
        apps.filter { (pkg, label) ->
            (!showTargetedOnly || pkg in config.targetProfiles) &&
            (query.isBlank() || label.contains(query, true) || pkg.contains(query, true))
        }
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            placeholder = { Text("Search apps...") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true
        )
        Row(Modifier.padding(horizontal = 12.dp)) {
            FilterChip(
                selected = showTargetedOnly,
                onClick = { showTargetedOnly = !showTargetedOnly },
                label = {
                    Text("Targeted (${config.targetProfiles.size})")
                }
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(filtered, key = { it.first }) { (pkg, label) ->
                val cfg = config.targetProfiles[pkg]
                val enabled = cfg?.enabled == true
                val icon = remember(pkg) {
                    runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull()
                }
                ListItem(
                    headlineContent = { Text(label) },
                    supportingContent = { Text(pkg) },
                    leadingContent = {
                        if (icon != null) {
                            Image(rememberDrawablePainter(icon), null, Modifier.size(40.dp))
                        }
                    },
                    trailingContent = {
                        Switch(
                            checked = enabled,
                            onCheckedChange = { on ->
                                val next = config.targetProfiles.toMutableMap()
                                if (on) next[pkg] = (cfg ?: TargetAppProfile(packageName = pkg)).copy(enabled = true)
                                else next.remove(pkg)
                                onUpdateConfig(config.copy(targetProfiles = next))
                            }
                        )
                    },
                    modifier = Modifier.clickable {
                        val next = config.targetProfiles.toMutableMap()
                        if (!enabled) next[pkg] = (cfg ?: TargetAppProfile(packageName = pkg)).copy(enabled = true)
                        else next.remove(pkg)
                        onUpdateConfig(config.copy(targetProfiles = next))
                    }
                )
                HorizontalDivider()
            }
        }
    }
}
