# Android 端侧离线人脸比对实施计划（ML Kit + ONNX Runtime / InsightFace）

**日期：** 2026-12-18  
**方案：** 方案一（Android 端侧本地推理，完全离线、零服务器成本、照片不离端）  
**对齐基准：** 与本仓库 Python 版 `InsightFaceEngine`（[insightface_engine.py](../src/face_compare/engines/insightface_engine.py)）及 Sigmoid 评分曲线（[service.py](../src/face_compare/service.py)）保持算法与阈值一致。

---

## 1. 方案概述与端侧推理流水线

本方案在 Android 设备本地完成完整的人脸检测、对齐、特征提取与相似度评分，无需 Python 环境和云端接口。

```mermaid
flowchart LR
    A["本地图片 / Uri"] --> B["EXIF 旋转纠偏 + 降采样\n(长边 <= 1280px)"]
    B --> C["Google ML Kit\n人脸检测 + 5点关键点"]
    C --> D["纯 Kotlin 仿射对齐\n(Umeyama 相似变换 -> 112x112)"]
    D --> E["预处理\nRGB 归一化 [-1, 1] + NCHW"]
    E --> F["ONNX Runtime Android\nw600k_mbf.onnx (ArcFace)"]
    F --> G["L2 归一化 512 维向量"]
    G --> H["余弦距离 + Sigmoid 评分\n(threshold=0.65, k=6.0)"]
    H --> I["CompareResult / BatchResult"]
```

### 核心选型理由
| 环节 | 选型 | 理由 |
|---|---|---|
| 人脸检测 + 关键点 | **Google ML Kit Face Detection** (`bundled`) | 免额外检测模型体积、速度极快（20~40ms）、原生支持 5 点面部地标 |
| 人脸对齐裁剪 | **纯 Kotlin 2D 相似变换 + Android `Matrix`** | 无需引入 40MB+ 的 OpenCV Android SDK |
| 特征提取引擎 | **ONNX Runtime Android** + **`w600k_mbf.onnx`** | 来自 InsightFace `buffalo_s`（MobileFaceNet ArcFace），仅 ~13MB，精度远超 dlib |
| 相似度评分 | **余弦距离 + Sigmoid 曲线** | 与 Python 端公式完全一致，支持 1对1 与 1对多批量排序 |

---

## 2. 模型准备与打包策略

### 2.1 模型规格（`w600k_mbf.onnx`）
从 InsightFace 官方 `buffalo_s.zip` 中提取 **`w600k_mbf.onnx`**（约 13MB）：
- **输入 Tensor**：名称 `input.1`（具体以 `OrtSession.inputNames` 动态读取为准），形状 `[1, 3, 112, 112]`，`float32`，通道顺序 **RGB**，像素归一化 `(pixel - 127.5f) / 127.5f`。
- **输出 Tensor**：形状 `[1, 512]`，`float32`，做 L2 归一化后即得到单位特征向量。
- **可选高精度替换**：若业务允许首次启动按需下载，可将模型替换为 `buffalo_l` 中的 `w600k_r50.onnx`（约 166MB），输入输出规格与代码**完全兼容、零代码改动**。

### 2.2 Gradle 依赖与资源配置
在 `app/build.gradle.kts` 中配置：

```kotlin
android {
    androidResources {
        // 禁止压缩 .onnx 文件，便于 ONNX Runtime 直接读取并减少内存拷贝
        noCompress += "onnx"
    }
}

dependencies {
    // Google ML Kit 人脸检测（内置模型，完全离线）
    implementation("com.google.mlkit:face-detection:16.1.7")

    // ONNX Runtime Mobile
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")

    // EXIF 方向读取与协程
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
```

> **包体优化建议**：如果仅发布到 `arm64-v8a`（现代主流安卓机），可在 `ndk { abiFilters += listOf("arm64-v8a") }` 过滤 ABI，总 APK 增量可控制在 **18~22MB** 以内（含模型 + ML Kit + ONNX Runtime）。

---

## 3. Android 模块分层设计

沿用本仓库 Python 端的清晰分层架构，将 UI、领域服务与推理引擎彻底解耦：

