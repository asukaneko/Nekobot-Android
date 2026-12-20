# 恋叙 2.0.13 第 3 批（对齐恋叙 2.0.5，上游 `9890f29..117eb6f`）

## 基线和工作状态

- Nekbot 工作区：`D:\nekbot\development\main`，分支 `feat/lianxu-2.0.13`，HEAD = `1b8a3f0e4bbc4ae2944580ae24a095363204cc43`（第 2 批本地提交），`origin/main = 22ba6a23`（`git status -sb` = `[ahead 6]`）；第 2 批及更早提交历史未改动。
- 只读上游参考仓库：`D:\Lianxu\development\main`，范围 `9890f29..117eb6f`（恋叙 2.0.0 → 2.0.5，41 个上游提交）。本批以 base = 上游 `9890f29`、theirs = 上游 `117eb6f`、ours = 当前 HEAD 做三方文本合并。
- 本批改动**全部留在工作区，未 commit、未 push**：`git status --porcelain` 为 87 个 tracked 修改 + 17 个未跟踪代码/测试新增（4 个主代码、11 个 androidTest、2 个 JVM test）+ 本报告 `openspec/changes/lianxu-2.0.13-batch-three/tasks.md`，0 个删除；`git diff --shortstat HEAD` = `87 files changed, 5277 insertions(+), 835 deletions(-)`（不含未跟踪的新增文件）。
- `app/` 运行时业务代码 0 改动；`gradle/libs.versions.toml`、`lianxu/build.gradle.kts`、`app/build.gradle.kts` 0 改动（继续 OkHttp 4.12.0 / Ksoup 0.2.5 / Kotlin 2.2.21 / Compose BOM 2025.11.00 / compileSdk 36，无 Klead）。
- 跳过路径：`MainActivity.kt`（仅把唯一有效路由行手工合入 `LianxuActivity.kt`，未新增/恢复独立 `MainActivity`）；独立更新器文件 `LocalUpdates.kt`/`NewReleaseDialog.kt`/`UpdatesContent.kt`/`UpdatesPresentation.kt` 及其测试；`AndroidManifest.xml` 未改动；上游 `README.md`、`images/`、`RELEASE-NOTES-*.md`、`latest-release.json` 未同步。
- 未回退既有宿主成果：HostPrivacyGate/ReturnHomeButton/onReturnToHost、解锁后 `DisposableEffect` 绑定 `OnDemandBrowser`、`HostModelBridge`/`HostModelSync` 安全预设与 embedding、宿主镜像禁编辑/复制/删除/改 URL 保留密钥/禁入备份与恢复拒镜像、`InvalidSelections`/`liftLegacy` 豁免、`Channels` M1、五位 `Math.multiplyExact` 长整数字面量、BrowserRenderService/ArticleExtractor 隔离均保留。

## 本批同步内容

### 1. 模型目录（Model Catalog）与模型配置（2.0.0 → 2.0.5）

- 新增 `ModelCatalog.kt`：`ModelDirectoryEntry`、`ModelDirectoryClient`、`ModelCatalogStore`/`ModelCatalogCache`，只缓存目录白名单字段（apis、recommendedApi、efforts、context、output、type 等），不落原始响应/端点/密钥，带大小与输入边界校验。
- `ModelConfig.kt`：新增 `@Transient internal var catalogEntry: ModelDirectoryEntry?`、`withCatalog(entry)` 绑定（仅 `opencode-go` 且 `ProviderRequestMetadata.verifiedGoBase(baseUrl)`），不参与 equality/toString/copy/备份。
- `ModelVault.kt`：新增 `catalogSnapshot/bindCatalog/publishCatalog` 等目录绑定与发布方法，同时保留宿主 `isHostModel()` 防护（`liftLegacy` 豁免、`InvalidSelections`、`backup()` 排除宿主镜像与用途选择、`prepareRestore` 拒绝镜像、`backupPurposeIds`）。
- `ModelConfigState.kt`：新增 `catalogVersion`/`bindCatalog`/`catalogEntry`，调用 `bindCatalog(input.copy(embedding=true))` 处理向量用途，并在保存/删除/凭证读取保留宿主镜像拦截及 `HostModelSync.refresh/select`。
- `ModelConfigScreen.kt`：接入 `catalogRevision`、`customOpen`、`bindCatalog` 草稿绑定与目录选择 UI；保留 `hostHadSecure` 对 `FLAG_SECURE` 的只进不出保护、宿主行禁编辑/禁用重名复制、只读“来自 NekoBot”标签与用途选择。
- `ProviderCatalog.kt`、`ModelTokenPolicy.kt`、`ThinkingFields.kt`、`HttpsModelClient.kt`、`HttpsTextChatClient.kt`、`AnthropicWire.kt`、`ChatProtocol` 相关调用按 2.0.5 对齐（含 `ChatWireProtocol.staticOf` / 静态协议推导、思考字段、目录能力）。`BilibiliAdapter.kt` 与上游 2.0.5 字节一致，OkHttp 4.12.0 / Ksoup 0.2.5 下编译通过。
- 新增测试：`Batch2CatalogAndroidTest`、`CatalogCapabilitiesTest`；扩充 `ModelConfigUiTest` 等。

