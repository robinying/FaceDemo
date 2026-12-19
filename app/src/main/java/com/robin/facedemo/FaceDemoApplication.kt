package com.robin.facedemo

import android.app.Application
import com.robin.facedemo.data.local.FaceStorage
import com.robin.facedemo.data.repository.FaceRepositoryImpl
import com.robin.facedemo.domain.repository.FaceRepository
import com.robin.facedemo.domain.service.FaceCompareService
import com.robin.facedemo.engine.FaceEngine
import com.robin.facedemo.engine.OnnxInsightFaceEngine

class FaceDemoApplication : Application() {

    val faceStorage: FaceStorage by lazy { FaceStorage(this) }

    val faceRepository: FaceRepository by lazy {
        FaceRepositoryImpl(this, faceStorage)
    }

    val faceEngine: FaceEngine by lazy {
        OnnxInsightFaceEngine(this)
    }

    val faceCompareService: FaceCompareService by lazy {
        FaceCompareService(faceEngine)
    }

    override fun onTerminate() {
        super.onTerminate()
        faceEngine.close()
    }
}
