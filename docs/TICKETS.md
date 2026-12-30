# FaceDemo v2.3.0 实施工单（TICKETS）

> **对应规格**：[docs/SPEC.md](./SPEC.md)  
> **推荐执行模式**：Phase 0 串行奠基后，Phase 1 与 Phase 2 内部工单按模块与文件边界完全隔离，可使用 `/swarm`（`workspace: "share"`）并行推进，最后在 Phase 3 统一集成测试与真机视觉 QA。

---

## 执行依赖拓扑

```mermaid
flowchart TD
    T0["T0: 构建配置、Room v1→v2 Schema 治理 & 隐私备份规则\n(E3 + D3 基础)"]
    T1["T1: 混合原型融合、Top-K 检索 & 仓储接口升级\n(C1 领域与数据层)"]
    T2["T2: 合照隐私打码引擎与内联 UI\n(A1 端到端)"]
    T3["T3: 多动作活体加固 & 3 步多角度建档引擎\n(C2-1 + A3 领域层)"]
    T4["T4: 生物识别锁、防截屏与设置页隐私卡片\n(D3 端到端)"]
    T5["T5: 人脸库双视图、人物详情页与导航接线\n(C1 UI + D3 锁定拦截)"]
    T6["T6: 实时识别页集成多角度建档、新版活体与 Top-3 卡片\n(A3 + C2-1 + C1 Scan UI)"]
    T7["T7: 全量构建、单测、Lint 与真机 mobile-mcp 视觉验收"]

    T0 --> T1
    T0 --> T2
    T0 --> T3
    T0 --> T4
    T1 --> T5
    T4 --> T5
    T1 --> T6
    T3 --> T6
    T2 --> T7
    T5 --> T7
    T6 --> T7
```

---

## Phase 0：基础底座与数据层演进（前置阻塞项）

### T0：构建配置、Room v1→v2 迁移治理与隐私备份规则（E3 + D3 基础）
- **目标**：升级版本号至 `2.3.0`，接入 `androidx.biometric` 与 `room-testing`，开启 Room `exportSchema = true` 并落盘 `1.json` / `2.json` 与 `MIGRATION_1_2`，同时修复云备份排除规则。
- **涉及文件**：
  - `gradle/libs.versions.toml`
  - `app/build.gradle.kts`
  - `app/src/main/res/xml/backup_rules.xml`
  - `app/src/main/res/xml/data_extraction_rules.xml`
  - `app/src/main/java/com/robin/facedemo/data/local/db/PersonEntity.kt`
  - `app/src/main/java/com/robin/facedemo/data/local/db/FaceSampleEntity.kt`
  - `app/src/main/java/com/robin/facedemo/data/local/db/FaceSampleWithPerson.kt`
  - `app/src/main/java/com/robin/facedemo/data/local/db/FaceDao.kt`
  - `app/src/main/java/com/robin/facedemo/data/local/db/FaceDatabase.kt`
  - `app/schemas/com.robin.facedemo.data.local.db.FaceDatabase/1.json`（新增）
  - `app/schemas/com.robin.facedemo.data.local.db.FaceDatabase/2.json`（KSP 导出）
  - `app/src/androidTest/java/com/robin/facedemo/data/local/db/FaceDatabaseMigrationTest.kt`（新增）
- **验收标准**：
  1. `FaceDatabase` 为 `version = 2, exportSchema = true`，显式注册 `MIGRATION_1_2`。
  2. `backup_rules.xml` 与 `data_extraction_rules.xml` 排除 `facedemo.db*`、`files/faces`、`files/models`。
  3. `./gradlew assembleDebug testDebugUnitTest` 通过，且 `1.json` 与 `2.json` 结构无误。

---

## Phase 1：可高度并行的核心领域、引擎与隐私模块

### T1：混合原型融合、Top-K 检索与仓储封面/质量分升级（C1 领域与数据层）
- **前置依赖**：`T0`
- **目标**：升级 `Face`、`FaceMatchResult`、`FaceRepository`、`FaceRepositoryImpl`、`Scoring` 与 `FaceCompareService`，落地 `0.6 × Centroid + 0.4 × Nearest` 混合距离、按人去重 Top-3 候选及封面/质量分读写。
- **涉及文件**：
  - `app/src/main/java/com/robin/facedemo/domain/model/Face.kt`
  - `app/src/main/java/com/robin/facedemo/domain/model/CompareResult.kt`
  - `app/src/main/java/com/robin/facedemo/domain/repository/FaceRepository.kt`
  - `app/src/main/java/com/robin/facedemo/data/repository/FaceRepositoryImpl.kt`
  - `app/src/main/java/com/robin/facedemo/domain/service/Scoring.kt`
  - `app/src/main/java/com/robin/facedemo/domain/service/FaceCompareService.kt`
  - `app/src/test/java/com/robin/facedemo/domain/service/ScoringTest.kt`
  - `app/src/test/java/com/robin/facedemo/domain/service/FaceCompareServiceTest.kt`
  - `app/src/test/java/com/robin/facedemo/data/repository/FaceRepositoryImplTest.kt`
