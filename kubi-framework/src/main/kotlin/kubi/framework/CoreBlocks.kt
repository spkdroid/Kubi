package kubi.framework

import kubi.language.Assignment
import kubi.language.BinaryExpression
import kubi.language.BinaryOperator
import kubi.language.BooleanLiteral
import kubi.language.ConversionExpression
import kubi.language.ConversionKind
import kubi.language.Diagnostic
import kubi.language.DiagnosticCodes
import kubi.language.DoubleLiteral
import kubi.language.Expression
import kubi.language.FunctionCall
import kubi.language.FunctionDeclaration
import kubi.language.IfStatement
import kubi.language.IntLiteral
import kubi.language.KubiType
import kubi.language.MissingExpression
import kubi.language.Parameter
import kubi.language.PrintStatement
import kubi.language.RepeatStatement
import kubi.language.ReturnStatement
import kubi.language.Severity
import kubi.language.Statement
import kubi.language.StringLiteral
import kubi.language.UnaryExpression
import kubi.language.UnaryOperator
import kubi.language.VariableDeclaration
import kubi.language.VariableReference
import kubi.language.WhileStatement

/** The blocks that ship with Kubi. */
object CoreBlocks {
    const val LIBRARY_ID = "kubi.core"

    private val PRINTABLE = setOf(KubiType.INT, KubiType.DOUBLE, KubiType.BOOLEAN, KubiType.STRING)
    private val NUMBERS = setOf(KubiType.INT, KubiType.DOUBLE)
    private val VALUE_TYPES = listOf(
        PropertyChoice("INT", "whole number"),
        PropertyChoice("DOUBLE", "decimal number"),
        PropertyChoice("BOOLEAN", "true or false"),
        PropertyChoice("STRING", "text"),
    )
    private val RETURN_TYPES = listOf(PropertyChoice("Unit", "nothing")) + VALUE_TYPES

    private fun Block.property(name: String, fallback: String = ""): String =
        properties[name]?.trim()?.ifEmpty { fallback } ?: fallback

    private fun Block.typeProperty(name: String, fallback: KubiType = KubiType.INT): KubiType =
        properties[name]?.let { runCatching { KubiType.valueOf(it) }.getOrNull() } ?: fallback

    private fun unknownVariableChoices(block: Block, context: BlockContext): List<PropertyChoice> {
        val visible = context.symbols.visibleSymbols(block.id)
            .map { PropertyChoice(it.id.value, it.name) }
        val current = block.properties["variable"].orEmpty()
        if (current.isNotEmpty() && visible.none { it.value == current }) {
            val declaration = context.find(BlockId(current))
            val name = declaration?.property("name", "unknown") ?: "unknown"
            return visible + PropertyChoice(current, "$name (not in scope)")
        }
        return visible
    }

    private fun numericMismatch(parent: Block, child: Block, place: Place, context: BlockContext): PlacementResult? {
        if (place !is Place.Input) return null
        val otherSlot = if (place.name == "left") "right" else "left"
        val otherType = context.outputTypeOf(parent.inputs[otherSlot]) ?: return null
        val myType = context.outputTypeOf(child) ?: return null
        if (myType == otherType) return null
        return PlacementResult.Rejected(
            "Use two whole numbers or two decimals. Add a conversion block such as To decimal first.",
            "Operator '${parent.kind}' cannot mix ${myType.kotlinName} and ${otherType.kotlinName}.",
        )
    }

    // ---- Actions -------------------------------------------------------------

    object Print : StatementBlock {
        override val kind = "$LIBRARY_ID:print"
        override val label = "Print"
        override val category = BlockCategory.TEXT
        override val help = "Shows a value in the Output panel, on its own line."
        override val inputs = listOf(
            InputSpec("value", "value", PRINTABLE, "Print needs something to show."),
        )

        override fun toStatement(block: Block, context: TranslationContext): Statement =
            PrintStatement(context.expression(block, "value"), block.id)
    }

    // ---- Literals ------------------------------------------------------------