```text
app/src/main/java/com/example/facecompare/
├── domain/
│   ├── model/
│   │   ├── CompareConfig.kt          # threshold=0.65f, steepness=6.0f, highCutoff=80f, mediumCutoff=50f
│   │   ├── Conclusion.kt             # HIGH_MATCH / POSSIBLE_MATCH / DIFFERENT
│   │   ├── FaceExtractionResult.kt   # encoding: FloatArray, faceCount: Int, warnings: List<String>
│   │   ├── CompareResult.kt          # source, target, distance, threshold, similarity, conclusion, warnings
│   │   └── BatchCompareResult.kt     # 1对多批量结果（按相似度降序，单图失败不中断整批）
│   ├── exception/
│   │   └── FaceCompareException.kt   # ImageLoadException / NoFaceDetectedException / EngineException
│   ├── Scoring.kt                    # cosineDistance() + calculateSimilarity() + classifyConclusion()
│   └── FaceCompareService.kt         # comparePair() / compareBatch()（协程 suspend，源图仅编码一次）
├── engine/
│   ├── FaceEngine.kt                 # 可插拔引擎接口（Closeable）
│   ├── ImageDecoder.kt               # Uri/File -> EXIF 纠偏 + 降采样 Bitmap
│   ├── MlKitFaceDetector.kt          # ML Kit 检测，多人脸取最大框并记录 warning，提取 5 点关键点
│   ├── FaceAligner.kt                # 5 点相似变换（Umeyama 算法）裁剪 112x112 标准人脸
│   └── OnnxInsightFaceEngine.kt      # ONNX Runtime 加载 w600k_mbf.onnx，复用 OrtSession
└── ui/
    ├── CompareViewModel.kt           # StateFlow 管理单张/批量比对状态与进度
    └── CompareScreen.kt              # Jetpack Compose 界面（选图、展示分数/结论、批量排行榜）
```

---

## 4. 关键技术细节与避坑指南

### 4.1 EXIF 旋转纠偏与大图降采样
- 手机拍摄的照片常有 `EXIF_ORIENTATION = 90/180/270`，且分辨率高达 4000×3000（5~10MB）。
- 解码策略：
  1. 先用 `BitmapFactory.Options(inJustDecodeBounds = true)` 读取宽高，计算 `inSampleSize` 将长边缩放到 **≤ 1280px**；
  2. 使用 `ExifInterface` 读取旋转角并用 `Matrix` 摆正；
  3. 及时释放中间临时 `Bitmap`，防止批量比对时 OOM。

### 4.2 ML Kit 5 点关键点与 ArcFace 标准模板对齐
- 初始化 ML Kit 时必须开启全地标模式：
  ```kotlin
  val options = FaceDetectorOptions.Builder()
      .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
      .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
      .build()
  ```
- 按顺序提取 5 个关键点：
  1. `FaceLandmark.LEFT_EYE`
  2. `FaceLandmark.RIGHT_EYE`
  3. `FaceLandmark.NOSE_BASE`
  4. `FaceLandmark.MOUTH_LEFT`
  5. `FaceLandmark.MOUTH_RIGHT`
  > **降级兜底**：若极端侧脸导致个别关键点缺失，回退为基于 `face.boundingBox` 等比例外扩 15% 后居中裁剪缩放到 `112×112`（并记录 warning）。
- ArcFace 官方 `112×112` 目标模板坐标：
  ```kotlin
  val ARC_FACE_DST = arrayOf(
      PointF(38.2946f, 51.6963f), // 左眼
      PointF(73.5318f, 51.5014f), // 右眼
      PointF(56.0252f, 71.7366f), // 鼻尖
      PointF(41.5493f, 92.3655f), // 左嘴角
      PointF(70.7299f, 92.2041f), // 右嘴角
  )
  ```
- 用纯 Kotlin 实现 2D 相似变换（4 自由度：缩放 $s$、旋转 $\theta$、平移 $t_x, t_y$，闭式最小二乘解仅约 30 行代码），构造 `android.graphics.Matrix` 将原图绘制到 `112×112` `ARGB_8888` Bitmap。

### 4.3 通道顺序与 Tensor 预处理
- Android `Bitmap` 像素格式为 `ARGB_8888`，提取 RGB 三个通道并按 **NCHW** 写入长度为 `3 * 112 * 112` 的 `FloatBuffer`：
  ```kotlin
  val r = ((pixel shr 16) and 0xFF)
  val g = ((pixel shr 8) and 0xFF)
  val b = (pixel and 0xFF)
  floatBuffer[0 * area + idx] = (r - 127.5f) / 127.5f
  floatBuffer[1 * area + idx] = (g - 127.5f) / 127.5f
  floatBuffer[2 * area + idx] = (b - 127.5f) / 127.5f
  ```
- **避坑**：不要把 RGB 错当 BGR（Python 端是因为 OpenCV `imdecode` 产出 BGR 才需要转换，InsightFace 内部 `swapRB=True` 后送入模型的正是 **RGB**）。

