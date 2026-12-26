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

    fun install(cl: ClassLoader, targetPkg: String, hidden: Set<String>, ctx: () -> Context?) {
        val apm = runCatching { XposedHelpers.findClass("android.app.ApplicationPackageManager", cl) }.getOrNull() ?: return

        for (m in listOf("getPackageInfo", "getApplicationInfo", "getPackageGids", "getPackageUid", "getInstallerPackageName", "getInstallSourceInfo")) {
            runCatching {
                XposedBridge.hookAllMethods(apm, m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        if (inHook.get() == true) return
                        val q = p.args.getOrNull(0) as? String ?: return
                        if (q != targetPkg && q in hidden) {
                            AuditLogger.reportFromHook(ctx(), targetPkg, "PM.$m", q)
                            p.throwable = PackageManager.NameNotFoundException(q)
                        }
                    }
                })
            }
        }
        for (m in listOf("getLaunchIntentForPackage", "getLeanbackLaunchIntentForPackage")) {
            runCatching {
                XposedBridge.hookAllMethods(apm, m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        val q = p.args.getOrNull(0) as? String ?: return
                        if (q != targetPkg && q in hidden) p.result = null
                    }
                })
            }
        }
        for (m in listOf("getInstalledPackages", "getInstalledApplications", "getInstalledPackagesAsUser", "getInstalledApplicationsAsUser", "getPreferredPackages")) {
            runCatching {
                XposedBridge.hookAllMethods(apm, m, object : XC_MethodHook() {
                    override fun afterHookedMethod(p: MethodHookParam) {
                        if (inHook.get() == true) return
                        val list = p.result as? MutableList<*> ?: return
                        inHook.set(true)
                        try {
                            p.result = list.filter {
                                when (it) {
                                    is PackageInfo -> it.packageName !in hidden
                                    is ApplicationInfo -> it.packageName !in hidden
                                    else -> true
                                }
                            }.toMutableList()
                        } finally { inHook.set(false) }
                    }
                })
            }
        }
        for (m in listOf("queryIntentActivities", "queryIntentServices", "queryIntentBroadcastReceivers", "queryIntentContentProviders")) {
            runCatching {
                XposedBridge.hookAllMethods(apm, m, object : XC_MethodHook() {
                    override fun afterHookedMethod(p: MethodHookParam) {
                        val list = p.result as? List<*> ?: return
                        p.result = list.filter {
                            if (it is ResolveInfo) {
                                val pkg = it.activityInfo?.packageName ?: it.serviceInfo?.packageName ?: it.providerInfo?.packageName
                                pkg == null || pkg !in hidden
                            } else true
                        }.toMutableList()
                    }
                })
            }
        }
        runCatching {
            XposedBridge.hookAllMethods(apm, "getPackagesForUid", object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    @Suppress("UNCHECKED_CAST") val arr = p.result as? Array<String> ?: return
                    val f = arr.filter { it !in hidden }.toTypedArray()
                    p.result = if (f.isEmpty()) null else f
                }
            })
        }
        runCatching {
            XposedBridge.hookAllMethods(apm, "getNameForUid", object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val n = p.result as? String ?: return
                    if (n in hidden) p.result = null
                }
            })
        }
        runCatching {
            val la = XposedHelpers.findClass("android.content.pm.LauncherApps", cl)
            XposedBridge.hookAllMethods(la, "getActivityList", object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val list = p.result as? List<*> ?: return
                    p.result = list.filter { if (it is LauncherActivityInfo) it.applicationInfo.packageName !in hidden else true }.toMutableList()
                }
            })
        }
        runCatching {
            XposedBridge.hookAllMethods(ActivityManager::class.java, "getRunningAppProcesses", object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val list = p.result as? List<*> ?: return
                    p.result = list.filter {
                        if (it is ActivityManager.RunningAppProcessInfo) {
                            it.processName !in hidden && (it.pkgList?.none { x -> x in hidden } ?: true)
                        } else true
                    }.toMutableList()
                }
            })
        }
    }
}
