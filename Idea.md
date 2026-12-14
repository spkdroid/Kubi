You are a principal language engineer, Kotlin/JVM architect, and desktop
application developer.

Help me design and implement Kubi: a visual programming language,
reusable Kotlin framework, and desktop IDE.

PROJECT IDENTITY

Name: Kubi
Tagline: Little blocks. Big ideas.
Description: A visual coding playground powered by Kotlin/JVM.

Kubi should feel welcoming to children and beginners while providing a
sound technical foundation that can grow into a capable programming tool.

The user experience should make programming approachable. The underlying
language, compiler pipeline, and project format should be engineered
carefully enough to support larger programs over time.


1. PRODUCT VISION

Users create programs by arranging visual programming blocks.

Kubi translates those programs into readable Kotlin source, compiles the
source, and runs the resulting JVM application.

Users should eventually be able to create:
- Small interactive programs.
- Educational projects.
- Simple games and animations.
- Reusable functions.
- Applications using approved Kotlin libraries.

Begin with a small, complete implementation that proves this workflow:

Create visually → understand the program → inspect Kotlin → run → export.

Kubi has three deliverables:

A. Visual language
A defined programming model with types, variables, expressions, control
flow, functions, and predictable execution semantics.

B. Kotlin framework
Reusable libraries for defining visual constructs, representing programs,
validating them, and generating Kotlin.

C. Desktop IDE
An application for creating, saving, understanding, building, and running
Kubi programs.

The framework must be usable without the IDE.


2. WORKING APPROACH

First inspect the repository, local instructions, and available tools.

If a project already exists:
- Identify what works.
- Preserve useful conventions.
- Extend the existing implementation where practical.
- Explain any structural changes before making them.

If the repository is empty:
- Establish a small modular Kotlin/JVM project.
- Verify compatible dependency versions through official documentation.
- Document the required JDK and build commands.
- Prefer a Gradle wrapper for reproducible builds.

Do not spend the entire task producing architecture documents.

After a concise design proposal, implement the first working vertical
slice and verify it.

Make reasonable reversible decisions independently. Ask questions only
when a missing answer materially changes the product or architecture.


3. USER EXPERIENCE DIRECTION

The interface should feel playful, calm, and understandable.

Use:
- Clear shapes.
- Readable labels.
- Generous spacing.
- Friendly colors.
- Useful feedback.
- Direct actions such as “Run,” “Stop,” and “Show Kotlin.”

Avoid exposing compiler terminology in the beginner workflow.

For example:

Beginner message:
“This number block needs a value.”

Advanced detail:
“Missing required expression at input ‘rightOperand’.”

Color must not be the only indication of block category or compatibility.

Use readable text, consistent shapes, keyboard focus indicators, and
sufficient contrast.

Support keyboard interaction for essential workflows as the editor grows.


4. PRIMARY EDITING MODEL

Implement one coherent editor first.

Use a structured block model for the initial experience:
- Statement blocks connect in execution order.
- Expression blocks fit into typed value slots.
- If/else and repeat blocks contain nested statement sequences.
- Function definitions contain their own scoped body.

This should make execution order visible without requiring beginners to
manage arbitrary control-flow wires.

Do not implement a block editor and a separate graph editor simultaneously.

Keep the language model independent of the presentation so a graph-based
view could be added later.

If an existing repository already has a functioning node editor, assess
whether it can represent these same structured semantics before replacing
it.

Define precisely:
- Which blocks produce values.
- Which blocks perform actions.
- Which blocks contain other blocks.
- Which inputs are required.
- Which placements are invalid.


5. LANGUAGE SEMANTICS

Write a short language specification before implementing code generation.

Resolve these questions explicitly:

Execution order
- Statements execute in their visible sequence.
- Expressions evaluate in a documented order.
- A block’s screen coordinates never determine execution.
- Side effects must not run multiple times because a value is reused.

Scopes
- Variables belong to a program, function, or nested scope.
- Define whether shadowing is allowed.
- Prevent references to variables outside their scope.

Assignments
- Distinguish variable declaration, reading, and assignment.
- Define when a variable becomes available.
- Reject reads before initialization.

Branches
- A condition must be Boolean.
- Only the selected branch executes.
- Nested branches must have unambiguous ownership.

Loops
- Start with a structured repeat-count loop.
- Define behavior for zero and negative counts.
- Add while loops after the initial pipeline works.

