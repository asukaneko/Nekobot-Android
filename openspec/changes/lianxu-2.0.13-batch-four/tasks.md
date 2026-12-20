# 恋叙 2.0.13 第 4 批（终局收官，对齐恋叙 2.0.14，上游 `117eb6f..d7803d5`）

## 基线与工作状态

- 第 3 批本地提交已完成：`1e32033d1ed29fb3f406d5ac285b7e69ffa39359`，标题 `feat(lianxu): 同步恋叙 2.0.13 第三批（对齐恋叙 2.0.5：模型目录缓存、语音导演、向量分页与双标签表情）`；提交后工作区干净，未 push。
- 本批基线：分支 `feat/lianxu-2.0.13`，HEAD = `1e32033d`（`git status -sb` = `[ahead 7]`，`origin/main = 22ba6a23`）。上游只读仓库 `D:\Lianxu\development\main`，本批最终同步范围 `117eb6f..d7803d5`：恋叙 2.0.6–2.0.13（`9d677b2`）**加上 2.0.14 核心业务提交 `b7e3818`（合并提交 `d7803d5`，PR #50）**。采用三方合并：base = 上游 `117eb6f`/`9d677b2`、theirs = 上游目标树、ours = 当前工作区。
- 明确排除 2.0.14 独立版发版提交 `b675e61` / `18766b4` / `5f68547`：不引入 `app/build.gradle.kts` 版本号/`BilibiliAdapter.kt` UA 2.0.14/`latest-release.json`/更新器文件。
- 第 4 批改动**全部留在工作区，未 commit、未 push**：`git status --porcelain` = 69 个 tracked 修改 + 21 个未跟踪代码/测试文件 + 本报告 `tasks.md`（未跟踪目录 `openspec/changes/lianxu-2.0.13-batch-four/`）。含终局 P0-1/P0-2 修复文件：`ResearchRuntime.kt`、`ResearchTasks.kt`、`BackupRepository.kt`、`RoleArchiveRepository.kt`、`BrowserRenderService.kt`、`LianxuModule.kt`、`app/src/main/kotlin/com/nekobot/app/NekobotApp.kt`，以及新增测试 `ResearchDeletionIsolationAndroidTest.kt`、`NekobotWebProcessIsolationTest.kt`。`git diff --shortstat HEAD` = `69 files changed, 4376 insertions(+), 1072 deletions(-)`（不含未跟踪新增）。
- `:app` 运行时仅 `app/src/main/kotlin/com/nekobot/app/NekobotApp.kt` 在 `super.onCreate()` 后新增 1 行隔离守卫 `if (app.lianxu.independent.LianxuModule.isIsolatedWebProcess(this)) return`；另新增宿主隔离测试 `app/src/androidTest/kotlin/com/nekobot/app/NekobotWebProcessIsolationTest.kt`。`gradle/libs.versions.toml`、`lianxu/build.gradle.kts`、`app/build.gradle.kts`、`AndroidManifest.xml` 0 改动（继续 OkHttp 4.12.0 / Ksoup 0.2.5 / Kotlin 2.2.21 / Compose BOM 2025.11.00 / compileSdk 36，无 Klead）。
- 独立更新器**彻底跳过**：未引入 `LocalUpdates.kt`、`UpdatesPresentation.kt`、`ReleaseManifest.kt`、`ReleaseCheck.kt`、`LocalUpdateNotice.kt`、`UpdatesContent.kt`、`NewReleaseDialog.kt`、`latest-release.json`；`SettingsDirectory.kt`/`LianxuActivity.kt` 无检查更新入口、无更新弹窗、无 `settings-updates` 路由；`AndroidManifest.xml` 未改。
- 宿主上游 `MainActivity.kt` 仅作路由参考未同步；2.0.6–2.0.14 全部有效路由改动（`processing-role`→`MemoryHubScreen`、`settings-memory-hub`→`MemoryRoleDirectoryScreen`、详情页「内心世界」文案与「记忆与向量」入口等）已手工合入 `LianxuActivity.kt`，并保留 `HostPrivacyGate`、`ReturnHomeButton`、`onReturnToHost`、解锁后 `DisposableEffect` 绑定 `OnDemandBrowser`、通知消费逻辑。

## 本批同步内容

### 1. 3D 离线记忆星图（v2.0.6）

- 新增 `MemoryStarMap.kt`（与上游 9d677b2/d7803d5 逐字一致）：离线星图算法、向量相似连线、分页、签名/缓存、星图加载结果类型、相位/静态动效配置，不发起任何网络/Embedding 请求。
- 新增 `MemoryStarMapScreen.kt`（与上游逐字一致）：离线无框写实深空 3D 星图、聚星加载观测仪、深空星芒详情、星域目录、换册/翻页/取消飞行、触控拖拽/点击，保留 `rememberUpdatedState` 修复（L1104-1116、L2598-2599）。
- `AppState.kt` 合并星图状态与缓存：`_starMapState`/`starMapState`、`starMapCache`、`refreshStarMap`/`buildStarMap` 签名校验与缓存失效、`invalidateStarMap(id)`/`invalidateAllStarMaps()`；`importBackup` REPLACE 与 `deleteRole` 接入失效；保留宿主 `LianxuModule.roles.duringRestore/sync/deleteFriend` 与 `HostModelSync`；星图 `when` 补 `else->Unit` 适配 Kotlin 2.2.21 穷尽检查。
- 测试：新增 `MemoryStarMapTest`（JVM）、`V206MemoryStarMapAndroidTest`（11 项设备端，全部通过）。

### 2. 独立「记忆与向量」一级模块与设置/角色入口（v2.0.8–2.0.10）

- `MemoryExperience.kt` 与上游一致：`MemoryHubScreen`/`MemoryHubTabs`/`MemoryExperience` 及 **2.0.12 急救拆分的 4 个 `private @Composable` 子面板**（`MemoryDetailPanel`、`MemoryCandidatesPanel`、`MemorySimilarPanel`、`MemoryBrowsePanel`）全部保留，未重新内联；`MemoryManageScreen`、`VectorBackfillPage`、`MemoryV2Editor` 等同步。
- `SettingsDirectory.kt`：新增设置页「记忆与向量」入口（`settings-memory-hub`，显示角色数）与独立角色选择页 `MemoryRoleDirectoryScreen`；无更新器行/`UpdatesScreen`。
- `ProcessEvidence.kt`：页面白名单加入 `settings-memory-hub`；保持无 `settings-updates`。
- `LianxuActivity.kt`：`processing-role` 单独路由到 `MemoryHubScreen(vm, role)`；`settings-memory-hub` 路由到 `MemoryRoleDirectoryScreen(vm)`；详情页「内心世界 / 心情日记与跨日学习」与「记忆与向量 / 回忆列表、记忆星图与本地向量库」入口（`role-memory-open`）。
- `MemoryUiPresentation.kt`、`MemoryTimeline.kt`、`InnerWorldScreen.kt`：暖灰时间线排序修复、素雅待确认页、独立记忆/内心世界分离后的展示对齐。

### 3. 聊天工具栏「辅助看图」与圆角暖棕发送胶囊（v2.0.10）

- `ChatQuickSwitches.kt`、`ChatComposerBar.kt`、`ChatScreen.kt`、`ChatToolPanel.kt`：顶部快捷开关/工具面板增加「辅助看图」开关（无模型时提示配置并返回同一聊天、保存状态）、输入区发送按钮改为圆角暖棕胶囊并在无内容时隐藏。
- 测试：补回 `ChatQuickSwitchesUiTest`（11 项）、`ChatInputSizingUiTest`（3 项）全部通过；JVM `ChatQuickSwitchesTest` 通过。

### 4. 模型配置无框编辑改版、改 URL 保留同商密钥与 2.0.14 精简（v2.0.11 / v2.0.14）

