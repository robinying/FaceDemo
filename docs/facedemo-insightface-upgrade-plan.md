# FaceDemo 端侧 InsightFace（ML Kit + ONNX Runtime）与 Compose Material 3 全面升级方案

**日期：** 2026-12-19  
**适用工程：** `FaceDemo`（`com.robin.facedemo`，Kotlin `2.0.21` / AGP `8.13.2` / `minSdk = 28` / `targetSdk = 36` / `arm64-v8a`）  
**参考基准：** [android-on-device-insightface-plan.md](./android-on-device-insightface-plan.md)

---

## 1. 现状分析与演进目标

### 1.1 当前应用（FaceDemo）技术现状
当前工程采用传统 Android View（XML + AppCompat + RecyclerView + LiveData）架构，依赖 `com.quickbirdstudios:opencv-contrib:3.4.13`，实现了基础的相机人脸录入/识别与列表管理：

| 模块 | 现有实现 | 存在的问题与局限 |
|---|---|---|
| **人脸检测** | OpenCV Haar Cascade（`haarcascade_frontalface_alt.xml`、`eye`、`smile`） | 对侧脸、遮挡、弱光、旋转图片检出率低；无 5 点关键点，无法做仿射对齐 |
| **人脸识别** | OpenCV `LBPHFaceRecognizer`（`FaceScanViewModel`） | 精度低、对光照/表情/角度极度敏感；每次重启必须手动点击「训练」重训全部灰度图 |
| **本地存储** | `FaceStorage`（`files/faces/index.csv` + `200×200` PNG） | 仅存裁剪图，不存深度特征向量；`FaceListActivity` 在主线程 `onBindViewHolder` 直接 `BitmapFactory.decodeFile` 易卡顿 |
| **相册导入** | `FaceListViewModel.detectFace(uri)` | 直接 `BitmapFactory.decodeStream` 解码原图，未做降采样与 EXIF 旋转纠偏，大图易 OOM 且竖拍照片易漏检 |
| **UI 与视觉** | 原始 XML 按钮堆砌、默认系统绿机器人图标 | 缺乏统一视觉层级与现代交互反馈，无深浅色主题规范，缺少 1对1 / 1对多照片比对页面 |

### 1.2 升级目标
本次升级涵盖**算法引擎升级**、**UI 全面重构（Jetpack Compose + Material 3）**与**品牌图标定制**三大方向：

1. **算法与评分对齐**：核心链路切换为 **Google ML Kit + 纯 Kotlin 5 点对齐 + ONNX Runtime（`w600k_mbf.onnx` ArcFace）**，提取 512 维 L2 归一化特征向量，采用余弦距离 + Sigmoid 评分曲线（`threshold = 0.65f`, `steepness = 6.0f`），与基准文档保持一致。
2. **相机识别零训练（Instant 1:N）**：移除 `LBPHFaceRecognizer` 与手动「训练」步骤，人脸录入即落盘 512 维特征向量，识别直接做本地向量检索并返回姓名、相似度百分比与结论分级。
3. **补齐照片比对能力**：新增「照片比对」模块，支持 **1对1 照片比对** 与 **1对多 批量比对**（实时进度、单图失败优雅降级、按相似度降序排行）。
4. **引入 Jetpack Compose + Material 3**：
   - 重构为 **单 Activity（`MainActivity`）+ Navigation Compose + Bottom Navigation Bar** 架构，淘汰旧的 XML 布局与 `LiveData`，统一使用 `StateFlow`。
   - 建立完整的 Material 3 主题体系（支持 Android 12+ Dynamic Color 动态取色、浅色/深色模式、语义色板与 Edge-to-Edge 沉浸式状态栏）。
   - 引入 Coil Compose 实现异步图片加载与内存缓存，彻底消除列表滚动卡顿。
5. **定制应用图标**：设计并生成符合 **Android Adaptive Icon（含 Android 13+ Monochrome 单色主题图标）** 规范的专属应用图标，替换默认占位图标。
6. **OpenCV 渐进策略**：
   - **默认方案**：保留 OpenCV 仅用于相机页的实时预览与 5 种艺术滤镜（通过 Compose `AndroidView` 承载 `PortraitCameraView`），剥离全部 Haar 人脸识别与 LBPH 逻辑。
   - **可选瘦身路线（Phase 6）**：若后续不再需要艺术滤镜，可用 CameraX 替换 `PortraitCameraView` 并移除 `opencv-contrib`，可再减少 **~15MB+** APK 体积。

