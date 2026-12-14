package kubi.blocks.canvas

import kubi.framework.Block
import kubi.framework.BlockCategory
import kubi.framework.BlockContext
import kubi.framework.BlockLibrary
import kubi.framework.Place
import kubi.framework.PlacementResult
import kubi.framework.ProgramBlock
import kubi.framework.PropertyChoice
import kubi.framework.PropertyKind
import kubi.framework.PropertySpec
import kubi.framework.RegionSpec
import kubi.framework.StatementBlock
import kubi.framework.TranslationContext
import kubi.framework.ValueBlock
import kubi.language.Diagnostic
import kubi.language.DiagnosticCodes
import kubi.language.Expression
import kubi.language.IntLiteral
import kubi.language.KubiType
import kubi.language.LibraryCall
import kubi.language.LibraryStatement
import kubi.language.Severity
import kubi.language.Statement
import kubi.language.StringLiteral

/** Blocks for the small creative canvas runtime. */
object CanvasBlocks {
    const val LIBRARY_ID = "kubi.canvas"
    const val CANVAS_PROPERTY = "canvas"
    const val BODY = "body"

    private val COLORS = listOf(
        "blue", "red", "green", "yellow", "orange", "purple", "pink", "cyan", "gray", "black", "white",
    ).map { PropertyChoice(it, it.replaceFirstChar { c -> c.uppercase() }) }

    private val KEYS = listOf("Right", "Left", "Up", "Down", "Space", "Enter", "A", "D", "W", "S")
        .map { PropertyChoice(it, it) }

    private fun Block.canvasId(): kubi.framework.BlockId? =
        properties[CANVAS_PROPERTY]?.takeIf { it.isNotBlank() }?.let { kubi.framework.BlockId(it) }

    private fun Block.key(): String = properties["key"] ?: "Right"

    private fun Block.dimension(name: String, fallback: Int): Int? =
        properties[name]?.trim()?.toIntOrNull()?.takeIf { it in 16..4096 } ?: if (properties[name] == null) fallback else null

    private fun canvasChoices(context: BlockContext): List<PropertyChoice> =
        context.document.program.regions[ProgramBlock.BODY].orEmpty()
            .filter { it.kind == Open.kind }
            .map { PropertyChoice(it.id.value, "“${it.properties["title"] ?: "My scene"}”") }

    private fun checkCanvas(block: Block, place: Place, context: BlockContext): PlacementResult? {
        if (place !is Place.Sequence) return null
        val canvasId = block.canvasId() ?: return PlacementResult.Rejected(
            "Open a canvas first, then choose it on this block.",
            "Missing '${CANVAS_PROPERTY}' reference.",
        )
        if (context.find(canvasId)?.kind != Open.kind) return PlacementResult.Rejected(
            "The canvas this block used is gone. Open a canvas first.",
            "No Open canvas block with ID '$canvasId'.",
        )
        val existing = context.find(block.id)
        if (existing != null) {
            val canvasPlace = context.document.placeOf(canvasId) as? Place.Sequence
            val blockPlace = context.document.placeOf(block.id) as? Place.Sequence
            if (canvasPlace != null && blockPlace != null &&
                canvasPlace.parent == blockPlace.parent && blockPlace.index <= canvasPlace.index
            ) {
                return PlacementResult.Rejected(
                    "Put Open canvas above this block so the canvas exists first.",
                    "Open canvas must precede canvas actions in the same sequence.",
                )
            }
        }
        return null
    }

    private fun numericInput(name: String, label: String, owner: String) =
        kubi.framework.InputSpec(name, label, setOf(KubiType.DOUBLE), "$owner needs $label (a decimal number).")

    private fun colorInput(owner: String) =
        kubi.framework.InputSpec("color", "color", setOf(KubiType.COLOR), "$owner needs a color.")

