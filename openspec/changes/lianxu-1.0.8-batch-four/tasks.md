# 恋叙 1.0.8 第四批收官核对

宿主起点为 `a4aab92c`。上游只读比较固定在 Git 对象 `d07ac9b..98e5fa6`。这份核对包含第三批已经同步的功能。

## 移植内容

- [x] 回复延迟可设为 0–30 秒，默认 2 秒。连续输入延后回复，离开聊天或 Activity 停止时释放。重启恢复待发消息，已放行的请求按中断处理，标签重试复用原消息。
- [x] 角色详情通过「内心与记忆」访问心情、学习、记忆三页。保留记忆来源、维护与编辑入口，心情页继续使用缓存的软件位图。
- [x] 创建和寻找角色沿用上游分步交互，三步模型页支持本地模型和辅助看图用途，宿主镜像保持只读。
- [x] 同步暖纸控件、页签切换与遇见/创建页系统栏对比度。保留冷启动隐私门和返回宿主。
- [x] 角色覆盖清理目标的 `local-reply-wait:` 和所属请求的 `local-reply-batch:`。全量备份保留回复延迟值，不包含等待中的设备状态。

## 逐文件核对

上游区间共有 72 个生产 Kotlin 文件。按任务排除独立版发版文案 `LocalUpdates.kt`、`UpdatesPresentation.kt` 后为 70 个。按源文件内容比较，统一行尾。以下 49 个与固定版本逐字一致。

- `BackupImportCard.kt`、`BackupPageComponents.kt`、`BreezeVoiceSettings.kt`、`ChatImages.kt`、`ChatReplyQuote.kt`
- `ChatTimeline.kt`、`ChatToolActivity.kt`、`ChatVoiceDiagnostics.kt`、`CompanionPrompt.kt`、`ContactTime.kt`
- `DailyContact.kt`、`DailyPlanUi.kt`、`Domain.kt`、`HttpsTextChatClient.kt`、`InnerWorldScreen.kt`
- `LearningRecordsScreen.kt`、`LianxuMotionControls.kt`、`MemoryBatchRepository.kt`、`MemoryEngine.kt`、`MemoryExperience.kt`
- `MemoryRecall.kt`、`MemoryRules.kt`、`MemoryRulesScreen.kt`、`MemorySourceDialog.kt`、`MemorySummaryGuard.kt`
- `MemoryTools.kt`、`ModelConfig.kt`、`OrderedAssistantBubbles.kt`、`OrderedChatReply.kt`
- `PencilNavigation.kt`、`ProcessingData.kt`、`ProcessingRepository.kt`、`QuietHoursSettings.kt`、`ReceivedChatReply.kt`
- `RelationshipScreen.kt`、`ReplyDelay.kt`、`ReplyDelaySheet.kt`、`ReplyDelivery.kt`、`RoleGenerationWaiting.kt`
- `RolePromptsScreen.kt`、`RoleSearchScreen.kt`、`SendSticker.kt`、`StickerArt.kt`、`StickerBackup.kt`
- `StickerCandidates.kt`、`StickerWall.kt`、`Store.kt`、`ToolboxPreferences.kt`、`ToolboxScreen.kt`

其余 21 个逐段检查了源码差异。

| 上游文件 | Nekbot 保留的差异 |
| --- | --- |
| `AppState.kt` | 保留宿主 Store、模型与角色同步、删除预览与删除墓碑。原子标签重试使用持久化的尝试号。已删除的 sourceControl 没有恢复。 |
| `BackupArchive.kt` | 保留长整数空间计算，兼容 API 26–30。 |
| `BackupRepository.kt` | 保留长整数计算、镜像剔除、导入前验证、本机关联重映射和删除墓碑。导出回复延迟配置，排除本机等待与攒句键。角色覆盖清理目标自己的临时状态。 |
| `ChatImageRoute.kt` | 导出给模型的临时表情图使用模块专属文件前缀。 |
| `ChatLedger.kt` | 先校验尝试号，在同一事务中改用标签并重试。攒句起点按上游持久化与清理。 |
| `ChatReasoningPanel.kt` | 调用宿主已有的气泡入场函数签名，保留草稿与确认气泡的身份。 |
| `ChatScreen.kt` | 沿用宿主气泡动效签名，只有上一轮失败且已退出时才出现标签重试按钮。 |
| `ChatTurnControls.kt` | 通过 LocalContext.current.hostActivity() 获取宿主 Activity。 |
| `CompanionChatUi.kt` | 通知权限和电池引导沿用「本应用」文案。 |
| `ConversationRunner.kt` | 向 ChatLedger 传递标签重试的预期尝试号，保留延迟攒句、释放、重启与重试流程。 |
| `MainActivity.kt` | 映射为 LianxuActivity，保留 FragmentActivity、冷启动隐私门、回宿主入口、返回栈及系统栏管理。ON_STOP 释放当前聊天的待发回复。 |
| `MessageBannerGuide.kt` | 保留宿主权限文案、模块专属偏好名和 KTX 编辑方式。 |
| `MessageNotifications.kt` | 锁屏私密，只清理恋叙旧通道，路由指向恋叙 Activity。保留兼容图标绘制方式。 |
| `ModelConfigScreen.kt` | 三步配置只允许编辑或复制本地模型。宿主来源标记、用途过滤和只读行保留。 |
| `ModelVault.kt` | 镜像保留宿主 token 设置，不导出镜像配置、密钥或用途，覆盖恢复前拒绝镜像。 |
| `PageTabSwipe.kt` | 保留相邻页焦点、语义与手势控制。按宿主 Compose Lint 约定使用 Modifier 扩展并保留调用方的修饰链。 |
| `PurposeSelection.kt` | 用途选择按宿主提供的模型类型过滤，镜像显示「来自 NekoBot」。 |
| `SettingsDirectory.kt` | 保留「本应用」与「关于日常陪伴」等宿主文案。 |
| `StickerLabels.kt` | 标签识别的临时图片使用模块专属文件前缀。 |
| `StickerMedia.kt` | 静帧与 GIF 拼图都使用宿主 KTX 的位图创建方式。 |
| `Stickers.kt` | 原件及导入临时文件继续使用恋叙专属路径。 |