---

## 2. 总体架构与包结构规划

```mermaid
flowchart TB
    subgraph UI["UI 层 (Jetpack Compose + Material 3 + Navigation)"]
        Theme["ui/theme/\n(Color / Type / Theme + DynamicColor)"]
        Nav["FaceDemoApp\n(Scaffold + NavigationBar + NavHost)"]
        CompareUI["CompareScreen + CompareViewModel\n(1对1 / 1对多照片比对)"]
        ScanUI["ScanScreen + FaceScanViewModel\n(相机实时录入 & 免训练 1:N 识别)"]
        LibraryUI["FaceLibraryScreen + FaceListViewModel\n(人脸库卡片网格 & 相册安全导入)"]
    end

    subgraph Domain["领域层 (纯 Kotlin, 可独立 JVM 单测)"]
        Scoring["Scoring.kt\n(余弦距离 + Sigmoid 评分 + 结论分级)"]
        Service["FaceCompareService.kt\n(comparePair / compareBatch / matchLibrary)"]
        Models["Face / CompareConfig / CompareResult\nBatchCompareResult / FaceMatchResult"]
        RepoIf["FaceRepository 接口"]
    end

    subgraph Engine["端侧推理引擎层 (engine/)"]
        Decoder["ImageDecoder\n(EXIF 纠偏 + <=1280px 降采样)"]
        Detector["MlKitFaceDetector\n(人脸框 + 5点关键点 + 兜底)"]
        Aligner["FaceAligner\n(纯 Kotlin Umeyama 相似变换 -> 112x112)"]
        Onnx["OnnxInsightFaceEngine\n(OrtSession 单例 + w600k_mbf.onnx -> 512d)"]
    end

    subgraph Data["数据层 (data/)"]
        RepoImpl["FaceRepositoryImpl\n(图片 + 512d 特征存取 + 旧数据迁移)"]
        Storage["FaceStorage\n(files/faces/index.csv + *.png + *.vec)"]
    end

    UI --> Domain
    Domain --> Engine
    Domain --> RepoIf
    RepoImpl -.implements.-> RepoIf
    RepoImpl --> Storage
    RepoImpl --> Engine
```

### 详细文件规划（基于 `com.robin.facedemo`）

