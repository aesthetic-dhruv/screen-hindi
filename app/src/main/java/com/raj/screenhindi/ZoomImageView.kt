package com.raj.screenhindi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.ImageView
import kotlin.math.max
import kotlin.math.min

/** Simple pinch-to-zoom + drag-to-pan ImageView. Double tap resets. */
class ZoomImageView(context: Context) : ImageView(context) {

    private val drawMatrix = Matrix()
    private var bitmapWidth = 0
    private var bitmapHeight = 0
    private var fitted = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val current = currentScale()
                val target = (current * detector.scaleFactor).coerceIn(0.2f, 6f)
                val factor = target / current
                drawMatrix.postScale(factor, factor, detector.focusX, detector.focusY)
                imageMatrix = drawMatrix
                return true
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                fitToView()
                return true
            }

            override fun onScroll(
                e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float
            ): Boolean {
                if (scaleDetector.isInProgress) return false
                drawMatrix.postTranslate(-distanceX, -distanceY)
                imageMatrix = drawMatrix
                return true
            }
        }
    )

    init {
        scaleType = ScaleType.MATRIX
    }

    fun setZoomBitmap(bitmap: Bitmap) {
        bitmapWidth = bitmap.width
        bitmapHeight = bitmap.height
        fitted = false
        setImageBitmap(bitmap)
        if (width > 0 && height > 0) fitToView()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!fitted && bitmapWidth > 0) fitToView()
    }

    fun fitToView() {
        if (width == 0 || height == 0 || bitmapWidth == 0) return
        val scale = min(width.toFloat() / bitmapWidth, height.toFloat() / bitmapHeight)
        val dx = (width - bitmapWidth * scale) / 2f
        val dy = (height - bitmapHeight * scale) / 2f
        drawMatrix.reset()
        drawMatrix.postScale(scale, scale)
        drawMatrix.postTranslate(dx, dy)
        imageMatrix = drawMatrix
        fitted = true
    }

    private fun currentScale(): Float {
        val values = FloatArray(9)
        drawMatrix.getValues(values)
        return max(0.01f, values[Matrix.MSCALE_X])
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        return true
    }
}
