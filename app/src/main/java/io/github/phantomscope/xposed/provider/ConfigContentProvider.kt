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
    override fun onCreate(): Boolean { context?.let { ConfigManager.init(it) }; return true }
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        return when (method) {
            "GET_CONFIG" -> Bundle().apply { putString(ConfigManager.KEY_CONFIG_JSON, ConfigManager.exportJson()) }
            "REPORT_AUDIT" -> {
                if (extras != null) {
                    AuditLogger.appendLocal(ctx, AuditEntry(
                        timestamp = extras.getLong("timestamp", System.currentTimeMillis()),
                        targetPackage = extras.getString("targetPackage", "unknown"),
                        vector = extras.getString("vector", "unknown"),
                        blockedItem = extras.getString("blockedItem", "")
                    ))
                }
                Bundle().apply { putBoolean("ok", true) }
            }
            else -> super.call(method, arg, extras)
        }
    }
    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0
}
