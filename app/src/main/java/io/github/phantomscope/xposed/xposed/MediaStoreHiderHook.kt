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

    fun install(
        @Suppress("UNUSED_PARAMETER") classLoader: ClassLoader,
        targetPkg: String,
        pathTrie: PrefixTrie,
        contextProvider: () -> Context?
    ) {
        runCatching {
            XposedBridge.hookAllMethods(ContentResolver::class.java, "query", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (inHook.get() == true) return
                    val uri = param.args.getOrNull(0) as? Uri ?: return
                    val authority = uri.authority ?: return
                    if (authority != "media" && authority != "com.android.externalstorage.documents") return

                    val cursor = param.result as? Cursor ?: return
                    inHook.set(true)
                    try {
                        val cols = cursor.columnNames
                        val dataIdx = cursor.getColumnIndex("_data")
                        val relIdx = cursor.getColumnIndex("relative_path")
                        val docIdx = cursor.getColumnIndex("document_id")

                        val matrix = MatrixCursor(cols)
                        if (cursor.moveToFirst()) {
                            do {
                                val dataVal = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                                val relVal = if (relIdx >= 0) cursor.getString(relIdx) else null
                                val docVal = if (docIdx >= 0) cursor.getString(docIdx) else null

                                val shouldHide = (dataVal != null && pathTrie.matches(dataVal)) ||
                                    (relVal != null && pathTrie.matches("/storage/emulated/0/$relVal")) ||
                                    (docVal != null && pathTrie.matches(docVal))

                                if (shouldHide) {
                                    AuditLogger.reportFromHook(
                                        contextProvider(),
                                        targetPkg,
                                        "MediaStore.query",
                                        dataVal ?: docVal ?: relVal ?: uri.toString()
                                    )
                                    continue
                                }

                                val row = Array<Any?>(cols.size) { i ->
                                    when (cursor.getType(i)) {
                                        Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(i)
                                        Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(i)
                                        Cursor.FIELD_TYPE_STRING -> cursor.getString(i)
                                        Cursor.FIELD_TYPE_BLOB -> cursor.getBlob(i)
                                        else -> null
                                    }
                                }
                                matrix.addRow(row)
                            } while (cursor.moveToNext())
                        }
                        cursor.close()
                        param.result = matrix
                    } finally {
                        inHook.set(false)
                    }
                }
            })
        }
    }
}
