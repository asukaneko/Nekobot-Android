# 恋叙 2.0.13 第 1 批（宿主对齐 `feat/lianxu-2.0.13`）

## 基线和工作分支

- Nekbot 工作区：`D:\nekbot\development\main`，`git fetch origin` 后 `origin/main = 22ba6a23`（v0.9.5）。
- 保留原分支 `feat/lianxu-1.0.8`（`63257ed9`）不动；新建并切换到 `feat/lianxu-2.0.13`。
- 已依次 cherry-pick 四批 1.0.8 提交，保留为历史前 4 个提交：`08e5c3cc`（第一批）、`5f58c3dd`（第二批）、`81749082`（第三批）、`07c4d706`（第四批）。本文件对应的第 1 批改动已完成主策划复核后的 3 项 P0 修复，并在 `feat/lianxu-2.0.13` 本地提交（未 push）。
- `:app` 运行时业务代码 0 改动（`git status` 中 `app/` 为 0 项；`git diff --stat -- app` 为空）。

## 本批内容

### 1. 依赖配置（仅 `:lianxu`，零拉升宿主工具链）

- `gradle/libs.versions.toml`：新增 `ksoup = "0.2.5"`；新增 `libs.ksoup`（`com.fleeksoft.ksoup:ksoup:0.2.5`）、`libs.okhttp.mockwebserver` / `libs.okhttp.tls`（复用 `okhttp = 4.12.0`）、`libs.androidx.work.testing`（复用 `work = 2.9.1`）。
- `lianxu/build.gradle.kts`：`implementation(libs.okhttp)`、`implementation(libs.ksoup)`；`testImplementation(libs.okhttp.mockwebserver)`、`testImplementation(libs.okhttp.tls)`；`androidTestImplementation(libs.okhttp.tls)`、`androidTestImplementation(libs.androidx.work.testing)`。
- 未引入 `okhttp:5.5.1`、`ksoup:0.2.6`、`klead:1.0.2`；`:lianxu` `compileSdk = 36`、宿主 `composeBom = 2025.11.00`、`kotlin = 2.2.21` 未改动。
- 许可：`lianxu/src/main/assets/licenses/Ksoup-MIT.txt`、`Network-Apache-2.0.txt`（当前实际使用的 Ksoup 与 OkHttp 许可）；没有加入未使用的 Klead 许可说明；保留 `MaShanZheng-OFL.txt`。

### 2. OkHttp 4.12 适配

- `PublicWebTransport.bytes`、`BrowserNetworkGate.readBody/fetchWithRedirects`、`ToolboxNetwork.read`、`ReadOnlyMcp.session/Connection.rpc` 全部按 OkHttp 4.12 的 `Response.body: ResponseBody?` 做空值保护。
- 测试侧 `ToolboxNetworkTest` 使用显式 `object : Dns`；`BrowserPublicProbeTest` 改为显式 `object : Dns`（并加 `@Ignore` 手动公网探针）。
- `okhttp-tls`、`mockwebserver` 测试依赖落在 `:lianxu`，不改变宿主解析结果。

### 3. `ArticleExtractor` 替换 Klead

- 新增 `lianxu/src/main/java/app/lianxu/independent/ArticleExtractor.kt`：基于 Ksoup 0.2.5，清理 script/style/nav/aside/header/footer/form/template/隐藏元素等噪声，按 Readability 启发式给候选容器打分并选取主正文，输出 `title`、简洁 `markdown`、抽取后的 `html`。
- 正文中的 `ul`/`ol` 列表（包括 `h2–h6` 下方的章节列表）现在正常保留并输出到 Markdown 与 HTML；Markdown 渲染时若列表项文本（`length >= 2`）已在前文出现则跳过该项以去重，HTML 仍保留完整列表，`ToolboxNetwork.restoreArticleLists` 继续负责原 HTML 参考列表补齐与去重。
- `ToolboxNetwork.extractPage` 的唯一一行 `Klead.parseHtml(...)` 已替换为 `ArticleExtractor.extract(html, url)`；`Klead` 相关 import 和依赖全部移除。`ToolboxNetworkTest` 15 项（含新增 `<div class="content"><h2>步骤</h2><ul>...</ul></div>` 列表保留用例、GB18030、无脚本壳页、参考列表保留且不重复/不含噪声）全部通过。

### 4. WebView 独立子进程物理隔离（P0）

