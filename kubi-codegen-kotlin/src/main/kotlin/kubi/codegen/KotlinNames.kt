package kubi.codegen

/**
 * Turns user-entered names into valid, deterministic and collision-free Kotlin
 * identifiers. User text is never emitted as raw Kotlin.
 */
internal class KotlinNames(private val reserved: Set<String> = emptySet()) {
    private val used = mutableSetOf<String>()

    fun allocate(desired: String, fallback: String): String {
        val base = sanitize(desired, fallback)
        if (used.add(base)) return base
        var suffix = 2
        while (!used.add("$base$suffix")) suffix++
        return "$base$suffix"
    }

    private fun sanitize(desired: String, fallback: String): String {
        val trimmed = desired.trim()
        val cleaned = buildString {
            if (trimmed.firstOrNull()?.isDigit() == true) append('_')
            for (char in trimmed) {
                val valid = if (isEmpty()) {
                    Character.isLetter(char) || char == '_'
                } else {
                    Character.isLetterOrDigit(char) || char == '_'
                }
                append(if (valid) char else '_')
            }
        }.ifEmpty { fallback }

        val safe = when {
            cleaned.all { it == '_' } -> cleaned + "value"
            cleaned in KEYWORDS || cleaned in reserved -> cleaned + "_"
            else -> cleaned
        }
        return safe
    }

    companion object {
        private val KEYWORDS = setOf(
            "as", "break", "class", "continue", "do", "else", "false", "for", "fun",
            "if", "in", "interface", "is", "null", "object", "package", "return",
            "super", "this", "throw", "true", "try", "typealias", "typeof", "val",
            "var", "when", "while",
            "by", "catch", "constructor", "delegate", "dynamic", "field", "file",
            "finally", "get", "import", "init", "param", "property", "receiver",
            "set", "setparam", "where", "actual", "abstract", "annotation",
            "companion", "const", "crossinline", "data", "enum", "expect",
            "external", "final", "infix", "inline", "inner", "internal", "lateinit",
            "noinline", "open", "operator", "out", "override", "private",
            "protected", "public", "reified", "sealed", "suspend", "tailrec",
            "vararg", "value",
        )
    }
}
