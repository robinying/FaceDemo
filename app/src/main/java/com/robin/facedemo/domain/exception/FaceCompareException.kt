package com.robin.facedemo.domain.exception

sealed class FaceCompareException(message: String, cause: Throwable? = null) :
    Exception(message, cause) {

    class ImageLoadException(message: String = "无法读取或解码图片", cause: Throwable? = null) :
        FaceCompareException(message, cause)

    class NoFaceDetectedException(message: String = "未检测到清晰人脸") :
        FaceCompareException(message)

    class EngineException(message: String = "人脸推理引擎异常", cause: Throwable? = null) :
        FaceCompareException(message, cause)
}
