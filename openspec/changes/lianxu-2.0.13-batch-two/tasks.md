# 恋叙 2.0.13 第 2 批（对齐恋叙 2.0.0 完整里程碑，上游 `e969a73..9890f29`）

## 基线和工作状态

- Nekbot 工作区：`D:\nekbot\development\main`，分支 `feat/lianxu-2.0.13`，HEAD = `4664d1a3`（第 1 批本地提交），`origin/main = 22ba6a23`（ahead 5）。
- 只读上游参考仓库：`D:\Lianxu\development\main`，范围 `e969a73..9890f29`（恋叙 2.0.0，`9890f29` 为发布提交 9890f29）。
- 本批改动全部留在工作区，未 commit、未 push，待主策划审 `git diff`。
- `:app` 运行时业务代码 0 改动（`git status` 中 `app/` 为 0 项；`git diff --stat -- app` 为空）；`gradle/libs.versions.toml` 与 `lianxu/build.gradle.kts` 未改动（依赖保持 `okhttp 4.12.0`、`ksoup 0.2.5`、`kotlin 2.2.21`、`composeBom 2025.11.00`、`compileSdk 36`，无 Klead）。
- 未回退第 1 批宿主成果：WebView `BrowserRenderService`/`:lianxu_web` 隔离、`BrowserPageRenderer` `AtomicInteger` 与 `render()` cleanup、更新器彻底剥离、`ModelConfigScreen` `hostHadSecure`、`LianxuActivity` `privacy.Content` 解锁后 `DisposableEffect` 绑定 `OnDemandBrowser`、`LocalActivity` 全量换 `hostActivity()`、5 处 `Math.multiplyExact` 长整数字面量均保留。

## 本批同步内容

### 1. 数据库、资产与 Manifest

- `Store.kt` 连升 **v25 → v26（`theater_sessions`/`theater_messages`）→ v27（`ContactSchedule` 新日程列 + 旧 `DailyPlanSettings` 迁移）→ v28（`inner_events`/`inner_evidence`/`inner_legacy` 与 `companion_receipts.inner_care_event_id`，存量 `InnerEvents.markLegacy`）**；`onCreate` 与 `onUpgrade` 均覆盖。
- 删除上游废弃旧文件及旧测试：`DailyPlanUi.kt`、`DailyPlanner.kt`、`ImmediateContact.kt`、`JointControl.kt`、`DailyPlanUiTest.kt`、`ContactExposureTest.kt`、`ContactToolContractTest.kt`、`StopRemindingTest.kt`。
- 新增 16 张默认头像：`lianxu/src/main/assets/default-avatars/boy_01..08.webp`、`girl_01..08.webp`。
- `lianxu/src/main/AndroidManifest.xml`：新增可选 `ACCESS_COARSE_LOCATION`（仅 `LocalWeatherSky` 开关启用时按需请求、拒绝安全降级）；`ContactWakeReceiver` 增加 `MY_PACKAGE_REPLACED`（保留 `BOOT_COMPLETED`）；保留 `LianxuActivity`（`.LianxuActivity`）、`ChatRequestService`、`BrowserRenderService`（`:lianxu_web`），未添加独立 `MainActivity`。

### 2. 2.0.0 核心引擎与页面全量同步

- 三协议：新增 `AnthropicWire.kt`（`ChatWireProtocol`/`ChatWire`）、`ResponsesWire.kt`，`ChatProtocol.kt`/`HttpsTextChatClient.kt`/`HttpsModelClient.kt`/`ImageWire.kt`/`ModelTokenPolicy.kt` 等按 2.0.0 对齐；24 服务商预设（含 `anthropic`/`custom-anthropic`/`custom-responses`、`ProviderCatalog.isEmbedding/configurations` 新语义、`ModelConfig.embedding`）。
- 查资料增强：新增 `ResearchArticle`/`ResearchDelivery`/`ResearchDepot`/`ResearchInline`/`ResearchMedia`/`ResearchPacing`/`ResearchProgress`/`ResearchReading`/`ResearchReplyContext`，并同步 `ResearchRuntime`/`ResearchTasks`/`ResearchBackup`/`ResearchChatUi`/`ToolboxNetwork`；`ToolboxNetwork` 保留 `ArticleExtractor`（无 Klead），接入 `ResearchImages.candidates`/`BODY_LIMIT`/`publicEvidence(images/body/layer)`，网页正文仍走 `ArticleExtractor`。
- 新功能：小剧场（`TheaterRepository`/`TheaterPrompt`/`TheaterScreen`）、纪念册（`KeepsakeRepository`/`KeepsakeBookScreen`）、轻日记与天气水彩背景（`InnerEvents`/`InnerDiary`/`InnerArchive`/`LocalWeatherSky`/`WeatherWash`）、新主动联系日程（`ContactSchedule`/`AppointmentTool`/`ContactRhythmUi`/`FollowupTail`）、角色卡与默认头像（`RoleCard`/`RoleCardScreen`/`DefaultAvatarPicker`）、暖纸聊天窗重塑、气泡删除（`ReplyBubbleDeletion`/`ChatDeletionUi`）、打字表情联想（`StickerSuggestions`/`StickerBracketFallback`）、语音连播（`VoiceReveal`）、快捷回复延迟（`QuickReplyDelay`）、柔和按钮（`SoftButtons`/`SoftPress`）、`ChatComposerBar`/`ChatToolPanel`/`ChatTopBar`/`ChatJumpBottom`/`ChatQuickSwitches` 等。
- `MainActivity.kt` 保持宿主顶层 `Lianxu(vm)` 适配入口；2.0.0 上游 `MainActivity` 的路由与页面改动已合入 `LianxuActivity.kt`（`theater`/`keepsake`/`role-keepsake`/`role-card`/`toolbox-theater` 等），并保留 `HostPrivacyGate`、`ReturnHomeButton`、`onReturnToHost`、更新器路由彻底删除。

