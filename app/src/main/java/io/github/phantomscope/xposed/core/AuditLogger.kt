package io.github.phantomscope.xposed.core

import android.content.Context
import android.net.Uri
import android.os.Bundle
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

object AuditLogger {
    private const val LOG_FILE_NAME = "audit.log"
    private const val AUTHORITY_URI = "content://io.github.phantomscope.xposed.config"
    private val json = Json { ignoreUnknownKeys = true }

    fun getLogFile(context: Context): File = File(context.filesDir, LOG_FILE_NAME)

    fun appendLocal(context: Context, entry: AuditEntry) {
        runCatching { getLogFile(context).appendText(json.encodeToString(entry) + "\n") }
    }

    fun readLogs(context: Context): List<AuditEntry> {
        return runCatching {
            val file = getLogFile(context)
            if (!file.exists()) return emptyList()
            file.readLines().filter { it.isNotBlank() }
                .mapNotNull { runCatching { json.decodeFromString<AuditEntry>(it) }.getOrNull() }
                .reversed()
        }.getOrDefault(emptyList())
    }

    fun clearLogs(context: Context) {
        runCatching { val f = getLogFile(context); if (f.exists()) f.writeText("") }
    }

    fun reportFromHook(context: Context?, targetPkg: String, vector: String, blockedItem: String) {
        val ctx = context ?: return
        runCatching {
            val extras = Bundle().apply {
                putString("targetPackage", targetPkg)
                putString("vector", vector)
                putString("blockedItem", blockedItem)
                putLong("timestamp", System.currentTimeMillis())
            }
            ctx.contentResolver.call(Uri.parse(AUTHORITY_URI), "REPORT_AUDIT", null, extras)
        }
    }
}