### 2. 向量分批、分页扫描、状态与手动补建（2.0.4）

- `MemoryVectorIndex.kt`：`embeddingBatches` 上限改为 `minOf(limits.items, 16)`；新增游标分页缓存扫描（`MemoryVectorStore.page`，每页 32 行、短锁）、查询缓存 `QueryEmbeddingCache`、索引状态 `status()`、手动补建 `planBackfill/executeBackfill`、超时/取消断连与测试钩子（`afterIndexBatch`/`afterCachePage`）、`searchScores`/`similarMemories` 新路径。
- `MemoryVectorStore.kt`：对应新增分页/读写辅助（`page`、`put/get/fingerprints/decodeVector` 等），仍为 SQLite 本地可重建缓存。
- 新增 `VectorBackfill.kt`：`VectorBackfillState`、`VectorBackfillCoordinator`、`VectorIndexStatus`、`vectorStorageLabel`/`vectorPercent` 等状态与互斥协调逻辑。
- `AppState.kt`：`importBackup` 的 `REPLACE` 分支在 `LianxuModule.roles.duringRestore` 前调用 `cancelAllVectorBackfills("备份已恢复，补建已停止")`；`deleteRole` 先 `cancelVectorBackfill(id, "")` 再 `LianxuModule.roles.deleteFriend(plan)`；新增 `openVectorModelConfig`/`modelsVectorReturnPending` 等返回导航状态。
- `LianxuActivity.kt`：`"models"` 路由 `initialTab` 合入 `if(vm.modelsVectorReturnPending) 1 else if(vm.voiceGuideNotice!=null) 2 else 0`；保留 `HostPrivacyGate`、`ReturnHomeButton`、`onReturnToHost`、解锁后 `OnDemandBrowser` 绑定与通知消费。
- 新增/更新测试：`MemoryVectorTest`（与生产 16 条分批、游标分页、补建一致，26 项）、`V204VectorBackfillAndroidTest`、`V204MemorySemanticUiTest`、`V203PurposeSelectionVisualTest`、`V203ReceiptUpdatedVisualTest`、`V204VisualTest`。

### 3. 输入框 Emoji / 表情包双标签与流式尾注

- 新增 `ChatTextField.kt`：Emoji 插入（光标/选区/组合输入关闭）、整体字素簇退格、超长拒绝不拆代理对、选区归一化。
- `ChatComposerBar.kt`、`ChatScreen.kt`、`SendSticker.kt`、`StickerWall.kt`、`ChatReceiptStrip.kt`、`ChatToolActivity.kt`、`OrderedChatReply.kt`、`ReplyDelivery.kt`、`ReceivedChatReply.kt`、`StructuredModelCall.kt`、`FollowupTail.kt` 等按 2.0.5 对齐，接入双标签 Emoji/表情包托盘与 `[[lx-followup:...]]` 流式尾注。
- 新增测试：`V204ExpressionTrayUiTest`、`V204FollowupStreamingAndroidTest`、`V204TextFieldAndSemanticOrderTest`；更新 `UnifiedReceiptStripTest`、`StickerIntegrationTest`、`ReceivedChatReplyAndroidTest`、`ChatReplyStreamingUiTest`、`CompleteBackupAndroidTest` 等。

### 4. 语音导演与连播兜底

