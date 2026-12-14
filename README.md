# Kubi

**Little blocks. Big ideas.** A visual coding playground powered by Kotlin/JVM.

Kubi has you build a program from blocks, shows the Kotlin it means, and
compiles and runs it in a real JVM process. It includes types (`Int`, `Double`,
`Boolean`, `String`, `Color`, `Unit`), operators and conversions, scoped
variables, `if/else`, `repeat` and `while` loops, reusable functions, and a
small 2D drawing and animation canvas — see
[what works and what doesn't yet](docs/status.md).

## Requirements

- A Java Development Kit, **version 21**.
- An internet connection for the first build, which downloads Gradle and
  libraries.

The build uses the included Gradle wrapper (Gradle 9.5.1), Kotlin 2.4.21 and
Compose Multiplatform 1.13.0. You don't need to install Gradle or Kotlin.
So far Kubi has only been run on Windows 11.

## Start Kubi

```
./gradlew :kubi-ide:run          # macOS and Linux
.\gradlew.bat :kubi-ide:run      # Windows
```

To open an example project at start:

```
.\gradlew.bat :kubi-ide:run --args="examples/add-two-numbers.kubi"
.\gradlew.bat :kubi-ide:run --args="examples/score.kubi"
.\gradlew.bat :kubi-ide:run --args="examples/double.kubi"
.\gradlew.bat :kubi-ide:run --args="examples/bouncing-ball.kubi"
```

## Make your first program

Goal: print the result of adding 10 and 20.

1. Click **Print** in the Blocks panel (under **Text**). It appears inside
   **Program**, with its value slot highlighted.
2. Click **Add**. It fills the slot, and its first number is now highlighted.
3. Click **Number**, then click **Number** again, to fill both sides.
4. Type `10` in the first number and `20` in the second.
5. Press **▶ Run**. The Output panel shows `30`.

You can also drag blocks from the panel and drop them where you want them, or
search the Blocks panel to filter by name or description.

What you built:

```
Program
  Print
    Add
      Number 10
      Number 20
```

The Kotlin that Kubi shows and runs:

```kotlin
fun main() {
    println(10 + 20)
}
```

## More examples

- **`examples/score.kubi`** — declares `score = 0`, repeats 5 times adding 2,
  then prints `"You win!"` if `score >= 10`, otherwise `"Try again."`.
- **`examples/double.kubi`** — defines `double(number: Int): Int` returning
  `number * 2`, then prints `double(21)` (`42`).
- **`examples/bouncing-ball.kubi`** — opens a 400×400 canvas, moves and bounces
  a blue ball in a 30 fps `Animate` loop, and nudges it with the Left/Right
  arrow keys. Close the canvas window to end the program.

New **Get**, **Set**, **Call** and canvas drawing blocks automatically pick the
variable, function or canvas in scope at the spot where you insert them; use the
dropdown on the block to change the target.

## Keyboard and multi-selection

| Keys | Action |
|---|---|
| Tab / Shift+Tab, then Enter | Move between blocks and buttons, and activate one |
| Ctrl+Click / Shift+Click | Add to / toggle selection, or select a range of sibling blocks |
| Delete or Backspace | Remove the selected block(s) |
| Alt+↑ / Alt+↓ | Move the selected action(s) up or down |
| Ctrl+C / Ctrl+X / Ctrl+V | Copy / cut / paste the selected block(s) |
| Ctrl+Z / Ctrl+Y or Ctrl+Shift+Z | Undo / redo |
| Ctrl+N / Ctrl+O | New / open |
| Ctrl+S / Ctrl+Shift+S | Save / save as |
| F5 / Shift+F5 | Run / stop |
| Escape | Clear the selection |

Bulk move, paste and delete apply as a single undo step. Kubi also autosaves
modified projects every 15 seconds to `~/.kubi/autosave/` and offers to recover
them on the next start.

## Export and packaging

- **Export Kotlin project** writes an ordinary Gradle project, with its own
  wrapper and instructions, into a new folder. If the program uses the canvas,
  the runtime JAR is placed in `libs/`. It needs no part of Kubi and builds with
  a JDK 21.
- **Build runnable app** compiles the program and writes a `<name>-app/` folder
  containing your application JAR, the Kotlin standard library, any runtime
  JARs, and `run.bat` / `run.sh` launch scripts. A Java 21+ runtime is required
  on the target computer.
- **Build native app** runs the JDK's `jpackage` to write a self-contained
  `<name>/` application image with a native launcher (`<name>.exe` on Windows)
  and a bundled Java runtime — no separate Java install is needed. Platform
  installers (`.msi`, `.dmg`, `.deb`) additionally need the OS packaging tools.
- To package the IDE itself, run `./gradlew :kubi-ide:packageDistributionForCurrentOS`.

## Tests

```
.\gradlew.bat test                                  # all tests
.\gradlew.bat :kubi-tooling:test -PverifyExport     # also builds an exported project
.\gradlew.bat :kubi-ide:test -PscreenshotDir=C:\tmp\shots
```

The tests compile and run real programs (including headless canvas rendering
and a `jpackage` app image), and the IDE tests drive the real interface without
opening a window. A full run takes a few minutes.

## Documentation

- [Language rules](docs/language.md)
- [Architecture](docs/architecture.md)
- [Project file format](docs/project-format.md)
- [Adding your own blocks](docs/extending.md)
- [Creative canvas runtime](docs/creative-runtime.md)
- [Status: working, limitations, milestones](docs/status.md)
