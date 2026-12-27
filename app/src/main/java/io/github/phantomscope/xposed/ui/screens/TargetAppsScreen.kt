package io.github.phantomscope.xposed.ui.screens

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.phantomscope.xposed.core.PhantomConfig
import io.github.phantomscope.xposed.core.TargetAppProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TargetAppsScreen(
    config: PhantomConfig,
    onUpdateConfig: (PhantomConfig) -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var showSystemApps by remember { mutableStateOf(false) }

    val apps by produceState(initialValue = emptyList<Triple<String, String, Boolean>>(), showSystemApps) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .mapNotNull { info ->
                    val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    if (!showSystemApps && isSystem) return@mapNotNull null
                    val label = info.loadLabel(pm).toString()
                    Triple(info.packageName, label, isSystem)
                }
                .sortedBy { it.second.lowercase() }
        }
    }

    val filtered = remember(apps, searchQuery) {
        if (searchQuery.isBlank()) apps
        else apps.filter {
            it.second.contains(searchQuery, ignoreCase = true) ||
                it.first.contains(searchQuery, ignoreCase = true)
        }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            label = { Text("Search apps...") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Show system apps", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = showSystemApps, onCheckedChange = { showSystemApps = it })
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(filtered, key = { it.first }) { (pkg, label, _) ->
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
                            val bmp = remember(icon) {
                                Bitmap.createBitmap(
                                    icon.intrinsicWidth.coerceAtLeast(1),
                                    icon.intrinsicHeight.coerceAtLeast(1),
                                    Bitmap.Config.ARGB_8888
                                ).also {
                                    val canvas = Canvas(it)
                                    icon.setBounds(0, 0, canvas.width, canvas.height)
                                    icon.draw(canvas)
                                }.asImageBitmap()
                            }
                            Image(bmp, null, Modifier.size(40.dp))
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