### 3. 三项 Nekbot 宿主硬适配（M2 / M3 / M1）

#### M2 · 宿主模型镜像与三协议/embedding

- 核对宿主 `app/.../NekobotModelBridge.kt`：仅输出 `protocol == "openai_chat"`、`endpoint == base + "/chat/completions"`（embedding 为 `"/embeddings"`）、`purpose in ["chat","embedding"]` 的模型，不修改宿主代码。
- `HostModelBridge.kt` `HostModelSnapshot.config()`：
  - `embedding = (purpose == ModelPurpose.EMBEDDING.key)`；
  - 预设匹配仅接受 `authHeader == "Authorization"`、非空 base 精确匹配且排除 `custom`、`opencode-go`、`anthropic`、`custom-anthropic`、`custom-responses` 的安全 OpenAI Chat 兼容预设，其余一律归 `custom`；
  - 返回 `ModelConfig` 由 `ChatWireProtocol.of` 推导为 `OPENAI_CHAT`，不会误判为 Anthropic/Responses/Go 会话鉴权；`ModelTokenPolicy` 按安全 provider/endpoint 计算。
- 镜像逃逸封堵：
  - `ModelConfigScreen.kt`：`edit`/直达编辑目标跳过宿主镜像、`ModelMoreSheet` 不接收宿主镜像；保留 `hostHadSecure` 对 `FLAG_SECURE` 的只进不出保护；宿主聊天行禁用点击、宿主向量行点击只选择用途；`chatPurposeLabels` 行仍显示“来自 NekoBot”；
  - `ModelConfigState.kt`：`savedKey`/`credential` 对宿主 `id` 直接返回空（不读密钥）、保存/删除拦截宿主、用途变更走 `HostModelSync.select`；
  - `DuplicateModelName.kt`：`duplicateSavedConfig` 在 `listConfigs()` 之前、`readSecret` 之前双重拒绝宿主镜像；
  - `ModelVault.kt`：保留 `liftLegacy` 宿主豁免、`InvalidSelections` 保护、`backup()` 排除宿主镜像与 `backupPurposeIds` 过滤宿主选择、`prepareRestore` 拒绝镜像并过滤宿主、`writeAt/read` 持久化 `embedding`；
  - `PurposeOptions.kt`/`PurposeSelection.kt`：按宿主用途映射展示镜像（review/chat 只出现聊天镜像，embedding 只出现向量镜像），选项标签显示 `purposeLabel()`（含“来自 NekoBot”）；
  - 后台 Worker 刷新：`CompanionWorker`（`CompanionBackground.kt`）、`ReplyAccountingWorker`（`ReplyAccounting.kt`，同步保留宿主 `lianxu_reply_accounting` 工作名）、`ResearchWorker`（`ResearchRuntime.kt`）均在调用模型前执行 `HostModelSync.refresh(store, vault)`；原 `DailyAgendaWorker` 已并入 `CompanionWorker` 路径。

#### M3 · 角色/备份 v26–v28 适配