- `ModelPageUi.kt`、`ModelInputValues.kt`、`ModelKeyDraft.kt`、`ModelConfigScreen.kt`、`ModelConfigState.kt`：模型编辑页去框改版、外置服务地址/思考方式、自定义两栏思考模板（`keyRetainAllowed`/`allowSavedKey`）；改 URL 保持同商密钥，切商重置，`A→B→A` 不复活已清除密钥。
- 2.0.14 精简：`ModelTokenPolicy.DEFAULT_CONTEXT` 与推荐上限封顶 `262_144`（262144，手输仍可 4096..2_000_000，既有保存大窗口不变）；`ModelConfigScreen` 拆出 `ModelOverviewPanel` / `ThinkingConfigCard` / `BudgetAdvancedPanel` 子面板并保留；`ModelCatalog.kt`/`ModelConfig.kt`/`ModelTokenPolicy.kt` 按 `b7e3818` 对齐。
- **M2 宿主守卫全保留并迁入新拆分子面板**：`ModelConfigScreen.edit` 对 `isHostModel()` 直接返回；`hostHadSecure` 原样保留（`onDispose` 仅在非宿主安全标志时清 `FLAG_SECURE`）；`ModelOverviewPanel` 聊天/向量列表保留 `state.hostPurposes` 过滤、宿主向量行点击只调用 `state.selectPurpose(ModelPurpose.EMBEDDING, id)` 而禁编辑、宿主行只读“来自 NekoBot”标签（`ChatModelServiceRow`/`ModelServiceRow`）；`ModelConfigState.credential/savedKey` 宿主返回空、`saveConfig` 宿主拦截、`delete` 拒绝宿主；`ModelVault` 保留 `liftLegacy` 豁免/`InvalidSelections`/备份排除宿主镜像/恢复拒镜像；`DuplicateModelName.kt` 未改动。
- 测试：`ModelConfigUiTest`（2.0.14 更新）、`ModelConfigDuplicateUiTest`、`HostModelConfigUiTest`、`HostModelBackupAndroidTest` 全部通过；`ProviderSelectionIncrementUiTest` 5/5、JVM `ModelTokenPolicyTest` 12/12、`CatalogCapabilitiesTest` 通过。

### 5. 记忆写入校验、同轮搜索思考合并、历史整理胶囊与 Emoji 全量（v2.0.7–2.0.13）

- `MemoryTools.kt`：`isMemoryParameterErrorWrite` 重试过滤范围扩大（`invalid_arguments/FORMAT/EVIDENCE/USER_EVIDENCE/DATE_EVIDENCE/UNKNOWN_TARGET` 且含 `problems` 或 `DATE_EVIDENCE` 的 `detail`），同时保留第 3 批 `applyRecordOutcome` 宿主 D8 workaround。
- `ChatReasoningPanel.kt`、`ChatScreen.kt`、`ChatReceiptStrip.kt`、`OrderedChatReply.kt`、`ChatTimeline.kt`：同轮联网搜索合并思考卡片、历史记忆整理胶囊在原锚点消息删除后不黏底、流式/收据呈现对齐；`ResearchThinkingConsolidationTest` 与 `V206ResearchThinkingUiTest`（2 项）通过。
- `StickerWall.kt` 等：571 枚全量 Emoji 目录（8 个分类：首栏「全部」+ 情绪/亲密/日常/手势/萌宠/美食/符号，首 24 枚精选原样开头）；`StickerEmojiCatalogTest`、`V204ExpressionTrayUiTest`（含 2.0.14 横向滑动）通过。

### 6. 2.0.14 核心业务 (`b7e3818`) 增量同步

- **单边删消息所见即所得 + 孤立助手 + 小窗口容量**：`ChatLedger.kt`（`completedWithOrphans` 按行校验 `ms.deleted=1`、`RETIRED_CUTOFF`、`Context.orphanAssistantIds`）、`ProcessingRepository.kt`（`validSourceOnly` 证据侧校验）、`SourceChanges.kt`（删整轮 `INSERT OR IGNORE` 继承 `memory_retired` `source_version+1`）、`RoleArchiveRepository.kt`（合并上游改动并保留宿主 `ResearchRuntime.cancelRole`/`ResearchDepot.clearRole`/`TheaterRepository.clear`/`ChatUnread.markRestored`）、`CompanionPrompt.kt` 与 `ConversationRunner.kt`（物理超限仅本地请求副本裁剪最早孤立助手，不改原账本与校验戳）；配套 `SingleSideDeletionWireTest`、`OrphanAssistantHistoryTest` 新增 JVM 测试通过。
- **纯静默写防重复回复与工具前文清零**：`MemoryTools.kt`（`hopShown: suspend () -> Boolean`）、`ConversationRunner.kt`（`toolRunner()` 在 `Dispatchers.Main.immediate` 同段原子判定，早停/立刻 `nextResponse()`；`absorbBefore` 与 `sameHopAbsorbId`）、`ReplyDelivery.kt`；保留宿主 `applyRecordOutcome` 外部函数（AGP 8.10.1 + Kotlin 2.2.21 debug dex ART VerifyError workaround）；`ReplyDeliveryTest` 更新并通过。
- **模型配置页精简**：`ModelTokenPolicy.kt`/`ModelCatalog.kt`/`ModelConfig.kt` + `ModelConfigScreen.kt` 三个新子面板（`ModelOverviewPanel`/`ThinkingConfigCard`/`BudgetAdvancedPanel`）全部同步；M2 宿主守卫与 `ModelOverviewPanel` 宿主过滤/选择行为迁入保留。
- **聊天表情面板左右滑动**：`StickerWall.kt` 的 `ChatExpressionTray` 改为 2 页 `HorizontalPager`（Emoji/表情包左右滑，同步底部标签与持久化）；`V204ExpressionTrayUiTest` 新增 `horizontalSwipesSyncHighlightActionAreaAndPrefsAndCategoryRowStillScrolls` 通过。
- **2.0.14 测试 12 个文件**：新增/更新的 JVM 测试 `SingleSideDeletionWireTest`、`OrphanAssistantHistoryTest`、`ReplyDeliveryTest`、`ModelTokenPolicyTest`（宿主原缺失，已从上游补回）、`CatalogCapabilitiesTest`；Android 测试 `ChatDeletionAndroidTest`、`StickerIntegrationTest`、`ChatReplyStreamingUiTest`、`JointReplyAndroidTest`（宿主原缺失，已从上游补回，落库断言为 `["安排好了。", ""]`）、`ModelConfigUiTest`、`V204ExpressionTrayUiTest`、`Batch2ScreenshotsTest`（统一适配 `LianxuActivity` 与常规 compose rule）全部纳入并通过。

## 宿主守恒核对

- **M2**：`HostModelBridge.kt`、`DuplicateModelName.kt` 未改动；`ModelConfigScreen.kt` 仍有 `edit` 的 `isHostModel()` 守卫（L168）、`hostHadSecure`（L201-211）、`ModelOverviewPanel` 中 `hostPurposes` 过滤（L657/L683）与宿主向量行只读选择（L687）、宿主行「来自 NekoBot」标签（L1226-1250）；`ModelConfigState.kt` 仍有 `credential` 宿主空返回（L108）、`savedKey` 宿主空返回（L115）、`saveConfig` 宿主拦截（L159）、`delete` 宿主拦截（L236）、`HostModelSync.refresh/select`；`ModelVault.kt` 仍保留 `liftLegacy` 宿主豁免/`InvalidSelections`/备份与恢复宿主过滤；`PurposeSelection.kt`/`PurposeOptions.kt` 保持宿主要求与只读标签。`HostModelConfigUiTest` 3/3、`HostModelBackupAndroidTest` 3/3、`ModelConfigUiTest`、`ModelConfigDuplicateUiTest` 5/5 实测通过。
- **M1**：`MessageNotifications.kt`/`ChatReplyNotifications.kt`/`ChatRequestService.kt`/`CompanionBackground.kt` 自第 3 批后未再改动；保留 `lianxu_companion_messages_v2`、`lianxu_chat_active_requests`、`VISIBILITY_PRIVATE`、`LianxuActivity` Intent/PendingIntent、解锁后通知消费，不删宿主 `companion_messages`；主代码 `VISIBILITY_PUBLIC` = 0。
- **M3 / 隔离 / 工具链**：`ArticleExtractor`、`BrowserRenderService.kt`、`AndroidManifest.xml`、`HostModelBridge.kt` 本批 0 改动；`BrowserRenderService` Release DEX 类完整保留；`LocalActivity` 主代码 0 处；`Klead`/`prof18` 0 处；5 处 `Math.multiplyExact` 全为 `(JJ)J`（`(JI)J` 0 处）；`MemoryTools.applyRecordOutcome` 保留；`:app` 0 改动、依赖 0 变动。

## 终局逐文件对齐核验（上游 `98e5fa6..d7803d5` 全部生产文件）

