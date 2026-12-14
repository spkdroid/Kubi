package kubi.codegen

import kubi.language.Assignment
import kubi.language.BinaryExpression
import kubi.language.BooleanLiteral
import kubi.language.ConversionExpression
import kubi.language.DoubleLiteral
import kubi.language.Expression
import kubi.language.ExpressionStatement
import kubi.language.FunctionCall
import kubi.language.FunctionDeclaration
import kubi.language.IfStatement
import kubi.language.IntLiteral
import kubi.language.KubiType
import kubi.language.LibraryCall
import kubi.language.LibraryStatement
import kubi.language.MissingExpression
import kubi.language.PrintStatement
import kubi.language.Program
import kubi.language.RepeatStatement
import kubi.language.ReturnStatement
import kubi.language.Severity
import kubi.language.SourceId
import kubi.language.Statement
import kubi.language.StringLiteral
import kubi.language.SymbolTable
import kubi.language.TypeChecker
import kubi.language.UnaryExpression
import kubi.language.UnaryOperator
import kubi.language.UnknownStatement
import kubi.language.VariableDeclaration
import kubi.language.VariableReference
import kubi.language.WhileStatement
import kubi.language.requiredImports

/**
 * Generated Kotlin.
 *
 * @property isComplete false when the program has gaps or errors. Such code is
 *   for reading only and must not be compiled.
 */
data class KotlinSource(
    val code: String,
    val sourceMap: SourceMap,
    val isComplete: Boolean,
    val imports: List<String> = emptyList(),
)

/**
 * Turns a language [Program] into Kotlin. The same program always gives exactly
 * the same text.
 *
 * Text from the user only ever appears inside an escaped string literal or
 * through [KotlinNames].
 */
object KotlinGenerator {

    fun generate(program: Program): KotlinSource {
        val symbols = SymbolTable.build(program)
        val hasErrors = TypeChecker.check(program).any { it.severity == Severity.ERROR }
        val writer = CodeWriter()
        val functionNames = KotlinNames(setOf("main"))
        val allocatedFunctions = program.functions.associate { it.function to functionNames.allocate(it.name, "function") }
        val context = Context(symbols, allocatedFunctions)
        val imports = program.requiredImports()
        for (import in imports) {
            writer.write("import $import\n")
        }
        if (imports.isNotEmpty()) writer.write("\n")

        program.functions.forEachIndexed { index, function ->
            if (index > 0) writer.write("\n")
            context.enterScope()
            writer.span(function.source) {
                writer.write("fun ${allocatedFunctions.getValue(function.function)}(")
                function.parameters.forEachIndexed { paramIndex, parameter ->
                    if (paramIndex > 0) writer.write(", ")
                    val paramName = context.declareLocal(parameter.parameter, parameter.name, "param")
                    writer.span(parameter.parameter) { writer.write(paramName) }
                    writer.write(": ${parameter.type.kotlinName}")
                }
                writer.write(")")
                if (function.returnType != KubiType.UNIT) {
                    writer.write(": ${function.returnType.kotlinName}")
                }
                writer.write(" {\n")
                statements(writer, function.body, context)
                writer.write("}")
            }
            writer.write("\n")
            context.exitScope()
        }

        if (program.functions.isNotEmpty()) writer.write("\n")
        context.enterScope()
        writer.span(program.source) {
            writer.write("fun main() {\n")
            statements(writer, program.body, context)
            writer.write("}")
        }
        context.exitScope()
        writer.write("\n")
        return KotlinSource(writer.text(), SourceMap(writer.spans), writer.isComplete && !hasErrors, imports)
    }

    private class Context(
        val symbols: SymbolTable,
        val functions: Map<SourceId, String>,
    ) {
        var names = KotlinNames()
            private set
        private val localNames = mutableMapOf<SourceId, String>()

        fun enterScope() {
            // A fresh allocator per function or main body; sibling scopes still get
            // distinct Kotlin names so nested blocks can never clash.
            names = KotlinNames()
            localNames.clear()
        }

        fun exitScope() {
            localNames.clear()
        }

        fun localName(id: SourceId): String? = localNames[id]

        fun declareLocal(id: SourceId, desired: String, fallback: String): String {
            val allocated = names.allocate(desired, fallback)
            localNames[id] = allocated
            return allocated
        }
    }

    private fun statements(writer: CodeWriter, statements: List<Statement>, context: Context, indent: Int = 1) {
        for (statement in statements) {
            statement(writer, statement, context, indent)
        }
    }