    abstract class CanvasDrawing(
        name: String,
        label: String,
        help: String,
        private val method: String,
        extraInputs: List<kubi.framework.InputSpec>,
    ) : ValueBlock {
        override val kind = "$LIBRARY_ID:$name"
        override val label = label
        override val category = BlockCategory.CANVAS
        override val help = help
        override val outputType = KubiType.UNIT
        override val properties = listOf(
            PropertySpec(CANVAS_PROPERTY, "Canvas", PropertyKind.BLOCK_REFERENCE),
        )
        override val inputs = listOf(colorInput(label)) + extraInputs

        override fun choicesFor(block: Block, property: PropertySpec, context: BlockContext) =
            canvasChoices(context)

        override fun checkPlacement(block: Block, place: Place, context: BlockContext) =
            checkCanvas(block, place, context)

        protected abstract fun arguments(block: Block, context: TranslationContext): List<Expression>

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            LibraryCall(
                function = method,
                arguments = arguments(block, context) + context.expression(block, "color"),
                returnType = KubiType.UNIT,
                source = block.id,
                receiverSource = block.canvasId(),
            )
    }

    object Open : StatementBlock {
        override val kind = "$LIBRARY_ID:open"
        override val label = "Open canvas"
        override val category = BlockCategory.CANVAS
        override val help = "Opens a drawing window. Put this before drawing or animation blocks."
        override val properties = listOf(
            PropertySpec("width", "Width", PropertyKind.WHOLE_NUMBER, "400"),
            PropertySpec("height", "Height", PropertyKind.WHOLE_NUMBER, "400"),
            PropertySpec("title", "Title", PropertyKind.TEXT, "My scene"),
        )

        override fun checkPlacement(block: Block, place: Place, context: BlockContext): PlacementResult? {
            if (place !is Place.Sequence || place.parent == context.document.program.id) return null
            return PlacementResult.Rejected(
                "Open canvas goes in the Program's main body, not inside a function.",
                "Open canvas is only allowed in ${ProgramBlock.BODY}.",
            )
        }

        override fun validate(block: Block): List<Diagnostic> {
            val bad = listOf("width", "height").filter { block.dimension(it, 400) == null }
            return bad.map { field ->
                Diagnostic(
                    code = DiagnosticCodes.INVALID_NUMBER,
                    severity = Severity.ERROR,
                    message = "Canvas $field must be a whole number from 16 to 4096.",
                    detail = "Property '$field' is '${block.properties[field]}', outside 16..4096.",
                    source = block.id,
                    input = field,
                )
            }
        }

        override fun toStatement(block: Block, context: TranslationContext): Statement =
            LibraryStatement(
                function = "Canvas",
                arguments = listOf(
                    IntLiteral(block.dimension("width", 400) ?: 400, block.id),
                    IntLiteral(block.dimension("height", 400) ?: 400, block.id),
                    StringLiteral(block.properties["title"].orEmpty(), block.id),
                ),
                source = block.id,
                declares = "canvas",
                imports = setOf("kubi.runtime.canvas.Canvas"),
            )
    }

    object NamedColor : ValueBlock {
        override val kind = "$LIBRARY_ID:named-color"
        override val label = "Color"
        override val category = BlockCategory.CANVAS
        override val help = "Picks a color by name."
        override val outputType = KubiType.COLOR
        override val showsLabel = false
        override val properties = listOf(
            PropertySpec("color", "Color", PropertyKind.CHOICE, "blue", COLORS),
        )

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            LibraryCall(
                function = "namedColor",
                arguments = listOf(StringLiteral(block.properties["color"] ?: "blue", block.id)),
                returnType = KubiType.COLOR,
                source = block.id,
                imports = setOf("kubi.runtime.canvas.namedColor"),
            )
    }

