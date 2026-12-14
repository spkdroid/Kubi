# Architecture

## Modules

```
kubi-language            types, expressions, statements, library calls, diagnostics, symbols, type checker
   ▲          ▲
   │          └── kubi-codegen-kotlin   Kotlin names, val/var inference, imports, source map
   │                      ▲
kubi-framework            └── kubi-tooling   compile, run, stop, Gradle export, runnable app, jpackage
blocks, registry, document,            ▲
translation, placement,                │
editing, batches, clipboard, undo      │
   ▲                                   │
   └── kubi-project  (.kubi files,     │
                      autosave)        │
                 ▲                     │
kubi-runtime-canvas (Java2D)          │
   ▲                                  │
kubi-blocks-canvas, kubi-blocks-greetings
                 └───── kubi-ide ──────┘   Compose Desktop (the only UI code)
```

Only `kubi-ide` depends on Compose. Everything else works headlessly; the
[sample library](extending.md) builds, checks, generates and runs a program
without the IDE.

## Pipeline

```
KubiDocument (block tree)                        kubi-framework
  → Analyzer: BlockDefinition translates blocks  kubi-framework
  → Program (language model) + diagnostics       kubi-language
  → TypeChecker + SymbolTable (types and scopes) kubi-language
  → KotlinGenerator: names, val/var, source map  kubi-codegen-kotlin
  → Kotlin compiler, in its own JVM              kubi-tooling
  → the program, in another JVM                  kubi-tooling
```

### Normalization without a second tree

Each language node maps directly to one piece of Kotlin, so there is no separate
IR tree to keep in sync. The two normalization steps anticipated in the first
milestone are done as lookups over the language model before emission:

- **SymbolTable** records declarations, mutations (`val` vs `var`) and visible
  symbols at every node. The IDE uses the same table to populate variable
  dropdowns, so what the editor offers and what the type checker accepts cannot
  disagree.
- **KotlinNames** allocates valid, collision-free Kotlin identifiers per
  function (and `main`), avoiding keywords, leading digits, spaces and the
  reserved `main` entry point.

A separate IR tree becomes worthwhile only when generation has to *rewrite* the
program's shape, for example introducing temporaries or lowering new constructs.

## Document and editing

- A document is an immutable tree of `Block`s. A block is plain data (kind,
  version, properties, value slots, statement regions, comment). Its meaning
  comes from the `BlockDefinition` registered for its kind, so a block from a
  missing library survives editing, saving and reopening.
- Contextual blocks (`Declare variable`, `Set variable`, `Call`, `Return`)
  resolve their effective input slots and output types through `inputsIn` and
  `outputTypeIn` using a `BlockContext`.
- Every change is an `EditCommand` applied by `DocumentEditor`. `EditorSession`
  keeps undo history. Unchanged subtrees are shared between history entries, a
  drag records nothing until the drop, and typing in one field is one step.
  Multi-selection (Ctrl+Click toggle, Shift+Click sibling range) uses
  `EditCommand.Batch` and `EditCommand.Reorder` so bulk edits are atomic and
  undo in one step.
- `PlacementRules` is the single answer to "may this block go here?". It checks
  region content kinds (`STATEMENTS`, `FUNCTIONS`, `PARAMETERS`), slot types,
  parent constraints (`checkChildPlacement`, e.g. no mixed `Int`/`Double`), and
  block constraints (`checkPlacement`, e.g. `Return` only in functions).
- Clipboard duplication assigns fresh IDs to the copied subtree and remaps
  references to declarations inside that subtree.
- Presentation (collapsed blocks, panel visibility) is in `ViewState`, outside
  the program. Comments travel with their block but never affect execution.

## Deletion rules

| Deleting | What happens |
|---|---|
| An action with actions after it | Only that block goes; the rest close up. |
| A block with blocks inside | It goes with its contents, and a message says how many. |
| A value in a slot | The slot becomes empty and is reported until refilled. |
| The Program block | Refused. |
| A variable or function used elsewhere | The uses stay, a notice reports how many blocks still refer to it, and diagnostics mark them unknown. |

Replacing a value announces what was replaced. All of these can be undone.

## Building, running and packaging

Run does not use Gradle. It starts the Kotlin compiler (`K2JVMCompiler`) in a
child JVM, then starts the compiled program in another. This works offline,
starts faster than a Gradle build, and lets Stop end either stage by ending a
process and its descendants. Arguments are passed as a list, never through a
shell. The cost is that every Run pays for a cold compiler.

`RunController` allows one run at a time and works on the source text it was
given, so editing during a run changes nothing in it; the IDE says so.
`ConsoleBuffer` keeps only the most recent output, and reads are made in blocks
rather than lines, so neither an endless loop nor a missing newline grows memory
without limit.

Separate processes control lifetime. **They are not a security sandbox**: a
generated program runs with your own permissions. That is acceptable while the
block catalog can only compute and print, and must be revisited before blocks
reach files or the network.

Three export paths exist (all stage discovered runtime libraries):
- `ProjectExporter` writes a standalone Gradle project with the `application`
  plugin, wrapper, and any runtime JARs in `libs/`.
- `ApplicationBuilder` compiles with `BuildService` and writes a runnable JVM
  folder (app JAR, `kotlin-stdlib.jar`, runtime JARs, `run.bat` / `run.sh` and
  README). It requires Java 21+ on the target machine.
- `NativePackager` compiles and runs the JDK's `jpackage` (default `app-image`)
  to produce a self-contained folder with a native launcher and bundled Java
  runtime. OS installer types (`exe`, `msi`, `dmg`, `deb`, `rpm`) are supported
  when the platform packaging tools are installed. `kubi-ide` also configures
  Compose Multiplatform native distributions for packaging the IDE itself.

## Persistence and recovery

`ProjectFiles` writes `.kubi` JSON atomically (temporary file + move) and
validates schema/language versions, depth, size and duplicate IDs on load.
`AutosaveStore` keeps one best-effort recovery copy per project in
`~/.kubi/autosave/`, written every 15 seconds while the document is modified
and cleared on a successful save or explicit discard.

## Threads in the IDE

Editing runs on the UI thread. A run (or runnable-app build) happens on its own
thread; output readers append to the buffers, and a UI timer copies changes to
the window ten times a second, so a fast-printing program cannot flood the
interface.
