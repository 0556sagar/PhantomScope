package io.github.phantomscope.xposed.ui.screens

import android.content.pm.PackageManager
import android.provider.MediaStore
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.phantomscope.xposed.core.PhantomConfig
import io.github.phantomscope.xposed.native.NativeBridge
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths

private data class ProbeResult(val vector: String, val hidden: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelfTestScreen(config: PhantomConfig) {
    val context = LocalContext.current
    var testPkg by remember { mutableStateOf(config.globalHiddenPackages.firstOrNull() ?: "com.topjohnwu.magisk") }
    var testPath by remember { mutableStateOf(config.globalHiddenPaths.firstOrNull() ?: "/storage/emulated/0/TWRP") }
    var results by remember { mutableStateOf<List<ProbeResult>>(emptyList()) }

    val runTests = {
        val pm = context.packageManager
        val list = mutableListOf<ProbeResult>()
        val pmInfoHidden = runCatching { pm.getPackageInfo(testPkg, 0); false }.getOrElse { it is PackageManager.NameNotFoundException }
        list += ProbeResult("PackageManager.getPackageInfo()", pmInfoHidden)
        list += ProbeResult("PackageManager.getInstalledPackages()", pm.getInstalledPackages(0).none { it.packageName == testPkg })
        val f = File(testPath)
        list += ProbeResult("java.io.File.exists()", !f.exists())
        list += ProbeResult("java.io.File.listFiles()", f.parentFile?.listFiles()?.none { it.path == f.path } ?: true)
        list += ProbeResult("java.nio.file.Files.exists()", !runCatching { Files.exists(Paths.get(testPath)) }.getOrDefault(false))
        val mediaFound = runCatching {
            context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                arrayOf(MediaStore.Files.FileColumns.DATA),
                "${MediaStore.Files.FileColumns.DATA} = ?",
                arrayOf(testPath), null
            )?.use { it.count > 0 } ?: false
        }.getOrDefault(false)
        list += ProbeResult("MediaStore ContentResolver.query()", !mediaFound)
        if (NativeBridge.loadLibrary()) {
            list += ProbeResult("Native access()", !NativeBridge.probeAccess(testPath))
            list += ProbeResult("Native stat()", !NativeBridge.probeStat(testPath))
            list += ProbeResult("Native opendir()", !NativeBridge.probeOpenDir(testPath))
        }
        results = list
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Live Leak Diagnostic") })
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(testPkg, { testPkg = it }, label = { Text("Target Package to Probe") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(testPath, { testPath = it }, label = { Text("Target Path to Probe") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Button(runTests, modifier = Modifier.fillMaxWidth()) { Text("Re-Run All Tests") }
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(results) { item ->
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = if (item.hidden) Color(0xFF1B5E20).copy(alpha = 0.18f) else Color(0xFFB71C1C).copy(alpha = 0.18f))
                    ) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), Arrangement.SpaceBetween) {
                            Text(item.vector, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (item.hidden) "HIDDEN (Passed)" else "EXPOSED (Leaked)",
                                color = if (item.hidden) Color(0xFF2E7D32) else Color(0xFFC62828),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}