    object RgbColor : ValueBlock {
        override val kind = "$LIBRARY_ID:rgb"
        override val label = "RGB color"
        override val category = BlockCategory.CANVAS
        override val help = "Mixes a color from red, green and blue (each 0 to 255)."
        override val outputType = KubiType.COLOR
        override val inputs = listOf(
            kubi.framework.InputSpec("red", "red", setOf(KubiType.INT), "RGB needs a red value (0 to 255)."),
            kubi.framework.InputSpec("green", "green", setOf(KubiType.INT), "RGB needs a green value (0 to 255)."),
            kubi.framework.InputSpec("blue", "blue", setOf(KubiType.INT), "RGB needs a blue value (0 to 255)."),
        )

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            LibraryCall(
                function = "rgb",
                arguments = listOf(
                    context.expression(block, "red"),
                    context.expression(block, "green"),
                    context.expression(block, "blue"),
                ),
                returnType = KubiType.COLOR,
                source = block.id,
                imports = setOf("kubi.runtime.canvas.rgb"),
            )
    }

    object Clear : CanvasDrawing("clear", "Clear canvas", "Fills the whole canvas with a color.", "clear", emptyList()) {
        override fun arguments(block: Block, context: TranslationContext) = emptyList<Expression>()
    }

    object Circle : CanvasDrawing(
        "circle", "Draw circle", "Draws a filled circle at (x, y) with a radius.", "circle",
        listOf(numericInput("x", "x", "Draw circle"), numericInput("y", "y", "Draw circle"), numericInput("radius", "radius", "Draw circle")),
    ) {
        override fun arguments(block: Block, context: TranslationContext) =
            listOf(context.expression(block, "x"), context.expression(block, "y"), context.expression(block, "radius"))
    }

    object Rectangle : CanvasDrawing(
        "rectangle", "Draw rectangle", "Draws a filled rectangle with its top-left corner at (x, y).", "rectangle",
        listOf(
            numericInput("x", "x", "Draw rectangle"),
            numericInput("y", "y", "Draw rectangle"),
            numericInput("width", "width", "Draw rectangle"),
            numericInput("height", "height", "Draw rectangle"),
        ),
    ) {
        override fun arguments(block: Block, context: TranslationContext) =
            listOf(
                context.expression(block, "x"),
                context.expression(block, "y"),
                context.expression(block, "width"),
                context.expression(block, "height"),
            )
    }

    object Line : CanvasDrawing(
        "line", "Draw line", "Draws a line from (x1, y1) to (x2, y2).", "line",
        listOf(
            numericInput("x1", "x1", "Draw line"),
            numericInput("y1", "y1", "Draw line"),
            numericInput("x2", "x2", "Draw line"),
            numericInput("y2", "y2", "Draw line"),
            numericInput("thickness", "thickness", "Draw line"),
        ),
    ) {
        override fun arguments(block: Block, context: TranslationContext) =
            listOf(
                context.expression(block, "x1"),
                context.expression(block, "y1"),
                context.expression(block, "x2"),
                context.expression(block, "y2"),
                context.expression(block, "thickness"),
            )
    }

    object DrawText : CanvasDrawing(
        "text", "Draw text", "Writes text on the canvas at (x, y).", "text",
        listOf(
            kubi.framework.InputSpec("text", "text", setOf(KubiType.STRING), "Draw text needs some text."),
            numericInput("x", "x", "Draw text"),
            numericInput("y", "y", "Draw text"),
            numericInput("size", "size", "Draw text"),
        ),
    ) {
        override fun arguments(block: Block, context: TranslationContext) =
            listOf(
                context.expression(block, "text"),
                context.expression(block, "x"),
                context.expression(block, "y"),
                context.expression(block, "size"),
            )
    }

    object OnKey : StatementBlock {
        override val kind = "$LIBRARY_ID:on-key"
        override val label = "When key pressed"
        override val category = BlockCategory.CANVAS
        override val help = "Runs the actions inside when a key is pressed while the canvas window is focused."
        override val properties = listOf(
            PropertySpec(CANVAS_PROPERTY, "Canvas", PropertyKind.BLOCK_REFERENCE),
            PropertySpec("key", "Key", PropertyKind.CHOICE, "Right", KEYS),
        )
        override val regions = listOf(RegionSpec(BODY, "do"))

        override fun choicesFor(block: Block, property: PropertySpec, context: BlockContext) = canvasChoices(context)

