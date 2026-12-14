# Kubi language, version 1

This document defines what a Kubi program means. Where a rule says nothing
special, Kubi behaves like the Kotlin/JVM code it generates.

Status markers: **[working]** is implemented and tested. **[planned]** is
decided but not yet available in Kubi.

## 1. Program structure

A program is a tree of blocks with one root, the **Program** block. **[working]**

| Block shape | Produces a value? | Where it can go |
|---|---|---|
| Program (entry) | No | It is the root. It cannot be moved, copied or deleted. |
| Statement (action) | No | In an ordered statement sequence: the Program body, or inside a loop, branch or function. |
| Expression (value) | Yes | In exactly one typed input slot of another block. |
| Function definition | Declares a function | Only in the Program's **functions** section. |
| Parameter | Declares a parameter | Only in a Function's **parameters** section. |

A **Call** block whose function returns `Unit` (nothing) can also be placed
directly in a statement sequence, where it runs as an action.

A block's position on screen never affects execution. Only its place in the
tree does.

## 2. Execution order

- Statements run one after another, in the order shown. **[working]**
- Operands and call arguments are evaluated left to right, each exactly once. **[working]**
- An expression block sits in exactly one slot, so it cannot be shared between
  two places and its effects cannot run twice. Reusing a value goes through a
  variable, which stores the result once. **[working]**

## 3. Types

| Type | Meaning | Kotlin | In the block catalog |
|---|---|---|---|
| `Int` | whole number, 32-bit | `Int` | Number block **[working]** |
| `Double` | decimal number, 64-bit | `Double` | Decimal block **[working]** |
| `Boolean` | true or false | `Boolean` | True / false block **[working]** |
| `String` | text | `String` | Text block **[working]** |
| `Color` | packed `0xRRGGBB` color | `Int` (via `kubi.runtime.canvas.Color`) | Color / RGB color blocks **[working]** |
| `Unit` | no value | `Unit` | statements, and functions that give back nothing **[working]** |

**There are no implicit conversions.** `Int + Double` is an error, and dropping
a decimal into an arithmetic slot that already holds a whole number is refused
with an explanation. `Color` is distinct from `Int` in the editor so numbers and
colors cannot be swapped accidentally. Conversion blocks make numeric and text
conversions visible:

| Block | Kotlin | Accepted inputs |
|---|---|---|
| To decimal | `toDouble()` | `Int`, `Double` |
| To whole number | `toInt()` (drops the fraction) | `Int`, `Double` |
| To text | `toString()` | `Int`, `Double`, `Boolean`, `String`, `Color` |

All three are total: they never throw at runtime. **[working]**

### Literals

- `Int`: an optional sign and digits, from -2147483648 to 2147483647.
  Surrounding spaces are ignored. Anything else is an error. **[working]**
- `Double`: digits with an optional decimal point and exponent, finite only.
  `NaN` and `Infinity` cannot be entered as literals. **[working]**
- `Boolean`: chosen from `true` / `false` in a dropdown, never typed. **[working]**
- `String`: any text. The generator escapes it, so text is never read as Kotlin
  code. **[working]**

## 4. Operators

| Block | Operator | Operands → result | Notes |
|---|---|---|---|
| Add | `+` | `Int, Int → Int` or `Double, Double → Double` | **[working]** |
| Subtract | `-` | same pairs as Add | **[working]** |
| Multiply | `*` | same pairs as Add | **[working]** |
| Divide | `/` | same pairs as Add | see below |
| Join text | `+` | `String, String → String` | numbers need `To text` first **[working]** |
| Compare | `< <= > >=` | two `Int` or two `Double` → `Boolean` | **[working]** |
| Equals | `== !=` | two values of the same printable type → `Boolean` | `Double` follows IEEE 754 **[working]** |
| And / Or | `&& \|\|` | `Boolean, Boolean → Boolean` | short-circuit **[working]** |
| Not | `!` | `Boolean → Boolean` | **[working]** |

### Numeric behaviour

- `Int` arithmetic wraps around on overflow: `2147483647 + 1` is `-2147483648`.
  **[working]**
- `Int` division drops the fraction (rounds toward zero). Dividing an `Int` by
  zero stops the program with an error, and a literal zero divisor is reported
  in the editor (`division-by-zero`). **[working]**
- `Double` division by zero gives `Infinity`, `-Infinity` or `NaN`, and printing
  shows those words. **[working]**

## 5. Statements

### Print **[working]**

Writes one value of any type except `Unit`, followed by a new line.

### Variables **[working]**

- Declaring (`Declare variable`), reading (`Get`) and assigning (`Set variable`)
  are three different blocks.
- A declaration has a type, a name and a required initial value, so a variable
  can never be read before it has a value.
- A variable is visible from the statement after its declaration to the end of
  the sequence that contains it, including nested blocks.
- **Shadowing is not allowed.** A name that is already visible (including a
  parameter name) cannot be declared again. Sibling sequences may reuse a name.
