package kubi.runtime.canvas

import java.awt.BasicStroke
import java.awt.Color as AwtColor
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GraphicsEnvironment
import java.awt.RenderingHints
import java.awt.event.ActionListener
import java.awt.event.KeyEvent
import java.awt.image.BufferedImage
import java.util.concurrent.ConcurrentHashMap
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.KeyStroke
import javax.swing.SwingUtilities
import javax.swing.Timer

/** Marker class listed in META-INF/kubi/runtimes so Kubi can locate this runtime JAR. */
class RuntimeMarker

/** A packed RGB color (`0xRRGGBB`). */
typealias Color = Int

fun rgb(red: Int, green: Int, blue: Int): Color =
    ((red.coerceIn(0, 255)) shl 16) or ((green.coerceIn(0, 255)) shl 8) or (blue.coerceIn(0, 255))

fun namedColor(name: String): Color = when (name.trim().lowercase()) {
    "black" -> 0x000000
    "white" -> 0xFFFFFF
    "red" -> 0xE53935
    "green" -> 0x43A047
    "blue" -> 0x1E88E5
    "yellow" -> 0xFDD835
    "orange" -> 0xFB8C00
    "purple" -> 0x8E24AA
    "pink" -> 0xEC407A
    "cyan" -> 0x00ACC1
    "gray", "grey" -> 0x757575
    else -> 0x000000
}

/**
 * A small 2D drawing surface for Kubi programs.
 *
 * Drawing calls are buffered and painted on the Swing event thread, so they are
 * safe to call from key handlers and animation frames. In a headless environment
 * (such as an automated test) no window is opened, and [renderToImage] can still
 * render the current scene.
 */
class Canvas(width: Int, height: Int, title: String) {
    val width: Int = width.coerceIn(16, 4096)
    val height: Int = height.coerceIn(16, 4096)
    val title: String = title.take(120)

    private val lock = Any()
    private val commands = ArrayDeque<DrawCommand>()
    private val pressedKeys = ConcurrentHashMap.newKeySet<String>()
    private val headless = GraphicsEnvironment.isHeadless()

    @Volatile
    private var frame: JFrame? = null

    @Volatile
    private var timer: Timer? = null

    @Volatile
    private var tick: Int = 0

    fun clear(color: Color) = enqueue(DrawCommand.Clear(color))

    fun circle(x: Double, y: Double, radius: Double, color: Color) =
        enqueue(DrawCommand.Circle(x, y, radius.coerceAtLeast(0.0), color))

    fun rectangle(x: Double, y: Double, width: Double, height: Double, color: Color) =
        enqueue(DrawCommand.Rectangle(x, y, width.coerceAtLeast(0.0), height.coerceAtLeast(0.0), color))

    fun line(x1: Double, y1: Double, x2: Double, y2: Double, thickness: Double, color: Color) =
        enqueue(DrawCommand.Line(x1, y1, x2, y2, thickness.coerceAtLeast(1.0), color))

    fun text(value: String, x: Double, y: Double, size: Double, color: Color) =
        enqueue(DrawCommand.Text(value.take(500), x, y, size.coerceIn(6.0, 200.0), color))

    fun onKey(key: String, action: () -> Unit) {
        val vk = keyCode(key) ?: return
        val canvas = ensureFrame() ?: return
        val stroke = KeyStroke.getKeyStroke(vk, 0)
        canvas.rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(stroke, "kubi-$key-$action")
        canvas.rootPane.actionMap.put("kubi-$key-$action", object : javax.swing.AbstractAction() {
            override fun actionPerformed(e: java.awt.event.ActionEvent?) {
                action()
                canvas.repaint()
            }
        })
    }

    fun isKeyDown(key: String): Boolean = key.lowercase() in pressedKeys

    /** Runs [frame] repeatedly at [fps] (clamped to 1..120). Calling it again replaces the previous loop. */
    fun animate(fps: Int, frame: (tick: Int) -> Unit) {
        stopAnimation()
        val delay = (1000 / fps.coerceIn(1, 120)).coerceAtLeast(5)
        val surface = ensureFrame()
        val listener = ActionListener {
            val current = tick++
            frame(current)
            surface?.repaint()
        }
        val newTimer = Timer(delay, listener)
        newTimer.isRepeats = true
        timer = newTimer
        newTimer.start()
    }

    fun stopAnimation() {
        timer?.stop()
        timer = null
    }

    /** Stops animation and closes the window, if one is open. */
    fun close() {
        stopAnimation()
        frame?.let { surface -> SwingUtilities.invokeLater { surface.dispose() } }
        frame = null
    }

    /** Renders the buffered scene into an image. Works in headless environments too. */
    fun renderToImage(): BufferedImage {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val graphics = image.createGraphics()
        try {
            graphics.color = AwtColor(0xF6, 0xF5, 0xFB)
            graphics.fillRect(0, 0, width, height)
            paintCommands(graphics)
        } finally {
            graphics.dispose()
        }
        return image
    }

    /** Number of drawing commands currently buffered (useful for tests and debugging). */
    val pendingCommandCount: Int get() = synchronized(lock) { commands.size }

    private fun enqueue(command: DrawCommand) {
        synchronized(lock) {
            if (commands.size >= MAX_COMMANDS) commands.removeFirst()
            commands.addLast(command)
        }
        frame?.repaint()
    }

