package io.github.phantomscope.xposed.core

class PrefixTrie {
    private class Node {
        val children = HashMap<String, Node>()
        var isExactEnd = false
        var isRecursiveWildcard = false
    }

    private val root = Node()
    private val extensionWildcards = HashSet<String>()
    private val regexRules = ArrayList<Regex>()

    @Synchronized
    fun clear() {
        root.children.clear()
        root.isExactEnd = false
        root.isRecursiveWildcard = false
        extensionWildcards.clear()
        regexRules.clear()
    }

    @Synchronized
    fun insert(rawRule: String) {
        val rule = PathNormalizer.normalize(rawRule)
        if (rule.isEmpty()) return

        when {
            rule.startsWith("regex:") -> {
                runCatching {
                    regexRules.add(Regex(rule.removePrefix("regex:")))
                }
            }
            rule.startsWith("*.") -> {
                extensionWildcards.add(rule.removePrefix("*.").lowercase())
            }
            else -> {
                val isRecursive = rule.endsWith("/*")
                val clean = if (isRecursive) rule.removeSuffix("/*") else rule
                val segments = clean.split('/').filter { it.isNotEmpty() }
                var curr = root
                for (seg in segments) {
                    curr = curr.children.getOrPut(seg) { Node() }
                }
                if (isRecursive) {
                    curr.isRecursiveWildcard = true
                } else {
                    curr.isExactEnd = true
                }
            }
        }
    }

    @Synchronized
    fun insertAll(rules: Collection<String>) {
        rules.forEach { insert(it) }
    }

    @Synchronized
    fun matches(rawPath: String?): Boolean {
        val path = PathNormalizer.normalize(rawPath)
        if (path.isEmpty()) return false

        if (extensionWildcards.isNotEmpty()) {
            val dotIdx = path.lastIndexOf('.')
            val slashIdx = path.lastIndexOf('/')
            if (dotIdx > slashIdx && dotIdx != -1) {
                val ext = path.substring(dotIdx + 1).lowercase()
                if (ext in extensionWildcards) return true
            }
        }

        val segments = path.split('/').filter { it.isNotEmpty() }
        var curr = root
        for (i in segments.indices) {
            if (curr.isRecursiveWildcard) return true
            val next = curr.children[segments[i]] ?: break
            curr = next
            if (i == segments.lastIndex && (curr.isExactEnd || curr.isRecursiveWildcard)) {
                return true
            }
        }

        for (regex in regexRules) {
            if (regex.containsMatchIn(path)) return true
        }
        return false
    }
}