- 新增 `VoiceFallback.kt`；`BreezeVoiceAccount.kt` 保留宿主 KTX `prefs.edit {}` 风格并加入 `director-*:$role` 清理条件；`BreezeVoiceSettings.kt`、`BreezeBlueSpeechProvider.kt`、`ChatVoiceDelivery.kt`、`BreezeVoiceConnectSheet` 等按上游 2.0.5 对齐，保留导演设置/语音连播逻辑。
- 覆盖测试：`V134VoiceAndComposerAndroidTest`（9 项，含手动停止/预注册批量/自然完成连播）、`BreezeVoiceEntryTest`（2 项）、`Batch2ScreenshotsTest.voiceDirectorSettingsLightAndDark`。

### 5. 主动联系、回复记账、日期证据与返回路径

- 主动联系与回复记账：`CompanionRepository.kt`、`CompanionModel.kt`、`CompanionContracts.kt`、`DailyContact.kt`、`ContactRhythmUi.kt`、`ProcessingRepository.kt`、`ProactiveMaterial.kt`、`ReplyDelivery.kt`、`FollowupTail.kt` 等按 2.0.5 对齐；`proactiveReferences` 只读且包含 core memories、contactSnapshot 快照一致性覆盖规则/历史话题/气氛变化。`ReplyAccountingAndroidTest` 在宿主裁剪版 6 项基础上同步 remind 断言并追加 2 项上游 proactive 测试（共 8 项）。
- 中文日期与证据边界：`time/TimeWordEngine.kt`、`ImmediateMemoryEvidence.kt`、`MemoryAssociationTest.kt`、`MemoryEvidenceRulesTest.kt`、`MemoryForgetting.kt`、`MemoryTimeline.kt`、`MemorySemanticDeduplicator.kt`、`MemoryRepairFeedback.kt`、`MemoryOperationFormat.kt`、`ToolArgumentDiagnosis.kt` 等按 2.0.5 对齐，覆盖日期证据不放大、裁剪时间词拒绝、`jsonNull` 时间字段处理。
- 返回路径：`AppState` 记录 `vectorModelReturnRole` / `vectorModelReturnMode` 等并在返回 `models` 后回到 `processing-role`；`LianxuActivity` `"models"` 初始 tab 由 `modelsVectorReturnPending` 决定；`V202NavigationReturnUiTest`、`V204VectorBackfillAndroidTest` 覆盖详情/语音设置/向量补建返回栈。
- 其他上游 2.0.5 对齐：`ChatImageRoute.kt` 辅助模型历史观察复用与历史图占位符（`ChatImagesAndroidTest` 改用 `AppMutationGate.dataEpoch()` 对齐生产门控）、`ChatReasoningPanel.kt`、`MemoryEngine.kt`、`MemoryBatchRepository.kt`、`MemoryExperience.kt`、`ResearchChatUi.kt`、`ResearchDelivery.kt`、`ResearchRuntime.kt`、`InnerWorldScreen.kt`、`ModelVaultCache.kt`、`HttpsModelClient.kt` 等。

### 6. 冲突处理与宿主关键适配

- 主代码 5 处冲突解决（`E:\tmp\Temp\opencode\lxp\resolve_b3_main.py`）：
  - `AppState.kt`：保留 `LianxuModule.roles.duringRestore` 包裹，在其前插入 `cancelAllVectorBackfills`；`deleteRole` 保留 `cancelVectorBackfill(id, "")` 后再 `LianxuModule.roles.deleteFriend(plan)`。
  - `BreezeVoiceAccount.kt`：保留宿主 KTX 风格清理并加入 `director-*` 键过滤。
  - `CompanionBackground.kt`：保留 `val vault` + `HostModelSync.refresh(store, vault)`，接入 `accessRef`/`credentialRef` 供上游失败报告使用。
  - `ModelConfigScreen.kt`：保留 `config.id.isHostModel()` 禁编辑守卫并加入 `customOpen=config.thinkingCustom.isNotBlank()`。
  - `ModelConfigState.kt`：保留 `bindCatalog(input.copy(embedding=true))` 逻辑，加宿主守卫 `if(busy || input.id.isHostModel() || config.id.isHostModel())return`。