    object Number : ValueBlock {
        override val kind = "$LIBRARY_ID:int"
        override val label = "Number"
        override val category = BlockCategory.VALUES
        override val help = "A whole number, such as 10, 0 or -3."
        override val outputType = KubiType.INT
        override val showsLabel = false
        override val properties = listOf(
            PropertySpec("value", "Value", PropertyKind.WHOLE_NUMBER, defaultValue = "0"),
        )

        private fun parse(block: Block): Int? = block.properties["value"]?.trim()?.toIntOrNull()

        override fun validate(block: Block): List<Diagnostic> {
            if (parse(block) != null) return emptyList()
            val text = block.properties["value"]?.trim().orEmpty()
            val tooBig = text.matches(Regex("[+-]?\\d+"))
            val message = when {
                text.isEmpty() -> "This number block needs a value."
                tooBig -> "This number is too big. Whole numbers go from ${Int.MIN_VALUE} to ${Int.MAX_VALUE}."
                else -> "“$text” isn't a whole number. Try something like 10 or -3."
            }
            return listOf(
                Diagnostic(
                    code = DiagnosticCodes.INVALID_NUMBER,
                    severity = Severity.ERROR,
                    message = message,
                    detail = "Property 'value' is not a valid Int literal: '$text'.",
                    source = block.id,
                    input = "value",
                ),
            )
        }

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            parse(block)?.let { IntLiteral(it, block.id) } ?: MissingExpression(block.id)
    }

    object Decimal : ValueBlock {
        override val kind = "$LIBRARY_ID:double"
        override val label = "Decimal"
        override val category = BlockCategory.VALUES
        override val help = "A decimal number, such as 1.5, 0.0 or -2.25."
        override val outputType = KubiType.DOUBLE
        override val showsLabel = false
        override val properties = listOf(
            PropertySpec("value", "Value", PropertyKind.DECIMAL_NUMBER, defaultValue = "0.0"),
        )

        private fun parse(block: Block): Double? =
            block.properties["value"]?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() }

