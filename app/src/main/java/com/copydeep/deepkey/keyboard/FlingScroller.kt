package com.copydeep.deepkey.keyboard

import android.os.Handler
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import kotlin.math.abs

/**
 * Reusable 1D inertial scroller + velocity tracker wrapper for candidate strips,
 * expanded candidate panels, and paged surfaces.
 *
 * Frame callbacks use [View.postOnAnimation] when attached and fall back to
 * [handler] when running standalone in instrumentation tests.
 */
internal class FlingScroller(
    private val view: View,
    private val handler: Handler,
    private val axis: Axis,
    private val fallbackFrameMs: Long,
    private val onScrollUpdate: (Float) -> Unit,
) {
    enum class Axis { HORIZONTAL, VERTICAL }

    private val scroller = OverScroller(view.context)
    private val minFlingVelocity: Float =
        ViewConfiguration.get(view.context).scaledMinimumFlingVelocity.toFloat()
    private val maxFlingVelocity: Float =
        ViewConfiguration.get(view.context).scaledMaximumFlingVelocity.toFloat()

    private var tracker: VelocityTracker? = null

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!scroller.computeScrollOffset()) return
            val current = when (axis) {
                Axis.HORIZONTAL -> scroller.currX.toFloat()
                Axis.VERTICAL -> scroller.currY.toFloat()
            }
            onScrollUpdate(current)
            postFrame()
        }
    }

    fun startTracking(event: MotionEvent) {
        recycleTracker()
        tracker = VelocityTracker.obtain().also { it.addMovement(event) }
    }

    fun addMovement(event: MotionEvent) {
        tracker?.addMovement(event)
    }

    /** Returns `(velocityX, velocityY)` in px/s for [pointerId], or `(0, 0)` if untracked. */
    fun computeVelocity(pointerId: Int): Pair<Float, Float> {
        val current = tracker ?: return 0f to 0f
        current.computeCurrentVelocity(1000, maxFlingVelocity)
        return current.getXVelocity(pointerId) to current.getYVelocity(pointerId)
    }

    fun recycleTracker() {
        tracker?.recycle()
        tracker = null
    }

    /** Starts a 1D fling clamped to `[0, maxScrollPx]` when speed exceeds system minimum. */
    fun fling(currentScrollPx: Float, velocityPxPerSec: Float, maxScrollPx: Float) {
        if (maxScrollPx <= 0f || abs(velocityPxPerSec) < minFlingVelocity) return
        val limit = maxScrollPx.toInt()
        val maxVel = maxFlingVelocity.toInt()
        val vel = velocityPxPerSec.toInt().coerceIn(-maxVel, maxVel)
        val start = currentScrollPx.toInt().coerceIn(0, limit)
        stop()
        when (axis) {
            Axis.HORIZONTAL -> scroller.fling(start, 0, vel, 0, 0, limit, 0, 0)
            Axis.VERTICAL -> scroller.fling(0, start, 0, vel, 0, 0, 0, limit)
        }
        postFrame()
    }

    fun stop() {
        view.removeCallbacks(frameRunnable)
        handler.removeCallbacks(frameRunnable)
        if (!scroller.isFinished) scroller.forceFinished(true)
    }

    fun reset() {
        stop()
        recycleTracker()
    }

    val minimumFlingVelocity: Float get() = minFlingVelocity

    private fun postFrame() {
        if (view.isAttachedToWindow) {
            view.postOnAnimation(frameRunnable)
        } else {
            handler.postDelayed(frameRunnable, fallbackFrameMs)
        }
    }
}
