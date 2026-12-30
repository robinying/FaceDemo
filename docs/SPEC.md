# FaceDemo v2.3.0 技术规格说明书（SPEC）

> **版本目标**：`versionName = "2.3.0"` / `versionCode = 20300`  
> **开发基线**：`v2.2.0`（`c6cb7f0`，4 Tab Compose Material 3 + CameraX + Room + ML Kit + ONNX Runtime `1.24.3`）  
> **核心约束**：零新增 AI 模型、零新增 `.so` 原生库、保持 ~27 MB Release APK 与 16 KB ELF 全对齐、严格端侧离线零云端。

---

## 1. 范围总览与非目标

### 1.1 v2.3.0 纳入范围（6 项）
| 编号 | 模块 | 核心能力 |
|---|---|---|
| **E3** | 数据库治理 | 开启 Room `exportSchema = true`，建立 `MIGRATION_1_2` 显式迁移与自动化迁移测试 |
| **D3** | 隐私安全 | 修复云备份排除规则、`FLAG_SECURE` 防截屏开关、人脸库 Tab `BiometricPrompt` 生物识别锁（退后台 > 60s 自动重锁） |
| **C1** | 人物检索与库管理 | 1:N 混合原型融合（`0.6 × Centroid + 0.4 × Nearest`）+ 按人去重 Top-3 候选展示 + 人脸库「按人/全部样本」双视图 + 人物详情页（质量分、设封面、追加/删样本、整人删除） |
| **A1** | 合照隐私打码 | 合照结果页内联切换「标注 / 打码」视图；支持一键打陌生人/全员/全不打与单人点选开关；支持高斯模糊、像素马赛克、矢量表情贴纸 3 种样式；按当前视图高清保存相册 |
| **A3** | 多角度引导建档 | 相机页新增 3 步自动抓拍向导（正脸 → 微左 → 微右，连续 2 帧姿态+清晰度达标自动抓拍，支持跳过/重拍），统一落库同一 `personId`；保留单张快速录入 |
| **C2-1** | 活体防伪加固 | 固定 2 步随机不重复动作 + 10 秒倒计时 + 初始自然态门槛 + 起止帧 512D 防换脸校验（`min(userThreshold, 0.55f)`） |

### 1.2 明确非目标（Out of Scope for v2.3.0）
- 不引入新 ONNX 模型（静默活体 MiniFASNet、高精度 `w600k_r50` 留待 v3.0.0）。
- 不实现历史记录表、考勤打卡、相册批量聚类或 AES 备份导入导出（留待 v2.4.0 / v3.0.0）。
- 不进行全量 `strings.xml` 中英文国际化抽离（留待 v3.0.0）。

---

## 2. 构建、依赖与宿主变更

### 2.1 Gradle 依赖增量（`gradle/libs.versions.toml` & `app/build.gradle.kts`）
- 新增 `androidx-biometric = "1.1.0"`（`implementation(libs.androidx.biometric)`），用于 `BiometricPrompt` / `BiometricManager`。
- 新增 `androidx-room-testing`（复用 `version.ref = "room"`，`2.6.1`，`androidTestImplementation(libs.androidx.room.testing)`），用于 `MigrationTestHelper`。
- `app/build.gradle.kts`：
  - 将默认 `versionCode` 升级至 `20300`，`versionName` 升级至 `"2.3.0"`。
  - 配置 KSP 参数导出 Room Schema，并将 `app/schemas` 加入 `androidTest` assets 源集供 `MigrationTestHelper` 读取：
    ```kotlin
    ksp {
        arg("room.schemaLocation", "$projectDir/schemas")
    }
    android {
        sourceSets {
            getByName("androidTest").assets.srcDirs("$projectDir/schemas")
        }
    }
    ```