- Reads and assignments refer to the declaring block's ID, not its name, so
  renaming never breaks them. Deleting a declaration keeps its uses and reports
  them as `unknown-variable`.
- A variable that is never reassigned is generated as `val`, otherwise `var`.
- Variable names must be non-blank and contain no control characters. Keywords,
  spaces, punctuation and leading digits are converted to safe, collision-free
  Kotlin identifiers (`when` → `when_`, `my score` → `my_score`, `2nd` → `_2nd`).

### If / else **[working]**

The condition must be `Boolean`. Only the chosen branch runs. Each branch is its
own sequence inside the block, so there is no "dangling else".

### Repeat **[working]**

`repeat (count)` runs its body `count` times. The count must be `Int`. Zero and
negative counts run it zero times, as Kotlin's `repeat` does. A negative literal
count produces a warning (`negative-repeat-count`).

### While **[working]**

`while (condition)` checks a `Boolean` condition before each iteration and runs
its body while it is true.

## 6. Functions **[working]**

- A Function block has a name, a return type (`Unit`, `Int`, `Double`,
  `Boolean` or `String`), a list of typed Parameters and its own body.
- Function names must be non-blank and unique within the program. Parameter
  names must be non-blank and unique within the function.
- Functions see their parameters and their own local variables. They do **not**
  see variables declared in `main` or in other functions; pass values as
  parameters.
- A `Call` block refers to its function by block ID and exposes one typed slot
  per parameter. If the function returns `Unit`, the call can be placed in a
  statement sequence as an action.
- `Return` can only be placed inside a function body. If the function returns a
  value, `Return` requires a value of that type; if it returns `Unit`, `Return`
  takes no value.
- A non-`Unit` function must return on every path: either a `Return` at the end
  of its body, or an `If / otherwise` with a non-empty `otherwise` where both
  branches return (`missing-return`).
- **Recursion is rejected.** Direct and mutual recursion are detected on the
  call graph and reported as `recursive-call` until deliberately supported.

## 7. Unfinished and invalid programs

- An unfinished program can always be edited and saved. **[working]**
- Run and export require a program with no errors. **[working]**
- The Kotlin preview of an unfinished or invalid program marks gaps with
  `/* missing */` and is flagged incomplete; it is never compiled. **[working]**
- Blocks from a missing library are kept exactly as they are and block the
  build. **[working]**

### Diagnostic codes

| Code | Severity | Meaning |
|---|---|---|
| `missing-input` | Error | A required slot is empty. |
| `type-mismatch` | Error | A value has the wrong type for its slot, operator, assignment or call. |
| `invalid-number` | Error | A number or decimal field is not a valid finite number. |
| `invalid-name` | Error | A variable, parameter or function name is blank or has control characters. |
| `misplaced-block` | Error | A block is used where its shape is not allowed. |
| `unknown-block` | Error | The block's library is not installed. |
| `unsupported-block-version` | Error | The block was saved by a different version of its library. |
| `unknown-part` | Error | A block has a slot or section its definition does not declare. |
| `empty-program` | Warning | The program has no statements and no functions yet. |
| `unknown-variable` | Error | A variable or parameter reference has no declaration (for example after deletion). |
| `variable-out-of-scope` | Error | A variable is read before its declaration or outside its sequence/function. |
| `duplicate-declaration` | Error | A variable declaration shadows a visible variable or parameter. |
| `division-by-zero` | Error | Literal `0` divisor in an `Int` division. |
| `negative-repeat-count` | Warning | A literal negative `repeat` count, which runs zero times. |
| `unknown-function` | Error | A call refers to a function that no longer exists. |
| `duplicate-function` | Error | Two functions share the same name. |
| `duplicate-parameter` | Error | Two parameters of one function share the same name. |
| `return-outside-function` | Error | A `Return` block sits outside a function. |
| `missing-return` | Error | A non-`Unit` function does not return on every path, or a `Return` lacks its value. |
| `recursive-call` | Error | A function calls itself directly or indirectly. |

Block libraries may add their own codes.

## 8. Growing the type model later

Types are currently a closed list (`KubiType`, including the canvas `Color`
type). Nullability, collections, generics and user types are deliberately left
out. When they are needed, `KubiType` becomes a sealed hierarchy (for example
`Nullable(of)`, `ListOf(element)`, `Named(id)`) and "does this value fit this
slot" becomes one assignability function, used by both placement and checking.
Kubi will not try to reproduce Kotlin's type checker: it only checks the types
its own blocks and approved runtime bridges can express.

## 9. Approved library calls

Blocks from registered libraries (such as `kubi.canvas`) may translate into
`LibraryCall` and `LibraryStatement` nodes. These carry a library-chosen
identifier (validated as a plain Kotlin identifier, never raw user text), typed
arguments, an optional receiver declaration ID, an optional trailing statement
body, and the imports they require. `TypeChecker` verifies that a receiver was
declared earlier in the same scope, and `KotlinGenerator` emits the imports
sorted and deduplicated.
