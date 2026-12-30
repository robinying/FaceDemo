# FaceDemo 功能演进规划与可扩展能力清单

> **文档状态**：基于当前仓库 `v2.2.0`（`versionCode = 20200`）真实代码盘点生成  
> **技术基线**：Kotlin `2.0.21` · Jetpack Compose + Material 3 · CameraX `1.4.1` · Room `2.6.1` · ML Kit `16.1.7` · ONNX Runtime `1.24.3`（`w600k_mbf.onnx` FP16 + `genderage.onnx` FP16）· `minSdk 28 / targetSdk 36` · `arm64-v8a` · **16 KB Page Size Ready**

---

## 1. 当前基线盘点与隐性缺口

> **文档与源码状态说明**：仓库内早期的 [`docs/facedemo-insightface-upgrade-plan.md`](./facedemo-insightface-upgrade-plan.md) 记录的是 `v2.0` 升级方案（3 Tab、`.vec` 伴生文件、OpenCV 相机）。实际源码已演进至 **`v2.2.0`**（4 Tab、CameraX + 纯 Kotlin 滤镜、Room 数据库、合照标注与快捷入库、实时追踪框、设置页）。本文以 **`v2.2.0` 实际源码**作为基线。

### 1.1 现有核心能力（v2.2.0）
| 模块 | 已实现能力 | 对应核心代码 |
|---|---|---|
| **照片比对** | 1 对 1 照片比对、1 对多批量比对（串行）、合照多人脸标注 + 一键保存相册 + 未知人员一键入库 | `CompareScreen` / `CompareViewModel` / `FaceCompareService` / `GroupPhotoExporter` |
| **实时识别** | CameraX 预览、前后摄切换、~4.5fps 单人脸追踪框与姿态引导、5 种纯 Kotlin 滤镜、录入质量门禁（姿态/闭眼/清晰度）、单动作随机活体校验、手动触发 1:N 识别 | `ScanScreen` / `FaceScanViewModel` / `FaceQualityEvaluator` / `LivenessVerifier` / `CameraFilterProcessor` |
| **本地人脸库** | Room 存储（`PersonEntity` + `FaceSampleEntity` 512D `BLOB`）、2 列样本卡片平铺、姓名搜索、重命名（同名自动合并）、多选删除、单张相册导入、旧版 CSV/VEC 自动迁移 | `FaceLibraryScreen` / `FaceListViewModel` / `FaceRepositoryImpl` / `FaceDao` |
| **应用设置** | 比对阈值三档预设 + 滑块（`0.45~0.80`）、浅色/深色/跟随系统主题、Material You 动态取色、模型与人脸库只读统计 | `SettingsScreen` / `SettingsViewModel` / `AppSettingsStore` |

### 1.2 从源码中识别出的关键缺口与机会
1. **数据建模与检索策略偏基础**：`FaceCompareService.findBestMatch()` 当前逐样本取最近邻，未按 `personId` 聚合**人物原型向量（Centroid）**，也不展示 Top-K 候选人；人脸库界面将同一人的多个样本平铺展示，缺少「按人分组 + 人物详情页」。
2. **相机仅支持“手动单帧、单人脸”**：`MlKitFaceDetector.detectPrimaryFaceOrNull()` 实时预览只追踪面积最大的单张脸，识别需手动点击按钮，尚未支持连续无感识别/打卡或多人实时名牌标注。
3. **活体防伪强度有限**：`LivenessVerifier` 当前为单动作挑战，未校验动作前后帧是否为同一人，也未抵御高清手机屏幕/视频翻拍（缺少静默活体纹理检测）。
4. **“照片不离端”隐私声明存在配置漏洞**：`AndroidManifest.xml` 中 `android:allowBackup="true"` 且 `backup_rules.xml` / `data_extraction_rules.xml` 为默认空注释模板，意味着 `facedemo.db` 与 `files/faces/` 可能被 Android Auto Backup 自动上传至云端，需要显式排除。
5. **数据闭环与资产可迁移性缺失**：比对/识别结果退出页面即销毁（无历史记录），人脸库无加密备份与换机导入能力，相册仅支持单张导入。
6. **工程化细节待补齐**：`FaceDatabase` 当前 `exportSchema = false`（后续升级表结构风险高）；`app/build.gradle.kts` 配置了 `localeFilters += listOf("zh", "en")`，但 `strings.xml` 仅含 `app_name`，Compose UI 存在大量硬编码中文字符串。