### 4.4 评分公式与双端一致性
在 `Scoring.kt` 中复用与本仓库 [service.py](../src/face_compare/service.py) 完全一致的计算逻辑：
- **余弦距离**：`distance = max(0f, 1f - dot(v1, v2))`（`v1`、`v2` 均已 L2 归一化）。
- **Sigmoid 相似度**（默认 `threshold = 0.65f`，`steepness = 6.0f`）：
  ```kotlin
  fun calculateSimilarity(distance: Float, threshold: Float = 0.65f, steepness: Float = 6.0f): Float {
      if (distance <= 0f) return 100f
      val exponent = steepness * (distance - threshold) / threshold
      return when {
          exponent >= 700f -> 0f
          exponent <= -700f -> 100f
          else -> (100.0 / (1.0 + kotlin.math.exp(exponent.toDouble()))).toFloat()
      }
  }
  ```
- **结论分级**：`>= 80%` → `高度疑似为同一人`；`>= 50%` → `疑似为同一人`；`< 50%` → `疑似不同人`。

### 4.5 性能与线程管理
- `OrtEnvironment` 与 `OrtSession` 在应用级（或 DI 单例）初始化一次，切勿每次比对重复加载模型；
- `OrtSession.SessionOptions` 设置 `setIntraOpNumThreads(2)` 或 `4`（视核心数而定），可按需尝试 `addNnapi()` 并对不支持的机型优雅降级回 CPU；
- 所有检测与推理均在 `Dispatchers.Default` 上执行，确保主线程零卡顿。

---

## 5. 分阶段实施计划

### Phase 1：模型准备与跨端基准生成（0.5 天）
1. 在本仓库 Python 环境中下载/提取 `buffalo_s` 中的 `w600k_mbf.onnx`，记录文件大小与 SHA256。
2. 用 Python 跑一组基准测试图（含同人、亲属、不同人、多人脸），保存 `distance` 与 `similarity` 作为 Android 端验收基准。

### Phase 2：Android 核心引擎层实现（1.5~2 天）
1. 创建 Android 工程（Kotlin + Jetpack Compose + Min SDK 24 / Target SDK 35），配置 Gradle 依赖与 `noCompress += "onnx"`，放入 `assets/models/w600k_mbf.onnx`。
2. 实现 `ImageDecoder`（降采样 + EXIF 纠偏）。
3. 实现 `MlKitFaceDetector`（返回人脸框、5 点地标及多人脸告警）。
4. 实现 `FaceAligner`（纯 Kotlin 2D 相似变换裁剪 `112×112`）。
5. 实现 `OnnxInsightFaceEngine`（`OrtSession` 懒加载、预处理、推理、L2 归一化）。

### Phase 3：领域服务与测试验证（1 天）
1. 实现 `Scoring.kt`、`FaceCompareService`（`comparePair` / `compareBatch`，支持进度回调 `onItemDone`）。
2. 编写本地 JVM 单元测试（`ScoringTest`、`FaceAlignerTest`、`FaceCompareServiceTest`）。
3. 编写 Instrumentation 测试（真机/模拟器），用 Phase 1 的测试图片对比 Python 端基准，验证余弦距离误差在预期范围内（因 ML Kit 与 RetinaFace 关键点略有差异，同人/不同人结论应 100% 一致，距离偏差通常 `< 0.05`）。

### Phase 4：UI 集成与性能调优（1~1.5 天）
1. 实现 1对1 比对页面（Photo Picker 选图、展示相似度仪表盘/结论/告警）。
2. 实现 1对多批量比对页面（多选相册图片、实时进度条、按相似度降序列表、单图失败标记）。
3. 真机 Profiler 检查：验证单张推理耗时、批量 50 张内存峰值与无 Bitmap 泄漏。

---

## 6. 验收标准

| 维度 | 目标指标 |
|---|---|
| **离线可用性** | 飞行模式下完整完成检测、对齐、推理与比对 |
| **精度一致性** | 与 Python `InsightFace`（`buffalo_s`）同人/不同人判定一致，亲属排序一致 |
| **单次推理耗时** | 中端 Android 机（骁龙 7 系/天玑 8 系）单张特征提取 `< 150ms`（首次加载模型 `< 500ms`） |
| **包体增量** | 仅打包 `arm64-v8a` 时，模型 + 推理库增量 `< 25MB` |
| **稳定性** | 连续批量比对 50 张 12MP 手机原图无 OOM、无 ANR，坏图/无人脸图优雅降级 |
