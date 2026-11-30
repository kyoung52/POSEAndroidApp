package com.pose.optimizer

import android.content.Context
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.pose.optimizer.databinding.DialogSessionReportBinding

/** Explicit light theme and explicit text colors keep the report legible in system dark mode. */
class SessionReportDialog(
    context: Context,
    data: SessionReportData,
    private val canReadAloud: Boolean,
    onRetry: () -> Unit,
    onReadAloud: (String) -> Unit
) {
    private val reportContext = ContextThemeWrapper(context, R.style.Theme_POSE_SessionReport)
    val binding = DialogSessionReportBinding.inflate(LayoutInflater.from(reportContext))
    val dialog: AlertDialog = MaterialAlertDialogBuilder(reportContext)
        .setView(binding.root)
        .setPositiveButton(R.string.report_done, null)
        .create()

    init {
        if (Build.VERSION.SDK_INT >= 29) binding.root.isForceDarkAllowed = false
        binding.reportDuration.text = data.durationText
        binding.reportSteady.text = if (data.hasPostureData) "${data.percent(data.steadyMs)}%" else "—"
        binding.reportBreakdown.text = if (data.hasPostureData) reportContext.getString(R.string.report_breakdown,
            data.percent(data.headForwardMs), data.percent(data.slouchedMs), data.percent(data.movingMs), data.coachMessages)
            else reportContext.getString(R.string.report_no_measurements)
        binding.reportCoverage.text = reportContext.getString(R.string.report_coverage, data.trackedText, data.untrackedText)
        binding.buttonRetryRecap.setOnClickListener { onRetry() }
        binding.buttonReadRecap.setOnClickListener { onReadAloud(binding.recapText.text.toString()) }
        loading()
    }

    fun show() {
        dialog.show()
        resize()
        if (Build.VERSION.SDK_INT >= 29) dialog.window?.decorView?.isForceDarkAllowed = false
        val density = reportContext.resources.displayMetrics.density
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            textSize = 20f
            minHeight = (52 * density).toInt()
            setTextColor(ContextCompat.getColor(reportContext, R.color.session_start))
        }
    }

    fun resize() {
        if (!dialog.isShowing) return
        val metrics = reportContext.resources.displayMetrics
        val density = metrics.density
        dialog.window?.setLayout(minOf(metrics.widthPixels - (32 * density).toInt(), (720 * density).toInt()),
            (metrics.heightPixels * .9f).toInt())
    }

    fun loading() {
        binding.recapTitle.setText(R.string.report_coach_title)
        binding.recapProgress.isVisible = true
        binding.recapStatus.isVisible = true
        binding.recapStatus.setText(R.string.report_recap_loading)
        binding.recapText.isVisible = false
        binding.buttonRetryRecap.isVisible = false
        binding.buttonReadRecap.isVisible = false
    }

    fun ready(text: String) {
        binding.recapProgress.isVisible = false
        binding.recapStatus.isVisible = true
        binding.recapStatus.setText(R.string.report_recap_ready)
        binding.recapText.isVisible = true
        binding.recapText.text = text.replace(Regex("(?m)^#{1,6}\\s*"), "").replace("**", "").trim()
        binding.buttonRetryRecap.isVisible = false
        binding.buttonReadRecap.isVisible = canReadAloud
    }

    fun failed() {
        binding.recapProgress.isVisible = false
        binding.recapStatus.isVisible = true
        binding.recapStatus.setText(R.string.report_recap_failed)
        binding.recapText.isVisible = false
        binding.buttonRetryRecap.isVisible = true
        binding.buttonReadRecap.isVisible = false
    }

    fun noData() {
        binding.recapTitle.setText(R.string.report_next_time)
        binding.recapProgress.isVisible = false
        binding.recapStatus.isVisible = false
        binding.recapText.isVisible = true
        binding.recapText.setText(R.string.report_not_enough_data)
        binding.buttonRetryRecap.isVisible = false
        binding.buttonReadRecap.isVisible = canReadAloud
    }

    fun unconfigured() {
        binding.recapTitle.setText(R.string.public_cloud_title)
        binding.recapProgress.isVisible = false
        binding.recapStatus.isVisible = false
        binding.recapText.isVisible = true
        binding.recapText.setText(R.string.public_cloud_setup)
        binding.buttonRetryRecap.isVisible = false
        binding.buttonReadRecap.isVisible = false
    }
}