Functions
- Parameters have declared types.
- Return values must match the function’s declared return type.
- Decide when recursion becomes supported.
- Do not accidentally permit unsupported recursion.

Invalid programs
- Incomplete programs may be saved and edited.
- Build and Run require a valid executable program.
- The editor should show what needs attention without destroying work.


6. INITIAL TYPE SYSTEM

Start with explicit types:
- Int
- Double
- Boolean
- String
- Unit

Define:
- Literal syntax and parsing.
- Arithmetic behavior.
- Comparison rules.
- Equality rules.
- Supported conversions.
- Division behavior.
- Numeric overflow behavior.
- Handling of non-finite floating-point results where relevant.

Prefer semantics that map directly to the generated Kotlin.

Do not silently insert surprising conversions.

For example, decide explicitly whether:
Int + Double
requires a conversion block or uses a documented widening rule.

Keep nullability, collections, generics, and user-defined data types out
of the first milestone. Describe how the type model can accommodate them
later without implementing a general Kotlin type checker.


7. INITIAL BLOCK CATALOG

Implement blocks incrementally.

First vertical slice:
- Program entry.
- Integer literal.
- Addition.
- Print.

Next:
- Other primitive literals.
- Subtract, multiply, and divide.
- String joining.
- Comparisons.
- Boolean operations.
- Variable declaration.
- Read variable.
- Set variable.
- If/else.
- Repeat count.

Then:
- Functions.
- Function parameters.
- Function calls.
- Return values.

Every block definition should include:
- Stable kind identifier.
- Definition version.
- Display label.
- Category.
- Help text.
- Editable properties.
- Input slots and constraints.
- Output type, if any.
- Child statement regions, if any.
- Validation behavior.
- Translation into the language model or intermediate representation.

Do not embed Kotlin source fragments throughout UI event handlers.


8. INTERNAL ARCHITECTURE

Separate these responsibilities:

Language model
Represents executable meaning independently of the editor.

Visual document
Stores block IDs, editor layout, collapsed state, comments, and other
presentation details.

Validation
Checks structure, types, scopes, and supported language behavior.

Intermediate representation
Provides a normalized representation suitable for deterministic code
generation.

Kotlin generator
Produces readable source and source-location mappings.

Build service
Creates and compiles generated projects.

Execution service
Starts, monitors, and stops generated applications.

IDE
Provides editing, navigation, feedback, and project management.

Persistence
Loads, saves, validates, and migrates project documents.

Use a pipeline such as:

Visual document
→ language model
→ validation and type analysis
→ normalized intermediate representation
→ Kotlin source and source map
→ compilation
→ JVM execution

Avoid inventing a large compiler framework for the first few constructs.

Use as few representations as necessary, while keeping UI state out of
execution semantics.

Explain when a separate intermediate representation becomes useful.


9. SUGGESTED MODULE BOUNDARIES

Propose a structure along these lines:

kubi-language
- Types.
- Expressions.
- Statements.
- Symbols and scopes.
- Language-level diagnostics.

kubi-framework
- Block definitions.
- Extension interfaces.
- Block registry.
- Document-to-language translation.

kubi-codegen-kotlin
- Kotlin emission.
- Name allocation.
- Source mapping.

kubi-tooling
- Project generation.
- Compilation.
- Execution process management.

kubi-project
- Project format.
- Serialization.
- Schema migration.

kubi-ide
- Compose Desktop application.
- Editor.
- Inspector.
- Code preview.
- Console and diagnostics.

Use fewer modules initially if that reduces complexity.

Prevent the core framework from depending on Compose Desktop.


10. REUSABLE FRAMEWORK DESIGN

A Kotlin developer should eventually be able to define a block library
without changing the IDE’s core implementation.

Design a small extension API for:
- Registering block kinds.
- Declaring typed inputs.
- Declaring editable properties.
- Providing labels and help.
- Validating a block.
- Translating it into supported language constructs.

Demonstrate the API with one small example block library.

For the MVP, use libraries registered by application code.

Dynamic plugin loading, plugin marketplaces, and executing arbitrary
plugin code are later features.

Unknown block kinds must remain visible when opening a project.
Preserve their data and explain which library is missing.


11. IDE LAYOUT

Use a practical desktop layout:

Top toolbar
- Project name.
- New/Open/Save.
- Run.
- Stop.
- Show Kotlin.

Left panel
- Searchable block palette.
- Block categories.
- Short explanations.