### 2.2 `MainActivity` 宿主变更
- `MainActivity` 继承类由 `ComponentActivity` 变更为 `FragmentActivity`（满足 `BiometricPrompt(activity: FragmentActivity, ...)` 签名要求），保持 `enableEdgeToEdge()`、`setContent { ... }` 与既有 Material 3 主题不变。
- `MainActivity` 负责两项窗口/生命周期级安全职责：
  1. 订阅 `AppSettingsStore.settingsFlow`，按 `screenProtectionEnabled` 实时添加或清除 `WindowManager.LayoutParams.FLAG_SECURE`。
  2. 在 `onStop()` / `onStart()` 中向 `PrivacyLockManager` 报告前后台切换时间戳（使用单调时钟 `SystemClock.elapsedRealtime()`，避免系统时间篡改绕过）。

---

## 3. E3：Room Schema v1 → v2 演进规格

### 3.1 表结构变更
- **`persons` 表**（`PersonEntity`）：新增可空列 `cover_sample_id INTEGER DEFAULT NULL`。
  - 语义：指向该人员自定义的封面 `face_samples.id`。若为 `NULL` 或指向的样本已被删除，则界面与领域层自动回退至该人员最新一条样本（按 `created_at DESC, id DESC`）。
- **`face_samples` 表**（`FaceSampleEntity`）：新增可空列 `quality_score REAL DEFAULT NULL`。
  - 语义：保存录入时的清晰度/质量评分（`FaceQualityReport.sharpnessScore`）；v1 历史老数据或相册无质量评估的旧样本为 `NULL`，UI 展示为“未评分”。

### 3.2 显式迁移 `MIGRATION_1_2`
在 `FaceDatabase.kt` 中声明 `version = 2, exportSchema = true` 及公开常量 `MIGRATION_1_2`：
```sql
ALTER TABLE persons ADD COLUMN cover_sample_id INTEGER DEFAULT NULL;
ALTER TABLE face_samples ADD COLUMN quality_score REAL DEFAULT NULL;
```
- `FaceDatabase.create(context)` 必须显式调用 `.addMigrations(MIGRATION_1_2)`，**严禁**调用 `fallbackToDestructiveMigration()`。
- 仓库提交 `app/schemas/com.robin.facedemo.data.local.db.FaceDatabase/1.json` 与 `2.json`（先生成/保存 v1 基线快照，再升级至 v2 导出 `2.json`）。

### 3.3 关联 DAO 与仓储一致性规则
- `FaceSampleWithPerson` 查询投影新增 `p.cover_sample_id AS cover_sample_id` 与 `s.quality_score AS quality_score`。
- `Face.kt` 新增带默认值的字段，保证既有单测构造完全兼容：
  - `val createdAt: Long = 0L`
  - `val qualityScore: Float? = null`
  - `val isCover: Boolean = false`
- `FaceRepository` 新增/扩展接口：
  - `addFace(bitmap: Bitmap, name: String, embedding: FloatArray? = null, qualityScore: Float? = null): Face`
  - `setPersonCoverSample(personId: Long, sampleId: Long)`
  - `deletePerson(personId: Long)`（级联删除该人员所有样本记录、磁盘图片文件及人员行）
- **边界一致性**：
  - 删除单条或多条样本时，若其中包含某人员的 `cover_sample_id`，自动将该人员的 `cover_sample_id` 置为 `NULL`。
  - 重命名合并人员（`sourcePersonId -> targetPersonId`）时，若 `targetPersonId.coverSampleId == null` 且 `sourcePersonId.coverSampleId != null`，保留原封面 ID 并随样本一并迁入目标人员。

---

## 4. D3：隐私合规加固与生物识别锁规格

### 4.1 杜绝云备份与设备迁移泄露生物特征
- **`app/src/main/res/xml/backup_rules.xml`**（API 28~30）：
  - 显式 `<exclude domain="database" path="facedemo.db"/>`、`<exclude domain="database" path="facedemo.db-wal"/>`、`<exclude domain="database" path="facedemo.db-shm"/>`、`<exclude domain="file" path="faces"/>`、`<exclude domain="file" path="models"/>`。