- `ResearchRuntime.cancelRole/cancelAll` 扩展：关闭独立浏览器 (`OnDemandBrowser.closeRole/closeAll`)、清理 `ResearchDepot.clearRole/clearAll`、取消 `research-*` 与 `research-receipt-*` 双 WorkManager 唯一任务、取消 `active`/`sourceJobs`，并删除角色 `research_tasks`、清理无其他角色使用的 `research_disabled`；`ResearchTasks.deleteRole/clearAll` 补充 `prune(db)` 清掉 `research-progress:`/`research-layout:` 孤儿偏好。
- `HostRoleBridge.clearLocal`：在停角色/清数据前调用 `ResearchRuntime.cancelRole`、`CompanionScheduler.cancel`（角色 tag `lianxu_companion:$role`）、`cancelAllWorkByTag("lianxu_reply_accounting:$role")`、`cancelUniqueWork("lianxu_review_timer:$role")`，再在角色互斥锁内执行 `backup().deleteRole(plan,true)`。
- `ReplyAccounting.kt`：review timer 唯一工作名 `lianxu_review_timer:$role`，回复记账 worker 唯一工作/标签 `lianxu_reply_accounting:$role`（与宿主取消路径一致）；`ReviewWakeWorker` 只入队不调模型，`ReplyAccountingWorker` 调模型前刷新宿主镜像。
- `BackupRepository.kt`：
  - `globalKeys` 纳入 `ToolboxPreferences.THEATER_KEY`、`ContactSchedule.WAKE/FOLLOW/CAP`，保留 `"local-update-receipt-v1"` 历史键校验（不引入更新器类）；`excludedPrefs` 加入 `ReplyAccountingQueue.LOCAL_PREFIX`、`ResearchJournal.PREFIX`、`ResearchDelivery.PREFIX`、`ChatLedger.PARTIAL_REASONING_PREFIX`，保留 `ROLE_MAP`/`FOLLOW_PREFIX`；`BackupRemapper` 支持 `role-card:`、`ChatImageOriginals.PREFIX`、研究/学习/旧卡等键；
  - 全量覆盖：`clearAll` 清空新表与除 `ToolRegistry.PREF` 外偏好，事务前先抓取本机 `ROLE_MAP*`，恢复后按 `remapRestoredRole` 映射历史角色（`deleting=true` 墓碑原值保留），保留 `ToolRegistry.PREF`；`BackupRemapper` 的 `eventMap`/`segmentMap` 只映射内层记录（`inner_events`/`inner_legacy`/`companion_receipts.inner_care_event_id` 与 `ReplyAccountingQueue` 段）；
  - `clearRole`：`TheaterRepository.clear(db,id)`、`research_tasks` 删除、`companionTables`（含 `inner_legacy`/`inner_events`/`inner_evidence`）与 `companion_vectors`、`memory_vectors`、`role-card:`/`ChatImageOriginals.PREFIX`/`ChatLedger.PARTIAL_REASONING_PREFIX`、角色资源与 `friends` 一并清理；
  - 备份 `validate` 拒绝宿主镜像配置（`require(!config.id.isHostModel())`）与 `embedding` 等新字段校验；导出不包含宿主镜像/密钥选择（`ModelVault.backup`）。
- `RoleArchiveRepository.kt`：角色包覆盖/恢复保持 `ResearchRuntime.cancelRole`、`ResearchDepot.clearRole`、`TheaterRepository.clear`、`inner_*`/`companion_vectors` 清理、`RoleArchiveScreen` 等同步；WebDAV 同步仍只解绑不复活。
- `Store.kt`：v24→v28 升级路径由新增 `LegacyV24UpgradeAndroidTest` 实测（见下）。

#### M1 · 8 条气泡分组私密通知与全路径脱敏

- `MessageNotifications.kt`：恢复/同步 2.0.0 `Batch(children, summary)`、`MAX_BUBBLES = 8`、`postPaced`、`post` 分组与按条排序、`cancelMessages`/`cancelForRole`/`cancel`、`targetMessageId(store, notice)`（`chat_turns.assistant_message_id` 解析未完成节奏通知锚点）；`builder`、`postTestBanner` 全部强制 `VISIBILITY_PRIVATE`（0 处 `VISIBILITY_PUBLIC`）；保留宿主 `lianxu_companion_messages_v2` 通道名，`ensureChannel` 只清理旧 `lianxu_companion_messages`，绝不删除宿主 `"companion_messages"` 通道。
- `ChatReplyNotifications.kt`：`Paced` / `post` / `savedReplyNotification` 全部走 `MessageNotifications.builder/postPaced/post`（`VISIBILITY_PRIVATE`），`Paced.intent` 与普通回复 Intent 均指向 `LianxuActivity`；保留 `Paced.finish(messageId)` 更新锚点、`Paced` 气泡计数与 `targetMessageId` 传递。
- `CompanionBackground.kt`（主动联系）通道保持 `lianxu_companion_messages_v2`、Intent 指向 `LianxuActivity`，使用 `MessageNotifications.build/post` 私密分组通知；`ChatRequestService.kt` 前台通知保持 `lianxu_chat_active_requests` + `VISIBILITY_PRIVATE` + `LianxuActivity`。
- `LianxuActivity.kt`：保留 `consumeNotification` 清除 `lianxu://` data 与 extras，通知跳转仍在 `HostPrivacyGate.Content` 解锁后的 `LaunchedEffect(vm.ready, notificationIntent)` 中消费，调用 `vm.notificationOpen(role, id)`；`MessageNotifications` 的 `role`/`message` extras 与测试横幅一致。