- `lianxu/src/main/AndroidManifest.xml` 注册 `app.lianxu.independent.BrowserRenderService`：`android:exported="false"`、`android:process=":lianxu_web"`；已核对宿主合并清单生成同名服务。
- `BrowserPageRenderer.kt` 的 `SystemBrowserPageRenderer` 改为绑定 `:lianxu_web` 服务：父进程保留 `BrowserNetworkGate`/`PublicWebTransport` 做公开 HTTPS 校验、重定向、DNS/IP 限制、预算与测试注入；子进程 WebView 的所有资源请求通过自定义 Binder 事务回传父进程取数（大响应 >96KB 走 app cache 临时文件，避免 Parcel 上限），父进程不创建、不修改任何 WebView。并发 Binder 线程池下临时文件序列号改为 `AtomicInteger(0)` + `incrementAndGet()`，不再共享普通 `Int`；`render()` 在 20s 等待超时/异常退出时通过 `try/catch` 确保 `cleanup()`，且 `cleanup()` 置空 `connection`/`ipcDir` 可安全重复调用。
- 新增 `BrowserRenderService.kt`：仅当 `Application.getProcessName()`/running process 为 `<package>:lianxu_web` 才初始化；首次创建 WebView 前调用 `WebView.setDataDirectorySuffix("lianxu_research")`（API 28+ 守卫，并捕获重复调用异常）；随后仅在子进程内 `CookieManager.setAcceptCookie(false)`、拦截 `ServiceWorkerController`，并配置 `blockNetworkLoads=true`、禁用文件/内容访问/DOM Storage/数据库/地理位置/多窗口/混合内容等；使用 Messenger 上报 OPENED/GONE/DONE/ERROR；子进程绑定失败、崩溃、无响应、超时或返回不可用错误时抛出 `BrowserReadUnavailable`/`BrowserRendererLost`，由 `OnDemandBrowser` 重试/收敛，并在 `ToolRegistry.read` 回退到静态 HTTP 抽取，绝不回退主进程 WebView。
- `BrowserRendererDeviceTest` 改写为隔离断言：用可注入 `wire` 的合成页面渲染成功并返回正文，断言主进程 Activity 内容层没有任何 WebView、主进程 `CookieManager.acceptCookie()` 保持 `true`、预先写入的 `host_session=keep` Cookie 原样保留；测试后恢复原始页面文本。logcat 中实测子进程为 `app.lianxu.independent.test:lianxu_web`。
- `BrowserPublicProbeTest` 加 `@Ignore("手动公网探针...")`，离线 CI 不会执行。

### 5. 独立版更新器首批彻底剥离

- 删除：`ReleaseManifest.kt`、`ReleaseCheck.kt`、`NewReleaseDialog.kt`、`LocalUpdates.kt`、`UpdatesPresentation.kt`、`LocalUpdateNotice.kt`、`UpdatesContent.kt`、`UpdateCheckUiTest.kt`、`UpdatesMetadataUiTest.kt`、`ReleaseCheckTest.kt`、`ReleaseManifestTest.kt`、`UpdatesPresentationTest.kt`、`UpdateVersionMatchTest.kt`。
- `AppServices` 移除 `releaseFeed`；`SettingsDirectory` 移除检查更新/更新说明入口并保留宿主「关于日常陪伴」文案与版本展示；`AppInformation` 移除独立仓库链接与 `LocalUpdateRepository`，保留 `InstalledBuild`（并把版本标签扩展移到此处）；`LianxuActivity`/`MainActivity` 移除 `LocalUpdateNotice` 与 `settings-updates` 路由；`ProcessEvidence` 移除 `settings-updates` 页面白名单。
- 备份读入保留历史偏好键 `local-update-receipt-v1` 兼容（`globalKeys` 接受，校验长度 <=200，忽略其内容）。
- 多个旧测试中对更新弹窗/更新说明的清理和断言已同步移除；新增的 `BilibiliPluginLiveUiTest` 同步清理并加 `initializeTestModule`。

### 6. 宿主模型镜像、`ModelPurpose.RESEARCH` 与防误清 `FLAG_SECURE`

