package io.github.phantomscope.xposed.core

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.topjohnwu.superuser.Shell
import de.robv.android.xposed.XSharedPreferences
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

object ConfigManager {
    const val PACKAGE_NAME = "io.github.phantomscope.xposed"
    const val PREFS_NAME = "phantomscope_prefs"
    const val KEY_CONFIG_JSON = "config_json"
    const val MIRROR_CONFIG_PATH = "/data/adb/phantomscope_config.json"
    private const val PROVIDER_URI = "content://io.github.phantomscope.xposed.config"

    val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Volatile
    private var cachedConfig: PhantomConfig = PhantomConfig()

    private var appPrefs: SharedPreferences? = null

    @SuppressLint("WorldReadableFiles")
    fun init(context: Context) {
        appPrefs = runCatching {
            @Suppress("DEPRECATION")
            context.getSharedPreferences(PREFS_NAME, Context.MODE_WORLD_READABLE)
        }.getOrElse {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        val raw = appPrefs?.getString(KEY_CONFIG_JSON, null)
        if (!raw.isNullOrBlank()) {
            cachedConfig = runCatching { json.decodeFromString<PhantomConfig>(raw) }
                .getOrDefault(PhantomConfig())
        }
    }

    fun getConfig(): PhantomConfig = cachedConfig

    fun saveConfig(config: PhantomConfig) {
        cachedConfig = config
        val serialized = json.encodeToString(config)
        appPrefs?.edit()?.putString(KEY_CONFIG_JSON, serialized)?.apply()
        mirrorToAdb(serialized)
    }

    fun exportJson(): String = json.encodeToString(cachedConfig)

    fun importJson(raw: String): Boolean {
        return runCatching {
            val parsed = json.decodeFromString<PhantomConfig>(raw)
            saveConfig(parsed)
            true
        }.getOrDefault(false)
    }

    private fun mirrorToAdb(serialized: String) {
        val escaped = serialized.replace("'", "'\"'\"'")
        Shell.cmd(
            "mkdir -p /data/adb",
            "printf '%s' '$escaped' > $MIRROR_CONFIG_PATH",
            "chmod 644 $MIRROR_CONFIG_PATH"
        ).submit()
    }

    fun loadForHook(context: Context?): PhantomConfig {
        runCatching {
            val prefs = XSharedPreferences(PACKAGE_NAME, PREFS_NAME)
            prefs.makeWorldReadable()
            prefs.reload()
            val raw = prefs.getString(KEY_CONFIG_JSON, null)
            if (!raw.isNullOrBlank()) {
                return json.decodeFromString<PhantomConfig>(raw).also { cachedConfig = it }
            }
        }

        runCatching {
            val file = File(MIRROR_CONFIG_PATH)
            if (file.exists() && file.canRead()) {
                val raw = file.readText()
                if (raw.isNotBlank()) {
                    return json.decodeFromString<PhantomConfig>(raw).also { cachedConfig = it }
                }
            }
        }

        if (context != null) {
            runCatching {
                val bundle = context.contentResolver.call(
                    Uri.parse(PROVIDER_URI),
                    "GET_CONFIG",
                    null,
                    null
                )
                val raw = bundle?.getString(KEY_CONFIG_JSON)
                if (!raw.isNullOrBlank()) {
                    return json.decodeFromString<PhantomConfig>(raw).also { cachedConfig = it }
                }
            }
        }

        return cachedConfig
    }
}