### 4. 宿主工具链适配（非业务改动）

- `MemoryTools.kt`：上游 2.0.0 在 `runLoop` 中同一工具循环内两次重复 `call.name == CompanionRecord.NAME`，在宿主 AGP 8.10.1 + Kotlin 2.2.21 编译出的 debug dex 上触发 ART `VerifyError`（`runLoop` 寄存器分配跨分支复用 `v7`：常量 1 被当成 Object 传给 `Intrinsics.areEqual`）。将两次判断提升为局部布尔 `isRecordCall`，语义不变，修正后的 debug APK 在 API 35 ART 上全部相关设备用例通过。

## 验证结果（本机真实执行）

| 验证项 | 真实结果 | 耗时 |
| --- | --- | --- |
| `git status -sb` / `git diff --check` | 分支 `feat/lianxu-2.0.13...origin/main [ahead 5]`；`app/` 0 改动；`git diff --check` 退出 0；`gradle/libs.versions.toml`、`lianxu/build.gradle.kts`、`app/build.gradle.kts` 0 改动 | - |
| 静态红线 | `VISIBILITY_PUBLIC` 0 处；删除宿主 `companion_messages` 通道 0 处（仅删除旧 `lianxu_companion_messages`）；`LocalActivity` 0 处；`Klead`/`prof18` 0 处；`Math.multiplyExact` 5 处全部使用长整数字面量（`2L`/`4L`/`4096L`）；`CookieManager`/`ServiceWorkerController` 仅存在于 `BrowserRenderService.kt`（`:lianxu_web` 独立进程内） | - |
| `:app:assembleDebug :app:compileDebugAndroidTestKotlin :lianxu:compileDebugAndroidTestKotlin` | `BUILD SUCCESSFUL`；宿主 Debug APK 与双模块 AndroidTest Kotlin 编译通过 | 51s |
| `:lianxu:testDebugUnitTest` | 120 个测试类、**860/860** 全部通过，0 失败/错误/跳过（JUnit XML 用例累计 104.514s）；含新增 45 个上游 2.0.0 JVM 测试类（三协议、Research*、Theater/Keepsake/InnerEvents/RoleCard/ReplyBubbleDeletion/StickerSuggestions/VoiceReveal 等）及 `HostModelPolicyTest` 新增的 `hostMirrorsDeriveSafeProviderProtocolAndEmbeddingFlag` | 1m 52s |
| `:lianxu:lintDebug` | `BUILD SUCCESSFUL`，**0 errors、26 warnings、1 hint**；较首批 25 warnings 增加 1 条 warning：`ChatFrost.kt` `AnnotateVersionCheck`（`@ChecksSdkIntAtLeast(api=Build.VERSION_CODES.S)`），另增 1 条 hint：`ResearchChatUi.kt` `AutoboxingStateCreation`；其余为既有 ExifInterface/LocalContextResourcesRead/ModifierParameter/StaticFieldLeak/UsableSpace/UseKtx 类别 | 5m 21s |
| 设备 DB/迁移/备份组（Batch A/B） | `LegacyV24UpgradeAndroidTest` 1/1（v24→v28：恢复 research/theater/inner 表与 v27 列、迁移 `DailyPlanSettings` 为 `proactive-silence`/`proactive-cap`、`inner_legacy` 标记、旧消息保留、Theater 可用）；`CompleteBackupAndroidTest` 29/29、`RoleArchiveAndroidTest` 16/16、`RoleDeletionUiTest` 4/4、`ResearchBackupInteropTest` 1/1、`HostModelBackupAndroidTest` 3/3（首轮 58 项中 53 通过、5 失败；修复后 `CompleteBackupAndroidTest` 与 `HostModelConfigUiTest` 在 68 项复测及单项复跑全部通过） | Batch A 2m 12s；Batch B 2m 50s |
| 设备三协议与宿主模型镜像 | `ModelConfigTest` 7/7（含 `LocalTlsMock` 实 HTTPS 目录/鉴权/错误/新服务商）、`ModelConfigUiTest` 21/21、`ModelConfigDuplicateUiTest` 5/5、`HostModelConfigUiTest` 3/3（审核/复制拒绝/宿主行不可编辑与用途选择）、`HostModelBackupAndroidTest` 3/3 | 含于 Batch A/B；HostModelConfigUiTest 单独 26s |
| 设备通知与主动联系/日程 | `ChatReplyNotificationTest` 14 项中 13 通过、1 跳过、0 失败（`disabledNotificationsKeepSavedReply` 按 `assumeFalse` 跳过，需关闭通知权限的专用运行；6 气泡分组/8 气泡截断/删除联动/锁屏 PRIVATE/通道迁移/点击打开 LianxuActivity 全部通过）；`ContactScheduleAndroidTest` 11/11、`ContactRhythmUiTest` 1/1、`MessageBannerGuideUiTest` 4/4 | ChatReply 2m 14s；Contact 组 30s |
| 设备 2.0.0 新功能（小剧场/纪念册/轻日记/角色卡/隔离复核） | `TheaterStorageTest` 1/1、`TheaterStreamingAndroidTest` 2/2、`TheaterUiTest` 3/3、`KeepsakeUiTest` 1/1、`InnerDiaryUiTest` 2/2、`InnerReviewUiTest` 2/2、`RoleCardAndroidTest` 5/5、`BrowserRendererDeviceTest` 1/1、`KeepsakeMotionTest` 1/1（在干净启动 `-memory 2048` 的 AVD 上通过；默认 1536M AVD 在 `darkSignatureMovesThenRests` 连续截图像素比较时曾导致 qemu 退出） | 小剧场/纪念册首批 1m 36s（7 通过后模拟器被 qemu OOM 退出）；余 10 项 1m 3s；KeepsakeMotion 27s |
| 设备 2.0.0 新功能（气泡删除/表情联想/语音连播） | `ChatDeletionAndroidTest` 7/7、`ChatDeletionUiTest` 6/6、`StickerSuggestionsUiTest` 1/1、`V134VoiceAndComposerAndroidTest` 9/9、`PacedStickerReplyUiTest` 4/4，共 27/27 通过 | 1m 2s |
| 模拟器收尾 | 两次启动均使用 `lianxu-test35`（API 35 x86_64，SwiftShader，无窗口）；`wm size`/`wm density` 为 Physical 1080x2400/420（未设置 override）；三项动画设置 0；已执行 `adb emu kill`，`adb devices` 为空、无 qemu 进程 | - |