- 测试冲突解决：
  - `UnifiedReceiptStripTest.kt`：按宿主约定使用 `androidx.compose.ui.test.junit4.createComposeRule`（移除 v2），并加入 `androidx.compose.ui.unit.Density`。
  - `ReplyAccountingAndroidTest.kt`：保留宿主裁剪版 6 项测试，更新 `remind` 断言（`learning.any{it.id==first.id}`），追加上游 2.0.5 的 `proactiveReferencesAreReadOnlyAndIncludeCoreMemories`、`proactiveSnapshotConsistencyTracksRulesHistoryTopicsAndAtmosphere`，共 8 项。
  - `MemoryVectorTest.kt`：以上游 2.0.5 版本为底，移除依赖宿主不存在的 `TextTlsMock` 的 loopback TLS 测试，保留宿主 `upgrading21RetiresBothHistoryTablesAndPreservesCurrentData`（版本断言更新为宿主 v28）与 `upgrading22DropsOnlyRebuildableVectorRows`（带 sticker 表 drop），共 26 项，覆盖 16 分批、分页、补建、撤销/删除/超时。
  - `ChatImagesAndroidTest.kt`、`CompanionPipelineAndroidTest.kt`：冲突处取宿主裁剪版（保留既有合成 client/裁剪测试）；随后修复 `ChatImagesAndroidTest` 测试路由 epoch 为 `AppMutationGate.dataEpoch()`（原先 `epoch()` 在提交后递增导致测试 `SOURCE_CHANGED` 误报）。
  - `ChatImagesAndroidTest` 与 `CompanionPipelineAndroidTest` 共 4 项均通过。
- 新增上游测试 13 个：11 个 androidTest（`Batch2CatalogAndroidTest`、`Batch2ScreenshotsTest`、`Batch2TopSlotUiTest`、`V202NavigationReturnUiTest`、`V203PurposeSelectionVisualTest`、`V203ReceiptUpdatedVisualTest`、`V204ExpressionTrayUiTest`、`V204FollowupStreamingAndroidTest`、`V204MemorySemanticUiTest`、`V204VectorBackfillAndroidTest`、`V204VisualTest`）与 2 个 JVM（`CatalogCapabilitiesTest`、`V204TextFieldAndSemanticOrderTest`）；全部把 `MainActivity` 改为 `LianxuActivity`，把 `junit4.v2.createComposeRule/createAndroidComposeRule` 改为宿主常规 compose rule。
- 宿主工具链修复：`MemoryTools.kt` 之前第 2 批的 `isRecordCall` 局部布尔在新 2.0.5 代码下仍触发宿主 AGP 8.10.1 + Kotlin 2.2.21 debug dex 的 ART `VerifyError`（`runLoop` 偏移 `0x12E04`：`register v295 has type Reference: java.lang.Object but expected Boolean`，`boxBoolean(v295)`）。本批将记录结果处理提取为 `runLoop` 外部的小函数 `applyRecordOutcome(callName, output, messages, failedRecords)`，语义不变（成功 resolve+clear、失败记录 `messages.size`），避免大方法内布尔溢出槽与对象寄存器冲突；修复后触发崩溃的 `V204FollowupStreamingAndroidTest` 及 G3 全组通过。
- 既有宿主修复保留：`BilibiliAdapter.kt` 与上游 2.0.5 一致且编译通过；`ArticleExtractor` 与 `BrowserRenderService` 未改动；`LocalActivity` 0 处；`MemoryTools.applyRecordOutcome` 替代旧 `isRecordCall` 并保持 `CompanionRecord` 记账语义。

## 宿主守恒核对

- **M2 宿主模型镜像**：`HostModelBridge.kt` 未改动（`HostModelSync` 保留）；`HostModelSync.refresh(store, vault)` 保留在 `CompanionBackground.kt`（后台 Worker）与 `ModelConfigState.kt` reload；`ModelConfigState.kt` 保留凭证/密钥宿主空返回与保存/删除宿主拦截（L108/L115/L159/L236）；`ModelConfigScreen.kt` 保留 `hostHadSecure`、宿主行禁编辑/禁用复制、只读“来自 NekoBot”标签与用途选择（L200-210、L274、L664-688）；`PurposeSelection.kt`/`PurposeOptions.kt` 保留宿主镜像筛选与 `purposeLabel()`（`来自 NekoBot`）；`ModelVault.kt` 保留 `isHostModel()`（5 处）、`InvalidSelections`（3 处）、`liftLegacy` 宿主豁免（1 处）、备份排除宿主镜像/用途选择、恢复拒绝镜像。
- **M1 私密通知与通道**：`CompanionBackground.kt` 保留 `lianxu_companion_messages_v2`、`ROLE`/`MESSAGE`/`TAG`、`LianxuActivity.createIntent`；`ChatRequestService.kt` 保留 `lianxu_chat_active_requests`、`VISIBILITY_PRIVATE`、`LianxuActivity` PendingIntent（本批仅增加上游 `promoted()`/`attach()` 辅助）；`VISIBILITY_PUBLIC` 在主代码 0 处；未删除宿主 `companion_messages` 通道；`LianxuActivity` 解锁后消费通知逻辑保留。
- **角色/备份/deep link**：`AppState.importBackup` 保留 `LianxuModule.roles.duringRestore` 且新增备份恢复前取消向量补建；`deleteRole` 先取消向量补建再调用 `LianxuModule.roles.deleteFriend`；`LianxuActivity.kt` 保留 `HostPrivacyGate`、`ReturnHomeButton`、`onReturnToHost`、`OnDemandBrowser` 生命周期绑定，并新增 `modelsVectorReturnPending` 路由；独立更新器代码未引入。