---

## 2. 可扩展功能全景（5 大方向 · 16 项候选功能）

### 方向 A：核心识别体验与场景闭环（高用户感知）

#### A1. 合照智能打码与隐私保护（Privacy Blur / Mosaic / Emoji）
- **场景痛点**：发朋友圈、分享活动合照时，经常需要给合影里的陌生人、路人或未成年人打码。
- **能力设计**：
  - 复用现有 `analyzeGroupPhoto()` 的合照检测与人脸库识别结果，在合照结果页新增「隐私打码」模式。
  - 支持一键策略：**「仅给未入库陌生人打码」**、**「给已勾选人员打码」** 或 **「全员打码」**。
  - 提供 3 种纯 Kotlin / Android Canvas 遮挡样式：高斯模糊、像素马赛克、趣味 Emoji / 几何贴纸（支持调节强度与外扩比例）。
  - 复用 `GroupPhotoExporter` 导出高清无损处理图至 `Pictures/FaceDemo`。
- **技术成本**：**零新模型、零新三方库、无需改动 Room**，开发性价比极高。

#### A2. 实时连续自动识别 & 多人脸 AR 悬浮名牌（含考勤打卡模式）
- **场景痛点**：目前相机页必须每次手动点击「立即识别」，且画面中仅追踪 1 张脸，无法用于离线迎宾、课堂点名、家庭/小团队签到等场景。
- **能力设计**：
  - 新增相机模式切换：**「手动模式」 / 「连续识别」 / 「签到打卡」**。
  - 连续识别模式下，利用 `MlKitFaceDetector.detectAllFaces()` + 轻量 IOU 帧间追踪（或 ML Kit `enableTracking()` 获取 `trackingId`），为画面中多张人脸缓存识别结果，避免每帧重复跑 ONNX 推理（同一 `trackingId` 每 1.5s 复检一次或进入画面时推理一次）。
  - 在 CameraX `Canvas` 叠加层上直接为每张人脸绘制**实时姓名 + 相似度悬浮标签**。
  - 签到打卡模式下加入**防重复打卡冷却窗口**（如同一人 5 分钟内不重复记录）、语音/震动提示音（`ToneGenerator` / `TextToSpeech`），并将打卡记录写入 Room。
- **技术成本**：中等；需重点控制 `ImageAnalysis` 帧率节流与 Bitmap 复用，防止热降频。

#### A3. 多角度引导式建档（Guided Multi-Angle Enrollment）
- **场景痛点**：仅录入 1 张正脸照在侧脸、逆光或戴眼镜场景下召回率明显下降；现有录入一次只采 1 帧。
- **能力设计**：
  - 录入页新增「标准单张」与「多角度建档（推荐）」两种入口。
  - 复用现有 `MlKitFaceDetector` 欧拉角（`yaw/pitch/roll`）与 `FaceQualityEvaluator` 清晰度评分，引导用户完成 3~4 步采集：**正脸 → 轻微左转（`yaw ∈ [12°, 25°]`）→ 轻微右转（`yaw ∈ [-25°, -12°]`）→ 微笑**。
  - 满足姿态与清晰度阈值时自动抓拍（无需手动按快门），完成后一次性作为同一 `personId` 的多条样本落库。
- **技术成本**：低~中；核心传感器与质量评估逻辑已就绪，主要为状态机与圆形进度引导动画。

#### A4. 连拍合照「最佳表情选片」（Best-Shot Picker）
- **场景痛点**：聚会拍了 5~10 张连拍合照，总有人闭眼或表情僵硬，人工放大逐张挑非常耗时。
- **能力设计**：
  - 用户通过 `PickMultipleVisualMedia` 选择一组连拍合照。
  - 复用 `MlKitFaceDetector` 已提供的 `leftEyeOpenProb`、`rightEyeOpenProb`、`smilingProb`、`pose` 与 `FaceQualityEvaluator.computeLaplacianVariance()`，为每张合照计算综合得分（权重示例：全员睁眼率 50% + 平均清晰度 25% + 平均微笑度 15% + 正脸度 10%）。
  - 自动排出 Top 1 推荐照片，并在缩略图上高亮标注「哪张里谁闭眼了」，结合人脸库直接提示「张某闭眼」。