> 设备测试过程说明：首次 D1 批次在默认 1536M RAM AVD 上执行到 `KeepsakeMotionTest.darkSignatureMovesThenRests` 时模拟器进程退出（`device offline`，其余 7 项已通过）；干净重启并显式 `-memory 2048` 后单独复跑通过。另 `ChatReplyNotificationTest` 首次运行在修复 `MemoryTools` 前触发 debug dex 的 ART `VerifyError`，提升重复判断后 14 项均无失败。所有最终验证均基于同一份最终源码。

## 未覆盖边界与需主策划注意的点

1. 本批改动**未 commit、未 push**，全部留在工作区待审。
2. 未跑 `:app:testDebugUnitTest`（本批 `:app` 0 改动，按定向快车道只做双模块编译）；公网实测未执行（博查/Tavily/真实模型供应商/MCP/Anthropic/Responses 均用本地合成 fixture 或 JVM 协议单测覆盖）；API 26–28 真机与 `BrowserApi26CompatibilityTest` 未跑。
3. 仅运行任务要求的定向设备类（共 165 个 `@Test` 方法分布在 28 个类）；其余已有 androidTest 类只做编译检查，未在本轮重新执行。
4. `KeepsakeMotionTest` 在 1536M RAM AVD 上触发 qemu 退出（疑似 SwiftShader/模拟器内存压力，已用 2048M 干净 AVD 复跑通过）；`ChatReplyNotificationTest.disabledNotificationsKeepSavedReply` 按 `assumeFalse` 跳过（需先撤销通知权限的独立运行）。
5. `ChatImagesAndroidTest`/`ChatImagesUiTest`/`ChatVideosAndroidTest`/`ChatVideosUiTest`/`MemoryPortTest` 等历史类保持宿主既有合成 client/裁剪版本并通过编译，未重新恢复上游 loopback TLS 设备用例；新增 45 个上游 JVM 测试与所需新设备测试已纳入。
6. `MemoryTools.kt` 的 `isRecordCall` 局部变量提升是宿主 AGP 8.10.1 D8/Kotlin 2.2.21 的 workaround（避免 debug dex ART VerifyError），未改变业务语义；如后续升级构建工具链可再评估是否回退为上游原写法。

## 本批改动文件清单（相对 HEAD = `4664d1a3`，含未跟踪文件）

### 修改（254）