```text
app/src/main/
├── assets/
│   └── models/
│       └── w600k_mbf.onnx                     # [新增] ArcFace MobileFaceNet 模型 (~13MB)
├── res/
│   ├── drawable/
│   │   ├── ic_launcher_background.xml         # [替换] 新版应用图标背景层
│   │   ├── ic_launcher_foreground.xml         # [替换] 新版应用图标前景层（人脸扫描几何徽标）
│   │   └── ic_launcher_monochrome.xml         # [新增] Android 13+ Material You 单色主题图标
│   └── mipmap-*/                              # [替换] 适配各密度的 PNG/WebP 图标（兼容旧桌面）
└── java/com/robin/facedemo/
    ├── FaceDemoApplication.kt                 # [新增] 管理引擎与仓库单例生命周期
    ├── engine/                                # [新增] 端侧推理引擎层
    │   ├── FaceEngine.kt                      # 可插拔引擎接口 (Closeable)
    │   ├── ImageDecoder.kt                    # Uri / File -> EXIF 纠偏 + 降采样
    │   ├── MlKitFaceDetector.kt               # ML Kit 检测 + 5 点关键点提取
    │   ├── FaceAligner.kt                     # 纯 Kotlin Umeyama 2D 相似变换 (112x112)
    │   └── OnnxInsightFaceEngine.kt           # ONNX Runtime 推理 + RGB NCHW + L2 归一化
    ├── domain/
    │   ├── model/
    │   │   ├── Face.kt                        # [修改] 增加 embedding: FloatArray? 字段
    │   │   ├── CompareConfig.kt               # [新增] threshold=0.65f, steepness=6.0f 等配置
    │   │   ├── Conclusion.kt                  # [新增] HIGH_MATCH / POSSIBLE_MATCH / DIFFERENT
    │   │   ├── FaceExtractionResult.kt        # [新增] encoding, alignedBitmap, faceCount, warnings
    │   │   ├── CompareResult.kt               # [新增] 1对1 比对结果
    │   │   ├── BatchCompareResult.kt          # [新增] 1对多批量比对结果与单项状态
    │   │   └── FaceMatchResult.kt             # [新增] 相机 1:N 检索结果
    │   ├── exception/
    │   │   └── FaceCompareException.kt        # [新增] ImageLoad / NoFaceDetected / Engine 异常
    │   ├── repository/
    │   │   └── FaceRepository.kt              # [修改] 移除 getTrainingData()，增加特征迁移与检索
    │   └── service/
    │       ├── Scoring.kt                     # [新增] cosineDistance / calculateSimilarity / classifyConclusion
    │       └── FaceCompareService.kt          # [新增] comparePair / compareBatch / matchAgainstLibrary
    ├── data/
    │   ├── local/
    │   │   └── FaceStorage.kt                 # [修改] 兼容旧 PNG，新增 *.vec (2048B) 读写与联动删除
    │   └── repository/
    │       └── FaceRepositoryImpl.kt          # [修改] 录入同步存特征；加载时惰性补算旧样本
    └── ui/
        ├── MainActivity.kt                    # [重构] 单 Activity (ComponentActivity + setContent + EdgeToEdge)
        ├── navigation/
        │   └── FaceDemoNavHost.kt             # [新增] 底部三 Tab 导航（比对 / 相机 / 人脸库）
        ├── theme/                             # [新增] Material 3 视觉设计系统
        │   ├── Color.kt                       # 品牌色、深浅色 ColorScheme、匹配度语义色
        │   ├── Type.kt                        # Material 3 Typography 排版层级
        │   └── Theme.kt                       # FaceDemoTheme（支持 Dynamic Color + 沉浸状态栏）
        ├── components/                        # [新增] 复用 Compose 组件
        │   ├── SimilarityGauge.kt             # 圆形动画相似度仪表盘（Canvas 绘制）
        │   ├── ConclusionBadge.kt             # 高/中/低匹配语义色标签
        │   └── WarningBanner.kt               # 多人脸/兜底裁剪告警卡片
        ├── compare/                           # [新增] 照片比对模块
        │   ├── CompareScreen.kt               # 1对1 / 1对多 Tab 切换、选图、结果与排行榜
        │   └── CompareViewModel.kt            # StateFlow 状态管理、进度流、取消任务
        ├── scan/                              # [重构] 相机实时录入与免训练识别
        │   ├── ScanScreen.kt                  # AndroidView(PortraitCameraView) + M3 悬浮控制层
        │   └── FaceScanViewModel.kt           # StateFlow，移除 LBPH，改用 FaceCompareService
        └── list/                              # [重构] 人脸库管理
            ├── FaceLibraryScreen.kt           # 2 列卡片网格、多选删除、FAB 相册导入、录入弹窗
            └── FaceListViewModel.kt           # StateFlow，移除 OpenCV Haar，接入新引擎
```

> 说明：重构完成后可移除旧的 `activity_main.xml`、`activity_face.xml`、`activity_face_list.xml`、`item_face.xml`、`FaceActivity.kt`、`FaceListActivity.kt`，由单 `MainActivity` + Compose 页面统一承接。

---

## 3. 依赖、Compose 编译器与混淆配置

### 3.1 `gradle/libs.versions.toml` 增量配置
本项目使用 **Kotlin `2.0.21`**，需启用官方 `org.jetbrains.kotlin.plugin.compose` 插件（无需旧版 `kotlinCompilerExtensionVersion`）：

