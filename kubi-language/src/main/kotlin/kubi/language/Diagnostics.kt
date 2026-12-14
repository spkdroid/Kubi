package kubi.language

enum class Severity { ERROR, WARNING }

/** Stable identifiers for diagnostics. Block libraries may add their own. */
object DiagnosticCodes {
    const val MISSING_INPUT = "missing-input"
    const val TYPE_MISMATCH = "type-mismatch"
    const val INVALID_NUMBER = "invalid-number"
    const val MISPLACED_BLOCK = "misplaced-block"
    const val UNKNOWN_BLOCK = "unknown-block"
    const val UNSUPPORTED_BLOCK_VERSION = "unsupported-block-version"
    const val UNKNOWN_PART = "unknown-part"
    const val EMPTY_PROGRAM = "empty-program"
    const val INVALID_NAME = "invalid-name"
    const val UNKNOWN_VARIABLE = "unknown-variable"
    const val VARIABLE_OUT_OF_SCOPE = "variable-out-of-scope"
    const val DUPLICATE_DECLARATION = "duplicate-declaration"
    const val DIVISION_BY_ZERO = "division-by-zero"
    const val NEGATIVE_REPEAT_COUNT = "negative-repeat-count"
    const val UNKNOWN_FUNCTION = "unknown-function"
    const val DUPLICATE_FUNCTION = "duplicate-function"
    const val DUPLICATE_PARAMETER = "duplicate-parameter"
    const val RETURN_OUTSIDE_FUNCTION = "return-outside-function"
    const val MISSING_RETURN = "missing-return"
    const val RECURSIVE_CALL = "recursive-call"
}

/**
 * Something about a program that needs attention.
 *
 * @property message plain wording for beginners.
 * @property detail technical wording, shown on request.
 * @property input the input or property concerned, if there is one.
 */
data class Diagnostic(
    val code: String,
    val severity: Severity,
    val message: String,
    val detail: String,
    val source: SourceId?,
    val input: String? = null,
    val suggestion: String? = null,
)
