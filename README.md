# FaceDemo

> 基于 **Google ML Kit + ONNX Runtime（InsightFace ArcFace FP16）+ Jetpack Compose Material 3** 的 Android 端侧离线人脸识别与比对应用。完全离线运行、零云端依赖、照片不离端，全面兼容 Android 15/16/17 **16 KB 页面大小**。

---

## 核心特性

### 1. 端侧离线人脸比对（1 对 1 / 1 对多批量 / 合照全员标注）
- **1 对 1 照片比对**：相册选图（`PickVisualMedia`，无需额外存储权限），自动完成 EXIF 旋转纠偏、大图降采样（长边 `≤ 1280px`）、5 点关键点 Umeyama 仿射对齐（`112×112`）与 512 维特征提取，展示动画圆形相似度仪表盘、性别标签、余弦距离及语义色结论徽章。
- **1 对多批量比对**：源图仅编码一次，单张目标图异常（无人脸/坏图）不中断整批，实时进度条与取消支持，结果按相似度降序排行。
- **合照多人脸标注与闭环**：一次检测合照中的所有成员并逐一与本地 Room 人脸库比对，在原图上绘制彩色人脸框与 `#1 姓名` 悬浮标签；支持将带姓名框的标注图**一键保存至系统相册**（`Pictures/FaceDemo`），并支持点击「未知人员」**一键入库**即时刷新标注。
- **评分体系**：采用余弦距离 + Sigmoid 评分曲线（默认 `threshold = 0.65`、`steepness = 6.0`）：
  - `≥ 80%`：高度疑似为同一人
  - `50% ~ 79.9%`：疑似为同一人
  - `< 50%`：疑似不同人

### 2. 相机实时录入、质量拦截与活体防伪识别
- **实时人脸追踪框**：在 CameraX 预览流上叠加低频（~4.5fps）四角取景追踪框，正脸端正呈翡翠绿，偏航/倾斜过大时自动切换琥珀橙引导调整。
- **免训练 1:N 识别**：录入即落盘 `112×112` 对齐图并将 512 维特征向量以 `BLOB`（2048B）存入 **Room 数据库**，录入后立即用于 1:N 检索；基于 Room `Flow` 响应式查询，人脸库页毫秒级自动同步。
- **录入质量检测**：基于 ML Kit 欧拉角（Yaw / Pitch / Roll）、双眼睁开概率与 4 邻域拉普拉斯方差清晰度，自动拦截侧脸、闭眼与模糊画面并弹窗提示（支持重拍或强制保存）。
- **动作活体防伪**：支持开启「活体校验」开关，识别前随机发起眨眼 / 摇头 / 微笑动作校验，通过后自动触发 1:N 识别并展示性别标签与匹配结果。
- **CameraX + 纯 Kotlin 实时滤镜**：基于 **CameraX 1.4.1** 实现全屏无黑边沉浸预览与前后摄像头一键切换，内置零 OpenCV 依赖的 5 种实时滤镜：**原图 / 赛璐璐卡通 / 素描 / 油画 / 复古**。

### 3. 本地人脸库管理（Room 数据库）
- 2 列 Material 3 卡片网格（Coil 异步加载，无主线程解码卡顿），标题实时统计人数与样本数，卡片标注 `512D` 特征状态。
- 支持顶部**按姓名实时搜索**、点击编辑图标**重命名人员**（同名自动合并样本）、长按多选批量删除（联动清理孤儿人员记录与磁盘图片）、右下角 FAB 相册导入（带 112×112 对齐预览与告警提示），并支持旧版 `index.csv/.vec` 首次启动自动无缝迁移。

### 4. 应用设置与个性化
- **比对阈值动态可调**：提供「严格 0.55 / 标准 0.65 / 宽松 0.72」三档预设及 `0.45 ~ 0.80` 精细滑块，实时生效于全部比对与识别模式。
- **外观与主题**：支持「跟随系统 / 浅色 / 深色」即时切换以及 Android 12+ **Material You 动态取色**，并可查看端侧模型与 Room 数据库状态。

