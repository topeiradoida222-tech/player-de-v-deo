package com.meuplayer.app

import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView

/** ImageView com zoom por pinça, arrastar e toque duplo. */
class ZoomImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatImageView(context, attrs) {

    var onTap: (() -> Unit)? = null

    private val m = Matrix()
    private val v = FloatArray(9)
    private var baseScale = 1f
    private val maxFactor = 6f

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val cur = currentScale()
            val target = (cur * d.scaleFactor).coerceIn(baseScale, baseScale * maxFactor)
            val f = target / cur
            m.postScale(f, f, d.focusX, d.focusY)
            fixTranslation()
            imageMatrix = m
            return true
        }
    })

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (isZoomed() && !scaleDetector.isInProgress) {
                m.postTranslate(-dx, -dy)
                fixTranslation()
                imageMatrix = m
            }
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            val cur = currentScale()
            val target = if (cur > baseScale * 1.05f) baseScale else baseScale * 2.5f
            val f = target / cur
            m.postScale(f, f, e.x, e.y)
            fixTranslation()
            imageMatrix = m
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            onTap?.invoke()
            return true
        }
    })

    init {
        scaleType = ScaleType.MATRIX
    }

    private fun currentScale(): Float {
        m.getValues(v)
        return v[Matrix.MSCALE_X]
    }

    private fun isZoomed() = currentScale() > baseScale * 1.01f

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        resetFit()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        resetFit()
    }

    private fun resetFit() {
        val d = drawable ?: return
        if (width == 0 || height == 0) return
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        if (dw <= 0f || dh <= 0f) return
        baseScale = minOf(width / dw, height / dh)
        m.reset()
        m.postScale(baseScale, baseScale)
        m.postTranslate((width - dw * baseScale) / 2f, (height - dh * baseScale) / 2f)
        imageMatrix = m
    }

    private fun fixTranslation() {
        val d = drawable ?: return
        val r = RectF(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        m.mapRect(r)
        var dx = 0f
        var dy = 0f
        if (r.width() <= width) dx = (width - r.width()) / 2f - r.left
        else if (r.left > 0) dx = -r.left
        else if (r.right < width) dx = width - r.right
        if (r.height() <= height) dy = (height - r.height()) / 2f - r.top
        else if (r.top > 0) dy = -r.top
        else if (r.bottom < height) dy = height - r.bottom
        m.postTranslate(dx, dy)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestures.onTouchEvent(event)
        // Com zoom, o toque é nosso (não deixa o ViewPager trocar de foto)
        parent?.requestDisallowInterceptTouchEvent(isZoomed() || event.pointerCount > 1)
        return true
    }
}