- **`app/src/main/res/xml/data_extraction_rules.xml`**（API 31+）：
  - 在 `<cloud-backup>` 与 `<device-transfer>` 节点内均排除上述 `database` 与 `file` 路径，仅保留非敏感偏好设置（`sharedpref/facedemo_settings.xml`），彻底兑现“照片与特征向量不离端”。

### 4.2 设置项持久化（`AppSettings` / `AppSettingsStore`）
`AppSettings` 新增字段（默认均关闭，向后兼容老版本偏好文件）：
- `val biometricLockEnabled: Boolean = false`
- `val screenProtectionEnabled: Boolean = false`

### 4.3 生物识别锁状态机（`PrivacyLockManager`）
- **保护范围**：仅保护「人脸库」Tab（`TopLevelDestination.LIBRARY`）及二级页面「人物详情页」（`library/person/{personId}`）；「照片比对」「实时识别」「设置」保持即开即用。
- **核心常量**：`AUTO_RELOCK_TIMEOUT_MS = 60_000L`（60 秒）。
- **状态流转**：
  1. `biometricLockEnabled == false` → 始终处于未锁定状态（`isLibraryLocked = false`）。
  2. `biometricLockEnabled == true`：
     - 冷启动默认 `isLibraryLocked = true`。
     - 用户通过 `BiometricPrompt` 认证成功 → `markUnlocked()`，`isLibraryLocked = false`。
     - `MainActivity.onStop()` 记录 `lastBackgroundAtMs = clockMs()`；`onStart()` 触发 `onAppForegrounded()`，若 `clockMs() - lastBackgroundAtMs >= 60_000L` 则置回 `isLibraryLocked = true`。
  3. 设置页开启开关前：必须先调起 `BiometricPrompt` 验证成功才持久化 `biometricLockEnabled = true`；若设备不支持或未设置任何系统锁屏/生物识别（`BiometricManager.canAuthenticate(BIOMETRIC_STRONG or BIOMETRIC_WEAK or DEVICE_CREDENTIAL) != BIOMETRIC_SUCCESS`），则禁止开启并通过 Snackbar 提示用户先前往系统设置配置锁屏。
  4. 设置页关闭开关前：同样需要通过一次 `BiometricPrompt` 验证，防止他人拿到手机直接去设置页关锁绕过保护。
- **认证器配置**：`BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL`（API 28~29 兼容回退使用 `setDeviceCredentialAllowed(true)`）。
- **锁定态 UI**：人脸库路由检测到 `isLibraryLocked == true` 时，渲染全屏 Material 3 锁定占位页（锁图标、标题「人脸库已加密保护」、说明文案、主按钮「验证解锁」），不渲染任何头像与姓名数据。

---

## 5. C1：混合原型融合、Top-K 检索与人物分组/详情规格

### 5.1 混合原型融合算法（`FaceCompareService` & `Scoring`）
1. **按人聚合与原型向量**：
   - 将有效人脸样本（`face.hasEmbedding`）按 `personId` 分组为 `PersonGroup`。
   - 对每组样本计算算术均值向量并执行 `Scoring.l2Normalize(mean)`，得到单位长度人物原型向量 `centroid`（若单样本，则 `centroid == sample.embedding`）。
2. **混合距离公式**：
   - 对每个 `PersonGroup`，计算：
     - `centroidDistance = Scoring.cosineDistance(probe, centroid)`
     - `minSampleDistance = min(Scoring.cosineDistance(probe, s.embedding))`（并记录最接近的样本 `bestSample`）
     - `hybridDistance = 0.6f * centroidDistance + 0.4f * minSampleDistance`
   - 性质验证：当某人仅有 1 条样本时，`centroidDistance == minSampleDistance`，`hybridDistance` 与 v2.2.0 单样本距离严格一致（浮点误差 `< 1e-6`）。
