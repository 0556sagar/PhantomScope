package io.github.phantomscope.xposed.xposed

import android.content.Context
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.phantomscope.xposed.core.AuditLogger
import io.github.phantomscope.xposed.core.PrefixTrie
import java.io.File
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path

object FileSystemHiderHook {
    private val inHook = ThreadLocal.withInitial { false }

    fun install(
        classLoader: ClassLoader,
        targetPkg: String,
        pathTrie: PrefixTrie,
        contextProvider: () -> Context?
    ) {
        val booleanFalseMethods = listOf(
            "exists", "isFile", "isDirectory", "canRead", "canWrite",
            "canExecute", "delete", "mkdir", "mkdirs"
        )

        for (method in booleanFalseMethods) {
            runCatching {
                XposedBridge.hookAllMethods(File::class.java, method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (inHook.get() == true) return
                        val file = param.thisObject as? File ?: return
                        inHook.set(true)
                        try {
                            if (pathTrie.matches(file.path)) {
                                AuditLogger.reportFromHook(contextProvider(), targetPkg, "File.$method", file.path)
                                param.result = false
                            }
                        } finally {
                            inHook.set(false)
                        }
                    }
                })
            }
        }

        for (method in listOf("length", "lastModified")) {
            runCatching {
                XposedBridge.hookAllMethods(File::class.java, method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (inHook.get() == true) return
                        val file = param.thisObject as? File ?: return
                        if (pathTrie.matches(file.path)) {
                            param.result = 0L
                        }
                    }
                })
            }
        }

        runCatching {
            XposedBridge.hookAllMethods(File::class.java, "list", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val base = param.thisObject as? File ?: return
                    @Suppress("UNCHECKED_CAST")
                    val arr = param.result as? Array<String> ?: return
                    param.result = arr.filter { !pathTrie.matches("${base.path}/$it") }.toTypedArray()
                }
            })
        }

        runCatching {
            XposedBridge.hookAllMethods(File::class.java, "listFiles", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    @Suppress("UNCHECKED_CAST")
                    val arr = param.result as? Array<File> ?: return
                    param.result = arr.filter { !pathTrie.matches(it.path) }.toTypedArray()
                }
            })
        }

        val nioFalseMethods = listOf("exists", "isDirectory", "isRegularFile", "isReadable", "isWritable")
        for (method in nioFalseMethods) {
            runCatching {
                XposedBridge.hookAllMethods(Files::class.java, method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val p = param.args.getOrNull(0) as? Path ?: return
                        if (pathTrie.matches(p.toString())) {
                            AuditLogger.reportFromHook(contextProvider(), targetPkg, "Files.$method", p.toString())
                            param.result = false
                        }
                    }
                })
            }
        }

        runCatching {
            XposedBridge.hookAllMethods(Files::class.java, "notExists", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val p = param.args.getOrNull(0) as? Path ?: return
                    if (pathTrie.matches(p.toString())) {
                        param.result = true
                    }
                }
            })
        }

        runCatching {
            val unixProvider = XposedHelpers.findClass("sun.nio.fs.UnixFileSystemProvider", classLoader)
            XposedBridge.hookAllMethods(unixProvider, "checkAccess", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val p = param.args.getOrNull(0) as? Path ?: return
                    if (pathTrie.matches(p.toString())) {
                        param.throwable = NoSuchFileException(p.toString())
                    }
                }
            })
        }
    }
}