- 口径：只读上游仓库 `app/src/main` 在 `98e5fa6..d7803d5`（全四批，恋叙 1.0.8 → 2.0.14，含 `b7e3818`）范围内的全部 A/M/D 生产文件，共 **255** 个；本批范围 `117eb6f..d7803d5` 生产文件涵盖 2.0.6–2.0.13 与 2.0.14（`b7e3818` 14 个生产文件全部同步，release 提交跳过）。
- 统计（0 遗漏）：**逐字一致 194**；**已审宿主/工具链适配差异 49**；**故意剥离独立版更新器 7**；**上游已删除且宿主不保留 5**；合计 255。
- 说明：49 个差异均为第 1–4 批已审宿主适配（`LocalActivity`→`hostActivity()`、`MainActivity`→`LianxuActivity`、宿主通道/WorkManager 名、`:lianxu_web` 隔离、OkHttp 4.12 body 判空、Klead→ArticleExtractor、M2/M3 守卫、KA 临时文件前缀、前批文案/去尾空行）或工具链适配（`AppState` `when` `else->Unit`、`MemoryTools.applyRecordOutcome`）；2.0.14 新改的 `ChatLedger`/`CompanionPrompt`/`CompanionRepository`/`ConversationRunner`/`ModelCatalog`/`ModelConfig`/`ModelTokenPolicy`/`ProcessingRepository`/`ReplyDelivery`/`SourceChanges`/`StickerWall` 均与 `d7803d5` 逐字一致；`ModelConfigScreen`/`RoleArchiveRepository`/`MemoryTools` 保留已审宿主适配，未发现遗漏未同步的上游生产改动。

### 逐字一致（194）

- `lianxu/src/main/assets/default-avatars/boy_01.webp`
- `lianxu/src/main/assets/default-avatars/boy_02.webp`
- `lianxu/src/main/assets/default-avatars/boy_03.webp`
- `lianxu/src/main/assets/default-avatars/boy_04.webp`
- `lianxu/src/main/assets/default-avatars/boy_05.webp`
- `lianxu/src/main/assets/default-avatars/boy_06.webp`
- `lianxu/src/main/assets/default-avatars/boy_07.webp`
- `lianxu/src/main/assets/default-avatars/boy_08.webp`
- `lianxu/src/main/assets/default-avatars/girl_01.webp`
- `lianxu/src/main/assets/default-avatars/girl_02.webp`
- `lianxu/src/main/assets/default-avatars/girl_03.webp`
- `lianxu/src/main/assets/default-avatars/girl_04.webp`
- `lianxu/src/main/assets/default-avatars/girl_05.webp`
- `lianxu/src/main/assets/default-avatars/girl_06.webp`
- `lianxu/src/main/assets/default-avatars/girl_07.webp`
- `lianxu/src/main/assets/default-avatars/girl_08.webp`
- `lianxu/src/main/assets/licenses/Ksoup-MIT.txt`
- `lianxu/src/main/assets/licenses/Network-Apache-2.0.txt`
- `lianxu/src/main/java/app/lianxu/independent/AdaptiveContext.kt`
- `lianxu/src/main/java/app/lianxu/independent/AgentRecallTools.kt`
- `lianxu/src/main/java/app/lianxu/independent/AnthropicWire.kt`
- `lianxu/src/main/java/app/lianxu/independent/AppMutationGate.kt`
- `lianxu/src/main/java/app/lianxu/independent/AppTheme.kt`
- `lianxu/src/main/java/app/lianxu/independent/AppointmentTool.kt`
- `lianxu/src/main/java/app/lianxu/independent/BackupArchive.kt`
- `lianxu/src/main/java/app/lianxu/independent/BackupImportCard.kt`
- `lianxu/src/main/java/app/lianxu/independent/BackupPageComponents.kt`
- `lianxu/src/main/java/app/lianxu/independent/BackupPasswordDialog.kt`
- `lianxu/src/main/java/app/lianxu/independent/BackupSheets.kt`
- `lianxu/src/main/java/app/lianxu/independent/BasicDiagnosticFields.kt`
- `lianxu/src/main/java/app/lianxu/independent/BilibiliAdapter.kt`
- `lianxu/src/main/java/app/lianxu/independent/BilibiliSearch.kt`
- `lianxu/src/main/java/app/lianxu/independent/BreezeBlueSpeechProvider.kt`
- `lianxu/src/main/java/app/lianxu/independent/BreezeVoiceConnectSheet.kt`
- `lianxu/src/main/java/app/lianxu/independent/BreezeVoiceSettings.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatCapsuleMotion.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatComposerBar.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatDeletionUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatFrost.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatImageOriginals.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatImageUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatJumpBottom.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatLedger.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatMessageMenu.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatProtocol.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatQuickSwitches.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatReceiptStrip.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatReplyPreview.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatSummaryBanner.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatTextField.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatTimeline.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatTimelineNode.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatToolActivity.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatToolPanel.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatTopBar.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatVideoUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatVoiceBubble.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionBirds.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionContracts.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionModel.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionPerch.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionPrompt.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionRecallBudget.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionRecord.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/ContactFailures.kt`
- `lianxu/src/main/java/app/lianxu/independent/ContactRhythmUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/ContactSchedule.kt`
- `lianxu/src/main/java/app/lianxu/independent/ContactTime.kt`
- `lianxu/src/main/java/app/lianxu/independent/ConversationRunner.kt`
- `lianxu/src/main/java/app/lianxu/independent/DailyContact.kt`
- `lianxu/src/main/java/app/lianxu/independent/DefaultAvatarPicker.kt`
- `lianxu/src/main/java/app/lianxu/independent/Domain.kt`
- `lianxu/src/main/java/app/lianxu/independent/ExternalToolbox.kt`
- `lianxu/src/main/java/app/lianxu/independent/FollowupTail.kt`
- `lianxu/src/main/java/app/lianxu/independent/HttpsModelClient.kt`
- `lianxu/src/main/java/app/lianxu/independent/HttpsTextChatClient.kt`
- `lianxu/src/main/java/app/lianxu/independent/ImagePolicy.kt`
- `lianxu/src/main/java/app/lianxu/independent/ImmediateMemoryEvidence.kt`
- `lianxu/src/main/java/app/lianxu/independent/InnerArchive.kt`
- `lianxu/src/main/java/app/lianxu/independent/InnerDiary.kt`
- `lianxu/src/main/java/app/lianxu/independent/InnerEvents.kt`
- `lianxu/src/main/java/app/lianxu/independent/InnerWorldScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/JointExperience.kt`
- `lianxu/src/main/java/app/lianxu/independent/KeepsakeBookScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/KeepsakeRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/LearningRecords.kt`
- `lianxu/src/main/java/app/lianxu/independent/LearningRecordsScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/LianxuMotionControls.kt`
- `lianxu/src/main/java/app/lianxu/independent/LocalWeatherSky.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryBatchRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryChatJump.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryDeletion.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryEmbeddingLimits.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryEngine.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryExperience.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryForgetting.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryOperationFormat.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryRecall.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryReferenceHistory.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryRepairFeedback.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryRules.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryRulesScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemorySemanticDeduplicator.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryStarMap.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryStarMapScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemorySummaryGuard.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryTimeline.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryUiPresentation.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryVectorIndex.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryVectorStore.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelAccess.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelCatalog.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelConfig.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelEditorActions.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelInputValues.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelKeyDraft.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelPageUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelTokenPolicy.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelVaultCache.kt`
- `lianxu/src/main/java/app/lianxu/independent/MoodHero.kt`
- `lianxu/src/main/java/app/lianxu/independent/NetworkToolbox.kt`
- `lianxu/src/main/java/app/lianxu/independent/OnDemandBrowser.kt`
- `lianxu/src/main/java/app/lianxu/independent/OrderedAssistantBubbles.kt`
- `lianxu/src/main/java/app/lianxu/independent/OrderedChatReply.kt`
- `lianxu/src/main/java/app/lianxu/independent/PencilNavigation.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProactiveMaterial.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProcessingData.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProcessingRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProcessingScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProfileScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProviderCatalog.kt`
- `lianxu/src/main/java/app/lianxu/independent/QuickReplyDelay.kt`
- `lianxu/src/main/java/app/lianxu/independent/QuietHoursSettings.kt`
- `lianxu/src/main/java/app/lianxu/independent/RecallReceiptGroups.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReceivedChatReply.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReferenceStamp.kt`
- `lianxu/src/main/java/app/lianxu/independent/RelationshipParameterCard.kt`
- `lianxu/src/main/java/app/lianxu/independent/RelationshipRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/RelationshipScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyAccountingQueue.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyBubbleDeletion.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyDelay.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyDelaySheet.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyDelivery.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyPacing.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchArticle.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchBackup.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchChatUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchDelivery.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchInline.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchPacing.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchProgress.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchReading.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchReplyContext.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchRetry.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResponsesWire.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReviewBatchModel.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleArchiveScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleAssets.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleCard.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleCardScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleConsistency.kt`
- `lianxu/src/main/java/app/lianxu/independent/RolePlanner.kt`
- `lianxu/src/main/java/app/lianxu/independent/RolePromptsScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleSearchScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleStateProjection.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleUnderstanding.kt`
- `lianxu/src/main/java/app/lianxu/independent/SendSticker.kt`
- `lianxu/src/main/java/app/lianxu/independent/SoftButtons.kt`
- `lianxu/src/main/java/app/lianxu/independent/SoftPress.kt`
- `lianxu/src/main/java/app/lianxu/independent/SourceChanges.kt`
- `lianxu/src/main/java/app/lianxu/independent/SseStreamGuard.kt`
- `lianxu/src/main/java/app/lianxu/independent/StickerBackup.kt`
- `lianxu/src/main/java/app/lianxu/independent/StickerBracketFallback.kt`
- `lianxu/src/main/java/app/lianxu/independent/StickerCandidates.kt`
- `lianxu/src/main/java/app/lianxu/independent/StickerSuggestions.kt`
- `lianxu/src/main/java/app/lianxu/independent/StickerWall.kt`
- `lianxu/src/main/java/app/lianxu/independent/Store.kt`
- `lianxu/src/main/java/app/lianxu/independent/StructuredModelCall.kt`
- `lianxu/src/main/java/app/lianxu/independent/SystemGuideSheet.kt`
- `lianxu/src/main/java/app/lianxu/independent/ThinkingFields.kt`
- `lianxu/src/main/java/app/lianxu/independent/ToolArgumentDiagnosis.kt`
- `lianxu/src/main/java/app/lianxu/independent/ToolboxPreferences.kt`
- `lianxu/src/main/java/app/lianxu/independent/ToolboxScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/TypingLabel.kt`
- `lianxu/src/main/java/app/lianxu/independent/UiComponents.kt`
- `lianxu/src/main/java/app/lianxu/independent/VectorBackfill.kt`
- `lianxu/src/main/java/app/lianxu/independent/VoiceFallback.kt`
- `lianxu/src/main/java/app/lianxu/independent/VoiceLibrary.kt`
- `lianxu/src/main/java/app/lianxu/independent/VoiceReveal.kt`
- `lianxu/src/main/java/app/lianxu/independent/WeatherWash.kt`
- `lianxu/src/main/java/app/lianxu/independent/WholeImageDelivery.kt`
- `lianxu/src/main/java/app/lianxu/independent/time/TimeWordEngine.kt`

