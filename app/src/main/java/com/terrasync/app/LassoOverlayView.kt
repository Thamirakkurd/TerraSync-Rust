package com.terrasync.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.hypot

class LassoOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val points = mutableListOf<PointF>()
    private val path = Path()
    private var isClosed = false
    private val density = resources.displayMetrics.density
    private val dashIntervals = floatArrayOf(10f * density, 6f * density)
    private val dashCycle = 16f * density
    private val dashPhaseSteps = 60
    private val dashEffects = Array(dashPhaseSteps) { idx ->
        DashPathEffect(dashIntervals, -(dashCycle * idx / dashPhaseSteps))
    }
    private var lastDashStep = -1
    private var dashAnimator: ValueAnimator? = null
    private var fillAnimator: ValueAnimator? = null
    private var fillAlphaInt = 0x26

    var onLoopStarted: (() -> Unit)? = null
    var onLoopCompleted: ((List<PointF>) -> Unit)? = null

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2618794E")
        style = Paint.Style.FILL
    }

    private val haloStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B3FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 5.4f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#18794E")
        style = Paint.Style.STROKE
        strokeWidth = 3.2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        pathEffect = dashEffects[0]
    }

    private fun startDashAnimation() {
        if (UiAnimations.isReducedMotion(context)) {
            strokePaint.pathEffect = dashEffects[0]
            return
        }
        if (!isAttachedToWindow || visibility != VISIBLE || windowVisibility != VISIBLE) return
        if (dashAnimator?.isRunning == true) return
        dashAnimator?.cancel()
        lastDashStep = -1
        dashAnimator = ValueAnimator.ofInt(0, dashPhaseSteps - 1).apply {
            duration = 650L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val idx = (anim.animatedValue as Int).coerceIn(0, dashPhaseSteps - 1)
                if (idx != lastDashStep) {
                    lastDashStep = idx
                    strokePaint.pathEffect = dashEffects[idx]
                    postInvalidateOnAnimation()
                }
            }
            start()
        }
    }

    private fun stopAnimations() {
        dashAnimator?.cancel()
        dashAnimator = null
        fillAnimator?.cancel()
        fillAnimator = null
    }

    fun clearLoop() {
        stopAnimations()
        points.clear()
        path.reset()
        isClosed = false
        fillAlphaInt = 0x26
        fillPaint.alpha = fillAlphaInt
        lastDashStep = 0
        strokePaint.pathEffect = dashEffects[0]
        invalidate()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE || windowVisibility != VISIBLE) {
            stopAnimations()
        } else if (this.visibility == VISIBLE && isAttachedToWindow && points.size >= 2) {
            startDashAnimation()
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) {
            stopAnimations()
        } else if (this.visibility == VISIBLE && isAttachedToWindow && points.size >= 2) {
            startDashAnimation()
        }
    }

    override fun onDetachedFromWindow() {
        stopAnimations()
        super.onDetachedFromWindow()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (visibility != VISIBLE) return false
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                stopAnimations()
                points.clear()
                path.reset()
                isClosed = false
                points.add(PointF(x, y))
                path.moveTo(x, y)
                onLoopStarted?.invoke()
                startDashAnimation()
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val last = points.lastOrNull()
                if (last == null || hypot((x - last.x).toDouble(), (y - last.y).toDouble()) >= 4.0 * density) {
                    points.add(PointF(x, y))
                    path.lineTo(x, y)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (points.size >= 3) {
                    path.close()
                    isClosed = true
                    if (!UiAnimations.isReducedMotion(context)) {
                        fillAnimator?.cancel()
                        fillAnimator = ValueAnimator.ofInt(0, 0x28).apply {
                            duration = 170L
                            addUpdateListener { anim ->
                                fillAlphaInt = anim.animatedValue as Int
                                fillPaint.alpha = fillAlphaInt
                                postInvalidateOnAnimation()
                            }
                            start()
                        }
                    } else {
                        fillAlphaInt = 0x28
                        fillPaint.alpha = fillAlphaInt
                    }
                    invalidate()
                    onLoopCompleted?.invoke(points.toList())
                } else {
                    clearLoop()
                }
                return true
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (points.size >= 2) {
            if (isClosed) canvas.drawPath(path, fillPaint)
            canvas.drawPath(path, haloStrokePaint)
            canvas.drawPath(path, strokePaint)
        }
    }
}