3. **Top-K 候选输出**：
   - 新增领域模型：
     ```kotlin
     data class PersonMatchCandidate(
         val personId: Long,
         val personName: String,
         val representativeFace: Face,
         val sampleCount: Int,
         val distance: Float,
         val centroidDistance: Float,
         val nearestDistance: Float,
         val similarity: Float,
         val conclusion: Conclusion
     )
     ```
   - `FaceMatchResult` 新增 `val topCandidates: List<PersonMatchCandidate> = emptyList()`（默认返回按 `distance` 升序排列的前 3 名不同 `personId` 候选人）。
   - `matchAgainstLibrary()` 与 `analyzeGroupPhoto()` 均统一采用混合原型融合距离；`matchedFace` 指向 Top-1 候选人的封面样本（或最佳匹配样本，优先封面样本以保持头像稳定一致）。

### 5.2 人脸库双视图与人物详情页（UI & 导航）
1. **人脸库视图模式（`LibraryViewMode`）**：
   - 枚举：`BY_PERSON("按人")`（默认） / `ALL_SAMPLES("全部样本")`。
   - 顶部保留搜索框（按姓名实时过滤），下方提供紧凑 `SingleChoiceSegmentedButtonRow` 切换视图。
   - **按人视图**：2 列 `LazyVerticalGrid`，每张 `PersonGridCard` 展示：
     - 1:1 封面头像（优先 `coverSampleId` 对应样本，否则最新样本）
     - 左下角样本数徽章（如 `3 张`）
     - 底部姓名 + 快捷重命名图标
     - **单击**导航至人物详情页 `library/person/{personId}`；**长按**进入多选模式批量删除整个人物。
   - **全部样本视图**：保留现有 2 列样本卡片网格与多选删单条样本行为，卡片右上角补充显示清晰度质量徽章（若有 `qualityScore`）。
2. **人物详情页（`PersonDetailScreen`）**：
   - 路由：`library/person/{personId}`（`NavType.LongType`），加入 `FaceDemoNavHost`；进入该页面时底部 `NavigationBar` 自动隐藏，顶部提供返回键、人员姓名标题及操作菜单（重命名、删除整人）。
   - 顶部信息卡片：封面大图、`N 张样本` 统计、最新录入时间、**「相册追加样本」** 按钮（复用 `PickVisualMedia` + 对齐质量提取，自动归入当前人员姓名，无需重复输入姓名）。
   - 下方 2 列样本网格：每张样本卡片展示 `112×112` 对齐图、质量分标签（如 `清晰度 68` / `未评分`）、当前封面标记（`封面` Chip），支持「设为封面」与「删除此样本」操作（删除最后一条样本后自动返回人脸库并清理孤儿人员）。
3. **实时识别页 Top-3 候选展开**：
   - `ScanScreen` 识别结果卡片在 `topCandidates.size > 1` 时显示「查看 Top-3 候选」折叠按钮，展开后展示第 1~3 名候选人头像、姓名、相似度百分比与余弦距离。

---

## 6. A1：合照内联隐私打码规格

### 6.1 模型与状态（`CompareUiState` & `GroupPhotoMasker`）
- 新增枚举：
  ```kotlin
  enum class GroupDisplayMode(val label: String) { ANNOTATE("标注视图"), MASK("隐私打码") }
  enum class MaskStyle(val label: String) { BLUR("高斯模糊"), MOSAIC("像素马赛克"), EMOJI("表情贴纸") }
  enum class MaskPreset(val label: String) { STRANGERS_ONLY("仅陌生人"), ALL("全员打码"), NONE("取消全部") }
  ```
- `CompareUiState` 新增合照打码状态：
  - `groupDisplayMode: GroupDisplayMode = GroupDisplayMode.ANNOTATE`
  - `maskStyle: MaskStyle = MaskStyle.BLUR`
  - `maskedFaceIndices: Set<Int> = emptySet()`
  - `maskedPreviewBitmap: Bitmap? = null`（按需在 `Dispatchers.Default` 合成轻量预览图，切换合照/销毁 ViewModel 时及时 `recycle()`）