### 5. 现代 Android 工程化特性
- **Jetpack Compose + Material 3**：单 Activity（`MainActivity`）+ 底部四 Tab 导航（照片比对 / 实时识别 / 人脸库 / 设置）+ Edge-to-Edge 沉浸式状态栏 + 定制 Adaptive Icon（含 Android 13+ Monochrome 单色主题图标）。
- **16 KB 页面大小全面兼容**：全部 6 个 `arm64-v8a` 原生 `.so` 库均通过 ELF `PT_LOAD` 16 KB 对齐校验。
- **极致轻量化包体**：全面移除 OpenCV + FP16 权重量化模型（`w600k_mbf.onnx` 6.51 MB + `genderage.onnx` 0.65 MB）+ `.so` 压缩 + R8 混淆资源裁剪，Release APK 仅 **~27 MB**。
- **高可测试架构**：`AppContainer` 轻量依赖注入 + 纯 `ViewModel` 构造函数注入 + 应用启动后台静默预热 ONNX 会话，消除首次比对冷启动等待。

---

## 技术栈与端侧流水线

```mermaid
flowchart LR
    A["相册 Uri / 相机帧"] --> B["ImageDecoder\nEXIF 纠偏 + <=1280px 降采样"]
    B --> C["Google ML Kit\n人脸检测 + 5点关键点"]
    C --> D["FaceAligner\n纯 Kotlin Umeyama 相似变换 112x112"]
    D --> E["ONNX Runtime 1.24.3\nw600k_mbf.onnx (FP16)"]
    E --> F["L2 归一化 512 维向量"]
    F --> G["Scoring\n余弦距离 + Sigmoid 评分"]
```

| 维度 | 选型 |
|---|---|
| 语言与 UI | Kotlin `2.0.21`、Jetpack Compose (BOM `2024.12.01`)、Material 3、Navigation Compose、Coil |
| 人脸检测与关键点 | Google ML Kit Face Detection (`16.1.7`, bundled 离线版) |
| 人脸对齐 | 纯 Kotlin 4 自由度 2D 相似变换（Umeyama 闭式解）+ 缺省外扩 15% 兜底 |
| 特征提取与属性 | ONNX Runtime Android (`1.24.3`) + InsightFace `w600k_mbf.onnx`（FP16，512 维）+ `genderage.onnx`（FP16，性别） |
| 实时相机与滤镜 | CameraX (`1.4.1`, `PreviewView` + `ImageAnalysis`) + 纯 Kotlin `CameraFilterProcessor`（零 OpenCV 依赖） |
| 本地持久化 | Room (`2.6.1` + KSP `2.0.21-1.0.28`，`PersonEntity` + `FaceSampleEntity` `BLOB` 向量存储) |
| 系统兼容 | `minSdk = 28` / `targetSdk = 36` / `arm64-v8a` / **16 KB Page Size Ready** |

---

## 项目结构