- **技术成本**：低；**零新模型**，完全复用现有引擎输出。

---

### 方向 B：本地相册智能工具（放大离线 512D 向量价值）

#### B1. 离线相册「以图找人」与自动人物聚类（Person Clustering）
- **场景痛点**：相册里积攒了几百张活动照/旅行照，想离线筛选出“包含某人的全部照片”，或按人物自动分组整理。
- **能力设计**：
  - **以图找人（Library Search）**：选择一批照片（或指定人物）→ 后台提取所有照片内人脸（多人脸全量检出，区别于现有 1vN 只取最大脸）→ 筛选命中目标人物的照片列表，支持一键导出/分享。
  - **无监督人脸聚类（Auto Clustering）**：对选中照片集中的所有 512D 向量，使用纯 Kotlin 实现的 **Chinese Whispers / DBSCAN / 基于余弦阈值的并查集聚类**，自动聚合成「人物簇 A / B / C…」。
  - 用户可直接浏览每个簇的代表头像与关联照片，并支持「合并簇」或「命名并一键批量入库」。
- **技术成本**：中等；建议配合前台/后台协程批处理 + 进度条 + 取消支持，并可缓存相册照片的 Uri/修改时间指纹避免重复计算。

#### B2. 批量相册导入与重复/低质样本治理
- **场景痛点**：目前人脸库只能单张导入（`PickVisualMedia`）；长期使用后，同一人可能录入了多张高度雷同或低清晰度的样本。
- **能力设计**：
  - 人脸库 FAB 支持**多图批量导入**（`PickMultipleVisualMedia`）：自动逐张提取人脸并执行质量评估，跳过无人脸照片，允许统一归入同一姓名或按自动匹配结果建议归属人物。
  - **入库防重/冲突提示**：录入新样本时先与库内已有向量比对——若与**其他姓名**高度相似（如 `≥ 80%`），弹出「疑似与已有人员 XXX 为同一人，是否合并？」提示；若与**本人已有样本**几乎完全一致（距离 `< 0.12`），提示冗余避免样本膨胀。
  - 人脸库内新增「库体检」工具：扫描缺失向量、模糊样本、跨人重名/同人异名冲突。
- **技术成本**：低~中；纯领域逻辑 + Compose UI，显著提升人脸库数据质量。

---

### 方向 C：算法精度、防伪安全与性能进化

#### C1. 人物分组视图、多样本原型融合（Centroid）与 Top-K 检索
- **场景痛点**：当前人脸库将样本平铺，同一人录 5 张就会占 5 张卡片；1:N 识别只看单样本最小距离，容易受单张低质离群样本干扰，且不展示次优候选人。
- **能力设计**：
  - **人脸库「按人分组 / 按样本平铺」双视图切换**：默认以「人物卡片」展示（代表头像 + 姓名 + 样本数角标 + 性别标签），点击进入**人物详情页**查看/增删该人的全部多角度样本、设置封面头像、查看样本质量分。
  - **混合检索策略**：在 `FaceCompareService` 中支持按 `personId` 聚合——计算人物所有样本的 **L2 归一化均值向量（Prototype / Centroid）** 与最近邻样本的加权融合距离，降低单张异常样本的误识率。
  - **Top-K 候选展示**：1:N 识别结果卡片支持展开 Top-3 候选人及各自余弦距离，便于调试与复核边界样本。
- **技术成本**：低；现有 `PersonEntity` / `FaceSampleEntity` 外键结构已天然支持按人聚合。

#### C2. 活体防伪加固（多动作组合 + 防换脸 + 可选静默活体 ONNX）
- **场景痛点**：单动作活体较容易被录屏视频攻破，且缺少超时控制与活体前后身份一致性校验。
- **能力设计（分两阶段）**：
  - **Stage 1（零模型加固）**：
    - `LivenessVerifier` 升级为 **2 步随机不重复动作组合**（如「眨眼 → 轻微摇头」）+ **10 秒超时倒计时**；
    - 增加**活体全程防换脸校验**：记录挑战开始帧与通过帧的 512D 向量，要求两者相似度达到阈值，防止他人代做动作后中途换人；
    - 要求动作前存在自然初始态（如摇头需检测从正脸到偏转的位移变化，避免直接举着歪头照片通过）。
  - **Stage 2（可选端侧静默活体模型）**：
    - 接入轻量级开源静默活体模型（如 **Silent-Face-Anti-Spoofing MiniFASNetV2 FP16**，约 **1.0~1.8 MB**，纯 ONNX Runtime 执行，保持 16 KB 对齐与离线特性），在识别前检测纸张打印/手机屏幕摩尔纹与纹理伪造，给出真实度分数。
