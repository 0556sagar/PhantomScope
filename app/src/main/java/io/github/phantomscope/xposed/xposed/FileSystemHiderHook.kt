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

    fun install(cl: ClassLoader, targetPkg: String, trie: PrefixTrie, ctx: () -> Context?) {
        for (m in listOf("exists", "isFile", "isDirectory", "canRead", "canWrite", "canExecute", "delete", "mkdir", "mkdirs")) {
            runCatching {
                XposedBridge.hookAllMethods(File::class.java, m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        if (inHook.get() == true) return
                        val f = p.thisObject as? File ?: return
                        inHook.set(true)
                        try {
                            if (trie.matches(f.path)) {
                                AuditLogger.reportFromHook(ctx(), targetPkg, "File.$m", f.path)
                                p.result = false
                            }
                        } finally { inHook.set(false) }
                    }
                })
            }
        }
        for (m in listOf("length", "lastModified")) {
            runCatching {
                XposedBridge.hookAllMethods(File::class.java, m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        if (inHook.get() == true) return
                        val f = p.thisObject as? File ?: return
                        if (trie.matches(f.path)) p.result = 0L
                    }
                })
            }
        }
        runCatching {
            XposedBridge.hookAllMethods(File::class.java, "list", object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val b = p.thisObject as? File ?: return
                    @Suppress("UNCHECKED_CAST") val arr = p.result as? Array<String> ?: return
                    p.result = arr.filter { !trie.matches("${b.path}/$it") }.toTypedArray()
                }
            })
        }
        runCatching {
            XposedBridge.hookAllMethods(File::class.java, "listFiles", object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    @Suppress("UNCHECKED_CAST") val arr = p.result as? Array<File> ?: return
                    p.result = arr.filter { !trie.matches(it.path) }.toTypedArray()
                }
            })
        }
        for (m in listOf("exists", "isDirectory", "isRegularFile", "isReadable", "isWritable")) {
            runCatching {
                XposedBridge.hookAllMethods(Files::class.java, m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        val path = p.args.getOrNull(0) as? Path ?: return
                        if (trie.matches(path.toString())) {
                            AuditLogger.reportFromHook(ctx(), targetPkg, "Files.$m", path.toString())
                            p.result = false
                        }
                    }
                })
            }
        }
        runCatching {
            XposedBridge.hookAllMethods(Files::class.java, "notExists", object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val path = p.args.getOrNull(0) as? Path ?: return
                    if (trie.matches(path.toString())) p.result = true
                }
            })
        }
        runCatching {
            val u = XposedHelpers.findClass("sun.nio.fs.UnixFileSystemProvider", cl)
            XposedBridge.hookAllMethods(u, "checkAccess", object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val path = p.args.getOrNull(0) as? Path ?: return
                    if (trie.matches(path.toString())) p.throwable = NoSuchFileException(path.toString())
                }
            })
        }
    }
}
