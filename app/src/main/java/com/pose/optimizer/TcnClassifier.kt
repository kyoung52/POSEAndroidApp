package com.pose.optimizer

import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import org.json.JSONObject
import java.nio.FloatBuffer

class TcnClassifier(context: Context) : AutoCloseable {
    data class Spec(
        val classes: List<String>,
        val window: Int,
        val fps: Int,
        val numFeatures: Int,
        val gateClass: String,
        val probThreshold: Float,
        val gateThreshold: Float,
        val persistS: Float,
        val cooldownS: Float,
        val alertZones: Map<String, String>,
        val perClassThresholds: Map<String, Float> = emptyMap()
    )

    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    val spec: Spec

    init {
        val modelBytes = context.assets.open("posture_tcn.onnx").use { it.readBytes() }
        session = env.createSession(modelBytes)
        val json = context.assets.open("model_spec.json").bufferedReader().use { it.readText() }
        val root = JSONObject(json)
        val classes = buildList {
            val arr = root.getJSONArray("outputs")
            for (i in 0 until arr.length()) add(arr.getString(i))
        }
        val alerts = root.getJSONObject("alerts")
        val zonesObj = root.getJSONObject("alert_zones")
        val zones = mutableMapOf<String, String>()
        zonesObj.keys().forEach { key -> zones[key] = zonesObj.getString(key) }
        val thresholds = mutableMapOf<String, Float>()
        alerts.optJSONObject("per_class_threshold")?.let { per ->
            per.keys().forEach { key -> thresholds[key] = per.getDouble(key).toFloat() }
        }
        spec = Spec(
            classes = classes,
            window = root.getInt("window"),
            fps = root.getInt("fps"),
            numFeatures = root.getInt("num_features"),
            gateClass = root.optString("gate_class", "transient"),
            probThreshold = alerts.optDouble("prob_threshold", 0.6).toFloat(),
            gateThreshold = alerts.optDouble("gate_threshold", 0.5).toFloat(),
            persistS = alerts.optDouble("persist_s", 5.0).toFloat(),
            cooldownS = alerts.optDouble("cooldown_s", 20.0).toFloat(),
            alertZones = zones,
            perClassThresholds = thresholds
        )
        require(spec.numFeatures == FeatureExtractor.NUM_FEATURES)
        require(spec.window > 0 && spec.fps > 0 && spec.classes.isNotEmpty())
        val input = session.inputInfo["features"]?.info as? TensorInfo
            ?: error("Model A is missing the features input")
        require(input.shape.contentEquals(longArrayOf(1, spec.window.toLong(), spec.numFeatures.toLong())))
    }

    /** features: window * numFeatures row-major. Returns sigmoid probabilities aligned with classes. */
    fun predict(features: FloatArray): FloatArray {
        require(features.size == spec.window * spec.numFeatures)
        val shape = longArrayOf(1, spec.window.toLong(), spec.numFeatures.toLong())
        val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(features), shape)
        tensor.use {
            session.run(mapOf("features" to it)).use { result ->
                val logits = (result[0].value as Array<FloatArray>)[0]
                require(logits.size == spec.classes.size && logits.all { it.isFinite() })
                return FloatArray(logits.size) { i -> sigmoid(logits[i]) }
            }
        }
    }

    private fun sigmoid(x: Float): Float = (1.0 / (1.0 + kotlin.math.exp(-x.toDouble()))).toFloat()

    override fun close() {
        session.close()
    }
}