    private fun ensureFrame(): JFrame? {
        if (headless) return null
        frame?.let { return it }
        return try {
            var created: JFrame? = null
            SwingUtilities.invokeAndWait {
                if (frame != null) {
                    created = frame
                    return@invokeAndWait
                }
                val surface = object : JPanel() {
                    override fun paintComponent(g: Graphics) {
                        super.paintComponent(g)
                        paintCommands(g as Graphics2D)
                    }
                }.apply {
                    preferredSize = Dimension(width, height)
                    background = AwtColor(0xF6, 0xF5, 0xFB)
                    isFocusable = true
                }
                val window = JFrame(title).apply {
                    defaultCloseOperation = JFrame.DISPOSE_ON_CLOSE
                    contentPane.add(surface)
                    pack()
                    setLocationRelativeTo(null)
                    addWindowListener(object : java.awt.event.WindowAdapter() {
                        override fun windowClosed(e: java.awt.event.WindowEvent?) {
                            stopAnimation()
                            pressedKeys.clear()
                            frame = null
                        }
                    })
                    isVisible = true
                }
                val inputMap = window.rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                for (vk in TRACKED_KEYS) {
                    val name = keyName(vk) ?: continue
                    inputMap.put(KeyStroke.getKeyStroke(vk, 0), "down-$name")
                    inputMap.put(KeyStroke.getKeyStroke(vk, 0, true), "up-$name")
                    window.rootPane.actionMap.put("down-$name", object : javax.swing.AbstractAction() {
                        override fun actionPerformed(e: java.awt.event.ActionEvent?) {
                            pressedKeys += name
                        }
                    })
                    window.rootPane.actionMap.put("up-$name", object : javax.swing.AbstractAction() {
                        override fun actionPerformed(e: java.awt.event.ActionEvent?) {
                            pressedKeys -= name
                        }
                    })
                }
                surface.requestFocusInWindow()
                frame = window
                created = window
            }
            created
        } catch (_: Exception) {
            null
        }
    }

    private fun paintCommands(g: Graphics2D) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val snapshot = synchronized(lock) { commands.toList() }
        for (command in snapshot) {
            g.color = AwtColor(command.color or 0xFF000000.toInt())
            when (command) {
                is DrawCommand.Clear -> g.fillRect(0, 0, width, height)
                is DrawCommand.Circle -> {
                    val r = command.radius
                    g.fillOval((command.x - r).toInt(), (command.y - r).toInt(), (2 * r).toInt(), (2 * r).toInt())
                }
                is DrawCommand.Rectangle ->
                    g.fillRect(command.x.toInt(), command.y.toInt(), command.width.toInt(), command.height.toInt())
                is DrawCommand.Line -> {
                    g.stroke = BasicStroke(command.thickness.toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                    g.drawLine(command.x1.toInt(), command.y1.toInt(), command.x2.toInt(), command.y2.toInt())
                }
                is DrawCommand.Text -> {
                    g.font = Font(Font.SANS_SERIF, Font.PLAIN, command.size.toInt())
                    g.drawString(command.value, command.x.toFloat(), command.y.toFloat())
                }
            }
        }
    }

    private sealed interface DrawCommand {
        val color: Color

        data class Clear(override val color: Color) : DrawCommand
        data class Circle(val x: Double, val y: Double, val radius: Double, override val color: Color) : DrawCommand
        data class Rectangle(
            val x: Double,
            val y: Double,
            val width: Double,
            val height: Double,
            override val color: Color,
        ) : DrawCommand
        data class Line(
            val x1: Double,
            val y1: Double,
            val x2: Double,
            val y2: Double,
            val thickness: Double,
            override val color: Color,
        ) : DrawCommand
        data class Text(
            val value: String,
            val x: Double,
            val y: Double,
            val size: Double,
            override val color: Color,
        ) : DrawCommand
    }

    private companion object {
        const val MAX_COMMANDS = 20_000

        val TRACKED_KEYS: List<Int> = listOf(
            KeyEvent.VK_RIGHT, KeyEvent.VK_LEFT, KeyEvent.VK_UP, KeyEvent.VK_DOWN,
            KeyEvent.VK_SPACE, KeyEvent.VK_ENTER, KeyEvent.VK_ESCAPE,
        ) + ('A'..'Z').map { it.code } + ('0'..'9').map { it.code }

        fun keyCode(key: String): Int? = when (key.trim().lowercase()) {
            "right", "arrowright" -> KeyEvent.VK_RIGHT
            "left", "arrowleft" -> KeyEvent.VK_LEFT
            "up", "arrowup" -> KeyEvent.VK_UP
            "down", "arrowdown" -> KeyEvent.VK_DOWN
            "space", " " -> KeyEvent.VK_SPACE
            "enter", "return" -> KeyEvent.VK_ENTER
            "escape", "esc" -> KeyEvent.VK_ESCAPE
            else -> key.trim().singleOrNull()?.uppercaseChar()?.let { c ->
                if (c in 'A'..'Z' || c in '0'..'9') c.code else null
            }
        }

        fun keyName(vk: Int): String? = when (vk) {
            KeyEvent.VK_RIGHT -> "right"
            KeyEvent.VK_LEFT -> "left"
            KeyEvent.VK_UP -> "up"
            KeyEvent.VK_DOWN -> "down"
            KeyEvent.VK_SPACE -> "space"
            KeyEvent.VK_ENTER -> "enter"
            KeyEvent.VK_ESCAPE -> "escape"
            else -> KeyEvent.getKeyText(vk).lowercase().takeIf { it.length == 1 }
        }
    }
}