## 验证结果（本机真实执行）

| 验证项 | 真实结果 | 耗时 |
| --- | --- | --- |
| `git status -sb` / `git diff --check` | 分支 `feat/lianxu-2.0.13...origin/main [ahead 6]`；87 tracked 修改 + 17 未跟踪新增、0 删除；`app/` 0 改动；`gradle/libs.versions.toml`、`lianxu/build.gradle.kts`、`app/build.gradle.kts` 0 改动；`git diff --check` 退出 0；仅 3 个宿主已有文件末尾双换行（HEAD 即如此，未额外引入 whitespace） | - |
| 静态红线 | `VISIBILITY_PUBLIC` 主代码 0 处；`LocalActivity` 主代码 0 处；`Klead`/`prof18` 0 处；`Math.multiplyExact` 共 5 处（3 行：`BackupArchive.kt` 2 处、`BackupRepository.kt` 3 处）均使用 `Long`/长整数字面量（`2L`/`4L`/`4096L` 或 `Long` 查询结果）；`CookieManager`/`ServiceWorkerController` 仅位于 `BrowserRenderService.kt`；主代码 `MainActivity` 0 处（测试仅 1 处注释）；测试 `junit4.v2` 引用 0 处 | - |
| 最终合并构建与单测/lint | `:app:assembleDebug :app:compileDebugAndroidTestKotlin :lianxu:compileDebugAndroidTestKotlin :lianxu:testDebugUnitTest :lianxu:lintDebug` 全部 `BUILD SUCCESSFUL`；`:lianxu:testDebugUnitTest` **122 个测试类、898/898 通过**（0 失败/错误/跳过，较第 2 批 120 类/860 项增加 2 类 38 项）；`:lianxu:lintDebug` **0 errors、31 warnings、1 hint**（第 2 批为 0 errors、26 warnings、1 hint，无 Error） | 5m 50s |
| 设备定向组 G12（模型目录/配置/宿主镜像 + 向量分批与可视化） | 12 个类、**86/86 通过**：`Batch2CatalogAndroidTest` 2、`ModelConfigTest` 7、`ModelConfigUiTest` 23、`HostModelConfigUiTest` 3、`HostModelBackupAndroidTest` 3、`ModelConfigDuplicateUiTest` 5、`MemoryVectorTest` 26、`V204VectorBackfillAndroidTest` 6、`V204MemorySemanticUiTest` 5、`V203PurposeSelectionVisualTest` 2、`V203ReceiptUpdatedVisualTest` 1、`V204VisualTest` 3 | 3m 26s |
| 设备定向组 G3（Emoji/表情包双标签、流式尾注、导航返回、顶部槽、截图、收据条） | 6 个类、**21/21 通过**：`V204ExpressionTrayUiTest` 2、`V204FollowupStreamingAndroidTest` 1、`V202NavigationReturnUiTest` 2、`Batch2TopSlotUiTest` 3、`Batch2ScreenshotsTest` 4、`UnifiedReceiptStripTest` 9（修复前首次运行暴露 `MemoryTools.runLoop` ART VerifyError；提取 `applyRecordOutcome` 后单项 51s 通过，整组复跑 21/21 通过） | 46s（整组复跑） |
| 设备定向组 G4（主动联系对齐、语音导演/连播、中文日期/证据） | 6 个类、**46/46 通过**：`ReplyAccountingAndroidTest` 8、`ContactScheduleAndroidTest` 22、`ContactRhythmUiTest` 1、`MemoryAssociationTest` 4、`BreezeVoiceEntryTest` 2、`V134VoiceAndComposerAndroidTest` 9 | 51s |
| 设备定向组 G5（本批改动相关历史回归） | 5 个类、**111/111 通过**：`ChatReplyStreamingUiTest` 14、`CompleteBackupAndroidTest` 30、`ReceivedChatReplyAndroidTest` 8、`ResearchJourneyTest` 10、`StickerIntegrationTest` 49 | 3m 44s |
| 设备定向组 G6（图片路由/伴随流水线宿主裁剪回归） | 2 个类、**4/4 通过**：`ChatImagesAndroidTest` 2、`CompanionPipelineAndroidTest` 2（先将 `ChatImagesAndroidTest` 路由构造 epoch 从 `epoch()` 改为 `dataEpoch()` 后全过） | 16s |
| 设备测试合计 | **31 个类、268/268 项全部通过**，0 失败/跳过；模拟器 `lianxu-test35`（API 35 x86_64，SwiftShader，`-window` 隐藏，显式 `-memory 2048`） | 各组累计约 9m 03s |
| 模拟器收尾 | 启动 `lianxu-test35`（`-no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot-save -memory 2048`）；`wm size` = Physical 1080x2400、`wm density` = Physical 420、三项动画 scale = 0；`adb emu kill` 返回 OK；最终 `adb devices` 为空、无 emulator/qemu 进程 | - |