    private fun statement(writer: CodeWriter, statement: Statement, context: Context, indent: Int) {
        val pad = "    ".repeat(indent)
        writer.write(pad)
        writer.span(statement.source) {
            when (statement) {
                is PrintStatement -> {
                    writer.write("println(")
                    expression(writer, statement.value, context)
                    writer.write(")")
                }
                is VariableDeclaration -> {
                    val keyword = if (context.symbols.isMutated(statement.variable)) "var" else "val"
                    val name = context.declareLocal(statement.variable, statement.name, "value")
                    writer.write("$keyword $name = ")
                    expression(writer, statement.initializer, context)
                }
                is Assignment -> {
                    writer.write(context.localName(statement.variable) ?: unknownName(statement.name))
                    writer.write(" = ")
                    expression(writer, statement.value, context)
                }
                is IfStatement -> {
                    writer.write("if (")
                    expression(writer, statement.condition, context)
                    writer.write(") {\n")
                    statements(writer, statement.thenBranch, context, indent + 1)
                    writer.write("$pad}")
                    if (statement.elseBranch.isNotEmpty()) {
                        writer.write(" else {\n")
                        statements(writer, statement.elseBranch, context, indent + 1)
                        writer.write("$pad}")
                    }
                }
                is RepeatStatement -> {
                    writer.write("repeat(")
                    expression(writer, statement.count, context)
                    writer.write(") {\n")
                    statements(writer, statement.body, context, indent + 1)
                    writer.write("$pad}")
                }
                is WhileStatement -> {
                    writer.write("while (")
                    expression(writer, statement.condition, context)
                    writer.write(") {\n")
                    statements(writer, statement.body, context, indent + 1)
                    writer.write("$pad}")
                }
                is ReturnStatement -> {
                    val value = statement.value
                    if (value == null) {
                        writer.write("return")
                    } else {
                        writer.write("return ")
                        expression(writer, value, context)
                    }
                }
                is ExpressionStatement -> expression(writer, statement.expression, context)
                is LibraryStatement -> libraryStatement(writer, statement, context, pad, indent)
                is UnknownStatement -> writer.gap("/* missing block */")
            }
        }
        writer.write("\n")
    }

    private fun libraryStatement(
        writer: CodeWriter,
        statement: LibraryStatement,
        context: Context,
        pad: String,
        indent: Int,
    ) {
        val declares = statement.declares
        if (!isPlainIdentifier(statement.function) || declares?.let { !isPlainIdentifier(it) } == true) {
            writer.gap("/* invalid library call */")
            return
        }
        if (declares != null) {
            val local = context.declareLocal(statement.source, declares, "canvas")
            writer.write("val $local = ")
        }
        writeReceiver(writer, statement.receiverSource, context)
        writer.write("${statement.function}(")
        arguments(writer, statement.arguments, context)
        writer.write(")")
        if (statement.body.isNotEmpty()) {
            writer.write(" {\n")
            statements(writer, statement.body, context, indent + 1)
            writer.write("$pad}")
        }
    }

    private fun libraryCall(writer: CodeWriter, call: LibraryCall, context: Context) {
        if (!isPlainIdentifier(call.function)) {
            writer.gap("/* invalid library call */")
            return
        }
        writeReceiver(writer, call.receiverSource, context)
        writer.write("${call.function}(")
        arguments(writer, call.arguments, context)
        writer.write(")")
    }

    private fun writeReceiver(writer: CodeWriter, receiverSource: SourceId?, context: Context) {
        if (receiverSource == null) return
        val name = context.localName(receiverSource)
        if (name != null) writer.write("$name.") else writer.gap("/* unknown canvas */.")
    }

    private fun arguments(writer: CodeWriter, arguments: List<Expression>, context: Context) {
        arguments.forEachIndexed { index, argument ->
            if (index > 0) writer.write(", ")
            expression(writer, argument, context)
        }
    }

    private fun isPlainIdentifier(name: String): Boolean =
        name.isNotEmpty() && name.first().let { Character.isLetter(it) || it == '_' } &&
            name.drop(1).all { Character.isLetterOrDigit(it) || it == '_' }