- **默认选中逻辑**：合照分析完成时，自动初始化 `maskedFaceIndices` 为所有 `matchedFace == null` 的人脸 `index` 集合；若用户在合照页一键入库了某位陌生人，自动将其从 `maskedFaceIndices` 移除并刷新打码预览。

### 6.2 纯 Kotlin 打码引擎（`engine/GroupPhotoMasker.kt`）
- 统一算法接口：`applyMasks(source: Bitmap, faces: List<GroupFaceItem>, maskedIndices: Set<Int>, style: MaskStyle): Bitmap`
- **区域覆盖**：将每张待打码人脸的归一化 `NormalizedRect` 转换为像素矩形后四边各外扩 `12%`（钳制在图像边界内），采用椭圆/圆角区域覆盖，确保覆盖下巴与额头不露脸。
- **3 种纯 Kotlin 离线样式**：
  1. `BLUR`：对裁剪区先降采样至约 `1/4` 分辨率，执行 3 遍可分离水平+垂直盒式模糊（近似高斯分布，半径自适应人脸宽度），再双线性放大回原尺寸并以抗锯齿椭圆遮罩绘制回原图（兼容 API 28~36，零 RenderScript 依赖）。
  2. `MOSAIC`：按块大小 `blockSize = (faceWidth / 10).coerceIn(8, 36)` 计算块内 RGB 均值并填充色块，在圆角矩形内绘制回原图。
  3. `EMOJI`：基于 Canvas 绘制高辨识度矢量表情贴纸（柔和配色圆形底板 + 抗锯齿矢量眉眼/墨镜/微笑表情，按 `item.index` 循环选取 4 款表情，保证跨 Android ROM 100% 一致渲染且无字体缺失方框）。
- **高清保存相册**：扩展 `GroupPhotoExporter`，新增 `saveMaskedToGallery(context, photoUri, result, maskedIndices, style)`，以 `maxSidePx = 1600` 解码原图、调用 `GroupPhotoMasker.applyMasks()` 后输出 `Pictures/FaceDemo/FaceDemo_Masked_yyyyMMdd_HHmmss.jpg`。

### 6.3 交互细节（`CompareScreen.kt`）
- 合照结果生成后，照片上方（或操作栏）展示 `SingleChoiceSegmentedButtonRow` 切换「标注视图」与「隐私打码」。
- 在「隐私打码」模式下：
  - 照片实时展示打码预览图，且支持**点击照片中的人脸位置**直接切换该人脸的打码开关；
  - 照片下方显示两排紧凑 `FilterChip`：快捷策略（`仅陌生人` / `全员打码` / `取消全部`）与样式（`高斯模糊` / `像素马赛克` / `表情贴纸`）；
  - 下方人脸列表行显示打码状态切换开关（勾选/取消），与照片实时同步；
  - 主导出按钮文案随视图联动为「保存标注图」或「保存打码图」。

---

## 7. A3：3 步多角度引导式建档规格

### 7.1 纯 Kotlin 状态机（`domain/service/MultiAngleEnrollmentController.kt`）
- 步骤定义：
  ```kotlin
  enum class EnrollmentStep(val title: String, val instruction: String) {
      FRONT("正面", "请正视镜头，保持表情自然"),
      LEFT("微左转", "请轻微向左转头（约 15°~25°）"),
      RIGHT("微右转", "请轻微向右转头（约 15°~25°）")
  }
  ```