- **技术成本**：Stage 1 低（纯 Kotlin）；Stage 2 中（需准备 FP16 ONNX 与裁剪预处理对齐）。

#### C3. 端侧推理加速、性能 Benchmark 面板与可选高精度模型热切换
- **场景痛点**：不同芯片设备推理耗时差异大，当前固定 CPU 线程配置，开发者/高级用户看不到耗时分布；对极高精度需求（如双胞胎/跨年龄比对），内置 `w600k_mbf`（MobileFaceNet）仍有上限。
- **能力设计**：
  - **设置页新增「推理引擎调优 & Benchmark」**：
    - 允许配置线程数与执行提供程序（CPU / XNNPACK / NNAPI 实验性开关，失败自动回退 CPU）；
    - 一键跑内置端侧性能测试，可视化展示：**图像解码 / ML Kit 检测 / 5 点对齐 / ArcFace 推理 / GenderAge 推理**各阶段耗时（ms）与预估 FPS。
  - **可选高精度模型按需扩展（高级模式）**：
    - 支持用户手动从本地导入或按需下载高精度模型（如 InsightFace `w600k_r50.onnx` FP16，约 83 MB，不打进默认 APK 保持 27 MB 轻包体）；
    - **关键约束**：`FaceSampleEntity` 必须增加 `model_id` 字段标记向量所属模型空间，切换模型时禁止跨模型直接算余弦距离，自动触发后台重算或隔离索引。
- **技术成本**：Benchmark 低；多模型切换高（涉及 Room 迁移与向量空间隔离）。

#### C4. 1:N 大规模人脸库内存向量矩阵加速
- **场景痛点**：当人脸库增长到 1,000~10,000 条样本时，每次识别从 Room 反序列化 `ByteArray -> FloatArray` 再逐个对象遍历会带来明显 GC 与延迟。
- **能力设计**：
  - 新增内存级 `EmbeddingIndexCache`（随 `facesFlow` 增量/响应式刷新），将所有有效 512D 向量扁平化存储到连续的一维 `FloatArray`（人物 Centroid 粗排 + 候选人全样本精排）。
  - 10,000 条样本的纯 Kotlin 连续数组点积可在中端机 `< 10ms` 内完成，且实现零临时对象分配。
- **技术成本**：低~中；纯 Kotlin 算法优化，极适合做独立 JVM 单测与微基准验证。

---

### 方向 D：数据闭环、隐私安全与分享能力

#### D1. 识别与比对历史记录（History）+ 考勤导出与报告长图分享
- **场景痛点**：1v1 比对完、批量排行完或打卡识别完，切走就没有记录了，也不方便把专业比对结论分享给他人。
- **能力设计**：
  - Room 新增 `recognition_history` 表（记录类型：`PAIR` / `BATCH` / `GROUP` / `CAMERA_MATCH` / `CHECK_IN`、时间戳、匹配人物名、相似度、余弦距离、使用阈值、缩略图路径）。
  - 新增历史记录页面（或置顶入口）：支持按类型/时间/人员筛选、删除与一键清空；支持将签到/识别记录导出为 **UTF-8 CSV**（经 SAF 保存或系统 ShareSheet 分享）。
  - **1v1 / 合照比对报告卡片导出**：将对比双方缩略图、圆形相似度仪表盘、余弦距离、结论徽章与检测时间渲染为精美的长图海报，一键保存相册或调用系统分享。
- **技术成本**：中等；需编写规范的 Room `MIGRATION_1_2` 并开启 Schema 导出。

#### D2. 人脸库加密备份与换机迁移（Backup & Restore）
- **场景痛点**：因为坚持“零云端”，用户换手机或卸载重装时，辛苦录入的几十/上百人数据会全部丢失。
- **能力设计**：
  - 基于 Android **SAF（`CreateDocument` / `OpenDocument`）** 实现全本地导出/导入，不申请外部存储权限。
  - 打包格式：`.facedemo.bak`（ZIP 容器内含 `manifest.json`（含模型版本、Schema 版本、校验和）+ `persons/samples` 元数据 + 512D 向量 + `112×112` 人脸图）。
  - 支持可选**用户口令加密（PBKDF2 + AES-256-GCM）**；导入时提供「增量合并（同名合并、去重跳过）」与「覆盖恢复」两种策略。
