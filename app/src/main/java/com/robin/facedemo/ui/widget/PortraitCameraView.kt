package com.robin.facedemo.ui.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.util.AttributeSet
import org.opencv.android.JavaCamera2View
import org.opencv.android.Utils
import org.opencv.core.Mat
import kotlin.math.min

/**
 * A custom CameraView that handles portrait orientation correctly.
 * It expects the onCameraFrame to return a Mat that might be rotated (e.g. 90 degrees).
 * It manages its own Bitmap cache to avoid crashes in Utils.matToBitmap when Mat size changes.
 * It also handles drawing the bitmap to the canvas with proper scaling (FitCenter).
 */
class PortraitCameraView : JavaCamera2View {

    constructor(context: Context, cameraId: Int) : super(context, cameraId)

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)

    private var mCacheBitmap: Bitmap? = null
    private val mMatrix = Matrix()
    private val mPaint = Paint()

    // Keep a local reference to the listener because mListener in parent is private
    private var mCustomListener: CvCameraViewListener2? = null

    init {
        // Initialize paint if needed (e.g. for filtering)
        mPaint.isFilterBitmap = true
        mPaint.isAntiAlias = true
    }

    override fun setCvCameraViewListener(listener: CvCameraViewListener2?) {
        super.setCvCameraViewListener(listener)
        mCustomListener = listener
    }

    override fun deliverAndDrawFrame(frame: CvCameraViewFrame?) {
        val modified: Mat?
        if (mCustomListener != null) {
            modified = mCustomListener!!.onCameraFrame(frame)
        } else {
            modified = frame?.rgba()
        }

        var bmpValid = true
        if (modified != null) {
            try {
                // Ensure bitmap matches the Mat size
                if (mCacheBitmap == null || mCacheBitmap!!.width != modified.width() || mCacheBitmap!!.height != modified.height()) {
                    mCacheBitmap?.recycle()
                    mCacheBitmap = Bitmap.createBitmap(modified.width(), modified.height(), Bitmap.Config.ARGB_8888)
                }

                // Convert Mat to Bitmap
                // This will not crash because we just ensured the bitmap size matches the Mat
                Utils.matToBitmap(modified, mCacheBitmap)
            } catch (e: Exception) {
                android.util.Log.e(TAG, "Mat type: " + modified.toString())
                android.util.Log.e(TAG, "Bitmap type: " + mCacheBitmap!!.width + "*" + mCacheBitmap!!.height)
                android.util.Log.e(TAG, "Utils.matToBitmap() throws an exception: " + e.message)
                bmpValid = false
            }
        }

        if (bmpValid && mCacheBitmap != null) {
            val canvas: Canvas? = holder.lockCanvas()
            if (canvas != null) {
                try {
                    canvas.drawColor(0, android.graphics.PorterDuff.Mode.CLEAR)

                    // Calculate scaling to fit the screen while maintaining aspect ratio
                    val viewWidth = canvas.width.toFloat()
                    val viewHeight = canvas.height.toFloat()
                    val bmpWidth = mCacheBitmap!!.width.toFloat()
                    val bmpHeight = mCacheBitmap!!.height.toFloat()

                    val scale = min(viewWidth / bmpWidth, viewHeight / bmpHeight)
                    
                    // Center the image
                    val dx = (viewWidth - bmpWidth * scale) / 2
                    val dy = (viewHeight - bmpHeight * scale) / 2

                    mMatrix.reset()
                    mMatrix.postScale(scale, scale)
                    mMatrix.postTranslate(dx, dy)

                    canvas.drawBitmap(mCacheBitmap!!, mMatrix, mPaint)

                    // If in debug mode, we might want to draw fps here, but skipping for now
                } finally {
                    holder.unlockCanvasAndPost(canvas)
                }
            }
        }
    }

    companion object {
        private const val TAG = "PortraitCameraView"
    }
}