        override fun checkPlacement(block: Block, place: Place, context: BlockContext) = checkCanvas(block, place, context)

        override fun toStatement(block: Block, context: TranslationContext): Statement =
            LibraryStatement(
                function = "onKey",
                arguments = listOf(StringLiteral(block.key(), block.id)),
                source = block.id,
                body = context.statements(block, BODY),
                receiverSource = block.canvasId(),
            )
    }

    object KeyDown : ValueBlock {
        override val kind = "$LIBRARY_ID:key-down"
        override val label = "Key held down"
        override val category = BlockCategory.CANVAS
        override val help = "True while the chosen key is being held down on the canvas."
        override val outputType = KubiType.BOOLEAN
        override val properties = listOf(
            PropertySpec(CANVAS_PROPERTY, "Canvas", PropertyKind.BLOCK_REFERENCE),
            PropertySpec("key", "Key", PropertyKind.CHOICE, "Right", KEYS),
        )

        override fun choicesFor(block: Block, property: PropertySpec, context: BlockContext) = canvasChoices(context)

        override fun checkPlacement(block: Block, place: Place, context: BlockContext): PlacementResult? {
            val canvasId = block.canvasId()
            return if (canvasId != null && context.find(canvasId)?.kind == Open.kind) null else PlacementResult.Rejected(
                "Open a canvas first, then choose it on this block.",
                "Missing or unknown Open canvas reference.",
            )
        }

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            LibraryCall(
                function = "isKeyDown",
                arguments = listOf(StringLiteral(block.key(), block.id)),
                returnType = KubiType.BOOLEAN,
                source = block.id,
                receiverSource = block.canvasId(),
            )
    }

    object Animate : StatementBlock {
        const val FPS = "fps"

        override val kind = "$LIBRARY_ID:animate"
        override val label = "Animate"
        override val category = BlockCategory.CANVAS
        override val help = "Repeats the actions inside at the chosen frames per second to animate a scene."
        override val properties = listOf(
            PropertySpec(CANVAS_PROPERTY, "Canvas", PropertyKind.BLOCK_REFERENCE),
        )
        override val inputs = listOf(
            kubi.framework.InputSpec(FPS, "fps", setOf(KubiType.INT), "Animate needs frames per second (1 to 120)."),
        )
        override val regions = listOf(RegionSpec(BODY, "do"))

        override fun choicesFor(block: Block, property: PropertySpec, context: BlockContext) = canvasChoices(context)

        override fun checkPlacement(block: Block, place: Place, context: BlockContext) = checkCanvas(block, place, context)

        override fun toStatement(block: Block, context: TranslationContext): Statement =
            LibraryStatement(
                function = "animate",
                arguments = listOf(context.expression(block, FPS)),
                source = block.id,
                body = context.statements(block, BODY),
                receiverSource = block.canvasId(),
            )
    }

    object Close : ValueBlock {
        override val kind = "$LIBRARY_ID:close"
        override val label = "Close canvas"
        override val category = BlockCategory.CANVAS
        override val help = "Stops animation and closes the canvas window."
        override val outputType = KubiType.UNIT
        override val properties = listOf(
            PropertySpec(CANVAS_PROPERTY, "Canvas", PropertyKind.BLOCK_REFERENCE),
        )

        override fun choicesFor(block: Block, property: PropertySpec, context: BlockContext) = canvasChoices(context)

        override fun checkPlacement(block: Block, place: Place, context: BlockContext) = checkCanvas(block, place, context)

        override fun toExpression(block: Block, context: TranslationContext): Expression =
            LibraryCall("close", emptyList(), KubiType.UNIT, block.id, receiverSource = block.canvasId())
    }

    val library = BlockLibrary(
        id = LIBRARY_ID,
        version = 1,
        name = "Canvas",
        blocks = listOf(Open, NamedColor, RgbColor, Clear, Circle, Rectangle, Line, DrawText, OnKey, KeyDown, Animate, Close),
    )
}
