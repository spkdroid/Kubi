# Adding your own blocks

A block library is ordinary Kotlin code registered by the application. There is
no dynamic plugin loading. Kubi ships a small example library in
[`:kubi-blocks-greetings`](../kubi-blocks-greetings), registered by the IDE.

## Define a block

Implement `ValueBlock` (produces a value) or `StatementBlock` (performs an
action):

```kotlin
object Greeting : ValueBlock {
    override val kind = "example.greetings:greeting"   // libraryId:blockName
    override val label = "Greeting"
    override val category = BlockCategory.TEXT
    override val help = "Says hello to someone."
    override val outputType = KubiType.STRING
    override val properties = listOf(PropertySpec("name", "Name", PropertyKind.TEXT, "friend"))

    override fun toExpression(block: Block, context: TranslationContext): Expression =
        StringLiteral("Hello, ${block.properties["name"].orEmpty()}!", block.id)
}

val greetings = BlockLibrary(id = "example.greetings", version = 1, name = "Greetings", blocks = listOf(Greeting))
```

A definition can also declare:

- `inputs`: typed value slots (`InputSpec`), each with the message to show while
  it is empty. Read them with `context.expression(block, name)` (or
  `context.optionalExpression(block, name)` for an optional slot).
- `regions`: nested sequences (`RegionSpec`). A region holds `STATEMENTS` (the
  default), `FUNCTIONS` or `PARAMETERS`. Read statements with
  `context.statements(block, name)`, functions with `context.functions(...)` and
  parameters with `context.parameters(...)`.
- `properties`: edited as text (`TEXT`, `WHOLE_NUMBER`, `DECIMAL_NUMBER`) or as
  a dropdown (`CHOICE` with `PropertyChoice`s, `VARIABLE` or `FUNCTION`).
- `validate(block)`: extra checks, such as on property values, returning
  `Diagnostic`s.
- `version`: raise it when saved blocks can no longer be read the old way.
- `showsLabel = false`: for a value block whose value says it all.

### Contextual blocks

Some blocks change their slots or produced type depending on their properties or
surrounding document:

- `inputsIn(block, context)`: effective input slots (for example `Set variable`
  accepts only the variable's declared type, and `Call` exposes one slot per
  parameter of the target function).
- `outputTypeIn(block, context)`: effective result type (for example `Add`
  produces `Double` when either operand is `Double`). A `ValueBlock` that
  produces `Unit` can also be placed in a statement sequence as an action.
- `choicesFor(block, property, context)`: dynamic dropdown options.
- `checkPlacement(block, place, context)`: restricts where this block may go
  (for example `Return` only inside a function).
- `checkChildPlacement(parent, child, place, context)`: restricts what a
  container accepts (for example `Add` refusing to mix `Int` and `Double`).
- `FunctionBlock` and `ParameterBlock` translate function definitions and
  parameters into `FunctionDeclaration` and `Parameter`.
- `PropertyKind.BLOCK_REFERENCE` stores another block's ID (such as the
  `Open canvas` block used by drawing blocks) and participates in clipboard
  ID remapping and reference tracking.

### Calling an approved runtime library

Libraries that ship a companion runtime JAR (see
[`:kubi-runtime-canvas`](../kubi-runtime-canvas)) translate into
`LibraryStatement` and `LibraryCall` rather than language primitives:

```kotlin
LibraryStatement(
    function = "Canvas",
    arguments = listOf(IntLiteral(400, block.id), IntLiteral(400, block.id), StringLiteral("Demo", block.id)),
    source = block.id,
    declares = "canvas",
    imports = setOf("kubi.runtime.canvas.Canvas"),
)
```

- `function` must be a plain Kotlin identifier chosen by library code, never
  user text.
- `declares` introduces a local (`val canvas = ...`); later calls pass
  `receiverSource = <that block's ID>` to emit `canvas.circle(...)`.
- `body` emits a trailing lambda (`canvas.animate(30) { ... }`).
- `imports` are collected onto `KotlinSource.imports` and emitted sorted at the
  top of `Main.kt`.

A runtime JAR advertises itself with `META-INF/kubi/runtimes` (`name=marker.ClassName`)
so `Toolchain` can stage it into exported Gradle projects (`libs/`), runnable
app folders, and `jpackage` images.

`BlockContext` gives read-only access to the `document`, `registry`, `symbols`
(in-scope variables and parameters at any block), `variableTypes` and
`functionReturnTypes`.

## Use it without the IDE

```kotlin
val registry = BlockRegistry(CoreBlocks.library, GreetingsLibrary.library)
val editor = DocumentEditor(registry)
var document = registry.newDocument("demo", "Greetings", BlockId("program"))

fun edit(command: EditCommand) {
    document = (editor.apply(document, command) as EditResult.Applied).document
}

val print = registry.newBlock(CoreBlocks.Print.kind, BlockId("print"))
edit(EditCommand.Insert(print, Place.Sequence(document.program.id, ProgramBlock.BODY, 0)))
edit(EditCommand.Insert(registry.newBlock(Greeting.kind, BlockId("hello")), Place.Input(print.id, "value")))

val analysis = Analyzer(registry).analyze(document)
val kotlin = KotlinGenerator.generate(analysis.program)
// fun main() {
//     println("Hello, friend!")
// }
```

This is checked headlessly in
[`GreetingsLibraryTest`](../kubi-blocks-greetings/src/test/kotlin/kubi/blocks/greetings/GreetingsLibraryTest.kt),
which also compiles and runs the result in a real JVM process.

## Use it in the IDE

Pass a registry to `IdeState` where
[`Main.kt`](../kubi-ide/src/main/kotlin/kubi/ide/Main.kt) creates it:

```kotlin
IdeState(runner, SwingFileChooser(), registry = BlockRegistry(CoreBlocks.library, GreetingsLibrary.library))
```

The palette, dropdowns, inspector, preview and project files need no other
change. Blocks from libraries that are not installed remain visible, keep their
data on save, and show which library is missing.

## Limits

A block can only translate into what the language model supports: primitive
literals, arithmetic/comparison/boolean operators, conversions, scoped
variables, branches, loops, functions and print. A new kind of behaviour needs a
new node in `kubi-language`, with its type rule and Kotlin output. Blocks never
supply Kotlin source text, and user text only ever reaches the output as an
escaped string literal or through Kotlin's identifier allocator.