- `lianxu/src/androidTest/java/app/lianxu/independent/BackupUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/BrowserPublicChatTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/BrowserResearchJourneyTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/BrowserResearchPermissionTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ChatImagesAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ChatReplyNotificationTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ChatReplyStreamingUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ChatSummaryGuardUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ChatTimelineUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ChatVideosAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/CloseoutAcceptanceUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/CompanionPageUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/CompanionPipelineAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/CompleteBackupAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ContactWakeAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/HostModelConfigUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/InnerWorldUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/InteriorPagesUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/InterruptedHistoryAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/LearningRecordsUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryAudit012UiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryBatchFailureUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryPortTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryRulesUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemorySummaryGuardAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryUiSeedAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryV2UiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryVectorTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MockChatFixture.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ModelConfigDuplicateUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ModelConfigTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ModelConfigUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MoodHeroUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MoonLayoutUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MotionControlsUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ProcessingUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ReceivedChatColdProcessTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ReceivedChatReplyAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ReferenceStampAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/RelationshipAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/RelationshipUiAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ReplyAccountingAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ReplyDelayUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ResearchJourneyTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ResearchLedgerAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ResearchRuntimeIntegrationTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/RetiredRelationshipAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/RoleArchiveAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/RoleCausalAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/RoleCreationPolishUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/RoleStickerUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/SettingsHierarchyTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/StickerIntegrationTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/StickerScaleTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/StickerStorageTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/StickerWallUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/SystemBarContrastUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ToolRegistryIntegrationTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ToolboxNativeAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ToolboxStage2UiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ToolboxUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/UnifiedReceiptStripTest.kt`
- `lianxu/src/main/AndroidManifest.xml`
- `lianxu/src/main/java/app/lianxu/independent/AdaptiveContext.kt`
- `lianxu/src/main/java/app/lianxu/independent/AgentRecallTools.kt`
- `lianxu/src/main/java/app/lianxu/independent/AppMutationGate.kt`
- `lianxu/src/main/java/app/lianxu/independent/AppServices.kt`
- `lianxu/src/main/java/app/lianxu/independent/AppState.kt`
- `lianxu/src/main/java/app/lianxu/independent/AppTheme.kt`
- `lianxu/src/main/java/app/lianxu/independent/BackupArchive.kt`
- `lianxu/src/main/java/app/lianxu/independent/BackupImportCard.kt`
- `lianxu/src/main/java/app/lianxu/independent/BackupPageComponents.kt`
- `lianxu/src/main/java/app/lianxu/independent/BackupPasswordDialog.kt`
- `lianxu/src/main/java/app/lianxu/independent/BackupRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/BackupSheets.kt`
- `lianxu/src/main/java/app/lianxu/independent/BasicDiagnosticFields.kt`
- `lianxu/src/main/java/app/lianxu/independent/BilibiliAdapter.kt`
- `lianxu/src/main/java/app/lianxu/independent/BreezeStudioScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/BreezeVoiceConnectSheet.kt`
- `lianxu/src/main/java/app/lianxu/independent/BreezeVoiceSettings.kt`
- `lianxu/src/main/java/app/lianxu/independent/BrowserPageRenderer.kt`
- `lianxu/src/main/java/app/lianxu/independent/BrowserRenderService.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatBubbleSpeech.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatCapsuleMotion.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatFailureGuidance.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatImageRoute.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatImageUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatLedger.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatMessageMenu.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatNotificationHint.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatProtocol.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatReasoningPanel.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatReceiptStrip.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatReplyNotifications.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatReplyPreview.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatSummaryBanner.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatTimeline.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatTimelineNode.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatToolActivity.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatTurnControls.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatUnread.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatVideoUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatVoiceBubble.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatVoiceDelivery.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionBackground.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionBirds.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionChatUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionContracts.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionModel.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionPrompt.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionRecallBudget.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionRecord.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/ContactFailures.kt`
- `lianxu/src/main/java/app/lianxu/independent/ContactTime.kt`
- `lianxu/src/main/java/app/lianxu/independent/ContactWake.kt`
- `lianxu/src/main/java/app/lianxu/independent/ConversationRunner.kt`
- `lianxu/src/main/java/app/lianxu/independent/DailyContact.kt`
- `lianxu/src/main/java/app/lianxu/independent/Domain.kt`
- `lianxu/src/main/java/app/lianxu/independent/ExternalToolbox.kt`
- `lianxu/src/main/java/app/lianxu/independent/FirstEncounterDoor.kt`
- `lianxu/src/main/java/app/lianxu/independent/HostModelBridge.kt`
- `lianxu/src/main/java/app/lianxu/independent/HostRoleBridge.kt`
- `lianxu/src/main/java/app/lianxu/independent/HttpsModelClient.kt`
- `lianxu/src/main/java/app/lianxu/independent/HttpsTextChatClient.kt`
- `lianxu/src/main/java/app/lianxu/independent/ImagePolicy.kt`
- `lianxu/src/main/java/app/lianxu/independent/InnerWorldScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/JointExperience.kt`
- `lianxu/src/main/java/app/lianxu/independent/LearningRecords.kt`
- `lianxu/src/main/java/app/lianxu/independent/LearningRecordsScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/LianxuActivity.kt`
- `lianxu/src/main/java/app/lianxu/independent/LianxuMotionControls.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryBatchRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryChatJump.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryDeletion.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryEmbeddingLimits.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryEngine.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryExperience.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryForgetting.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryRecall.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryReferenceHistory.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryRepairFeedback.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryRules.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryRulesScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemorySummaryGuard.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryTimeline.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryTools.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryVectorIndex.kt`
- `lianxu/src/main/java/app/lianxu/independent/MessageNotifications.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelAccess.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelConfig.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelConfigScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelConfigState.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelEditorActions.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelTokenPolicy.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelVault.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelVaultCache.kt`
- `lianxu/src/main/java/app/lianxu/independent/MoodHero.kt`
- `lianxu/src/main/java/app/lianxu/independent/NetworkToolbox.kt`
- `lianxu/src/main/java/app/lianxu/independent/OnDemandBrowser.kt`
- `lianxu/src/main/java/app/lianxu/independent/OrderedAssistantBubbles.kt`
- `lianxu/src/main/java/app/lianxu/independent/OrderedChatReply.kt`
- `lianxu/src/main/java/app/lianxu/independent/PencilNavigation.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProactiveMaterial.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProcessEvidence.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProcessingData.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProcessingRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProcessingScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProfileScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProviderCatalog.kt`
- `lianxu/src/main/java/app/lianxu/independent/PublicWebTransport.kt`
- `lianxu/src/main/java/app/lianxu/independent/PurposeOptions.kt`
- `lianxu/src/main/java/app/lianxu/independent/PurposeSelection.kt`
- `lianxu/src/main/java/app/lianxu/independent/QuietHoursSettings.kt`
- `lianxu/src/main/java/app/lianxu/independent/RecallReceiptGroups.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReceivedChatReply.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReferenceStamp.kt`
- `lianxu/src/main/java/app/lianxu/independent/RelationshipParameterCard.kt`
- `lianxu/src/main/java/app/lianxu/independent/RelationshipRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/RelationshipScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyAccounting.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyAccountingQueue.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyDelay.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyDelaySheet.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyDelivery.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyPacing.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchBackup.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchChatUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchRuntime.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchTasks.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReviewBatchModel.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleArchiveRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleArchiveScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleAssets.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleConsistency.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleCreationGuide.kt`
- `lianxu/src/main/java/app/lianxu/independent/RolePlanner.kt`
- `lianxu/src/main/java/app/lianxu/independent/RolePromptsScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleSearchScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleStateProjection.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleUnderstanding.kt`
- `lianxu/src/main/java/app/lianxu/independent/SendSticker.kt`
- `lianxu/src/main/java/app/lianxu/independent/SettingsDirectory.kt`
- `lianxu/src/main/java/app/lianxu/independent/SourceChanges.kt`
- `lianxu/src/main/java/app/lianxu/independent/SseStreamGuard.kt`
- `lianxu/src/main/java/app/lianxu/independent/StickerBackup.kt`
- `lianxu/src/main/java/app/lianxu/independent/StickerCandidates.kt`
- `lianxu/src/main/java/app/lianxu/independent/StickerLabels.kt`
- `lianxu/src/main/java/app/lianxu/independent/StickerWall.kt`
- `lianxu/src/main/java/app/lianxu/independent/Store.kt`
- `lianxu/src/main/java/app/lianxu/independent/StructuredModelCall.kt`
- `lianxu/src/main/java/app/lianxu/independent/StructuredResponsePolicy.kt`
- `lianxu/src/main/java/app/lianxu/independent/SystemGuideSheet.kt`
- `lianxu/src/main/java/app/lianxu/independent/ThinkingFields.kt`
- `lianxu/src/main/java/app/lianxu/independent/ToolArgumentDiagnosis.kt`
- `lianxu/src/main/java/app/lianxu/independent/ToolRegistry.kt`
- `lianxu/src/main/java/app/lianxu/independent/ToolboxNetwork.kt`
- `lianxu/src/main/java/app/lianxu/independent/ToolboxPreferences.kt`
- `lianxu/src/main/java/app/lianxu/independent/ToolboxScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/UiComponents.kt`
- `lianxu/src/main/java/app/lianxu/independent/VoiceLibrary.kt`
- `lianxu/src/main/java/app/lianxu/independent/WholeImageDelivery.kt`
- `lianxu/src/test/java/app/lianxu/independent/BackupArchiveTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ChatTimeLabelsTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ChatUnreadTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/CompanionPromptTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/CompanionSendPromptTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/CompanionThinkingLanguageTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/CompanionTimeReferenceTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ContactContinuationTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ContactTimeTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/DailyContactTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/HostModelPolicyTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/InnerWorldProjectionTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/JointReplyPlanningTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/MemoryRecallTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/MessageNotificationsTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/MessageResendTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/OperationDiagnosticTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/OrderedChatReplyTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/RecentProactiveQueryTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ReplyAccountingTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ReplyContractWordingTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ReplyDeliveryTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ReplyLedgerTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ReplyPacingTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchDispatchTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchModelRequestTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/SendStickerTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/StickerCandidatesTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/StickerPromptTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ToolboxNetworkTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/UserPersonaTest.kt`

