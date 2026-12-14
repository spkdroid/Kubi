package kubi.language

/** The types of Kubi language version 1. No type converts to another implicitly. */
enum class KubiType(val kotlinName: String, val friendlyName: String) {
    INT("Int", "a whole number"),
    DOUBLE("Double", "a decimal number"),
    BOOLEAN("Boolean", "true or false"),
    STRING("String", "text"),
    COLOR("Int", "a color"),
    UNIT("Unit", "no value"),
}

/**
 * Identifies whatever a language node was made from (in the IDE, a block).
 * Diagnostics and generated source locations are reported against it.
 */
@JvmInline
value class SourceId(val value: String) {
    override fun toString(): String = value
}

/** Executable meaning, with nothing about how it is edited or displayed. */
sealed interface Node {
    val source: SourceId
}

sealed interface Expression : Node

data class IntLiteral(val value: Int, override val source: SourceId) : Expression

data class DoubleLiteral(val value: Double, override val source: SourceId) : Expression

data class BooleanLiteral(val value: Boolean, override val source: SourceId) : Expression

data class StringLiteral(val value: String, override val source: SourceId) : Expression

enum class BinaryOperator(val kotlinSymbol: String, val precedence: Int) {
    MULTIPLY("*", 13),
    DIVIDE("/", 13),
    ADD("+", 12),
    SUBTRACT("-", 12),
    JOIN("+", 12),
    LESS("<", 10),
    LESS_EQUAL("<=", 10),
    GREATER(">", 10),
    GREATER_EQUAL(">=", 10),
    EQUAL("==", 9),
    NOT_EQUAL("!=", 9),
    AND("&&", 8),
    OR("||", 7),
}

data class BinaryExpression(
    val operator: BinaryOperator,
    val left: Expression,
    val right: Expression,
    override val source: SourceId,
) : Expression

enum class UnaryOperator(val kotlinSymbol: String) {
    NOT("!"),
    NEGATE("-"),
}

data class UnaryExpression(
    val operator: UnaryOperator,
    val operand: Expression,
    override val source: SourceId,
) : Expression

enum class ConversionKind(val functionName: String, val targetType: KubiType) {
    TO_INT("toInt", KubiType.INT),
    TO_DOUBLE("toDouble", KubiType.DOUBLE),
    TO_STRING("toString", KubiType.STRING),
}

data class ConversionExpression(
    val kind: ConversionKind,
    val operand: Expression,
    override val source: SourceId,
) : Expression

/** Reads a variable identified by the declaration's [variable] source ID. */
data class VariableReference(
    val variable: SourceId,
    val name: String,
    override val source: SourceId,
) : Expression

/** Calls a function identified by its declaration's [function] source ID. */
data class FunctionCall(
    val function: SourceId,
    val name: String,
    val arguments: List<Expression>,
    val returnType: KubiType,
    override val source: SourceId,
) : Expression

/**
 * A hole in an unfinished program. It can be shown in a preview but never built.
 * [source] is the thing that has the hole.
 */
data class MissingExpression(override val source: SourceId) : Expression

sealed interface Statement : Node

data class PrintStatement(val value: Expression, override val source: SourceId) : Statement

data class VariableDeclaration(
    val variable: SourceId,
    val name: String,
    val type: KubiType,
    val initializer: Expression,
    override val source: SourceId,
) : Statement

data class Assignment(
    val variable: SourceId,
    val name: String,
    val value: Expression,
    override val source: SourceId,
) : Statement

data class IfStatement(
    val condition: Expression,
    val thenBranch: List<Statement>,
    val elseBranch: List<Statement>,
    override val source: SourceId,
) : Statement

data class RepeatStatement(
    val count: Expression,
    val body: List<Statement>,
    override val source: SourceId,
) : Statement

data class WhileStatement(
    val condition: Expression,
    val body: List<Statement>,
    override val source: SourceId,
) : Statement

data class ReturnStatement(
    val value: Expression?,
    override val source: SourceId,
) : Statement

/** A value-producing call (such as a Unit function) used as an action. */
data class ExpressionStatement(
    val expression: Expression,
    override val source: SourceId,
) : Statement

/** A statement that could not be understood, such as one from a missing library. */
data class UnknownStatement(override val source: SourceId) : Statement

data class Parameter(
    val parameter: SourceId,
    val name: String,
    val type: KubiType,
)

data class FunctionDeclaration(
    val function: SourceId,
    val name: String,
    val parameters: List<Parameter>,
    val returnType: KubiType,
    val body: List<Statement>,
    override val source: SourceId,
) : Node

data class Program(
    val body: List<Statement>,
    override val source: SourceId,
    val functions: List<FunctionDeclaration> = emptyList(),
) : Node
