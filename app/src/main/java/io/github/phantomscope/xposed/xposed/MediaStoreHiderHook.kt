package io.github.phantomscope.xposed.xposed

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.phantomscope.xposed.core.AuditLogger
import io.github.phantomscope.xposed.core.PrefixTrie

object MediaStoreHiderHook {
    private val inHook = ThreadLocal.withInitial { false }

    fun install(@Suppress("UNUSED_PARAMETER") cl: ClassLoader, targetPkg: String, trie: PrefixTrie, ctx: () -> Context?) {
        runCatching {
            XposedBridge.hookAllMethods(ContentResolver::class.java, "query", object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (inHook.get() == true) return
                    val uri = p.args.getOrNull(0) as? Uri ?: return
                    val auth = uri.authority ?: return
                    if (auth != "media" && auth != "com.android.externalstorage.documents") return
                    val c = p.result as? Cursor ?: return
                    inHook.set(true)
                    try {
                        val cols = c.columnNames
                        val dIdx = c.getColumnIndex("_data")
                        val rIdx = c.getColumnIndex("relative_path")
                        val docIdx = c.getColumnIndex("document_id")
                        val m = MatrixCursor(cols)
                        if (c.moveToFirst()) {
                            do {
                                val dv = if (dIdx >= 0) c.getString(dIdx) else null
                                val rv = if (rIdx >= 0) c.getString(rIdx) else null
                                val docv = if (docIdx >= 0) c.getString(docIdx) else null
                                if ((dv != null && trie.matches(dv)) ||
                                    (rv != null && trie.matches("/storage/emulated/0/$rv")) ||
                                    (docv != null && trie.matches(docv))) {
                                    AuditLogger.reportFromHook(ctx(), targetPkg, "MediaStore.query", dv ?: docv ?: rv ?: uri.toString())
                                    continue
                                }
                                m.addRow(Array<Any?>(cols.size) { i ->
                                    when (c.getType(i)) {
                                        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                                        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                                        Cursor.FIELD_TYPE_STRING -> c.getString(i)
                                        Cursor.FIELD_TYPE_BLOB -> c.getBlob(i)
                                        else -> null
                                    }
                                })
                            } while (c.moveToNext())
                        }
                        c.close()
                        p.result = m
                    } finally { inHook.set(false) }
                }
            })
        }
    }
}
