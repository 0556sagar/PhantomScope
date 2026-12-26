package io.github.phantomscope.xposed.ui.screens

import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.phantomscope.xposed.core.AuditLogger
import io.github.phantomscope.xposed.core.ConfigManager
import io.github.phantomscope.xposed.core.PhantomConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuditAndSettingsScreen(config: PhantomConfig, onUpdateConfig: (PhantomConfig) -> Unit) {
    val context = LocalContext.current
    var logs by remember { mutableStateOf(AuditLogger.readLogs(context)) }
    var search by remember { mutableStateOf("") }
    val pm = context.packageManager
    val mainComp = ComponentName(context, "io.github.phantomscope.xposed.ui.MainActivity")
    val aliasComp = ComponentName(context, "io.github.phantomscope.xposed.DisguisedAlias")
    var disguised by remember { mutableStateOf(pm.getComponentEnabledSetting(aliasComp) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { context.contentResolver.openOutputStream(it)?.use { out -> out.write(ConfigManager.exportJson().toByteArray()) } }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            context.contentResolver.openInputStream(it)?.use { inp ->
                if (ConfigManager.importJson(inp.bufferedReader().readText())) onUpdateConfig(ConfigManager.getConfig())
            }
        }
    }

    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val filtered = logs.filter { search.isBlank() || it.targetPackage.contains(search, true) || it.vector.contains(search, true) || it.blockedItem.contains(search, true) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Audit Logs & Settings") },
            actions = { TextButton({ AuditLogger.clearLogs(context); logs = emptyList() }) { Text("Clear Logs") } }
        )
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        Button({ exportLauncher.launch("phantomscope_backup.json") }, Modifier.weight(1f)) { Text("Export JSON") }
                        OutlinedButton({ importLauncher.launch(arrayOf("application/json")) }, Modifier.weight(1f)) { Text("Import JSON") }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("App Stealth Disguise", style = MaterialTheme.typography.bodyLarge)
                            Text("Switch launcher icon to \"System Diagnostics\"", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(disguised, { enable ->
                            disguised = enable
                            pm.setComponentEnabledSetting(aliasComp, if (enable) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
                            pm.setComponentEnabledSetting(mainComp, if (enable) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
                        })
                    }
                }
            }
            OutlinedTextField(search, { search = it }, label = { Text("Search audit logs...") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(filtered) { entry ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("${fmt.format(Date(entry.timestamp))} • ${entry.targetPackage}", style = MaterialTheme.typography.labelMedium)
                            Text("${entry.vector} → ${entry.blockedItem}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
