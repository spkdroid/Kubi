package kubi.framework

import kubi.language.Diagnostic
import kubi.language.DiagnosticCodes
import kubi.language.Expression
import kubi.language.ExpressionStatement
import kubi.language.FunctionDeclaration
import kubi.language.KubiType
import kubi.language.MissingExpression
import kubi.language.Parameter
import kubi.language.Program
import kubi.language.Severity
import kubi.language.Statement
import kubi.language.SymbolTable
import kubi.language.TypeChecker
import kubi.language.UnknownStatement

/** A document's meaning, and everything about it that needs attention. */
data class Analysis(
    val program: Program,
    val diagnostics: List<Diagnostic>,
    val symbols: SymbolTable = SymbolTable.build(program),
) {
    /** True when the program may be built and run. */
    val canBuild: Boolean get() = diagnostics.none { it.severity == Severity.ERROR }
}

/** Translates a visual document into the language model and validates it. Needs no UI. */
class Analyzer(private val registry: BlockRegistry) {

    fun analyze(document: KubiDocument): Analysis {
        val program = Program(
            body = emptyList(),
            source = document.program.id,
        )
        val context = BlockContext(document, registry, SymbolTable.build(program))
        val translation = Translation(context)
        val root = document.program
        translation.checkDefinition(root, ProgramBlock)
        val body = translation.statements(root, ProgramBlock.BODY)
        val functions = translation.functions(root, ProgramBlock.FUNCTIONS)
        val translated = program.copy(body = body, functions = functions)
        val (symbols, typeDiagnostics) = TypeChecker.analyze(translated)
        val diagnostics = translation.diagnostics + typeDiagnostics
        if (body.isEmpty() && functions.isEmpty()) {
            return Analysis(
                translated,
                diagnostics + Diagnostic(
                    code = DiagnosticCodes.EMPTY_PROGRAM,
                    severity = Severity.WARNING,
                    message = "Your program doesn't do anything yet. Add an action, such as Print.",
                    detail = "The program body has no statements.",
                    source = root.id,
                ),
                symbols,
            )
        }
        return Analysis(translated, diagnostics, symbols)
    }