### 已审宿主/工具链适配差异（49）

- `lianxu/src/main/AndroidManifest.xml` — 宿主 Manifest 适配（保留 LianxuActivity/ChatRequestService/BrowserRenderService 与 :lianxu_web 隔离；未引入独立更新器权限/组件）
- `lianxu/src/main/java/app/lianxu/independent/AppServices.kt` — 剥离独立更新器 releaseFeed 字段，保留宿主 Module/vault/roles 接入
- `lianxu/src/main/java/app/lianxu/independent/AppState.kt` — 宿主 LianxuModule.roles 接入（store/sync/duringRestore/deleteFriend）、HostModelSync、星图 when 补 else->Unit（Kotlin 2.2.21 编译适配）
- `lianxu/src/main/java/app/lianxu/independent/BackupRepository.kt` — 前批宿主 M3：RoleDeletion.link、宿主镜像备份过滤、宿主 prefer/excluded/globalKeys 适配
- `lianxu/src/main/java/app/lianxu/independent/BreezeStudioScreen.kt` — 宿主临时文件名前缀 lianxu-voice-preview-
- `lianxu/src/main/java/app/lianxu/independent/BreezeVoiceAccount.kt` — 宿主 KTX prefs.edit 风格 + director-*:$role 清理（第 3 批冲突解决）
- `lianxu/src/main/java/app/lianxu/independent/BrowserPageRenderer.kt` — :lianxu_web 独立进程 ServiceConnection/Binder 代理隔离适配（前批）
- `lianxu/src/main/java/app/lianxu/independent/ChatBubbleSpeech.kt` — ChatVoiceDelivery.file 宿主缓存目录 lianxu-reply-audio
- `lianxu/src/main/java/app/lianxu/independent/ChatFailureGuidance.kt` — 宿主文案“本应用”替代“恋叙”
- `lianxu/src/main/java/app/lianxu/independent/ChatImageRoute.kt` — 宿主临时文件前缀 lianxu-sticker-wire-
- `lianxu/src/main/java/app/lianxu/independent/ChatNotificationHint.kt` — LocalActivity→hostActivity()（保持主代码 0 LocalActivity）
- `lianxu/src/main/java/app/lianxu/independent/ChatReasoningPanel.kt` — 前批宿主 Modifier.bubbleEntrance 适配
- `lianxu/src/main/java/app/lianxu/independent/ChatReplyNotifications.kt` — M1：Intent 指向 LianxuActivity，保留 VISIBILITY_PRIVATE 与宿主通道
- `lianxu/src/main/java/app/lianxu/independent/ChatRequestService.kt` — M1：通道 lianxu_chat_active_requests、LianxuActivity PendingIntent，保留第 3 批 attach/promoted 适配
- `lianxu/src/main/java/app/lianxu/independent/ChatRunnerBinding.kt` — 前批 M3 宿主 stopRole 取消/清理绑定
- `lianxu/src/main/java/app/lianxu/independent/ChatScreen.kt` — 前批宿主 Modifier.bubbleEntrance 适配与文案/深链宿主化
- `lianxu/src/main/java/app/lianxu/independent/ChatTurnControls.kt` — LocalActivity→hostActivity()
- `lianxu/src/main/java/app/lianxu/independent/ChatUnread.kt` — 前批宿主 markRestored 恢复水位兼容算法
- `lianxu/src/main/java/app/lianxu/independent/ChatVoiceDelivery.kt` — 宿主缓存目录 lianxu-reply-audio
- `lianxu/src/main/java/app/lianxu/independent/CompanionBackground.kt` — M1 通道/Intent + M2 HostModelSync.refresh + 宿主 WorkManager 名称 lianxu_companion/ContactWake.roleTag + vault
- `lianxu/src/main/java/app/lianxu/independent/CompanionChatUi.kt` — 宿主文案“本应用”替代“恋叙”
- `lianxu/src/main/java/app/lianxu/independent/ContactWake.kt` — 宿主 WorkManager 兼容名 lianxu_contact_wake_reconcile 与 lianxu_companion:$role
- `lianxu/src/main/java/app/lianxu/independent/FirstEncounterDoor.kt` — 前批宿主首遇门 UI/文案/导入适配
- `lianxu/src/main/java/app/lianxu/independent/MainActivity.kt` — 宿主保留既有 Lianxu(vm) 适配壳（非独立启动入口）；上游 MainActivity 路由改动已逐批手工合入 LianxuActivity.kt
- `lianxu/src/main/java/app/lianxu/independent/MemoryTools.kt` — 宿主 D8/ART 验证器 workaround：applyRecordOutcome 保留（2.0.14 hopShown/静默写变更已并入），语义等价
- `lianxu/src/main/java/app/lianxu/independent/MessageNotifications.kt` — M1：VISIBILITY_PRIVATE、LianxuActivity Intent、通道 lianxu_companion_messages_v2、不删宿主 companion_messages
- `lianxu/src/main/java/app/lianxu/independent/ModelConfigScreen.kt` — M2：宿主镜像/只读/hostHadSecure 保留并迁入 2.0.11 无框编辑 + 2.0.14 ModelOverviewPanel/ThinkingConfigCard/BudgetAdvancedPanel 拆分；本地 LocalActivity→hostActivity()
- `lianxu/src/main/java/app/lianxu/independent/ModelConfigState.kt` — M2：宿主镜像 savedKey/credential/saveConfig/delete 拦截、HostModelSync.refresh/select，并合并 keyRetain/allowSaved 逻辑
- `lianxu/src/main/java/app/lianxu/independent/ModelVault.kt` — M2：liftLegacy 宿主豁免、InvalidSelections、备份/恢复过滤宿主镜像
- `lianxu/src/main/java/app/lianxu/independent/ProcessEvidence.kt` — 页面白名单新增 settings-memory-hub，延续移除 settings-updates
- `lianxu/src/main/java/app/lianxu/independent/PublicWebTransport.kt` — OkHttp 4.12 response.body 可空适配
- `lianxu/src/main/java/app/lianxu/independent/PurposeOptions.kt` — M2：宿主镜像用途映射与 PurposeOptions 构建
- `lianxu/src/main/java/app/lianxu/independent/PurposeSelection.kt` — M2：宿主镜像只读标签“来自 NekoBot”与用途展示
- `lianxu/src/main/java/app/lianxu/independent/ReadOnlyMcp.kt` — OkHttp 4.12 response.body 可空适配
- `lianxu/src/main/java/app/lianxu/independent/ReplyAccounting.kt` — 宿主 WorkManager 名 lianxu_review_timer/lianxu_reply_accounting + HostModelSync.refresh + vault
- `lianxu/src/main/java/app/lianxu/independent/ResearchDepot.kt` — 前批宿主 clearAll 清空接入
- `lianxu/src/main/java/app/lianxu/independent/ResearchMedia.kt` — OkHttp 4.12 response.body 可空适配
- `lianxu/src/main/java/app/lianxu/independent/ResearchRuntime.kt` — 前批宿主角色删除/取消任务集成（OnDemandBrowser、sourceJobs/job 取消）
- `lianxu/src/main/java/app/lianxu/independent/ResearchTasks.kt` — 前批宿主 deleteRole 清理角色 research_disabled 与 prune
- `lianxu/src/main/java/app/lianxu/independent/RoleArchiveRepository.kt` — 前批宿主 ResearchRuntime.cancelRole/ResearchDepot.clearRole/TheaterRepository.clear/ChatUnread.markRestored + 2.0.14 单边删除证据/退休继承合并
- `lianxu/src/main/java/app/lianxu/independent/RoleCreationGuide.kt` — 前批宿主 notice 参数/创建页适配
- `lianxu/src/main/java/app/lianxu/independent/SettingsDirectory.kt` — 剥离独立更新器行/UpdatesScreen；新增「记忆与向量」设置入口与 MemoryRoleDirectoryScreen
- `lianxu/src/main/java/app/lianxu/independent/StickerLabels.kt` — 宿主临时文件名前缀 lianxu-sticker-label-
- `lianxu/src/main/java/app/lianxu/independent/StructuredResponsePolicy.kt` — 前批宿主 MiMo/continuation 策略保留版本
- `lianxu/src/main/java/app/lianxu/independent/TheaterPrompt.kt` — 前批仅去除文件尾多余空行（内容与上游一致）
- `lianxu/src/main/java/app/lianxu/independent/TheaterRepository.kt` — 前批仅去除文件尾多余空行（内容与上游一致）
- `lianxu/src/main/java/app/lianxu/independent/TheaterScreen.kt` — 前批仅去除文件尾多余空行（内容与上游一致）
- `lianxu/src/main/java/app/lianxu/independent/ToolRegistry.kt` — 前批宿主 BrowserReadUnavailable/BrowserRendererLost 隔离代理适配
- `lianxu/src/main/java/app/lianxu/independent/ToolboxNetwork.kt` — 宿主禁用 Klead、改用 ArticleExtractor；OkHttp 4.12 body 判空

