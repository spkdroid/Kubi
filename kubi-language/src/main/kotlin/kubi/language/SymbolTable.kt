package kubi.language

/** A variable or parameter that can be read in an expression. */
data class ValueSymbol(val id: SourceId, val name: String, val type: KubiType)

/**
 * Declarations, mutations and visibility for a [Program].
 *
 * A declaration is visible only after the statement that declares it, inside the
 * sequence that contains it and that sequence's nested blocks. Functions see only
 * their own parameters and local variables.
 */
class SymbolTable internal constructor(
    val variables: Map<SourceId, VariableDeclaration>,
    val functions: Map<SourceId, FunctionDeclaration>,
    val mutatedVariables: Set<SourceId>,
    private val visibleAt: Map<SourceId, List<ValueSymbol>>,
) {
    fun visibleSymbols(node: SourceId): List<ValueSymbol> = visibleAt[node].orEmpty()

    fun isMutated(variable: SourceId): Boolean = variable in mutatedVariables

    companion object {
        fun build(program: Program): SymbolTable {
            val variables = LinkedHashMap<SourceId, VariableDeclaration>()
            val mutated = LinkedHashSet<SourceId>()
            val visibleAt = HashMap<SourceId, List<ValueSymbol>>()

            fun record(node: Node, scope: Scope) {
                visibleAt[node.source] = scope.snapshot()
            }

            fun expression(expression: Expression, scope: Scope) {
                record(expression, scope)
                when (expression) {
                    is IntLiteral, is DoubleLiteral, is BooleanLiteral, is StringLiteral, is MissingExpression -> Unit
                    is BinaryExpression -> {
                        expression(expression.left, scope)
                        expression(expression.right, scope)
                    }
                    is UnaryExpression -> expression(expression.operand, scope)
                    is ConversionExpression -> expression(expression.operand, scope)
                    is VariableReference -> Unit
                    is FunctionCall -> expression.arguments.forEach { expression(it, scope) }
                    is LibraryCall -> expression.arguments.forEach { expression(it, scope) }
                }
            }

            fun statements(statements: List<Statement>, parent: Scope?) {
                val scope = Scope(parent)
                for (statement in statements) {
                    record(statement, scope)
                    when (statement) {
                        is PrintStatement -> expression(statement.value, scope)
                        is VariableDeclaration -> {
                            expression(statement.initializer, scope)
                            variables[statement.variable] = statement
                            scope.declare(ValueSymbol(statement.variable, statement.name, statement.type))
                        }
                        is Assignment -> {
                            expression(statement.value, scope)
                            mutated += statement.variable
                        }
                        is IfStatement -> {
                            expression(statement.condition, scope)
                            statements(statement.thenBranch, scope)
                            statements(statement.elseBranch, scope)
                        }
                        is RepeatStatement -> {
                            expression(statement.count, scope)
                            statements(statement.body, scope)
                        }
                        is WhileStatement -> {
                            expression(statement.condition, scope)
                            statements(statement.body, scope)
                        }
                        is ReturnStatement -> statement.value?.let { expression(it, scope) }
                        is ExpressionStatement -> expression(statement.expression, scope)
                        is LibraryStatement -> {
                            statement.arguments.forEach { expression(it, scope) }
                            statements(statement.body, scope)
                        }
                        is UnknownStatement -> Unit
                    }
                }
            }

            statements(program.body, null)
            for (function in program.functions) {
                record(function, Scope(null))
                val scope = Scope(null)
                for (parameter in function.parameters) {
                    visibleAt[parameter.parameter] = scope.snapshot()
                    scope.declare(ValueSymbol(parameter.parameter, parameter.name, parameter.type))
                }
                statements(function.body, scope)
            }

            return SymbolTable(variables, program.functions.associateBy { it.function }, mutated, visibleAt)
        }

        private class Scope(private val parent: Scope?) {
            private val names = LinkedHashMap<String, ValueSymbol>()

            fun declare(symbol: ValueSymbol) {
                names[symbol.name] = symbol
            }

            fun snapshot(): List<ValueSymbol> = parent?.snapshot().orEmpty() + names.values
        }
    }
}
