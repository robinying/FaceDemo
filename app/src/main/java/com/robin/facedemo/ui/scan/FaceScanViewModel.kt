package com.robin.facedemo.ui.scan

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.robin.facedemo.data.repository.FaceRepositoryImpl
import com.robin.facedemo.domain.repository.FaceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.Size
import org.opencv.face.LBPHFaceRecognizer
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc
import java.util.concurrent.atomic.AtomicBoolean

class FaceScanViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: FaceRepository = FaceRepositoryImpl(application)
    
    private val _status = MutableLiveData<String>()
    val status: LiveData<String> = _status

    private val _recognitionResult = MutableLiveData<RecognitionResult>()
    val recognitionResult: LiveData<RecognitionResult> = _recognitionResult

    @Volatile
    private var recognizer: LBPHFaceRecognizer? = null
    
    private val isTraining = AtomicBoolean(false)
    private val isPredicting = AtomicBoolean(false)

    data class RecognitionResult(
        val name: String,
        val confidence: Double,
        val tip: String
    )

    fun saveFace(faceMat: Mat, personName: String) {
        val name = personName.trim()
        if (name.isEmpty()) {
            _status.value = "状态：请输入姓名后再录入。"
            return
        }
        if (faceMat.empty()) {
            _status.value = "状态：当前未检测到人脸，无法录入。"
            return
        }

        viewModelScope.launch {
            try {
                // Convert Mat to Bitmap for Repository
                val copy = faceMat.clone()
                val bitmap = Bitmap.createBitmap(copy.cols(), copy.rows(), Bitmap.Config.ARGB_8888)
                Utils.matToBitmap(copy, bitmap)
                copy.release()

                repository.addFace(bitmap, name)

                _status.value = "状态：已录入 $name"
            } catch (e: Exception) {
                _status.value = "状态：录入失败：${e.message ?: "未知错误"}"
            }
        }
    }

    fun trainRecognizer() {
        if (!isTraining.compareAndSet(false, true)) {
            _status.value = "状态：训练中，请稍候…"
            return
        }

        _status.value = "状态：开始训练（后台）…"

        viewModelScope.launch {
            try {
                val trainingData = repository.getTrainingData()
                if (trainingData.isEmpty()) {
                    _status.value = "状态：faces 目录为空，请先录入。"
                    return@launch
                }

                val images = ArrayList<Mat>(trainingData.size)
                val labels = ArrayList<Int>(trainingData.size)

                withContext(Dispatchers.Default) {
                    for ((file, label) in trainingData) {
                        val img = Imgcodecs.imread(file.absolutePath, Imgcodecs.IMREAD_GRAYSCALE)
                        if (img.empty()) continue

                        val face200 = Mat()
                        Imgproc.resize(img, face200, Size(200.0, 200.0))
                        Imgproc.equalizeHist(face200, face200)
                        img.release()

                        images.add(face200)
                        labels.add(label)
                    }
                }

                if (images.isEmpty()) {
                    _status.value = "状态：未能加载任何有效样本。"
                    return@launch
                }

                val labelsMat = MatOfInt(*labels.toIntArray())
                val lbph = LBPHFaceRecognizer.create()
                
                withContext(Dispatchers.Default) {
                    lbph.train(images, labelsMat)
                }

                for (m in images) m.release()
                labelsMat.release()

                recognizer = lbph
                _status.value = "状态：训练完成。样本数=${labels.size}"

            } catch (e: Exception) {
                _status.value = "状态：训练失败：${e.message ?: "未知错误"}"
            } finally {
                isTraining.set(false)
            }
        }
    }

    fun recognizeFace(currentFace: Mat) {
        val rec = recognizer
        if (rec == null) {
            _status.value = "状态：识别器未训练，请先点“训练”。"
            return
        }
        if (!isPredicting.compareAndSet(false, true)) {
            return
        }

        _status.value = "状态：识别中（后台）…"

        viewModelScope.launch {
            try {
                // Must clone because OpenCV operations are not thread-safe if modified elsewhere
                val face = currentFace.clone()
                val labelOut = IntArray(1)
                val confOut = DoubleArray(1)
                
                withContext(Dispatchers.Default) {
                    rec.predict(face, labelOut, confOut)
                    face.release()
                }

                val label = labelOut[0]
                val confidence = confOut[0]
                val name = repository.getFaceName(label) ?: "未知"

                val tip = if (confidence < 50) "匹配度极高" else if (confidence < 80) "匹配度一般" else "可能不是本人"
                
                _recognitionResult.value = RecognitionResult(name, confidence, tip)

            } catch (e: Exception) {
                _status.value = "状态：识别失败：${e.message ?: "未知错误"}"
            } finally {
                isPredicting.set(false)
            }
        }
    }
    
    fun setStatus(msg: String) {
        _status.value = msg
    }
}
