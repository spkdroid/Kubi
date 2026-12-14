package kubi.runtime.canvas

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CanvasTest {

    @Test
    fun `colors are packed as RGB and clamped`() {
        assertEquals(0xFF0000, rgb(255, 0, 0))
        assertEquals(0x00FF00, rgb(0, 300, 0))
        assertEquals(0x0000FF, rgb(-5, 0, 255))
        assertEquals(0x1E88E5, namedColor("Blue"))
    }

    @Test
    fun `drawing commands render pixels headlessly`() {
        val canvas = Canvas(100, 100, "Test")
        canvas.clear(namedColor("white"))
        canvas.rectangle(0.0, 0.0, 20.0, 20.0, namedColor("black"))
        canvas.circle(50.0, 50.0, 10.0, namedColor("blue"))

        val image = canvas.renderToImage()
        assertEquals(0xFFFFFF, image.getRGB(90, 90) and 0xFFFFFF)
        assertEquals(0x000000, image.getRGB(5, 5) and 0xFFFFFF)
        assertEquals(0x1E88E5, image.getRGB(50, 50) and 0xFFFFFF)
        assertEquals(0xFFFFFF, image.getRGB(20, 50) and 0xFFFFFF)
        canvas.close()
    }

    @Test
    fun `animate runs frames until stopped`() {
        val canvas = Canvas(80, 80, "Anim")
        val latch = CountDownLatch(3)
        canvas.animate(60) { tick ->
            canvas.clear(namedColor("black"))
            canvas.circle(10.0 + tick, 40.0, 5.0, namedColor("red"))
            latch.countDown()
        }
        assertTrue(latch.await(5, TimeUnit.SECONDS), "animation did not tick")
        canvas.close()
        assertTrue(canvas.pendingCommandCount >= 3)
    }
}
