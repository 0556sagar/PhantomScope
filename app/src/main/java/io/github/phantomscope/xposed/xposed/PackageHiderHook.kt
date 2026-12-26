package io.github.phantomscope.xposed.xposed

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.phantomscope.xposed.core.AuditLogger

object PackageHiderHook {
    private val inHook = ThreadLocal.withInitial { false }

    fun install(
        classLoader: ClassLoader,
        targetPkg: String,
        hiddenPackages: Set<String>,
        contextProvider: () -> Context?
    ) {
        val apmClass = runCatching {
            XposedHelpers.findClass("android.app.ApplicationPackageManager", classLoader)
        }.getOrNull() ?: return

        val singleQueryMethods = listOf(
            "getPackageInfo",
            "getApplicationInfo",
            "getPackageGids",
            "getPackageUid",
            "getInstallerPackageName",
            "getInstallSourceInfo"
        )

        for (methodName in singleQueryMethods) {
            runCatching {
                XposedBridge.hookAllMethods(apmClass, methodName, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (inHook.get() == true) return
                        val queriedPkg = param.args.getOrNull(0) as? String ?: return
                        if (queriedPkg != targetPkg && queriedPkg in hiddenPackages) {
                            AuditLogger.reportFromHook(contextProvider(), targetPkg, "PM.$methodName", queriedPkg)
                            param.throwable = PackageManager.NameNotFoundException(queriedPkg)
                        }
                    }
                })
            }
        }

        val nullIntentMethods = listOf("getLaunchIntentForPackage", "getLeanbackLaunchIntentForPackage")
        for (methodName in nullIntentMethods) {
            runCatching {
                XposedBridge.hookAllMethods(apmClass, methodName, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val queriedPkg = param.args.getOrNull(0) as? String ?: return
                        if (queriedPkg != targetPkg && queriedPkg in hiddenPackages) {
                            param.result = null
                        }
                    }
                })
            }
        }

        val listMethods = listOf(
            "getInstalledPackages",
            "getInstalledApplications",
            "getInstalledPackagesAsUser",
            "getInstalledApplicationsAsUser",
            "getPreferredPackages"
        )
        for (methodName in listMethods) {
            runCatching {
                XposedBridge.hookAllMethods(apmClass, methodName, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (inHook.get() == true) return
                        val list = param.result as? MutableList<*> ?: return
                        inHook.set(true)
                        try {
                            val filtered = list.filter { item ->
                                when (item) {
                                    is PackageInfo -> item.packageName !in hiddenPackages
                                    is ApplicationInfo -> item.packageName !in hiddenPackages
                                    else -> true
                                }
                            }
                            param.result = filtered.toMutableList()
                        } finally {
                            inHook.set(false)
                        }
                    }
                })
            }
        }

        val intentQueryMethods = listOf(
            "queryIntentActivities",
            "queryIntentServices",
            "queryIntentBroadcastReceivers",
            "queryIntentContentProviders"
        )
        for (methodName in intentQueryMethods) {
            runCatching {
                XposedBridge.hookAllMethods(apmClass, methodName, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val list = param.result as? List<*> ?: return
                        val filtered = list.filter { item ->
                            if (item is ResolveInfo) {
                                val pkg = item.activityInfo?.packageName
                                    ?: item.serviceInfo?.packageName
                                    ?: item.providerInfo?.packageName
                                pkg == null || pkg !in hiddenPackages
                            } else true
                        }
                        param.result = filtered.toMutableList()
                    }
                })
            }
        }

        runCatching {
            XposedBridge.hookAllMethods(apmClass, "getPackagesForUid", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    @Suppress("UNCHECKED_CAST")
                    val pkgs = param.result as? Array<String> ?: return
                    val filtered = pkgs.filter { it !in hiddenPackages }.toTypedArray()
                    param.result = if (filtered.isEmpty()) null else filtered
                }
            })
        }

        runCatching {
            XposedBridge.hookAllMethods(apmClass, "getNameForUid", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val name = param.result as? String ?: return
                    if (name in hiddenPackages) param.result = null
                }
            })
        }

        runCatching {
            val launcherApps = XposedHelpers.findClass("android.content.pm.LauncherApps", classLoader)
            XposedBridge.hookAllMethods(launcherApps, "getActivityList", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val list = param.result as? List<*> ?: return
                    val filtered = list.filter { item ->
                        if (item is LauncherActivityInfo) {
                            item.applicationInfo.packageName !in hiddenPackages
                        } else true
                    }
                    param.result = filtered.toMutableList()
                }
            })
        }

        runCatching {
            XposedBridge.hookAllMethods(
                ActivityManager::class.java,
                "getRunningAppProcesses",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val list = param.result as? List<*> ?: return
                        val filtered = list.filter { item ->
                            if (item is ActivityManager.RunningAppProcessInfo) {
                                item.processName !in hiddenPackages &&
                                    (item.pkgList?.none { it in hiddenPackages } ?: true)
                            } else true
                        }
                        param.result = filtered.toMutableList()
                    }
                }
            )
        }
    }
}
