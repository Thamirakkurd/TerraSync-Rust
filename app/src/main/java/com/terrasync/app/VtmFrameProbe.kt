package com.terrasync.app

import org.oscim.layers.Layer
import org.oscim.map.Map as VtmMap
import org.oscim.renderer.GLViewport
import org.oscim.renderer.LayerRenderer
import java.util.concurrent.atomic.AtomicInteger

/**
 * Records when each map frame is drawn, for the performance test. VTM calls every layer's
 * update() once per drawn frame on the GL thread; while recording, this stores the time.
 * It never draws anything, and costs one volatile read per frame when idle.
 */
class VtmFrameProbe(vtmMap: VtmMap) : Layer(vtmMap) {

    private val times = LongArray(MAX_FRAMES)
    private val count = AtomicInteger(0)
    @Volatile private var recording = false

    init {
        mRenderer = object : LayerRenderer() {
            override fun update(v: GLViewport) {
                if (!recording) return
                val i = count.getAndIncrement()
                if (i < MAX_FRAMES) times[i] = System.nanoTime()
            }

            override fun render(v: GLViewport) {}
        }
    }

    fun start() {
        count.set(0)
        recording = true
    }

    /** Frame times (System.nanoTime) since [start]. */
    fun stop(): LongArray {
        recording = false
        val n = count.get().coerceAtMost(MAX_FRAMES)
        return times.copyOf(n)
    }

    private companion object {
        const val MAX_FRAMES = 20_000
    }
}