```toml
[versions]
# ... 保留 agp="8.13.2", kotlin="2.0.21" 等 ...
composeBom = "2024.12.01"
activityCompose = "1.9.3"
navigationCompose = "2.8.5"
lifecycleRuntimeCompose = "2.8.7"
coilCompose = "2.7.0"
mlkitFaceDetection = "16.1.7"
onnxruntime = "1.20.0"
exifinterface = "1.3.7"
coroutines = "1.9.0"

[libraries]
# Compose & Material 3
androidx-compose-bom = { group = "androidx.compose", name = "compose-bom", version.ref = "composeBom" }
androidx-compose-ui = { group = "androidx.compose.ui", name = "ui" }
androidx-compose-ui-graphics = { group = "androidx.compose.ui", name = "ui-graphics" }
androidx-compose-ui-tooling = { group = "androidx.compose.ui", name = "ui-tooling" }
androidx-compose-ui-tooling-preview = { group = "androidx.compose.ui", name = "ui-tooling-preview" }
androidx-compose-material3 = { group = "androidx.compose.material3", name = "material3" }
androidx-compose-material-icons-extended = { group = "androidx.compose.material", name = "material-icons-extended" }
androidx-activity-compose = { group = "androidx.activity", name = "activity-compose", version.ref = "activityCompose" }
androidx-navigation-compose = { group = "androidx.navigation", name = "navigation-compose", version.ref = "navigationCompose" }
androidx-lifecycle-runtime-compose = { group = "androidx.lifecycle", name = "lifecycle-runtime-compose", version.ref = "lifecycleRuntimeCompose" }
androidx-lifecycle-viewmodel-compose = { group = "androidx.lifecycle", name = "lifecycle-viewmodel-compose", version.ref = "lifecycleRuntimeCompose" }
coil-compose = { group = "io.coil-kt", name = "coil-compose", version.ref = "coilCompose" }

# AI 推理与图像预处理
mlkit-face-detection = { group = "com.google.mlkit", name = "face-detection", version.ref = "mlkitFaceDetection" }
onnxruntime-android = { group = "com.microsoft.onnxruntime", name = "onnxruntime-android", version.ref = "onnxruntime" }
androidx-exifinterface = { group = "androidx.exifinterface", name = "exifinterface", version.ref = "exifinterface" }
kotlinx-coroutines-android = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-android", version.ref = "coroutines" }
kotlinx-coroutines-play-services = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-play-services", version.ref = "coroutines" }

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
kotlin-android = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }
kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
```

### 3.2 `app/build.gradle.kts` 变更要点
```kotlin
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    buildFeatures {
        compose = true
    }
    androidResources {
        // 禁止压缩 .onnx，减少内存拷贝与加载耗时
        noCompress += "onnx"
    }
    // 保留现有 abiFilters += "arm64-v8a", minSdk = 28, targetSdk = 36
}
```
在 `dependencies` 中通过 `implementation(platform(libs.androidx.compose.bom))` 引入 Compose 依赖，并添加 `debugImplementation(libs.androidx.compose.ui.tooling)`。

### 3.3 `app/proguard-rules.pro` 混淆保护（关键）
由于本项目 `release` 构建已开启 `isMinifyEnabled = true` 和 `isShrinkResources = true`，必须补充以下规则防止 Release 包崩溃：

```proguard
# --- ONNX Runtime ---
-keep class ai.onnxruntime.** { *; }
-keep interface ai.onnxruntime.** { *; }

# --- Google ML Kit Face Detection ---
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_face.** { *; }
-dontwarn com.google.mlkit.**
```

---

## 4. Material 3 视觉设计、界面优化与应用图标方案

### 4.1 Material 3 主题与色彩体系（`ui/theme/`）
- **品牌色板（科技感冷色系，凸显 AI 视觉与专业感）**：
  - `Primary`：深电光蓝 `#1A56DB`（深色模式 `#A8C7FA`）
  - `Secondary`：青靛色 `#0891B2`（深色模式 `#67E8F9`）
  - `Tertiary`：紫罗兰 `#7C3AED`（深色模式 `#C4B5FD`）
  - 支持 **Android 12+ Dynamic Color**（可选开关，默认优先品牌色或在系统取色间平滑适配），完整支持 **Light / Dark Mode** 与 `enableEdgeToEdge()` 全屏沉浸。
- **匹配结论语义色（自定义 `ExtendedColors` CompositionLocal）**：
  - 高度疑似同一人（`>= 80%`）：翡翠绿 `#16A34A` / 容器色 `#DCFCE7`
  - 疑似同一人（`50% ~ 79.9%`）：琥珀橙 `#D97706` / 容器色 `#FEF3C7`
  - 疑似不同人（`< 50%`）：中性灰红 `#DC2626` / 容器色 `#FEE2E2`

