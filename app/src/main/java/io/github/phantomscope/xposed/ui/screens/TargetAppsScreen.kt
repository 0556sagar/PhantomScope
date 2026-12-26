package io.github.phantomscope.xposed.ui.screens

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Launch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.topjohnwu.superuser.Shell
import io.github.phantomscope.xposed.core.PhantomConfig
import io.github.phantomscope.xposed.core.TargetAppProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppEntry(val label: String, val packageName: String, val isSystem: Boolean, val icon: ImageBitmap?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TargetAppsScreen(config: PhantomConfig, onUpdateConfig: (PhantomConfig) -> Unit) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<AppEntry?>(null) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            pm.getInstalledApplications(PackageManager.GET_META_DATA).map { info ->
                AppEntry(
                    pm.getApplicationLabel(info).toString(),
                    info.packageName,
                    (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    runCatching { pm.getApplicationIcon(info).toBitmap(96, 96).asImageBitmap() }.getOrNull()
                )
            }.sortedBy { it.label.lowercase() }
        }
    }

    val filtered = apps.filter { search.isBlank() || it.label.contains(search, true) || it.packageName.contains(search, true) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Target Apps") },
            actions = {
                IconButton(onClick = {
                    Shell.cmd("am start -c org.lsposed.manager.LAUNCH_MANAGER com.android.shell/.BugreportWarningActivity").submit()
                }) { Icon(Icons.Default.Launch, "Open LSPosed Manager") }
            }
        )
        OutlinedTextField(search, { search = it }, label = { Text("Search installed apps...") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), singleLine = true)
        LazyColumn(Modifier.fillMaxSize()) {
            items(filtered, key = { it.packageName }) { app ->
                val profile = config.targetProfiles[app.packageName]
                val enabled = profile?.enabled ?: false
                Row(
                    Modifier.fillMaxWidth().clickable { selected = app }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    app.icon?.let { Image(it, null, Modifier.size(40.dp)) }
                    Column(Modifier.weight(1f)) {
                        Text(app.label, style = MaterialTheme.typography.bodyLarge)
                        Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(enabled, { checked ->
                        val up = (profile ?: TargetAppProfile(app.packageName)).copy(enabled = checked)
                        onUpdateConfig(config.copy(targetProfiles = config.targetProfiles + (app.packageName to up)))
                    })
                }
            }
        }
    }

    selected?.let { app ->
        val profile = config.targetProfiles[app.packageName] ?: TargetAppProfile(app.packageName)
        var customPkg by remember(app.packageName) { mutableStateOf("") }
        var customPath by remember(app.packageName) { mutableStateOf("") }
        ModalBottomSheet(onDismissRequest = { selected = null }) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${app.label} Profile", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Inherit Global Rules", Modifier.weight(1f))
                    Switch(profile.inheritGlobalRules, {
                        onUpdateConfig(config.copy(targetProfiles = config.targetProfiles + (app.packageName to profile.copy(inheritGlobalRules = it))))
                    })
                }
                OutlinedTextField(customPkg, { customPkg = it }, label = { Text("Custom hidden package") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(customPath, { customPath = it }, label = { Text("Custom hidden path / rule") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Button(onClick = {
                    val up = profile.copy(
                        customHiddenPackages = if (customPkg.isNotBlank()) profile.customHiddenPackages + customPkg.trim() else profile.customHiddenPackages,
                        customHiddenPaths = if (customPath.isNotBlank()) profile.customHiddenPaths + customPath.trim() else profile.customHiddenPaths
                    )
                    onUpdateConfig(config.copy(targetProfiles = config.targetProfiles + (app.packageName to up)))
                    selected = null
                }, modifier = Modifier.fillMaxWidth()) { Text("Save Custom Rules") }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
