# Status

## Milestones

### 1. First vertical slice: done

Blocks: Program, Print, Number, Add.

| Acceptance criterion | How it was checked |
|---|---|
| The desktop app launches | Started on Windows 11; example run there with F5 |
| Assemble the program from palette and editor | UI tests, by clicking, dragging and keyboard |
| Incompatible placements are refused with an explanation | UI and framework tests |
| Kotlin preview follows the document | UI tests |
| Generated code compiles | Integration tests |
| Run shows 30 | Integration and UI tests, and in the real window |
| Build and runtime failures are visible | UI test (build); integration test (runtime) |
| Save and reopen keep program and presentation | Project and UI tests |
| Undo and redo for insertion and property changes | Framework and UI tests |
| A problem focuses its block | UI test |

Stop was checked against a long-running program with a child process (both
ended), an endless printing loop (output stayed bounded), and a build in
progress.

### 2. Real control flow: done

- [x] Text, decimal and true/false literals
- [x] Subtract, multiply, divide; join text; conversions (`toInt`, `toDouble`, `toString`)
- [x] Comparisons (`< ≤ > ≥`), equality (`= ≠`) and boolean operations (`and`, `or`, `not`)
- [x] Declare, read and set variables, with scope diagnostics (no shadowing; ID-based references)
- [x] Kotlin name allocation (keywords, spaces, leading digits, collisions, `main`)
- [x] If/else, repeat and while
- [x] The "score" example ([`examples/score.kubi`](../examples/score.kubi)), shown as blocks and Kotlin below

Stop was verified with a hand-written `while (true)` loop, since a visual
`while` loop can now run forever too.

### 3. Functions and extensions: done

- [x] Function definitions, parameters, return values, calls (including `Unit` calls as actions)
- [x] Return-path checking and rejection of direct and mutual recursion
- [x] A sample external block library as its own module ([`:kubi-blocks-greetings`](../kubi-blocks-greetings))

The "double" example ([`examples/double.kubi`](../examples/double.kubi)):

```
Program
  Print
    Call double
      number: Number 21
  functions:
    Function double (gives back whole number)
      parameters:
        Parameter number (whole number)
      do:
        Return
          Multiply
            Get number
            Number 2
```

```kotlin
fun double(number: Int): Int {
    return number * 2
}

fun main() {
    println(double(21))
}
```

### Post-MVP items completed

- [x] **Build runnable application**: compiles and writes a JVM distribution
  folder (`lib/<name>.jar`, `lib/kotlin-stdlib.jar`, `run.bat`, `run.sh`,
  `README.md`). Verified by launching the packaged app with `java -cp`.
- [x] **Clipboard**: copy, cut and paste (toolbar and Ctrl+C / Ctrl+X / Ctrl+V),
  with fresh block IDs and internal variable/parameter/function references
  remapped to the copies.
- [x] **Autosave and recovery**: best-effort atomic snapshots every 15 seconds
  while modified, with a Recover / Discard prompt on startup.
- [x] **Multi-selection**: Ctrl+Click to toggle, Shift+Click for a sibling range;
  move, copy, cut, paste and delete apply to the selection as one undo step
  (`EditCommand.Batch` and `EditCommand.Reorder`).
- [x] **Creative canvas runtime**: [`:kubi-runtime-canvas`](../kubi-runtime-canvas)
  (pure JDK Java2D/Swing, headless-testable) and
  [`:kubi-blocks-canvas`](../kubi-blocks-canvas) for shapes, text, RGB/named
  colors, keyboard handlers, key state and animation. See
  [creative-runtime.md](creative-runtime.md) and
  [`examples/bouncing-ball.kubi`](../examples/bouncing-ball.kubi).
- [x] **Native app images and IDE packaging**: `NativePackager` runs `jpackage`
  (`app-image` with a bundled Java runtime, plus OS installer types when their
  tools are installed); `kubi-ide` configures Compose native distributions for
  `packageDistributionForCurrentOS`.

### Later

- [ ] OS installer binaries (`.msi`, `.dmg`, `.deb`) in CI, and a signed IDE release
- [ ] Recursion (currently rejected deliberately)
- [ ] Canvas sprites, sound and mouse input

## Creative example: "bouncing ball"

[`examples/bouncing-ball.kubi`](../examples/bouncing-ball.kubi) opens a canvas,
bounces a ball horizontally, and lets the user steer it:

```kotlin
import kubi.runtime.canvas.Canvas
import kubi.runtime.canvas.namedColor

fun main() {
    val canvas = Canvas(400, 400, "Bounce")
    var x = 200.0
    var dx = 4.0
    canvas.onKey("Right") {
        x = x + 10.0
    }
    canvas.onKey("Left") {
        x = x - 10.0
    }
    canvas.animate(30) {
        x = x + dx
        if (x > 370.0) {
            dx = 0.0 - dx
        }
        if (x < 30.0) {
            dx = 0.0 - dx
        }
        canvas.clear(namedColor("white"))
        canvas.circle(x, 200.0, 24.0, namedColor("blue"))
        canvas.text("Use Left and Right keys", 80.0, 40.0, 18.0, namedColor("black"))
    }
    println("Bouncing! Use Left and Right arrow keys, then close the window.")
}
```

## Milestone 2 example: "score"

Built visually in [`examples/score.kubi`](../examples/score.kubi):

```
Program
  Declare variable score (whole number) = Number 0
  Repeat Number 5 times
    do:
      Set variable score = Add (Get score) (Number 2)
  If / otherwise Compare (Get score) ≥ (Number 10)
    then:
      Print Text "You win!"
    otherwise:
      Print Text "Try again."
```

```kotlin
fun main() {
    var score = 0
    repeat(5) {
        score = score + 2
    }
    if (score >= 10) {
        println("You win!")
    } else {
        println("Try again.")
    }
}
```

`score` becomes `var` because it is assigned inside the loop; variables that are
never reassigned are generated as `val`.

## Current limitations

**Language**
- No implicit conversions: `Int + Double` requires an explicit `To decimal`
  block. Mixing them in arithmetic or comparisons is refused at drop time.
- No nullability, collections, generics or user-defined data types.
- Functions cannot access `main`'s local variables; pass values as parameters.
- Recursion is rejected (`recursive-call`).
- Definite-return analysis accepts `Return` at the end of a body or an
  `If / otherwise` where both branches return.

**Editor**
- Multi-selection supports sibling ranges (Shift+Click) and toggling
  (Ctrl+Click), but not drag-selection or discontiguous bulk property edits.
- No zoom or drag-resizable panels (panels can be hidden).
- Keyboard focus moves with Tab; there is no arrow-key movement through blocks.
- Screen readers have not been tested.
- A very wide or deeply nested program needs horizontal scrolling.

**Building and running**
- Each Run starts a fresh compiler process, which takes several seconds.
- Standard output and standard error share the Output panel.
- Console programs receive no stdin; canvas programs can read keyboard input in
  their window.
- The IDE can be packaged with `:kubi-ide:packageDistributionForCurrentOS`, but
  no installer has been published or signed.
- Not a sandbox: see [architecture](architecture.md#building-and-running).

**Export**
- **Export Kotlin project** and **Build runnable app** require Java 21+ on the
  machine that runs the result; **Build native app** bundles its own runtime.
- `app-image` needs only a JDK, while `.msi`/`.dmg`/`.deb` targets need the OS
  packaging tools (for example WiX on Windows).
- The folder name keeps only Latin letters and digits from the project name,
  and falls back to `kubi-project`.

**Platforms**
- Built and tested on Windows 11 only.

**Code**
- Text fields use Compose's older value-based `BasicTextField`, which is
  deprecated.