```text
app/src/main/
├── assets/models/
│   ├── w600k_mbf.onnx                      # ArcFace MobileFaceNet FP16 模型 (~6.5MB)
│   └── genderage.onnx                      # InsightFace 性别属性 FP16 模型 (~0.65MB)
└── java/com/robin/facedemo/
    ├── FaceDemoApplication.kt              # 应用入口 & 后台 ONNX 模型静默预热
    ├── di/AppContainer.kt                  # 轻量依赖注入容器与 ViewModelFactory
    ├── engine/                             # 端侧推理引擎层
    │   ├── FaceEngine.kt
    │   ├── ImageDecoder.kt                 # Android ImageDecoder + BitmapFactory 回退
    │   ├── MlKitFaceDetector.kt            # ML Kit 检测、5 点地标、欧拉角与分类概率
    │   ├── FaceAligner.kt                  # 纯 Kotlin 112x112 仿射对齐
    │   ├── FaceQualityEvaluator.kt         # 姿态 / 闭眼 / 拉普拉斯清晰度质量评估
    │   ├── GenderAgeEngine.kt              # genderage.onnx FP16 性别推理引擎
    │   └── OnnxInsightFaceEngine.kt        # ONNX Runtime 推理、多人脸提取与活体观测
    ├── domain/                             # 纯 Kotlin 领域层（可独立 JVM 单测）
    │   ├── model/                          # Face / CompareConfig / CompareResult / GroupPhotoResult / FaceQualityReport
    │   ├── exception/                      # FaceCompareException 体系
    │   ├── repository/                     # FaceRepository 接口
    │   └── service/                        # Scoring / FaceCompareService / LivenessVerifier
    ├── data/                               # 本地持久化层
    │   ├── local/
    │   │   ├── FaceStorage.kt              # 112x112 缩略图文件存取 & 旧版数据兼容读取
    │   │   └── db/                         # Room: FaceDatabase / FaceDao / PersonEntity / FaceSampleEntity / EmbeddingCodec
    │   └── repository/FaceRepositoryImpl.kt
    └── ui/                                 # Jetpack Compose + Material 3 界面层
        ├── main/MainActivity.kt
        ├── navigation/FaceDemoNavHost.kt
        ├── theme/                          # Color / Type / Theme (含语义色板)
        ├── components/                     # SimilarityGauge / ConclusionBadge / WarningBanner
        ├── compare/                        # 1对1 / 1对多照片比对页面与 ViewModel
        ├── scan/                           # CameraX 实时追踪框、录入质量检测、活体防伪与纯 Kotlin 滤镜
        ├── list/                           # 本地人脸库网格、搜索、重命名与相册导入
        └── settings/                       # 阈值调节、主题切换与引擎状态设置页
```

---

## 本地构建与测试

### 环境要求
- Android Studio Ladybug+ / JDK 17
- Android SDK `compileSdk = 36`，真机建议 `arm64-v8a`（Android 9+）

### 常用命令

```bash
# 运行 JVM 单元测试（评分曲线、仿射对齐、批量比对、仓库逻辑）
./gradlew testDebugUnitTest

# 构建 Debug APK
./gradlew assembleDebug

# 连接真机运行端侧推理与存储自动化测试
./gradlew connectedDebugAndroidTest

# 构建未签名 Release APK
./gradlew assembleRelease

# 构建带签名的 Release APK（通过环境变量传入签名信息）
KEYSTORE_FILE=/path/to/key.jks \
KEYSTORE_PASSWORD=your_store_password \
KEY_ALIAS=your_alias \
KEY_PASSWORD=your_key_password \
./gradlew assembleRelease -PversionName=2.0.0 -PversionCode=20000
```

---

## GitHub Actions 自动发版

项目已配置 [.github/workflows/release.yml](.github/workflows/release.yml)，支持按语义化版本号自动运行单测、构建签名 Release APK、执行 **16 KB ELF 对齐门禁校验** 并发布到 GitHub Releases。

### 触发方式
1. **推送版本 Tag（推荐）**：
   ```bash
   git tag v2.2.0 && git push origin v2.2.0
   ```
2. **手动触发**：在仓库 `Actions → Build & Release Android APK → Run workflow` 输入版本号（如 `2.0.0`）。

### 所需 Repository Secrets
- `KEYSTORE_BASE64`：`.jks` 签名文件的 Base64 编码
- `KEYSTORE_PASSWORD`：Keystore 密码
- `KEY_ALIAS`：密钥别名
- `KEY_PASSWORD`：密钥密码

---

## 相关文档
- [端侧 InsightFace 与 Compose Material 3 升级方案](docs/facedemo-insightface-upgrade-plan.md)
- [Android 端侧离线人脸比对实施参考](docs/android-on-device-insightface-plan.md)
