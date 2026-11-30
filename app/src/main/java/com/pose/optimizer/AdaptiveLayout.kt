package com.pose.optimizer

import androidx.constraintlayout.widget.ConstraintSet
import com.pose.optimizer.databinding.ActivityMainBinding

/** Rearranges the existing views, so rotating does not destroy the session or camera models. */
object AdaptiveLayout {
    fun apply(binding: ActivityMainBinding, portrait: Boolean) {
        val margin = (12 * binding.root.resources.displayMetrics.density).toInt()
        val camera = binding.cameraFrame.id
        val panel = binding.sidePanel.id
        val parent = ConstraintSet.PARENT_ID
        ConstraintSet().apply {
            clone(binding.main)
            for (id in intArrayOf(camera, panel)) {
                for (edge in intArrayOf(ConstraintSet.START, ConstraintSet.END, ConstraintSet.TOP, ConstraintSet.BOTTOM)) clear(id, edge)
                constrainWidth(id, ConstraintSet.MATCH_CONSTRAINT)
                constrainHeight(id, ConstraintSet.MATCH_CONSTRAINT)
                constrainPercentWidth(id, 1f)
                constrainPercentHeight(id, 1f)
                constrainDefaultWidth(id, ConstraintSet.MATCH_CONSTRAINT_SPREAD)
                constrainDefaultHeight(id, ConstraintSet.MATCH_CONSTRAINT_SPREAD)
            }
            connect(camera, ConstraintSet.START, parent, ConstraintSet.START, margin)
            connect(camera, ConstraintSet.TOP, binding.headerBottom.id, ConstraintSet.BOTTOM, margin)
            connect(panel, ConstraintSet.END, parent, ConstraintSet.END, margin)
            connect(panel, ConstraintSet.BOTTOM, parent, ConstraintSet.BOTTOM, margin)
            if (portrait) {
                constrainPercentHeight(camera, 0.32f)
                connect(camera, ConstraintSet.END, parent, ConstraintSet.END, margin)
                connect(panel, ConstraintSet.START, parent, ConstraintSet.START, margin)
                connect(panel, ConstraintSet.TOP, camera, ConstraintSet.BOTTOM, margin)
            } else {
                constrainPercentWidth(camera, 0.43f)
                connect(camera, ConstraintSet.BOTTOM, parent, ConstraintSet.BOTTOM, margin)
                connect(panel, ConstraintSet.START, camera, ConstraintSet.END, margin)
                connect(panel, ConstraintSet.TOP, camera, ConstraintSet.TOP)
            }
            applyTo(binding.main)
        }
    }
}
