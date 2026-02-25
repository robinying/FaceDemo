package com.robin.facedemo.ui.list

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.robin.facedemo.R
import com.robin.facedemo.data.repository.FaceRepositoryImpl
import com.robin.facedemo.domain.model.Face
import com.robin.facedemo.domain.repository.FaceRepository
import com.robin.facedemo.utils.OpenCvCascadeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.MatOfRect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.android.OpenCVLoader

class FaceListViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: FaceRepository = FaceRepositoryImpl(application)

    init {
        if (!OpenCVLoader.initDebug()) {
            android.util.Log.e("FaceListViewModel", "OpenCV initialization failed!")
        }
    }

    private val _faces = MutableLiveData<List<Face>>()
    val faces: LiveData<List<Face>> = _faces

    private val _status = MutableLiveData<String>()
    val status: LiveData<String> = _status

    private val _detectedFace = MutableLiveData<Bitmap?>()
    val detectedFace: LiveData<Bitmap?> = _detectedFace

    fun loadFaces() {
        viewModelScope.launch {
            try {
                _faces.value = repository.getAllFaces()
            } catch (e: Exception) {
                _status.value = "Error loading faces: ${e.message}"
            }
        }
    }

    fun detectFace(uri: Uri) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.Default) {
                try {
                    val context = getApplication<Application>()
                    val inputStream = context.contentResolver.openInputStream(uri) ?: return@withContext null
                    val originalBitmap = BitmapFactory.decodeStream(inputStream)
                    inputStream.close()
                    
                    if (originalBitmap == null) return@withContext null
                    
                    val mat = Mat()
                    Utils.bitmapToMat(originalBitmap, mat)
                    
                    val grayMat = Mat()
                    Imgproc.cvtColor(mat, grayMat, Imgproc.COLOR_BGR2GRAY)
                    
                    val cascade = OpenCvCascadeUtil.loadFaceCascade(
                        context, 
                        R.raw.haarcascade_frontalface_alt, 
                        "haarcascade_frontalface_alt.xml"
                    )
                    
                    val faces = MatOfRect()
                    cascade?.detectMultiScale(grayMat, faces)
                    
                    val faceArray = faces.toArray()
                    if (faceArray.isEmpty()) return@withContext null
                    
                    val faceRect = faceArray.maxByOrNull { it.width * it.height }!!
                    val faceColorMat = Mat(mat, faceRect)
                    val resizedMat = Mat()
                    Imgproc.resize(faceColorMat, resizedMat, Size(200.0, 200.0))
                    
                    val faceBitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
                    Utils.matToBitmap(resizedMat, faceBitmap)
                    
                    faceColorMat.release()
                    resizedMat.release()
                    
                    faceBitmap
                } catch (e: Exception) {
                    e.printStackTrace()
                    null
                }
            }
            
            if (bitmap != null) {
                _detectedFace.value = bitmap
            } else {
                _status.value = "未检测到人脸或无法读取图片"
            }
        }
    }

    fun addFace(bitmap: Bitmap, name: String) {
        viewModelScope.launch {
            try {
                repository.addFace(bitmap, name)
                _status.value = "保存成功"
                loadFaces()
            } catch (e: Exception) {
                _status.value = "Error adding face: ${e.message}"
            }
        }
    }
    
    fun deleteFaces(faces: List<Face>) {
        viewModelScope.launch {
            try {
                repository.deleteFaces(faces)
                _status.value = "删除成功"
                loadFaces()
            } catch (e: Exception) {
                _status.value = "删除失败: ${e.message}"
            }
        }
    }
    
    fun clearDetectedFace() {
        _detectedFace.value = null
    }
}