- 核对 `ModelPurpose.RESEARCH`：`ModelAccess.researchCredential/researchCurrent` 以 RESEARCH 为空回退 CHAT；`HostModelSync.refresh` 仍只同步 CHAT/EMBEDDING 跟随，`InvalidSelections` 保护保持；镜像编辑/复制/删除/备份/恢复前拦截均保留（`HostModelBridge.kt`、`DuplicateModelName.kt`、`ModelConfigScreen.kt`、`ModelConfigState.kt`、`ModelVault.kt`、`BackupRepository.kt`）。
- `ModelConfigScreen` 进入时记录 `hostHadSecure`（读取 `window.attributes.flags` 的 `FLAG_SECURE`）；`reveal` 或 `hostHadSecure` 时加标志，隐藏密钥/离开页面仅当 `!hostHadSecure` 时清除，绝不误清宿主防截屏。
- 适配 `ModelConfigState` 冷启动目录加载：保留 `HostModelSync.refresh` 与 `hostPurposes`，同时接受上游 `loadDirectory/onlyIfChanged/readError/vaultVersion` 逻辑；宿主模型保存/删除/设为默认/选用途的只读拦截保持。

### 7. 角色删除/恢复、查资料取消与任务清理、通知 M1

- 新增 `ResearchRuntime.cancelRole/cancelAll`（和 `ResearchTasks.deleteRole/clearAll`）：取消对应角色的 `research-<id>`/`research-receipt-<id>` WorkManager 唯一任务、活跃 `active` 协程、`sourceJobs` 与 `OnDemandBrowser` 页面/任务；删除角色 `research_tasks`，并在无其他角色使用同一后端时清理 `research_disabled`；全量恢复清空 `research_tasks`/`research_disabled`。
- `HostRoleBridge.clearLocal`、`BackupRepository.deleteRole`、`BackupRepository.commit`（单角色/全量覆盖）、`RoleArchiveRepository.commit`（覆盖导入）均在停角色/清数据前调用 `cancelRole`/`cancelAll`；`BackupRepository.clearRole` 额外显式删除该角色 `research_tasks`。
- 全量流式备份恢复：保持清表前读取本机 `ROLE_MAP*`，事务内按历史角色 ID `remapRestoredRole`（`deleting=true` 原值保留），合并上游 `StickerBackup.restore(..., newStickerFiles, ...)`、`ToolRegistry.restoreBuiltin` 与 `clearAll` 保留 `ToolRegistry.PREF`；合并后的 `clearAll` 同时清空 `research_tasks`/`research_disabled` 并保留 `ToolRegistry.PREF`。
- 通知 M1：查资料/聊天/主动通知继续走 `lianxu_companion_messages_v2`、`VISIBILITY_PRIVATE`、锁屏脱敏，`ChatReplyNotifications` 新增 `(store, role, anchor, messageId, reading)` 重载但 PendingIntent 仍指向 `LianxuActivity`；`LianxuActivity` 在 `HostPrivacyGate.Content` 解锁后再消费通知跳转；`MessageNotifications` 只清理旧通道 `lianxu_companion_messages`，绝不删宿主 `companion_messages`。
- 同步上游其余本批功能：DB v25 `research_tasks`/`research_disabled`、博查/Tavily/静态正文/只读 MCP/哔哩哔哩匿名只读适配、查资料阶段胶囊与来源回执、三步模型配置耗时显示、内心记忆概览/时间线、长存档记忆检索线程调度与中文日期宽容、长按朗读/模型复制等。

### 8. 测试与资产对齐说明

- 上游本批新增的测试/测试夹具已迁入 `lianxu/src/androidTest`、`lianxu/src/test`（见下方新增文件清单）；`RoleDeletionUiTest` 按宿主 `initializeTestModule` + `LianxuActivity` 适配后纳入回归。
- 上游基线中有而 Nekbot 基线未包含的旧测试（如 `GoMemoryRealUiTest`、`ProviderExpansionAndroidTest`、`ControlledGoTimeReferenceTest`、`SelectedModelTestAccess` 等）没有重新引入；`MainActivity.kt` 仅保留宿主适配的顶层 `Lianxu(vm)` 委托包装，供 Compose 测试调用，不再恢复独立 `MainActivity`。
- `ModelConfigTest` 依赖的合成 TLS 测试包 `localhost-test.p12` 用 JDK keytool 重新生成（password 为测试约定 `synthetic-test-only`，仅作本地合成 TLS mock，不是真实密钥）。
- 新增 `BrowserRenderService` 在子进程内调用 `WebView.setDataDirectorySuffix` 仅在 API 28+ 执行（API 26/27 仍进入隔离进程，行为由进程隔离与 Cookie/ServiceWorker 关闭保证）；`:app` 侧无任何 WebView 调用。

