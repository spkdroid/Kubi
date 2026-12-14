package kubi.language

/**
 * Checks the types, scopes and structure of a [Program].
 *
 * Holes are not reported here: whoever created a [MissingExpression] knows why it
 * is missing and has already said so.
 */
object TypeChecker {

    fun check(program: Program): List<Diagnostic> = analyze(program).second

    /** Builds the [SymbolTable] and returns every diagnostic for [program]. */
    fun analyze(program: Program): Pair<SymbolTable, List<Diagnostic>> {
        val symbols = SymbolTable.build(program)
        val checker = Checker(program, symbols)
        return symbols to checker.run()
    }

    private class Checker(
        private val program: Program,
        private val symbols: SymbolTable,
    ) {
        private val diagnostics = mutableListOf<Diagnostic>()
        private val callsByOwner = mutableMapOf<SourceId, MutableList<FunctionCall>>()
        private val libraryHandles = mutableSetOf<SourceId>()

        fun run(): List<Diagnostic> {
            val duplicateNames = program.functions.groupBy { it.name.trim() }.filter { it.value.size > 1 }
            for ((name, duplicates) in duplicateNames) {
                for (function in duplicates) {
                    error(
                        function.source,
                        DiagnosticCodes.DUPLICATE_FUNCTION,
                        "There is more than one function called “$name”. Give each function its own name.",
                        "Function name '$name' is declared ${duplicates.size} times.",
                        input = "name",
                    )
                }
            }
            for (function in program.functions) {
                checkName(function.source, function.name, "name", "function")
                val seenParameters = mutableSetOf<String>()
                for (parameter in function.parameters) {
                    checkName(parameter.parameter, parameter.name, "name", "parameter")
                    val key = parameter.name.trim()
                    if (!seenParameters.add(key)) {
                        error(
                            parameter.parameter,
                            DiagnosticCodes.DUPLICATE_PARAMETER,
                            "The function already has a parameter called “$key”.",
                            "Duplicate parameter '$key' in function '${function.name}'.",
                            input = "name",
                        )
                    }
                }
                statements(function.body, function)
                if (function.returnType != KubiType.UNIT && !definitelyReturns(function.body)) {
                    error(
                        function.source,
                        DiagnosticCodes.MISSING_RETURN,
                        "“${function.name}” must give back ${function.returnType.friendlyName} on every path.",
                        "Function '${function.name}' declares return type ${function.returnType.kotlinName} " +
                            "but its body does not return a value on every path.",
                    )
                }
            }
            statements(program.body, null)
            checkRecursion()
            return diagnostics
        }

        private fun checkName(source: SourceId, rawName: String, input: String, what: String) {
            val name = rawName.trim()
            if (name.isEmpty() || name.any { it.isISOControl() }) {
                error(
                    source,
                    DiagnosticCodes.INVALID_NAME,
                    "This $what needs a name.",
                    "Invalid $what name '$rawName'.",
                    input = input,
                )
            }
        }

        private fun statements(statements: List<Statement>, function: FunctionDeclaration?) {
            for (statement in statements) {
                when (statement) {
                    is PrintStatement -> {
                        val type = typeOf(statement.value, function)
                        if (type == KubiType.UNIT) {
                            error(
                                statement.source,
                                DiagnosticCodes.TYPE_MISMATCH,
                                "Print needs something it can show.",
                                "print cannot accept a Unit value.",
                                input = "value",
                            )
                        }
                    }
                    is VariableDeclaration -> {
                        val name = statement.name.trim()
                        checkName(statement.source, statement.name, "name", "variable")
                        if (statement.type == KubiType.UNIT) {
                            error(
                                statement.source,
                                DiagnosticCodes.TYPE_MISMATCH,
                                "A variable needs a value type, not “no value”.",
                                "Variable '${statement.name}' cannot have type Unit.",
                                input = "type",
                            )
                        }
                        if (name.isNotEmpty() && symbols.visibleSymbols(statement.source).any { it.name == name }) {
                            error(
                                statement.source,
                                DiagnosticCodes.DUPLICATE_DECLARATION,
                                "A variable called “$name” is already in use here. Pick a different name.",
                                "Declaration of '$name' shadows an existing variable or parameter.",
                                input = "name",
                            )
                        }
                        val actual = typeOf(statement.initializer, function)
                        if (actual != null && actual != statement.type) {
                            mismatch(statement.source, "initial", statement.type, actual, "Variable '${statement.name}'")
                        }
                    }
                    is Assignment -> {
                        val target = resolve(statement.source, statement.variable, statement.name)
                        val actual = typeOf(statement.value, function)
                        if (target != null && actual != null && target.type != actual) {
                            mismatch(statement.source, "value", target.type, actual, "Setting '${target.name}'")
                        }
                    }
                    is IfStatement -> {
                        requireBoolean(statement.source, "condition", typeOf(statement.condition, function), "If")
                        statements(statement.thenBranch, function)
                        statements(statement.elseBranch, function)
                    }
                    is RepeatStatement -> {
                        val countType = typeOf(statement.count, function)
                        requireType(statement.source, "count", countType, setOf(KubiType.INT), "Repeat")
                        val literal = statement.count as? IntLiteral
                        if (literal != null && literal.value < 0) {
                            diagnostics += Diagnostic(
                                code = DiagnosticCodes.NEGATIVE_REPEAT_COUNT,
                                severity = Severity.WARNING,
                                message = "A negative repeat count means the actions inside never run.",
                                detail = "repeat(${literal.value}) executes zero times.",
                                source = statement.source,
                                input = "count",
                            )
                        }
                        statements(statement.body, function)
                    }
                    is WhileStatement -> {
                        requireBoolean(statement.source, "condition", typeOf(statement.condition, function), "While")
                        statements(statement.body, function)
                    }
                    is ReturnStatement -> {
                        if (function == null) {
                            error(
                                statement.source,
                                DiagnosticCodes.RETURN_OUTSIDE_FUNCTION,
                                "Return can only be used inside a function.",
                                "A return statement is only valid inside a function body.",
                            )
                        } else {
                            val actual = typeOf(statement.value, function)
                            if (function.returnType == KubiType.UNIT) {
                                if (statement.value != null && actual != null) {
                                    error(
                                        statement.source,
                                        DiagnosticCodes.TYPE_MISMATCH,
                                        "This function gives back nothing, so Return takes no value.",
                                        "Function '${function.name}' returns Unit and cannot return a value.",
                                        input = "value",
                                    )
                                }
                            } else if (statement.value == null) {
                                error(
                                    statement.source,
                                    DiagnosticCodes.MISSING_INPUT,
                                    "Return needs ${function.returnType.friendlyName} to give back.",
                                    "Missing return value of type ${function.returnType.kotlinName} " +
                                        "in function '${function.name}'.",
                                    input = "value",
                                )
                            } else if (actual != null && actual != function.returnType) {
                                mismatch(statement.source, "value", function.returnType, actual, "Return")
                            }
                        }
                    }
                    is ExpressionStatement -> typeOf(statement.expression, function)
                    is LibraryStatement -> {
                        checkLibraryReceiver(statement.source, statement.receiverSource)
                        statement.arguments.forEach { typeOf(it, function) }
                        statements(statement.body, function)
                        if (statement.declares != null) libraryHandles += statement.source
                    }
                    is UnknownStatement -> Unit
                }
            }
        }

        private fun resolve(source: SourceId, id: SourceId, name: String): ValueSymbol? {
            val inScope = symbols.visibleSymbols(source).firstOrNull { it.id == id }
            if (inScope != null) return inScope
            val declared = symbols.variables[id]
            val parameter = program.functions.asSequence()
                .flatMap { it.parameters.asSequence() }
                .firstOrNull { it.parameter == id }
            if (declared == null && parameter == null) {
                error(
                    source,
                    DiagnosticCodes.UNKNOWN_VARIABLE,
                    "“$name” doesn't exist. It may have been removed.",
                    "No declaration with ID '$id'.",
                    input = "variable",
                )
            } else {
                error(
                    source,
                    DiagnosticCodes.VARIABLE_OUT_OF_SCOPE,
                    "“$name” can't be used here. It belongs to a different part of the program.",
                    "Symbol '$id' ('$name') is declared later or in another scope.",
                    input = "variable",
                )
            }
            return null
        }

        private fun typeOf(expression: Expression?, function: FunctionDeclaration?): KubiType? {
            if (expression == null) return null
            return when (expression) {
                is IntLiteral -> KubiType.INT
                is DoubleLiteral -> {
                    if (!expression.value.isFinite()) {
                        error(
                            expression.source,
                            DiagnosticCodes.INVALID_NUMBER,
                            "A decimal number must be finite.",
                            "Non-finite Double literal ${expression.value}.",
                            input = "value",
                        )
                        null
                    } else {
                        KubiType.DOUBLE
                    }
                }
                is BooleanLiteral -> KubiType.BOOLEAN
                is StringLiteral -> KubiType.STRING
                is MissingExpression -> null
                is VariableReference -> resolve(expression.source, expression.variable, expression.name)?.type
                is FunctionCall -> callType(expression, function)
                is UnaryExpression -> {
                    val operand = typeOf(expression.operand, function)
                    when (expression.operator) {
                        UnaryOperator.NOT -> {
                            if (requireBoolean(expression.source, "operand", operand, "Not")) KubiType.BOOLEAN else null
                        }
                        UnaryOperator.NEGATE -> {
                            if (requireType(expression.source, "operand", operand, NUMBERS, "Negate")) operand else null
                        }
                    }
                }
                is ConversionExpression -> {
                    val operand = typeOf(expression.operand, function)
                    val accepted = when (expression.kind) {
                        ConversionKind.TO_INT, ConversionKind.TO_DOUBLE -> NUMBERS
                        ConversionKind.TO_STRING -> PRINTABLE
                    }
                    if (requireType(expression.source, "operand", operand, accepted, "Convert")) {
                        expression.kind.targetType
                    } else {
                        null
                    }
                }
                is BinaryExpression -> binaryType(expression, function)
                is LibraryCall -> {
                    checkLibraryReceiver(expression.source, expression.receiverSource)
                    expression.arguments.forEach { typeOf(it, function) }
                    expression.returnType
                }
            }
        }

        private fun checkLibraryReceiver(source: SourceId, receiverSource: SourceId?) {
            if (receiverSource != null && receiverSource !in libraryHandles) {
                error(
                    source,
                    DiagnosticCodes.UNKNOWN_VARIABLE,
                    "Open a canvas before using this block.",
                    "Library receiver '$receiverSource' has not been declared in this scope.",
                    input = "canvas",
                )
            }
        }

        private fun callType(call: FunctionCall, function: FunctionDeclaration?): KubiType? {
            if (function != null) callsByOwner.getOrPut(function.function) { mutableListOf() } += call
            val target = symbols.functions[call.function]
            if (target == null) {
                error(
                    call.source,
                    DiagnosticCodes.UNKNOWN_FUNCTION,
                    "The function “${call.name}” doesn't exist. It may have been removed.",
                    "No function declaration with ID '${call.function}'.",
                    input = "function",
                )
                call.arguments.forEach { typeOf(it, function) }
                return null
            }
            val argumentTypes = call.arguments.map { typeOf(it, function) }
            if (call.arguments.size != target.parameters.size) {
                error(
                    call.source,
                    DiagnosticCodes.TYPE_MISMATCH,
                    "“${target.name}” needs ${target.parameters.size} value(s), but got ${call.arguments.size}.",
                    "Function '${target.name}' expects ${target.parameters.size} arguments, got ${call.arguments.size}.",
                    input = "arguments",
                )
                return null
            }
            var ok = true
            for ((index, parameter) in target.parameters.withIndex()) {
                val actual = argumentTypes[index]
                if (actual != null && actual != parameter.type) {
                    mismatch(call.source, parameter.parameter.value, parameter.type, actual, "Argument '${parameter.name}'")
                    ok = false
                }
            }
            return if (ok) target.returnType else null
        }

        private fun binaryType(expression: BinaryExpression, function: FunctionDeclaration?): KubiType? {
            val left = typeOf(expression.left, function)
            val right = typeOf(expression.right, function)
            val label = "Operator '${expression.operator.kotlinSymbol}'"
            return when (expression.operator) {
                BinaryOperator.ADD, BinaryOperator.SUBTRACT, BinaryOperator.MULTIPLY, BinaryOperator.DIVIDE -> {
                    val leftOk = requireType(expression.source, "left", left, NUMBERS, label)
                    val rightOk = requireType(expression.source, "right", right, NUMBERS, label)
                    if (expression.operator == BinaryOperator.DIVIDE &&
                        left == KubiType.INT && right == KubiType.INT &&
                        (expression.right as? IntLiteral)?.value == 0
                    ) {
                        error(
                            expression.right.source,
                            DiagnosticCodes.DIVISION_BY_ZERO,
                            "A whole number can't be divided by zero.",
                            "Division by zero in an Int expression.",
                            input = "right",
                        )
                    }
                    when {
                        !leftOk || !rightOk -> null
                        left != right -> {
                            mismatch(expression.source, "right", left!!, right!!, label)
                            null
                        }
                        else -> left
                    }
                }
                BinaryOperator.JOIN -> {
                    val leftOk = requireType(expression.source, "left", left, setOf(KubiType.STRING), label)
                    val rightOk = requireType(expression.source, "right", right, setOf(KubiType.STRING), label)
                    if (leftOk && rightOk) KubiType.STRING else null
                }
                BinaryOperator.LESS, BinaryOperator.LESS_EQUAL, BinaryOperator.GREATER, BinaryOperator.GREATER_EQUAL -> {
                    val leftOk = requireType(expression.source, "left", left, NUMBERS, label)
                    val rightOk = requireType(expression.source, "right", right, NUMBERS, label)
                    when {
                        !leftOk || !rightOk -> null
                        left != right -> {
                            mismatch(expression.source, "right", left!!, right!!, label)
                            null
                        }
                        else -> KubiType.BOOLEAN
                    }
                }
                BinaryOperator.EQUAL, BinaryOperator.NOT_EQUAL -> {
                    val leftOk = requireType(expression.source, "left", left, PRINTABLE, label)
                    val rightOk = requireType(expression.source, "right", right, PRINTABLE, label)
                    when {
                        !leftOk || !rightOk -> null
                        left != right -> {
                            mismatch(expression.source, "right", left!!, right!!, label)
                            null
                        }
                        else -> KubiType.BOOLEAN
                    }
                }
                BinaryOperator.AND, BinaryOperator.OR -> {
                    val leftOk = requireBoolean(expression.source, "left", left, label)
                    val rightOk = requireBoolean(expression.source, "right", right, label)
                    if (leftOk && rightOk) KubiType.BOOLEAN else null
                }
            }
        }

        private fun checkRecursion() {
            val edges = mutableMapOf<SourceId, MutableSet<SourceId>>()
            val sites = mutableMapOf<Pair<SourceId, SourceId>, MutableList<FunctionCall>>()
            for ((owner, calls) in callsByOwner) {
                val outgoing = edges.getOrPut(owner) { mutableSetOf() }
                for (call in calls) {
                    if (symbols.functions.containsKey(call.function)) {
                        outgoing += call.function
                        sites.getOrPut(owner to call.function) { mutableListOf() } += call
                    }
                }
            }

            val visited = mutableSetOf<SourceId>()
            val onStack = mutableSetOf<SourceId>()
            val stack = ArrayDeque<SourceId>()
            val reported = mutableSetOf<SourceId>()

            fun visit(id: SourceId) {
                if (id in onStack) {
                    val cycle = stack.dropWhile { it != id } + id
                    for (index in 0 until cycle.size - 1) {
                        val from = cycle[index]
                        val to = cycle[index + 1]
                        for (call in sites[from to to].orEmpty()) {
                            if (reported.add(call.source)) {
                                val names = cycle.joinToString(" -> ") { symbols.functions[it]?.name ?: it.value }
                                error(
                                    call.source,
                                    DiagnosticCodes.RECURSIVE_CALL,
                                    "“${call.name}” calls itself, which Kubi doesn't allow yet.",
                                    "Recursive call cycle: $names.",
                                    input = "function",
                                )
                            }
                        }
                    }
                    return
                }
                if (!visited.add(id)) return
                onStack += id
                stack.addLast(id)
                for (next in edges[id].orEmpty()) visit(next)
                stack.removeLast()
                onStack -= id
            }

            for (function in program.functions) visit(function.function)
        }

        private fun definitelyReturns(statements: List<Statement>): Boolean {
            for (statement in statements) {
                when (statement) {
                    is ReturnStatement -> return true
                    is IfStatement ->
                        if (statement.elseBranch.isNotEmpty() &&
                            definitelyReturns(statement.thenBranch) &&
                            definitelyReturns(statement.elseBranch)
                        ) {
                            return true
                        }
                    else -> Unit
                }
            }
            return false
        }

        private fun requireBoolean(source: SourceId, input: String, actual: KubiType?, label: String): Boolean =
            requireType(source, input, actual, setOf(KubiType.BOOLEAN), label)

        private fun requireType(
            source: SourceId,
            input: String,
            actual: KubiType?,
            expected: Set<KubiType>,
            label: String,
        ): Boolean {
            if (actual == null) return false
            if (actual in expected) return true
            val friendly = expected.joinToString(" or ") { it.friendlyName }
            error(
                source,
                DiagnosticCodes.TYPE_MISMATCH,
                "This spot needs $friendly, but it has ${actual.friendlyName}.",
                "$label expects ${expected.joinToString { it.kotlinName }} at input '$input' " +
                    "but found ${actual.kotlinName}.",
                input = input,
            )
            return false
        }

        private fun mismatch(source: SourceId, input: String, expected: KubiType, actual: KubiType, label: String) {
            error(
                source,
                DiagnosticCodes.TYPE_MISMATCH,
                "This spot needs ${expected.friendlyName}, but it has ${actual.friendlyName}.",
                "$label expects ${expected.kotlinName} at input '$input' but found ${actual.kotlinName}.",
                input = input,
            )
        }

        private fun error(
            source: SourceId,
            code: String,
            message: String,
            detail: String,
            input: String? = null,
        ) {
            diagnostics += Diagnostic(code, Severity.ERROR, message, detail, source, input)
        }

        private companion object {
            val NUMBERS = setOf(KubiType.INT, KubiType.DOUBLE)
            val PRINTABLE = setOf(KubiType.INT, KubiType.DOUBLE, KubiType.BOOLEAN, KubiType.STRING, KubiType.COLOR)
        }
    }
}
