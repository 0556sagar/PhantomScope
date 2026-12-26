package io.github.phantomscope.xposed.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import io.github.phantomscope.xposed.core.AuditEntry
import io.github.phantomscope.xposed.core.AuditLogger
import io.github.phantomscope.xposed.core.ConfigManager

class ConfigContentProvider : ContentProvider() {

    override fun onCreate(): Boolean {
        context?.let { ConfigManager.init(it) }
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        return when (method) {
            "GET_CONFIG" -> Bundle().apply {
                putString(ConfigManager.KEY_CONFIG_JSON, ConfigManager.exportJson())
            }
            "REPORT_AUDIT" -> {
                if (extras != null) {
                    val entry = AuditEntry(
                        timestamp = extras.getLong("timestamp", System.currentTimeMillis()),
                        targetPackage = extras.getString("targetPackage", "unknown"),
                        vector = extras.getString("vector", "unknown"),
                        blockedItem = extras.getString("blockedItem", "")
                    )
                    AuditLogger.appendLocal(ctx, entry)
                }
                Bundle().apply { putBoolean("ok", true) }
            }
            else -> super.call(method, arg, extras)
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0
}