    /** Writes [expression], in parentheses when it binds more loosely than [minimumPrecedence]. */
    private fun expression(writer: CodeWriter, expression: Expression, context: Context, minimumPrecedence: Int = 0) {
        writer.span(expression.source) {
            when (expression) {
                is IntLiteral -> writer.write(intLiteral(expression.value))
                is DoubleLiteral ->
                    if (expression.value.isFinite()) writer.write(doubleLiteral(expression.value)) else writer.gap("/* invalid */")
                is BooleanLiteral -> writer.write(expression.value.toString())
                is StringLiteral -> writer.write(stringLiteral(expression.value))
                is MissingExpression -> writer.gap("/* missing */")
                is BinaryExpression -> binary(writer, expression, context, minimumPrecedence)
                is UnaryExpression -> unary(writer, expression, context, minimumPrecedence)
                is ConversionExpression -> {
                    if (minimumPrecedence > POSTFIX_PRECEDENCE) writer.write("(")
                    expression(writer, expression.operand, context, POSTFIX_PRECEDENCE)
                    if (minimumPrecedence > POSTFIX_PRECEDENCE) writer.write(")")
                    writer.write(".${expression.kind.functionName}()")
                }
                is VariableReference -> {
                    val name = context.localName(expression.variable)
                    if (name != null) writer.write(name) else writer.gap("/* unknown ${escapeComment(expression.name)} */")
                }
                is FunctionCall -> {
                    val name = context.functions[expression.function]
                    if (name != null) {
                        writer.write("$name(")
                        expression.arguments.forEachIndexed { index, argument ->
                            if (index > 0) writer.write(", ")
                            expression(writer, argument, context)
                        }
                        writer.write(")")
                    } else {
                        writer.gap("/* unknown ${escapeComment(expression.name)} */")
                    }
                }
                is LibraryCall -> libraryCall(writer, expression, context)
            }
        }
    }

    private fun binary(writer: CodeWriter, expression: BinaryExpression, context: Context, minimumPrecedence: Int) {
        val precedence = expression.operator.precedence
        val parentheses = precedence < minimumPrecedence
        if (parentheses) writer.write("(")
        // Operators group from the left, so an equal-precedence operation on the
        // right needs parentheses to keep its place in the order of evaluation.
        expression(writer, expression.left, context, precedence)
        writer.write(" ${expression.operator.kotlinSymbol} ")
        val right = expression.right
        if (isNegativeLiteral(right)) {
            writer.span(right.source) { writer.write("(${literalText(right)})") }
        } else {
            expression(writer, right, context, precedence + 1)
        }
        if (parentheses) writer.write(")")
    }

    private fun unary(writer: CodeWriter, expression: UnaryExpression, context: Context, minimumPrecedence: Int) {
        val parentheses = minimumPrecedence > POSTFIX_PRECEDENCE
        if (parentheses) writer.write("(")
        writer.write(expression.operator.kotlinSymbol)
        expression(writer, expression.operand, context, POSTFIX_PRECEDENCE)
        if (parentheses) writer.write(")")
    }

    private fun isNegativeLiteral(expression: Expression): Boolean = when (expression) {
        is IntLiteral -> expression.value < 0 && expression.value != Int.MIN_VALUE
        is DoubleLiteral -> expression.value < 0.0 || (expression.value == 0.0 && expression.value.toRawBits() < 0)
        else -> false
    }

    private fun literalText(expression: Expression): String = when (expression) {
        is IntLiteral -> intLiteral(expression.value)
        is DoubleLiteral -> doubleLiteral(expression.value)
        else -> error("Not a literal: $expression")
    }

    private fun unknownName(name: String): String = "`${name.replace("`", "_")}`"

    private fun escapeComment(text: String): String = text.replace("*/", "* /").replace("\n", " ")

    // Kotlin reads -2147483648 as a Long, so the smallest Int needs its name.
    private fun intLiteral(value: Int) = if (value == Int.MIN_VALUE) "Int.MIN_VALUE" else value.toString()

    private fun doubleLiteral(value: Double): String {
        val text = value.toString()
        return if ('.' in text || 'E' in text || 'e' in text) text else "$text.0"
    }

    private fun stringLiteral(value: String): String = buildString {
        append('"')
        for (char in value) {
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '$' -> append("\\$")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else ->
                    if (char.isISOControl() || char == '\u2028' || char == '\u2029') {
                        append("\\u").append(char.code.toString(16).padStart(4, '0'))
                    } else {
                        append(char)
                    }
            }
        }
        append('"')
    }

    private const val POSTFIX_PRECEDENCE = 15

    private class CodeWriter {
        private val builder = StringBuilder()
        private var line = 1
        private var column = 1

        val spans = mutableListOf<SourceSpan>()
        var isComplete = true
            private set

        fun write(text: String) {
            for (char in text) {
                if (char == '\n') {
                    line++
                    column = 1
                } else {
                    column++
                }
            }
            builder.append(text)
        }

        /** Writes a placeholder for something the program does not have yet. */
        fun gap(placeholder: String) {
            isComplete = false
            write(placeholder)
        }

        fun span(source: SourceId, content: () -> Unit) {
            val startLine = line
            val startColumn = column
            content()
            spans += SourceSpan(startLine, startColumn, line, column, source)
        }

        fun text() = builder.toString()
    }
}
