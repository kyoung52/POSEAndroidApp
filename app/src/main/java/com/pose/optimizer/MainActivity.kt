package com.pose.optimizer

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.pose.optimizer.databinding.ActivityMainBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private lateinit var binding: ActivityMainBinding
    private var tcn: TcnClassifier? = null
    private var poseLandmarker: PoseLandmarker? = null
    private val gemini = GeminiClient()
    private val stats = SessionStats()
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private val running = AtomicBoolean(false)
    private val generation = AtomicLong(0)
    private val observation = AtomicReference(FeedbackObservation.UNAVAILABLE)
    private val requestStartedMs = AtomicLong(0)
    private val feedbackGate = FeedbackGate()
    private val destroyed = AtomicBoolean(false)
    private var feedbackJob: Job? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var modelsReady = false
    private var cameraReady = false
    private var provider: ProcessCameraProvider? = null
    private var imageAnalysis: ImageAnalysis? = null
    // Analysis state is confined to one worker, including initialization and disposal.
    private var feedbackTiming: FeedbackTiming? = null
    private var pipeline: PosturePipeline? = null
    private var sampler: FrameSampler? = null
    private var workerGeneration = -1L
    private var lastPoseTimestampMs = -1L
    private var workerStartNs = 0L
    @Volatile private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var cameraRequest = 0L
    private var cameraBinding = false
    private var reportDialog: AlertDialog? = null
    private var reportView: SessionReportDialog? = null
    private var reportJob: Job? = null
    private val coachAttempts = AtomicInteger(0)
    private val coachReplies = AtomicInteger(0)
    private val feedbackDiagnostic = AtomicReference("No coach request yet")
    private val scoreDetails = AtomicReference("")

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startCamera() else {
            binding.statusText.setText(R.string.camera_permission_required)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        AdaptiveLayout.apply(binding, resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT)
        binding.buttonDetails.setOnClickListener {
            binding.detailsText.isVisible = !binding.detailsText.isVisible
            binding.buttonDetails.setText(if (binding.detailsText.isVisible) R.string.hide_details else R.string.show_details)
            refreshDetails()
        }
        volumeControlStream = AudioManager.STREAM_MUSIC
        lensFacing = getPreferences(MODE_PRIVATE).getInt("lensFacing", CameraSelector.LENS_FACING_BACK)
        binding.previewView.scaleType = PreviewView.ScaleType.FIT_CENTER
        binding.buttonCamera.isEnabled = false
        binding.buttonTestVoice.isEnabled = false
        binding.buttonCamera.setOnClickListener { switchCamera() }
        binding.buttonTestVoice.setOnClickListener { speakFeedback(getString(R.string.voice_test), "voice-test") }
        binding.buttonToggle.isEnabled = false
        binding.statusText.text = "Loading posture models…"
        tts = TextToSpeech(this, this)
        binding.buttonToggle.setOnClickListener {
            if (running.get()) stopSession(showReport = true) else maybeStartSession()
        }
        analysisExecutor.execute {
            try {
                val requiredAssets = listOf("posture_tcn.onnx", "pose_landmarker_lite.task", "model_spec.json")
                val bundled = assets.list("").orEmpty().toSet()
                val missing = requiredAssets.filter { it !in bundled }
                if (missing.isNotEmpty()) {
                    runOnUiThread {
                        if (!destroyed.get()) {
                            binding.statusText.setText(R.string.public_models_needed)
                            binding.feedbackText.setText(R.string.public_models_instructions)
                            binding.feedbackStatusText.text = missing.joinToString("\n")
                        }
                    }
                    return@execute
                }
                val classifier = TcnClassifier(this)
                tcn = classifier
                feedbackTiming = FeedbackTiming(classifier.spec)
                pipeline = PosturePipeline(classifier.spec.window, classifier.spec.fps)
                sampler = FrameSampler(classifier.spec.fps)
                val options = PoseLandmarker.PoseLandmarkerOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("pose_landmarker_lite.task").build())
                    // Synchronous inference on the analyzer keeps each skeleton, image and score paired.
                    .setRunningMode(RunningMode.VIDEO)
                    .setNumPoses(1)
                    .setMinPoseDetectionConfidence(0.5f)
                    .setMinPosePresenceConfidence(0.5f)
                    .setMinTrackingConfidence(0.5f)
                    .build()
                poseLandmarker = PoseLandmarker.createFromOptions(this, options)
                runOnUiThread {
                    if (!destroyed.get()) {
                        modelsReady = true
                        binding.buttonToggle.isEnabled = true
                        binding.statusText.setText(R.string.status_idle)
                        ensureCameraPermissionAndPreview()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!destroyed.get()) binding.statusText.text = "Could not load posture models. Reopen the app. ${e.message.orEmpty()}"
                }
            }
        }
    }

    override fun onInit(status: Int) {
        // Always post: some engines initialize before the TextToSpeech constructor returns.
        binding.root.post {
            if (destroyed.get()) return@post
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                val language = tts?.setLanguage(Locale.US)
                ttsReady = language != null && language >= TextToSpeech.LANG_AVAILABLE
            }
            binding.buttonTestVoice.isEnabled = ttsReady
            binding.speechText.setText(if (ttsReady) R.string.speech_ready else R.string.speech_unavailable)
            if (ttsReady) {
                tts?.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { showSpeechStatus(R.string.speech_speaking) }
                    override fun onDone(utteranceId: String?) { showSpeechStatus(R.string.speech_ready) }
                    @Deprecated("Android callback")
                    override fun onError(utteranceId: String?) { showSpeechStatus(R.string.speech_failed) }
                    override fun onError(utteranceId: String?, errorCode: Int) { showSpeechStatus(R.string.speech_failed) }
                })
            }
        }
    }

    private fun showSpeechStatus(message: Int) {
        runOnUiThread { if (!destroyed.get()) binding.speechText.setText(message) }
    }

    private fun speakFeedback(text: String, id: String) {
        if (!ttsReady) {
            binding.speechText.setText(R.string.speech_unavailable)
        } else if (tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.ERROR) {
            binding.speechText.setText(R.string.speech_failed)
        }
    }

    private fun ensureCameraPermissionAndPreview() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun maybeStartSession() {
        if (!modelsReady || cameraBinding) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
            return
        }
        if (!cameraReady || imageAnalysis == null) {
            binding.statusText.text = "Opening camera… tap Start when the preview appears."
            startCamera()
            return
        }
        reportJob?.cancel()
        reportDialog?.dismiss()
        reportDialog = null
        generation.incrementAndGet()
        stats.start()
        coachAttempts.set(0)
        coachReplies.set(0)
        feedbackDiagnostic.set("Waiting for pose warm-up")
        scoreDetails.set("")
        resetFeedback()
        running.set(true)
        imageAnalysis?.setAnalyzer(analysisExecutor, ::analyzeFrame)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showSessionButton(true)
        binding.statusText.setText(R.string.status_warming)
        binding.progress.isVisible = true
        binding.progress.isIndeterminate = false
        binding.progress.progress = 0
        binding.scoresText.setText(R.string.scores_placeholder)
        binding.feedbackText.setText(if (gemini.isConfigured) R.string.feedback_placeholder else R.string.public_cloud_setup)
        binding.feedbackStatusText.setText(R.string.feedback_warmup)
        binding.sessionText.text = stats.liveSummary()
        speakFeedback(getString(R.string.voice_session_started), "session-started")
    }

    private fun stopSession(showReport: Boolean = false) {
        if (!running.getAndSet(false)) return
        generation.incrementAndGet()
        observation.set(FeedbackObservation.UNAVAILABLE)
        imageAnalysis?.clearAnalyzer()
        feedbackGate.cancel()
        val previousFeedback = feedbackJob
        feedbackJob = null
        previousFeedback?.cancel()
        runCatching { tts?.stop() }.onFailure { Log.w("POSE", "Could not stop speech", it) }
        stats.stop()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showSessionButton(false)
        binding.statusText.setText(R.string.session_finished)
        binding.progress.isIndeterminate = false
        binding.progress.progress = 0
        binding.overlay.clear()
        binding.progress.isVisible = false
        binding.feedbackStatusText.setText(R.string.feedback_stopped)
        binding.sessionText.text = stats.summary()
        refreshDetails()
        if (showReport && !isFinishing) showSessionReport()
    }

    private fun showSessionReport() {
        val data = stats.snapshot() ?: return
        reportJob?.cancel()
        reportDialog?.dismiss()
        lateinit var report: SessionReportDialog
        report = SessionReportDialog(this, data, ttsReady,
            onRetry = { requestSessionRecap(report, data) },
            onReadAloud = { text -> speakFeedback(text, "session-recap") })
        reportDialog = report.dialog
        reportView = report
        report.dialog.setOnDismissListener {
            if (reportDialog === report.dialog) {
                reportJob?.cancel()
                reportJob = null
                runCatching { tts?.stop() }
            }
        }
        report.show()
        when {
            !data.hasPostureData -> report.noData()
            !gemini.isConfigured -> report.unconfigured()
            else -> requestSessionRecap(report, data)
        }
    }

    private fun requestSessionRecap(report: SessionReportDialog, data: SessionReportData) {
        reportJob?.cancel()
        report.loading()
        reportJob = lifecycleScope.launch {
            try {
                val recap = gemini.sessionRecap(data)
                if (!destroyed.get() && reportDialog === report.dialog && report.dialog.isShowing) report.ready(recap)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("POSE", "Session recap failed", e)
                if (!destroyed.get() && reportDialog === report.dialog && report.dialog.isShowing) report.failed()
            }
        }
    }

    private fun refreshDetails() {
        if (!binding.detailsText.isVisible) return
        binding.detailsText.text = getString(R.string.details_format, scoreDetails.get(),
            coachAttempts.get(), coachReplies.get(), feedbackDiagnostic.get())
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        reportView?.resize()
        AdaptiveLayout.apply(binding, newConfig.orientation == Configuration.ORIENTATION_PORTRAIT)
        if (modelsReady && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            generation.incrementAndGet()
            resetFeedback()
            imageAnalysis?.clearAnalyzer()
            binding.overlay.clear()
            if (running.get()) {
                binding.progress.isVisible = true
                binding.progress.isIndeterminate = false
                binding.progress.progress = 0
                binding.statusText.setText(R.string.status_warming)
                binding.feedbackStatusText.setText(R.string.feedback_camera_switched)
            }
            cameraRequest++
            cameraBinding = true
            binding.buttonToggle.isEnabled = false
            binding.buttonCamera.isEnabled = false
            binding.cameraFrame.doOnNextLayout { if (!destroyed.get()) startCamera() }
        }
    }

    private fun showSessionButton(active: Boolean) {
        binding.buttonTestVoice.isVisible = !active
        binding.buttonToggle.isSelected = active
        binding.buttonToggle.setText(if (active) R.string.stop_session else R.string.start_session)
        binding.buttonToggle.setIconResource(if (active) R.drawable.ic_stop else R.drawable.ic_play)
    }

    private fun resetFeedback() {
        observation.set(FeedbackObservation.UNAVAILABLE)
        feedbackGate.cancel()
        feedbackJob?.cancel()
        feedbackJob = null
        runCatching { tts?.stop() }.onFailure { Log.w("POSE", "Could not stop speech", it) }
    }

    private fun switchCamera() {
        if (cameraBinding) return
        val available = provider ?: return
        val previous = lensFacing
        val next = if (previous == CameraSelector.LENS_FACING_BACK)
            CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        val selector = CameraSelector.Builder().requireLensFacing(next).build()
        if (!runCatching { available.hasCamera(selector) }.getOrDefault(false)) {
            binding.statusText.setText(R.string.camera_unavailable)
            return
        }
        lensFacing = next
        generation.incrementAndGet()
        resetFeedback()
        imageAnalysis?.clearAnalyzer()
        binding.overlay.clear()
        binding.progress.progress = 0
        binding.scoresText.setText(R.string.scores_placeholder)
        binding.statusText.setText(R.string.camera_switching)
        binding.feedbackStatusText.setText(R.string.feedback_camera_switched)
        startCamera(fallbackLens = previous)
    }

    private fun startCamera(fallbackLens: Int? = null) {
        val request = ++cameraRequest
        cameraBinding = true
        cameraReady = false
        binding.buttonCamera.isEnabled = false
        binding.buttonToggle.isEnabled = false
        binding.previewView.post {
            if (destroyed.get() || request != cameraRequest) return@post
            val future = ProcessCameraProvider.getInstance(this)
            future.addListener({
                if (destroyed.get() || request != cameraRequest) return@addListener
                try {
                    val cameraProvider = future.get()
                    provider = cameraProvider
                    var selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                    if (!cameraProvider.hasCamera(selector)) {
                        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
                            CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                        selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                    }
                    val rotation = binding.previewView.display.rotation
                    val preview = Preview.Builder().setTargetRotation(rotation).build().also {
                        it.surfaceProvider = binding.previewView.surfaceProvider
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setTargetRotation(rotation)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build()
                    val group = UseCaseGroup.Builder().addUseCase(preview).addUseCase(analysis)
                    binding.previewView.viewPort?.let { group.setViewPort(it) }
                    imageAnalysis?.clearAnalyzer()
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(this, selector, group.build())
                    imageAnalysis = analysis
                    if (running.get()) analysis.setAnalyzer(analysisExecutor, ::analyzeFrame)
                    cameraReady = true
                    cameraBinding = false
                    binding.buttonToggle.isEnabled = modelsReady
                    binding.buttonCamera.setText(if (lensFacing == CameraSelector.LENS_FACING_FRONT)
                        R.string.camera_front else R.string.camera_rear)
                    binding.buttonCamera.isEnabled = cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) &&
                        cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                    getPreferences(MODE_PRIVATE).edit().putInt("lensFacing", lensFacing).apply()
                    binding.statusText.setText(if (running.get()) R.string.status_warming else R.string.status_idle)
                } catch (e: Exception) {
                    if (fallbackLens != null) {
                        lensFacing = fallbackLens
                        startCamera()
                    } else {
                        cameraBinding = false
                        cameraReady = false
                        binding.buttonToggle.isEnabled = modelsReady
                        if (running.get()) stopSession()
                        binding.statusText.text = "Could not open camera. Tap Start to retry. ${e.message.orEmpty()}"
                    }
                }
            }, ContextCompat.getMainExecutor(this))
        }
    }

    private fun updateSessionUi(token: Long, action: () -> Unit) {
        runOnUiThread { if (running.get() && generation.get() == token && !destroyed.get()) action() }
    }

    private fun analyzeFrame(image: ImageProxy) {
        val token = generation.get()
        var cameraFrame: CameraFrame? = null
        try {
            if (!running.get()) return
            if (workerGeneration != token) {
                pipeline!!.reset()
                sampler!!.reset()
                feedbackTiming!!.reset()
                workerStartNs = SystemClock.elapsedRealtimeNanos()
                workerGeneration = token
            }
            val timestampNs = image.imageInfo.timestamp
            if (!sampler!!.accept(timestampNs)) return
            if (sampler!!.discontinuity) {
                pipeline!!.reset()
                feedbackTiming!!.pause()
            }
            val mirror = lensFacing == CameraSelector.LENS_FACING_FRONT
            val frameImage = CameraFrame.wrap(imageProxyToBitmap(image))
            cameraFrame = frameImage
            val currentBitmap = frameImage.bitmap
            val timestampMs = maxOf(SystemClock.uptimeMillis(), lastPoseTimestampMs + 1)
            lastPoseTimestampMs = timestampMs
            val result = poseLandmarker!!.detectForVideo(frameImage.image, timestampMs)
            if (!running.get() || generation.get() != token) return
            val landmarks = result.landmarks().firstOrNull()
            val overlay = landmarks?.map { it.x() to it.y() }.orEmpty()
            val values = FloatArray(33 * 4)
            landmarks?.take(33)?.forEachIndexed { i, lm ->
                values[i * 4] = lm.x()
                values[i * 4 + 1] = lm.y()
                values[i * 4 + 2] = lm.z()
                values[i * 4 + 3] = lm.visibility().orElse(lm.presence().orElse(0f))
            }
            val visible = landmarks?.size == 33 &&
                listOf(intArrayOf(7, 11, 23, 25), intArrayOf(8, 12, 24, 26)).any { side ->
                    side.all { values[it * 4 + 3] >= 0.5f && values[it * 4].isFinite() && values[it * 4 + 1].isFinite() }
                }
            val frame = FeatureExtractor.FrameLandmarks(values, visible)
            val state = pipeline!!.add(frame, currentBitmap.width, currentBitmap.height)
            val width = currentBitmap.width
            val height = currentBitmap.height
            val features = state.features
            if (features == null) {
                feedbackTiming!!.pause()
                observation.set(FeedbackObservation.UNAVAILABLE)
                stats.noteUnscored()
                updateSessionUi(token) {
                    binding.overlay.setLandmarks(overlay, width, height, mirror)
                    binding.progress.isVisible = true
                    binding.progress.isIndeterminate = false
                    binding.progress.progress = state.progress
                    binding.scoresText.setText(R.string.scores_placeholder)
                    binding.statusText.setText(if (state.visible) R.string.status_warming else R.string.status_no_pose)
                    binding.sessionText.text = stats.liveSummary()
                    binding.feedbackStatusText.setText(if (state.visible) R.string.feedback_warmup else R.string.feedback_no_pose)
                    refreshDetails()
                }
                return
            }
            val classifier = tcn!!
            val probs = classifier.predict(features)
            val now = workerSeconds()
            val timing = feedbackTiming!!.update(now, probs)
            val active = timing.active
            observation.set(FeedbackObservation(true, timing.moving, active))
            if (!running.get() || generation.get() != token) return
            stats.noteActive(active)
            val scores = classifier.spec.classes.mapIndexed { i, name ->
                "%s=%.2f".format(Locale.US, name, probs[i])
            }.joinToString("\n")
            scoreDetails.set(scores)
            val friendlyScores = if (timing.moving) getString(R.string.live_moving) else getString(R.string.live_posture,
                getString(if ("forward_head" in active) R.string.head_forward else R.string.pose_steady),
                getString(if ("slouched" in active) R.string.back_rounded else R.string.pose_steady))
            val headline = when {
                timing.moving -> R.string.status_transient
                "forward_head" in active && "slouched" in active -> R.string.status_both
                "slouched" in active -> R.string.status_slouched
                "forward_head" in active -> R.string.status_head_forward
                else -> R.string.status_running
            }
            val waitText = feedbackWaitText(timing, classifier.spec)
            updateSessionUi(token) {
                binding.overlay.setLandmarks(overlay, width, height, mirror)
                binding.progress.isVisible = feedbackGate.isBusy
                binding.progress.isIndeterminate = feedbackGate.isBusy
                binding.scoresText.text = friendlyScores
                binding.sessionText.text = stats.liveSummary()
                binding.feedbackStatusText.text = waitText
                binding.statusText.setText(headline)
                refreshDetails()
            }
            val eligible = gemini.isConfigured && !timing.moving && timing.retryRemainingS <= 0f && timing.due.isNotEmpty()
            val requestId = if (eligible) feedbackGate.begin() else null
            if (requestId != null) {
                feedbackTiming!!.attempted(now)
                // Crop from the exact frame used for this result, with padding for the sitting body.
                try {
                    feedbackDiagnostic.set("Preparing the camera photo")
                    val jpeg = frameImage.feedbackJpeg(values)
                    requestGeminiFeedback(token, requestId, jpeg, probs, active)
                } catch (e: Exception) {
                    feedbackTiming!!.retryAfter(workerSeconds())
                    feedbackGate.finish(requestId)
                    feedbackDiagnostic.set("Photo could not be prepared: ${e.message}")
                    Log.e("POSE", "Feedback photo preparation failed", e)
                    updateSessionUi(token) {
                        binding.feedbackText.setText(R.string.feedback_photo_error)
                        refreshDetails()
                    }
                }
            }
        } catch (e: Exception) {
            feedbackTiming?.pause()
            pipeline?.reset()
            observation.set(FeedbackObservation.UNAVAILABLE)
            updateSessionUi(token) {
                binding.statusText.setText(R.string.pose_retrying)
                binding.scoresText.setText(R.string.scores_placeholder)
                binding.feedbackStatusText.setText(R.string.feedback_no_pose)
            }
        } finally {
            try { cameraFrame?.close() } finally { image.close() }
        }
    }

    private fun workerSeconds(): Float = (SystemClock.elapsedRealtimeNanos() - workerStartNs) / 1_000_000_000f

    private fun feedbackWaitText(timing: FeedbackTiming.Update, spec: TcnClassifier.Spec): String {
        if (!gemini.isConfigured) return getString(R.string.public_cloud_setup)
        if (timing.moving) return getString(R.string.feedback_movement)
        if (feedbackGate.isBusy) {
            val elapsed = ((SystemClock.elapsedRealtime() - requestStartedMs.get()) / 1000).coerceAtLeast(0)
            return getString(R.string.feedback_waiting_cloud, elapsed)
        }
        if (timing.retryRemainingS > 0f) return getString(R.string.feedback_retry_in, ceil(timing.retryRemainingS).toInt())
        if (timing.progress.isEmpty()) return getString(R.string.feedback_below_threshold)
        return timing.progress.joinToString("\n") { progress ->
            val name = getString(if (progress.cls == "slouched") R.string.slouch_name else R.string.forward_head_name)
            if (progress.cooldownRemainingS > 0f) {
                getString(R.string.feedback_cooldown, name, ceil(progress.cooldownRemainingS).toInt())
            } else {
                getString(R.string.feedback_holding, name, minOf(progress.heldS, spec.persistS), spec.persistS)
            }
        }
    }

    private fun requestGeminiFeedback(token: Long, requestId: Long, jpeg: ByteArray, probs: FloatArray, active: List<String>) {
        val prompt = GeminiClient.buildPrompt(probs, tcn!!.spec.classes, active)
        requestStartedMs.set(SystemClock.elapsedRealtime())
        feedbackDiagnostic.set("Sending a coach request")
        runOnUiThread {
            if (destroyed.get() || !running.get() || generation.get() != token || !feedbackGate.isActive(requestId)) {
                feedbackGate.finish(requestId)
                return@runOnUiThread
            }
            binding.feedbackStatusText.setText(R.string.status_processing)
            binding.progress.isVisible = true
            binding.progress.isIndeterminate = true
            feedbackJob = lifecycleScope.launch {
                try {
                    coachAttempts.incrementAndGet()
                    val text = gemini.askFineTuned(jpeg, prompt)
                    coachReplies.incrementAndGet()
                    feedbackDiagnostic.set("Coach reply received")
                    if (running.get() && generation.get() == token) {
                        if (observation.get().canDeliver(active)) {
                            stats.noteFeedback()
                            binding.feedbackText.text = text
                            binding.sessionText.text = stats.liveSummary()
                            speakFeedback(text, "pose-feedback")
                            binding.sidePanel.smoothScrollTo(0, 0)
                            refreshDetails()
                            analysisExecutor.execute {
                                if (running.get() && generation.get() == token) feedbackTiming!!.delivered(workerSeconds(), active)
                            }
                        } else {
                            feedbackDiagnostic.set("Reply held because posture changed")
                            binding.feedbackText.setText(R.string.feedback_posture_changed)
                            queueFeedbackRetry(token)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (running.get() && generation.get() == token) {
                        feedbackDiagnostic.set("Coach request failed: ${e.message}")
                        Log.w("POSE", "Coach request failed", e)
                        binding.feedbackText.setText(R.string.feedback_network_error)
                        refreshDetails()
                        queueFeedbackRetry(token)
                    }
                } finally {
                    // Keep the slot until queued cooldown/retry updates have reached the worker.
                    if (destroyed.get()) feedbackGate.finish(requestId)
                    else analysisExecutor.execute { feedbackGate.finish(requestId) }
                }
            }
        }
    }

    private fun queueFeedbackRetry(token: Long) {
        analysisExecutor.execute {
            if (running.get() && generation.get() == token) feedbackTiming!!.retryAfter(workerSeconds())
        }
    }

    private fun imageProxyToBitmap(image: ImageProxy): Bitmap {
        // CameraX handles row strides and the shared viewport crop rectangle.
        val source = image.toBitmap()
        val rect = image.cropRect
        val cropped = Bitmap.createBitmap(source, rect.left, rect.top, rect.width(), rect.height())
        if (cropped !== source) source.recycle()
        val rotation = image.imageInfo.rotationDegrees
        if (rotation == 0) return cropped
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        return Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, matrix, true)
            .also { if (it !== cropped) cropped.recycle() }
    }

    override fun onStop() {
        if (running.get()) stopSession()
        super.onStop()
    }

    override fun onDestroy() {
        destroyed.set(true)
        reportJob?.cancel()
        reportDialog?.dismiss()
        running.set(false)
        generation.incrementAndGet()
        observation.set(FeedbackObservation.UNAVAILABLE)
        cameraRequest++
        feedbackGate.cancel()
        feedbackJob?.cancel()
        imageAnalysis?.clearAnalyzer()
        imageAnalysis = null
        provider?.unbindAll()
        analysisExecutor.execute {
            runCatching { poseLandmarker?.close() }.onFailure { Log.w("POSE", "Could not close pose model", it) }
            poseLandmarker = null
            runCatching { tcn?.close() }.onFailure { Log.w("POSE", "Could not close classifier", it) }
            tcn = null
        }
        analysisExecutor.shutdown()
        tts?.shutdown()
        super.onDestroy()
    }
}