        override fun validate(block: Block): List<Diagnostic> {
            if (parse(block) != null) return emptyList()
            val text = block.properties["value"]?.trim().orEmpty()
            val message = when {
                text.isEmpty() -> "This decimal block needs a value."
                text.equals("NaN", true) || text.contains("inf", true) ->
                    "A decimal block needs a finite number, not $text."
                else -> "“$text” isn't a decimal number. Try something like 1.5 or -0.25."
            }
            return listOf(
                Diagnostic(
                    code = DiagnosticCodes.INVALID_NUMBER,
                    severity = Severity.ERROR,
                    message = message,
                    detail = "Property 'value' is not a finite Double literal: '$text'.",
                    source = block.id,
                    input = "value",
                ),
            )
        }

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            parse(block)?.let { DoubleLiteral(it, block.id) } ?: MissingExpression(block.id)
    }

    object TrueFalse : ValueBlock {
        override val kind = "$LIBRARY_ID:boolean"
        override val label = "True / false"
        override val category = BlockCategory.LOGIC
        override val help = "A true or false value."
        override val outputType = KubiType.BOOLEAN
        override val showsLabel = false
        override val properties = listOf(
            PropertySpec(
                "value",
                "Value",
                PropertyKind.CHOICE,
                defaultValue = "true",
                choices = listOf(PropertyChoice("true", "true"), PropertyChoice("false", "false")),
            ),
        )

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            BooleanLiteral(block.properties["value"] != "false", block.id)
    }

    object Text : ValueBlock {
        override val kind = "$LIBRARY_ID:string"
        override val label = "Text"
        override val category = BlockCategory.TEXT
        override val help = "Words or characters, such as \"Hello!\"."
        override val outputType = KubiType.STRING
        override val showsLabel = false
        override val properties = listOf(
            PropertySpec("value", "Text", PropertyKind.TEXT, defaultValue = "Hello"),
        )

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            StringLiteral(block.properties["value"].orEmpty(), block.id)
    }

    // ---- Math ----------------------------------------------------------------

    abstract class NumericBinary(
        name: String,
        label: String,
        help: String,
        private val op: BinaryOperator,
        private val symbol: String,
        private val operand: String,
    ) : ValueBlock {
        override val kind = "$LIBRARY_ID:$name"
        override val label = label
        override val category = BlockCategory.MATH
        override val help = help
        override val outputType = KubiType.INT
        override val inputs = listOf(
            InputSpec("left", "first", NUMBERS, "$label needs a first $operand."),
            InputSpec("right", "second", NUMBERS, "$label needs a second $operand."),
        )

        override fun outputTypeIn(block: Block, context: BlockContext): KubiType =
            if (context.outputTypeOf(block.inputs["left"]) == KubiType.DOUBLE ||
                context.outputTypeOf(block.inputs["right"]) == KubiType.DOUBLE
            ) {
                KubiType.DOUBLE
            } else {
                KubiType.INT
            }

        override fun checkChildPlacement(parent: Block, child: Block, place: Place, context: BlockContext): PlacementResult? =
            numericMismatch(parent, child, place, context)

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            BinaryExpression(op, context.expression(block, "left"), context.expression(block, "right"), block.id)

        override fun toString(): String = "$label ($symbol)"
    }

    object Add : NumericBinary("add", "Add", "Adds two whole numbers or two decimals.", BinaryOperator.ADD, "+", "number")
    object Subtract :
        NumericBinary("subtract", "Subtract", "Subtracts the second number from the first.", BinaryOperator.SUBTRACT, "−", "number")

    object Multiply :
        NumericBinary("multiply", "Multiply", "Multiplies two numbers.", BinaryOperator.MULTIPLY, "×", "number")

    object Divide :
        NumericBinary(
            "divide",
            "Divide",
            "Divides the first number by the second. Whole numbers drop the fraction.",
            BinaryOperator.DIVIDE,
            "÷",
            "number",
        )

    object Compare : ValueBlock {
        override val kind = "$LIBRARY_ID:compare"
        override val label = "Compare"
        override val category = BlockCategory.MATH
        override val help = "Checks whether one number is less than, at most, greater than or at least another."
        override val outputType = KubiType.BOOLEAN
        override val properties = listOf(
            PropertySpec(
                "operator",
                "Comparison",
                PropertyKind.CHOICE,
                defaultValue = "LESS",
                choices = listOf(
                    PropertyChoice("LESS", "<"),
                    PropertyChoice("LESS_EQUAL", "≤"),
                    PropertyChoice("GREATER", ">"),
                    PropertyChoice("GREATER_EQUAL", "≥"),
                ),
            ),
        )
        override val inputs = listOf(
            InputSpec("left", "first", NUMBERS, "Compare needs a first number."),
            InputSpec("right", "second", NUMBERS, "Compare needs a second number."),
        )

        override fun checkChildPlacement(parent: Block, child: Block, place: Place, context: BlockContext): PlacementResult? =
            numericMismatch(parent, child, place, context)

        override fun toExpression(block: Block, context: TranslationContext): Expression {
            val op = when (block.properties["operator"]) {
                "LESS_EQUAL" -> BinaryOperator.LESS_EQUAL
                "GREATER" -> BinaryOperator.GREATER
                "GREATER_EQUAL" -> BinaryOperator.GREATER_EQUAL
                else -> BinaryOperator.LESS
            }
            return BinaryExpression(op, context.expression(block, "left"), context.expression(block, "right"), block.id)
        }
    }

    object Equals : ValueBlock {
        override val kind = "$LIBRARY_ID:equals"
        override val label = "Equals"
        override val category = BlockCategory.LOGIC
        override val help = "Checks whether two values of the same type are equal or not equal."
        override val outputType = KubiType.BOOLEAN
        override val properties = listOf(
            PropertySpec(
                "operator",
                "Comparison",
                PropertyKind.CHOICE,
                defaultValue = "EQUAL",
                choices = listOf(PropertyChoice("EQUAL", "="), PropertyChoice("NOT_EQUAL", "≠")),
            ),
        )
        override val inputs = listOf(
            InputSpec("left", "first", PRINTABLE, "Equals needs a first value."),
            InputSpec("right", "second", PRINTABLE, "Equals needs a second value."),
        )

        override fun checkChildPlacement(parent: Block, child: Block, place: Place, context: BlockContext): PlacementResult? {
            if (place !is Place.Input) return null
            val otherSlot = if (place.name == "left") "right" else "left"
            val otherType = context.outputTypeOf(parent.inputs[otherSlot]) ?: return null
            val myType = context.outputTypeOf(child) ?: return null
            if (myType == otherType) return null
            return PlacementResult.Rejected(
                "Equals compares two values of the same type.",
                "Cannot compare ${myType.kotlinName} with ${otherType.kotlinName}.",
            )
        }

        override fun toExpression(block: Block, context: TranslationContext): Expression {
            val op = if (block.properties["operator"] == "NOT_EQUAL") BinaryOperator.NOT_EQUAL else BinaryOperator.EQUAL
            return BinaryExpression(op, context.expression(block, "left"), context.expression(block, "right"), block.id)
        }
    }

    object ToDecimal : ValueBlock {
        override val kind = "$LIBRARY_ID:to-double"
        override val label = "To decimal"
        override val category = BlockCategory.MATH
        override val help = "Turns a whole number or decimal into a decimal number."
        override val outputType = KubiType.DOUBLE
        override val inputs = listOf(
            InputSpec("operand", "number", NUMBERS, "To decimal needs a number."),
        )

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            ConversionExpression(ConversionKind.TO_DOUBLE, context.expression(block, "operand"), block.id)
    }

    object ToWhole : ValueBlock {
        override val kind = "$LIBRARY_ID:to-int"
        override val label = "To whole number"
        override val category = BlockCategory.MATH
        override val help = "Turns a decimal into a whole number, dropping the fraction."
        override val outputType = KubiType.INT
        override val inputs = listOf(
            InputSpec("operand", "number", NUMBERS, "To whole number needs a number."),
        )

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            ConversionExpression(ConversionKind.TO_INT, context.expression(block, "operand"), block.id)
    }

    // ---- Text and logic ------------------------------------------------------

    object Join : ValueBlock {
        override val kind = "$LIBRARY_ID:join"
        override val label = "Join text"
        override val category = BlockCategory.TEXT
        override val help = "Puts two pieces of text together. Use To text first for numbers."
        override val outputType = KubiType.STRING
        override val inputs = listOf(
            InputSpec("left", "first", setOf(KubiType.STRING), "Join text needs a first piece of text."),
            InputSpec("right", "second", setOf(KubiType.STRING), "Join text needs a second piece of text."),
        )

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            BinaryExpression(BinaryOperator.JOIN, context.expression(block, "left"), context.expression(block, "right"), block.id)
    }

    object ToText : ValueBlock {
        override val kind = "$LIBRARY_ID:to-string"
        override val label = "To text"
        override val category = BlockCategory.TEXT
        override val help = "Turns a number or true/false value into text."
        override val outputType = KubiType.STRING
        override val inputs = listOf(
            InputSpec("operand", "value", PRINTABLE, "To text needs a value."),
        )

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            ConversionExpression(ConversionKind.TO_STRING, context.expression(block, "operand"), block.id)
    }

    object And : ValueBlock {
        override val kind = "$LIBRARY_ID:and"
        override val label = "And"
        override val category = BlockCategory.LOGIC
        override val help = "True when both values are true."
        override val outputType = KubiType.BOOLEAN
        override val inputs = listOf(
            InputSpec("left", "first", setOf(KubiType.BOOLEAN), "And needs a first true/false value."),
            InputSpec("right", "second", setOf(KubiType.BOOLEAN), "And needs a second true/false value."),
        )

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            BinaryExpression(BinaryOperator.AND, context.expression(block, "left"), context.expression(block, "right"), block.id)
    }

    object Or : ValueBlock {
        override val kind = "$LIBRARY_ID:or"
        override val label = "Or"
        override val category = BlockCategory.LOGIC
        override val help = "True when at least one of the two values is true."
        override val outputType = KubiType.BOOLEAN
        override val inputs = listOf(
            InputSpec("left", "first", setOf(KubiType.BOOLEAN), "Or needs a first true/false value."),
            InputSpec("right", "second", setOf(KubiType.BOOLEAN), "Or needs a second true/false value."),
        )

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            BinaryExpression(BinaryOperator.OR, context.expression(block, "left"), context.expression(block, "right"), block.id)
    }

    object Not : ValueBlock {
        override val kind = "$LIBRARY_ID:not"
        override val label = "Not"
        override val category = BlockCategory.LOGIC
        override val help = "Flips true to false, and false to true."
        override val outputType = KubiType.BOOLEAN
        override val inputs = listOf(
            InputSpec("operand", "value", setOf(KubiType.BOOLEAN), "Not needs a true/false value."),
        )

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            UnaryExpression(UnaryOperator.NOT, context.expression(block, "operand"), block.id)
    }

    // ---- Variables -----------------------------------------------------------

    object Declare : StatementBlock, TypedSymbolBlock {
        override val kind = "$LIBRARY_ID:declare"
        override val label = "Declare variable"
        override val category = BlockCategory.VARIABLES
        override val help = "Creates a variable with a name, a type and a starting value."
        override val properties = listOf(
            PropertySpec("name", "Name", PropertyKind.TEXT, defaultValue = "score"),
            PropertySpec("type", "Type", PropertyKind.CHOICE, defaultValue = "INT", choices = VALUE_TYPES),
        )

        override fun declaredType(block: Block): KubiType = block.typeProperty("type")

        override fun inputsIn(block: Block, context: BlockContext): List<InputSpec> {
            val type = declaredType(block)
            return listOf(InputSpec("initial", "value", setOf(type), "Give ${block.property("name", "the variable")} a starting value."))
        }

        override fun toStatement(block: Block, context: TranslationContext): Statement =
            VariableDeclaration(block.id, block.property("name"), declaredType(block), context.expression(block, "initial"), block.id)
    }

    object Read : ValueBlock {
        override val kind = "$LIBRARY_ID:read"
        override val label = "Get"
        override val category = BlockCategory.VARIABLES
        override val help = "Reads the current value of a variable."
        override val outputType = KubiType.INT
        override val properties = listOf(
            PropertySpec("variable", "Variable", PropertyKind.VARIABLE),
        )

        override fun outputTypeIn(block: Block, context: BlockContext): KubiType =
            block.properties["variable"]?.let { context.variableTypes[BlockId(it)] } ?: KubiType.INT

        override fun choicesFor(block: Block, property: PropertySpec, context: BlockContext): List<PropertyChoice> =
            unknownVariableChoices(block, context)

        override fun toExpression(block: Block, context: TranslationContext): Expression {
            val id = block.properties["variable"].orEmpty()
            val name = context.blockContext.symbols.variables[BlockId(id)]?.name
                ?: context.blockContext.find(BlockId(id))?.property("name", "unknown")
                ?: "unknown"
            return VariableReference(BlockId(id), name, block.id)
        }
    }

    object Set : StatementBlock {
        override val kind = "$LIBRARY_ID:set"
        override val label = "Set variable"
        override val category = BlockCategory.VARIABLES
        override val help = "Changes a variable to a new value of the same type."
        override val properties = listOf(
            PropertySpec("variable", "Variable", PropertyKind.VARIABLE),
        )

        override fun choicesFor(block: Block, property: PropertySpec, context: BlockContext): List<PropertyChoice> =
            unknownVariableChoices(block, context)

        override fun inputsIn(block: Block, context: BlockContext): List<InputSpec> {
            val type = block.properties["variable"]?.let { context.variableTypes[BlockId(it)] }
            return listOf(
                InputSpec("value", "value", type?.let { setOf(it) } ?: PRINTABLE, "Set needs a new value."),
            )
        }

        override fun toStatement(block: Block, context: TranslationContext): Statement {
            val id = block.properties["variable"].orEmpty()
            val name = context.blockContext.symbols.variables[BlockId(id)]?.name
                ?: context.blockContext.find(BlockId(id))?.property("name", "unknown")
                ?: "unknown"
            return Assignment(BlockId(id), name, context.expression(block, "value"), block.id)
        }
    }

    // ---- Branches and loops --------------------------------------------------

    object IfElse : StatementBlock {
        const val CONDITION = "condition"
        const val THEN = "then"
        const val ELSE = "else"

        override val kind = "$LIBRARY_ID:if"
        override val label = "If / otherwise"
        override val category = BlockCategory.LOGIC
        override val help = "Runs the first group of actions when the condition is true, otherwise the second."
        override val inputs = listOf(
            InputSpec(CONDITION, "condition", setOf(KubiType.BOOLEAN), "If needs a true/false condition."),
        )
        override val regions = listOf(
            RegionSpec(THEN, "then"),
            RegionSpec(ELSE, "otherwise"),
        )

        override fun toStatement(block: Block, context: TranslationContext): Statement =
            IfStatement(
                context.expression(block, CONDITION),
                context.statements(block, THEN),
                context.statements(block, ELSE),
                block.id,
            )
    }

    object Repeat : StatementBlock {
        const val COUNT = "count"
        const val BODY = "body"

        override val kind = "$LIBRARY_ID:repeat"
        override val label = "Repeat"
        override val category = BlockCategory.LOOPS
        override val help = "Runs the actions inside a fixed number of times. Zero or less runs them zero times."
        override val inputs = listOf(
            InputSpec(COUNT, "times", setOf(KubiType.INT), "Repeat needs a whole number of times."),
        )
        override val regions = listOf(RegionSpec(BODY, "do"))

        override fun toStatement(block: Block, context: TranslationContext): Statement =
            RepeatStatement(context.expression(block, COUNT), context.statements(block, BODY), block.id)
    }

    object While : StatementBlock {
        const val CONDITION = "condition"
        const val BODY = "body"

        override val kind = "$LIBRARY_ID:while"
        override val label = "While"
        override val category = BlockCategory.LOOPS
        override val help = "Runs the actions inside again and again while the condition is true."
        override val inputs = listOf(
            InputSpec(CONDITION, "while", setOf(KubiType.BOOLEAN), "While needs a true/false condition."),
        )
        override val regions = listOf(RegionSpec(BODY, "do"))

        override fun toStatement(block: Block, context: TranslationContext): Statement =
            WhileStatement(context.expression(block, CONDITION), context.statements(block, BODY), block.id)
    }

    // ---- Functions -----------------------------------------------------------

    object Function : FunctionBlock {
        const val NAME = "name"
        const val RETURN_TYPE = "returnType"
        const val PARAMETERS = "parameters"
        const val BODY = "body"

        override val kind = "$LIBRARY_ID:function"
        override val label = "Function"
        override val category = BlockCategory.FUNCTIONS
        override val help = "Defines a reusable function with parameters and a return value."
        override val properties = listOf(
            PropertySpec(NAME, "Name", PropertyKind.TEXT, defaultValue = "myFunction"),
            PropertySpec(RETURN_TYPE, "Gives back", PropertyKind.CHOICE, defaultValue = "Unit", choices = RETURN_TYPES),
        )
        override val regions = listOf(
            RegionSpec(PARAMETERS, "parameters", RegionContent.PARAMETERS),
            RegionSpec(BODY, "do"),
        )

        override fun returnTypeOf(block: Block): KubiType = block.typeProperty(RETURN_TYPE, KubiType.UNIT)

        override fun toFunction(block: Block, context: TranslationContext): FunctionDeclaration =
            FunctionDeclaration(
                function = block.id,
                name = block.property(NAME),
                parameters = context.parameters(block, PARAMETERS),
                returnType = returnTypeOf(block),
                body = context.statements(block, BODY),
                source = block.id,
            )
    }

    object Parameter : ParameterBlock {
        override val kind = "$LIBRARY_ID:parameter"
        override val label = "Parameter"
        override val category = BlockCategory.FUNCTIONS
        override val help = "A named input to the function."
        override val properties = listOf(
            PropertySpec("name", "Name", PropertyKind.TEXT, defaultValue = "value"),
            PropertySpec("type", "Type", PropertyKind.CHOICE, defaultValue = "INT", choices = VALUE_TYPES),
        )

        override fun declaredType(block: Block): KubiType = block.typeProperty("type")

        override fun toParameter(block: Block, context: TranslationContext): kubi.language.Parameter =
            kubi.language.Parameter(block.id, block.property("name"), declaredType(block))
    }

    object Return : StatementBlock {
        const val VALUE = "value"

        override val kind = "$LIBRARY_ID:return"
        override val label = "Return"
        override val category = BlockCategory.FUNCTIONS
        override val help = "Gives a value back from the function and ends it."

        override fun inputsIn(block: Block, context: BlockContext): List<InputSpec> {
            val type = context.enclosingFunction(block.id)?.let { context.functionReturnTypes[it.id] } ?: KubiType.UNIT
            if (type == KubiType.UNIT) return emptyList()
            return listOf(InputSpec(VALUE, "value", setOf(type), "Return needs ${type.friendlyName}."))
        }

        override fun checkPlacement(block: Block, place: Place, context: BlockContext): PlacementResult? {
            if (place !is Place.Sequence) return null
            val insideFunction = (listOf(place.parent) + context.document.ancestorsOf(place.parent))
                .any { id -> context.find(id)?.let { context.registry.find(it.kind) is FunctionBlock } == true }
            return if (insideFunction) null else PlacementResult.Rejected(
                "Return can only go inside a function.",
                "Return blocks are only valid in a function body.",
            )
        }

        override fun toStatement(block: Block, context: TranslationContext): Statement {
            val type = context.blockContext.enclosingFunction(block.id)
                ?.let { context.blockContext.functionReturnTypes[it.id] } ?: KubiType.UNIT
            val value = if (type == KubiType.UNIT) context.optionalExpression(block, VALUE) else context.expression(block, VALUE)
            return ReturnStatement(value, block.id)
        }
    }

    object Call : ValueBlock {
        const val FUNCTION = "function"

        override val kind = "$LIBRARY_ID:call"
        override val label = "Call"
        override val category = BlockCategory.FUNCTIONS
        override val help = "Runs a function and uses the value it gives back."
        override val outputType = KubiType.UNIT
        override val properties = listOf(
            PropertySpec(FUNCTION, "Function", PropertyKind.FUNCTION),
        )

        private fun functionBlock(block: Block, context: BlockContext): Block? =
            block.properties[FUNCTION]?.takeIf { it.isNotBlank() }?.let { context.find(BlockId(it)) }

        override fun outputTypeIn(block: Block, context: BlockContext): KubiType =
            block.properties[FUNCTION]?.let { context.functionReturnTypes[BlockId(it)] } ?: KubiType.UNIT

        override fun choicesFor(block: Block, property: PropertySpec, context: BlockContext): List<PropertyChoice> {
            val functions = context.document.program.regions[ProgramBlock.FUNCTIONS].orEmpty()
                .map { PropertyChoice(it.id.value, it.property(Function.NAME, "function")) }
            val current = block.properties[FUNCTION].orEmpty()
            if (current.isNotEmpty() && functions.none { it.value == current }) {
                return functions + PropertyChoice(current, "missing function")
            }
            return functions
        }

        override fun inputsIn(block: Block, context: BlockContext): List<InputSpec> {
            val target = functionBlock(block, context) ?: return emptyList()
            val functionName = target.property(Function.NAME, "Function")
            return target.regions[Function.PARAMETERS].orEmpty().map { parameter ->
                val type = context.variableTypes[parameter.id] ?: KubiType.INT
                val name = parameter.property("name", "value")
                InputSpec(parameter.id.value, name, setOf(type), "$functionName needs $name.")
            }
        }

        override fun toExpression(block: Block, context: TranslationContext): Expression {
            val id = block.properties[FUNCTION].orEmpty()
            val target = functionBlock(block, context.blockContext)
            val name = target?.property(Function.NAME, "unknown") ?: "unknown"
            val arguments = target?.regions?.get(Function.PARAMETERS).orEmpty()
                .map { context.expression(block, it.id.value) }
            return FunctionCall(BlockId(id), name, arguments, outputTypeIn(block, context.blockContext), block.id)
        }
    }

    val library = BlockLibrary(
        id = LIBRARY_ID,
        version = 1,
        name = "Kubi basics",
        blocks = listOf(
            ProgramBlock,
            Print,
            Number, Decimal, TrueFalse, Text,
            Add, Subtract, Multiply, Divide, Compare, Equals, ToDecimal, ToWhole,
            Join, ToText,
            And, Or, Not,
            Declare, Read, Set,
            IfElse, Repeat, While,
            Function, Parameter, Return, Call,
        ),
    )
}
