package io.github.phantomscope.xposed.core

object ModuleStatus {
    fun isXposedActive(): Boolean = false

    @Volatile
    var isNativeReady: Boolean = false

    @Volatile
    var activeRuleCount: Int = 0
}
