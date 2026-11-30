package com.pose.optimizer

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.Locale
import java.net.URI
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class GeminiClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val accessTokenProvider: (suspend () -> String?)? = null
) {
    /** A real sign-in/token integration must be supplied before cloud requests are enabled. */
    val isConfigured: Boolean get() = baseUrl.isNotBlank() && accessTokenProvider != null
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun askFineTuned(imageBytes: ByteArray, prompt: String): String =
        callEndpoint("/api/fine-tuned-gemini", imageBytes, prompt)

    suspend fun sessionRecap(report: SessionReportData): String {
        checkConfigured()
        val image = withContext(Dispatchers.Default) { SessionReportImage.jpeg(report) }
        return callEndpoint("/api/fine-tuned-gemini", image, report.coachPrompt())
    }

    private suspend fun callEndpoint(path: String, imageBytes: ByteArray, prompt: String): String {
        checkConfigured()
        val token = accessTokenProvider!!.invoke()?.trim().orEmpty()
        if (token.isEmpty()) throw IOException("Sign in before using cloud coaching.")
        val payload = JSONObject()
            .put("prompt", prompt)
            .put("mimeType", "image/jpeg")
            .put("imageBase64", Base64.encodeToString(imageBytes, Base64.NO_WRAP))
        val body = payload.toString().toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + path)
            .header("Authorization", "Bearer $token")
            .post(body)
            .build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isCancelled) continuation.resumeWithException(e)
                }
                override fun onResponse(call: Call, response: Response) {
                    try {
                        val text = response.use {
                            if (!it.isSuccessful) throw IOException("Gemini service returned HTTP ${it.code}")
                            val text = JSONObject(it.body?.string().orEmpty()).optString("text").trim()
                            if (text.isBlank()) throw IOException("Gemini returned no feedback")
                            text
                        }
                        if (!continuation.isCancelled) continuation.resume(text)
                    } catch (e: Exception) {
                        if (!continuation.isCancelled) continuation.resumeWithException(e)
                    }
                }
            })
        }
    }

    private fun checkConfigured() {
        if (!isConfigured) throw IOException("Cloud coaching is not configured. See the setup instructions.")
        val uri = try { URI(baseUrl) } catch (e: Exception) { throw IOException("Invalid cloud service URL.", e) }
        if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null ||
            uri.rawQuery != null || uri.fragment != null) {
            throw IOException("Use an HTTPS service URL without credentials, query or fragment.")
        }
    }

    companion object {
        val DEFAULT_BASE_URL: String = BuildConfig.GEMINI_BASE_URL
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()

        fun compressJpeg(bitmap: Bitmap, maxSide: Int = 960, quality: Int = 85): ByteArray {
            val scaled = if (bitmap.width > maxSide || bitmap.height > maxSide) {
                val scale = maxSide.toFloat() / maxOf(bitmap.width, bitmap.height)
                val w = (bitmap.width * scale).toInt().coerceAtLeast(1)
                val h = (bitmap.height * scale).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bitmap, w, h, true)
            } else {
                bitmap
            }
            return try {
                ByteArrayOutputStream().use { out ->
                    if (!scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                        throw IOException("Could not compress image")
                    }
                    out.toByteArray()
                }
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        }

        fun buildPrompt(probs: FloatArray, classes: List<String>, active: List<String>): String {
            fun score(name: String): Float {
                val i = classes.indexOf(name)
                return if (i >= 0) probs[i] else 0f
            }
            val activeText = if (active.isEmpty()) "none (good posture)" else active.joinToString("+")
            return (
                "Model A (fourlabel TCN) outputs: " +
                    "forward_head=${"%.2f".format(Locale.US, score("forward_head"))}, " +
                    "slouched=${"%.2f".format(Locale.US, score("slouched"))}, " +
                    "transient=${"%.2f".format(Locale.US, score("transient"))}. " +
                    "Active faults: $activeText. " +
                    "Reply with one short spoken correction for the user."
                )
        }
    }
}