- **技术成本**：中等；完全使用 Android / JDK 标准安全与压缩 API，零额外依赖。

#### D3. 隐私合规加固 & 生物识别应用锁（Biometric Lock）
- **场景痛点**：
  1. 当前 `AndroidManifest.xml` 允许默认云备份，可能违背“照片与生物特征不离端”承诺；
  2. 手机借给他人时，本地人脸库与识别历史无保护。
- **能力设计**：
  - **立即修复备份规则**：完善 `res/xml/backup_rules.xml` 与 `res/xml/data_extraction_rules.xml`，明确排除 `facedemo.db`、`files/faces/` 与 `files/models/`，杜绝任何生物特征数据离开本机。
  - **应用/人脸库生物识别锁**：集成 `androidx.biometric:biometric`，在设置页提供开关——启用后进入「人脸库」或「历史记录」需通过指纹/系统锁屏验证；可选开启 `FLAG_SECURE` 防截屏/防最近任务预览泄露人脸画面。
- **技术成本**：低；安全收益与产品可信度提升显著。

---

### 方向 E：UI/UX 打磨与工程化完善

#### E1. 完整中英文国际化（i18n）与 App 内语言切换
- **现状问题**：`app/build.gradle.kts` 已声明 `localeFilters += listOf("zh", "en")`，但所有界面文案和异常提示都硬编码在 Kotlin 文件中，英文系统用户仍看到全中文界面。
- **能力设计**：
  - 统一抽离 UI 与领域错误码/文案到 `res/values/strings.xml`（英文默认）与 `res/values-zh-rCN/strings.xml`（简体中文）。
  - 利用 Android 13+ **Per-App Language Preferences**（`AppCompatDelegate.setApplicationLocales` / 系统语言设置直达），支持在设置页自由切换中/英文。

#### E2. 折叠屏 / 平板自适应布局与交互细节打磨
- **现状问题**：`AndroidManifest.xml` 将 `MainActivity` 固定为 `android:screenOrientation="portrait"`，在大屏设备（折叠屏展开态 / Android 平板）上体验受限。
- **能力设计**：
  - 引入 Material 3 Adaptive (`WindowSizeClass`)：紧凑屏使用 `NavigationBar`，中/大屏自动切换为左侧 `NavigationRail`，照片比对页与人脸库支持双栏并排浏览。
  - 增加触觉反馈（`HapticFeedback`：识别成功/质量拦截/活体通过）、空状态与加载骨架屏（Shimmer）优化。

#### E3. Room Schema 演进治理与自动化测试矩阵增强
- **现状问题**：`FaceDatabase` 为 `version = 1, exportSchema = false`，随着历史记录、模型标识、多样本质量分等字段加入，若不开启 Schema 导出与迁移测试，升级极易触发崩溃。
- **能力设计**：
  - 在 `app/build.gradle.kts` 配置 KSP `room.schemaLocation`，将 `exportSchema = true` 纳入 Git 版本管理。
  - 建立 `MigrationTestHelper` 自动化迁移测试，并补齐 Compose UI 语义测试与关键性能回归用例。

---

## 3. 优先级评估与分版本路线图

```mermaid
flowchart LR
    V22["v2.2.0 基线\n(比对/合照/实时框/Room/设置)"]
    V23["v2.3.0 体验与隐私加固\n(零新模型 · 强实用)"]
    V24["v2.4.0 效率与数据闭环\n(打卡/历史/备份/选片)"]
    V30["v3.0.0 智能相册与旗舰防伪\n(聚类/静默活体/多模型/国际化)"]

    V22 --> V23 --> V24 --> V30
```

