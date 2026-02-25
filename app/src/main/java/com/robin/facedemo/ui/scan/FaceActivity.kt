package com.robin.facedemo.ui.scan

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.SurfaceView
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.robin.facedemo.R
import com.robin.facedemo.ui.widget.PortraitCameraView
import com.robin.facedemo.utils.OpenCvCascadeUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.android.CameraBridgeViewBase
import org.opencv.android.OpenCVLoader
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfRect
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.objdetect.CascadeClassifier
import kotlin.math.max

class FaceActivity : AppCompatActivity(), CameraBridgeViewBase.CvCameraViewListener2 {

    companion object {
        private const val TAG = "FaceActivity"
    }

    private lateinit var tvStatus: TextView
    private lateinit var etPersonName: EditText
    private lateinit var btnEnroll: Button
    private lateinit var btnTrain: Button
    private lateinit var btnRecognize: Button
    private lateinit var cameraView: PortraitCameraView

    private val viewModel: FaceScanViewModel by viewModels()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var faceCascade: CascadeClassifier? = null
    private var eyeCascade: CascadeClassifier? = null
    private var smileCascade: CascadeClassifier? = null
    
    @Volatile
    private var latestFaceGray200: Mat? = null

    @Volatile
    private var latestFaceColor200: Mat? = null

    private var mRgba: Mat? = null
    private var mGray: Mat? = null

    private var lastFaceRect: Rect? = null

    private var frameCount = 0
    private val detectEveryNFrames = 3

    // Filter Types
    private enum class FilterType {
        NONE, CARTOON, SKETCH, OIL, SEPIA
    }
    private var currentFilter = FilterType.NONE

    // Feature Detection Caching
    private var lastEyes: List<Rect> = ArrayList()
    private var lastSmiles: List<Rect> = ArrayList()
    private var smileLingerCounter = 0
    private val MAX_SMILE_LINGER = 10 // Keep smile indicator for ~10 frames

