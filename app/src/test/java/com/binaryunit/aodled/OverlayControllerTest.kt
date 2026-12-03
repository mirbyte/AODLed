package com.binaryunit.aodled

import com.binaryunit.aodled.config.Offset
import com.binaryunit.aodled.render.CHARGE_MS
import com.binaryunit.aodled.service.LINGER_MS
import com.binaryunit.aodled.service.Light
import com.binaryunit.aodled.service.OverlayController
import com.binaryunit.aodled.service.Scheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Runs posted tasks in simulated time: [advance] fires everything due up to and including the new time. [sleep] is
 * deep sleep: real time ([realNow]) moves on, but posted delays count uptime and stand still.
 */
private class FakeScheduler : Scheduler {
    private class Pending(val due: Long, val seq: Long, val task: Runnable)

    private val pending = mutableListOf<Pending>()
    private var seq = 0L
    private var now = 0L
    private var slept = 0L

    fun realNow() = now + slept

    fun sleep(ms: Long) {
        slept += ms
    }

    override fun post(task: Runnable, delayMs: Long) {
        pending += Pending(now + delayMs, seq++, task)
    }

    override fun cancel(task: Runnable) {
        pending.removeAll { it.task === task }
    }

    fun advance(ms: Long) {
        val end = now + ms
        while (true) {
            val next = pending.filter { it.due <= end }.minWithOrNull(compareBy({ it.due }, { it.seq })) ?: break
            pending -= next
            now = next.due
            next.task.run()
        }
        now = end
    }
}

private class FakeHost : OverlayController.Host {
    val events = mutableListOf<String>()
    val brightnesses = mutableListOf<Float>()
    var light = Light.STILL
    var frameDelay = 33L

    override fun coverUp() { events += "up" }
    override fun coverDown() { events += "down" }
    override fun draw(offset: Offset, brightness: Float): Light {
        events += "draw ${offset.dx}"
        brightnesses += brightness
        return light
    }
    override fun frame(): Long { events += "frame"; return frameDelay }
}

class OverlayControllerTest {
    private val host = FakeHost()
    private val clock = FakeScheduler()
    private var offsets = 0
    private val c = OverlayController(host, clock, clock::realNow) { Offset(++offsets, 0) }   // offsets 1, 2, 3, …

    private fun draws() = host.events.filter { it.startsWith("draw") }
    private fun frames() = host.events.count { it == "frame" }

    @Test fun `screen off puts the cover up and draws`() {
        c.screen(false)
        assertEquals(listOf("up", "draw 1"), host.events)
    }

    @Test fun `screen on hides after the linger`() {
        c.screen(false); c.screen(true); clock.advance(99)
        assertFalse("down" in host.events)
        clock.advance(1)
        assertEquals("down", host.events.last())
    }

    @Test fun `repeated screen off adds the cover once`() {
        c.screen(false); c.screen(false)
        assertEquals(1, host.events.count { it == "up" })
        assertTrue(draws().all { it == "draw 1" })
    }

    @Test fun `screen off during the linger keeps the cover`() {
        c.screen(false); c.screen(true); clock.advance(50); c.screen(false); clock.advance(1000)
        assertFalse("down" in host.events)
        assertEquals(1, host.events.count { it == "up" })
    }

    @Test fun `charged redraws now and again when the burst ends`() {
        host.light = Light.STILL; c.screen(false)
        c.charged()
        assertEquals(2, draws().size)
        clock.advance(CHARGE_MS - 1)
        assertEquals(2, draws().size)
        clock.advance(1)
        assertEquals(3, draws().size)
    }

    @Test fun `refresh while the cover is down draws nothing`() {
        c.refresh()
        assertTrue(host.events.isEmpty())
    }

    @Test fun `still light runs no frames`() {
        host.light = Light.STILL; c.screen(false); clock.advance(1000)
        assertEquals(0, frames())
    }

    @Test fun `animated light runs frames until the cover goes`() {
        host.light = Light.ANIMATED; c.screen(false); clock.advance(1000)
        assertTrue(frames() > 0)
        c.screen(true); clock.advance(LINGER_MS)
        val before = frames()
        clock.advance(1000)
        assertEquals(before, frames())
    }

    @Test fun `first light after a placement change is exact, then shifts`() {
        c.placementChanged(); host.light = Light.STILL; c.screen(false)
        assertEquals("draw 0", draws().last())
        clock.advance(180_000)
        assertEquals("draw 1", draws().last())
    }

    @Test fun `exact show is used once`() {
        c.placementChanged(); host.light = Light.STILL; c.screen(false)
        c.screen(true); clock.advance(LINGER_MS); c.screen(false)
        assertEquals("draw 1", draws().last())
    }

    @Test fun `a lock with nothing lit doesn't use up the exact show`() {
        c.placementChanged(); host.light = Light.OFF; c.screen(false)
        c.screen(true); clock.advance(LINGER_MS)
        host.light = Light.STILL; c.screen(false)
        assertEquals("draw 0", draws().last())
    }

