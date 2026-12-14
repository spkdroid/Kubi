# The creative canvas runtime

Kubi includes a small creative runtime for drawing shapes, moving a character,
changing colors, responding to keyboard input, and playing simple animations.
It works inside the IDE and in exported Gradle projects and packaged apps.

## Modules

Neither module depends on the IDE:

- **[`:kubi-runtime-canvas`](../kubi-runtime-canvas)**: a zero-dependency
  Kotlin/JVM library built on JDK 21 Java2D and Swing.
- **[`:kubi-blocks-canvas`](../kubi-blocks-canvas)**: the block library
  (`kubi.canvas:*`), registered in the IDE alongside the core and greetings
  libraries.

## Blocks

| Block | Kind | What it does |
|---|---|---|
| Open canvas | Action | Declares `val canvas = Canvas(width, height, title)`. Must come first in `main`. |
| Color / RGB color | Value (`Color`) | A named color or `rgb(red, green, blue)` (each 0..255). |
| Clear canvas | Action | Fills the canvas with a color. |
| Draw circle / rectangle / line / text | Action | Draws at decimal coordinates with a color. |
| When key pressed | Container | Runs its body on key press (`Right`, `Left`, `Up`, `Down`, `Space`, `Enter`, `A`, `D`, `W`, `S`). |
| Key held down | Value (`Boolean`) | True while the chosen key is held, for smooth movement in `Animate`. |
| Animate | Container | Runs its body at `fps` (1..120) frames per second. |
| Close canvas | Action | Stops animation and closes the window. |

Colors have their own Kubi type (`Color`, backed by Kotlin `Int` as
`0xRRGGBB`), so a plain `Number` cannot be plugged into a color slot and vice
versa. Coordinates use `Double` (decimal numbers), consistent with Kubi's rule
of no implicit conversions.

## Runtime behavior

- Drawing methods enqueue commands under a lock and repaint on the Swing event
  thread, so key handlers and animation frames can safely draw from any thread.
- The command buffer is bounded (20,000 commands) so a loop that draws without
  clearing cannot exhaust memory.
- Closing the canvas window stops the animation timer and lets the JVM exit.
- In a headless environment (`GraphicsEnvironment.isHeadless()`), no window is
  opened; `renderToImage()` still rasterizes the scene, which is how automated
  tests verify actual pixels.

## Generated Kotlin and packaging

Library blocks translate into `LibraryStatement` and `LibraryCall` nodes in
`kubi-language`. Function names come from block definitions (validated as plain
identifiers), user text is escaped as `StringLiteral`s, and required imports
(`kubi.runtime.canvas.*`) are collected onto `KotlinSource.imports`.

`Toolchain` discovers runtime libraries from `META-INF/kubi/runtimes` marker
classes or `kubi-runtime-*.jar` on the classpath:

- **Run** passes them on the compiler and program classpaths.
- **Export Kotlin project** stages them into `libs/` and adds
  `implementation(fileTree("libs"))` to the generated build script.
- **Build runnable app** and **Build native app** bundle them into `lib/`.

## Out of scope

Physics, spritesheets, audio mixing, scene graphs, asset pipelines, mouse input,
and networking remain out of scope so this stays a small creative runtime rather
than a game engine.