> 设备验证过程说明：G3 第一次运行在 `V204FollowupStreamingAndroidTest` 触发 ART `VerifyError`（`MemoryTools.runLoop` 的 `0x12E04` 布尔/对象寄存器类型冲突），进程崩溃导致同批未跑完；定位 dex 后改为 `applyRecordOutcome` 外部函数，单项复跑通过（51s），G3 整组 21/21 复跑通过（46s）。G6 首次运行 `ChatImagesAndroidTest.auxiliaryRouteReusesHistoricalObservationAndChatNeverGetsPixels` 报 `SOURCE_CHANGED`，核对为宿主旧测试使用 `AppMutationGate.epoch()` 而生产门控比较 `dataEpoch()`，仅修改测试构造参数为 `dataEpoch()` 后 4/4 通过。G12 在 `MemoryTools` 修复前已 86/86 通过，修复后又在最终源码上整体复跑 86/86 通过（3m 26s）。

## 未覆盖边界与需主策划注意的点

1. 本批改动**未 commit、未 push**；HEAD 仍为第 2 批本地提交 `1b8a3f0e4bbc4ae2944580ae24a095363204cc43`，第 2 批提交历史未改。
2. 未运行 `:app:testDebugUnitTest`（本批 `:app` 0 改动）；公网真实模型/供应商/更新器未实测（更新器按约定跳过）；API 26–28 真机/模拟器未跑。
3. 设备侧仅执行上述 31 个定向类（268 项），其余 androidTest 仅通过编译检查，未在 API 35 重新全量执行；新增 13 个上游测试与全部被改测试类均已纳入对应定向组。
4. 按宿主既有裁剪策略保留 `ChatImagesAndroidTest`、`CompanionPipelineAndroidTest`、`ReplyAccountingAndroidTest` 宿主版本；`MemoryVectorTest` 移除上游依赖 `TextTlsMock` 的 loopback TLS 用例（宿主无该类），以 JVM `MemoryVectorIndexTest` 的 fake `HttpsURLConnection` 覆盖 embedding HTTP 基本行为；`MemoryVectorTest` 的宿主 v21 迁移断言更新为 v28。
5. `MemoryTools.applyRecordOutcome` 是宿主 AGP 8.10.1 + Kotlin 2.2.21 debug dex 的 ART 验证器 workaround（替代第 2 批 `isRecordCall` 写法），业务语义不变；若未来升级 AGP/Kotlin 工具链可评估回退成上游原写法。`lintDebug` 的 31 warnings/1 hint 全部为 Warning/Hint，无 Error；其中新增 5 条 Warning 来自本批同步文件（类型为 AnnotateVersionCheck/UseKtx 等既有规则）。
6. `BilibiliAdapter.kt` 本批与上游 2.0.5 字节一致，已通过双模块编译；`ArticleExtractor`、`BrowserRenderService`、`HostModelBridge.kt`、`AndroidManifest.xml` 与 `gradle/libs.versions.toml`/`lianxu/build.gradle.kts` 未改动。

## 本批改动文件清单（相对 HEAD = `1b8a3f0e`，含未跟踪文件）

### 修改（87）

