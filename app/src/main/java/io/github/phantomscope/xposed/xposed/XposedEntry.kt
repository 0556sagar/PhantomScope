package io.github.phantomscope.xposed.xposed

import android.app.Application
import android.content.Context
import android.os.Build
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.phantomscope.xposed.core.ConfigManager
import io.github.phantomscope.xposed.core.PrefixTrie
import io.github.phantomscope.xposed.native.NativeBridge

class XposedEntry : IXposedHookLoadPackage {
    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        val pkg = lpparam.packageName ?: return
        if (pkg == "android" || pkg == "com.android.systemui") return

        if (pkg == ConfigManager.PACKAGE_NAME) {
            runCatching {
                XposedHelpers.findAndHookMethod(
                    "io.github.phantomscope.xposed.core.ModuleStatus",
                    lpparam.classLoader,
                    "isXposedActive",
                    XC_MethodReplacement.returnConstant(true)
                )
            }
            // Never install file/package hiding hooks against our own app —
            // doing so hid rule-matched paths from the in-app file browser
            // and from Self-Test, instead of letting us manage/verify them.
            return
        }

        val config = ConfigManager.loadForHook(null)
        if (!config.moduleEnabled) return
        val profile = config.targetProfiles[pkg]
        if (profile != null && !profile.enabled) return

        // Spoof Build.TAGS test-keys -> release-keys when enabled
        if (config.hideBuildTags) {
            runCatching { XposedHelpers.setStaticObjectField(Build::class.java, "TAGS", "release-keys") }
        }

        val hiddenPackages = config.resolveHiddenPackages(pkg).toMutableSet()
        val hiddenPaths = config.resolveHiddenPaths(pkg)
        val pathTrie = PrefixTrie().apply { insertAll(hiddenPaths) }
        var appContext: Context? = null

        PackageHiderHook.install(lpparam.classLoader, pkg, hiddenPackages) { appContext }
        FileSystemHiderHook.install(lpparam.classLoader, pkg, pathTrie) { appContext }
        MediaStoreHiderHook.install(lpparam.classLoader, pkg, pathTrie) { appContext }

        if (config.nativeHooksEnabled && NativeBridge.loadLibrary()) {
            runCatching {
                if (NativeBridge.initHooks()) {
                    NativeBridge.updateRules(hiddenPaths.toTypedArray(), config.hideProcMounts)
                }
            }.onFailure { XposedBridge.log("PhantomScope native init failed in $pkg: ${it.message}") }
        }

        runCatching {
            XposedHelpers.findAndHookMethod(
                Application::class.java, "attach", Context::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val ctx = param.args.getOrNull(0) as? Context ?: return
                        appContext = ctx
                        val refreshed = ConfigManager.loadForHook(ctx)
                        hiddenPackages.clear()
                        hiddenPackages.addAll(refreshed.resolveHiddenPackages(pkg))
                        val newPaths = refreshed.resolveHiddenPaths(pkg)
                        pathTrie.clear(); pathTrie.insertAll(newPaths)
                        if (refreshed.nativeHooksEnabled && NativeBridge.loadLibrary()) {
                            NativeBridge.updateRules(newPaths.toTypedArray(), refreshed.hideProcMounts)
                        }
                    }
                }
            )
        }
    }
}
