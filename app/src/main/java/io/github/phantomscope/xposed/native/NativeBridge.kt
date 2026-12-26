package io.github.phantomscope.xposed.native

import io.github.phantomscope.xposed.core.ModuleStatus

object NativeBridge {
    private var loaded = false

    fun loadLibrary(): Boolean {
        if (loaded) return true
        loaded = runCatching {
            System.loadLibrary("phantomscope_native")
            true
        }.getOrDefault(false)
        ModuleStatus.isNativeReady = loaded
        return loaded
    }

    external fun initHooks(): Boolean
    external fun updateRules(rules: Array<String>, hideMounts: Boolean)
    external fun probeAccess(path: String): Boolean
    external fun probeStat(path: String): Boolean
    external fun probeOpenDir(path: String): Boolean
}
