package com.robin.facedemo

import android.app.Application
import com.robin.facedemo.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class FaceDemoApplication : Application() {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // 启动后在后台静默预热 ONNX 会话与人脸库缓存，消除首次比对冷启动等待
        appScope.launch {
            container.faceEngine.warmup()
            container.faceRepository.ensureEmbeddingsMigrated(container.faceEngine)
        }
    }

    override fun onTerminate() {
        super.onTerminate()
        appScope.cancel()
        container.close()
    }
}
