package io.github.phantomscope.xposed.ui.screens

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.topjohnwu.superuser.io.SuFile
import io.github.phantomscope.xposed.core.PathNormalizer
import io.github.phantomscope.xposed.core.PhantomConfig
import io.github.phantomscope.xposed.core.Presets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HideRulesScreen(config: PhantomConfig, onUpdateConfig: (PhantomConfig) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var showAdd by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(title = { Text("Hide Rules") })
                TabRow(selectedTabIndex = tab) {
                    Tab(tab == 0, { tab = 0 }, text = { Text("Hidden Apps") })
                    Tab(tab == 1, { tab = 1 }, text = { Text("Files & Folders") })
                }
            }
        },
        floatingActionButton = {
            if (tab == 1) FloatingActionButton(onClick = { showAdd = true }) { Icon(Icons.Default.Add, "Add Rule") }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (tab == 0) HiddenAppsTab(config, onUpdateConfig) else HiddenFilesTab(config, onUpdateConfig)
        }
    }

    if (showAdd) {
        var rule by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add Custom Path / Pattern") },
            text = { OutlinedTextField(rule, { rule = it }, label = { Text("/path/*, *.apk, or regex:...") }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(onClick = {
                    if (rule.isNotBlank()) onUpdateConfig(config.copy(globalHiddenPaths = config.globalHiddenPaths + rule.trim()))
                    showAdd = false
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun HiddenAppsTab(config: PhantomConfig, onUpdateConfig: (PhantomConfig) -> Unit) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) }
    var sysSet by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val s = mutableSetOf<String>()
            val list = pm.getInstalledApplications(PackageManager.GET_META_DATA).map {
                if ((it.flags and ApplicationInfo.FLAG_SYSTEM) != 0) s.add(it.packageName)
                pm.getApplicationLabel(it).toString() to it.packageName
            }.sortedBy { it.first.lowercase() }
            list to s
        }
        apps = loaded.first; sysSet = loaded.second
    }

    val filtered = apps.filter { (l, p) ->
        (search.isBlank() || l.contains(search, true) || p.contains(search, true)) &&
        when (filter) {
            1 -> p in Presets.COMMON_ROOT_APPS
            2 -> p !in sysSet
            3 -> p in sysSet
            else -> true
        }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(search, { search = it }, label = { Text("Filter packages...") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), singleLine = true)
        LazyRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All", "Root", "User", "System").forEachIndexed { idx, t -> item { AssistChip({ filter = idx }, { Text(t) }) } }
            item { TextButton({ onUpdateConfig(config.copy(globalHiddenPackages = emptySet())) }) { Text("Clear") } }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(filtered, key = { it.second }) { (label, pkg) ->
                val checked = pkg in config.globalHiddenPackages
                Row(
                    Modifier.fillMaxWidth().clickable {
                        onUpdateConfig(config.copy(globalHiddenPackages = if (checked) config.globalHiddenPackages - pkg else config.globalHiddenPackages + pkg))
                    }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked, {
                        onUpdateConfig(config.copy(globalHiddenPackages = if (it) config.globalHiddenPackages + pkg else config.globalHiddenPackages - pkg))
                    })
                    Column { Text(label, style = MaterialTheme.typography.bodyLarge); Text(pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}

@Composable
private fun HiddenFilesTab(config: PhantomConfig, onUpdateConfig: (PhantomConfig) -> Unit) {
    var currentPath by remember { mutableStateOf("/storage/emulated/0") }
    var entries by remember { mutableStateOf<List<Pair<String, Boolean>>>(emptyList()) }

    LaunchedEffect(currentPath) {
        entries = withContext(Dispatchers.IO) {
            runCatching {
                SuFile.open(currentPath).listFiles()
                    ?.map { it.path to it.isDirectory }
                    ?.sortedWith(compareByDescending<Pair<String, Boolean>> { it.second }.thenBy { it.first.lowercase() })
                    ?: emptyList()
            }.getOrDefault(emptyList())
        }
    }

    Column(Modifier.fillMaxSize()) {
        LazyRow(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("/storage/emulated/0", "/storage/emulated/0/Download", "/data/adb", "/")) { p ->
                AssistChip({ currentPath = p }, { Text(p) })
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ currentPath = java.io.File(currentPath).parent ?: "/" }) { Icon(Icons.Default.ArrowUpward, "Up") }
            Text(currentPath, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(entries, key = { it.first }) { (path, isDir) ->
                val norm = PathNormalizer.normalize(path)
                val hidden = norm in config.globalHiddenPaths
                Row(
                    Modifier.fillMaxWidth().clickable { if (isDir) currentPath = path }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(if (isDir) Icons.Default.Folder else Icons.Default.InsertDriveFile, null, Modifier.padding(end = 12.dp))
                    Text(path.substringAfterLast('/'), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    IconButton({
                        onUpdateConfig(config.copy(globalHiddenPaths = if (hidden) config.globalHiddenPaths - norm else config.globalHiddenPaths + norm))
                    }) {
                        Icon(if (hidden) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Toggle Hide", tint = if (hidden) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
