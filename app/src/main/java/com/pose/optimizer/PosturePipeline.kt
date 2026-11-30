package com.pose.optimizer

import kotlin.math.hypot

/** Owned exclusively by the camera analysis executor. */
class PosturePipeline(private val window: Int, private val fps: Int) {
    data class Update(val progress: Int, val features: FloatArray?, val visible: Boolean)

    private val raw = ArrayDeque<FeatureExtractor.FrameLandmarks>()
    private val calibration = ArrayList<FeatureExtractor.FrameLandmarks>()
    private val torsos = ArrayDeque<Float>()
    private var side: String? = null
    private var facing = 1f
    private var imageSize: Pair<Int, Int>? = null

    fun reset() {
        raw.clear()
        calibration.clear()
        torsos.clear()
        side = null
        facing = 1f
        imageSize = null
    }

    fun add(frame: FeatureExtractor.FrameLandmarks, width: Int, height: Int): Update {
        if (imageSize != null && imageSize != (width to height)) reset()
        imageSize = width to height
        if (raw.size == window) raw.removeFirst()
        raw.addLast(frame)
        var calibratedNow = false
        if (side == null && frame.detected) {
            calibration.add(frame)
            if (calibration.size >= minOf(2 * fps, window)) {
                side = FeatureExtractor.chooseSide(calibration)
                val canonical = calibration.map {
                    FeatureExtractor.canonicalize(it, width, height, side!!, 1f)
                }
                facing = FeatureExtractor.estimateFacing(canonical)
                canonical.forEach {
                    torsos.addLast(hypot(it.pts[2][0] - it.pts[5][0], it.pts[2][1] - it.pts[5][1]))
                }
                calibration.clear()
                calibratedNow = true
            }
        }
        val visible = frame.detected
        val progress = minOf(raw.size * 100 / window,
            if (side != null) 100 else calibration.size * 100 / minOf(2 * fps, window))
        val useSide = side ?: return Update(progress, null, visible)
        val canonical = raw.map { FeatureExtractor.canonicalize(it, width, height, useSide, facing) }
        val latest = canonical.last()
        if (visible && !calibratedNow) {
            torsos.addLast(hypot(latest.pts[2][0] - latest.pts[5][0], latest.pts[2][1] - latest.pts[5][1]))
            if (torsos.size > 60 * fps) torsos.removeFirst()
        }
        // Match canonical_points: hold the last pose through gaps and backfill leading gaps.
        var held = canonical.firstOrNull { it.detected }?.pts
        val points = canonical.map { c ->
            if (c.detected) held = c.pts
            held ?: c.pts
        }
        if (raw.size < window) return Update(progress, null, visible)
        if (!visible || raw.count { it.detected }.toFloat() / window < 0.6f) {
            return Update(progress, null, false)
        }
        val ref = FeatureExtractor.median(torsos.toList()).coerceAtLeast(1e-3f)
        val flat = FloatArray(window * FeatureExtractor.NUM_FEATURES)
        var prev: FloatArray? = null
        canonical.forEachIndexed { i, c ->
            val (row, geom) = FeatureExtractor.features(points[i], c.vis, c.detected, ref, prev)
            row.copyInto(flat, i * FeatureExtractor.NUM_FEATURES)
            prev = geom
        }
        // First-frame deltas are zero because features are recomputed for each window.
        return Update(100, flat, true)
    }
}

/** Timestamp based sampling; camera FPS need not be 30. Long gaps restart history. */
class FrameSampler(private val fps: Int) {
    private var nextNs = 0L
    private var lastNs = 0L
    var discontinuity: Boolean = false
        private set

    fun reset() { nextNs = 0; lastNs = 0 }

    fun accept(nowNs: Long): Boolean {
        if (nowNs < nextNs) return false
        val period = 1_000_000_000L / fps
        discontinuity = lastNs != 0L && nowNs - lastNs > period * 3
        nextNs = if (nextNs == 0L || discontinuity) nowNs + period else nextNs + period
        lastNs = nowNs
        return true
    }
}