### 删除（8）

- `lianxu/src/androidTest/java/app/lianxu/independent/DailyPlanUiTest.kt`
- `lianxu/src/main/java/app/lianxu/independent/DailyPlanUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/DailyPlanner.kt`
- `lianxu/src/main/java/app/lianxu/independent/ImmediateContact.kt`
- `lianxu/src/main/java/app/lianxu/independent/JointControl.kt`
- `lianxu/src/test/java/app/lianxu/independent/ContactExposureTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ContactToolContractTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/StopRemindingTest.kt`

### 新增（129）

- `lianxu/src/androidTest/java/app/lianxu/independent/ChatDeletionAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ChatDeletionUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ChatVoiceTestFixtures.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ContactRhythmUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ContactScheduleAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/HistoricalBlockFixture.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/InnerDiaryUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/InnerReviewUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/KeepsakeMotionTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/KeepsakeUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/LegacyTestTable.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/LegacyV24UpgradeAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/LoopbackTls.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/PacedStickerReplyUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/RoleCardAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/StickerSuggestionsUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/SyntheticBreezeAccount.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/TheaterStorageTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/TheaterStreamingAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/TheaterUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/V134VoiceAndComposerAndroidTest.kt`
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
- `lianxu/src/main/java/app/lianxu/independent/AnthropicWire.kt`
- `lianxu/src/main/java/app/lianxu/independent/AppointmentTool.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatComposerBar.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatDeletionUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatFrost.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatImageOriginals.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatJumpBottom.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatQuickSwitches.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatToolPanel.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatTopBar.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionPerch.kt`
- `lianxu/src/main/java/app/lianxu/independent/ContactRhythmUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/ContactSchedule.kt`
- `lianxu/src/main/java/app/lianxu/independent/DefaultAvatarPicker.kt`
- `lianxu/src/main/java/app/lianxu/independent/FollowupTail.kt`
- `lianxu/src/main/java/app/lianxu/independent/InnerArchive.kt`
- `lianxu/src/main/java/app/lianxu/independent/InnerDiary.kt`
- `lianxu/src/main/java/app/lianxu/independent/InnerEvents.kt`
- `lianxu/src/main/java/app/lianxu/independent/KeepsakeBookScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/KeepsakeRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/LocalWeatherSky.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelInputValues.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelPageUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/QuickReplyDelay.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyBubbleDeletion.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchArticle.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchDelivery.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchDepot.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchInline.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchMedia.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchPacing.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchProgress.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchReading.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchReplyContext.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResponsesWire.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleCard.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleCardScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/SoftButtons.kt`
- `lianxu/src/main/java/app/lianxu/independent/SoftPress.kt`
- `lianxu/src/main/java/app/lianxu/independent/StickerBracketFallback.kt`
- `lianxu/src/main/java/app/lianxu/independent/StickerSuggestions.kt`
- `lianxu/src/main/java/app/lianxu/independent/TheaterPrompt.kt`
- `lianxu/src/main/java/app/lianxu/independent/TheaterRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/TheaterScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/VoiceReveal.kt`
- `lianxu/src/main/java/app/lianxu/independent/WeatherWash.kt`
- `lianxu/src/test/java/app/lianxu/independent/AnthropicWireTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/AvatarBitmapCacheTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ChatJumpBottomTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ChatQuickSwitchesTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/CompanionPromptLayoutTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/CompanionRecallBudgetEventTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ContactProtocolTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/EmptyNormalCompletionTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/HttpUsageTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/HttpsModelClientTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/InnerEventsTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/KeepsakeTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/MemoryStagePlanTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/MemoryVectorIndexTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/MemoryWrittenReferenceTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/MixedPresentationTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/MixedToolBatchWireTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/PerchBendTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/PromptContinuityContractTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ReplyBubbleDeletionTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchArticleTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchDepotTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchImagesTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchPacingTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchProgressTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchQueryFactsTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchReadingBlockTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchReadingTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchReplyCompactTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchReplyContextTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchReplyToolsTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchSameTurnContractTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResponsesWireTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/RoleCardTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/StickerBracketFallbackTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/StickerSuggestionsTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/StreamIdleTimeoutTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/TheaterStreamTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/TheaterTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/V134VoiceRevealAndChainTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/V135ChatPerfAndUnreadTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/V136TimeDividerAndQuoteStickerTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/V138VoiceHistoryNoteTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/V139MemorySearchAndFilterTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/V140ReceiptAndMemoryPolishTest.kt`
- `openspec/changes/lianxu-2.0.13-batch-two/tasks.md`