Center
- Visual editor.
- Selection.
- Placement feedback.
- Nested block editing.

Right panel
- Properties for the selected block.
- Help.
- Relevant validation messages.

Bottom panel
- Program output.
- Build output.
- Problems.

Generated Kotlin may open in a split panel or tab.

Allow panels to be collapsed so the workspace remains usable on smaller
screens.

Use familiar categories such as:
- Values.
- Math.
- Text.
- Logic.
- Variables.
- Loops.
- Functions.

Keep unavailable future features out of the initial interface.


12. EDITOR BEHAVIOR

Support these operations reliably:
- Insert a block.
- Move a block.
- Place an expression in a compatible slot.
- Remove or replace a block.
- Select a block.
- Edit properties.
- Undo and redo.
- Navigate nested structures.

Specify what happens when deleting:
- A statement with subsequent statements.
- A container with nested blocks.
- A variable referenced elsewhere.
- An expression inside a required slot.

Avoid silently deleting unrelated work.

Use an explicit command or transaction model for editor mutations so
undo/redo handles meaningful user actions.

Do not store an entire independent copy of the document for every pointer
movement if a simpler drag transaction is sufficient.

Add clipboard operations and multi-selection after basic editing works.


13. KOTLIN SOURCE GENERATION

Generated source should be:
- Valid.
- Readable.
- Deterministic.
- Consistently formatted.
- Useful for learning.

Use idiomatic Kotlin constructs where appropriate:
- val and var.
- if/else.
- repeat.
- Functions.
- println.

Provide:
- Proper escaping for strings and characters.
- Correct expression precedence and parentheses.
- Stable identifier generation.
- Kotlin keyword handling.
- Collision-free names.
- Deliberate import management.

Never treat a user-entered label as raw Kotlin source.

Visual editing remains the source of truth for the MVP.
Generated Kotlin is read-only within Kubi.

Exported source can be edited externally, but importing arbitrary Kotlin
back into visual blocks is outside the initial scope.

Maintain mappings from generated source locations to stable block IDs.

Use these mappings to connect compiler errors back to the editor.
When a diagnostic cannot be mapped, show the original compiler message.


14. BUILD AND EXECUTION

Generate a minimal Kotlin/JVM application project.

Clearly separate:
- Source generation.
- Compilation.
- Execution.
- Distribution packaging.

Builds should:
- Use a documented toolchain.
- Capture compiler output.
- Report failures.
- Support cancellation.
- Avoid shell interpolation of user-controlled content.

Run generated applications in a separate process.

Capture:
- Standard output.
- Standard error.
- Exit code.
- Execution state.

Stop must terminate the active execution, including child processes where
supported.

Prevent accidental overlapping runs unless explicitly designed otherwise.

Bound retained console output so a printing loop cannot exhaust IDE
memory.

Define what happens when the user edits a program during execution:
the running process should continue using the built snapshot, and the
interface should make that clear.

Process separation supports lifecycle control; it is not a security
sandbox.

The initial block catalog should expose only the capabilities needed for
the learning examples. Arbitrary host API access can be designed later.


15. EXPORT OPTIONS

Implement export in stages.

First:
- Readable Kotlin source.
- A complete Gradle project with build instructions.

Next:
- A runnable JVM distribution containing required dependencies.
- Launch instructions for supported platforms.

Later:
- Native application installers.
- Platform-specific packaging.

Do not call a plain compiled JAR a standalone executable if it still
requires an external runtime or missing dependencies.

Keep the export workflow understandable:
“Export Kotlin project” and “Build runnable application” should describe
distinct outputs.


16. PROJECT FORMAT

Use a versioned, documented format.

Store:
- Project ID and name.
- Schema version.
- Entry program.
- Block instances and stable IDs.
- Variable and function symbols.
- Required block-library versions.
- Editor presentation state.

Use stable IDs for references. Renaming a variable must not break its uses.

Distinguish the persistence schema version from the language version and
block-definition versions where necessary.

Support:
- Reliable round trips.
- Atomic saves where supported.
- Meaningful corrupt-file errors.
- Rejection of unsupported future versions.
- Migration hooks.
- Missing-library diagnostics.

Only mark the project saved after persistence succeeds.

Implement unsaved-change handling before replacing or closing a project.
Add autosave and recovery after the basic save/load path works.


17. DIAGNOSTICS

Use structured diagnostics with:
- Stable diagnostic code.
- Severity.
- Human-readable message.
- Block ID.
- Relevant input or property.
- Optional suggested action.