### 4.2 导航与三大核心页面优化设计
采用底部 **Material 3 `NavigationBar`**（3 个一级 Tab），减少层级跳转，所有核心能力一键直达：

| Tab | 图标与名称 | 核心功能与 M3 界面优化要点 |
|---|---|---|
| **Tab 1** | `Compare` / **照片比对** | • 顶部 `CenterAlignedTopAppBar` + `SingleChoiceSegmentedButtonRow` 切换 **「1对1 比对」** 与 **「1对多 批量」**<br>• **1对1 视图**：左右两张 `1:1` 圆角图片选择卡片（`PickVisualMedia` 无需存储权限），点击「开始比对」后展示 **圆形动画相似度仪表盘（`SimilarityGauge`）**、大字号百分比、语义色 `ConclusionBadge`、余弦距离明细与 `WarningBanner`（多人脸/侧脸告警）<br>• **1对多 视图**：顶部源图卡片 + 多选相册按钮（`PickMultipleVisualMedia`）；比对中显示 `LinearProgressIndicator`（`已完成 12/50`）与「取消」按钮；下方 `LazyColumn` 展示按相似度降序排列的排行榜卡片（含缩略图、名次角标、分数条、结论标签；失败图片在底部以错误卡片标注原因） |
| **Tab 2** | `FaceRetouchingNatural` / **实时识别** | • **沉浸式全屏相机**：底层用 `AndroidView` 承载 `PortraitCameraView`，顶部悬浮半透明状态胶囊（显示当前检测状态/识别结果卡片）<br>• **底部悬浮面板（`Surface` + 圆角卡片）**：<br>  1. 水平 `LazyRow` 展示 M3 `FilterChip` 切换 5 种滤镜（原图/卡通/素描/油画/复古）<br>  2. 彻底移除「训练」按钮，仅保留 **「录入人脸」**（弹出 M3 `AlertDialog` 输入姓名）与 **「立即识别」**（主色 `FilledTonalButton` / `Button`）<br>  3. 识别结果以底部结果卡片呈现：头像缩略图 + 姓名 + 相似度进度条 + 结论徽章 |
| **Tab 3** | `Groups` / **人脸库** | • 顶部 `TopAppBar` 显示已录入总数；进入多选模式后切换为 Contextual TopAppBar（显示选中数 + 删除操作）<br>• 主体改用 **2 列 `LazyVerticalGrid`** 卡片布局（`ElevatedCard`），Coil 异步加载 `112×112` 对齐人脸图，底部显示姓名与样本标签；长按进入多选模式，单击预览详情<br>• 右下角 `ExtendedFloatingActionButton`（「相册导入」），选择图片后弹出带对齐人脸预览的姓名输入 `ModalBottomSheet` / `AlertDialog`<br>• 空状态配备居中矢量插画图标与引导按钮 |

### 4.3 应用图标设计与生成方案（Adaptive Icon）
替换当前默认的 Android 机器人占位图标，设计一套辨识度高、符合 Material 3 审美的新图标：

- **设计概念**：
  - **背景层（`ic_launcher_background`）**：深邃蓝紫科技渐变（`#0F172A` -> `#1E3A8A` -> `#2563EB`），沉稳且具 AI 视觉识别属性。
  - **前景层（`ic_launcher_foreground`）**：居中放置在 `66dp` 安全区（`108dp × 108dp` 画布）内的白色/淡青色极简几何徽标——四个圆角扫描取景框包裹抽象人脸轮廓，并点缀 **5 个微小高亮关键点节点**（呼应 ArcFace 5 点对齐核心技术）。
  - **单色层（`ic_launcher_monochrome`）**：纯单色矢量路径版本，支持 Android 13+ Material You 桌面动态主题图标。
- **交付资产**：
  1. `res/drawable/ic_launcher_background.xml`（矢量渐变背景）
  2. `res/drawable/ic_launcher_foreground.xml`（矢量前景图标）
  3. `res/drawable/ic_launcher_monochrome.xml`（单色主题矢量图标）
  4. `res/mipmap-anydpi-v26/ic_launcher.xml` 与 `ic_launcher_round.xml`（正确引用上述三层）
  5. 通过 `image-generator` 生成 `1024×1024` 高清视觉参考图/商店主图标，并同步导出 `mipmap-mdpi/hdpi/xhdpi/xxhdpi/xxxhdpi` 兼容位图（WebP），保证所有 Android 版本与桌面启动器均清晰锐利。