- **验收标准**：
  1. 单样本情况下 `hybridDistance` 与原有余弦距离一致；多样本情况下融合均值向量与最近样本距离。
  2. `matchAgainstLibrary()` 支持接收预提取 `encoding` 的重载（供 C2-1 防换脸后零重复推理）并返回按人去重的 Top-3 `PersonMatchCandidate`。
  3. `deleteFaces` 删除封面样本时自动清除 `cover_sample_id`；`deletePerson` 清理数据库与磁盘文件。
  4. 新增与既有 JVM 单测全部通过。

### T2：合照隐私打码引擎与内联 UI（A1 端到端）
- **前置依赖**：`T0`（不触碰 Room 与 Scan/Library/Settings 文件，可与 T1/T3/T4 完全并行）
- **目标**：实现纯 Kotlin `GroupPhotoMasker`（高斯模糊、像素马赛克、矢量表情贴纸），扩展 `GroupPhotoExporter` 支持高清打码图保存，并在 `CompareViewModel` 与 `CompareScreen` 合照模式中落地内联「标注 / 打码」视图切换与实时交互。
- **涉及文件**：
  - `app/src/main/java/com/robin/facedemo/engine/GroupPhotoMasker.kt`（新增）
  - `app/src/main/java/com/robin/facedemo/engine/GroupPhotoExporter.kt`
  - `app/src/main/java/com/robin/facedemo/ui/compare/CompareViewModel.kt`
  - `app/src/main/java/com/robin/facedemo/ui/compare/CompareScreen.kt`
  - `app/src/test/java/com/robin/facedemo/engine/GroupPhotoMaskerTest.kt`（新增）
- **验收标准**：
  1. 合照分析完成后默认选中所有未入库陌生人作为待打码对象；一键入库后自动取消该人打码。
  2. 支持切换 `标注视图 / 隐私打码`、策略（`仅陌生人 / 全员打码 / 取消全部`）、样式（`高斯模糊 / 像素马赛克 / 表情贴纸`）及点击画面人脸或列表行单独切换。
  3. 「保存相册」按当前视图导出高清标注图或高清打码图到 `Pictures/FaceDemo`，中间 `Bitmap` 妥善 `recycle()`。
  4. `GroupPhotoMaskerTest` 通过。

### T3：多动作活体防伪加固 & 3 步多角度建档状态机（C2-1 + A3 领域层）
- **前置依赖**：`T0`（纯领域层与单测，可与 T1/T2/T4 完全并行）
- **目标**：重构 `LivenessVerifier` 为 2 步随机不重复动作 + 10 秒倒计时 + 初始自然态门槛 + 防换脸判定助手；新增 `MultiAngleEnrollmentController` 3 步自动抓拍状态机。
- **涉及文件**：
  - `app/src/main/java/com/robin/facedemo/domain/service/LivenessVerifier.kt`
  - `app/src/main/java/com/robin/facedemo/domain/service/MultiAngleEnrollmentController.kt`（新增）
  - `app/src/test/java/com/robin/facedemo/domain/service/LivenessVerifierTest.kt`
  - `app/src/test/java/com/robin/facedemo/domain/service/MultiAngleEnrollmentControllerTest.kt`（新增）
- **验收标准**：
  1. `LivenessVerifier` 严格校验 2 个不重复动作、10s 超时、`TURN_HEAD`/`SMILE` 初始自然态门槛，并提供 `isAntiSwapPassed(startEmb, endEmb, userThreshold)` 方法（上限 `min(userThreshold, 0.55f)`）。
  2. `MultiAngleEnrollmentController` 覆盖正脸→微左→微右 3 步连续 2 帧自动触发抓拍、失焦/偏离复位、跳过与重拍。
  3. 全部边界状态均有确定性 JVM 单测覆盖且通过。

### T4：隐私锁管理器、生物识别验证、防截屏与设置页隐私卡片（D3 端到端）
- **前置依赖**：`T0`（可与 T1/T2/T3 完全并行）
- **目标**：扩展 `AppSettings` / `AppSettingsStore`，实现 `PrivacyLockManager`（60 秒自动重锁）与 `BiometricAuthHelper`，在 `MainActivity` 接入 `FragmentActivity`、`FLAG_SECURE` 与前后台计时，并在 `SettingsScreen` 新增「隐私与安全」卡片。
- **涉及文件**：
  - `app/src/main/java/com/robin/facedemo/domain/model/AppSettings.kt`
  - `app/src/main/java/com/robin/facedemo/data/local/AppSettingsStore.kt`
  - `app/src/main/java/com/robin/facedemo/domain/service/PrivacyLockManager.kt`（新增）
  - `app/src/main/java/com/robin/facedemo/ui/security/BiometricAuthHelper.kt`（新增）
  - `app/src/main/java/com/robin/facedemo/di/AppContainer.kt`
  - `app/src/main/java/com/robin/facedemo/ui/main/MainActivity.kt`
  - `app/src/main/java/com/robin/facedemo/ui/settings/SettingsViewModel.kt`
  - `app/src/main/java/com/robin/facedemo/ui/settings/SettingsScreen.kt`
  - `app/src/test/java/com/robin/facedemo/domain/service/PrivacyLockManagerTest.kt`（新增）
