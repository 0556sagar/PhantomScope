package io.github.phantomscope.xposed.ui.screens

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.io.SuFile
import io.github.phantomscope.xposed.core.PhantomConfig
import io.github.phantomscope.xposed.core.Presets
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** True if [path] is itself a configured hide-rule, or sits under a folder
 *  that is (handles plain prefixes as well as explicit recursive-wildcard rules). */
private fun isRuleHidden(path: String, rules: Set<String>): Boolean {
    if (path in rules) return true
    return rules.any { r ->
        val base = r.removeSuffix("/*")
        base.isNotBlank() && (path == base || path.startsWith("$base/"))
    }
}

/** Fallback for SELinux-restricted dirs (e.g. /data/local/tmp) where SuFile
 *  and java.io.File can both silently return null/empty even with root. */
private fun listViaRootShell(path: String): List<Triple<String, Boolean, Boolean>> {
    val escaped = path.replace("'", "'\\''")
    val result = runCatching { Shell.cmd("ls -la '$escaped'").exec() }.getOrNull() ?: return emptyList()
    if (!result.isSuccess) return emptyList()
    return result.out.mapNotNull { line ->
        if (line.isBlank() || line.startsWith("total ")) return@mapNotNull null
        val parts = line.trim().split(Regex("\\s+"), limit = 9)
        if (parts.size < 9) return@mapNotNull null
        val name = parts[8].substringBefore(" -> ") // strip symlink target
        if (name == "." || name == "..") return@mapNotNull null
        val isDir = line.startsWith("d")
        val dotHidden = name.startsWith(".")
        Triple(if (path == "/") "/$name" else "$path/$name", isDir, dotHidden)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HideRulesScreen(config: PhantomConfig, onUpdateConfig: (PhantomConfig) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Apps", "Files", "Props", "Presets")
    Scaffold(topBar = { TopAppBar(title = { Text("Hide Rules") }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            TabRow(selectedTabIndex = tab) {
                tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
            }
            when (tab) {
                0 -> HiddenAppsTab(config, onUpdateConfig)
                1 -> HiddenFilesTab(config, onUpdateConfig)
                2 -> HiddenPropsTab(config, onUpdateConfig)
                3 -> PresetsTab(config, onUpdateConfig)
            }
        }
    }
}

@Composable
private fun HiddenAppsTab(config: PhantomConfig, onUpdateConfig: (PhantomConfig) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) }
    var apps by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var sysSet by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(config.globalHiddenPackages) {
        val loaded = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val s = mutableSetOf<String>()
            val flags = PackageManager.GET_META_DATA or
                PackageManager.MATCH_DISABLED_COMPONENTS or
                PackageManager.MATCH_UNINSTALLED_PACKAGES
            val installedMap = mutableMapOf<String, String>()
            pm.getInstalledApplications(flags).forEach {
                if ((it.flags and ApplicationInfo.FLAG_SYSTEM) != 0) s.add(it.packageName)
                installedMap[it.packageName] = pm.getApplicationLabel(it).toString()
            }
            config.globalHiddenPackages.forEach { pkg ->
                if (pkg !in installedMap) {
                    installedMap[pkg] = pkg
                }
            }
            val list = installedMap.entries.map { it.value to it.key }.sortedBy { it.first.lowercase() }
            list to s
        }
        apps = loaded.first; sysSet = loaded.second
    }
    val filtered = remember(apps, query, filter, sysSet, config.globalHiddenPackages) {
        apps.filter { (l, p) ->
            (query.isBlank() || l.contains(query, true) || p.contains(query, true)) && when (filter) {
                1 -> p in Presets.COMMON_ROOT_APPS
                2 -> p !in sysSet
                3 -> p in sysSet
                4 -> p in config.globalHiddenPackages
                else -> true
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text("Search apps...") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true)
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All", "Root", "User", "System", "Hidden").forEachIndexed { i, t ->
                FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(t) })
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(filtered, key = { it.second }) { (label, pkg) ->
                val checked = pkg in config.globalHiddenPackages
                ListItem(
                    headlineContent = { Text(label) }, supportingContent = { Text(pkg) },
                    trailingContent = { Checkbox(checked, {
                        val next = if (it) config.globalHiddenPackages + pkg else config.globalHiddenPackages - pkg
                        onUpdateConfig(config.copy(globalHiddenPackages = next))
                    }) }
                )
            }
        }
    }
}

