package io.github.phantomscope.xposed.core

object PathNormalizer {
    private const val CANONICAL_EMULATED = "/storage/emulated/0"

    private val PREFIX_ALIASES = listOf(
        "/mnt/user/0/emulated/0",
        "/storage/self/primary",
        "/mnt/sdcard",
        "/sdcard"
    )

    fun normalize(rawPath: String?): String {
        if (rawPath.isNullOrBlank()) return ""
        val trimmed = rawPath.trim()
        if (trimmed.startsWith("regex:") || trimmed.startsWith("*.")) {
            return trimmed
        }
        var p = trimmed.replace(Regex("/+"), "/")
        for (alias in PREFIX_ALIASES) {
            if (p == alias || p.startsWith("$alias/")) {
                p = CANONICAL_EMULATED + p.removePrefix(alias)
                break
            }
        }
        if (p.length > 1 && p.endsWith("/")) {
            p = p.dropLast(1)
        }
        return p
    }
}