### 9. 主策划复核后本轮 P0 修复（3 项）

1. **P0-1 · `ArticleExtractor` 章节列表保留**：移除 `extract()` 中 `main.select("ul, ol").filter { previousElementSibling in h2–h6 }.forEach { remove() }` 的整段删除逻辑，并移除 `toMarkdown()` 中 `heading !in setOf("h2".."h6")` 跳过列表的分支；正文 `ul/ol` 正常输出。为兼容既有 publicArticle 唯一性断言，`toMarkdown()` 对列表项增加“已在前文出现（`length >= 2 && out.contains(text)`）则跳过”的去重；HTML 仍保留完整列表。`ToolboxNetworkTest` 新增 `contentDivArticleKeepsHeadingLists`（`<div class="content"><h2>步骤</h2><ul>…</ul></div>`），原有 `publicArticleRetainsItsReferenceListWithoutRepeatingItOrIncludingNavigation` 继续通过。
2. **P0-2 · `BrowserPageRenderer` Binder 并发临时文件竞态**：`BrowserFetchBinder.sequence` 由 `Int` 改为 `AtomicInteger(0)`，临时文件名改用 `sequence.incrementAndGet()`；`render()` 对 `withTimeoutOrNull(20_000L) { result.await() }` 包裹 `try/catch`，超时或异常时确保 `cleanup()` 并重新抛出，`cleanup()` 置空 `connection`/`ipcDir` 避免重复释放。
3. **P0-3 · `LianxuActivity` 解锁后再绑定 `OnDemandBrowser`**：移除 `LianxuActivity.onStart()` 的 `OnDemandBrowser.attach(this)` 与 `LianxuActivity.onStop()` 的 `detach`；在 `privacy.Content { ... }` 内部的 `Lianxu(vm, ::returnToHost)` composable 中新增 `val host = this` 与 `DisposableEffect(lifecycle)`：注册 `LifecycleEventObserver` 处理 `ON_START` → `attach(host)`、`ON_STOP` → `detach(host)`；若进入组合时 lifecycle 已处于 `STARTED` 及以上则立即 `attach(host)`；`onDispose` 移除 observer 并 `detach(host)`；保留 `onDestroy()` 兜底 `detach(this)`。未解锁时 `Lianxu` 不进入组合，后台查资料不会拉起 `:lianxu_web`。

## 验证结果（本机真实执行）