@Composable
private fun HiddenFilesTab(config: PhantomConfig, onUpdateConfig: (PhantomConfig) -> Unit) {
    var currentPath by remember { mutableStateOf("/") }
    var customPath by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<Triple<String, Boolean, Boolean>>>(emptyList()) }
    var listError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentPath) {
        val (loaded, err) = withContext(Dispatchers.IO) {
            runCatching {
                val map = linkedMapOf<String, Pair<Boolean, Boolean>>()
                SuFile.open(currentPath).listFiles()?.forEach { f ->
                    map[f.path] = f.isDirectory to (f.name.startsWith(".") || f.isHidden)
                }
                if (map.isEmpty()) {
                    File(currentPath).listFiles()?.forEach { f ->
                        map[f.path] = f.isDirectory to (f.name.startsWith(".") || f.isHidden)
                    }
                }
                if (map.isEmpty()) {
                    // SELinux can block both SuFile and java.io.File for paths like
                    // /data/local/tmp even with root granted; shell `ls` still works.
                    listViaRootShell(currentPath).forEach { (p, isDir, dotHidden) -> map[p] = isDir to dotHidden }
                }
                val list = map.entries.map { Triple(it.key, it.value.first, it.value.second) }
                    .sortedWith(compareByDescending<Triple<String, Boolean, Boolean>> { it.second }.thenBy { it.first.lowercase() })
                list to if (list.isEmpty() && !Shell.getShell().isRoot) "Root not granted — can't list this folder" else null
            }.getOrElse { emptyList<Triple<String, Boolean, Boolean>>() to "Couldn't list: ${it.message}" }
        }
        entries = loaded; listError = err
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(customPath, { customPath = it }, Modifier.weight(1f), placeholder = { Text("/data/local/tmp/...") }, singleLine = true)
            Spacer(Modifier.width(8.dp))
            Button(onClick = { if (customPath.isNotBlank()) { onUpdateConfig(config.copy(globalHiddenPaths = config.globalHiddenPaths + customPath.trim())); customPath = "" } }) { Text("Add") }
        }
        if (config.globalHiddenPaths.isNotEmpty()) {
            Text("Configured (${config.globalHiddenPaths.size})", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelMedium)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (currentPath != "/") IconButton({ currentPath = currentPath.substringBeforeLast('/').ifEmpty { "/" } }) { Icon(Icons.Default.ArrowUpward, null) }
            Text(currentPath, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
        if (listError != null) {
            Text(listError!!, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (entries.isNotEmpty()) {
            val allSelected = entries.all { it.first in config.globalHiddenPaths }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(allSelected, { checkAll ->
                    val paths = entries.map { it.first }.toSet()
                    val next = if (checkAll) config.globalHiddenPaths + paths else config.globalHiddenPaths - paths
                    onUpdateConfig(config.copy(globalHiddenPaths = next))
                })
                Text("Select all in this folder (files + folders)", style = MaterialTheme.typography.labelMedium)
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(entries, key = { it.first }) { (path, isDir, dotHidden) ->
                val ruleHidden = isRuleHidden(path, config.globalHiddenPaths)
                val checked = path in config.globalHiddenPaths
                val name = path.substringAfterLast('/').ifEmpty { path }
                val label = buildString {
                    append(name)
                    if (ruleHidden) append(if (checked) "  🚫 Hidden (rule)" else "  🚫 Hidden (parent rule)")
                    else if (dotHidden) append("  (dotfile)")
                }
                ListItem(
                    headlineContent = { Text(label) },
                    leadingContent = { Icon(if (isDir) Icons.Default.Folder else Icons.Default.InsertDriveFile, null) },
                    trailingContent = { Checkbox(checked, {
                        val next = if (it) config.globalHiddenPaths + path else config.globalHiddenPaths - path
                        onUpdateConfig(config.copy(globalHiddenPaths = next))
                    }) },
                    supportingContent = { if (isDir) TextButton({ currentPath = path }) { Text("Open") } }
                )
            }
        }
    }
}

@Composable
private fun HiddenPropsTab(config: PhantomConfig, onUpdateConfig: (PhantomConfig) -> Unit) {
    var k by remember { mutableStateOf("") }
    var v by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(k, { k = it }, Modifier.weight(1f), label = { Text("Property") }, singleLine = true)
            OutlinedTextField(v, { v = it }, Modifier.weight(1f), label = { Text("Spoofed Value") }, singleLine = true)
        }
        Button(onClick = {
            if (k.isNotBlank()) { onUpdateConfig(config.copy(globalHiddenProps = config.globalHiddenProps + (k.trim() to v.trim()))); k = ""; v = "" }
        }, Modifier.padding(vertical = 8.dp)) { Text("Add / Update") }
        LazyColumn(Modifier.fillMaxSize()) {
            items(config.globalHiddenProps.entries.toList(), key = { it.key }) { (prop, value) ->
                ListItem(headlineContent = { Text(prop, fontFamily = FontFamily.Monospace) }, supportingContent = { Text(value) },
                    trailingContent = { IconButton({ onUpdateConfig(config.copy(globalHiddenProps = config.globalHiddenProps - prop)) }) { Icon(Icons.Default.Delete, null) } })
            }
        }
    }
}

@Composable
private fun PresetsTab(config: PhantomConfig, onUpdateConfig: (PhantomConfig) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Common Root & Magisk Apps", style = MaterialTheme.typography.titleMedium)
                    Text("${Presets.COMMON_ROOT_APPS.size} packages", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { onUpdateConfig(config.copy(globalHiddenPackages = config.globalHiddenPackages + Presets.COMMON_ROOT_APPS)) }, Modifier.padding(top = 8.dp)) { Text("Apply Preset") }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Common Root Paths", style = MaterialTheme.typography.titleMedium)
                    Text("${Presets.COMMON_ROOT_PATHS.size} paths", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { onUpdateConfig(config.copy(globalHiddenPaths = config.globalHiddenPaths + Presets.COMMON_ROOT_PATHS)) }, Modifier.padding(top = 8.dp)) { Text("Apply Preset") }
                }
            }
        }
    }
}