### 故意剥离的独立版更新器（7）

- `lianxu/src/main/java/app/lianxu/independent/LocalUpdateNotice.kt`（未引入）
- `lianxu/src/main/java/app/lianxu/independent/LocalUpdates.kt`（未引入）
- `lianxu/src/main/java/app/lianxu/independent/NewReleaseDialog.kt`（未引入）
- `lianxu/src/main/java/app/lianxu/independent/ReleaseCheck.kt`（未引入）
- `lianxu/src/main/java/app/lianxu/independent/ReleaseManifest.kt`（未引入）
- `lianxu/src/main/java/app/lianxu/independent/UpdatesContent.kt`（未引入）
- `lianxu/src/main/java/app/lianxu/independent/UpdatesPresentation.kt`（未引入）

### 上游已删除且宿主不保留（5）

- `lianxu/src/main/java/app/lianxu/independent/DailyPlanUi.kt`（随上游删除，宿主无残留）
- `lianxu/src/main/java/app/lianxu/independent/DailyPlanner.kt`（随上游删除，宿主无残留）
- `lianxu/src/main/java/app/lianxu/independent/ImmediateContact.kt`（随上游删除，宿主无残留）
- `lianxu/src/main/java/app/lianxu/independent/JointControl.kt`（随上游删除，宿主无残留）
- `lianxu/src/main/java/app/lianxu/independent/MemoryPillDetailsSheet.kt`（随上游删除，宿主无残留）

## 封版全量门禁验证结果（实跑）