- **单步达标判定规则**（基于 `LivenessObservation` 与 `sharpnessScore`）：
  - 通用条件：`facePresent == true`、`|pitch| <= 18f`、`|roll| <= 18f`、左/右眼睁开概率均 `>= 0.45f`（若返回非空）、清晰度（若传入）`>= 28f`。
  - 偏航角条件（结合 CameraX 前摄镜像矫正后帧，与 `ScanScreen` 现有 `onLiveTrackingFrame` 坐标系一致）：
    - `FRONT`：`|yaw| <= 12f`
    - `LEFT`：`yaw in 12f..28f`（偏转不足提示“再向左转一点”，过度提示“转得太大，请回正一点”）
    - `RIGHT`：`yaw in -28f..-12f`（偏转不足提示“再向右转一点”，过度提示“转得太大，请回正一点”）
  - **稳定触发**：同一角度连续 **`2` 帧**达标后发出 `ShouldCapture(step)` 信号；若中途失焦/脱离目标角则稳定计数清零。
- **跳过与重拍**：
  - 支持 `skipCurrentStep()`（至少保留 1 张已采集正脸即可提前完成，或跳过当前侧脸继续下一步）；
  - 支持 `retakeStep(step)` 清除指定步样本并回到该步；
  - 3 步全部结束（已采集或跳过，且至少采集 ≥ 1 张）进入 `isReadyToConfirm = true` 确认态。

### 7.2 采集、落库与内存管理（`FaceScanViewModel` & `ScanScreen`）
- `ScanScreen` 底部保留「快速录入」（原单张录入），新增「多角度建档」入口（开启建档模式时自动暂停普通活体流程）。
- 收到 `ShouldCapture(step)` 时，利用当前帧在 `Dispatchers.Default` 执行 `faceEngine.extractFromBitmap(frame, returnAlignedBitmap = true)`：
  - 校验清晰度 `quality.sharpnessScore >= FaceQualityEvaluator.MIN_SHARPNESS_SCORE`，合格则存入 `capturedSamples[step]`（保存 `alignedBitmap`、`encoding`、`qualityScore`）并推进至下一步；不合格则重置稳定计数并提示保持稳定。
- 完成后弹出 Material 3 确认弹窗：横向展示最多 3 张 `112×112` 对齐缩略图（标注 `正面` / `微左` / `微右` 及清晰度分，支持点击单张重拍）+ 姓名输入框，点击「全部入库」后顺序写入同一 `personId`。
- **防内存泄漏**：取消建档、`onCleared()` 或保存成功后，遍历 `recycle()` 所有暂存的 `alignedBitmap`。

---

## 8. C2-1：活体防伪加固规格

### 8.1 多动作链与超时状态机（`LivenessVerifier.kt`）
- 构造函数：`class LivenessVerifier(private val clockMs: () -> Long = System::currentTimeMillis)`。
- 常量：`REQUIRED_STEPS = 2`、`TIMEOUT_MS = 10_000L`、`ANTI_SWAP_MAX_THRESHOLD = 0.55f`。
- `LivenessState` 扩展字段：
  - `challenges: List<LivenessChallenge> = emptyList()`
  - `currentStepIndex: Int = 0`
  - `remainingSeconds: Int = 10`
  - `isTimedOut: Boolean = false`
  - `isFailed: Boolean = false`
  - `failureReason: String? = null`
- **动作选择**：`start(challenges: List<LivenessChallenge>? = null)` 默认从 `LivenessChallenge.entries` 随机抽取 2 个不重复动作（单元测试可传入固定序列）。
- **超时判定**：每次 `onObservation(obs)` 先计算 `elapsed = clockMs() - startedAtMs`；若 `elapsed >= TIMEOUT_MS`，立即将状态置为 `isActive = false, isTimedOut = true, isFailed = true, remainingSeconds = 0, failureReason = "活体检测超时（10秒），请重试"`。
- **自然初始态防静态照秒过**：
  - `BLINK`：维持 3 阶段 `睁眼(>=0.58) → 闭眼(<=0.34) → 再睁眼(>=0.50)`。
  - `TURN_HEAD`：新增 2 阶段——阶段 0 需先观测到正脸基线 `|yaw| <= 10f`，阶段 1 观测到 `|yaw| >= 15f` 才通过（避免直接拿侧脸照片对准镜头秒过）。
  - `SMILE`：新增 2 阶段——阶段 0 需先观测到自然表情基线 `smilingProb <= 0.45f`，阶段 1 观测到 `smilingProb >= 0.68f` 才通过（避免直接拿大笑静态照片秒过）。
