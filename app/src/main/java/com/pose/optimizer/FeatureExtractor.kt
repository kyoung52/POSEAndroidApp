package com.pose.optimizer

import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

/**
 * Computes 42 on-device posture features from MediaPipe landmarks.
 * Input: MediaPipe Pose landmarks normalized [x,y,z,visibility] for one frame.
 */
object FeatureExtractor {
    const val NUM_FEATURES = 42
    private val LEFT_IDX = intArrayOf(0, 7, 11, 13, 15, 23, 25, 27)
    private val RIGHT_IDX = intArrayOf(0, 8, 12, 14, 16, 24, 26, 28)
    private const val NOSE = 0
    private const val EAR = 1
    private const val SHOULDER = 2
    private const val ELBOW = 3
    private const val WRIST = 4
    private const val HIP = 5
    private const val KNEE = 6
    private const val ANKLE = 7
    private val REL_KPS = intArrayOf(NOSE, EAR, SHOULDER, ELBOW, WRIST, KNEE, ANKLE)
    private val VIS_KPS = intArrayOf(EAR, SHOULDER, HIP, KNEE, ANKLE)

    data class FrameLandmarks(
        /** length 33*4: x,y,z,visibility */
        val values: FloatArray,
        val detected: Boolean
    )

    data class Canonical(
        val pts: Array<FloatArray>, // 8 x 2
        val vis: FloatArray, // 8
        val detected: Boolean
    )

    fun chooseSide(history: List<FrameLandmarks>): String {
        var left = 0.0
        var right = 0.0
        var ln = 0
        var rn = 0
        for (frame in history) {
            if (!frame.detected) continue
            val v = frame.values
            val lv = (v[7 * 4 + 3] + v[11 * 4 + 3] + v[23 * 4 + 3]) / 3.0
            val rv = (v[8 * 4 + 3] + v[12 * 4 + 3] + v[24 * 4 + 3]) / 3.0
            left += lv
            right += rv
            ln++
            rn++
        }
        val lm = if (ln > 0) left / ln else 0.0
        val rm = if (rn > 0) right / rn else 0.0
        return if (lm >= rm) "left" else "right"
    }

    fun canonicalize(
        frame: FrameLandmarks,
        width: Int,
        height: Int,
        side: String,
        facing: Float
    ): Canonical {
        val idx = if (side == "left") LEFT_IDX else RIGHT_IDX
        val pts = Array(8) { FloatArray(2) }
        val vis = FloatArray(8)
        if (!frame.detected) {
            return Canonical(pts, vis, false)
        }
        val v = frame.values
        for (i in 0 until 8) {
            val li = idx[i]
            pts[i][0] = v[li * 4] * width * facing
            pts[i][1] = -v[li * 4 + 1] * height
            vis[i] = v[li * 4 + 3]
        }
        return Canonical(pts, vis, true)
    }

    fun estimateFacing(history: List<Canonical>): Float {
        val dx = ArrayList<Float>()
        for (c in history) {
            if (!c.detected) continue
            dx.add(c.pts[NOSE][0] - c.pts[EAR][0])
        }
        if (dx.isEmpty()) return 1f
        dx.sort()
        val med = median(dx)
        return if (med >= 0f) 1f else -1f
    }

    fun referenceScale(history: List<Canonical>): Float {
        val torsos = ArrayList<Float>()
        for (c in history) {
            if (!c.detected) continue
            torsos.add(torsoLength(c.pts))
        }
        if (torsos.isEmpty()) return 1f
        torsos.sort()
        return max(median(torsos), 1e-3f)
    }

    internal fun median(values: List<Float>): Float {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2f else sorted[mid]
    }

    fun features(
        pts: Array<FloatArray>,
        vis: FloatArray,
        detected: Boolean,
        refScale: Float,
        prevGeomScaled: FloatArray?
    ): Pair<FloatArray, FloatArray> {
        val g = geometry(pts, refScale)
        val gScaled = floatArrayOf(
            g[0] / 90f, g[1] / 90f, (g[2] - 90f) / 90f, g[3] / 90f,
            g[4], g[5], g[6], g[7] - 1f,
            g[8] / 90f, (g[9] - 90f) / 90f, g[10]
        )
        val torso = max(torsoLength(pts), 1e-6f)
        val rel = FloatArray(REL_KPS.size * 2)
        var r = 0
        for (k in REL_KPS) {
            rel[r++] = (pts[k][0] - pts[HIP][0]) / torso
            rel[r++] = (pts[k][1] - pts[HIP][1]) / torso
        }
        val delta = FloatArray(11)
        if (prevGeomScaled != null) {
            for (i in 0 until 11) delta[i] = gScaled[i] - prevGeomScaled[i]
        }
        val out = FloatArray(NUM_FEATURES)
        var o = 0
        for (x in gScaled) out[o++] = x
        for (x in rel) out[o++] = x
        for (k in VIS_KPS) out[o++] = if (detected) vis[k] else 0f
        out[o++] = if (detected) 1f else 0f
        for (x in delta) out[o++] = x
        // nan_to_num
        for (i in out.indices) {
            if (out[i].isNaN() || out[i].isInfinite()) out[i] = 0f
        }
        return out to gScaled
    }

    private fun torsoLength(pts: Array<FloatArray>): Float {
        val dx = pts[SHOULDER][0] - pts[HIP][0]
        val dy = pts[SHOULDER][1] - pts[HIP][1]
        return hypot(dx, dy)
    }

    private fun geometry(pts: Array<FloatArray>, refScale: Float): FloatArray {
        val E = pts[EAR]
        val S = pts[SHOULDER]
        val H = pts[HIP]
        val K = pts[KNEE]
        val N = pts[NOSE]
        val A = pts[ANKLE]
        val torso = max(torsoLength(pts), 1e-6f)
        val ref = max(refScale, 1e-6f)
        val ehx = E[0] - H[0]
        val ehy = E[1] - H[1]
        val ehLen = hypot(ehx, ehy) + 1e-6f
        val shoulderLine = (ehy * (S[0] - H[0]) - ehx * (S[1] - H[1])) / ehLen / torso
        return floatArrayOf(
            angleFromVertical(E[0] - S[0], E[1] - S[1]),
            angleFromVertical(S[0] - H[0], S[1] - H[1]),
            interiorAngle(S, H, K),
            Math.toDegrees(
                atan2((N[1] - E[1]).toDouble(), (kotlin.math.abs(N[0] - E[0]) + 1e-6f).toDouble())
            ).toFloat(),
            (E[0] - S[0]) / torso,
            (S[0] - H[0]) / torso,
            (E[1] - H[1]) / torso,
            torso / ref,
            Math.toDegrees(
                atan2((H[1] - K[1]).toDouble(), (kotlin.math.abs(K[0] - H[0]) + 1e-6f).toDouble())
            ).toFloat(),
            interiorAngle(H, K, A),
            shoulderLine
        )
    }

    private fun angleFromVertical(vx: Float, vy: Float): Float =
        Math.toDegrees(atan2(vx.toDouble(), vy.toDouble())).toFloat()

    private fun interiorAngle(a: FloatArray, b: FloatArray, c: FloatArray): Float {
        val v1x = a[0] - b[0]
        val v1y = a[1] - b[1]
        val v2x = c[0] - b[0]
        val v2y = c[1] - b[1]
        val n1 = hypot(v1x, v1y)
        val n2 = hypot(v2x, v2y)
        val cos = ((v1x * v2x + v1y * v2y) / (n1 * n2 + 1e-8f)).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(cos.toDouble())).toFloat()
    }
}