- **验收标准**：
  1. 开启/关闭生物识别锁均需通过 `BiometricPrompt` 认证；无锁屏设备拦截并提示。
  2. 开启「防截屏保护」实时生效 `FLAG_SECURE`。
  3. `PrivacyLockManagerTest` 覆盖冷启动锁定、解锁、60s 内免重锁、≥ 60s 自动重锁。

---

## Phase 2：UI 页面集成与导航收口

### T5：人脸库双视图、人物详情页与隐私锁拦截集成（C1 UI + D3 锁定）
- **前置依赖**：`T1`、`T4`
- **目标**：升级 `FaceListViewModel` 与 `FaceLibraryScreen` 支持「按人分组 / 全部样本」双视图及生物识别锁定占位页；新增 `PersonDetailScreen` 并在 `FaceDemoNavHost` 注册二级路由 `library/person/{personId}`。
- **涉及文件**：
  - `app/src/main/java/com/robin/facedemo/ui/list/FaceListViewModel.kt`
  - `app/src/main/java/com/robin/facedemo/ui/list/FaceLibraryScreen.kt`
  - `app/src/main/java/com/robin/facedemo/ui/list/PersonDetailScreen.kt`（新增）
  - `app/src/main/java/com/robin/facedemo/ui/navigation/FaceDemoNavHost.kt`
- **验收标准**：
  1. 人脸库开启锁定时仅展示 Material 3 锁定占位页与「验证解锁」按钮，验证成功后即时显示内容。
  2. 默认「按人」视图展示封面图、姓名与样本数；单击进详情页可查看各样本质量分、设为封面、相册追加样本、重命名/合并、删除单样本或整人。
  3. 进入人物详情页时底部 `NavigationBar` 自动隐藏，返回后恢复。

### T6：实时识别页集成多角度建档、2 步活体防换脸与 Top-3 候选卡片（A3 + C2-1 + C1 Scan UI）
- **前置依赖**：`T1`、`T3`
- **目标**：将 `MultiAngleEnrollmentController` 与新版 `LivenessVerifier` 接入 `FaceScanViewModel` / `ScanScreen`，实现 3 步自动抓拍向导、起止帧防换脸校验与识别结果 Top-3 候选展开卡片。
- **涉及文件**：
  - `app/src/main/java/com/robin/facedemo/ui/scan/FaceScanViewModel.kt`
  - `app/src/main/java/com/robin/facedemo/ui/scan/ScanScreen.kt`
- **验收标准**：
  1. 相机页保留「快速录入」，新增「多角度建档」；建档引导层清晰展示当前目标姿态、进度与已采缩略图，支持跳过/重拍，完成后统一输入姓名保存并及时回收暂存 `Bitmap`。
  2. 活体模式展示 `步骤 1/2` 与 10 秒倒计时；起止帧身份不一致时阻断识别并给出明确错误提示；通过时复用已提取特征执行 1:N 检索无二次推理。
  3. 识别结果卡片支持折叠/展开 Top-3 候选人列表。

---

## Phase 3：全量验证、静态检查与真机视觉 QA

### T7：集成回归、构建门禁与真机 `mobile-mcp` 视觉验收
- **前置依赖**：`T2`、`T5`、`T6`
- **执行清单**：
  1. 运行 `./gradlew testDebugUnitTest`（全量 JVM 单测 100% 通过）。
  2. 运行 `./gradlew assembleDebug` 与 `./gradlew lintDebug`（零编译错误与严重 Lint Error）。
  3. 如连接真机，运行 `./gradlew connectedDebugAndroidTest`（含 `FaceDatabaseMigrationTest`）。
  4. 通过 `mobile-mcp` 安装 Debug APK 并启动应用，逐页截图审查以下核心界面：
     - 合照隐私打码视图（模糊 / 马赛克 / 贴纸）
     - 人脸库锁定页、按人分组页与人物详情页
     - 实时识别多角度建档引导层、2 步活体倒计时与 Top-3 卡片
     - 设置页「隐私与安全」卡片
  5. 检查 Material 3 Token、WCAG AA 对比度（≥ 4.5:1）、无文本截断或遮挡重叠；发现视觉问题即修即验，最后更新 `README.md` 版本特性说明。