---

## 5. 核心算法引擎与数据层详细设计

### 5.1 端侧推理引擎层（`engine/`）
1. **`ImageDecoder.kt`**：
   - 先 `inJustDecodeBounds = true` 读取宽高，计算 2 的幂次 `inSampleSize` 将长边缩放到 `<= 1280px`；
   - 通过 `ExifInterface` 读取旋转/镜像方向并用 `Matrix` 摆正，及时 `recycle()` 临时 Bitmap。
2. **`MlKitFaceDetector.kt`**：
   - 开启 `PERFORMANCE_MODE_ACCURATE` + `LANDMARK_MODE_ALL`；协程 `await()` 在 `Dispatchers.Default` 执行。
   - 多人脸时按面积取最大框并记录 warning；提取 `LEFT_EYE`、`RIGHT_EYE`、`NOSE_BASE`、`MOUTH_LEFT`、`MOUTH_RIGHT` 5 点关键点，缺失时返回 `null` 触发兜底裁剪。
3. **`FaceAligner.kt`**：
   - 纯 Kotlin 实现 4 自由度 2D 相似变换（Umeyama 闭式最小二乘解），映射到 ArcFace 标准 `112×112` 模板坐标：
     - 左眼 `(38.2946, 51.6963)`、右眼 `(73.5318, 51.5014)`、鼻尖 `(56.0252, 71.7366)`、左嘴角 `(41.5493, 92.3655)`、右嘴角 `(70.7299, 92.2041)`。
   - 兜底路径：基于 `boundingBox` 外扩 15% 居中裁剪缩放到 `112×112`。
4. **`OnnxInsightFaceEngine.kt`**：
   - 应用级单例 + `Mutex` 懒加载 `OrtSession`（先将 `assets/models/w600k_mbf.onnx` 复制至 `filesDir/models/` 按路径加载以降低内存峰值）。
   - **预处理避坑**：提取 `ARGB_8888` 的 **RGB**（非 BGR）通道，按 **NCHW** 写入 `FloatBuffer`，归一化 `(pixel - 127.5f) / 127.5f`；动态读取 `session.inputNames.first()`。
   - **后处理**：输出 `[1, 512]` 向量执行 L2 归一化。

### 5.2 相机帧传参避坑（结合现有 `FaceActivity`）
现有 `FaceActivity` 仅缓存 Haar 框紧贴裁剪的 `200×200` `latestFaceColor200`。升级后**不可**将紧贴裁剪图直接传给 ML Kit（缺少上下文易漏检关键点），应改为在相机回调中缓存旋转摆正后的**完整原始帧副本**（或外扩 50% 的宽裕区域），点击「录入/识别」时转为 `Bitmap` 交给 `MlKitFaceDetector` + `FaceAligner` + `OnnxInsightFaceEngine`。

### 5.3 领域评分与服务（`domain/`）
- **`Scoring.kt`**：
  - `cosineDistance(v1, v2) = max(0f, 1f - dot(v1, v2))`
  - `calculateSimilarity(distance, threshold = 0.65f, steepness = 6.0f)`：完全复用基准文档 Sigmoid 公式。
  - `classifyConclusion(similarity)`：`>= 80f` 高度疑似同一人 / `>= 50f` 疑似同一人 / `< 50f` 疑似不同人。
- **`FaceCompareService.kt`**：
  - `comparePair(sourceUri, targetUri)`（1对1）
  - `compareBatch(sourceUri, targetUris, onItemDone)`（1对多，源图只编码一次，单图失败不中断，按相似度降序）
  - `matchAgainstLibrary(bitmap, enrolledFaces)`（实时相机 1:N 检索，直接替代 LBPH）