| 验证项 | 真实结果 | 耗时 |
| --- | --- | --- |
| `git status -sb` / `git diff --check` | 分支 `feat/lianxu-2.0.13...origin/main [ahead 4]`；`app/` 0 改动；`git diff --check` 退出 0 | - |
| `:app:dependencies --configuration releaseRuntimeClasspath` + dependencyInsight | `kotlin-stdlib:2.2.21`（冲突解析最高 2.2.21）、`kotlinx-coroutines-core/android:1.9.0`、`kotlinx-serialization-core:1.7.3`、`okhttp:4.12.0`（4.12.0/3.14.9/3.12.12 冲突取 4.12.0）、`com.fleeksoft.ksoup:ksoup/ksoup-android:0.2.5`；全图无 `5.5.1` / `0.2.6` / `klead` / coroutines `1.11.0` / serialization `1.12.*` | Gradle 任务成功（配置缓存后的 dependencyInsight 约数秒） |
| `:app:assembleDebug :app:compileDebugAndroidTestKotlin :lianxu:compileDebugAndroidTestKotlin` | `BUILD SUCCESSFUL`；Debug APK 与两模块 AndroidTest Kotlin 编译通过 | 1m 25s（整条 Gradle 命令；含 UP-TO-DATE 检查） |
| `:lianxu:testDebugUnitTest --rerun` | 首批交付时 78 个测试类、484/484 通过，0 失败/错误/跳过（JUnit XML 用例累计 110.346s） | 与 app JVM 合并执行任务墙钟 2m 21s |
| `:app:testDebugUnitTest --rerun` | 380 个测试类、3268 项中 3267 通过；唯一失败 `WorkspaceProjectTest.restoreSavesCurrentCopyAndRejectsCorruptionAndSymlinks` 在 `Files.createSymbolicLink` 处报 Windows `客户端没有所需的特权`（非管理员令牌无 `SeCreateSymbolicLinkPrivilege`，本机 `mklink` 同样失败）；`:app` 0 改动，属于宿主既有环境限制 | 与 `:lianxu:testDebugUnitTest` 合并 2m 21s（JUnit XML 用例累计 57.108s） |
| `:lianxu:lintDebug` | `BUILD SUCCESSFUL`，0 errors、25 warnings；告警均为既有项（ExifInterface/Compose 建议/UsableSpace/KTX/StaticFieldLeak），已去掉已删除 `MemoryPillDetailsSheet` 的告警并对服务内 WebView `SetJavaScriptEnabled` 做本文件 `@SuppressLint`，无新增告警 | 1m 25s |
| 设备回归 A：Research* + 查资料/工具包回归 | API 35 `lianxu-test35`，37 项通过，0 失败，0 跳过（`ResearchBackupInteropTest`、`ResearchCapsuleMotionTest`、`ResearchColdStartTest`、`ResearchFailureArchiveTest`、`ResearchJourneyTest`、`ResearchLedgerAndroidTest`、`ResearchRuntimeIntegrationTest`、`ToolRegistryIntegrationTest`、`ToolboxApi26Test`、`ToolboxStage2UiTest`、`ToolboxStage3UiTest`、`UnifiedReceiptStripTest`、`SourceReceiptPolishUiTest`） | Gradle 1m 52s |
| 设备回归 B：Browser* / WebView 隔离 | API 35，15 项中 13 通过、2 跳过、0 失败（含 `BrowserRendererDeviceTest` 隔离 Cookie 断言；`BrowserPublicProbeTest` 因 `@Ignore` 跳过，`BrowserPublicChatTest.threeTurns` 因未提供 `keySocket` 参数按 `assumeTrue` 跳过；`BrowserApi26CompatibilityTest` 受 `@SdkSuppress(maxSdk=26)` 在 API35 跳过） | Gradle 1m 3s |
| 设备回归 C：模型/角色/设置/打字机/聊天通知 | API 35，63 项通过，0 失败，0 跳过（含 `ModelConfigTest` 7 项、`ModelConfigUiTest`、`ModelConfigDuplicateUiTest`、`HostModelConfigUiTest`、`RoleDeletionUiTest`、`RoleArchiveAndroidTest`、`SettingsColdStartTest`、`SettingsHierarchyTest`、`TypingLabelReducedMotionTest`、`TypingLabelThemeSwitchTest`、`ChatReplyNotificationTest`） | Gradle 2m 24s |
| 模拟器收尾（首批） | 测试期间使用 1080x2400、420 dpi、三项动画 0（与启动前一致）；未保留尺寸/密度 override；已 `adb emu kill`，`adb devices` 为空 | - |
| 本轮复测 · `:lianxu:testDebugUnitTest`（最终代码） | 78 个测试类、485/485 通过（新增 `ToolboxNetworkTest.contentDivArticleKeepsHeadingLists`），0 失败/错误/跳过（JUnit XML 用例累计 106.114s） | Gradle 1m 49s |
| 本轮复测 · `:lianxu:lintDebug`（最终代码） | `BUILD SUCCESSFUL`，0 errors、25 warnings（与首批一致的既有告警，无新增） | Gradle 2m 44s |
| 本轮复测 · `:app:assembleDebug :lianxu:compileDebugAndroidTestKotlin` | `BUILD SUCCESSFUL` | Gradle 49s |
| 本轮复测 · API 35 受影响设备测试 4 类 | `lianxu-test35`：`BrowserRendererDeviceTest` 1、`BrowserRestoreLifecycleTest` 1、`BrowserStage4UiTest`（dark/light）2、`BrowserResearchJourneyTest` 1，共 5/5 通过，0 失败/跳过。调试期间 2 类带临时日志运行通过（日志已全部移除，最终源码无调试日志） | Gradle 1m 5s |
| 本轮模拟器收尾 | `wm size` = Physical 1080x2400、`wm density` = Physical 420（未设 override），三项动画 0；已 `adb emu kill`，`adb devices` 为空、无 qemu 进程 | - |

> 说明：本轮首次设备复跑曾在旧模拟器实例上出现 4 项失败（`BrowserPageClosed`/host null/`No compose hierarchies`）；该实例随后被重启替换（qemu PID 变更），在干净重启的 `lianxu-test35` 上以最终代码按同一命令复跑 5/5 通过。临时调试日志仅用于定位，已全部移除且未进入提交。

## 未覆盖边界与需主策划注意的点

