package com.binaryunit.aodled

import com.binaryunit.aodled.config.Animation
import com.binaryunit.aodled.config.LightConfig
import com.binaryunit.aodled.config.PULSE_PERIODS
import com.binaryunit.aodled.config.Pulse
import com.binaryunit.aodled.config.flashesFast
import com.binaryunit.aodled.config.Style
import com.binaryunit.aodled.render.PULSE_DARK_MS
import com.binaryunit.aodled.render.PULSE_PERIOD_MS
import com.binaryunit.aodled.render.RIPPLE_PERIOD_MS
import com.binaryunit.aodled.render.ROTATE_PERIOD_MS
import com.binaryunit.aodled.render.FRAME_MS
import com.binaryunit.aodled.render.PULSE_FRAME_MS
import com.binaryunit.aodled.render.animFrame
import com.binaryunit.aodled.render.animPhase
import com.binaryunit.aodled.render.dimFactor
import com.binaryunit.aodled.render.effectiveAnimation
import com.binaryunit.aodled.render.framesPer
import com.binaryunit.aodled.render.glowAlpha
import com.binaryunit.aodled.render.glowRadius
import com.binaryunit.aodled.render.pulseAlpha
import com.binaryunit.aodled.render.pulseFor
import com.binaryunit.aodled.render.pulseFrameDelay
import com.binaryunit.aodled.render.RIPPLE_SPREAD
import com.binaryunit.aodled.render.rippleRadius
import com.binaryunit.aodled.render.rippleWaves
import com.binaryunit.aodled.render.RADAR_PERIOD_MS
import com.binaryunit.aodled.render.RADAR_SPREAD
import com.binaryunit.aodled.render.radarRadius
import com.binaryunit.aodled.render.radarWaves
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationTest {
    @Test fun `dot motion becomes pulse`() {
        assertEquals(Animation.PULSE, effectiveAnimation(Style.DOT, Animation.MOTION))
        assertEquals(Animation.MOTION, effectiveAnimation(Style.RING, Animation.MOTION))
        assertEquals(Animation.MOTION, effectiveAnimation(Style.EDGES, Animation.MOTION))
        assertEquals(Animation.OFF, effectiveAnimation(Style.DOT, Animation.OFF))
    }

    @Test fun `ripple is always in motion`() {
        for (a in Animation.entries) assertEquals(Animation.MOTION, effectiveAnimation(Style.RIPPLE, a))
    }

    @Test fun `ripple keeps the owner's timing`() {
        assertEquals(2840L, RIPPLE_PERIOD_MS)
    }

    @Test fun `ripple rings are born small at full brightness, then grow and fade`() {
        val first = rippleWaves(0).single()
        assertEquals(0f, first.growth, 0.001f)
        assertEquals(1f, first.alpha, 0.001f)
        val later = rippleWaves(700)
        assertTrue(later.size >= 2)
        assertTrue(later.zipWithNext().all { (old, young) -> old.growth > young.growth && old.alpha < young.alpha })
    }

    @Test fun `ripple rings go from the first ring out to the spread, so every size looks the same`() {
        assertEquals(40f, rippleRadius(40f, 0f), 0.001f)
        assertEquals(40f * RIPPLE_SPREAD, rippleRadius(40f, 1f), 0.001f)
        assertEquals(rippleRadius(40f, 0.5f) * 3, rippleRadius(120f, 0.5f), 0.001f)
    }

    @Test fun `ripple is dark during the pause and starts again after it`() {
        assertTrue(rippleWaves(RIPPLE_PERIOD_MS - 1).isEmpty())
        assertEquals(1f, rippleWaves(RIPPLE_PERIOD_MS).single().alpha, 0.001f)
    }

    @Test fun `radar is always in motion`() {
        for (a in Animation.entries) assertEquals(Animation.MOTION, effectiveAnimation(Style.RADAR, a))
    }

    @Test fun `radar keeps the owner's timing`() {
        assertEquals(1995L, RADAR_PERIOD_MS)
    }

    @Test fun `radar arcs are born small at full brightness, then grow and fade`() {
        val first = radarWaves(0).single()
        assertEquals(0f, first.growth, 0.001f)
        assertEquals(1f, first.alpha, 0.001f)
        val later = radarWaves(500)
        assertTrue(later.size >= 2)
        assertTrue(later.zipWithNext().all { (old, young) -> old.growth > young.growth && old.alpha < young.alpha })
    }

    @Test fun `radar arcs go from the first arc out to the spread, so every size looks the same`() {
        assertEquals(40f, radarRadius(40f, 0f), 0.001f)
        assertEquals(40f * RADAR_SPREAD, radarRadius(40f, 1f), 0.001f)
        assertEquals(radarRadius(40f, 0.5f) * 3, radarRadius(120f, 0.5f), 0.001f)
    }

    @Test fun `radar is dark during the pause and starts again after it`() {
        assertTrue(radarWaves(RADAR_PERIOD_MS - 1).isEmpty())
        assertEquals(1f, radarWaves(RADAR_PERIOD_MS).single().alpha, 0.001f)
    }

    @Test fun `pulse fades fully out, holds black, fades back`() {
        val fade = (PULSE_PERIOD_MS - PULSE_DARK_MS) / 2
        assertEquals(1f, pulseAlpha(0), 0.001f)
        assertEquals(0f, pulseAlpha(fade), 0.001f)
        assertEquals(0f, pulseAlpha(fade + PULSE_DARK_MS / 2), 0.001f)
        assertEquals(0f, pulseAlpha(fade + PULSE_DARK_MS - 1), 0.01f)
        assertEquals(1f, pulseAlpha(PULSE_PERIOD_MS), 0.001f)
    }

    @Test fun `default pulse is the old one`() {
        for (t in 0L until 9000L step 37) assertEquals(pulseAlpha(t), pulseAlpha(t, Pulse()), 0f)
        assertEquals(PULSE_PERIOD_MS, Pulse().periodMs)
        assertEquals(0L, Pulse().pauseMs)
    }

    @Test fun `a faster pulse scales the whole blink`() {
        val p = Pulse(periodMs = 1000)
        assertEquals(1f, pulseAlpha(0, p), 0.001f)
        assertEquals(0f, pulseAlpha(500, p), 0.001f)                           // middle of the dark hold
        assertEquals(1f, pulseAlpha(1000, p), 0.001f)
        assertEquals(pulseAlpha(1000, Pulse()), pulseAlpha(250, p), 0.001f)  // same shape, a quarter the time
    }

    @Test fun `bursts blink the set number of times, then stay dark for the pause`() {
        val p = Pulse(periodMs = 1000, blinks = 3, pauseMs = 5000)
        val fade = (1000 - 1000 * PULSE_DARK_MS / PULSE_PERIOD_MS) / 2
        assertEquals(1f, pulseAlpha(0, p), 0.001f)
        assertEquals(1f, pulseAlpha(1000, p), 0.001f)
        assertEquals(1f, pulseAlpha(2000, p), 0.001f)                          // third and last blink
        assertEquals(0f, pulseAlpha(2000 + fade, p), 0.001f)                   // it fades out and the pause begins
        assertEquals(0f, pulseAlpha(3000, p), 0f)                              // where a fourth blink would be
        assertEquals(0f, pulseAlpha(2000 + fade + 4999, p), 0f)
        assertEquals(1f, pulseAlpha(2000 + fade + 5000, p), 0.001f)            // next burst
    }

    @Test fun `frames run during a burst and wait out the pause`() {
        val p = Pulse(periodMs = 1000, blinks = 2, pauseMs = 10_000)
        val burst = 1000 + (1000 - 1000 * PULSE_DARK_MS / PULSE_PERIOD_MS) / 2
        assertEquals(PULSE_FRAME_MS, pulseFrameDelay(0, p))
        assertEquals(PULSE_FRAME_MS, pulseFrameDelay(burst - 1, p))
        assertEquals(10_000L, pulseFrameDelay(burst, p))
        assertEquals(4_000L, pulseFrameDelay(burst + 6_000, p))
        assertEquals(PULSE_FRAME_MS, pulseFrameDelay(burst + 10_000, p))
        assertEquals(PULSE_FRAME_MS, pulseFrameDelay(123_456, Pulse()))        // no pause, outside the dark hold
    }

    @Test fun `dark hold skips to the fade back in after one frame`() {
        val p = Pulse(periodMs = 1000)
        assertEquals(PULSE_FRAME_MS, pulseFrameDelay(424, p))
        assertEquals(150L, pulseFrameDelay(425, p))
        assertEquals(135L, pulseFrameDelay(440, p))
        assertEquals(PULSE_FRAME_MS, pulseFrameDelay(575, p))
    }

    @Test fun `more than 3 flashes a second gets the warning`() {
        assertTrue(Pulse(periodMs = 300).flashesFast())
        assertFalse(Pulse(periodMs = 500).flashesFast())
        assertFalse(Pulse().flashesFast())
        assertEquals(100L, PULSE_PERIODS.first())
        assertTrue(Pulse().periodMs in PULSE_PERIODS)
    }

    @Test fun `only Pulse uses the pulse settings, dot motion keeps the old pulse`() {
        val custom = Pulse(periodMs = 500, blinks = 2, pauseMs = 60_000)
        assertEquals(custom, pulseFor(LightConfig(animation = Animation.PULSE, pulse = custom)))
        assertEquals(Pulse(), pulseFor(LightConfig(style = Style.DOT, animation = Animation.MOTION, pulse = custom)))
    }

    @Test fun `frame counts whole frames and wraps after a lap`() {
        val frames = framesPer(ROTATE_PERIOD_MS)
        assertEquals(60, frames)                                               // the comet's 12 segments are a fifth
        assertEquals(0, animFrame(0, ROTATE_PERIOD_MS))
        assertEquals(0, animFrame(FRAME_MS - 1, ROTATE_PERIOD_MS))
        assertEquals(1, animFrame(FRAME_MS, ROTATE_PERIOD_MS))
        assertEquals(frames - 1, animFrame(frames * FRAME_MS - 1, ROTATE_PERIOD_MS))
        assertEquals(0, animFrame(frames * FRAME_MS, ROTATE_PERIOD_MS))
    }

    @Test fun `glow scales with thickness within bounds`() {
        assertEquals(4f, glowRadius(1f), 0.001f)
        assertEquals(6f, glowRadius(2f), 0.001f)
        assertEquals(24f, glowRadius(20f), 0.001f)
    }

    @Test fun `timeout dims to 40% at 5 minutes and to a 30% floor at 60`() {
        assertEquals(1f, dimFactor(299_999), 0f)
        assertEquals(0.4f, dimFactor(300_000), 0.001f)
        assertEquals(0.4f, dimFactor(3_599_999), 0.001f)
        assertEquals(0.3f, dimFactor(3_600_000), 0.001f)
        assertEquals(0.3f, dimFactor(Long.MAX_VALUE), 0.001f)
    }

    @Test fun `aod glow is tighter and full strength`() {
        assertEquals(5f, glowRadius(5f, aod = true), 0.001f)
        assertEquals(4f, glowRadius(1f, aod = true), 0.001f)
        assertEquals(1f, glowAlpha(aod = true), 0.001f)
        assertEquals(0.7f, glowAlpha(aod = false), 0.001f)
    }

    @Test fun `rotation is quick`() = assertEquals(true, com.binaryunit.aodled.render.ROTATE_PERIOD_MS <= 2000L)

    @Test fun `phase repeats exactly every cycle`() {
        for (t in 0L until 3000L step 7) assertEquals(animPhase(t, 1500), animPhase(t + 1500 * 41, 1500))
    }

    @Test fun `phase steps by whole frames within the cycle`() {
        val phases = (0L until 1500L).map { animPhase(it, 1500) }.toSet()
        assertTrue(phases.all { it % FRAME_MS == 0L && it < 1500 })
        assertEquals(1500 / FRAME_MS + 1, phases.size.toLong())               // 0, 33, …, 1485: one shape per frame
    }

    @Test fun `phase never runs ahead of the clock`() {
        for (t in 0L until 1500L) assertTrue(animPhase(t, 1500) in t - FRAME_MS + 1..t)
    }
}
