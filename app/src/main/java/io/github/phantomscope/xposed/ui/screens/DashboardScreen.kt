package io.github.phantomscope.xposed.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.topjohnwu.superuser.Shell
import io.github.phantomscope.xposed.core.ModuleStatus
import io.github.phantomscope.xposed.core.PhantomConfig
import io.github.phantomscope.xposed.core.Presets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(config: PhantomConfig, onUpdateConfig: (PhantomConfig) -> Unit) {
    var rootGranted by remember { mutableStateOf(false) }
    val xposedActive = remember { ModuleStatus.isXposedActive() }
    val nativeReady = remember { ModuleStatus.isNativeReady }
    val totalRules = config.globalHiddenPackages.size + config.globalHiddenPaths.size
    val activeTargets = config.targetProfiles.values.count { it.enabled }

    LaunchedEffect(Unit) {
        rootGranted = withContext(Dispatchers.IO) { Shell.getShell().isRoot }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("PhantomScope", fontWeight = FontWeight.Bold) })

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            if (xposedActive && config.moduleEnabled) listOf(Color(0xFF0F766E), Color(0xFF134E4A))
                            else listOf(Color(0xFF334155), Color(0xFF1E293B))
                        )
                    )
                    .padding(20.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Column {
                            Text(
                                if (xposedActive && config.moduleEnabled) "Protection Active" else "Module Inactive",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                "$activeTargets Targets • $totalRules Global Rules",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.8f)
                            )
                        }
                        Icon(
                            if (xposedActive && config.moduleEnabled) Icons.Default.Shield else Icons.Default.GppMaybe,
                            contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        MiniStatusPill("LSPosed", xposedActive, Modifier.weight(1f))
                        MiniStatusPill("Root", rootGranted, Modifier.weight(1f))
                        MiniStatusPill("NDK C++", nativeReady, Modifier.weight(1f))
                    }
                }
            }

            Text("Core Engine", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            ElevatedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EngineSwitchRow(Icons.Default.Security, "Enable PhantomScope", "Java/Kotlin Xposed hooks for targets", config.moduleEnabled) {
                        onUpdateConfig(config.copy(moduleEnabled = it))
                    }
                    HorizontalDivider()
                    EngineSwitchRow(Icons.Default.Memory, "Native C++ Syscall Hooks", "ShadowHook libc interceptors", config.nativeHooksEnabled) {
                        onUpdateConfig(config.copy(nativeHooksEnabled = it))
                    }
                    HorizontalDivider()
                    EngineSwitchRow(Icons.Default.VisibilityOff, "Filter /proc/mounts", "Strip Magisk/KSU/Zygisk mounts", config.hideProcMounts) {
                        onUpdateConfig(config.copy(hideProcMounts = it))
                    }
                    HorizontalDivider()
                    EngineSwitchRow(Icons.Default.VerifiedUser, "Spoof Build.TAGS", "Report release-keys instead of test-keys", config.hideBuildTags) {
                        onUpdateConfig(config.copy(hideBuildTags = it))
                    }
                }
            }

            Text("Quick Presets", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            PresetActionCard(Icons.Default.Apps, "Hide Root & Modding Apps", "Magisk, KernelSU, APatch, LSPosed, MT, Termux, Shizuku") {
                onUpdateConfig(config.copy(globalHiddenPackages = config.globalHiddenPackages + Presets.COMMON_ROOT_APPS))
            }
            PresetActionCard(Icons.Default.FolderOff, "Hide Root & Recovery Folders", "/TWRP, /Fox, /Magisk, /data/adb") {
                onUpdateConfig(config.copy(globalHiddenPaths = config.globalHiddenPaths + Presets.COMMON_ROOT_FOLDERS))
            }
            PresetActionCard(Icons.Default.Terminal, "Hide SU Binaries", "/system/bin/su, /system/xbin/su, /sbin/su") {
                onUpdateConfig(config.copy(globalHiddenPaths = config.globalHiddenPaths + Presets.SU_BINARIES))
            }
            PresetActionCard(Icons.Default.Archive, "Hide Installer Archives", "*.apk, *.apks, *.xapk, *.zip") {
                onUpdateConfig(config.copy(globalHiddenPaths = config.globalHiddenPaths + Presets.INSTALLER_ARCHIVES))
            }
        }
    }
}

@Composable
private fun MiniStatusPill(label: String, active: Boolean, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(12.dp), color = Color.Black.copy(alpha = 0.25f)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.Center, Alignment.CenterVertically) {
            Icon(
                if (active) Icons.Default.CheckCircle else Icons.Default.Cancel,
                null, tint = if (active) Color(0xFF4ADE80) else Color(0xFFF87171), modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun EngineSwitchRow(icon: ImageVector, title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(40.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun PresetActionCard(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledTonalButton(onClick = onClick) { Text("Apply") }
        }
    }
}
