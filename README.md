# FaceDemo

> 基于 **Google ML Kit + ONNX Runtime（InsightFace ArcFace FP16）+ Jetpack Compose Material 3** 的 Android 端侧离线人脸识别与比对应用。完全离线运行、零云端依赖、照片不离端，全面兼容 Android 15/16/17 **16 KB 页面大小**。

---

## 核心特性

### 1. 端侧离线人脸比对（1 对 1 / 1 对多 / 合照打码 / 连拍选片）
- **1 对 1 照片比对与报告导出**：相册选图（`PickVisualMedia`，无需额外存储权限），自动完成 EXIF 旋转纠偏、大图降采样（长边 `≤ 1280px`）、5 点关键点 Umeyama 仿射对齐（`112×112`）与 512 维特征提取，展示动画圆形相似度仪表盘、性别标签、余弦距离及语义色结论徽章，并支持将比对结论渲染为高清 **报告长图**（`Pictures/FaceDemo`）一键保存或系统分享。
- **1 对多批量比对**：源图仅编码一次，单张目标图异常（无人脸/坏图）不中断整批，实时进度条与取消支持，结果按相似度降序排行。
- **合照多人脸标注、隐私打码与闭环**：一次检测合照中的所有成员并逐一按人物混合原型与本地 Room 人脸库比对，支持在原图上内联切换 **「标注视图 / 隐私打码」**；打码视图支持一键策略（仅陌生人 / 全员打码 / 取消全部）、点击人脸或列表单人开关，以及 **高斯模糊 / 像素马赛克 / 矢量表情贴纸** 3 种离线纯 Kotlin 样式，支持按当前视图高清保存至系统相册（`Pictures/FaceDemo`），未知人员仍支持一键入库并自动取消打码。
- **连拍合照最佳选片**：一次挑选 2~20 张连拍合照，端侧按全员睁眼率（50%）、清晰度（25%）、微笑度（15%）与正脸度（10%）自动评出 Top 1 最佳合照，高亮标出闭眼人员姓名或编号，并支持一键分享最佳原图。
- **评分体系**：采用余弦距离 + Sigmoid 评分曲线（默认 `threshold = 0.65`、`steepness = 6.0`）：
  - `≥ 80%`：高度疑似为同一人
  - `50% ~ 79.9%`：疑似为同一人
  - `< 50%`：疑似不同人

### 2. 相机实时录入、连续 AR 识别与签到打卡
- **3 档相机模式（手动 / 连续识别 / 签到打卡）**：
  - **手动模式**：低频（~4.5fps）姿态引导追踪框 + 快速录入 / 3 步多角度自动建档 + 2 步防换脸活体识别 + 5 种纯 Kotlin 艺术滤镜；
  - **连续识别模式**：基于 ML Kit `trackingId` 缓存与内存连续向量矩阵（`EmbeddingIndexCache`），支持最多 **4 人同框实时 AR 悬浮名牌**；
  - **签到打卡模式**：识别命中自动写入 Room 历史记录，内置 **5 分钟同人防重冷却**、提示音/震动反馈与顶部「今日已签到 N 人」实时统计条。
- **多角度引导式建档 & 内存矩阵混合原型 1:N 识别**：支持「快速录入」与 **3 步多角度自动抓拍建档**（正面 → 微左转 → 微右转，连续 2 帧姿态与清晰度达标自动采集），录入即落盘 `112×112` 对齐图、质量评分与 512 维特征向量至 **Room 数据库（v3）**；1:N 检索通过扁平 `FloatArray` 连续矩阵计算 **0.6×人物均值原型（Centroid）+ 0.4×最近样本**混合距离，支持万级样本 `< 10ms` 检索并展开查看 **Top-3 候选人物**。
- **录入质量检测**：基于 ML Kit 欧拉角（Yaw / Pitch / Roll）、双眼睁开概率与 4 邻域拉普拉斯方差清晰度，自动拦截侧脸、闭眼与模糊画面并弹窗提示（支持重拍或强制保存）。
- **2 步动作活体与防换脸校验**：开启「活体校验」后，随机生成 **2 个不重复动作**（眨眼 / 摇头 / 微笑）并配合 **10 秒倒计时**与自然初始态校验，动作通过后对比起止帧 512D 特征防止中途换人，通过后复用特征直接完成 1:N 识别。
- **CameraX + 纯 Kotlin 实时滤镜**：基于 **CameraX 1.4.1** 实现全屏无黑边沉浸预览与前后摄像头一键切换，内置零 OpenCV 依赖的 5 种实时滤镜：**原图 / 赛璐璐卡通 / 素描 / 油画 / 复古**。

### 3. 本地人脸库管理、历史记录与加密备份迁移（Room v3）
- **按人分组、人物详情与批量防重导入**：支持 **「按人分组 / 全部样本」** 双视图切换与按姓名实时搜索；点击进入 **人物详情页** 可查看各样本清晰度评分、设为封面、相册追加样本、重命名或删单样本/整人；右下角 FAB 支持多选相册批量导入（最多 30 张），内置 **同人重复（距离 `< 0.12`）与跨人冲突（`≥ 80%`）自动检测** 与一键归属推荐。
- **识别与打卡历史记录**：Room `v2 → v3` 新增 `recognition_history` 表，自动记录 1对1 / 1对多 / 合照 / 实时识别 / 签到打卡，支持按类型筛选、单删/清空与经 SAF 导出 **UTF-8 BOM CSV**（Excel 直接打开中文不乱码）。
- **AES-256-GCM 加密备份与换机迁移**：支持在设置页设置口令（≥ 6 位，PBKDF2 10 万轮 + AES-256-GCM）离线导出 `.facedemo.bak` 备份包，换机恢复时支持「增量合并去重」与「清空覆盖恢复」。
- **隐私安全加固**：支持 **生物识别锁**（联动保护人脸库、人物详情、历史记录及加密备份，退后台超 60 秒自动重锁）、**防截屏与后台隐私遮挡（`FLAG_SECURE`）**，并在备份规则中显式排除数据库与人脸照片，确保生物特征数据绝不离端。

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
- [v2.4.0 技术规格说明书（SPEC）](docs/v2.4.0-SPEC.md)
- [v2.4.0 实施工单（TICKETS）](docs/v2.4.0-TICKETS.md)
- [v2.3.0 技术规格说明书（SPEC）](docs/SPEC.md)
- [v2.3.0 实施工单（TICKETS）](docs/TICKETS.md)
- [功能演进路线图](docs/feature-roadmap.md)
- [端侧 InsightFace 与 Compose Material 3 升级方案](docs/facedemo-insightface-upgrade-plan.md)
- [Android 端侧离线人脸比对实施参考](docs/android-on-device-insightface-plan.md)