| 验证项 | 真实结果 | 耗时 |
| --- | --- | --- |
| 第 3 批提交 | 本地 commit `1e32033d1ed29fb3f406d5ac285b7e69ffa39359`；提交后工作区干净；`HEAD~1..HEAD` `git diff --check` 退出 0 | - |
| 第 4 批工作区 | `feat/lianxu-2.0.13...origin/main [ahead 7]`；69 tracked M + 21 未跟踪代码/测试 + 本报告；`:app` 运行时仅 `NekobotApp.kt` 1 行隔离守卫 + 宿主隔离测试 1 个；`gradle/libs.versions.toml`/`lianxu/build.gradle.kts`/`app/build.gradle.kts`/`AndroidManifest.xml` 0 改动；`git diff --check` 退出 0（仅既有 LF/CRLF 提示与 HEAD 既有 `AppState.kt` 双尾换行，无空白错误）；**未 commit、未 push** | - |
| 静态红线 | 主代码 `VISIBILITY_PUBLIC` 0；`LocalActivity` 0；`Klead`/`prof18` 0；`MainActivity` 0；`Math.multiplyExact` 5 处（`BackupArchive.kt` 2、`BackupRepository.kt` 3）全部长整型；`CookieManager`/`ServiceWorkerController` 仅在 `BrowserRenderService.kt`；更新器类/路由引用 0 | - |
| 依赖图 `:app:dependencies --configuration releaseRuntimeClasspath` | `org.jetbrains.kotlin:kotlin-stdlib:2.2.21`；`org.jetbrains.kotlinx:kotlinx-coroutines-core/android:1.9.0`；`com.squareup.okhttp3:okhttp:4.12.0`；`com.fleeksoft.ksoup:ksoup:0.2.5`；`klead`/`prof18` 0 项；`BUILD SUCCESSFUL` | 1s（配置缓存） |
| `javap` 检查 5 处 `Math.multiplyExact` | `BackupArchive`：2 处 `java/lang/Math/multiplyExact:(JJ)J`；`BackupRepository$commit$3`：3 处 `(JJ)J`；合计 **5 处全为 `(JJ)J`，`(JI)J` = 0**；`Math.addExact` 亦为 `(JJ)J` | - |
| 2.0.14 合并后全量 JVM 单测 | `:lianxu:testDebugUnitTest --rerun`：`BUILD SUCCESSFUL`；**128 个测试类、941/941 通过**（0 失败/错误/跳过）；较 2.0.13 基线（125/922）增加 3 类 19 项（含 `OrphanAssistantHistoryTest`、`SingleSideDeletionWireTest`、`ModelTokenPolicyTest` 与更新测试） | 1m 46s |
| 最终 Debug 构建 + 编译 + Lint | `:app:assembleDebug :app:compileDebugAndroidTestKotlin :lianxu:compileDebugAndroidTestKotlin :lianxu:lintDebug`：`BUILD SUCCESSFUL`；`:lianxu:lintDebug` **0 errors、31 warnings、1 hint**（与第 3 批持平，无 Error） | 3m 15s（合并） |
| 正式 R8 混淆构建（2.0.14 后终版） | `:app:minifyReleaseWithR8`：`BUILD SUCCESSFUL`；生成 `classes.dex`（13,941,824 B，10,878 类）与 `classes2.dex`（5,938,728 B，3,984 类）；`:app:assembleRelease` 仅因仓库缺失 `.signing/legacy-debug.keystore` 在 `:app:validateSigningRelease` 失败（1s，非代码/非 R8 失败，未伪造签名） | P0 修复后复跑 4m 34s |
| Release DEX `dexdump -f` / `-d`（终版） | 两 DEX `dexdump -f` 正常打开（DEX 038）；`app/lianxu/independent/` 下 **2,798 类、13,373 个含代码方法**；全局最高寄存器 **723**；`>255` 方法共 **4 个**：`ConversationRunner` 723（`Li.h0`）、`MemoryEngine` 644（`Jp.O`）、`MemoryTools`（`Du.V` = `runLoop`）**343**、合并 Compose 类 `OG` 271；dexdump 读取为完整 16 位计数（343 未截断为 87），未发生字节截断。`MemoryExperienceKt` 经 R8 横向合并入 `Kb`（原 `ChatTimelineNodeKt` 目标），5 个方法寄存器：`f0=103`(MemoryExperience)、`d0=56`(MemoryDetailPanel)、`b0=94`(MemoryCandidatesPanel)、`F0=43`(MemorySimilarPanel)、`a0=126`(MemoryBrowsePanel)，类内最高 **126（<256）**，4 个拆分子面板均保持独立方法未被内联回大方法。`RoleLink` 字段 `scope/host/friend`（+`$stable`）齐全；`RoleBaseline` 12 个字段完整；`BrowserRenderService` 类保留 4 字段与 11 方法（`onCreate/onBind/onStartCommand/onDestroy/handle/sendError` 及 lambda），辅助类 `BrowserSession->R4`、`BrowserWebProcess->T4` 保留 | - |
| API 35 设备回归 A（2.0.14 更新/新增测试，7 类） | ChatDeletionAndroidTest **14/14**；StickerIntegrationTest **58/58**；ChatReplyStreamingUiTest **15/15**；JointReplyAndroidTest **18/18**；ModelConfigUiTest **27/27**；V204ExpressionTrayUiTest **5/5**；Batch2ScreenshotsTest **4/4**，共 **141/141 通过** | 317.5s |
| API 35 设备回归 B（关键宿主桥接/删除/表情回归，15 类） | HostModelConfigUiTest 3；HostModelBackupAndroidTest 3；ModelConfigDuplicateUiTest 5；RoleDeletionUiTest 4；CompleteBackupAndroidTest 30；LegacyV24UpgradeAndroidTest 1；ChatReplyNotificationTest 14；BrowserRendererDeviceTest 1；SettingsHierarchyTest 9；TypingLabelReducedMotionTest 1；TypingLabelThemeSwitchTest 1；ChatDeletionUiTest 6；StickerWallUiTest 14；PacedStickerReplyUiTest 4；V202NavigationReturnUiTest 2；首轮 **97/98**，`StickerWallUiTest.blankStickerInTextModeOffersManualLabelAndNoModelDisablesFill` 出现一次 Espresso `AppNotIdleException`（60s MAIN_LOOPER_HAS_IDLED），随后全类复跑 **14/14 通过**（单项单独复跑 3/3 通过），其余 97 项均通过 | 317.0s + 73.5s |
| API 35 设备回归（2.0.13 阶段前序） | 并入 2.0.14 前已完成 36 个类 193 项（192 通过、1 按 assumeFalse 跳过、0 失败），覆盖星图、独立记忆/向量、设置入口、辅助看图、发送胶囊、571 Emoji、宿主桥接等（`tasks.md` 既有详细记录在案）；2.0.14 增量后重跑上表 22 类 239 项 | 之前约 10m 27s + 增量约 6m 31s |
| 模拟器与收尾 | AVD `lianxu-test35`（API 35 x86_64），`-memory 2048 -gpu host -no-window -no-audio -no-boot-anim -no-snapshot-save`；`wm size` = Physical 1080x2400、`wm density` = Physical 420、三项动画 scale = 0；测后检查后 `adb emu kill` 返回 OK；最终 `adb devices` 为空、无 emulator/qemu 进程 | - |

> 设备验证说明：`lianxu-test35` 在 `-gpu swiftshader_indirect` 与 `-gpu swangle` 下运行星图/新 UI 测试时触发 Windows WER `qemu-system-x86_64-headless.exe` 访问冲突 `0xc0000005`（SwiftShader JIT 崩溃，非应用异常）；改用 `-gpu host` 后同一 APK 全部稳定通过（`-memory 2048` 不变）。`StickerWallUiTest.blank...` 在 98 项合并批次中出现一次 Espresso 主循环 60s 空闲超时，全类复跑 14/14 与单项复跑 3/3 均通过，归为模拟器/动画时序偶发，不影响最终通过结论。
> R8 寄存器说明：终版 Release DEX 中 `MemoryExperience` 四个拆分子面板均保持独立方法且最高 126 寄存器；`MemoryTools.runLoop`（`Du.V`）寄存器 343，`ConversationRunner` 723、`MemoryEngine` 644、`OG` 271，共 4 个方法高于 255；dexdump 完整读出 `registers_size` 未被截断（DEX `registers_size` 为 uint16，合法上限 65535）。如主策划/红队将“≤255 寄存器”作为硬红线，需要另行拆分或调整 R8 策略；当前未改动任何上游业务结构。

## 终局 P0 修复与最新复测（覆盖前述 P0 前快照）

### P0-1 停作业与删库拆分

- `ResearchRuntime.cancelRole/cancelAll` 只停止活跃执行态：关闭浏览器（`OnDemandBrowser.closeRole/closeAll`）、清内存 `ResearchDepot.clearRole/clearAll`、取消活跃 `active/sourceJobs` 与 WorkManager（`research-$id` / `research-receipt-$id`），**不再调用 `tasks.deleteRole/clearAll`，不直接删库**。
- `ResearchTasks` 的 `companion object` 新增事务内 helper（实例兼容委托保留）：`deleteRoleInTx(db, role)`、`deletePendingRoleInTx(db, role)`、`clearAllInTx(db)`，并把 `prune(db)` 移至 companion；只删指定行，随后清理孤儿 `research-journal:`/`research-layout:` 偏好，并仅对本次删除行涉及的 backend 在确认仍被剩余任务使用时清理 `research_disabled`，保持原删角色/覆盖语义。
- 调用方全部移入正确事务：`BackupRepository.clearRole`→`deleteRoleInTx`（删角/记录覆盖事务内），`clearAll`→`clearAllInTx`（全量覆盖事务内）；`RoleArchiveRepository.clearRecords`→`deleteRoleInTx`，`commit` 仅 `scope=="role"` 时在事务内调用 `deletePendingRoleInTx`（已投递 `message_id IS NOT NULL` 回执永久保留）。密码错误、删角校验失败与事务回滚发生在 DB 提交前，不再提前丢失已投递回执与来源；`ResearchRuntime.cancelAll` 在含钥备份密码校验前调用也只影响内存/作业，不动 DB。
- 新增 `lianxu/src/androidTest/java/app/lianxu/independent/ResearchDeletionIsolationAndroidTest.kt` 3 条回归（单测内合成库/假凭据）：
  1. `fullKeyedOverwriteWithWrongPasswordKeepsDeliveredReceiptAndSource`：全量含钥备份输错密码（`BackupKeySeal.WrongPassword`）后已投递 `research_tasks` 行、证据、来源原话与查资料回复消息/可导出回执附件完整保留。
  2. `failedRoleDeletionKeepsDeliveredReceiptAndSource`：删角预览过期校验失败、以及事务内 `clearRole` 后 checkpoint 抛错回滚，均保留已投递回执、来源与消息。
  3. `roleScopeOverwriteKeepsDeliveredReceiptAndOnlyClearsItsPendingWork`：`RoleArchiveRepository` `scope="role"` 覆盖后目标角色已投递回执/来源保留，仅目标未投递挂起任务被清理；其他角色挂起任务不动；事务中途失败回滚时未投递任务也不误删。
  - 设备实跑 `ResearchDeletionIsolationAndroidTest`：**3/3 通过**（instrumentation Time 2.192s，命令墙钟 3.3s）。

### P0-2 `:lianxu_web` 子进程跳过宿主 `NekobotApp.onCreate()`

