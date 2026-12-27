package io.github.phantomscope.xposed.core

import kotlinx.serialization.Serializable

@Serializable
data class TargetAppProfile(
    val packageName: String,
    val enabled: Boolean = true,
    val inheritGlobalRules: Boolean = true,
    val customHiddenPackages: Set<String> = emptySet(),
    val customHiddenPaths: Set<String> = emptySet()
)

@Serializable
data class PhantomConfig(
    val moduleEnabled: Boolean = true,
    val nativeHooksEnabled: Boolean = true,
    val hideProcMounts: Boolean = true,
    val hideBuildTags: Boolean = true,
    val globalHiddenPackages: Set<String> = emptySet(),
    val globalHiddenPaths: Set<String> = emptySet(),
    val globalHiddenProps: Map<String, String> = emptyMap(),
    val targetProfiles: Map<String, TargetAppProfile> = emptyMap()
) {
    fun resolveHiddenPackages(targetPkg: String): Set<String> {
        val profile = targetProfiles[targetPkg]
        val base = if (profile == null || profile.inheritGlobalRules) globalHiddenPackages else emptySet()
        return (base + (profile?.customHiddenPackages ?: emptySet())).filter { it != targetPkg }.toSet()
    }

    fun resolveHiddenPaths(targetPkg: String): Set<String> {
        val profile = targetProfiles[targetPkg]
        val base = if (profile == null || profile.inheritGlobalRules) globalHiddenPaths else emptySet()
        return base + (profile?.customHiddenPaths ?: emptySet())
    }
}

@Serializable
data class AuditEntry(
    val timestamp: Long,
    val targetPackage: String,
    val vector: String,
    val blockedItem: String
)

object Presets {
    val COMMON_ROOT_APPS = setOf(
        "com.topjohnwu.magisk",
        "me.weishu.kernelsu",
        "me.bmax.apatch",
        "eu.chainfire.supersu",
        "com.koushikdutta.superuser",
        "com.noshufou.android.su"
    )
    val COMMON_ROOT_FOLDERS = setOf(
        "/data/adb/magisk",
        "/data/adb/ksu",
        "/data/adb/ap",
        "/data/local/tmp/frida-server"
    )
    val INSTALLER_ARCHIVES = setOf(
        "com.google.android.packageinstaller",
        "com.android.packageinstaller"
    )
    val SU_BINARIES = setOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/vendor/bin/su",
        "/su/bin/su"
    )
    val COMMON_ROOT_PATHS = COMMON_ROOT_FOLDERS + SU_BINARIES
}