    private var mFilteredMat: Mat? = null

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                viewModel.setStatus("状态：相机权限已授予，初始化 OpenCV…")
                initOpenCvAsync()
            } else {
                viewModel.setStatus("状态：未授予相机权限，无法使用。")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_face)

        setupStatusBar()

        tvStatus = findViewById(R.id.tvStatus)
        etPersonName = findViewById(R.id.etPersonName)
        btnEnroll = findViewById(R.id.btnEnroll)
        btnTrain = findViewById(R.id.btnTrain)
        btnRecognize = findViewById(R.id.btnRecognize)
        cameraView = findViewById(R.id.cameraView)

        setupFilters()

        cameraView.visibility = SurfaceView.VISIBLE
        cameraView.setCvCameraViewListener(this)

        btnEnroll.setOnClickListener {
            val name = etPersonName.text?.toString()?.trim().orEmpty()
            latestFaceColor200?.let { face ->
                viewModel.saveFace(face, name)
            } ?: run {
                viewModel.setStatus("状态：当前未检测到可用人脸。")
            }
        }
        btnTrain.setOnClickListener { viewModel.trainRecognizer() }
        btnRecognize.setOnClickListener {
            val face = latestFaceGray200
            if (face == null || face.empty()) {
                viewModel.setStatus("状态：当前未检测到可用人脸。")
            } else {
                viewModel.recognizeFace(face)
            }
        }

        cameraView.setCameraIndex(CameraBridgeViewBase.CAMERA_ID_FRONT)
        
        observeViewModel()

        checkCameraPermission()
    }

    private fun setupFilters() {
        findViewById<Button>(R.id.btnFilterNone).setOnClickListener { currentFilter = FilterType.NONE }
        findViewById<Button>(R.id.btnFilterCartoon).setOnClickListener { currentFilter = FilterType.CARTOON }
        findViewById<Button>(R.id.btnFilterSketch).setOnClickListener { currentFilter = FilterType.SKETCH }
        findViewById<Button>(R.id.btnFilterOil).setOnClickListener { currentFilter = FilterType.OIL }
        findViewById<Button>(R.id.btnFilterSepia).setOnClickListener { currentFilter = FilterType.SEPIA }
    }

    private fun applyFilter(src: Mat, dst: Mat): Mat {
        if (currentFilter == FilterType.NONE) return src

        when (currentFilter) {
            FilterType.CARTOON -> {
                // Cartoon effect: Bilateral Filter + Edge Detection
                // FIX: Bilateral Filter requires 1 or 3 channels (RGB/Gray), but input is RGBA (4 channels).
                // Convert RGBA to RGB first.
                val rgb = Mat()
                Imgproc.cvtColor(src, rgb, Imgproc.COLOR_RGBA2RGB)
                
                val color = Mat()
                // Reduced d from 9 to 5 for performance, while keeping sigma high for smoothing
                Imgproc.bilateralFilter(rgb, color, 5, 75.0, 75.0)
                rgb.release()
                
                // Edge detection
                val gray = Mat()
                Imgproc.cvtColor(src, gray, Imgproc.COLOR_RGBA2GRAY)
                Imgproc.medianBlur(gray, gray, 7)
                val edges = Mat()
                Imgproc.adaptiveThreshold(gray, edges, 255.0, Imgproc.ADAPTIVE_THRESH_MEAN_C, Imgproc.THRESH_BINARY, 9, 2.0)
                gray.release()
                
                // Combine color and edges
                // We need to convert edges (1 channel) to RGB (3 channels) to combine with color (3 channels)
                val edgesRgb = Mat()
                Imgproc.cvtColor(edges, edgesRgb, Imgproc.COLOR_GRAY2RGB)
                edges.release()
                
                val cartoonRgb = Mat()
                Core.bitwise_and(color, edgesRgb, cartoonRgb)
                color.release()
                edgesRgb.release()
                
                // Convert result back to RGBA for display
                Imgproc.cvtColor(cartoonRgb, dst, Imgproc.COLOR_RGB2RGBA)
                cartoonRgb.release()
            }
            FilterType.SKETCH -> {
                // Pencil Sketch: Gray -> Invert -> GaussianBlur -> Color Dodge (simulated by divide)
                val gray = Mat()
                Imgproc.cvtColor(src, gray, Imgproc.COLOR_RGBA2GRAY)
                val inverted = Mat()
                Core.bitwise_not(gray, inverted)
                val blurred = Mat()
                Imgproc.GaussianBlur(inverted, blurred, Size(21.0, 21.0), 0.0)
                val invertedBlurred = Mat()
                Core.bitwise_not(blurred, invertedBlurred)
                
                val sketch = Mat()
                Core.divide(gray, invertedBlurred, sketch, 256.0)
                
                Imgproc.cvtColor(sketch, dst, Imgproc.COLOR_GRAY2RGBA)
                
                gray.release()
                inverted.release()
                blurred.release()
                invertedBlurred.release()
                sketch.release()
            }
            FilterType.OIL -> {
                 // Simple oil painting effect approximation using pyramid mean shift filtering
                 // Real oil painting is computationally expensive for real-time. 
                 // We will use a simplified approach: convert to RGB (required for pyrMeanShiftFiltering) -> filter -> convert back
                 
                 // OPTIMIZATION: Downscale image significantly to improve performance (fix lag)
                 // pyrMeanShiftFiltering is O(N^2) or worse depending on implementation, so reducing N is critical.
                 val rgb = Mat()
                 Imgproc.cvtColor(src, rgb, Imgproc.COLOR_RGBA2RGB)
                 
                 val small = Mat()
                 // Downscale factor (e.g. 4x smaller dimensions = 16x faster processing)
                 val scale = 0.25 
                 val smallSize = Size(src.cols() * scale, src.rows() * scale)
                 Imgproc.resize(rgb, small, smallSize, 0.0, 0.0, Imgproc.INTER_LINEAR)
                 rgb.release()

                 val filtered = Mat()
                 // reduced spatialRadius and colorRadius for performance if needed
                 Imgproc.pyrMeanShiftFiltering(small, filtered, 10.0, 20.0)
                 small.release()
                 
                 val large = Mat()
                 // Upscale back to original size
                 Imgproc.resize(filtered, large, src.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
                 filtered.release()

                 Imgproc.cvtColor(large, dst, Imgproc.COLOR_RGB2RGBA)
                 
                 large.release()
            }
            FilterType.SEPIA -> {
                // Sepia: Multiply with a transformation matrix
                // Simplified: Gray -> Apply Sepia Tone
                val mSepiaKernel = Mat(4, 4, org.opencv.core.CvType.CV_32F)
                mSepiaKernel.put(0, 0, /* R */ 0.189, 0.769, 0.393, 0.0)
                mSepiaKernel.put(1, 0, /* G */ 0.168, 0.686, 0.349, 0.0)
                mSepiaKernel.put(2, 0, /* B */ 0.131, 0.534, 0.272, 0.0)
                mSepiaKernel.put(3, 0, /* A */ 0.000, 0.000, 0.000, 1.0)

                Core.transform(src, dst, mSepiaKernel)
                mSepiaKernel.release()
            }
            else -> src.copyTo(dst)
        }
        return dst
    }

    private fun setupStatusBar() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            )
        } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }
    }
    
    private fun observeViewModel() {
        viewModel.status.observe(this) { status ->
            tvStatus.text = status
        }
        
        viewModel.recognitionResult.observe(this) { result ->
            val confidenceStr = "%.1f".format(result.confidence)
            tvStatus.text = "识别结果：${result.name}\n(置信度: $confidenceStr - ${result.tip})"
        }
    }

    private fun checkCameraPermission() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            viewModel.setStatus("状态：请求相机权限…")
            permissionLauncher.launch(Manifest.permission.CAMERA)
        } else {
            viewModel.setStatus("状态：初始化 OpenCV…")
            initOpenCvAsync()
        }
    }

    override fun onResume() {
        super.onResume()
        if (faceCascade != null) {
            cameraView.enableView()
        }
    }

    override fun onPause() {
        super.onPause()
        cameraView.disableView()
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraView.disableView()
        scope.coroutineContext.cancel()
        latestFaceGray200?.release()
        latestFaceGray200 = null
        latestFaceColor200?.release()
        latestFaceColor200 = null
    }

    private fun initOpenCvAsync() {
        scope.launch {
            val ok = withContext(Dispatchers.Default) {
                OpenCVLoader.initDebug()
            }
            if (!ok) {
                viewModel.setStatus("状态：OpenCV 初始化失败（initDebug=false）。")
                return@launch
            }

            faceCascade = OpenCvCascadeUtil.loadFaceCascade(
                context = this@FaceActivity,
                rawResId = R.raw.haarcascade_frontalface_alt,
                outFileName = "haarcascade_frontalface_alt.xml"
            )
            
            eyeCascade = OpenCvCascadeUtil.loadCascade(
                context = this@FaceActivity,
                rawResId = R.raw.haarcascade_eye,
                outFileName = "haarcascade_eye.xml"
            )

            smileCascade = OpenCvCascadeUtil.loadCascade(
                context = this@FaceActivity,
                rawResId = R.raw.haarcascade_smile,
                outFileName = "haarcascade_smile.xml"
            )

            if (faceCascade == null) {
                viewModel.setStatus("状态：人脸检测器加载失败（cascade 为空）。")
                return@launch
            }

            viewModel.setStatus("状态：初始化完成，可开始检测/录入。")
            cameraView.enableView()
        }
    }

    override fun onCameraViewStarted(width: Int, height: Int) {
        mRgba = Mat()
        mGray = Mat()
        mFilteredMat = Mat()
    }

    override fun onCameraViewStopped() {
        mRgba?.release()
        mGray?.release()
        mFilteredMat?.release()
        mRgba = null
        mGray = null
        mFilteredMat = null
    }

    override fun onCameraFrame(inputFrame: CameraBridgeViewBase.CvCameraViewFrame): Mat {
        val rgba = inputFrame.rgba()
        val gray = inputFrame.gray()

        if (mRgba == null || mGray == null) {
            return rgba
        }

        // 1. Rotate input frames to portrait
        Core.rotate(rgba, mRgba!!, Core.ROTATE_90_COUNTERCLOCKWISE)
        Core.rotate(gray, mGray!!, Core.ROTATE_90_COUNTERCLOCKWISE)

        // 2. Prepare source Mats
        val originalRgba = mRgba!!
        val originalGray = mGray!!

        // 3. Apply Filter (Result stored in processRgba)
        // Note: applyFilter returns a new Mat if filter is active, or originalRgba if NONE.
        // We need to manage the lifecycle of the new Mat if created.
        var displayRgba = originalRgba
        
        if (currentFilter != FilterType.NONE) {
            // Re-initialize mFilteredMat if needed (e.g. if size changed, though usually fixed)
            if (mFilteredMat == null) {
                mFilteredMat = Mat()
            }
            // Use the persistent buffer for filter output
            val filtered = applyFilter(originalRgba, mFilteredMat!!)
            displayRgba = filtered
        }

        // 4. Face Detection Logic (Always use originalGray for detection speed/accuracy)
        val cascade = faceCascade
        if (cascade == null) {
            return displayRgba
        }

        frameCount++
        val shouldDetect = frameCount % detectEveryNFrames == 0

        if (!shouldDetect) {
            // Draw cached results on the DISPLAY frame (filtered or original)
            lastFaceRect?.let { rect ->
                drawRect(displayRgba, rect)
                drawFeatures(displayRgba, rect)
            }
            return displayRgba
        }

        // --- Detection Start ---
        val eq = Mat()
        try {
            Imgproc.equalizeHist(originalGray, eq)
        } catch (e: Exception) {
            eq.release()
            return displayRgba
        }

        val faces = MatOfRect()
        try {
            cascade.detectMultiScale(
                eq,
                faces,
                1.1,
                3,
                0,
                Size(80.0, 80.0),
                Size()
            )
        } catch (_: Exception) {
            eq.release()
            return displayRgba
        }

        val faceArray = faces.toArray()
        if (faceArray.isNotEmpty()) {
            val best = faceArray.maxByOrNull { it.width * it.height }!!
            
            lastFaceRect = best

            // Draw on display frame
            drawRect(displayRgba, best)

            // For recognition/saving, we might want the ORIGINAL or FILTERED face?
            // Usually recognition needs original.
            // Let's use ORIGINAL for recognition/saving logic.
            val safeEqRect = safeRect(best, eq)
            val safeColorRect = safeRect(best, originalRgba) // Use original for saving

            val faceGrayRoi = try {
                Mat(eq, safeEqRect)
            } catch (_: Exception) {
                null
            }

            // --- Detect Eyes and Smile within Face ROI ---
            if (faceGrayRoi != null && !faceGrayRoi.empty()) {
                detectFeatures(faceGrayRoi, best)
            } else {
                if (smileLingerCounter > 0) smileLingerCounter--
            }
            // Draw features on display frame
            drawFeatures(displayRgba, best)
            // ---------------------------------------------

            val faceColorRoi = try {
                Mat(originalRgba, safeColorRect)
            } catch (_: Exception) {
                null
            }

            if (faceGrayRoi != null && !faceGrayRoi.empty()) {
                val gray200 = Mat()
                Imgproc.resize(faceGrayRoi, gray200, Size(200.0, 200.0))
                Imgproc.equalizeHist(gray200, gray200)

                val oldGray = latestFaceGray200
                latestFaceGray200 = gray200
                oldGray?.release()
                faceGrayRoi.release()
            }

            if (faceColorRoi != null && !faceColorRoi.empty()) {
                val color200 = Mat()
                Imgproc.resize(faceColorRoi, color200, Size(200.0, 200.0))

                val oldColor = latestFaceColor200
                latestFaceColor200 = color200
                oldColor?.release()
                faceColorRoi.release()
            } else {
                lastFaceRect = null
                smileLingerCounter = 0
                lastEyes = ArrayList()
                lastSmiles = ArrayList()
            }
            
            eq.release()
            return displayRgba
        }

        eq.release()
        return displayRgba
    }
    
    private fun drawRect(mat: Mat, rect: Rect) {
        Imgproc.rectangle(
            mat,
            Point(rect.x.toDouble(), rect.y.toDouble()),
            Point((rect.x + rect.width).toDouble(), (rect.y + rect.height).toDouble()),
            Scalar(0.0, 255.0, 0.0, 255.0),
            3
        )
    }

    private fun detectFeatures(faceGrayRoi: Mat, faceRect: Rect) {
        val faceW = faceGrayRoi.cols()
        val faceH = faceGrayRoi.rows()

        // 1. Detect Eyes (Usually in the upper 50-60% of the face)
        eyeCascade?.let { eyeDetector ->
            // Define ROI for eyes: Top 60% of face
            val eyesRoiRect = Rect(0, 0, faceW, (faceH * 0.6).toInt())
            val eyesRoi = Mat(faceGrayRoi, eyesRoiRect)
            
            val eyes = MatOfRect()
            try {
                eyeDetector.detectMultiScale(
                    eyesRoi,
                    eyes,
                    1.1,
                    3,
                    0,
                    Size(30.0, 30.0),
                    Size()
                )
                
                val eyeArray = eyes.toArray()
                // Store eyes relative to face
                val newEyes = ArrayList<Rect>()
                for (eye in eyeArray) {
                    newEyes.add(eye)
                }
                lastEyes = newEyes

            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                // Manually release the created ROI mat
                // In Java/Kotlin OpenCV wrapper, Mat(Mat, Rect) creates a new header for the submatrix
                // We should release it if we are done with it, although it shares data.
                // However, the Mat constructor for ROI creates a new Mat object that needs release() to free the JNI reference.
                eyesRoi.release()
                eyes.release()
            }
        }

        // 2. Detect Smile (Usually in the lower 40-50% of the face)
        smileCascade?.let { smileDetector ->
            // Define ROI for smile: Bottom 40% of face to exclude nose more effectively
            val smileRoiY = (faceH * 0.6).toInt()
            val smileRoiH = faceH - smileRoiY
            val smileRoiRect = Rect(0, smileRoiY, faceW, smileRoiH)
            val smileRoi = Mat(faceGrayRoi, smileRoiRect)

            val smiles = MatOfRect()
            try {
                smileDetector.detectMultiScale(
                    smileRoi,
                    smiles,
                    1.8, // Higher scale factor for speed
                    30,  // INCREASED from 20 to 30 to reduce false positives significantly
                    0,
                    Size(30.0, 30.0), // INCREASED minimum size from 25 to 30
                    Size()
                )

                val smileArray = smiles.toArray()
                if (smileArray.isNotEmpty()) {
                    // Reset/Increase linger counter
                    smileLingerCounter = MAX_SMILE_LINGER
                    
                    val newSmiles = ArrayList<Rect>()
                    for (smile in smileArray) {
                        // Adjust smile Y to be relative to Face Top (not Smile ROI Top)
                        val adjustedSmile = Rect(smile.x, smileRoiY + smile.y, smile.width, smile.height)
                        newSmiles.add(adjustedSmile)
                    }
                    lastSmiles = newSmiles
                } else {
                     if (smileLingerCounter > 0) smileLingerCounter--
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                smileRoi.release()
                smiles.release()
            }
        }
    }

    private fun drawFeatures(rgba: Mat, faceRect: Rect) {
        // Draw Eyes
        for (eye in lastEyes) {
            val eyeCenterX = faceRect.x + eye.x + eye.width / 2
            val eyeCenterY = faceRect.y + eye.y + eye.height / 2
            val radius = (eye.width + eye.height) / 4

            Imgproc.circle(
                rgba,
                Point(eyeCenterX.toDouble(), eyeCenterY.toDouble()),
                radius,
                Scalar(255.0, 0.0, 0.0, 255.0), // Red for eyes
                2
            )
        }

        // Draw Smile if lingering
        if (smileLingerCounter > 0) {
             // Simple expression tracking text
             Imgproc.putText(
                rgba,
                "Smiling",
                Point(faceRect.x.toDouble(), (faceRect.y - 10).toDouble()),
                Core.FONT_HERSHEY_SIMPLEX,
                2.0,
                Scalar(255.0, 255.0, 0.0, 255.0),
                3
            )

            for (smile in lastSmiles) {
                val smileRectX = faceRect.x + smile.x
                val smileRectY = faceRect.y + smile.y // already adjusted in detectFeatures

                Imgproc.rectangle(
                    rgba,
                    Point(smileRectX.toDouble(), smileRectY.toDouble()),
                    Point((smileRectX + smile.width).toDouble(), (smileRectY + smile.height).toDouble()),
                    Scalar(255.0, 255.0, 0.0, 255.0), // Cyan/Yellowish for smile
                    2
                )
            }
        }
    }

    private fun safeRect(r: Rect, within: Mat): Rect {
        val x = max(0, r.x)
        val y = max(0, r.y)
        val w = max(0, kotlin.math.min(r.width, within.cols() - x))
        val h = max(0, kotlin.math.min(r.height, within.rows() - y))
        return Rect(x, y, w, h)
    }
}