- `lianxu/src/androidTest/java/app/lianxu/independent/ChatImagesAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ChatReplyStreamingUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/CompanionPipelineAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/CompleteBackupAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ContactScheduleAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryAssociationTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryVectorTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ModelConfigUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ReceivedChatReplyAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ReplyAccountingAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ResearchJourneyTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/StickerIntegrationTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/UnifiedReceiptStripTest.kt`
- `lianxu/src/main/java/app/lianxu/independent/AnthropicWire.kt`
- `lianxu/src/main/java/app/lianxu/independent/AppState.kt`
- `lianxu/src/main/java/app/lianxu/independent/BilibiliAdapter.kt`
- `lianxu/src/main/java/app/lianxu/independent/BreezeBlueSpeechProvider.kt`
- `lianxu/src/main/java/app/lianxu/independent/BreezeVoiceAccount.kt`
- `lianxu/src/main/java/app/lianxu/independent/BreezeVoiceSettings.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatComposerBar.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatImageRoute.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatReasoningPanel.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatReceiptStrip.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatRequestService.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatToolActivity.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatVoiceDelivery.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionBackground.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionContracts.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionModel.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/ContactRhythmUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/ConversationRunner.kt`
- `lianxu/src/main/java/app/lianxu/independent/DailyContact.kt`
- `lianxu/src/main/java/app/lianxu/independent/FollowupTail.kt`
- `lianxu/src/main/java/app/lianxu/independent/HttpsModelClient.kt`
- `lianxu/src/main/java/app/lianxu/independent/HttpsTextChatClient.kt`
- `lianxu/src/main/java/app/lianxu/independent/ImmediateMemoryEvidence.kt`
- `lianxu/src/main/java/app/lianxu/independent/InnerWorldScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/LianxuActivity.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryBatchRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryEngine.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryExperience.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryForgetting.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryOperationFormat.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryRepairFeedback.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemorySemanticDeduplicator.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryTimeline.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryTools.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryVectorIndex.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryVectorStore.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelConfig.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelConfigScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelConfigState.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelTokenPolicy.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelVault.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelVaultCache.kt`
- `lianxu/src/main/java/app/lianxu/independent/OrderedChatReply.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProactiveMaterial.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProcessingData.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProcessingRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProviderCatalog.kt`
- `lianxu/src/main/java/app/lianxu/independent/PurposeSelection.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReceivedChatReply.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyDelivery.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchChatUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchDelivery.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchRuntime.kt`
- `lianxu/src/main/java/app/lianxu/independent/SendSticker.kt`
- `lianxu/src/main/java/app/lianxu/independent/StickerWall.kt`
- `lianxu/src/main/java/app/lianxu/independent/StructuredModelCall.kt`
- `lianxu/src/main/java/app/lianxu/independent/ThinkingFields.kt`
- `lianxu/src/main/java/app/lianxu/independent/ToolArgumentDiagnosis.kt`
- `lianxu/src/main/java/app/lianxu/independent/time/TimeWordEngine.kt`
- `lianxu/src/test/java/app/lianxu/independent/AnthropicWireTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ContactProtocolTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/DailyContactTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/HttpsModelClientTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ImmediateMemoryEvidenceTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/MemoryEvidenceRulesTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/OrderedChatReplyTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ReplyDeliveryTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResponsesWireTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/SendStickerTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/V136TimeDividerAndQuoteStickerTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/V138VoiceHistoryNoteTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/V140ReceiptAndMemoryPolishTest.kt`

### 新增（17 个代码/测试文件 + 本报告 `tasks.md`）

- `lianxu/src/androidTest/java/app/lianxu/independent/Batch2CatalogAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/Batch2ScreenshotsTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/Batch2TopSlotUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/V202NavigationReturnUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/V203PurposeSelectionVisualTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/V203ReceiptUpdatedVisualTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/V204ExpressionTrayUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/V204FollowupStreamingAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/V204MemorySemanticUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/V204VectorBackfillAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/V204VisualTest.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatTextField.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelCatalog.kt`
- `lianxu/src/main/java/app/lianxu/independent/VectorBackfill.kt`
- `lianxu/src/main/java/app/lianxu/independent/VoiceFallback.kt`
- `lianxu/src/test/java/app/lianxu/independent/CatalogCapabilitiesTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/V204TextFieldAndSemanticOrderTest.kt`
- `openspec/changes/lianxu-2.0.13-batch-three/`
- `openspec/changes/lianxu-2.0.13-batch-three/tasks.md`