1. `:app:testDebugUnitTest` 的 `WorkspaceProjectTest` 符号链接用例在当前非提权 Windows 会话下无法通过（环境权限问题，非代码回归）；若验收要求 3268/3268，需要在能以管理员/开启开发者模式创建符号链接的会话中复跑该单类。
2. 公网实测未执行：`BrowserPublicProbeTest` 已忽略；`BilibiliPluginLiveUiTest` 需 `stage3PluginLive=yes` 与公网，不在本次离线定向回归内；博查/Tavily/真实模型供应商/MCP 外网均未连接。
3. WebView 子进程绑定失败/崩溃/超时的静态回退路径有 `ToolRegistry` 与 `BrowserEnginePolicyTest`/`OnDemandBrowser` 单测覆盖，但未在设备上人工杀掉 `:lianxu_web` 进程复跑端到端 UI 回退；`BrowserApi26CompatibilityTest` 在 API35 被跳过，API 26–28 真机未验证。
4. 本次未跑全量 `:lianxu` 设备套件、未跑 Release/R8 混淆打包（按任务要求仅编译 Debug、JVM 单测、Lint 与定向设备回归）。
5. 本批改动已在 `feat/lianxu-2.0.13` 本地 commit（未 push）；`:app` 运行时源码 0 改动。

## 本批改动文件清单（相对 HEAD = 4 个 cherry-pick 提交）

### 修改（86）

- `gradle/libs.versions.toml`
- `lianxu/build.gradle.kts`
- `lianxu/src/androidTest/java/app/lianxu/independent/BackupUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ChatSummaryGuardUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ChatTimelineUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/CompanionPipelineAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/CompleteBackupAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/InteriorPagesUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryAudit012UiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryEditorSessionUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryIntegrityTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryPillDetailsAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemorySummaryGuardAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryV2UiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MemoryVectorTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MockChatFixture.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ModelConfigTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ModelConfigUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/MoonLayoutUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/RecallContentsAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ReplyDelayUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/RetiredRelationshipAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/RoleArchiveAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/RoleCreationGuideTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/RoleCreationPolishUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/SettingsHierarchyTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/StickerIntegrationTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/StickerStorageTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/StickerWallUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/SystemBarContrastUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ToolboxNativeAndroidTest.kt`
- `lianxu/src/main/AndroidManifest.xml`
- `lianxu/src/main/java/app/lianxu/independent/AdaptiveContext.kt`
- `lianxu/src/main/java/app/lianxu/independent/AppInformation.kt`
- `lianxu/src/main/java/app/lianxu/independent/AppServices.kt`
- `lianxu/src/main/java/app/lianxu/independent/AppState.kt`
- `lianxu/src/main/java/app/lianxu/independent/BackupImportCard.kt`
- `lianxu/src/main/java/app/lianxu/independent/BackupRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatLedger.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatProtocol.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatReasoningPanel.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatReplyNotifications.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatRequestService.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatRunnerBinding.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatTimeline.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionPrompt.kt`
- `lianxu/src/main/java/app/lianxu/independent/CompanionRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/ConversationRunner.kt`
- `lianxu/src/main/java/app/lianxu/independent/HostRoleBridge.kt`
- `lianxu/src/main/java/app/lianxu/independent/ImmediateMemoryEvidence.kt`
- `lianxu/src/main/java/app/lianxu/independent/LianxuActivity.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryEngine.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryExperience.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryRecall.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryTimeline.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryTools.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelAccess.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelConfig.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelConfigScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelConfigState.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelTokenPolicy.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelVault.kt`
- `lianxu/src/main/java/app/lianxu/independent/ModelVaultCache.kt`
- `lianxu/src/main/java/app/lianxu/independent/PencilNavigation.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProcessEvidence.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProcessingRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProfileScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/ProviderCatalog.kt`
- `lianxu/src/main/java/app/lianxu/independent/PurposeSelection.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReplyDelaySheet.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleArchiveRepository.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleArchiveScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/RoleConsistency.kt`
- `lianxu/src/main/java/app/lianxu/independent/SettingsDirectory.kt`
- `lianxu/src/main/java/app/lianxu/independent/StickerBackup.kt`
- `lianxu/src/main/java/app/lianxu/independent/Store.kt`
- `lianxu/src/main/java/app/lianxu/independent/ToolArgumentDiagnosis.kt`
- `lianxu/src/main/java/app/lianxu/independent/ToolboxPreferences.kt`
- `lianxu/src/main/java/app/lianxu/independent/ToolboxScreen.kt`
- `lianxu/src/main/java/app/lianxu/independent/TypingLabel.kt`
- `lianxu/src/test/java/app/lianxu/independent/CompanionPromptTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/CompanionThinkingLanguageTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ImmediateMemoryEvidenceTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/MemoryRecallTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/StickerPromptTest.kt`