- `BrowserRenderService.kt`：`BrowserWebProcess` 由 `private object` 改为 `internal object`；进程名识别在 API 28+ 先取 `Application.getProcessName()`，API 26–27（及 API 28+ 取空兜底）读取 `/proc/self/cmdline` 首段，再兜底 `ActivityManager.runningAppProcesses`，统一与 `context.packageName + ":lianxu_web"` 精确比较。
- `LianxuModule.kt` 新增公开 `fun isIsolatedWebProcess(context: Context): Boolean = BrowserWebProcess.isIsolated(context)`。
- `app/src/main/kotlin/com/nekobot/app/NekobotApp.kt` 仅在 `super.onCreate()` 后新增 1 行：`if (app.lianxu.independent.LianxuModule.isIsolatedWebProcess(this)) return`。`git diff -- app/src/main` 仅此 1 行（无其他 app 运行时改动）。
- 新增宿主测试 `app/src/androidTest/kotlin/com/nekobot/app/NekobotWebProcessIsolationTest.kt`（**100% 自包含、零外部预置**：测试内自行写入并清理 `files/plugins/com.nekobot.startprobe/{plugin.json,main.js}`，清理 probe 的 `nekobot_plugin_storage` 键与 `nekobot_plugin_grants` 记录；`main.js` 在 `app.lifecycle/app.start` 中写 `NekoAndroid.log("PROBE_APP_START", ...)` 并累加 `start_count`，测试内 `reload()` 后先在主进程主动调用 `runLifecycleHook("app.start")` 验证探针 0→1，再设置主进程 `https://www.wenku8.net/` Cookie 并绑定 `BrowserRenderService` 拉起全新 `:lianxu_web` 子进程；`finally` 删除临时插件目录、清理 storage/grant/探针 Cookie 并 `reload()`）。干净 API 35 模拟器单跑实证：
  - 干净安装（先卸载 app/test 包并确认 `files/plugins` 不存在，全程无任何 adb 预置脚本）后 instrumentation 启动宿主主进程 PID 2028；测试内 `reload()` 并主动触发主进程 `runLifecycleHook("app.start")` 使 `start_count` **0→1**，logcat 仅 **1 条** `PROBE_APP_START`（`12-20 20:00:47.552  2028  2120 I NekoPlugin: [com.nekobot.startprobe][PROBE_APP_START] ...`）。
  - 绑定 `BrowserRenderService` 触发全新子进程 `Start proc 2135:com.nekobot.app:lianxu_web ... BrowserRenderService`；测试断言 `:lianxu_web` 子进程 PID 存在且不同于旧 PID，等待 6s 期间 `start_count` 始终为 **1**、未出现第 2 条 `PROBE_APP_START`（子进程未执行 `NekobotApp.onCreate()` 扫描刚写入的探针插件）。
  - 主进程设置 `https://www.wenku8.net/` Cookie `p0_probe=host-main-keep`，触发子进程前后 `CookieManager.acceptCookie()` 与 `getCookie("https://www.wenku8.net/")` 完全不变。
  - `NekobotWebProcessIsolationTest`：**1/1 通过**（instrumentation Time 8.493s，命令墙钟 12.02s）；测后 `run-as` 确认 `files/plugins/com.nekobot.startprobe` 已删除、`nekobot_plugin_storage.xml` 与 `nekobot_plugin_grants.xml` 均为空 `<map />`。测试收口后重建 `:app:assembleDebug :app:assembleDebugAndroidTest`（`-Pnekobot.testAbi=x86_64`）`BUILD SUCCESSFUL`（8s），生产代码 0 改动（`git diff -- app/src/main` 仍仅 `NekobotApp.kt` 1 行）。

### P0 修复后构建 / JVM / Lint / R8 复测

| 验证项 | 真实结果 | 耗时 |
| --- | --- | --- |
| 定向编译 + Debug 构建 | `:app:assembleDebug :app:compileDebugAndroidTestKotlin :lianxu:compileDebugAndroidTestKotlin`：`BUILD SUCCESSFUL`；另 `-Pnekobot.testAbi=x86_64` 重打 `:app:assembleDebug :app:assembleDebugAndroidTest :lianxu:assembleDebugAndroidTest` 成功（App Debug APK 80,429,007 B，供 x86_64 模拟器） | 50s + 4s |
| 全量 JVM 单测（lianxu） | `:lianxu:testDebugUnitTest --rerun`：**128 个测试类、941/941 通过**（0 失败/错误/跳过） | 合并命令 1m 52s |
| `:app:testDebugUnitTest` | 全量：**380 类、3267/3268 通过**；唯一失败 `WorkspaceProjectTest.restoreSavesCurrentCopyAndRejectsCorruptionAndSymlinks` 为既有 Windows 符号链接权限环境异常（`FileSystemException: 客户端没有所需的特权`，非本批代码）；受影响定向 `--tests "com.nekobot.app.data.local.plugin.*"`：**13 类 97/97 通过** | 1m 52s（含 lianxu 全量）+ 7s |
| Lint | `:lianxu:lintDebug`：`BUILD SUCCESSFUL`，**0 errors、31 warnings、1 hint**（与 P0 前一致，无 Error） | 2m 56s |
| 正式 R8 | `:app:minifyReleaseWithR8`：`BUILD SUCCESSFUL`（`app/build.gradle.kts` 未改；`.signing/legacy-debug.keystore` 仍缺失，故 `assembleRelease` 仍仅卡签名校验，未伪造签名） | 4m 34s |
| 静态检查 | `git diff -- app/src/main` 仅 `NekobotApp.kt` +1 行；`git diff --check` 退出 0；`Math.multiplyExact` 仍为 5 处（`BackupArchive.kt` 2、`BackupRepository.kt` 3）长整型实参；P0 未触碰 5 处 `applyRecordOutcome`/4 个 `MemoryExperience` 子面板/Emoji/通知等守恒项 | - |

### 设备验证（API 35 `lianxu-test35`，x86_64）

- **CI 参数 30 秒摸底（如实记录：仍触发 qemu 崩溃）**：按 `.github/workflows/android.yml` 参数 `-no-window -gpu swiftshader_indirect -no-snapshot -noaudio -no-boot-anim -camera-back none -feature -Vulkan` 并加 `-memory 2048` 启动模拟器（日志确认 `Vulkan disabled`、`gles_mode_selected:swiftshader`、`Graphics Adapter ... SwiftShader`），安装 `lianxu-debug-androidTest.apk` 后单跑 `V206MemoryStarMapAndroidTest`。测试启动首个用例 `zeroNetworkStarMapNavigationDirectoryDetailAndScreenshots`（1/11）后约 **10.95s** `am instrument` 退出 255、模拟器变为 `offline`；Windows 事件日志记录 `Application Error: qemu-system-x86_64-headless.exe`、异常代码 `0xc0000005`（WER `APPCRASH qemu-system-x86_64-headless.exe ... c0000005`）。与上一轮 SwiftShader JIT 崩溃一致；不是测试断言/应用异常。该模拟器进程随后退出，`adb devices` 为空。
- **稳定 `-gpu host` 复测**：重启 `lianxu-test35`（`-no-window -gpu host -no-audio -no-boot-anim -no-snapshot-save -memory 2048`），安装 `lianxu-debug-androidTest.apk`，逐类 instrumentation 实跑：
  - `ResearchDeletionIsolationAndroidTest`（新增 P0-1）：**3/3**，Time 2.192s（墙钟 3.3s）
  - `ResearchBackupInteropTest`：**1/1**，Time 4.147s
  - `CompleteBackupAndroidTest`：**30/30**，Time 13.733s
  - `RoleArchiveAndroidTest`：**16/16**，Time 3.93s
  - `RoleDeletionUiTest`：**4/4**，Time 9.206s
  - `BrowserRendererDeviceTest`：**1/1**，Time 4.282s
  - `V206MemoryStarMapAndroidTest`（host 复跑对照 CI 摸底）：**11/11**，Time 30.646s
  - 宿主 `NekobotWebProcessIsolationTest`（`com.nekobot.app.test` / `AndroidJUnitRunner`，100% 自包含、无任何外部 adb 预置）：**1/1**，Time 8.493s（墙钟 12.02s）
  - 合计本轮 lianxu 设备 **66/66 通过**（必需备份/删角/浏览器 5 类 52 项 + P0-1 新增 3 项 + 星图 host 对照 11 项），宿主隔离 **1/1 通过**；均 0 失败/错误/跳过。
- **收尾与还原**：恢复三项动画 scale=1、`svc power stayon false`，卸载 `com.nekobot.app`/`com.nekobot.app.test`/`app.lianxu.independent.test`（自包含收口复测也按同流程卸载 app/test 包与还原动画/常亮，未创建任何 `/data/local/tmp` 探针文件）；`adb emu kill` 返回 OK，等待后清理残留 emulator 进程；最终 `adb devices` 为空且无 emulator/qemu 进程。