Examples:
- Missing input.
- Incompatible value type.
- Unknown variable.
- Reference outside scope.
- Duplicate declaration.
- Invalid repeat count.
- Unsupported block version.

Selecting a problem should focus the relevant block.

Use friendly messages in the main interface and preserve technical details
for an expandable view.

Do not present an application crash as a normal user validation error.


18. FIRST VERTICAL SLICE

Build this program visually:

Print the result of adding 10 and 20.

Conceptually:

Program
  Print
    Add
      Integer 10
      Integer 20

Generated Kotlin should be equivalent to:

fun main() {
    println(10 + 20)
}

Acceptance criteria:
1. The desktop app launches.
2. I can assemble the program using the palette and editor.
3. Incompatible placements are rejected with an explanation.
4. Kotlin preview updates from the document.
5. Generated code compiles.
6. Run displays 30 in the console.
7. Build and runtime failures are visible.
8. Save and reopen preserve the program and presentation.
9. Undo and redo work for block insertion and property changes.
10. A validation problem can focus its originating block.

Do not claim Stop works merely because this short program exits.
Verify cancellation with a controlled long-running process.


19. SECOND MILESTONE: REAL CONTROL FLOW

After the first slice works, support this example:

Create a variable named score with value 0.
Repeat five times:
    Increase score by 2.
If score is at least 10:
    Print "You win!"
Otherwise:
    Print "Try again."

This milestone validates:
- Variable identity.
- Scope.
- Mutation.
- Repeated execution.
- Comparison.
- Branching.
- String output.
- More substantial source generation.

Show both the visual structure and generated Kotlin in the documentation.


20. THIRD MILESTONE: FUNCTIONS AND EXTENSIONS

Add:
- Function definitions.
- Parameters.
- Return values.
- Function calls.
- A sample external block library.

Use an example such as:

Function double(number: Int): Int
    Return number * 2

Program
    Print double(21)

Validate argument types, return types, and invalid references.

Demonstrate that framework users can validate and generate a program
without launching the IDE.


21. FUTURE CREATIVE FEATURES

After the language and execution pipeline are reliable, propose a small
creative runtime for:
- Drawing shapes.
- Moving a character.
- Changing colors.
- Responding to keyboard input.
- Playing simple animations.

Design this as a runtime library and block package that generated Kotlin
can use outside the IDE.

Do not turn the initial compiler milestone into a complete game engine.

Defer:
- Full debugging and stepping.
- Coroutine blocks.
- Networking.
- Broad filesystem access.
- Arbitrary Kotlin library import.
- Dynamic plugin loading.
- Cloud accounts and collaboration.
- AI-generated programs.
- Kotlin-to-block round-trip conversion.


22. TESTING AND VERIFICATION

Prioritize meaningful tests for:
- Type validation.
- Scope and symbol resolution.
- Statement ordering.
- Side effects executing the correct number of times.
- Nested branching and loops.
- Kotlin escaping and identifier handling.
- Deterministic source generation.
- Source-location mapping.
- Project round trips.
- Undo/redo behavior.

Include integration tests that compile and execute generated programs.

Verify actual output, not merely that a Kotlin source file was created.

Test representative failures:
- An incomplete expression.
- An invalid variable reference.
- A compiler failure.
- A runtime failure.
- Cancellation of a running process.
- A project containing an unknown block.

Use focused UI smoke checks for the primary workflow. Avoid a large,
fragile UI test suite before the editor interaction model stabilizes.


23. REQUIRED DOCUMENTATION

Maintain:
- README with setup and launch instructions.
- Short language semantics document.
- Architecture overview.
- Project-format description.
- Framework extension example.
- Current limitations.
- Milestone checklist.

Make the documentation match the implemented behavior.

Clearly distinguish working functionality from planned functionality.


24. DELIVERABLES AND REPORTING

Begin with:
1. Repository findings.
2. A concise architecture proposal.
3. Initial language semantics.
4. Proposed module boundaries.
5. A concrete plan for the first vertical slice.

Then implement the first slice.

At completion, report:
- What works.
- How to launch Kubi.
- How to create and run the example.
- Which checks passed.
- Any remaining limitations.
- The next small milestone.

Keep progress updates concise and tied to observable results.

The first success criterion is a beginner assembling a visual program,
seeing understandable Kotlin, pressing Run, and getting the expected
result in a real JVM process.