- 完成第 1 步后，重置动作阶段计数并自动推进至第 2 步，更新提示如 `活体校验 (2/2)：请微笑一下 · 剩余 6s`。

### 8.2 起止帧防换脸校验（`FaceScanViewModel`）
1. 活体会话启动后，当首次观测到有效人脸（`obs.facePresent == true`）时，在后台协程异步对当前帧副本提取一次 `startLivenessEmbedding: FloatArray`（每轮会话仅提取 1 次，提取完立即 `recycle()` 帧副本）。
2. 当第 2 步动作通过触发最终识别时：
   - 对通过帧提取 `endResult = faceEngine.extractFromBitmap(frameBitmap)`；
   - 若 `startLivenessEmbedding != null`，计算 `swapDistance = Scoring.cosineDistance(startLivenessEmbedding, endResult.encoding)`；
   - 取严格上限 `antiSwapThreshold = min(settingsStore.current.threshold, 0.55f)`；
   - 若 `swapDistance > antiSwapThreshold`：判定防换脸校验失败，清空 `matchResult`，状态提示「活体防伪失败：检测到中途人员更换，请重试」，不输出识别身份。
   - 若通过：直接复用已提取的 `endResult.encoding` 执行 1:N 检索（**避免对通过帧重复跑两次 ONNX 推理**，零额外延迟损耗）。

---

## 9. 验收标准与验证命令

### 9.1 自动化测试要求
1. `./gradlew testDebugUnitTest` 全部通过，覆盖：
   - `ScoringTest` / `FaceCompareServiceTest`：单样本兼容性、多样本混合原型距离计算、按人去重 Top-3 排序、合照混合原型匹配。
   - `LivenessVerifierTest`：2 步不重复动作流转、10 秒超时、`TURN_HEAD` / `SMILE` 初始自然态拦截、防换脸阈值判定。
   - `MultiAngleEnrollmentControllerTest`：正脸→微左→微右连续 2 帧自动抓拍、姿态脱离重置、跳过与重拍流程。
   - `GroupPhotoMaskerTest`：3 种打码样式（Blur / Mosaic / Emoji）尺寸与透明度保持、未打码区域像素不变、打码区域像素产生有效变化。
   - `PrivacyLockManagerTest`：未开启不锁、冷启动锁定、解锁后 60 秒内不重锁、超 60 秒退后台自动重锁。
   - `FaceRepositoryImplTest`：质量分落库、设封面、删封面样本回退、删整人级联清理。
2. `./gradlew assembleDebug` 与 `./gradlew lintDebug` 零 Error。
3. 真机/模拟器 `FaceDatabaseMigrationTest` 验证 Room v1 → v2 升级后既有人员与 512D 向量完整保留。

### 9.2 真机视觉 QA（`mobile-mcp`）
构建并安装 Debug APK 至真机，截屏核验以下页面（检查 Material 3 色彩/间距、WCAG AA ≥ 4.5:1 对比度、无截断/重叠）：
1. 照片比对 → 合照「隐私打码」视图（3 种样式与策略 Chip、打码预览与导出提示）。
2. 人脸库 → 锁定占位页 & 解锁后的「按人分组」视图 → 人物详情页（样本质量分与设封面）。
3. 实时识别 → 多角度建档引导层 & 2 步活体倒计时条 & Top-3 候选展开卡片。
4. 设置页 → 新增「隐私与安全」卡片（生物识别锁 + 防截屏开关）。