### P0 边界与未覆盖项

- API 26–27 没有设备/模拟器实测：该分支通过 `/proc/self/cmdline` 进程名兜底实现，API 28+ 与 `/proc` 兜底在 API 35 上实跑；未在 API 26–27 镜像上验证。
- CI 摸底仅证明当前 Windows 模拟器 + `swiftshader_indirect`/`-feature -Vulkan` 下 `V206MemoryStarMapAndroidTest` 首用例仍触发 qemu `0xc0000005`；未在 Linux/KVM CI 运行器上重测，也未将崩溃归因于应用代码。
- `NekobotWebProcessIsolationTest` 已收口为 **100% 自包含、零外部预置**（测试内创建/清理探针插件、storage/grant 与 Wenku8 探针 Cookie，并 `reload()` pluginManager），已在干净 API 35 模拟器上直接 `am instrument` 单跑通过；GitHub Actions CI 直接执行 `:app:connectedDebugAndroidTest` 不再依赖任何预置脚本。
- 本轮未重跑 P0 前的全部 22 类/239 项与更早 36 类/193 项设备回归；仅重跑上列 P0 相关/受影响测试类和 host 星图对照，其余历史结果保持原报告记录。
- `:app:testDebugUnitTest` 的 `WorkspaceProjectTest` 符号链接用例在 Windows 权限不足下仍失败（既有环境限制）；`app/build.gradle.kts`、Manifest 与更新器文件保持未改。

## 未覆盖边界与需主策划注意的点

1. 本批改动**未 commit、未 push**；第 3 批提交 `1e32033d1ed29fb3f406d5ac285b7e69ffa39359` 保留，等待主策划审第 4 批 `git diff` 与 GPT 红队终审。
2. `:app:assembleRelease` 因本地缺失 `.signing/legacy-debug.keystore` 在签名校验失败；正式 R8 任务 `:app:minifyReleaseWithR8` 已成功，Release DEX 已做 `dexdump` 检查，但未安装/运行签名 Release APK（无签名密钥）。`app/build.gradle.kts` 未修改。
3. 已运行全量 `:app:testDebugUnitTest`：380 个测试类、3268 项中 3267 通过，1 项失败为既有 Windows 环境权限问题 `WorkspaceProjectTest.restoreSavesCurrentCopyAndRejectsCorruptionAndSymlinks`（`Files.createSymbolicLink` 抛出 `FileSystemException: 客户端没有所需的特权`，与本次改动无关，未改测试）；另定向运行 `:app:testDebugUnitTest --tests "com.nekobot.app.data.local.plugin.*"`：13 类 97/97 通过。未做公网真实供应商/更新器测试。
4. 设备侧：2.0.13 阶段执行 36 类 193 项；并入 2.0.14 后重跑 2.0.14 全部 7 个修改/新增测试类（141 项）与 15 个宿主桥接/删除/表情回归类（98 项），共 22 类 239 项全部通过（1 例首轮 Espresso 超时经类复跑/单项复跑通过）；其余既有 androidTest 仅编译检查。上游修改列表中 2 个依赖真实/合成 provider 环境的测试（`GoMemoryRealUiTest`、`RealProviderChatReceiptRecordingTest`）仍未纳入宿主（延续裁剪策略）；其余 2.0.14 缺失测试 `JointReplyAndroidTest`、`ModelTokenPolicyTest` 已补回并执行。
5. 测试文件改动说明：`MemoryAudit012UiTest` 恢复上游完整 seed rule；`V206*`/`V209*`/补回测试统一把 `MainActivity`→`LianxuActivity`、v2 compose→常规 compose；`LearningRecordsUiTest` 依赖的新详情页文案已在 `LianxuActivity.kt` 对齐（含「库」字）；`V206ResearchThinkingUiTest` 的 `MockChatFixture` 调用适配宿主签名；2.0.14 所有测试的落库断言/横向滑动用例均按上游通过。
6. `AndroidManifest.xml`、`HostModelBridge.kt`、`DuplicateModelName.kt`、`ArticleExtractor`、更新器相关文件均未改动；`BrowserRenderService.kt` 仅 P0-2 将 `BrowserWebProcess` 改为 `internal` 并补 API 26–27 `/proc/self/cmdline` 进程名兜底，`LianxuModule.kt` 仅新增公开 `isIsolatedWebProcess(context)`，`NekobotApp.kt` 仅新增 1 行隔离守卫；`MemoryTools.applyRecordOutcome` 保留；`MemoryExperience.kt` 4 个 `private @Composable` 子面板保留且 Release DEX 映射中仍为独立方法。`lintDebug` 31 warnings/1 hint 均为既存类型，无 Error。
7. `b675e61`/`18766b4`/`5f68547` 三个 2.0.14 发版提交未同步：`app/build.gradle.kts`、`BilibiliAdapter.kt` UA 版本、`latest-release.json`、更新说明/文档与更新器文件保持不引入；`117eb6f..d7803d5` 的实际业务代码均来自 `b7e3818` 及 2.0.6–2.0.13 提交。

## 第 4 批改动文件清单（相对 HEAD = `1e32033d`）

### 修改（69）

- `app/src/main/kotlin/com/nekobot/app/NekobotApp.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/Batch2ScreenshotsTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ChatDeletionAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ChatReplyStreamingUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/InnerWorldUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/InteriorPagesUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/LearningRecordsUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryAudit012UiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryUiSeedAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryV2UiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ModelConfigDuplicateUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ModelConfigUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ProcessingUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/RelationshipRemovalUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/SettingsHierarchyTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/StickerIntegrationTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/SystemBarContrastUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/V204ExpressionTrayUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/V204MemorySemanticUiTest.kt`
- `lianxu/src/main/java/app/lianxu/independent/AppState.kt`
- `lianxu/src/main/java/app/lianxu/independent/BackupRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/BilibiliAdapter.kt`
- `lianxu/src/main/java/app/lianxu/independent/BrowserRenderService.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatComposerBar.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatLedger.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatQuickSwitches.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatReasoningPanel.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatReceiptStrip.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatTimeline.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatToolPanel.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionPrompt.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/ConversationRunner.kt`
- `lianxu/src/main/java/app/lianxu/independent/InnerWorldScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/LianxuActivity.kt`
- `lianxu/src/main/java/app/lianxu/independent/LianxuModule.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryExperience.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryTimeline.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryTools.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryUiPresentation.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryVectorIndex.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelCatalog.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelConfig.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelConfigScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelConfigState.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelInputValues.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelKeyDraft.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelPageUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelTokenPolicy.kt`
- `lianxu/src/main/java/app/lianxu/independent/OrderedChatReply.kt`
- `lianxu/src/main/java/app/lianxu/independent/PencilNavigation.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProcessEvidence.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProcessingRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyDelivery.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchRuntime.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchTasks.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleArchiveRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/SettingsDirectory.kt`
- `lianxu/src/main/java/app/lianxu/independent/SourceChanges.kt`
- `lianxu/src/main/java/app/lianxu/independent/StickerWall.kt`
- `lianxu/src/test/java/app/lianxu/independent/CatalogCapabilitiesTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ChatQuickSwitchesTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/IncidentDiagnosticsTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/MixedPresentationTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/OrderedChatReplyTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ReplyDeliveryTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/V139MemorySearchAndFilterTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/V204TextFieldAndSemanticOrderTest.kt`

### 新增（21 个代码/测试文件 + 本报告 `tasks.md`）

- `app/src/androidTest/kotlin/com/nekobot/app/NekobotWebProcessIsolationTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ChatInputSizingUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ChatQuickSwitchesUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/EmbeddingOptionsUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/JointReplyAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemorySummaryProgressUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryUiRedesignTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ProviderSelectionIncrementUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ResearchDeletionIsolationAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/V139MemorySearchAndCleanUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/V206MemoryStarMapAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/V206ResearchThinkingUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/V209MemoryPolishAndroidTest.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryStarMap.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryStarMapScreen.kt`
- `lianxu/src/test/java/app/lianxu/independent/MemoryStarMapTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ModelTokenPolicyTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/OrphanAssistantHistoryTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchThinkingConsolidationTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/SingleSideDeletionWireTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/StickerEmojiCatalogTest.kt`
- `openspec/changes/lianxu-2.0.13-batch-four/tasks.md`