    @Test fun `light arriving later in the lock is still exact`() {
        c.placementChanged(); host.light = Light.OFF; c.screen(false)
        host.light = Light.STILL; c.refresh()
        assertEquals("draw 0", draws().last())
    }

    @Test fun `untouched light shifts after 3 minutes`() {
        host.light = Light.STILL; c.screen(false); clock.advance(179_999)
        assertEquals("draw 1", draws().last())
        clock.advance(1)
        assertEquals("draw 2", draws().last())
    }

    @Test fun `refreshes don't postpone the shift`() {
        host.light = Light.STILL; c.screen(false)
        repeat(30) { clock.advance(120_000); c.refresh() }                // one hour, a refresh every 2 min
        assertEquals("draw 21", draws().last())                           // cover-up offset + a shift every 3 min
    }

    @Test fun `shift resumes after the light comes back`() {
        host.light = Light.STILL; c.screen(false)
        host.light = Light.OFF; c.refresh()
        host.light = Light.STILL; c.refresh(); clock.advance(180_000)
        assertEquals("draw 2", draws().last())
    }

    @Test fun `next cover cycle shifts after 3 minutes`() {
        host.light = Light.STILL; c.screen(false); c.screen(true); clock.advance(LINGER_MS)
        c.screen(false); clock.advance(180_000)                          // offset 2 at cover-up, then a shift
        assertEquals("draw 3", draws().last())
    }

    @Test fun `no shift while nothing is lit`() {
        host.light = Light.OFF; c.screen(false); clock.advance(600_000)
        assertEquals(listOf("draw 1"), draws())
    }

    @Test fun `in deep sleep a tick shifts once 3 real minutes have passed`() {
        host.light = Light.STILL; c.screen(false)
        clock.sleep(179_999); c.tick()
        assertEquals("draw 1", draws().last())
        clock.sleep(1); c.tick()
        assertEquals("draw 2", draws().last())
        clock.sleep(60_000); c.tick()                                    // the 3 minutes start again
        assertEquals("draw 2", draws().last())
    }

    @Test fun `a tick shift restarts the timer, so they never both shift`() {
        host.light = Light.STILL; c.screen(false)
        clock.advance(120_000); clock.sleep(60_000); c.tick()            // 3 real minutes, 2 of them awake
        assertEquals("draw 2", draws().last())
        clock.advance(179_999)
        assertEquals("draw 2", draws().last())
        clock.advance(1)
        assertEquals("draw 3", draws().last())
    }

    @Test fun `no tick shift while nothing is lit`() {
        host.light = Light.OFF; c.screen(false); clock.sleep(600_000); c.tick()
        assertEquals(listOf("draw 1"), draws())
    }

    @Test fun `ticks redraw only for a brightness change or burn-in shift`() {
        c.screen(false)
        clock.sleep(180_000); c.tick()
        clock.sleep(119_999); c.tick()
        assertEquals(listOf(1f, 1f), host.brightnesses)
        clock.sleep(1); c.tick(); c.tick()
        assertEquals(listOf(1f, 1f, 0.4f), host.brightnesses)
        clock.sleep(3_300_000); c.tick(); c.tick()
        assertEquals(listOf(1f, 1f, 0.4f, 0.3f), host.brightnesses)
        assertEquals(listOf("draw 1", "draw 2", "draw 2", "draw 3"), draws())
    }

    @Test fun `a late light uses cover age and a new cover resets brightness`() {
        host.light = Light.OFF; c.screen(false)
        clock.sleep(3_600_000); c.tick()
        host.light = Light.STILL; c.refresh()
        c.screen(true); clock.advance(LINGER_MS); c.screen(false)
        assertEquals(listOf(1f, 0.3f, 1f), host.brightnesses)
    }

    @Test fun `a tick with the cover down does nothing`() {
        clock.sleep(600_000); c.tick()
        assertTrue(host.events.isEmpty())
    }

    @Test fun `frames wait as long as the host asks`() {
        host.light = Light.ANIMATED; host.frameDelay = 10_000; c.screen(false); clock.advance(9_999)
        assertEquals(1, frames())
        clock.advance(1)
        assertEquals(2, frames())
    }

    @Test fun `light turning off stops frames and shifts`() {
        host.light = Light.ANIMATED; c.screen(false); clock.advance(1000)
        host.light = Light.OFF; c.refresh()
        val before = host.events.toList()
        clock.advance(600_000)
        assertEquals(before, host.events)
    }

    @Test fun `stop takes the cover down and cancels everything`() {
        host.light = Light.ANIMATED; c.screen(false); clock.advance(100)
        c.stop()
        assertEquals("down", host.events.last())
        val before = host.events.toList()
        clock.advance(600_000)
        assertEquals(before, host.events)
    }
}