### 5.4 本地存储升级与旧数据平滑迁移（`data/`）
沿用 `files/faces/` 目录结构，为每张人脸图增加轻量级伴生特征文件：
```text
files/faces/
├── index.csv                 # 保持不变: label,personName
├── 1_1734500000000.png       # 112x112 对齐人脸缩略图
└── 1_1734500000000.vec       # [新增] 512 个 float32 小端二进制 (2048 字节)
```
- 删除人脸时联动删除 `.vec` 文件。
- 首次启动扫描缺少 `.vec` 的历史旧图，后台自动用 `OnnxInsightFaceEngine` 补算并缓存，无法检出时优雅跳过不崩溃。

---

## 6. 分阶段实施计划

| 阶段 | 预计工期 | 核心任务 | 产出与交付物 |
|---|---|---|---|
| **Phase 0：模型与图标准备** | 0.5 天 | 1. 准备 `w600k_mbf.onnx` 放入 `assets/models/` 并核对 SHA256<br>2. 设计并生成新版 Material 3 Adaptive Icon（矢量三层 + 各密度 mipmap 兼容图）<br>3. 准备 Python 跨端验收基准测试图与分数 | `w600k_mbf.onnx`、新版应用图标、验收基准表 |
| **Phase 1：Gradle 与引擎层** | 1.5 天 | 1. 更新 `libs.versions.toml`、`app/build.gradle.kts`（Compose + ML Kit + ORT + Coil）、`proguard-rules.pro`<br>2. 实现 `ImageDecoder`、`MlKitFaceDetector`、`FaceAligner`、`OnnxInsightFaceEngine`、`FaceDemoApplication` | `engine/` 全套代码与单测 |
| **Phase 2：领域层与存储升级** | 1 天 | 1. 实现 `Scoring.kt`、`FaceCompareService.kt` 及模型/异常类<br>2. 升级 `FaceStorage` 支持 `.vec` 读写与联动删除<br>3. 升级 `FaceRepositoryImpl` 及旧样本惰性迁移 | `domain/`、`data/` 升级与单测 |
| **Phase 3：Material 3 主题与导航骨架** | 1 天 | 1. 搭建 `ui/theme/`（浅色/深色/Dynamic Color/语义色）与通用组件（`SimilarityGauge`、`ConclusionBadge`、`WarningBanner`）<br>2. 重构 `MainActivity` 为单 Activity + `FaceDemoNavHost` 底部三 Tab 导航 | M3 主题体系与导航框架 |
| **Phase 4：三大页面 Compose 重构** | 2 天 | 1. 实现 `CompareScreen` + `CompareViewModel`（1对1 / 1对多批量比对）<br>2. 重构 `ScanScreen` + `FaceScanViewModel`（`AndroidView` 相机 + 滤镜 Chip + 免训练 1:N 识别）<br>3. 重构 `FaceLibraryScreen` + `FaceListViewModel`（2 列卡片网格 + 多选 + 相册安全导入）<br>4. 清理废弃 XML 布局与旧 Activity | 全量 Compose M3 页面上线 |
| **Phase 5：测试、混淆与调优** | 1 天 | 1. 补全 JVM 单测与真机 Instrumented 测试（对照 Python 基准）<br>2. 执行 `./gradlew assembleRelease` 验证 R8 混淆、图标显示、深浅色切换与内存峰值<br>3. （可选 Phase 6）评估移除 OpenCV 滤镜改用 CameraX 瘦身 | 测试通过、Release APK 验收 |

---

## 7. 验收标准

| 维度 | 目标标准 |
|---|---|
| **UI 与视觉** | 全面切换 Jetpack Compose + Material 3；支持浅色/深色模式与沉浸式状态栏；新版 Adaptive Icon（含单色主题图标）在桌面与系统设置正常显示 |
| **完全离线** | 飞行模式下完整完成相机录入、即时 1:N 识别、相册导入、1对1 及 1对多批量比对 |
| **精度一致性** | 同人/不同人判定与 Python `InsightFace (buffalo_s)` 100% 一致，余弦距离偏差 `< 0.05` |
| **性能与流畅度** | 单张特征提取 `< 150ms`（首次加载 `< 500ms`）；人脸库网格滑动 60fps 无主线程解码卡顿 |
| **稳定性与混淆** | 连续批量比对 50 张 12MP 原图无 OOM/ANR；`./gradlew assembleRelease`（R8 混淆开启）安装运行零崩溃 |