另有区间外的宿主单角色导入入口 RoleArchiveRepository。它与全量备份中的覆盖路径共同清理等待键，同时继续清理学习控制、旧记忆批次和机会错误、未读水位、角色向量及消息表情，保留其他角色与通用表情库。

宿主 HostModelBridge 在写入或移除镜像前，先完整读取已有用途。若用途文件格式损坏，停止本次镜像变更，保留原件，让用户继续按原稿创建角色。显式访问模型用途仍返回读取失败。设备测试覆盖尾随损坏内容、损坏期间宿主密钥轮换，以及宿主列表为空时对旧镜像的保护。

### 输入状态流光的设备兼容

在指定 AVD 上，首次全量运行和随后单独运行相同的逐帧测试时，Windows 均记录模拟器进程访问冲突（0xc0000005，故障模块未知）。在区间外的 TypingLabel 中保留原来的字形布局、渐变颜色、半径、动画周期和减弱动效行为，动画改在该文字大小的软件位图上绘制。原测试无需修改即通过，继续检查 16/18 sp 字号、无省略、两个周期的像素轨迹及静止阶段。MoodHero 与第三批提交内容一致。

## 验收范围

设备测试使用独立数据库、本机测试密钥及合成模型响应。上游两套需外部供应商凭据的实录脚本涉及的导航变更，通过本地设备测试走完聊天/联系人 → 角色详情 → 内心与记忆 → 记忆与维护，并检查任务状态、失败详情和返回。未调用付费模型。

在 320×640 实际截图中检查了模型编辑、原稿/润色建角、回复延迟说明、候选记忆上的系统栏，以及同一角色的心情页和记忆页。角色名与页签位置保持一致，选中标记随内容切换；设备断言另行核对滑动、编辑状态和返回。

## 最终本地验证

JDK 21，离线 Gradle，Android SDK 36 编译。以下为最终源码的结果。JVM 和设备测试各自均为零失败、零错误、零跳过。

| 检查 | 结果 | 耗时 |
| --- | --- | --- |
| 恋叙 JVM | 433/433 | Gradle 2 分 20.35 秒，XML 用例累计 133.303 秒 |
| 宿主 JVM | 3234/3234 | Gradle 1 分 21.50 秒，XML 用例累计 66.002 秒 |
| 恋叙 Debug Lint | 0 错误、26 条告警，逐条与第三批相同 | 主源码分析 1 分 40.62 秒，设备测试源码分析 1 分 26.76 秒，单测源码分析 13.496 秒，报告 0.492 秒 |
| 宿主 Debug APK、AndroidTest Kotlin 编译 | 两项通过 | APK 打包任务 0.637 秒，测试源码编译任务 0.650 秒 |
| 宿主 Release APK 与 R8 | assembleRelease 成功，APK v2 签名验证通过 | 整次 4 分 29.953 秒，R8 混淆 2 分 28.61 秒，打包 2.325 秒 |
| 恋叙 API 35 x86_64 设备测试 | 394/394，全量无筛选 | 设备用例 866.287 秒，Gradle 任务 14 分 42.76 秒，命令墙钟 14 分 44.897 秒 |

两组 JVM、Lint 和宿主 Debug 构建同一次执行，整次墙钟 4 分 01.293 秒，各任务可有重叠。Lint 对比以告警级别、规则、文件和消息为准。单独检查 BackupArchive 与 BackupRepository 的 20 个主类和生成类，含 5 处 Math.multiplyExact，字节码均为 `(JJ)J`，`(JI)J` 为 0。

- M1 设备用例验证私密通知、原通道隔离及导航，模块未引入 LocalActivity；前台请求沿用自己的低优先级通道。M2 设备与 JVM 用例验证镜像只读、先拒绝复制再读密钥、v1/v2 备份与拒绝导入镜像。M3 验证全量覆盖保存/重映射本机关联与墓碑，按角色精确清理临时键。
- 回复等待与已保存回执使用测试 APK 私有的独立进程实际写盘，并等待 Binder 确认该进程终止；读取端验证只派发尚未放行的请求，纯文字与表情回执不会重复联网。测试专用 Provider 均不导出。
- AVD 为 lianxu-test35，使用 SwiftShader、320×640、160 dpi，三项动画为 0。已还原为物理尺寸 1080×2400、420 dpi，移除覆盖，三项动画均恢复为启动前的 0。已执行模拟器关机并确认设备序列号及该 AVD 的进程消失。
- 检查最终 Release APK 的两个 DEX 及 R8 映射，确认 ReplyDelay 的 KEY、DEFAULT、WAIT_PREFIX、BATCH_PREFIX，ReplyWait 的 state，以及 StickerSnapshot、StickerEntry、StickerInfo 的序列化字段均保留原名。三个回复延迟持久化键在 DEX 中均存在，合并后的 consumer rules 已覆盖这些类，无需追加规则。
- Release 仅用于本机混淆和打包验收，使用一次性本地测试证书，已删除临时密钥。未使用正式发布证书，也未推送或发布。