    private inner class Translation(override val blockContext: BlockContext) : TranslationContext {
        val diagnostics = mutableListOf<Diagnostic>()

        override fun expression(block: Block, input: String): Expression {
            val child = block.inputs[input]
            val spec = inputSpec(block, input)
            if (child == null) {
                if (spec != null) {
                    diagnostics += error(
                        block,
                        DiagnosticCodes.MISSING_INPUT,
                        message = spec.missingMessage,
                        detail = "Missing required expression at input '$input'.",
                        input = input,
                    )
                }
                return MissingExpression(block.id)
            }
            val definition = registry.find(child.kind)
            if (definition == null) {
                reportUnknown(child)
                return MissingExpression(child.id)
            }
            if (definition !is ValueBlock) {
                diagnostics += error(
                    child,
                    DiagnosticCodes.MISPLACED_BLOCK,
                    message = "${definition.label} is an action, so it can't be used as a value.",
                    detail = "Block kind '${child.kind}' does not produce a value.",
                )
                return MissingExpression(child.id)
            }
            val actualType = definition.outputTypeIn(child, blockContext)
            if (spec != null && actualType !in spec.accepts) {
                diagnostics += error(
                    block,
                    DiagnosticCodes.TYPE_MISMATCH,
                    message = "${registry.find(block.kind)?.label} can't use ${actualType.friendlyName} here.",
                    detail = "Input '$input' does not accept ${actualType.kotlinName}.",
                    input = input,
                )
                return MissingExpression(child.id)
            }
            if (!checkDefinition(child, definition)) return MissingExpression(child.id)
            return definition.toExpression(child, this)
        }

        override fun optionalExpression(block: Block, input: String): Expression? =
            if (block.inputs[input] == null) null else expression(block, input)

        override fun statements(block: Block, region: String): List<Statement> {
            checkRegion(block, region, RegionContent.STATEMENTS)
            return block.regions[region].orEmpty().map { child ->
                when (val definition = registry.find(child.kind)) {
                    null -> {
                        reportUnknown(child)
                        UnknownStatement(child.id)
                    }
                    is ValueBlock -> {
                        if (definition.outputTypeIn(child, blockContext) == KubiType.UNIT) {
                            if (checkDefinition(child, definition)) {
                                ExpressionStatement(definition.toExpression(child, this), child.id)
                            } else {
                                UnknownStatement(child.id)
                            }
                        } else {
                            diagnostics += error(
                                child,
                                DiagnosticCodes.MISPLACED_BLOCK,
                                message = "${definition.label} is a value. It goes into a slot of an action, such as Print.",
                                detail = "Block kind '${child.kind}' produces ${definition.outputTypeIn(child, blockContext).kotlinName}, not Unit.",
                            )
                            UnknownStatement(child.id)
                        }
                    }
                    !is StatementBlock -> {
                        diagnostics += error(
                            child,
                            DiagnosticCodes.MISPLACED_BLOCK,
                            message = "${definition.label} can't be used as an action.",
                            detail = "Block kind '${child.kind}' is not a statement.",
                        )
                        UnknownStatement(child.id)
                    }
                    else ->
                        if (checkDefinition(child, definition)) definition.toStatement(child, this)
                        else UnknownStatement(child.id)
                }
            }
        }

        override fun functions(block: Block, region: String): List<FunctionDeclaration> {
            checkRegion(block, region, RegionContent.FUNCTIONS)
            return block.regions[region].orEmpty().mapNotNull { child ->
                when (val definition = registry.find(child.kind)) {
                    null -> {
                        reportUnknown(child)
                        null
                    }
                    !is FunctionBlock -> {
                        diagnostics += error(
                            child,
                            DiagnosticCodes.MISPLACED_BLOCK,
                            message = "${definition.label} can't be used as a function.",
                            detail = "Block kind '${child.kind}' is not a function definition.",
                        )
                        null
                    }
                    else -> if (checkDefinition(child, definition)) definition.toFunction(child, this) else null
                }
            }
        }

        override fun parameters(block: Block, region: String): List<Parameter> {
            checkRegion(block, region, RegionContent.PARAMETERS)
            return block.regions[region].orEmpty().mapNotNull { child ->
                when (val definition = registry.find(child.kind)) {
                    null -> {
                        reportUnknown(child)
                        null
                    }
                    !is ParameterBlock -> {
                        diagnostics += error(
                            child,
                            DiagnosticCodes.MISPLACED_BLOCK,
                            message = "${definition.label} can't be used as a parameter.",
                            detail = "Block kind '${child.kind}' is not a parameter.",
                        )
                        null
                    }
                    else -> if (checkDefinition(child, definition)) definition.toParameter(child, this) else null
                }
            }
        }

        private fun checkRegion(block: Block, region: String, expected: RegionContent) {
            val spec = registry.find(block.kind)?.regions?.firstOrNull { it.name == region } ?: return
            if (spec.accepts != expected) {
                diagnostics += error(
                    block,
                    DiagnosticCodes.UNKNOWN_PART,
                    message = "This ${registry.find(block.kind)?.label} block has a part Kubi doesn't understand.",
                    detail = "Region '$region' holds ${spec.accepts}, not $expected.",
                    input = region,
                )
            }
        }

        private fun inputSpec(block: Block, input: String): InputSpec? =
            registry.find(block.kind)?.inputsIn(block, blockContext)?.firstOrNull { it.name == input }

        /**
         * Checks a block against its definition. Returns false when the block is
         * too different from the definition to be translated at all.
         */
        fun checkDefinition(block: Block, definition: BlockDefinition): Boolean {
            if (block.version != definition.version) {
                diagnostics += error(
                    block,
                    DiagnosticCodes.UNSUPPORTED_BLOCK_VERSION,
                    message = "This ${definition.label} block was made with a different version of Kubi.",
                    detail = "Block kind '${block.kind}' has version ${block.version}; " +
                        "installed version is ${definition.version}.",
                )
                return false
            }
            val knownInputs = definition.inputsIn(block, blockContext).map { it.name }.toSet()
            val knownRegions = definition.regions.map { it.name }.toSet()
            val extraInputs = block.inputs.keys - knownInputs
            val extraRegions = block.regions.keys - knownRegions
            for (part in extraInputs + extraRegions) {
                diagnostics += error(
                    block,
                    DiagnosticCodes.UNKNOWN_PART,
                    message = "This ${definition.label} block has a part Kubi doesn't understand.",
                    detail = "Block kind '${block.kind}' does not declare '$part'.",
                    input = part,
                )
            }
            diagnostics += definition.validate(block)
            return true
        }

        private fun reportUnknown(block: Block) {
            diagnostics += error(
                block,
                DiagnosticCodes.UNKNOWN_BLOCK,
                message = "This block comes from a library that isn't installed: ${block.libraryId}.",
                detail = "No registered definition for block kind '${block.kind}'.",
            ).copy(suggestion = "Install the library, or remove the block.")
        }

        private fun error(block: Block, code: String, message: String, detail: String, input: String? = null) =
            Diagnostic(code, Severity.ERROR, message, detail, block.id, input)
    }
}