### 删除（7）

- `lianxu/src/androidTest/java/app/lianxu/independent/UpdatesMetadataUiTest.kt`
- `lianxu/src/main/java/app/lianxu/independent/LocalUpdateNotice.kt`
- `lianxu/src/main/java/app/lianxu/independent/LocalUpdates.kt`
- `lianxu/src/main/java/app/lianxu/independent/MemoryPillDetailsSheet.kt`
- `lianxu/src/main/java/app/lianxu/independent/UpdatesContent.kt`
- `lianxu/src/main/java/app/lianxu/independent/UpdatesPresentation.kt`
- `lianxu/src/test/java/app/lianxu/independent/UpdateVersionMatchTest.kt`

### 新增（63）

- `lianxu/src/androidTest/assets/localhost-test.p12`
- `lianxu/src/androidTest/java/app/lianxu/independent/BilibiliPluginLiveUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/BrowserApi26CompatibilityTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/BrowserEnginePolicyTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/BrowserPublicChatTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/BrowserPublicProbeTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/BrowserRendererDeviceTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/BrowserResearchJourneyTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/BrowserResearchPermissionTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/BrowserRestoreLifecycleTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/BrowserStage4UiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ReplyDelayReducedMotionUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ResearchBackupInteropTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ResearchCapsuleMotionTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ResearchColdStartTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ResearchFailureArchiveTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ResearchJourneyTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ResearchLedgerAndroidTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ResearchRuntimeIntegrationTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/RoleDeletionUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/SettingsColdStartTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/SourceReceiptPolishUiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/Stage4HttpsFixture.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ToolRegistryIntegrationTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ToolboxApi26Test.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ToolboxStage2UiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/ToolboxStage3UiTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/TypingLabelReducedMotionTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/TypingLabelThemeSwitchTest.kt`
- `lianxu/src/androidTest/java/app/lianxu/independent/UnifiedReceiptStripTest.kt`
- `lianxu/src/main/assets/licenses/Ksoup-MIT.txt`
- `lianxu/src/main/assets/licenses/Network-Apache-2.0.txt`
- `lianxu/src/main/java/app/lianxu/independent/ArticleExtractor.kt`
- `lianxu/src/main/java/app/lianxu/independent/BilibiliAdapter.kt`
- `lianxu/src/main/java/app/lianxu/independent/BilibiliSearch.kt`
- `lianxu/src/main/java/app/lianxu/independent/BrowserPageRenderer.kt`
- `lianxu/src/main/java/app/lianxu/independent/BrowserRenderService.kt`
- `lianxu/src/main/java/app/lianxu/independent/ChatReceiptStrip.kt`
- `lianxu/src/main/java/app/lianxu/independent/ExternalToolbox.kt`
- `lianxu/src/main/java/app/lianxu/independent/MainActivity.kt`
- `lianxu/src/main/java/app/lianxu/independent/NetworkToolbox.kt`
- `lianxu/src/main/java/app/lianxu/independent/OnDemandBrowser.kt`
- `lianxu/src/main/java/app/lianxu/independent/PublicWebTransport.kt`
- `lianxu/src/main/java/app/lianxu/independent/ReadOnlyMcp.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchBackup.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchChatUi.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchRetry.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchRuntime.kt`
- `lianxu/src/main/java/app/lianxu/independent/ResearchTasks.kt`
- `lianxu/src/main/java/app/lianxu/independent/ToolRegistry.kt`
- `lianxu/src/main/java/app/lianxu/independent/ToolboxNetwork.kt`
- `lianxu/src/test/java/app/lianxu/independent/BilibiliAdapterTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/BrowserNetworkGateTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/BrowserProviderTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/MemoryEditTargetTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ModelDirectorySummaryTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchDispatchTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchModelRequestTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ResearchRetryTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/SourceDisplayExcerptTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/StopRemindingTest.kt`
- `lianxu/src/test/java/app/lianxu/independent/ToolboxNetworkTest.kt`
- `openspec/changes/lianxu-2.0.13-batch-one/tasks.md`
