package kubi.language

/**
 * A call to an approved function or method supplied by a registered block library
 * (for example the canvas runtime).
 *
 * [function] is chosen by library code, never typed by the user, and must be a
 * plain Kotlin identifier. [receiverSource], when present, is the declaration
 * whose generated local name receives the call (`canvas.circle(...)`).
 * [imports] lists the Kotlin imports the generated file needs.
 */
data class LibraryCall(
    val function: String,
    val arguments: List<Expression>,
    val returnType: KubiType,
    override val source: SourceId,
    val receiverSource: SourceId? = null,
    val imports: Set<String> = emptySet(),
) : Expression

/**
 * An action supplied by a registered block library, optionally declaring a
 * runtime local ([declares], e.g. `val canvas = Canvas(...)`) or wrapping a
 * trailing lambda body (`canvas.animate(30) { ... }`).
 */
data class LibraryStatement(
    val function: String,
    val arguments: List<Expression>,
    override val source: SourceId,
    val body: List<Statement> = emptyList(),
    val receiverSource: SourceId? = null,
    val declares: String? = null,
    val imports: Set<String> = emptySet(),
) : Statement

/** Every import requested by library nodes in this program, sorted for determinism. */
fun Program.requiredImports(): List<String> {
    val imports = sortedSetOf<String>()
    fun expr(expression: Expression) {
        when (expression) {
            is LibraryCall -> {
                imports += expression.imports
                expression.arguments.forEach(::expr)
            }
            is BinaryExpression -> {
                expr(expression.left)
                expr(expression.right)
            }
            is UnaryExpression -> expr(expression.operand)
            is ConversionExpression -> expr(expression.operand)
            is FunctionCall -> expression.arguments.forEach(::expr)
            else -> Unit
        }
    }
    fun stmts(statements: List<Statement>) {
        for (statement in statements) {
            when (statement) {
                is LibraryStatement -> {
                    imports += statement.imports
                    statement.arguments.forEach(::expr)
                    stmts(statement.body)
                }
                is PrintStatement -> expr(statement.value)
                is VariableDeclaration -> expr(statement.initializer)
                is Assignment -> expr(statement.value)
                is IfStatement -> {
                    expr(statement.condition)
                    stmts(statement.thenBranch)
                    stmts(statement.elseBranch)
                }
                is RepeatStatement -> {
                    expr(statement.count)
                    stmts(statement.body)
                }
                is WhileStatement -> {
                    expr(statement.condition)
                    stmts(statement.body)
                }
                is ReturnStatement -> statement.value?.let(::expr)
                is ExpressionStatement -> expr(statement.expression)
                is UnknownStatement -> Unit
            }
        }
    }
    stmts(body)
    functions.forEach { stmts(it.body) }
    return imports.toList()
}

internal fun Program.libraryNodes(): List<Node> {
    val nodes = mutableListOf<Node>()
    fun expr(expression: Expression) {
        when (expression) {
            is LibraryCall -> {
                nodes += expression
                expression.arguments.forEach(::expr)
            }
            is BinaryExpression -> {
                expr(expression.left)
                expr(expression.right)
            }
            is UnaryExpression -> expr(expression.operand)
            is ConversionExpression -> expr(expression.operand)
            is FunctionCall -> expression.arguments.forEach(::expr)
            else -> Unit
        }
    }
    fun stmts(statements: List<Statement>) {
        for (statement in statements) {
            when (statement) {
                is LibraryStatement -> {
                    nodes += statement
                    statement.arguments.forEach(::expr)
                    stmts(statement.body)
                }
                is PrintStatement -> expr(statement.value)
                is VariableDeclaration -> expr(statement.initializer)
                is Assignment -> expr(statement.value)
                is IfStatement -> {
                    expr(statement.condition)
                    stmts(statement.thenBranch)
                    stmts(statement.elseBranch)
                }
                is RepeatStatement -> {
                    expr(statement.count)
                    stmts(statement.body)
                }
                is WhileStatement -> {
                    expr(statement.condition)
                    stmts(statement.body)
                }
                is ReturnStatement -> statement.value?.let(::expr)
                is ExpressionStatement -> expr(statement.expression)
                is UnknownStatement -> Unit
            }
        }
    }
    stmts(body)
    functions.forEach { stmts(it.body) }
    return nodes
}