### 功能优先级矩阵
| 编号 | 功能项 | 用户价值 | 技术复杂度 | 模型/包体增量 | Room 变更 | 建议版本 |
|---|---|---|---|---|---|---|
| **D3** | 隐私备份规则修复 + `FLAG_SECURE` / 生物识别锁 | 高 | 低 | 0 MB | 无 | **v2.3.0** |
| **A1** | 合照智能打码（模糊/马赛克/贴纸，一键打陌生人） | 极高 | 低 | 0 MB | 无 | **v2.3.0** |
| **C1** | 人物分组视图 + 人物详情页 + 原型融合 & Top-K | 极高 | 低~中 | 0 MB | 无（可选加字段） | **v2.3.0** |
| **A3** | 多角度引导式建档（自动抓拍 3~4 姿态） | 高 | 低~中 | 0 MB | 无 | **v2.3.0** |
| **C2-1** | 活体加固（多动作组合 + 超时 + 前后帧身份校验） | 高 | 低 | 0 MB | 无 | **v2.3.0** |
| **E3** | Room `exportSchema = true` 与 Migration 治理 | 高（工程） | 低 | 0 MB | 基线导出 | **v2.3.0** |
| **B2** | 批量相册导入人脸库 + 同人冲突/重复样本检测 | 高 | 低~中 | 0 MB | 无 | **v2.4.0** |
| **A2** | 连续自动识别 + 多人脸实时名牌 + 考勤打卡模式 | 极高 | 中 | 0 MB | 新增历史/打卡表 | **v2.4.0** |
| **D1** | 比对/识别历史记录 + CSV 导出 + 报告长图分享 | 高 | 中 | 0 MB | `MIGRATION_1_2` | **v2.4.0** |
| **D2** | 人脸库 AES-GCM 加密备份与换机导入（SAF） | 高 | 中 | 0 MB | 无 | **v2.4.0** |
| **A4** | 连拍合照「最佳表情选片」（睁眼/微笑/清晰度） | 中~高 | 低 | 0 MB | 无 | **v2.4.0** |
| **C4** | 内存连续向量矩阵缓存（万级样本 `<10ms` 检索） | 中 | 低~中 | 0 MB | 无 | **v2.4.0** |
| **B1** | 离线相册「以图找人」与无监督自动人脸聚类 | 极高 | 中~高 | 0 MB | 可选缓存表 | **v3.0.0** |
| **C2-2** | 端侧静默活体反欺骗（MiniFASNetV2 FP16 ONNX） | 高 | 中 | +1~1.8 MB | 无 | **v3.0.0** |
| **C3** | 硬件加速配置 + Benchmark 面板 + 可选高精度模型 | 中~高 | 中~高 | 默认 0 MB（按需下载） | `model_id` 字段 | **v3.0.0** |
| **E1/E2** | 全量中英文国际化 + 折叠屏/平板自适应布局 | 中 | 中 | 0 MB | 无 | **v3.0.0** |

---

## 4. 关键架构约束与落地建议

后续任意功能进入实施前，均需满足以下工程与产品红线（与仓库 `AGENTS.md` 保持一致）：

1. **严守零云端与隐私不离端**：所有推理、聚类、打码、加密备份均在端侧完成；优先落实 **D3** 修复 `backup_rules.xml` 与 `data_extraction_rules.xml`，确保生物特征库不被系统静默同步上云。
2. **控制默认 APK 体积与 16 KB 对齐**：
   - `v2.3.0` 与 `v2.4.0` 规划的全部功能均**零新增模型、零新增 `.so`**，可维持 Release APK ~27 MB 与 100% 16 KB ELF 对齐。
   - 若 `v3.0.0` 引入静默活体模型，优先采用纯 ONNX（复用现有 `onnxruntime-android`），避免引入额外原生 `.so` 破坏 16 KB 门禁。
3. **Room 数据库演进规范**：自下一次表结构变更起，必须启用 `exportSchema = true`，提供显式 `Migration` 类并补充迁移测试，禁止在生产环境使用破坏性重建导致用户人脸库丢失。
4. **线程与生命周期隔离**：所有图像解码、ML Kit 检测、ONNX 推理、像素级打码与 Room 读写严格放在 `Dispatchers.Default` / `Dispatchers.IO`；连续识别与批量聚类任务必须支持协程取消（`ensureActive()`）并及时 `recycle()` 中间 `Bitmap`。
5. **UI 与视觉验收门禁**：所有新增页面与交互卡片继续沿用 Material 3 语义色板与 `4dp/8dp` 间距规范，每次 UI 变更完成后执行 `./gradlew assembleDebug`、`./gradlew testDebugUnitTest` 及真机截图视觉核验。
