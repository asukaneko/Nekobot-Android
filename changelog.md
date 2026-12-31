# Changelog

本文件记录 Nekobot Android 应用的版本变更。

## v0.9.7 - 2026-12-31

### 新增

- 新增视觉小说模式：聊天左滑进入，支持逐字显示、分页翻页、自动播放、剧情选项、语音与口型同步、背景与立绘调整，并可导入 Live2D 模型联动表情动作。
- 视觉小说支持实时语音通话（字幕、表情与口型联动、麦克风门控、挂断重连），以及语音跨页播放与重播。
- 新增 MOSS 平台支持：接入 TTS、语音识别、图片生成与 MOSS-Live 实时语音，并内置模型与音色预设。
- 角色卡 AI 生成支持 ReAct 联网搜索，展示实时推理进度，异常时自动回退为普通生成。
- 记忆筛选支持按角色筛选与多标签组合筛选，提供角色徽章、标签 Chip 与搜索词高亮。
- 候选回复支持状态快照回放：切换或重抽候选时同步恢复角色状态、关系、剧情节点与记忆，分叉会话保留候选与剧情分支。
- 支持多开场白绑定：可为开场白设置标题、场景与初始关系，并在角色详情或新建会话时切换、随机选择。
- 新增定向重抽、续写与角色卡试聊，支持导出酒馆 Character Card V2/V3 JSON 与 PNG 角色卡。
- 新增角色扮演场景栏，支持编辑、锁定、隐藏与自定义场景字段、自动评估及历史场景载入。
- 聊天新增角色会话设置面板，集中配置用户人设、角色状态、延迟回复、剧情模式、回复风格、TTS 与主动聊天。

### 修复

- 修复 Live2D 在旧版 WebView 或超大贴图下的兼容性问题，细化运行时、GPU、贴图与模型加载错误提示，并处理超时与渲染进程退出。
- 修复编辑消息或切换候选后旧语音未失效、备用开场白与角色扩展状态无法显式清空的问题。

### 优化

- 视觉小说首次进入增加滑入过渡动画，避免背景亮度叠加变化。

### English

- Added Visual Novel mode: swipe left in chat to enter, with typewriter text, paging, auto-play, story choices, voice and lip-sync, background and sprite controls, plus Live2D model import with expression and motion linking.
- Visual Novel now supports real-time voice calls (linked subtitles, expressions, and lip-sync, microphone gating, hang-up and reconnect), as well as cross-page voice playback and replay.
- Added MOSS platform support for TTS, speech recognition, image generation, and MOSS-Live real-time voice, with built-in model and voice presets.
- Character card AI generation now supports ReAct web search with live reasoning progress and automatic fallback to standard generation on errors.
- Memory filtering now supports filtering by character and multi-tag combinations, with character badges, tag chips, and search-term highlighting.
- Reply candidates now support state snapshot replay: switching or rerolling candidates restores character state, relationships, plot nodes, and memories, while branching conversations preserves candidates and plot branches.
- Added multi-greeting bindings: set a title, scene, and initial relationships for greetings, and switch or randomize them in character details or the new chat dialog.
- Added directed reroll, continuation, and character card test chat, plus export to Tavern Character Card V2/V3 JSON and PNG cards.
- Added a roleplay scene bar with editable, lockable, hidable, and custom scene fields, automatic evaluation, and saved scene history.
- Added a character chat settings panel in chat for user persona, character runtime state, reply delay, plot mode, reply style, TTS, and proactive messaging.
- Fixed Live2D compatibility on older WebView versions and with oversized textures, detailed runtime, GPU, texture, and model loading errors, and handled timeouts and renderer process exits.
- Fixed stale audio remaining valid after editing a message or switching candidates, and allowed alternate greetings and character extension state to be explicitly cleared.
- Added a slide-in transition when first entering Visual Novel mode without brightness layering changes.

## v0.9.6 - 2026-12-27

### 新增

- 日常陪伴同步至恋叙 2.0.14：新增小剧场、纪念册、轻日记与天气水彩背景、角色卡与默认头像。
- 新增自主查资料：支持博查、Tavily、只读 MCP 与哔哩哔哩等来源，展示查资料阶段与来源回执。
- 模型配置支持 Anthropic Messages 与 OpenAI Responses 协议，并新增模型目录缓存与模型复制。
- 新增 3D 离线记忆星图与独立「记忆与向量」页，支持向量索引状态、分页扫描与手动补建。
- 表情系统升级：通用自定义表情包（静图 / GIF）、表情联想与 Emoji / 表情包双标签输入面板。
- 新增每日自动规划、主动联系新日程、0–30 秒回复延迟、消息朗读，以及语音导演与连播兜底。
- 聊天支持单边删除消息、静默写入与 8 条气泡分组私密通知。
- Agent 新增任务验收与有限纠错、共享预算、持久化任务事件与证据索引、写操作回执。
- Agent 支持工具按需发现与按任务收窄权限，以及子任务依赖编排、资源互斥与结构化结果。
- 子任务进度卡展示未满足条件、最近证据与变更资源。

### 修复

- 修复 Agent 任务续跑、预算、验收、共享写锁与 WebDAV 增量同步问题。
- 修复 WebDAV 同步可能回退事件序号、取消指令否定范围判断错误的问题。
- 修复角色删除或恢复后，查资料任务与通知未清理的问题。
- 修复查资料网页渲染与宿主共享 Cookie 的问题，改由独立进程隔离。
- 修复记忆写入校验、回忆时间线排序与同轮搜索思考合并的问题。
- 修复模型改服务地址后密钥丢失的问题，同服务商保留密钥。

### 优化

- 大备份改为流式读写，密码锁升级到 v2，并兼容旧加密包。
- 记忆向量改为分批索引与游标分页，降低长聊天的内存占用。
- 模型编辑页改版，推荐默认上下文上限调整为 256K。
- 全端同步暖纸控件与页面动效，聊天输入栏改用圆角发送胶囊。
- 聊天输入框支持整字素退格，表情面板支持 Emoji 与表情包左右滑动切换。

### English

- Daily companion syncs to Lianxu 2.0.14: added Theater, Keepsake Book, Light Diary with weather watercolor backgrounds, role cards, and default avatars.
- Added autonomous research with Bocha, Tavily, read-only MCP, and Bilibili sources, showing research stages and source receipts.
- Model configuration now supports Anthropic Messages and OpenAI Responses protocols, with a cached model catalog and model duplication.
- Added an offline 3D memory star map and a standalone Memory & Vectors page with vector index status, paged scanning, and manual backfill.
- Upgraded stickers: a shared custom sticker library (images / GIFs), sticker suggestions, and a dual Emoji / sticker input tray.
- Added daily auto-planning, new proactive contact schedules, 0–30 s reply delay, message read-aloud, plus voice director and continuous-play fallback.
- Chats now support one-sided message deletion, silent writes, and grouped private notifications with up to 8 bubbles.
- Agent now supports task acceptance with limited self-repair, shared budgets, persisted task events and evidence indexing, and write-operation receipts.
- Agent now supports on-demand tool discovery and per-task permission narrowing, plus subtask dependency orchestration, resource locking, and structured results.
- Subtask progress cards show unmet conditions, recent evidence, and changed resources.
- Fixed Agent task resumption, budget, acceptance, shared write lock, and WebDAV incremental sync issues.
- Fixed WebDAV sync possibly rolling back event sequence numbers and mis-scoping negative cancel instructions.
- Fixed research tasks and notifications not being cleaned up after role deletion or restore.
- Fixed research page rendering sharing cookies with the host app; it is now isolated in a separate process.
- Fixed memory write validation, memory timeline ordering, and merging search and reasoning within the same turn.
- Fixed saved model keys being lost after changing the service URL; keys are now kept for the same provider.
- Large backups now stream to and from disk, password lock upgraded to v2 while remaining compatible with old archives.
- Memory vectors now use batched indexing and cursor paging to reduce memory usage in long chats.
- Redesigned the model editor and capped the recommended default context at 256K.
- Synced warm-paper controls and page motion app-wide, and replaced the chat send button with a rounded capsule.
- The chat input now deletes whole grapheme clusters, and the Emoji / sticker panel switches by horizontal swiping.

## v0.9.5 - 2026-12-20

### 新增

- 项目中心、任务面板、本地模型页与 Agent 快捷工具栏编辑器补充空状态提示。
- 首页布局选择改为预览确认弹窗。
- 工作集编辑弹窗支持自定义文案，并在项目中心增加入口。

### 重构

- 工作集选择器改为底部弹窗，使用单选语义与更多操作菜单。
- 角色编辑页重构并折叠可选配置。

### 优化

- Agent 欢迎页复用聊天输入栏，创建会话前可选择模型、添加附件与表情。
- Agent 首页与模式卡片视觉更精简。
- 样式设置顶部实时预览聊天气泡。
- Agent 数值设置改为弹窗确认后保存。
- 优化模型编辑步骤提示与快捷工具栏编辑弹窗界面。

### English

- Added empty states to the project center, task panel, local model page, and Agent quick toolbar editor.
- Home layout selection now uses a preview confirmation dialog.
- Workspace set editing dialogs support custom text, with an entry point in the project center.
- Refactored the workspace set picker into a bottom sheet with radio semantics and an overflow menu.
- Refactored the character editor, collapsing optional settings.
- Agent welcome page now reuses the chat input bar, allowing model selection, attachments, and emoji before creating a session.
- Simplified the visuals of the Agent home page and mode cards.
- Live chat bubble preview at the top of style settings.
- Agent numeric settings now save after confirmation in a dialog.
- Improved model editing step hints and the quick toolbar editor UI.

## v0.9.4 - 2026-12-19

### 新增

- 聊天气泡支持长按选择文本并复制，含双手柄拖选、「全选」与选区下的返回键处理。
- 新增项目管理中心：项目共享记忆、任务、默认模型与默认工具集、工作区文件版本记录与恢复。
- 新增工作集：多个 Agent 会话共用一个工作区，同名文件自动改名合并，按会话归属迁移文件并按工作集分组展示。
- Agent 模式页侧边栏新增新建会话按钮，已有草稿会一并带入。

### 修复

- 修复工作集相关的备份、文件迁移及会话展示问题。

### English

- Chat bubbles now support long-press text selection and copying, with dual-handle dragging, Select all, and back-key handling while selecting.
- Added a project management center with shared project memory, tasks, default model and toolset settings, and workspace file version history and restore.
- Added workspace sets so multiple Agent sessions share one workspace, merging name conflicts with auto-rename, migrating files by session ownership, and grouping sessions by workspace set.
- Added a New session button to the sidebar on the Agent mode page; existing draft text is carried into the new session.
- Fixed workspace set backup, file migration, and session display issues.

## v0.9.3 - 2026-12-05

### 新增

- 首页改为三张模式卡（角色聊天 / Agent / 日常陪伴），左右滑动切换，点卡片进入对应模式页；首次进入可选「模式卡片」或原会话页作为首页，之后可在高级选项切换。
- 新增 Agent 模式页：先写第一句再创建会话，支持附件上传与斜杠命令。
- 新增日常陪伴模式：单会话独立界面，含首次相遇扉页、每日联系日程与免打扰、心情与学习记录、书笺时间线。
- 首页 Agent 卡实时显示运行中会话的阶段（思考 / 调用工具 / 等待处理）与运行动画。
- 工作区管理支持按会话时间或占用大小排序，再次点击同一字段切换升降序。

### 修复

- 修复助手文字气泡误用用户配色、表情包拆出后配色不一致的问题。
- 修复角色覆盖导入残留、WebDAV 恢复后已删除角色复活、角色字段回写与资料库关联丢失的问题。
- 修复旋转屏幕误触发隐私锁、指纹弹窗暂停后重复认证的问题。
- 修复聊天头像解码失败、模型输出参数不兼容与模型续传异常。

### 优化

- 会话列表标题改用会话名，副标题补回「角色名 · 最新消息」，消息摘要压缩为单行。
- 模型故障转移与兼容重试在聊天中一次性提示本轮并非首选模型。
- 立绘取景按角色保存，首页 banner 与角色聊天卡共用同一份取景。
- 移植恋叙上游三批更新：回顾模型、日程与学习页、设置改版、聊天引用与媒体保存。
- 心情头图渐变改为位图缓存，减少翻页时的软件渲染负担。

### English

- The home screen now shows three mode cards (Character chat / Agent / Daily companion) that you swipe between and tap to enter; on first launch you can pick the cards or the classic session list as home, switchable later in Advanced options.
- New Agent mode page: write your first message first and the session is created on send, with attachments and slash commands.
- New Daily companion mode with its own dedicated interface: first-encounter cover page, daily contact schedule and do-not-disturb, mood and learning records, and a letter timeline.
- The Agent card on the home screen shows the live stage of running sessions (thinking / calling a tool / waiting for you) with running animations.
- Workspace management can sort by session time or disk usage, and tapping the same field again flips the order.
- Fixed assistant text bubbles borrowing the user color and losing their own palette after emoji stickers were split out.
- Fixed leftover data when overwriting an imported character, deleted characters coming back after a WebDAV restore, and character fields or library links being lost on write-back.
- Fixed the privacy lock triggering falsely on rotation and asking for authentication twice after a paused fingerprint prompt.
- Fixed chat avatar decoding failures, incompatible model output parameters, and broken model stream resumption.
- Session list titles now use the session name with a "character · latest message" subtitle and single-line message previews.
- Model failover and compatibility retries are announced once per reply, so you know it was not the preferred model.
- Portrait framing is saved per character and shared between the home banner and the character chat card.
- Ported three upstream batches of the companion UI: review model, schedule and learning pages, settings rework, chat quotes, and media saving.
- Mood header gradients are cached as bitmaps to cut software rendering cost while paging.

## v0.9.2 - 2026-11-23

### 新增

- 会话导入支持 DeepSeek 官方数据导出包：可选择本地归档或下载链接，勾选会话后分批导入，并保留原始会话时间。
- 全局搜索可直接跳转到工作区文件/文件夹与记忆条目，进入后自动定位并短暂高亮。
- WebDAV 备份与恢复支持按内容分组勾选（凭据、应用设置、全局记忆、媒体、扩展、工作区、语音、统计等），备份与恢复各自记忆选择。
- 支持 DeepSeek 官方语音工具 ASR/TTS，新增对应语音模型预设与「stella / tide」音色，模型编辑器提供仅需 API Key 的精简配置。

### 修复

- 修复导入会话后消息时间戳乱序（助手回复早于提问）与旧会话排序全部变成「刚刚」的问题。
- 修复 Agent 会话标题被截成半句残句的问题，超长时优先在分句处收尾。

### 优化

- 重构 WebDAV 备份页面：云端状态卡片置于首屏，连接配置与备份操作改为卡片分区，高级设置可折叠。
- 数据库管理页改为整页列表，当前库卡片展示 Room 版本、体积与更新时间。
- 移除本地模型页顶部的本地日志入口，日志仍可在设置或诊断中心查看。
- Agent 会话的模型统一由 Agent 设置管理，会话详情页不再提供「聊天模型」入口。

### English

- Session import now supports DeepSeek official data export archives: pick a local archive or paste a download link, select sessions, and import in batches while keeping original timestamps.
- Global search can jump straight to workspace files/folders and memory entries, auto-locating and briefly highlighting the target.
- WebDAV backup and restore can select content groups (credentials, app settings, global memory, media, extensions, workspace, voice, stats), each remembering its own selection.
- Added DeepSeek official voice tools ASR/TTS with matching model presets, new stella / tide voices, and an API-key-only simplified setup in the model editor.
- Fixed message timestamps being out of order after importing (assistant replies dated before the question) and old sessions all sorting as just now.
- Fixed Agent session titles being cut mid-sentence; overlong titles now break at clause boundaries.
- Reworked the WebDAV backup page with a cloud status hero card, card-based connection and backup sections, and collapsible advanced settings.
- The database management page is now a full-page list whose current-database card shows the Room version, size, and update time.
- Removed the local log entry from the local model page; logs remain available in settings or the diagnostic center.
- Agent session models are now managed centrally in Agent settings, so the session detail page no longer offers a chat model entry.

## v0.9.1 - 2026-11-17

### 新增

- 新增「跟随系统 / 浅色 / 深色」主题模式，样式设置页可即时切换，冷启动不再深浅闪烁。
- 图片生成实验室新增历史记录：自动保存最近 100 条，支持预览、复用提示词、用作参考图、单条删除与清空。
- 消息详情新增「模型用量」分区，逐轮展示实际调用模型与 Token 用量，回退模型及失败状态一并列出。
- 聊天界面新增右下角悬浮按钮，离开底部时显示，点击逐帧滚动回真正底部。
- 消息操作菜单恢复「生成图片」。
- Agent 工作区改动摘要支持按仓库整体折叠，并按会话归属过滤共享工作区的改动。

### 修复

- 修复 Token 用量与超大消息处理可能导致的 OOM 崩溃，并收紧用量文件体积上限。
- 修复长回复渲染时正则重复编译造成的卡顿与 ANR。
- 修复删除单角色窗口后角色被永久隐藏的问题，删除时同事务释放归属关系。
- 修复 WebDAV 备份读取不识别压缩格式、GB18030 编码备份无法恢复的问题。

### 优化

- 删除、清空等不可逆操作的确认按钮改用危险色，与「保存」区分。
- 角色、会话、世界书空列表补充新建与导入入口。
- 聊天多选批量删除新增二次确认，部分失败时提示失败条数。
- 修正聊天滚动策略：阅读历史期间不再被新消息拉回底部。
- 精简 Agent 设置项描述文案，过长说明自动省略。

### English

- Added Follow system / Light / Dark theme modes, switchable in style settings with no flash on cold start.
- The image generation playground now keeps history of the last 100 entries with preview, reuse prompt, use as reference, per-item delete, and clear all.
- Message details gained a model usage section listing the model and token usage per round, including fallback models and failures.
- Chat shows a floating scroll-to-bottom button when the list leaves the bottom, scrolling back frame by frame.
- Restored the Generate image action in the message menu.
- The agent workspace change summary can now collapse per repository and filters shared-workspace changes by session ownership.
- Fixed OOM crashes caused by token usage and oversized messages, with stricter size caps on usage files.
- Fixed stutter and ANRs from repeated regex compilation when rendering long replies.
- Fixed characters being permanently hidden after deleting a companion window; ownership is now released in the same transaction.
- Fixed WebDAV backups not detecting compressed formats and GB18030-encoded backups failing to restore.
- Destructive actions such as delete and clear now use a danger-colored confirm button, distinct from Save.
- Empty character, session, and world book lists now offer create and import entries.
- Multi-select batch delete in chat asks for confirmation and reports how many items failed.
- Corrected chat scrolling so reading history is no longer interrupted by new messages.
- Trimmed Agent settings descriptions, with long text ellipsized.

## v0.9.0 - 2026-11-09

### 新增

- 新增会话首页聚合场景卡与轻聊面板：可直接召唤角色轻聊，按 `<||>` 分段渲染多气泡并支持 Markdown，同时展示关系变化与剧情选项，可一键展开为完整会话。
- 天气工具支持最多 16 天逐日预报，主用 Open-Meteo 并以 wttr.in 兜底（#34）。
- 临时会话改用专属开始页，明确说明不保存记录、不读写长期记忆、结束即清除。
- 单角色设置新增「记忆与关系」直达入口，并补齐「清空当前会话」。
- 新增「高级选项」页：隐私锁、归档会话显示、启动打开最新会话、首页顶部卡片聚合等开关集中管理。
- 本地数据库工具支持分页与输出上限，避免整库正文一次性撑爆上下文。
- Agent 新增单轮运行预算（token / 时长 / 费用），超预算时带进度收尾，回复「继续」可接着执行。
- 工具分派层统一超时，超时返回结构化 TIMEOUT，单个工具挂住不再拖死整轮任务。
- system 提示词拆分为稳定核与动态尾，多轮对话的提示词缓存不再每轮失效。

### 修复

- 修复 WorkBuddy 模型目录混入账号不可用模型、聊天鉴权头不正确的问题，并自动清理失效旧模型。
- 修复天气工具 days 参数被忽略、请求多日仍只返回当天的问题（#34）。
- 修复会话统计趋势图柱底不齐、超长数值撑破布局的问题。
- 修复消息详情抽屉样式不统一的问题，统一改用通用抽屉组件。
- 加固本地 Agent 与插件执行安全边界：统一路径鉴权、下载按实际读取量限额、浏览器跳转逐跳校验、压缩包解包预算。

### 重构

- 聚合模式下来源切换整合进立绘编辑抽屉，移除场景卡上的切换按钮。
- 重构会话首页头部与场景卡的视觉层级，固定角色尚无会话时显示「开始聊」。

### 优化

- 用量记录改为合并写盘并按字符预算保留，减少磁盘同步且不再静默丢历史。
- 优化字体与文字设置区的视觉层次，展开内容改用内嵌面板。
- 列表视图切换图标统一为 GridView，快捷聊天输入框提示统一为「说点什么…」。

### English

- Added an aggregated scene card and a quick-chat panel on the sessions home: summon a character to chat, render multiple bubbles split by `<||>` with Markdown, see relationship changes and plot options, and expand into a full session in one tap.
- The weather tool now supports up to 16-day daily forecasts, backed by Open-Meteo with a wttr.in fallback (#34).
- Temporary sessions now open a dedicated start page that states records are not saved, long-term memory is untouched, and everything is cleared on exit.
- Companion settings gained direct entries for memory and relationship, plus a "clear current session" action.
- Added an Advanced Options page that gathers the privacy lock, archived-session display, open-latest-session-on-launch, and home-top-card aggregation switches.
- Local database tools now paginate and cap their output so a whole library no longer floods the context window.
- Agents now have a per-run budget (tokens / duration / cost); exceeding it ends the run with progress and a "continue" prompt to resume.
- Tool dispatch applies a unified timeout and returns a structured TIMEOUT, so one stuck tool no longer stalls the whole run.
- The system prompt is split into a stable core and a dynamic tail, so prompt caching no longer resets every turn.
- Fixed WorkBuddy model catalogs including models the account cannot use and incorrect chat auth headers, and stale models are now pruned.
- Fixed the weather tool ignoring the days parameter and returning only today despite multi-day requests (#34).
- Fixed misaligned bars and overflowing labels in the session-statistics trend chart.
- Fixed inconsistent styling in the message details sheet by reusing the shared sheet components.
- Hardened the local agent and plugin execution boundaries: unified path authorization, download limits by actual bytes read, per-hop browser redirect validation, and archive extraction budgets.
- Source switching in aggregated mode moved into the portrait editor sheet; the scene card button was removed.
- Reworked the visual hierarchy of the sessions home header and scene cards; pinned characters without a session now show "Start chat".
- Token usage records are now written in batches under a character budget, cutting disk syncs without silently dropping history.
- Refined the visual hierarchy of the font and text settings area with an inset panel when expanded.
- Unified the list view-mode icon to GridView and the quick-chat input placeholder to "Say something…".

## v0.8.9 - 2026-11-03

### 新增

- 单会话角色全面升级：接入角色记忆第二版，支持编号证据、逐条入库、待确认与锁定保护、按当轮日期呈现记忆与年度纪念日。
- 新增单会话角色头像裁剪保存，并统一聊天列表显示。
- 新增「角色与提示词」统一入口，说话方式与思考提示按角色独立保存，支持取消、恢复默认与失败重试。
- 新增一次性对话示例：为新建单会话角色提供开场示例，停用提示只显示一次并支持不再提示。
- 新增 WorkBuddy（腾讯 CodeBuddy）OAuth 登录：支持国内版与国际版账号、浏览器授权轮询、token 刷新与在线模型目录。
- Linux 沙盒新增 /app 挂载：AI 可在沙盒内直接读写应用私有目录，MCP 与交互终端同步支持。
- 平板侧边导航栏改为可展开收起的左侧抽屉导航。
- 聊天输入新增 Ctrl+Enter（Command+Enter）硬件键盘发送快捷键。
- Agent 工作区 git 仓库监控重构：实时轮询扫描仓库变更并刷新进度卡片，支持自动发现嵌套仓库。
- 数据便携导入重构为三步流程：支持内容分选、冲突确认、差异保护与原子恢复，迁入会话用户资料转为独立用户画像。
- 更多页整理为五分类并归位应用设置，数据导入导出分栏呈现。

### 修复

- 修复 Anthropic 协议只发送第一条系统提示、其余段落被静默丢弃的问题。
- 修复代码块与表格在消息气泡中被截断、被拆段的问题，含代码块/表格的消息使用更宽的气泡。
- 修复单会话角色气泡在深色模式下整块白底黑字的问题，改为跟随主题表面色。
- 修复归档缺少原话快照时被误判为差异、重复导入需再次确认的问题。
- 修复缺整理模型时记忆整理打断回复的问题，本轮改用已整理内容组装。
- 修复工作区文件哈希缓存毫秒精度漏判导致改动被误判干净的问题。
- 修复旧库升级后单会话记忆历史与出处丢失的问题。
- 修复切档时后台通知唤醒在仓库构造期间回调导致的崩溃。
- 修复对话示例停用提示重复显示的问题。
- 修复分页统计未覆盖完整对话并解除示例邀请百条限制。

### 优化

- 优化默认思考提示词，回复更自然、内容更多，回复气泡数提升到 2~3 个。
- 优化会话列表为轻量查询与自动分页，缓存消息展示计算并后台解析流式文本，启动异步清理遗留临时会话。
- 移除「显示内心独白」开关：独白固定内联显示在正文之后，不再教模型写独白。
- 补齐导入、来源、更多页与记忆评审等多处英/日/韩/繁中翻译。

### English

- Companion-mode characters get a major upgrade: memory system v2 with numbered evidence, per-item storage, pending confirmation and lock protection, date-aware memory presentation and annual anniversaries.
- Added avatar cropping for companion characters with unified display in the chat list.
- Added a unified "Character & Prompts" entry; speech style and thinking prompts are saved per character with cancel, reset-to-default, and retry on failure.
- Added one-time dialogue examples for new companion characters; the disabled-example notice shows once and can be permanently dismissed.
- Added WorkBuddy (Tencent CodeBuddy) OAuth login with CN/International accounts, browser-authorization polling, token refresh, and an online model catalog.
- The Linux sandbox now mounts the app private directory at /app so the AI can read and write it directly; MCP and interactive terminals support it too.
- The tablet side navigation is replaced by an expandable left drawer.
- Added Ctrl+Enter (Command+Enter) hardware keyboard send shortcut in chat.
- Reworked the Agent workspace git watcher: polling scans refresh the progress card in real time and nested repos are discovered automatically.
- Portable data import is rebuilt as a three-step flow with content selection, conflict confirmation, diff protection, and atomic restore; imported user profiles become standalone user personas.
- The More page is reorganized into five categories with app settings moved in place, and data import/export is presented in split panes.
- Fixed Anthropic requests dropping all but the first system prompt segment.
- Fixed code blocks and tables being clipped or split across segments inside message bubbles; such messages use wider bubbles.
- Fixed companion AI bubbles rendering as white-on-dark in dark mode; they now follow the theme surface color.
- Fixed archives without original-message snapshots being flagged as diffs, which forced re-confirmation on repeated imports.
- Fixed memory consolidation aborting replies when no consolidation model is available; already consolidated content is used instead.
- Fixed workspace file-hash caches losing changes within the same millisecond.
- Fixed companion memory history and source attribution being lost on legacy database upgrades.
- Fixed a crash when a profile-switch background notification callback fired during repository construction.
- Fixed the disabled-example notice appearing repeatedly.
- Fixed pagination statistics covering the full conversation and removed the 100-item example invitation limit.
- Reworked the default thinking prompt for more natural, longer replies of 2~3 bubbles.
- Sessions now use lightweight queries with automatic paging, message rendering is cached with background streaming parse, and leftover temporary sessions are cleaned asynchronously at startup.
- Removed the "show inner monologue" toggle: monologue is always shown inline after the message body and the model is no longer taught to write it.
- Completed English/Japanese/Korean/Traditional Chinese translations for import, sources, the More page, and memory review.

## v0.8.8 - 2026-10-30

### 新增

- 新增 Agent 工具循环 Hook：覆盖消息 / 角色 / 模型 / Agent 四类事件，可在工具调用前后提醒或拦截，支持按角色、会话、用户过滤与条件匹配，子代理调用同样生效。
- 新增可视化 Hook 编辑器：可在表单与 JSON 之间双向切换编辑，保留未知字段，并提供工具审计、删除操作守卫、任务完成提醒等模板。
- 插件新增终端权限：可在会话沙箱中执行命令并返回输出、退出码与耗时，高风险命令仍被拦截，需手动授权。
- 工作区支持多选：可批量移动（含跨工作区）、下载、删除，并能在当前目录新建文件夹。
- 待发送附件改为本地暂存：退出会话后附件仍保留，点击发送时才上传，图片与文件支持一次多选，图片可全屏预览。
- 新增 Agent 临时会话：不写入长期记忆、不沉淀技能、不记录用量，结束后自动清理。
- 会话列表支持下拉刷新，加载态与空态也可下拉；右上角改为直接显示导入按钮。
- 会话列表支持左滑快捷操作，长按进入多选后可批量置顶、收藏、归档、删除。
- 会话列表展示待处理事项状态：命令授权 / 提问 / 插件安装占用副标题位置，并按类型切换图标。
- 会话筛选改为半屏筛选抽屉：标题栏双段胶囊入口，支持会话类型与收藏、置顶、归档、公开、按角色筛选及一键重置。

### 修复

- 修复对话框正文过长时底部按钮被挤出屏幕的问题，正文区域改为可滚动。
- 补齐临时会话清理失败提示的多语言文案，修复缺翻译导致的构建检查失败。

### 优化

- 优化技能页与令牌页布局：技能卡片标题独占一行，操作菜单收窄，令牌页分段控件统一。
- 「从 URL 安装」与「从 ZIP 安装」入口统一收进新增下拉菜单。

### English

- Added Agent tool-loop hooks covering message, character, model, and agent events; they can notify or block before and after tool calls, filter by character, session, user and conditions, and also apply to subagent calls.
- Added a visual hook editor with two-way form/JSON editing that keeps unknown fields, plus templates for tool auditing, delete guards, and task-completion reminders.
- Plugins gain a terminal permission to run commands in the session sandbox and read output, exit code and duration; high-risk commands are still blocked and the permission must be granted manually.
- The workspace supports multi-select with batch move (including across workspaces), download, and delete, plus creating folders in the current directory.
- Pending attachments are now staged locally and survive leaving the session; they upload only when you hit send, support multi-select, and images can be previewed full screen.
- Added temporary Agent sessions that skip long-term memory, skill distillation, and token usage, and are cleaned up automatically afterwards.
- The session list supports pull-to-refresh, including in loading and empty states; the overflow menu is replaced by a direct import button.
- The session list has swipe shortcuts, and long-press enters multi-select for batch pin, favorite, archive, and delete.
- The session list shows pending items (command approval, questions, plugin installs) in the subtitle with a matching leading icon.
- Session filters move to a half-screen filter sheet with a dual-segment header entry, covering session type plus favorite, pinned, archived, public, and by-character filters with a reset action.
- Fixed dialog action buttons being pushed off-screen by long body text; the body area now scrolls.
- Added missing translations for temporary-session cleanup failures, fixing a build check failure.
- Refined the skills and tokens page layouts: skill titles take a full line, action menus are narrower, and the tokens page uses a unified segmented control.
- Moved both "install from URL" and "install from ZIP" into the add dropdown menu.

## v0.8.7 - 2026-10-26

### 新增

- 全新外层界面：导航重组为「会话 / 内容库 / 能力 / 我的」四个标签，底栏与侧栏改为扁平样式，主题色板改为中性浅底配单一强调色，并新增 NekoShell 组件库。
- 会话首页新增问候区：结合角色卡与角色记忆生成 AI 问候，可更换欢迎立绘并取景裁切，记忆变化后自动重新生成；本地候选文案随语言切换重写缓存。
- 会话首页新增 banner 支持固定角色：尚无会话的角色也可固定，点击可直接进入、新建会话或弹出固定角色的会话选择面板。
- Agent 新会话新增欢迎页：基于长期记忆生成四条起步建议，点击直接发送，支持换一批并按记忆与语言缓存。
- 新增 AI 模型余额查询：支持 DeepSeek、OpenRouter、Moonshot（Kimi）、SiliconFlow 及 OpenAI 兼容计费接口，查询记录按档案隔离保存，支持密钥脱敏存储。
- 新增 Kimi（月之暗面）模型提供商：接入 Kimi Code 设备码授权登录，模型编辑器与快速设置提供 Kimi 预设。
- AI 模型编辑弹窗重构为三步骤分步全屏编辑器：用途与预设 / 连接与模型 / 参数与确认，提供字段级校验、未保存退出确认与草稿保留。
- 引导页会话模型配置复用分步模型编辑器，支持协议选择、API Key 记忆与模型拉取。
- 会话页新增负一屏概览转场独立组件，概览与会话列表滑动衔接更流畅。
- 版本更新检查支持预发布版语义化排序：正式版优先、rc 数字后缀正确比较。

### 修复

- 修复会话切换与首屏加载时的界面闪烁，等待资料就绪后再渲染并丢弃过期的旧请求结果。
- 修复会话操作横条按各项文案单独计算宽度，解决「置顶/取消置顶」宽度不同时的点击错位。
- 修复长按动作条在窄屏/平板分屏下最右侧动作无法点击的问题，补齐无障碍点击语义。
- 修复一次性辅助任务的 token 用量误记入上一个聊天会话的统计。
- 修复 CI 打包 OOM 与崩溃记录版本号读取兼容问题（minSdk 26 下 longVersionCode 崩溃）。
- 修复派生索引表导致的数据完整性校验误报，FTS 搜索影子表不再被当作未登记表。

### 优化

- 统一设置与列表页面的布局样式：内容限宽居中、分组标题主色、分隔线与箭头图标统一。
- 全局搜索与用量页扁平化改造，新增快捷入口与最近会话。
- 应用默认字号调整为 17sp；全局搜索刷新时机按数据源版本防过期。

### English

- Brand-new outer interface: navigation reorganized into four tabs (Sessions / Library / Capabilities / Profile), flat bottom bar and rail, a near-white neutral palette with a single accent color, and a new NekoShell component library.
- The sessions home adds a greeting area with AI greetings from character cards and memories, swappable portrait with crop, regenerated when memories change; local greeting candidates rewrite per language.
- The sessions home banner supports pinned characters, including those without sessions, with direct entry, new-session dialog, or a pinned-character session picker.
- New Agent sessions get a welcome page with four memory-based starter suggestions that can be sent directly, refreshed, and cached by memory and language.
- Added AI model balance queries for DeepSeek, OpenRouter, Moonshot (Kimi), SiliconFlow, and OpenAI-compatible billing endpoints, with per-profile isolated records and redacted keys.
- Added the Kimi (Moonshot AI) model provider with Kimi Code device-code login and Kimi presets in the model editor and quick setup.
- The AI model editor dialog is now a three-step full-screen editor (purpose & presets / connection & models / parameters & confirm) with per-field validation, unsaved-changes confirmation, and draft retention.
- Onboarding model configuration reuses the step-by-step model editor with protocol choice, API key memory, and model fetching.
- Extracted the dashboard overview transition into a standalone pager component for smoother swiping.
- Update checks now sort pre-release versions semantically: releases beat pre-releases and numeric rc suffixes compare correctly.
- Fixed UI flicker when switching sessions and on first load; stale responses are discarded.
- Fixed session action-strip hit areas by measuring each item's own text width, fixing tap misalignment between pin/unpin.
- Fixed the long-press action strip so rightmost actions are reachable on narrow and split screens, with proper a11y semantics.
- Fixed one-shot helper tasks polluting the previous chat session's token usage stats.
- Fixed CI packaging OOM and crash-recorder version reading on minSdk 26 (longVersionCode crash).
- Fixed data-integrity false positives from derived index tables and FTS shadow tables.
- Unified layout styling across settings and list pages: centered max-width content, accent group titles, consistent dividers and arrows.
- Flattened the global search and usage pages with quick entries and recent sessions.
- The default app font size is now 17sp; global search refreshes discard stale results by data-source revision.

## v0.8.6-rc2 - 2026-10-23

### 新增

- 聊天输入区重构：输入法弹起时切换为双行工具行，含「+」菜单、当前模型胶囊、语音输入与发送/停止按钮；「+」面板改为底部抽屉。
- 实时对话界面重构为呼吸感动效布局：氛围光晕、环形频谱、字幕面板与玻璃质操作按钮。
- 新增阶跃星辰 StepAudio 3 Realtime 语音，支持应用内 Agent 工具调用。
- 新建角色会话改为可搜索的角色选择弹窗，同名角色可按标签定位，开场白支持折叠编辑。
- 内置浏览器新增页面缩放，按标签页保存缩放比例。
- 本地 AI 模型支持通过 HTTP 地址连接；内置浏览器与 Agent 浏览器开放白名单主机明文访问。
- 新增原生崩溃记录，写入 crash/last_crash.txt。

### 修复

- 修复进度步骤详情闪退与点击无响应，超长工具结果截断以避免卡顿。
- 修复启动时子代理任务恢复触发的 Room 主线程崩溃。
- 全应用错误提示统一改为系统 Toast。

### 优化

- 工具步骤优先展示多语言名称，补充子代理工具说明，详情解析失败降级为原文。
- 优化会话列表搜索栏样式，并适配横屏与键盘弹出时的弹窗布局。

### English

- Reworked the chat composer: a two-row toolbar appears with the keyboard, holding the "+" menu, current model chip, voice input, and send/stop; the "+" panel now opens as a bottom sheet.
- The realtime voice screen uses a breathing animated layout with ambient glow, ring spectrum, subtitle panel, and glass action buttons.
- Added StepFun StepAudio 3 Realtime voice with in-app Agent tool calling.
- Creating a character session now uses a searchable character picker with tag-based disambiguation and a collapsible opening message.
- The built-in browser supports page zoom, stored per tab.
- Local AI models can connect over HTTP; the built-in and Agent browsers allow cleartext access to whitelisted hosts.
- Added native crash recording to crash/last_crash.txt.
- Fixed crashes and unresponsive taps in progress-step details; overly long tool results are truncated to avoid stalling.
- Fixed a Room main-thread crash when restoring subagent tasks at startup.
- Unified app-wide error messages as system toasts.
- Tool steps prefer localized names, subagent tool descriptions are complete, and unparsable details fall back to raw text.
- Refined the session-list search bar and dialog layout for landscape and keyboard insets.

## v0.8.6-rc1 - 2026-10-19

### 新增

- 新增单会话角色模式：角色绑定固定聊天窗口，配备独立记忆、核心记忆、经历档案及来源原话回查。
- 支持将本地会话复制迁入单会话角色，并按公开规则重建记忆；提供备份、预览、进度、断点恢复及脱敏错误报告，保留原始资料。
- 单会话角色支持独立聊天主备模型队列与关系评估模型，展示六维关系分数、角色自述、心情、情绪强度和精力，并支持原话核对与事实纠错。
- 记忆设置支持语义对照、向量模型、近期原话预算、整理阈值及回查次数、总额度和单次上限。
- 本地聊天支持会话级 P0 模型选择；思考强度新增自定义参数，并提供角色视角思考与自定义提示词 Beta 设置。
- Agent 支持全局及会话级沙箱环境变量，并提供环境变量填写工具。
- 日志页支持导出完整 UTF-8 日志。

### 修复

- 修复旧数据库升级与大型资料包导入，完善迁入恢复、来源映射和导入数据隔离。
- 修复角色内心想法与正文的流式显示、空格换行及分段解析，并过滤普通历史中的旧思考内容与签名。
- 修复关系评估触发、请求预算、超时处理和无效来源引用；应用回到前台可恢复被中断的评估。
- 修复小上下文下的记忆预算、超容量原话保留、核心与锁定记忆优先级及混合检索排序。
- 修复会话改名同步、创建资格筛选与二级页面返回后的聊天位置保留。
- 修复 Agent AI 气泡正文限宽、内心独白折叠与纯表情显示；表情面板支持独立发送并保留输入草稿。
- 统一液态玻璃弹窗底色，改善弹窗切换时的背景采样交接；自定义工具集编辑关闭后返回模式列表。
- 补齐新增界面的英语、繁体中文、日语与韩语翻译，改善深色主题、大字体和底部安全区适配。

### 优化

- 整理会话列表、聊天设置与角色记忆页面；消息配色与主题色独立，支持分别设置用户与 AI 气泡颜色及可选动态效果。
- 关系状态页提供七套独立皮肤、分层状态卡片与六维分数条。
- 长按消息使用气泡旁悬浮工具条，支持窄屏操作折叠；消息详情和用量页展示模型、Token、缓存及生成统计。
- 高级设置分层折叠，展示提示词占比与实时注入栈；思考设置入口统一为设置行和弹窗。
- 全局 Agent 记忆修改记录支持差异对比、片段高亮及全文查看。

### English

- Added single-session characters with a dedicated chat, independent and core memories, experience archives, and original-message references.
- Local chats can be copied into single-session characters and have memories rebuilt using public rules, with backups, previews, progress, resumable processing, and redacted error reports while preserving the originals.
- Single-session characters support independent primary/fallback chat models and a relationship-evaluation model, with six relationship scores, character descriptions, mood, emotional intensity, energy, source verification, and factual corrections.
- Memory settings include semantic matching, embedding models, recent-message budgets, consolidation thresholds, and recall limits per reply and per call.
- Local chats support session-level P0 model selection; reasoning settings add custom parameters, character-perspective thinking, and custom prompt controls in Beta.
- Agents support global and session-level sandbox environment variables, plus a tool for entering their values.
- The log screen can export complete UTF-8 logs.
- Fixed upgrades from older databases and large archive imports, with improved migration recovery, source mapping, and isolation of imported data.
- Fixed streaming and parsing of character thoughts and replies, preserving spaces and line breaks while filtering old reasoning content and signatures from ordinary chat history.
- Fixed relationship-evaluation triggers, request budgets, timeout handling, and invalid source references; interrupted evaluations can resume when the app returns to the foreground.
- Fixed small-context memory budgets, preservation of oversized pending messages, core and locked memory priorities, and hybrid retrieval ranking.
- Fixed session-name synchronization, character eligibility filtering, and restoration of chat position after returning from secondary screens.
- Fixed Agent reply width, inner-monologue folding, and standalone sticker rendering; stickers can be sent independently without clearing the input draft.
- Unified liquid-glass dialog tint and improved background-capture handoff between dialogs; closing a custom tool-set editor returns to the mode list.
- Completed English, Traditional Chinese, Japanese, and Korean translations for new screens, with improved dark-mode, large-text, and bottom-inset support.
- Refined session lists, chat settings, and character-memory screens; message colors are independent of the theme, with separate user/AI bubble colors and optional animations.
- Relationship screens offer seven independent skins, layered status cards, and six-dimensional score bars.
- Long-press actions use a floating message toolbar with compact layouts; message details and usage screens show models, tokens, cache usage, and generation statistics.
- Advanced settings use collapsible sections with prompt-budget breakdowns and a live injection stack; reasoning controls use consistent settings rows and dialogs.
- Global Agent memory history supports diffs, inline change highlighting, and full-text views.

## v0.8.5 - 2026-10-14

### 新增

- 聊天输入框支持通过 @ 浏览并选择工作区文件，自动插入文件路径。
- Agent 前台通知展示当前会话的中间回复内容。
- Agent 根据模型视觉能力选择图片处理方式，多模态上下文裁剪时保留图片。
- 新增 ElevenLabs、Deepgram、SiliconFlow 原生语音接入，以及 Gemini Live、Grok 实时语音支持。
- TTS 和生图试验场支持模型选择、音色上传、参考图及媒体保存分享。
- AI 配置支持实测并保存模型能力；聊天记录支持服务端游标分页并兼容旧版后端。
- 全局搜索增强消息定位。

### 修复

- 修复 Agent 上下文同步跨运行串扰及多模态上下文裁剪时图片丢失的问题。
- 修复后台 Agent 服务超时、模型请求取消处理和 Codex Responses 能力检测兼容性。
- 修复官网脚本错误，并改善滚动观察器不可用和减少动态效果设置下的兼容性。

### 优化

- 重构全局 Agent 记忆编辑与历史预览，支持历史查看、撤销、冲突合并和来源会话跳转。
- 知识库检索按作用域分批执行并缓存切片评分，操作入口收纳至更多菜单。

### English

- Chat composer lets users browse and select workspace files with @ and inserts their paths.
- Agent foreground notifications display the active session's intermediate reply.
- Agent chooses image handling based on model vision support, and multimodal context trimming preserves images.
- Added native speech integrations for ElevenLabs, Deepgram and SiliconFlow, plus Gemini Live and Grok real-time voice.
- TTS and image generation playgrounds support model selection, voice uploads, reference images, and media save and share.
- AI configuration can test and save model capabilities; chat history supports server cursor pagination with older backend compatibility.
- Improved global search and message navigation.
- Fixed Agent context synchronization leaking across runs and image loss when trimming multimodal context.
- Fixed Agent background-service timeouts and model request cancellation, plus Codex Responses capability detection.
- Fixed website script errors and improved compatibility with browsers without scroll observers or with reduced motion enabled.
- Redesigned global Agent memory editing and history previews, with history, undo, conflict merging, and source-session navigation.
- Knowledge retrieval now batches by scope and caches chunk scoring; actions are grouped in a More menu.

## v0.8.4 - 2026-10-13

### 新增

- 本地图片生成模型支持连通性测试，并显示返回图片数量。
- 内置浏览器将工作区 HTML 管理移至菜单弹窗，简化浏览操作。
- WebDAV 备份与恢复页面展示传输进度，并增强条件写入与兼容回退。
- 导航栏、菜单和弹窗接入液态玻璃样式。

### 修复

- 修复 Android 13+ 通知及录音权限检查，避免无授权时发送通知或启动录音。
- 修复本地 Agent 会话 YOLO 授权未持久保存及 exec 结果重复返回。
- 修复液态玻璃菜单的背景采样显示。

### English

- Local image generation models can be connectivity-tested, with the number of returned images shown.
- Workspace HTML management in the built-in browser now lives in a menu popup for simpler browsing.
- WebDAV backup and restore screens show transfer progress, with improved conditional writes and compatibility fallbacks.
- Liquid-glass styling is now used for navigation bars, menus and dialogs.
- Fixed Android 13+ notification and recording permission checks to prevent unauthorized notifications or recording.
- Fixed local Agent YOLO authorization not persisting across sessions and duplicate exec command results.
- Fixed background sampling in liquid-glass menus.

## v0.8.3 - 2026-10-09

### 新增

- Agent 设置可为新建本地会话默认开启 YOLO 授权。
- 子代理任务支持暂停、恢复、进度恢复与重试沿袭，并改进任务卡片控制和授权审批。
- 新增独立全屏内置浏览器，可同步 Agent 浏览器标签页并浏览工作区网页文件。
- Skills 支持从本地 ZIP 文件安装。
- 后台命令支持在独立 PRoot 进程中并行执行，不占用会话 shell。
- WebDAV 备份与恢复升级：覆盖更多可移植数据，支持冲突手动解决、恢复预览及中断恢复回滚。

### 修复

- 修复更新包校验误判导致 APK 下载后无法自动安装。
- 修复 Agent 工具轨迹恢复和授权记忆。

### 优化

- 强化命令授权、插件请求与分享文件的安全校验。

### English

- Agent settings can enable YOLO authorization by default for new local sessions.
- Sub-agent tasks support pausing, resuming, progress recovery and retries with lineage; task card controls and approval handling are improved.
- Added a standalone full-screen built-in browser that syncs Agent browser tabs and opens workspace web files.
- Skills can now be installed from local ZIP files.
- Background commands can run concurrently in independent PRoot processes without occupying the session shell.
- WebDAV backup and restore cover more portable data and support manual conflict resolution, restore previews and rollback after interrupted restores.
- Fixed valid APK updates being rejected by package verification, which prevented automatic installation.
- Fixed restoration of Agent tool trajectories and remembered authorizations.
- Improved security checks for command authorization, plugin requests and shared files.

## v0.8.2 - 2026-10-06

### 新增

- 经历档案支持查看对应聊天原文：从经历条目可跳转到原聊天并定位到历史段落，返回时保留原浏览位置；原话被删改的来源标记为失效并可刷新。
- 浏览器工具支持本地回环网页与本地网页文件：可打开 localhost / 127.0.0.1 / ::1 等回环地址的明文 http 页面，以及 file:// 或绝对路径的 .html/.htm 文件。
- 工作区的文件与文件夹条目显示最近修改时间。

### 修复

- 修复 Agent 上下文压缩后的历史摘要未发送给模型的问题，并标明历史摘要仅供回忆参考。
- 修复超大消息行导致会话无法打开的问题：打开会话前扫描超限行并按 UTF-8 字节分块截断转存，读取消息时捕获超限异常自动修复重试。
- 修复经历来源在原话被删改后不更新、切换资料库后仍显示旧聊天的问题。
- 修复后台数据库更新打断经历来源与原聊天翻页的问题。
- 补全日语、韩语资源中缺失的繁体中文界面语言选项。

### 重构

- 工具集目录改为自动推导：内置工具声明新增分类字段，新增工具无需再手写目录清单；Skill、数据库、子代理、MCP 等会话工具自动进入 Tools 配置页。
- 精简 subagent_list 输出，只返回任务元信息，任务结果改用 subagent_get 按 id 查询。

### English

- Experience archive entries can open the original chat and jump to the source passage, keeping the previous scroll position on return; edited or deleted sources are marked invalid and refreshable
- The browser tool now supports loopback http pages (localhost / 127.0.0.1 / ::1) and local .html/.htm files
- Workspace files and folders now show their last modified time
- Fixed compressed history summaries not being sent to the model; stored summaries are labeled as recall-only reference
- Fixed very large message rows making a session impossible to open: oversized rows are scanned and truncated by UTF-8 bytes beforehand, and oversized reads are caught, auto-repaired and retried
- Fixed experience sources not updating after the original text is edited or deleted, and stale chats appearing after switching databases
- Fixed background database updates interrupting paging in experience sources and the original chat
- Completed the missing Traditional Chinese language option in the Japanese and Korean resources
- Tool catalog is now derived automatically, so new tools need no manual catalog list; Skill, database, sub-agent and MCP session tools now appear in the Tools configuration page
- Slimmed subagent_list output to task metadata only; use subagent_get to fetch results

## v0.8.1 - 2026-10-02

### 新增

- 新增繁体中文界面语言：设置页语言弹窗新增「繁體中文」，跟随系统时自动识别 zh-TW / zh-HK / zh-MO / zh-Hant；AI 输出语言、Agent 提示词与角色卡生成/翻译同步补繁体分支。
- 新增独立日志查看页：支持等级筛选（全部/错误/警告/信息/调试）、关键词搜索、复制、刷新与清空，本地日志上限由 500 提升至 5000，设置页改为「日志与诊断」区导航入口。
- 日志文案全面多语言化：日志按当前所选语言渲染（简中/繁中/英/日/韩），并补全前台服务、悬浮窗、无障碍、通知监听、自动化、OAuth 等模块诊断日志。
- 支持发送非图片文件作为附件：文本类文件按 MIME 或扩展名判定后解析内容注入上下文（单附件最多 10 万字符），图片显示缩略图、其他文件显示类型图标 + 文件名卡片。
- 平板形态改用左侧悬浮液态玻璃侧边导航栏：宽度 ≥600dp 且高度 ≥520dp 时启用，与底栏互斥，主界面 Tab 自动避让侧栏宽度。
- 数据维护新增一键删除已删除会话的残留工作区：展示工作区数量与总大小并二次确认，单个删除失败不中断；文件界面返回键优先回到工作区列表。
- 用量解析兼容 OpenAI Responses API：input/output tokens、缓存命中与缓存写入字段；扩充 DeepSeek、Qwen、GLM、Grok、GPT-6 Luna、Kimi、MiMo 等模型定价目录；OpenCode Go 模型列表更新，gpt-/grok- 前缀模型改用 Responses 协议。
- 进度卡片工具详情弹窗对工具返回结果做结构化递归解析，并移除描述字段。
- 官网新增五语言本地化与语言切换。
- 新增安全策略文件 SECURITY.md。

### 优化

- 关于页 Logo 移除白色圆形底框改为圆角矩形直裁，版权年份更新为 2025-2026。

### English

- Added Traditional Chinese (zh-TW) interface language: selectable in settings, auto-detected for zh-TW/HK/MO/Hant system locales; AI output language, agent prompts and character card generation/translation follow suit
- New standalone log viewer page with level filters, keyword search, copy, refresh and clear; local log cap raised from 500 to 5000
- Log messages fully localized (zh-CN/zh-TW/en/ja/ko) with diagnostic logs added across modules such as foreground service, floating window, accessibility and automation
- Non-image files can be sent as chat attachments: text files are parsed into context (up to 100k characters each); images show thumbnails, other files show type-icon cards
- Tablets now use a floating liquid-glass side navigation rail (width ≥600dp and height ≥520dp) instead of the bottom bar; main tabs avoid the rail automatically
- Data maintenance adds one-click cleanup of leftover workspaces from deleted sessions, with count and total size confirmed before deletion
- Usage parsing supports the OpenAI Responses API (input/output tokens, cache hit and write fields); expanded model pricing catalog (DeepSeek, Qwen, GLM, Grok, GPT-6 Luna, Kimi, MiMo and more); gpt-/grok- models switched to the Responses protocol
- Progress-card tool detail dialogs parse tool results with structured recursive parsing and drop the description field
- Website adds five-language localization with a language switcher
- Added security policy (SECURITY.md)
- Refreshed the About page logo (removed the white circular frame) and updated the copyright year to 2025-2026

## v0.8.0 - 2026-09-30

### 新增

- 本地角色会话新增可配置的延迟回复：可为会话配置延迟后自动生成回复；设置保存/删除等操作先暂停计时，操作成功才提交撤回，失败时批次保留并由计时重建恢复，消息不再因操作失败丢失；计时到期读取会话失败按瞬时错误退避重试；延迟回复跨会话切换保留，快捷栏与操作面板的压缩按钮在等待期间统一禁用。
- 后台任务完成自动唤醒会话：后台子代理/shell 命令完成时若父会话空闲，自动开一轮 Agent 运行汇报结果（唤醒指令只进上下文不落库，不计入自动命名/长期记忆/技能沉淀等按轮次计数器）；后台任务占用前台服务独立槽位保活，父会话结束后任务不随进程回收；Agent 设置新增「任务完成自动唤醒」开关（默认开启）。
- 子代理进度卡片与嵌套通知路由：嵌套子代理完成通知按层级路由，父任务运行中注入其工具循环，父任务已结束则向上转发或回落会话级；主代理回复/停止后进度卡片持续更新到任务终态，卡片按 id 合并写入委派轮消息，退出会话重进后仍在。
- 子代理任务清单隔离与 Token 统计：子代理的 todo_write / todo_read 改写独立清单，不再覆盖主会话任务列表；记录子代理模型调用的 Token 用量，Tokens 页面新增 subagent 用途标签与配色。
- 缓存 token 计价与用量展示：本地模型新增缓存命中价/缓存写入价；usage 解析兼容 OpenAI/DeepSeek/Anthropic/Gemini 缓存字段，计费按命中价/写入价拆分（无缓存价时按比例兜底）；Token 用量页概览新增平均缓存命中率，记录卡片展示命中徽章，输入 token 可点击查看缓存/未缓存构成；CSV 导出补充缓存命中与缓存写入两列。
- 会话列表为 AI 生成中的会话显示主题色运行竖条：本地模式覆盖聊天/群聊/后台唤醒/自动化触发的完整生命周期，服务器模式由会话 sending 状态同步。
- 后台生成阶段保留停止按钮：标题总结/剧情选项/记忆沉淀/唤醒运行等后台阶段，主操作按钮无草稿时显示停止；有草稿时仍显示发送，保留后台阶段直接发消息抢占的能力。
- Agent 设置支持编辑最大后台子代理数量（1-10）。
- 设置→数据维护新增会话工作区文件管理：可查看所有含文件的工作区（会话已删除的单独分组标记），支持进入目录浏览并删除单个文件或删除整个工作区。
- 消息生图前用聊天模型优化提示词：新增「生图提示词优化」开关（默认开启），生成配图前先把拼接提示词改写为纯画面描述，减少角色卡设定等说明文字被画进图片；未配置聊天模型、队列失败或输出为空时回退原始提示词；用量统计新增「生图提示词优化」分类。
- 文件预览弹窗工具栏新增分享按钮：通过系统分享面板分享文件，所有格式均可分享。
- db_update_skill 支持删除指定附加文件，db_delete_skill 校验技能存在性。

### 修复

- 修复 git 摘要对含 pack 仓库静默失效：pack 对象解压输入/输出缓冲自我覆盖导致读取必然失败，改为缓冲分离并按 pack entry varint 取类型；负缓存不再向并发容器写 null。
- 修复 AI 模型编辑弹窗已保存 Key 回显：下拉框选中项正确回显，手动修改 API Key 时清空选中状态避免与实际密钥不一致。

## v0.7.9 - 2026-09-28

### 新增

- 聊天历史分页加载：超大会话首屏只取最近一页（80 条），滚动到顶部自动加载更早历史，前插消息保持滚动位置不跳底；顶部常驻「加载更早的消息」入口，消息总数改按会话计数展示完整总数。
- 继承角色的 Agent 会话新增可选的长期单会话记忆：压缩上下文时保留近期完整回合原话，更早对话增量整理为可编辑的经历档案（含标签、来源映射与失效处理），并提供范围与返回量受限的记忆、原话回查工具；仅本地模式可开启，默认关闭。
- 工作区文件浏览器新增「打开终端」入口：按来源标签页映射到沙箱挂载点路径，终端未启动时以指定目录启动、已启动时自动切换目录；按会话保留终端输出历史并复用同一 shell。
- 上下文分析支持查看压缩摘要原文：「压缩摘要」条目可点击，弹窗按顺序分段展示各条摘要内容。
- 插件网络能力新增 POST 请求与自定义请求头支持：`http.post` 请求体默认按 application/json 发送（上限 512 KiB），`options.headers` 限 32 项并禁用 host 等宿主接管头部，与 `http.get` 共用公网 HTTPS 校验与 network 权限。

### 修复

- 修复媒体预览弹窗系统栏适配：全屏 HTML 弹窗、链接预览与文件预览弹窗的状态栏、导航栏留白异常。
- 修复记忆回查工具未在工具界面显示：三个回查工具补登记进内置工具目录。
- 修复同会话经历归档并发冲突：压缩与用户补建改为按会话共享互斥锁，避免重复调用模型与撞上来源范围唯一索引。
- 修复大历史尾部全部可保留时仍拒绝载入的问题：边界回退到扫描到的最早一条消息作为占位锚点。
- 放宽工作区文件操作确认策略：会话工作区内操作直接放行，仅共享工作区写入/删除始终确认；兼容 `filename` 参数，避免模型换用参数名绕过确认。

### 优化

- 经历档案页改为单一滚动列表，条目可占满整屏并在滚动后获得全部高度。
- 调整 Markdown 标题字号倍率与段间距，适配手机窄屏排版，避免标题折行压迫正文。

## v0.7.8 - 2026-09-26

### 新增

- 新增自定义表情包：支持 ZIP 批量导入（同名覆盖）、预览改名、重命名与单/批量删除；聊天中发送 `[名称]` 自动渲染表情原图（内联展示、点击全屏），用户消息里的表情标记按需还原为原图注入视觉模型；新增 `list_stickers` / `send_sticker` / `view_sticker` 三个 Agent 工具与 `sticker` 工具集分类；WebDAV 备份与便携归档同步支持表情图片；更多页新增表情包管理入口（简中/英/日/韩）。
- 聊天输入框下方新增可配置快捷工具栏：支持操作项增删、拖拽排序与折叠，配置持久化。
- 新增 Agent 悬浮窗：应用后台时以悬浮窗展示待授权请求与 Android 工具进度，支持拖动、折叠气泡，位置与折叠状态持久化，可直接在悬浮窗内回传「拒绝 / 仅本次 / 始终允许」；带 FLAG_SECURE 防止截图捕获，截图与坐标点击期间临时隐藏或禁用触摸避免干扰；Agent 设置新增「Agent 悬浮窗」开关与授权入口。
- 插件安装支持工作区 ZIP 包与第三方同意确认：`plugin_use` 新增 `install_zip` 动作，可安装会话工作区内 `.zip` 插件包；`install_url` 改为先下载读取清单再经同意弹窗确认；安装前展示协议与权限分组清单（不可记忆、YOLO 不能跳过），仅授予用户勾选权限，安装等待项接入等待中心与系统通知。
- 插件新增私有文件（files）能力：新增 `files` 权限（基础分组、安装时默认勾选），插件页面支持 `<input type="file">` 经系统选择器上传到插件私有目录，宿主 API 提供 `files.list/read/delete` 与 `@files` 虚拟资源访问；含越界路径校验与配额限制（单文件 16 MiB、100 个文件、总量 64 MiB），单个 JS 与入口脚本文本上限提升至 1 MiB。

### 修复

- 修复后台提问通知进入应用后误跳过提问：提问弹窗不再响应遮罩点击，只能通过「跳过」按钮或关闭图标显式跳过；回到聊天界面时重新从等待中心恢复授权/提问弹窗，后台期间事件未送达或页面重建后也能看到弹窗。
- 移除输入框执行中的「发送将排队」提示文案，仅保留「AI 执行中」（中/英/日/韩同步）。

### 重构

- 统一会话内联状态提示：上下文压缩 / 自动技能沉淀 / 自动长期记忆提示统一收敛到 `ChatInlineNotice` 模型与 `inlineNotices` 单一状态流，全部锚定到触发它的消息气泡下方渲染，锚点失效时回退列表末尾。
- 会话列表滚动状态改由 ViewModel 持有：借助 LazyListState 按 item key 跨页面存活，修复进入聊天再返回时列表按重排后 index 定位导致错位、跳回顶部的问题；仅在运行模式或数据库档案真正变更时才清空重建列表。

### 优化

- AI 执行期间在 UI 层禁用手动压缩上下文：快捷工具栏「压缩」操作置灰且点击无效并提示，达到阈值触发的自动压缩保持不变。

## v0.7.7 - 2026-09-25

### 新增

- 本地 MCP 支持在 Alpine 沙盒中运行 stdio 服务：通过 PRoot 在本地 rootfs 内启动 node / npx / python 等运行时，command 与 args 做 POSIX 引号转义防注入，并保护沙盒内部环境变量不被用户 env 覆盖；沙盒不可用时回退为直接运行，沙盒内缺少运行时会提示安装运行时；进程退出原因被记录，退出后新请求立即失败而非空等超时。
- Skill 支持 AI 通过数据库工具直接落盘文件：`db_create_skill` / `db_update_skill` 新增 `skill_md`、`reference_md` 与 `files` 附加文件参数，可按相对路径写入 SKILL.md 同级文件（拦截越界路径与 config.json），兼容对象、JSON 字符串与 `{path, content}` 数组三种入参；创建时校验名称并检测目录冲突，更新支持重命名并同步目录，删除同步清理目录，元数据返回附带文件清单。
- read_image 支持视觉对话模型直接注入图片：对话模型支持视觉时将图片以 data URI 直接注入上下文，不再额外调用视觉模型；不支持视觉时回退到 understand_image；工具结果中的 base64 图片在进度卡片与持久化中统一净化展示。
- Agent 循环中间回复留档：进度卡片按时间顺序记录每轮中间回复正文（单条 20k、总预算受限，按最新优先分配），聊天页内联完整展示（Markdown、不截断、不进详情弹窗）；技能沉淀轨迹与上下文摘要保留中间回复、丢弃思考内容。
- 插件新增 `workspace` 危险权限：有会话时读写会话工作区 `plugins/<插件id>/`，无会话时读写共享工作区；提供 save / list / read / delete 宿主 API（命令侧与页面侧均可用），返回 `file_reference` 可直接用于文件卡片；含 canonical 越界校验与配额限制（单文件 ≤2 MiB、≤500 个文件、总量 ≤32 MiB）。
- 上下文压缩按钮在压缩期间显示进度圈与「压缩中」文案并禁用点击，远程与本地模式一致。

### 修复

- 修复上下文压缩超时中断：单次尝试超时按模型失败处理并继续故障转移，压缩改用与 Agent 同级的 10 分钟超时；上下文压缩改为全量并入摘要且仅在新一轮请求前触发，本轮用户消息不参与摘要；压缩失败时记录日志并按未压缩继续，不中断本轮对话；会话列表预览改取最后一条真实消息。
- 修复插件页面小组件点击无响应：点击模板的 PendingIntent 由广播改为 Activity 并配 FLAG_MUTABLE，避免 Android 12+ 丢弃 extras 导致参数为空。
- 修复低版本 Android 兼容性：着色器 uniform 设置限定 Android 13 及以上，避免低版本崩溃；Skill 导出 ZIP 在 Android 9 及以下直接返回失败，规避 Scoped Storage 限制。

### 优化

- 相邻思考卡片合并为整组圆角卡片：组内首张仅上圆角、末张仅下圆角、中间为直角，非末张底部添加分隔线，单张仍保留四角圆角。
- 技能沉淀轨迹注入上限由 6000 提升至 16000 字符，超长时保留头尾并插入省略标记；工具参数、工具结果与中间回复分别设置预览上限。
- 完善代币来源与用途的本地化文案：新增 plugin 用途与 agent_context_summary 归类，补全 chat / fork / local / agent_memory / session_name / compression / tts / heartbeat_silent / command / utility / decision / embedding / react / web_agent / live2d / workflow / qq 等来源映射，未匹配来源回退原始值。

## v0.7.6 - 2026-09-21

### 新增

- 插件页面（pages[]）：插件可在应用内提供自己的页面，运行在虚拟源 `https://appassets.androidplatform.net/plugin/<id>/`；注入主题 CSS 变量与 `window.__NEKO_THEME__`（跟随浅色/深色就地换肤）；注入 `host.*` 桥与 `window.__NEKO_LAUNCH__`（会话上下文 / 命令参数），单次调用 10s 超时、并发 4、响应 256KB；命令声明 `open_page` 后输入命令直接打开页面（不执行 JS、不发 AI），离页销毁 WebView、崩溃转错误卡片。
- 插件页面支持多页面切换与原生弹窗：`host.ui.openPage(pageId, args?)` 可在同一 WebView 内切换插件目录中的多个 HTML，保留历史且返回键逐页回退；新增 `host.ui.alert/confirm/prompt/select`，`window.alert/confirm/prompt` 与 HTML `<select>` 下拉统一改走应用原生弹窗；资源服务改用 URI 解析并只放行同插件虚拟源内的相对路径，拦截外部地址、越界路径与自定义 scheme。
- 插件权限模型：白名单 12 项（storage / notify / chat.progress / chat.read / characters.read / worldbooks.read / memory.read / network / chat.write / memory.write / characters.write / ai.call），按「清单声明 ∧ 用户授权」双条件生效，危险权限默认不授予；安装与插件卡片提供逐项授权面板，可随时撤销。
- 插件宿主 API：只读 chat.current/sessions/messages、characters.*、worldbooks.*、memory.read、http.get、storage.*、system.info、log、ui.toast/close、progress.update；写入 chat.write（appendMessage / sendMessage / createSession / switchSession）、memory.write、characters.write；ai.call 走聊天故障转移队列（不可自选模型，限流 10 次/分钟、20 万 token/小时）；ui.render 内置模板渲染；事件钩子 message.beforeSend 与 app.lifecycle。
- 插件会话洞察 API：新增 chat.context / chat.session.config / chat.prompt.stack / chat.tool.calls 四个只读接口（命令侧与页面侧均可用，需 chat.read 权限），可读取上下文用量类型明细、提示词栈 token 估算、会话配置与 Agent 任务状态，并按 call id 配对工具调用与结果（done / error / pending）。
- 插件进度卡片 `chat.progress`：插件可向聊天页实时上报进度，支持 content / progress / steps / complete / force；steps 转思考步骤并限制长度，避免不可信脚本撑爆 UI。
- 插件移植辅助：`plugin_use` 新增 inspect（安全解压 + 生态识别 + 权限建议）与 check（页面 / 清单 / API 静态自检）；新增 compat 兼容级别记录并在插件卡片展示。
- 插件界面入口：扩展功能新增插件页面区块（页面数、入口、权限状态、钩子、兼容级别）；负一屏新增「插件页面」网格组件（默认隐藏）；新增桌面小组件「插件页面」。
- Agent 会话支持「继承完整角色能力」：绑定角色的会话可加载角色卡 / 记忆 / 世界书与关系状态，注入现实时间连续性与昼夜节律，运行主动聊天与角色独处生活模拟，可选使用角色卡开场白（local_sessions 新增两列，DB 43 → 44）。
- 新增 Agent 等待处理提醒中心：命令授权与 ask_user_question 等待项统一登记，用户不在该会话（含应用后台）时发送系统通知，点击直接进入对应会话；会话列表新增「等待处理」标签，等待项 10 分钟超时或处理完成后自动撤销通知与标记。
- 子代理新增 outputting 状态：区分「执行工具中」与「输出最终结果中」，`subagent_get` 返回 status / activity / elapsed_seconds / tools_used 并提示无需长 sleep 空等。
- 聊天进度卡片与「思考中」加载气泡融合为一张卡片，消除两个并列加载态的观感。
- 工具调用参数改为「参数名 → 参数值」列表展示，短值同行、长值堆叠。
- Tokens 页面新增「本周」时间范围与 CSV 导出（含 BOM，Android 10+ 走 MediaStore），排行榜改为按当前时间范围在本地聚合。

### 修复

- 修复 Agent 流式思考重复累积与停更的问题：onStart 只触发一次，思考分片逐块转发使思考卡片逐字增长，正文放行或流结束时不再整段补发；详情弹窗改为按偏移量变化判定用户上滑，跟随状态下始终贴住尾部。
- 修复 Token 用量页价格显示：页头改为展示当前范围的估算总价（逐条记录成本汇总，取不到时回退 stats 值），平均价格补充货币单位。
- 修复全局记忆页面键盘弹出时输入框被压缩的问题：输入框改固定高度，页面整体可滚动。
- 加固状态历程页面的 JSON 解析与索引越界防护：缓存损坏不再白屏、切换会话不再越界崩溃、长对话时间线重组不再反复深比较卡顿。

### 重构

- Agent 上下文压缩摘要提示词改为结构化模板：固定 Markdown 小节（目标 / 重要细节 / 工作状态 / 下一步 / 相关文件），要求保留确切的路径、符号、命令、报错文本与 URL，并支持与已有摘要滚动合并（冲突以新历史为准），总长限制 2000 字。

### 优化

- 本地执行授权收紧：安装类命令（npm / pip / apk / cargo 等）与解释器分段不再提供「始终允许」，可被 YOLO 放行但不可记忆；界面读取、截图等操作连 YOLO 也不能跳过。
- `workspace_send_file` 工具描述由「发送文件」改为「交付文件」，中英日韩同步。

## v0.7.6-rc1 - 2026-09-21

### 新增

- 插件页面（pages[]）：插件可在应用内提供自己的页面，运行在虚拟源 `https://appassets.androidplatform.net/plugin/<id>/`；注入主题 CSS 变量与 `window.__NEKO_THEME__`（跟随浅色/深色就地换肤）；注入 `host.*` 桥与 `window.__NEKO_LAUNCH__`（会话上下文 / 命令参数），单次调用 10s 超时、并发 4、响应 256KB；命令声明 `open_page` 后输入命令直接打开页面（不执行 JS、不发 AI），离页销毁 WebView、崩溃转错误卡片。
- 插件权限模型：白名单 12 项（storage / notify / chat.progress / chat.read / characters.read / worldbooks.read / memory.read / network / chat.write / memory.write / characters.write / ai.call），按「清单声明 ∧ 用户授权」双条件生效，危险权限默认不授予；安装与插件卡片提供逐项授权面板，可随时撤销。
- 插件宿主 API：只读 chat.current/sessions/messages、characters.*、worldbooks.*、memory.read、http.get、storage.*、system.info、log、ui.toast/close、progress.update；写入 chat.write（appendMessage / sendMessage / createSession / switchSession）、memory.write、characters.write；ai.call 走聊天故障转移队列（不可自选模型，限流 10 次/分钟、20 万 token/小时）；ui.render 内置模板渲染；事件钩子 message.beforeSend 与 app.lifecycle。
- 插件进度卡片 `chat.progress`：插件可向聊天页实时上报进度，支持 content / progress / steps / complete / force；steps 转思考步骤并限制长度，避免不可信脚本撑爆 UI。
- 插件移植辅助：`plugin_use` 新增 inspect（安全解压 + 生态识别 + 权限建议）与 check（页面 / 清单 / API 静态自检）；新增 compat 兼容级别记录并在插件卡片展示。
- 插件界面入口：扩展功能新增插件页面区块（页面数、入口、权限状态、钩子、兼容级别）；负一屏新增「插件页面」网格组件（默认隐藏）；新增桌面小组件「插件页面」。
- Agent 会话支持「继承完整角色能力」：绑定角色的会话可加载角色卡 / 记忆 / 世界书与关系状态，注入现实时间连续性与昼夜节律，运行主动聊天与角色独处生活模拟，可选使用角色卡开场白（local_sessions 新增两列，DB 43 → 44）。
- 聊天进度卡片与「思考中」加载气泡融合为一张卡片，消除两个并列加载态的观感。
- 工具调用参数改为「参数名 → 参数值」列表展示，短值同行、长值堆叠。
- Tokens 页面新增「本周」时间范围与 CSV 导出（含 BOM，Android 10+ 走 MediaStore），排行榜改为按当前时间范围在本地聚合。

### 修复

- 修复全局记忆页面键盘弹出时输入框被压缩的问题：输入框改固定高度，页面整体可滚动。
- 加固状态历程页面的 JSON 解析与索引越界防护：缓存损坏不再白屏、切换会话不再越界崩溃、长对话时间线重组不再反复深比较卡顿。

### 优化

- `workspace_send_file` 工具描述由「发送文件」改为「交付文件」，中英日韩同步。

## v0.7.5 - 2026-09-19

### 新增

- 安全加固：鉴权拦截器仅在请求主机与服务器地址一致时附加 Bearer Token，修复消息正文中的外链图片可借由全局图片加载器窃取用户令牌的问题。
- 安全加固：自更新链路在下载后校验 APK 的包名与签名证书，与本机已安装版本不一致时判定为下载失败并删除文件。
- 安全加固：无障碍能力新增「排除的应用」设置，命中的应用在界面树、截图、点击、输入、滚动等操作上全部拒绝；界面树与截图不再提供「始终允许」记忆，/yolo 也无法跳过。
- 安全加固：远程配置导入新增 ZIP 路径穿越防护（词法拒绝 + 落盘 canonical 校验），并限制下载包体、解压条目数与解压总量。
- 安全加固：附件下载的文件名按白名单净化并做路径前缀校验，下载体积上限 200MB。
- 安全加固：插件网络请求与从 URL 安装插件禁止访问内网、回环与本机地址，并同时校验域名解析结果；「网络访问」总开关现在也覆盖沙盒终端与插件请求。
- 安全加固：解释器与 shell 类命令（sh/python/node 等）不再支持「始终允许」记忆，确认弹窗只保留「仅本次」。
- 安全加固：WebDAV 根地址强制 HTTPS；聊天内嵌预览 WebView 统一下沉加固（关闭文件 / 内容访问与多窗口、拦截页面导航）；Mermaid 渲染改用 strict 并校验 savePng 入参；会话导出到公共目录前新增明文风险确认。
- Agent 记忆新增「记忆间隔」设置（首轮必抽 + 每 N 轮一次），会话内联提示锚定到触发回复下方，不再固定显示在列表末尾。
- 本地 AI 模型支持启用 / 停用，停用后的模型不再进入故障转移队列，卡片显示「已停用」徽标。
- Skill 支持导出为 ZIP：Android 10+ 写入公共下载目录，Android 9 及以下走系统「创建文档」选择器。
- 工具详情展示工具说明与输入参数：聊天步骤详情弹窗与工具配置页均可查看参数名、说明与是否必填。
- git 变更摘要新增「查看全部更改」子界面，可查看本轮会话全部变更文件与总增减行数，单文件上限由 30 提升到 100。
- 生活模拟心跳新增指数退避（按 2 的幂递增、8 小时封顶），用户重新发言后退避归零；并对记忆文件与角色卡做长度截断。
- URL 预览弹窗新增分享按钮，可交给系统浏览器打开。

### 修复

- 修复 Gemini 官方端点把 API key 拼进 URL query 的问题，改用 x-goog-api-key 头，并避免官方端点被无效 Authorization 头覆盖导致 401。
- 修正 life_sim 心跳 token 记录的来源标记，并在读取时一次性纠正被误标为 web 的历史记录。
- 文本预览支持 UTF-8 / GBK 编码自适应与 BOM 去除，超大内容截断提示，并可「用其他应用打开」。
- 修复 FileProvider 与桌面小组件 receiver 的暴露面问题：共享路径收窄到实际范围，组件 receiver 改为不导出。
- 修复隐私锁下仍会弹出记忆迁移弹窗的问题。
- 修正更新下载来源的过时注释，避免后续维护者重新引入无校验的第三方镜像。

### 重构

- Agent 自动长期记忆改为「先审查再改写」：抽取时注入当前记忆全文，模型按「动作 | 分类 | 内容」输出新增 / 改写 / 删除，单条增删改取代按分类整段覆盖；新增记忆长度上限与生效条数统计。
- Agent 进度卡按轮次拆分思考步骤，思考与工具步骤按真实执行顺序排列，详情弹窗从最新消息取步骤以支持流式跟随。
- 记忆与 Skill 提示词随输出语言本地化，避免其他语言产物混入中文。

### 优化

- 思考正文落库改为从最新一轮往前分配总预算，避免进度卡 JSON 随轮数线性膨胀；步骤上限提升至 400，行内思考预览压成单行。
- 签名口令外置为环境变量 / local.properties，支持 CI 注入而不改动默认签名。
- 工具集与工具文案补齐中英日韩四语言。

## v0.7.4 - 2026-09-16

### 新增

- Agent 长期记忆按数据库 Profile 隔离：记忆文件由全局单一路径改为 `agent/<profile>/global-memory.md`，同一数据库的会话共享记忆，切换数据库即切换到对应 Profile 的记忆；新增记忆迁移弹窗引导把旧版全局记忆迁移到当前 Profile，用户做出选择后不再询问，主动清空的 Profile 不会被反复回填；便携归档读取改为当前 Profile 路径，记忆编辑页订阅变更事件自动重新对齐磁盘内容；记忆工具与文案由「全局 Agent 记忆」更名为「Agent 记忆 / 长期记忆」，中英日韩同步。
- 同步现实时间新增后台静默心跳：开启同步现实时间（含剧情模式、归档、删除、启动 / 切库）时自动注册 / 注销 / 恢复，每 60 分钟生成一次角色生活片段且不向会话发消息；聊天前懒触发与后台心跳共用同一时间戳去重。
- 新增会话级「自动会话命名间隔」（关闭 / 每 5·10·20·30·50 条，默认 10 条）：间隔为 0 时完全关闭自动命名（含首次命名），旧会话沿用原先硬编码的 10 条；local_sessions 新增 auto_name_interval 列，Room 版本 42 → 43。
- 会话命名区分风格：角色扮演会话强调典雅诗意与氛围，Agent 会话强调任务目标整体概括并避免细节；生成的标题最多 12 字，并按相应上限截断清理。
- 聊天气泡内的网址改为可点击链接：图片 / 视频 / 音频仍内联展示，其余网址不再自动抓取并渲染网页，改为胶囊底色加下划线的链接样式，点击后才预览（md/txt 按文本渲染，网页交给 WebView）；链接配色跟随气泡底色，修复与气泡同色导致看不见的问题。
- 工作区列表、聊天气泡文件卡片、技能存储等预览位置支持 Markdown 渲染：统一 Markdown 文件判定（含 text/markdown MIME），文件预览弹窗新增 Markdown 类型，超大文件只读前 20 万字符并提示截断；.md 文件不再交给外部应用打开。
- 文件预览弹窗支持真全屏：顶栏新增全屏按钮，全屏时隐藏顶栏与系统栏、右上角保留悬浮退出按钮，返回键先退出全屏，退出全屏或关闭弹窗自动恢复系统栏。

### 修复

- 修复同步现实时间的角色生活片段永远注入不进 prompt 的问题：生活片段落库缺少 conversation_id。
- 完善后台自动化执行的保活、失败处理与过期时间点补跑：自动化专用前台服务槽位保活（结束后必定释放）；调度约束由必须联网改为不强制联网，本地模式可完全离线执行；重试耗尽时记录失败状态并续排下一次，避免任务静默消失（「跳过」不再被误判为失败）；一次性任务改为成功后才禁用，失败保持启用以支持补跑；新增 10 分钟宽限期判定，错过的时间点仍在宽限期内按原时间补跑，明显陈旧则重新计算下次执行时间。
- 修复聊天消息中夹带零散 HTML 标签的普通回复被误判为网页渲染：现仅当内容为完整 HTML 文档（以 `<html>` 开头）时才交给 WebView。
- 修复会话统计横幅的长数据展示问题：数据较长时（超大 Token 数、长语言文案）横幅内可横向滚动，两枚 chip 始终按内容宽度单行展示，避免「连续活跃」被挤压换行；万亿级（≥1T）数值新增 T 单位缩写。

### 重构

- 工具配置页改为只读展示：移除新建 / 编辑 / 删除 / 启停切换入口及对应表单与确认弹窗，工具清单完全来自动态数据；按会话工具集目录顺序与分组归类，支持分组折叠展开，未归类工具统一落入「其他」组兜底；详情弹窗展示本地化名称、工具 ID、本地化描述与启停状态。
- 清理失效工具定义：从内置工具移除无执行实现的死条目（save_to_memory、read_memory、workspace_skill_copy），避免「有 schema、无实现」的工具出现在界面却无法生效；内置工具补齐逻辑同步清理数据库中已废弃的定义与界面只读后不再可达的自建工具残留行；新增反向漂移守卫测试，断言所有内置定义都有对应的可执行实现。
- 新增四个语言目录的工具描述本地化文案，清理已废弃的工具文案。

### 优化

- 会话筛选卡片交互：再次点击已选中的筛选卡片恢复默认（最近会话）并清空角色筛选状态；禁用卡片点击水波纹，仅保留选中态高亮反馈。
- 工作区文件操作收入「⋯」菜单：移动 / 下载 / 删除不再挤占文件名空间；移动到共享工作区 / 移回会话的确认弹窗改为询问文案，移动结果由 toast 提示。
- 会话详情「高级设置」中，自动状态评估间隔由平铺筛选芯片改为「当前值按钮 + 单选弹窗」，与回复风格等入口交互保持一致。
- Tokens 页面切换动画：分段栏固定在列表顶部、不参与区块切换的淡入淡出，解决切换时新旧 Tab 半透明重叠闪烁；三个区块各用独立列表滚动位置，避免切换分栏时滚动位置被重置；改用对称淡入淡出曲线的交叉淡化。
- 聊天页背景设置卡片移除点击水波纹，避免扁宽卡片的圆形水波纹被圆角裁剪后产生椭圆阴影。

## v0.7.3 - 2026-09-14

### 新增

- 沙箱终端改为真 PTY 交互终端：新增原生 PTY 桥接层（forkpty + termios/ioctl/waitpid/kill），shell 获得真实 TTY，提示符、行编辑、Tab 补全、Ctrl+C、窗口大小变更以及 vi/top 等全屏程序都可正常使用；界面重写为全屏 Canvas 终端，新增终端仿真器（VT/ANSI 序列、256 色与真彩、备用屏幕、回滚历史、选区复制）与终端按键条（Esc/Tab/Enter/Ctrl/方向键/信号）；输入法组词内容不下发，退格与 Ctrl 组合键按终端语义发送，中文输入不会污染命令行。
- 会话工具集新增「模式」：内置极简 / 标准 / 角色卡 / 安卓 / 全能五种模式一键套用，也可自定义模式并命名；聊天面板工具集弹窗新增模式选择芯片与「跟随默认」，并展示当前模式摘要。
- Agent 设置新增「新会话默认工具集」：可配置新会话默认启用的工具集（大类整开关 + 单工具细化），未单独自定义过工具集的会话跟随该默认；会话级自定义优先，两者都没有记录时仍为全部启用。
- Agent 设置新增「浏览器设置」与「沙箱管理」子界面：浏览器可编辑 browser_use 的 User-Agent（移动端/桌面端/自定义）、视口宽高、JavaScript 与图片加载、标签页上限，改动对运行中的会话即时生效；沙箱管理可编辑 apk / pip / npm 镜像源并写入 rootfs，展示 rootfs 状态与沙箱内镜像配置实际内容，支持重置 rootfs。
- 知识库新增「知识库自动检索」开关（默认开启）：关闭后每轮用户输入不再做 RAG 检索，手动搜索与引用标注不受影响；入口在知识库页与 RAG 设置页。

### 修复

- 修复知识库检索后列表 key 冲突导致的闪退：搜索结果与文档列表共用同一个 LazyColumn，命中检索的文档会同时出现在两个区块，且同一文档多切片命中时 id 也相同，测量阶段抛 IllegalArgumentException: Key was already used，检索后任意重组（滚动 / 编辑 / 弹窗）都会崩溃；两组 key 加命名空间前缀，搜索结果补 chunkIndex / charOffset / 内容哈希保证唯一，并抽出为可测函数。

### 重构

- Agent 自动总结 Skill 改为输出标准 SKILL.md：统一 YAML frontmatter（name/description/aliases）+ 一级标题 + 标准小节格式，模型自带 frontmatter 一律重建；新增结构校验（正文 ≥240 字符、≥2 个二级小节、≥3 条步骤，不达标视为 skip）；LocalSkillStorage 新建模板同步标准格式。
- 长期记忆改为固定三分类：按「用户偏好 / 环境与工具 / 长期约定」归并去重，禁止记录一次性任务细节与路径 / 行号 / 版本号等易失信息。
- NekoDialog 底部按钮布局由 Row 改为 FlowRow：按钮在窄屏或大字体下自动换行，避免按钮过多时挤压重叠。

### 优化

- 提高 Skill 沉淀门槛并调整审查提示词：单轮工具调用 5→12、累计 10→30、回合字数 200→600，且本轮至少 2 次工具调用；审查提示词改为默认 skip、宁缺勿滥。
- 剧情图谱界面：进入时不再自动选中默认节点，数据刷新后当前节点不存在则直接清除选中；节点详情弹窗标题限制单行；关系快照由水平滚动改为双列自适应卡片布局。NekoDialog 新增 maxTitleLines 属性，弹窗标题可限制最大行数并在超出时显示省略号。
- 大屏与平板适配：底部导航栏按窗口宽度（Compact / Medium / Expanded）分级调整几何规格（高度、图标、图文并排布局、胶囊最大宽度），新增动态避让高度计算，修复大屏下底栏过度拉伸却仍保持手机端紧凑布局的问题。

## v0.7.2 - 2026-09-12

### 新增

- 新增液态玻璃（iOS Liquid Glass）视觉效果：底部导航栏在 Android 12+ 设备上使用真实背景采样、模糊、饱和度提升与边缘折射，按压时带液态形变；低版本与低内存设备自动降级为普通毛玻璃。
- 角色扮演支持多候选回复（swipes）：重新生成不再删除旧回复，改为追加候选，气泡底部「◀ 1/2 ▶」切换器与左右滑动可随时回看；切换候选会作废对应 TTS 音频并提示重新生成。
- 世界书注入位置 position 真正生效：before_char / after_char 分别拼入角色定义前后（用户自己的 systemPrompt 仍在最前），before_an / after_an 作为提示词末尾独立 system 段；新增 at_depth 按「距对话末尾第 N 条」把条目作为 system 消息插入（默认 4，与酒馆一致）。条目编辑对话框补上插入顺序与展示序号，保存后列表立即重排。
- 世界书新增「命中调试」二级页：入口在世界书列表页顶部（命中范围是当前角色可见的全部世界书），输入测试消息即可看到全部条目的评估结果——得分、召回来源、命中关键词，以及未命中的具体原因（关键词未命中 / 全匹配模式只中一部分 / 需要场景状态触发 / 世界书或条目已禁用 / 未绑定当前角色）。本地模式走本地诊断，服务器模式接上后端 test-match。
- Agent 自动总结 Skill（参考 Hermes 后台 Skill Review）：设置 → Agent 设置新增开关（默认开启）。单轮工具调用 ≥5 或累计 ≥10（用户明确要求时立即触发）后台轻量审查并沉淀 SKILL.md，优先更新本轮用过或已有同类技能，其次才新建，无可复用内容时跳过；聊天界面内联提示「正在自动总结 / 已自动沉淀技能」，结果持久显示，重启后重进会话仍可见；token 用量单独记为「技能沉淀」。
- Agent 工具调用轨迹改为逐条实时落库（新增 local_agent_tool_messages 表）：每条 tool_calls 与工具结果在产生的当下即写入，不再等整轮结束、也不再受内存省略影响；中断后「继续」可完整恢复轨迹，并自动丢弃末尾未完成的工具块（孤儿 tool_calls 会被服务商直接拒收）。
- AI 回复支持就地编辑：气泡操作行与长按菜单均可编辑，只改写文本、不触发重新生成；编辑弹窗默认动作由「重新发送」改为「保存」，破坏性路径降级为次要按钮「保存并重新生成」并在弹窗说明后果。
- 新增模型级停止字符串：本地模型编辑器、AI 模型编辑器与配置 JSON 导入导出均支持，按协议分别翻译为 OpenAI stop / Anthropic stop_sequences / Gemini generationConfig.stopSequences。
- 设置 → Agent 设置新增「输出与预览截断」分组：工具输出上限（默认 50000，范围 1000-200000）与进度卡预览上限（默认 3000，范围 200-20000）可调，主 Agent 与子 Agent 共用。
- 全局 Agent 记忆的保存时间按系统本地时区格式化显示。

### 修复

- 修复本地 token 估算器高估导致上下文占比明显高于服务商用量的问题（一次「你好」请求真实 20k、显示 30k）：根因是 ASCII 标点也按 1 字符 1 token 计。改为 CJK 约 1 token/字符、ASCII 字母数字词约 4 字符/token、ASCII 标点约 3 字符/token，全量工具定义估值由 31.7k 降到 21.3k，Agent 自动压缩阈值（80%）回到真实含义——此前实际占用约 50% 就会触发压缩。
- 修复上下文占比口径不一致的问题（圆环用消息窗口估算、分析行却算进系统提示词，出现「行相加 100%、圆环 12%」）：新增 ContextUsageAccounting 统一为系统提示词 / 工具定义 / 压缩摘要 / 用户消息 / 助手消息 / 工具轨迹 / 其他七类构成，聊天页圆环、+ 面板占比、分析页与服务端回退共用同一分母；Agent 会话首次计入 function-calling 工具定义（此前完全没算，圆环长期偏低）。
- 修复远程模式编辑消息需反向逐条 DELETE 截断历史的问题：改用一直存在但无调用点的服务端 truncate_after，一次 PUT 请求完成「编辑 + 截断」，不再出现删到一半的会话，删除与重新生成也不必再分开。
- 修复消息气泡底部信息栏内容变长时左侧信息被裁掉、或把右侧操作按钮挤出屏幕的问题：左侧信息行改为占用剩余宽度并在内部横向滚动，内容短时行为与原先一致。

### 重构

- Agent 工具输出与进度卡预览截断统一到 AgentToolLimits：原先散落在各工具的 12k/20k/30k/50k/60k 六档收敛为同一上限，语义明确为「设置即硬上限」（模型传入的 max_chars 只能更小，缺省或传 0 都按上限处理）；修复 SubagentRunner 中工具结果未截断导致实时卡片携带全量结果的缺陷（只有落库时才裁剪，造成「看的时候和重启后不一致」）；工具描述中与实现不符的 100000/500000 文案一并修正，并改为按当前设置动态注入生效上限。
- Agent 工具定义组装收敛到单一入口 buildSessionAgentToolDefinitions：请求组装与上下文占比分析共用同一份清单，确保用户关掉工具后占比随之变化；占比分析过滤失败时回退为空清单，不对已关闭的工具计数。
- 移除聊天输入框的草稿字符数与 Token 估算统计提示。

### 优化

- 液态玻璃底栏指示器拖动性能与手势交互优化：左右边缘位置改在 graphicsLayer 绘制阶段读取，避免拖动与动画逐帧触发重组与重排；手势 Initial 阶段代理与 Touch Slop 阈值判定区分普通点击与水平拖动，避免拖动完成误触标签点击；多重动画与 generation 标记消除连续快速拖动的抖动；释放时弹性收敛至最近标签并带震动反馈。
- 聊天气泡文件卡片间距调整：连续文件卡片之间增至 10dp，文件与其它内容相邻增至 6dp，改善多文件排列时的视觉粘连；深色模式下输入框液态玻璃描边减小宽度并淡化透明度。
- 消息存储改进：单条删除改为软删除（local_messages.deleted），DAO 读取侧统一过滤，消除「用户没说话 AI 就回答了」的上下文断点；角色卡 description 进入系统提示词（此前只用于列表展示，酒馆卡导入后等于白填）；世界书注入加字符预算（单条 2000 字符截断、本轮总量 6000 字符封顶），多源召回透传真实 role。
- Room 数据库迁移到 42（依次 40 → 41 → 42）：新增 local_message_variants 候选表、local_messages 的 variant_index / variant_count 列、local_world_book_entries 的 depth 列，均补齐迁移链测试与 schema 快照。

## v0.7.1 - 2026-09-11

### 新增

- 新增一批 Agent 工具：`grep`（工作区正则检索，支持 root 指定检索根目录）、`glob`（通配列举文件）、`web_fetch`（抓取网页并抽取正文纯文本）、`todo_read`（只读当前任务列表）、`shell_job`（长命令后台执行，list/get/kill 管理，完成时通知父会话）、`subagent_kill`（精确终止后台子代理）。
- 子代理治理增强：嵌套深度改按任务树计算（修复后台链可绕过深度限制的问题）、后台子代理并发闸门（上限 3）、后台任务完成自动向父会话注入系统通知、子代理工具清单受会话工具集过滤（父会话关掉的工具不能经子代理复活）。
- Agent 命令授权改为指纹化：普通命令按命令名，git/npm/python 等高危多用途命令追加首个子命令，批准 `git status` 不再顺带放行 `git push`；授权记忆按会话持久化，重启后仍有效。删除工作区文件、写入 `shared://` 或绝对路径、插件 create/update/uninstall 统一走确认弹窗（支持"始终允许"）；新增"网络访问"总开关（设置 → Agent 设置）。
- 工具注册收敛为单一事实源：补齐 `android_step` 的 function-calling 定义（此前模型永远看不到它）、移除三个无实现的"假开关"工具；MCP 工具纳入会话工具集（新增 mcp 大类与前缀兜底归类，未被改动过的动态大类默认启用）。
- 长期记忆改为检索化注入：不再整份每轮注入，按与当前请求的相关性挑选小节（默认 8000 字符预算，含偏好/长期/重要加权）；新增自动长期记忆抽取写入（设置 → Agent 设置 → 自动长期记忆）。
- Agent 模式每轮注入运行环境信息：当前时间（含时区偏移）、设备型号与 Android 版本、工作区布局。
- 新增轮内上下文管理：每次模型调用前检查 token 预算，超限时从最旧开始就地裁剪工具结果正文（最近 6 条不动），自动压缩阈值提前到 80% 预留输出预算；`file_read`/`workspace_read_file` 默认上限收敛至 5 万字符、硬上限 20 万。
- Anthropic 协议支持 prompt caching 断点：system 提示词与工具定义列表打 ephemeral 缓存断点，降低重复调用的输入成本。
- 只读工具并行执行：同一批 tool_calls 中连续的无副作用工具（文件读取、grep/glob、http_get/web_fetch、db 只读等）并行执行（上限 4 个），结果处理仍按模型给出的顺序串行；MCP 运行时改为"连接表短锁 + 每连接一把调用锁"，不同服务可并行，中断可精确到会话。
- AI 气泡在 token 数旁展示生成速度 tok/s（输出 token ÷ 模型生成耗时），并按快慢分级取色（≥20 绿、<8 红）；缺少耗时数据时不展示。
- 为 OpenCode Zen / Go 接口请求自动添加 `User-Agent` 与 `x-opencode-session` 会话路由请求头。
- 平板双栏会话页新增可拖动分隔条与单侧全屏模式：拖动调整左右占比，拖到两端可让列表或聊天全屏，聊天全屏时自动隐藏底部导航栏。
- 液态玻璃底部导航栏新增点击触感反馈，仅切换标签时触发。

### 修复

- 修复 Agent 非流式回复未带 token 用量与生成耗时，导致气泡下方「N tok / tok/s」需退出会话重载后才出现的问题。
- 修复 SSE 流式解析：新增 LocalSseReader 按规范合并同一事件的多条 data 行（不再吞掉后续事件）；修复 Anthropic 扩展思考签名未回传导致下一轮带工具结果的请求被判非法的问题；trimMessages 改为按消息块裁剪，不再产生孤儿 tool 消息、不再丢最后一条用户消息。
- 修复 CI 在境外环境因国内镜像仓库不可用导致插件解析失败的问题。
- 修复无障碍服务 `ACTION_IME_ENTER` 的 lint NewApi 错误（补充 API 30 版本判断）。

### 优化

- `local_messages` 新增 `duration_ms` 列（DB 38 → 39 并补迁移），记录每条回复的模型调用耗时之和（不含工具执行时间），供生成速度展示使用。

## v0.7.0 - 2026-09-08

### 新增

- 新增 Agent 子代理（Subagent）功能：可将独立任务委派给子代理执行，子代理拥有独立上下文，支持前台同步与后台异步运行，可嵌套委派（带最大深度与单轮工具上限防止递归），执行进度以独立思考进度卡片实时推送至聊天界面；在会话工具集新增 subagent 分类（subagent / subagent_list / subagent_get），并提供启用开关、最大嵌套深度、工具上限、默认后台运行等设置项。
- 新增会话级 Agent 工具集选择功能：工具按大类归类，支持按会话持久化自定义工具集（默认全部启用），可在 Agent 会话 + 面板中按大类整体开关、展开细化单工具、一键重置全部启用。
- 新增 Agent 设置界面，支持配置最大工具调用次数（默认 150，范围 1-1000）。
- 消息气泡的 token 数以 k/M 紧凑格式显示。
- `/goal`、`/spec` 命令以彩色胶囊显示并同步用户气泡：输入框内命令字符替换为对应颜色胶囊（图标 + 多语言标签），发送后用户气泡底色切换为命令专属渐变。
- 支持注入会话工作区根目录的 AGENTS.md 作为 Agent 行为指导（不区分大小写，存在且非空时注入每轮对话提示词）。
- 支持创建全新的空白本地数据库：可在数据库档案页「新建空白数据库」，输入显示名创建全新的空白本地数据库并自动切换。
- 会话列表展示会话标签：新增会话标签芯片，最多展示 3 个标签，自动去除空白与去重。
- 支持视觉模型直接读取工具截图：当对话模型支持视觉时，`android_screenshot` 与 `android_step` 将截图以 data URI 注入工具结果，多模态模型可直接查看，无需再调用 understand_image；Anthropic 与 Gemini 原生协议均支持多模态内容解析。
- 增强 Android 操作能力：新增 `android_help` 操作指南及 `android_ui_tap`、`android_ui_swipe`、`android_ui_ime_action`、`android_ui_paste`、`android_wait_for_idle`、`android_step` 等工具；为 `android_ui_tree` 增加可交互元素编号列表，为点击/输入/滚动增加编号定位，并增加手势层与坐标手势回退。
- Agent 运行期间动态更新 + 菜单上下文占比：上下文卡片改为轮询刷新，+ 菜单新增「类型占比」分析区块，状态栏实时展示 Agent 阶段（准备中/思考中/调用工具）。
- Agent 工具在执行进度卡中展示执行耗时（duration_ms）。

### 修复

- 修复排队消息立即发送时产生第二个进度卡片的问题：立即发送的乐观气泡插入当前 AI 处理进度卡片上方，正式消息回包作为替换而非追加，服务器模式不再同一条消息显示两份。
- 修复合并 PR 后 git 摘要对 Windows 绝对路径与缺失 import 的处理：用 `File.isAbsolute` 兼容 POSIX 与 Windows（盘符 `C:\`）两种路径形式。
- 文件变更面板支持共享工作区及其他沙箱路径：`WorkspaceGitDiff.summarize` 支持绝对路径，`LocalAgentToolExecutor` 统一解析相对路径 / `shared://` / 绝对路径。
- Agent 实时记录完成后隐藏 token 类型占比：仅保留上方上下文分析二级入口，不再持续显示静态数据。
- 删除世界书后自动刷新列表：详情页新增 `onBookDeleted` 回调，列表页在返回/回到前台时自动重新加载。
- 优化 MCP HTTP 传输的 URL 规范化与错误提示：去除 URL 尾斜杠、补充 http/https 校验、404 时尝试路径修正重试、自定义 User-Agent、密钥类参数脱敏。
- 调整命令建议面板最大高度，以优化界面布局。

### 重构

- 命令胶囊仅保留文字标签，去掉图标；`CommandCapsule` 背景修饰符改为 `then` 链接方式。
- `agent.core` 提示词补充共享工作区使用说明（`shared://` 前缀与 Linux 沙盒 `/shared` 目录）。

## v0.6.6 - 2026-09-06

### 新增

- 支持沙箱交互式会话（python3 等持续程序）：独立进程 + 专属 stdin/stdout 流式输出，输入直通程序 stdin 并回显，自动为 python/node 等命令补 `-i` 强制 REPL 模式，关闭终端、离开聊天页或切换会话时自动终止进程避免残留。
- 沙箱支持跨会话共享工作区：将共享目录挂载到 `/shared`，旧 rootfs 自动补建目录。
- 新增沙盒文件浏览器：基于沙箱 shell 命令通道的全屏覆盖层，支持目录浏览、≤16KB 文本文件编辑保存（heredoc 写入）、超大文件只读预览与二进制识别，未保存修改退出时确认。
- Agent 工具进度中展示工具执行耗时：进度步骤行与详情弹窗显示 `duration_ms`，毫秒/秒智能格式化。
- `/jmrank` 与 `/jm_search` 支持末尾数量参数，排行翻页合并去重、搜索与排行封面全量爬取，上限提升至 150 条。

### 修复

- 沙箱终端改为全屏覆盖层替代 Dialog：修复导航栏/IME insets 派发不可靠导致输入框贴出屏幕及键盘弹出出现双重空隙的问题，自动拉起软键盘。
- 角色卡网格手机端恢复双列，卡片立绘加高。
- 平板双栏嵌入会话页增加底部悬浮导航栏避让，内容不再被悬浮栏遮挡。

### 优化

- Markdown 渲染排版优化：正文行高提升至 1.6x，标题收紧至 1.35x，各区块新增段距与标题留白，行高随字号缩放保持成比例。

## v0.6.5 - 2026-09-04

### 新增

- Agent 会话展示文件变更 git 摘要卡片与逐文件 diff：进度卡片新增 git_diff 步骤，文件变更汇总常显、逐文件 diff 可展开；file_write / workspace_* / exec_command 等文件变更工具纳入路径追踪，exec 前后快照对比生成摘要（无提交仓库以空树为基线展示新增文件）。
- 本地斜杠命令增加多语言本地化支持：命令描述、用法及未知命令提示跟随应用语言显示（中 / 英 / 日 / 韩）。
- 支持长按命令建议查看完整说明弹窗，展示命令标题、完整描述与别名信息（命令与 Skill 两类候选均支持）。

### 修复

- 平板模式下聊天输入框避让悬浮底栏，不再被底栏胶囊遮挡；角色页网格改为自适应列数、立绘等比缩放，用量页宽屏限宽居中、关键指标一行四列。

### 优化

- 将 workspace_edit_file 改为精准局部编辑（old_string → new_string 替换），避免整文件重写造成误覆盖与上下文 token 浪费。
- 进入会话后 Agent 任务列表默认折叠，不再自动展开。
- /help 尾部展开 /goal 与 /spec 的完整用法指南，命令长按详情弹窗展示完整用法。

## v0.6.4 - 2026-09-02

### 新增

- Agent 会话新增 `/goal` 目标命令：设置持久会话目标并注入每轮提示词，支持 done/clear 子命令。
- Agent 会话新增 `/spec` 规格驱动开发命令：起草 `specs/<功能>/spec.md` → `/spec approve` 批准 → 按规格实现。
- Agent 会话新增 `todo_write` 任务列表工具与可折叠任务面板，任务超出面板高度时可滚动查看。
- Agent 新增 `ask_user_question` 结构化问答工具：支持多问题对话框（单选 / 复选 / 自由文本）与超时管理。
- Agent 会话支持 AI 生成期间消息排队与立即发送：生成期间发送的消息进入 FIFO 队列，可加急立即注入上下文。
- 会话数据新增目标 / 规格字段（数据库 v37→v38 迁移）。

### 优化

- 输入框上方新增目标 / 规格横幅，支持中 / 英 / 日 / 韩多语言。
- 生成或恢复时自动结束未完成的思考卡片，避免残留加载状态。

## v0.6.3 - 2026-08-31

### 新增

- 本地模式的手动上下文压缩改为后台任务；退出会话页面后仍会继续执行，完成后自动刷新消息并反馈结果。
- 会话列表新增滚动状态管理，可在切换页面后保留列表位置。
- 从 GitHub 安装 Skill 时，保留 SKILL.md 同级的全部文件和目录，支持更完整的 Skill 包结构。

### 修复

- 消息数量不足但上下文占用超过 10% 时，现可手动压缩，避免少量超长消息无法释放上下文。
- 本地 MCP 请求统一携带最新 MCP 协议版本头，并补充 HTTP 失败的请求与响应诊断信息。
- Agent 会话使用独立的 10 分钟故障转移超时，避免工具循环或长思考被普通聊天超时中断。

### 优化

- 发送消息期间也可随时切换 YOLO 模式。
- 移除本地模式中依赖 Python、QQ 或远程服务器运行时的无效命令与提示。

## v0.6.2 - 2026-08-29

### 新增

- Agent 新增 plugin_use 内置工具，支持查看、创建、安装（本地 ZIP 或 HTTPS 地址）、更新、启停与卸载本地插件。
- 新增打包在应用内的完整插件开发文档，Agent 首次编写插件前会引导阅读完整规范。
- 聊天中的多媒体文本内容启用 Markdown 渲染，命令补全面板优先展示命令的实际说明。
- 令牌记录卡片展示模型 ID，优先显示实际请求的模型标识。
- AI 生成内容的输出语言（会话标题、记忆摘要、剧情选项、角色卡生成等）跟随应用当前语言设置。

### 修复

- 修复删除消息后因异步竞态被孤儿保留逻辑重新加回的问题。
- 修复插件命令补全列表出现别名的问题，仅保留完整主命令。

### 重构

- 重构「更多」与「扩展功能」页面为语义化分组列表，配色改为深浅色自适应语义色，修复浅色主题对比度问题。

### 优化

- 切换服务商时不再用预设覆盖已填写的模型配置，避免误改用户输入。
- 移除本地命令 /get_fav 与 /agree，不再作为运行时提示命令拦截。

## v0.6.1 - 2026-08-28

### 新增

- 新增本地 ZIP 插件系统，支持插件安装、卸载、启停与权限展示；JM 漫画与轻小说重构为可停用的内置插件，并提供插件开发指南。
- 本地 Agent 新增图片生成工具，可通过文本提示词调用已配置的图片生成模型，并返回可渲染展示的图片。
- 用户消息支持“编辑并重新发送”，编辑后将删除其后历史并重新发起对话。
- 输入 “/” 时展示全部斜杠命令，命令建议面板更高并自动滚动回顶部。
- 新建会话按钮改为下拉菜单，可直接选择角色 / Agent / 群聊三种创建模式。
- 支持长按删除失败的 AI 生图记录。
- 新增喵窝养成所示例插件，演示插件开发规范。

### 修复

- 修复插件清单缺省字段导致的 NPE 崩溃，反序列化前自动补齐可选字段默认值。
- 修复插件命令名规范化正则的双反斜杠转义错误。
- 修复用户消息气泡始终右对齐的问题，即使下方工具栏更宽，气泡也紧贴右边缘。
- 修复 Agent 进度卡片文案未跟随应用语言的问题，“AI 正在思考”等提示现已适配中/英/日/韩。

## v0.6.0 - 2026-08-27

### 新增

- 对话模型可标记为“支持视觉”，发送图片时会直接交给支持视觉的模型处理，并兼容 Gemini 与 Anthropic 图片内容格式。
- 新增原生 `/jm_search` 命令，支持按关键词搜索 JM 站内漫画、合并多页结果、自动切换 API 域名，并展示高清封面、作者及漫画 ID。
- Agent 会话新增专属猫娘图标，便于在会话列表和聊天页快速识别。

### 修复

- 状态历程页不再显示 Agent 会话，仅保留角色会话的状态时间线。

### 优化

- 重构记忆页搜索、筛选与卡片交互，记忆条目可点击整卡展开，分类信息和高优先级内容更易辨识。
- 流式回复现在实时渲染 Markdown 格式。
- 全屏 HTML 对话框和文件预览对话框支持返回键网页导航；无法返回时自动关闭对话框。

## v0.5.9 - 2026-08-25

### 新增

- 新增豆包（Doubao）提供商 Logo 识别，支持按提供商、接口地址或模型名自动匹配图标。
- Agent 工具发送的文件现在会以文件卡片形式展示在聊天中，并支持共享工作区文件引用。
- 本地 Agent 会话新增 YOLO 模式，减少重复命令授权；高风险命令仍会被拦截。

### 修复

- 修复工具负载 JSON 中等号被 HTML 转义后可读性下降的问题。

### 优化

- 优化聊天文件卡片的类型图标、强调色、内边距及相邻内容间距。
- 智能路由开关变更后立即保存设置，并同步保存每日预算配置。
- 优化本地 Agent 命令授权复用，仅对命令链中新增的可执行命令重新请求授权。

## v0.5.8 - 2026-08-21

### 新增

- Agent 会话支持按模型上下文容量自动压缩历史对话，保留完整界面历史并实时显示压缩状态。
- 新增上下文占比分析，可查看系统提示词、消息、摘要和工具调用等内容的 Token 占用。

### 优化

- 思考强度设置按 Agent 与角色会话类型独立保存，并兼容旧版全局设置。
- 故障转移增加上下文容量校验，智能路由配置卡片随模型列表滚动显示。

### 修复

- 修复本地模式删除 MemoryFS 文件时的类别分组和列表同步问题。
- 移除已废弃的 API Keys 扩展入口及相关本地路由。

## v0.5.7 - 2026-08-20

### 新增

- 隐私锁新增后台隐藏与截屏防护：开启后最近任务页预览与后台界面显示为空白，并禁止截屏录屏；切后台时立即锁定界面，确保退出动画期间内容不可见。

### 优化

- 底栏导航切换引入纱幕遮罩机制：切换瞬间无动画瞬切页面，再带阻尼长尾褪去，将瞬切开销藏在纱幕之后，避免卡顿与闪屏；所有过渡统一改用阻尼缓动曲线，Pager 滑动页面按偏离中心程度收敛淡入淡出。
- 漫画封面获取优先使用专辑专属封面图，无专属封面时再回退到第一张漫画图片。
- 生成图片全屏预览的下载按钮移至顶部右上角，与关闭按钮合并为同一排操作按钮组，避免遮挡预览图片。

### 修复

- 语音转文字、图片/文件上传、分享文本、命令补全等程序化插入内容后，输入框光标自动移至末尾，方便继续输入。

## v0.5.6 - 2026-08-18

### 新增

- 消息长按菜单新增 AI 生图功能，支持图生图参考图与多供应商（OpenAI 兼容 / Gemini / Qwen），生成图片可全屏预览并下载。
- WebDAV 增量同步与可移植备份支持聊天 TTS 音频同步，跨设备恢复后音频可正常播放（数据库 v35）。
- WebDAV 自动增量同步支持自定义间隔（1-168 小时）与历史版本保留数量，超出的远端历史版本自动清理。
- 网页搜索工具支持配置 Exa API Key，通过 Bearer Token 认证访问搜索接口。
- Agent 工具执行改为按作用域限制权限，并支持协作式取消。

### 优化

- 默认禁止明文 HTTP 流量，加固网络与浏览器传输安全。

### 修复

- 保护本地诊断日志与启动流程，避免日志异常影响应用启动。
- 补全多语言界面兼容性，完善 CI 构建校验。

## v0.5.5 - 2026-08-16

### 新增

- 新增首次启动快速配置流程，可选择本地或服务器模式，并快速添加常用对话模型。
- 本地 AI 新增 Gemini 原生协议提供者支持。
- Markdown 查看支持更完善的代码块和表格展示。

### 优化

- 启动后可自动打开最近使用的会话。
- Agent 工具输出过长时显示截断提示，界面统一为无描边样式，并调整启动器图标背景色。

## v0.5.4 - 2026-08-16

### 新增

- Agent 会话实时语音支持调用本地 Agent 工具，可在通话中执行工作区、授权确认、MCP、Skill 与数据库相关操作。
- Markdown 标题、段落、列表、表格与内心独白中的 HTTP/HTTPS 链接支持点击后跳转外部浏览器。
- Realtime 语音模型支持填写自定义音色，并保留常用音色预设选择。
- 更新系统支持启动时检查更新、忽略指定版本，以及在更新说明较长时折叠或展开查看。

### 修复

- 优化 Qwen Realtime 的响应创建与音频上传时序，避免服务端自动响应与客户端请求并发导致通话中断。

### 优化

- AI 生成立绘改为未保存预览，用户确认保存角色卡后才会替换当前立绘。
- 更新检查和 APK 下载统一使用 GitHub 官方服务，简化下载流程。

## v0.5.3 - 2026-08-15

### 新增

- 新增火山引擎 SeedRealtime 与智谱 GLM-Realtime 实时语音协议及配置预设
- 新增 Qwen Image 3.0 图像生成模型，并支持为图片生成追加模型提示词
- 实时通话页面新增入场、发言结束和挂断音效，增强界面与肖像进出场动画

### 修复

- 统一实时通话音效与音频控制器的音频使用类型，改善音频输出兼容性

### 优化

- 智能路由按会话模式优化模型评分，Agent 模式优先 GPT/Claude，角色扮演更重视价格
- 更新检查支持多镜像源回退，并在 APK 下载回退前校验文件完整性
- 优化故障转移队列重新排序后的定位与模型状态标识

## v0.5.2 - 2026-08-14

### 新增

- 新增多模态提供者支持（Gemini/GLM/MiniMax/Qwen/豆包）的 TTS 语音合成、STT 语音识别及图片生成能力，支持多厂商分发与宽高比转换
- 支持阿里云 DashScope Qwen Realtime 语音链路：通过 provider/模型名识别 api-ws/v1 端点，音频按 100ms 分包发送，修正字幕重复/跳变，并预合成 Live 会话提示词
- 新增世界书封面管理与列表/网格视图切换功能，支持封面上传与 AI 生成，偏好可持久化
- 新增会话类型筛选功能，快速筛选器区分「角色会话/Agent/收藏/归档」并展示数量统计

## v0.5.1 - 2026-08-14

### 新增

- 新增实时语音对话模式
- 新增数据导出中心，支持 13 类数据按类别批量导出/导入，可选密码加密、凭据强制加密
- 数据导出中心支持详细数据选择和滚动浏览
- 工作区支持长按移动文件进入文件夹
- Token 用量界面新增平均价格与活跃会话展示
- 聊天界面新增命令与 Agent 技能建议
- 设置页面新增开发者性能监视器

### 修复

- 修复底部导航栏标签文本换行问题，限制为单行并以省略号显示溢出内容

### 优化

- 网络请求默认使用 HTTPS，并对 HTTP 请求发出警告
- 完善多语言 UI 覆盖

## v0.5.0 - 2026-08-13

### 新增

- 新增全局搜索与命令中心，可统一搜索会话、消息、角色、世界书、记忆、文件和功能入口
- WebDAV 备份新增增量修订历史与指定版本恢复能力
- 扩展本地 Agent 的 Android 系统操作，支持应用发现与启动、辅助功能操作、通知读取、截图和媒体控制
- 新增可由用户和 AI 查看、编辑的全局 Agent 记忆，并自动注入 Agent 提示词栈
- 本地 AI 模型列表新增按功能筛选，支持分类计数、自定义用途和无结果快速返回

### 重构

- Compose 状态订阅统一改为生命周期感知，并拆分聊天 ViewModel 以降低界面复杂度
- 将本地工作区文件操作拆分为独立仓库，收敛文件访问职责

### 优化

- 完善 Room 数据库迁移链和最新迁移的自动化覆盖
- 启用 Release 代码与资源压缩，并按屏幕密度优化应用图片资源，减小安装包体积
- 本地模型功能筛选改用 Material 图标和独立计数徽标，提升名称与数量的辨识度

## v0.4.10 - 2026-08-13

### 新增

- 新增聊天界面背景自定义功能（关闭/跟随立绘/自定义图片），支持背景强度调节
- 字号调节从固定档位改为 12-24sp 精确滑块调节，并支持「跟随系统字号」开关
- Token 记录增加估算费用（USD）的计算与展示
- 数据库备份支持密码保护凭据导入导出（AI 模型 API Key、MCP 配置、OAuth 账号等）
- 新增 `/wenku8_login` 和 `/wenku_login` 斜杠命令，可在聊天框直接打开 wenku8 登录界面

### 修复

- 完善角色生成与 RAG 设置的多语言适配

## v0.4.9 - 2026-08-09

### 新增

- 为本地 Agent 添加 Android 原生工具支持，涵盖设备信息、电池、剪贴板、链接/应用/设置、日历、闹钟和音量控制

### 修复

- 修复数据库重新导入后角色立绘丢失的问题
- 修复数据库导出未包含故事地图的问题
- 修复首页最近会话筛选按钮的英文和日文标签换行问题

### 重构

- 重构剧情图谱节点卡片与连线渲染，新增顶部状态栏和节点选中高亮

### 优化

- 优化 Token 用量界面与数据库立绘备份
- 优化搜索栏布局，使其在水平方向填满父容器

## v0.4.8 - 2026-08-06

### 新增

- 支持多语言 Agent 提示词和"最近会话显示归档"开关
- 添加本地 Agent 基础行为提示词及集成
- 添加角色卡 AI 翻译功能
- 实现开场白重新生成功能

### 优化

- 优化进度卡片渲染条件，仅本地模式或远程 Agent 会话展示

## v0.4.7 - 2026-08-05

### 新增

- 新增路由可解释性、A/B 测试、RAG 检索增强及自适应 UI 系统
- 路由决策日志与分析、A/B 测试分流（RoutingDecisionLogger/RoutingAnalytics/AbTestSplitter）
- RAG 可调参数、MMR 多样性去重、LLM 重排及引用段落定位
- 大屏双栏布局、无障碍辅助与跟随系统字号
- AI 生成角色卡支持中文、英文、日文、韩文输出
- 本地 AI 模型支持复制（复制后默认不激活并添加时间戳后缀）
- 故事图节点时间戳转换为系统时区显示

### 修复

- 角色详情页图片扩展名检测，正确识别 WebP 格式
- 故事图旧数据无时区时间的回退处理

### 重构

- 重构剧情选项生成系统，优化提示词与默认选项
- 优化 AI 配置中心文本样式，统一使用 Material 主题排版

### 优化

- 会话详情页新增 Toast 提示机制

## v0.4.6 - 2026-08-03

### 新增

- 新增跨会话共享工作区与运行诊断中心
- 实现 Agent 运行安全检查点与中断恢复机制
- 引入 Android Keystore 加密保护敏感凭据
- 检测模型拒答占位文本并触发故障转移至下一个模型
- 增强 OpenAI 兼容性

### 优化

- 优化 Agent 会话世界书注入逻辑
- 将 AI 配置界面硬编码字符串迁移至资源文件并补充多语言支持
- 移除 search_news 工具

## v0.4.5 - 2026-08-01

### 新增

- 支持模型推理/思考内容（reasoning/thinking）的端到端展示
- 为 HTTP MCP 服务添加自定义请求头支持
- 优化 Agent 进度卡持久化与流式事件合并机制
- 增强 Agent 会话体验与消息操作功能

## v0.4.4 - 2026-07-30

### 新增

- 增加智能模型路由与预算提醒
- 增加可在线更新的模型价格目录
- 新增本地知识库与 RAG 检索
- 支持本地任务与工作流后台执行
- 支持端到端加密增量同步（WebDAV）
- 支持世界书动态状态触发条件
- 增加系统分享与快捷入口
- 新增 wenku8 内置浏览器登录功能及自定义 User-Agent 支持
- 重构截图画廊为交互式手机预览模式

### 修复

- 恢复图文消息中的用户气泡
- 精简智能路由预算标签
- 调整模型代理配置位置

### 优化

- 优化关于页面头像显示
- 更新页面样式，为手机模型添加仿真状态栏与实体按键

## v0.4.3 - 2026-07-28

### 新增

- 支持纯文本文件打开及系统下载功能重构
- 新增轻小说搜索、榜单、下载及详情查看功能
- 增强 Agent 工具系统并添加前台保活服务
- 网站文档新增 Agent 模式完整说明与英文 README

### 优化

- 优化文件读取策略，鼓励一次性读取长文本以节省上下文 token
- 迁移 rootfs 标记时不重置用户数据

## v0.4.2 - 2026-07-27

### 新增

- 集成 Alpine Linux 沙盒，为 Agent 提供隔离的 Linux 命令执行环境
- Agent 会话级原生浏览器工具（browser_use）
- 成就存储升级至 V3，支持作用域感知的成就追踪
- 本地 AI 模型独立代理支持

### 优化

- 会话列表日期显示与布局优化

## v0.4.1 - 2026-07-27

### 新增

- 角色、世界书、珍藏会话三大成就体系及作用域隔离机制
- 成就收藏双列卡片视图切换，支持持久化用户选择
- 引入 `LocalChatFailoverExecutor` 统一非流式 LLM 故障转移

### 修复

- Agent 模式"继续"场景下的上下文失忆（持久化跨轮次工具调用历史）
- 珍藏会话统计排除已归档会话，避免重复计数

### 优化

- 角色收集分类文案调整（"角色" → "角色收集"，"收藏" → "拥有"）

## v0.4.0 - 2026-07-26

### 新增

- 本地模式 WebDAV 备份与恢复功能
- 成就系统，支持多层级徽章、范围隔离与解锁动效
- 仪表盘组件（成就系统、角色发现、WebDAV 状态及日志预览）
- 仪表盘小组件（最近会话、Token 构成、本周对比、快捷操作）
- OAuth 账号登录系统与 OpenAI Responses API 协议支持

### 优化

- 优化本地 AI 模型卡片布局与交互
- 重构 AI 配置中心页面布局并优化状态展示
- 引入实际模型标识字段，完善模型排行榜聚合逻辑

## v0.3.10 - 2026-07-24

### 新增

- 重构 TTS 语音合成系统，新增多提供商支持与消息级音频持久化
- 实现基于会话 ID 的实时事件隔离与多会话支持
- 新增隐私锁功能，重构 Markdown 渲染并优化 TTS 与自动命名协调
- 支持角色卡初始状态（initial_state）与 Exa MCP 搜索，优化时间与时区处理

## v0.3.9 - 2026-07-23

### 新增

- 本地模式斜杠命令系统
- 本地 JM 漫画排行与下载功能，优化 PDF 预览和文件浏览
- 为本地耗时命令添加实时进度报告功能

## v0.3.8 - 2026-07-22

### 新增

- 新增关于页面、开源许可证与隐私声明功能
- 本地模式记录首字时间（TTFT）与完成时间（duration）
- 实现会话导入功能（支持本地导出与远程导出格式）
- 引入跨 ViewModel 共享的会话运行时状态管理
- 添加 IPv6 服务器地址规范化支持
- 关于页面增加更新检查结果弹窗与更新详情对话框

### 修复

- 修复关于页面 Logo 加载崩溃并更新官网链接
- 修复 Token 记录排序和分组顺序问题

## v0.3.7 - 2026-07-21

### 新增

- 群聊角色间 @ 触发回复（cross-talk）功能
- 会话级六维关系状态管理与来源选择
- 本地模型 Token 用量标准化解析与估算机制
- Token 用量记录的消息恢复与会话继承机制
- 会话统计仪表板角色头像堆叠渐入动画
- 角色卡立绘变更时同步刷新会话头像，群聊会话图标区分
- 改进 AI 模型配置与故障转移队列 UI

### 变更

- 官网移除故障转移功能卡片，更新日志只保留最新 3 条

## v0.3.6 - 2026-07-21

### 新增

- 群聊模式：支持多角色同会话及消息发送者身份识别，5 种发言策略（轮流、@提及、智能推荐、世界引擎、随机）
- 会话统计仪表盘（负一屏）功能
- 聊天输入框玻璃拟态效果
- 单槽记忆类别策略，将 user_persona 和 recent_digest 改为原子替换
- AI 模型管理页面重构，引入提供商 Logo 及全新模型卡片组件
- 官网新增进阶能力展示与功能面板

### 修复

- 修复本地群聊功能及时间上下文时区问题

## v0.3.5 - 2026-07-21

### 新增

- 支持导入 SillyTavern 酒馆角色卡（PNG 嵌入式、v2/v3 JSON 格式）
- 添加 Nekobot 官方网站页面（`docs/` 目录）
- 新增角色卡六维关系系统并修复高风险工具操作卡住问题
- 新增 Hook 执行日志持久化功能及 Agent 模式上下文增强
- 新增本地数据库工具执行器，支持 AI Agent 模式下的数据库 CRUD 操作
- 添加应用内更新检查与下载安装功能

### 变更

- 将 `web/` 目录下的静态资源迁移至 `docs/` 目录（官网统一入口）

## v0.3.4 - 2026-07-21

### 新增

- 会话状态快照、对话回放与会话导出功能
- 现实时间对齐：现实时间感知、昼夜节律与静默心跳生活模拟
- 会话用户人设/背景配置功能
- 增强 Markdown 解析与渲染，支持 Agent 会话自动命名
- 剧情大纲字符上限提升至 8000
- 优化暗色主题配色，重构搜索栏布局与底栏渐变效果
- 优化 Token 统计与 UI 交互

### 修复

- 修复玩家名误用角色名问题
- 优化括号斜体样式与会话列表排序

## v0.3.3 - 2026-07-20

### 新增

- 小米 MiMo 语音识别支持及多 Provider 路由机制
- 工作区文件读取工具支持按行范围读取和字符数限制参数
- 重构数据维护功能，本地模式新增数据维护入口
- EPUB 正文提取工具并规范化工作区工具返回路径
- 剧情大幻境功能，支持用户自写/粘贴大幻境以引导 AI 生成选项

## v0.3.2 - 2026-07-19

### 新增

- 本地模式 AI 立绘生成、会话草稿缓存、数据库导入导出及主题色切换
- 重构记忆系统，对齐原仓库 MemoryFS 路径规范与会话隔离机制

### 优化

- 优化剧情选项模式下草稿统计的显示位置

### 变更

- 项目许可证由 MIT 切换为 GPL v3

## v0.3.1 - 2026-07-19

### 新增

- 本地模式 Hook 执行引擎及成就式弹窗通知
- Hook 模板、AI 生成工作流、Skill 文件浏览及 MCP 工具卡片展示
- 图片附件视觉识别与自动描述功能
- 本地 AI 会话自动命名功能
- 本地生成停止机制，支持中断模型请求、工具调用和命令进程
- 收藏夹删除功能

### 优化

- 弹窗组件高度自适应及本地 AI 模型编辑表单布局
- 搜索与收藏弹窗交互

### 修复

- 按 purpose 过滤默认激活模型，避免聊天代码误用非 chat 模型
- 持久化 once_per_conversation hook 触发记录到本地存储

## v0.3.0 - 2026-07-17

### 新增

- 本地 Agent 模式：工具调用、命令执行系统与命令授权功能
- 本地 MCP 运行时并集成至 Agent 管线
- Skill 目录式存储系统，支持从 URL 安装与 Agent 读取
- Agent 模式进度卡片与命令授权功能
- 世界书支持多角色绑定
- 剧情模式开关

### 优化

- 统一本地工作区目录并支持多参数名兼容
- 根据会话模式区分 AI 头像/立绘显示逻辑
- 上下文进度条优化
- 优化 AI 消息气泡宽度并默认折叠思考卡片

### 重构

- 将底部导航栏重构为悬浮覆盖层并优化磨砂玻璃质感

## v0.2.6 - 2026-07-17

### 新增

- 中英双语 i18n 与语言切换
- 日语和韩语语言支持

### 修复

- 优化剧情模式 UI 体验，移除重新生成选项功能

## v0.2.5 - 2026-07-17

### 新增

- 远程图片生成支持
- 聊天上下文进度显示
- Mermaid 图表渲染与导出
- 设置页关于信息卡片
- 创建会话时按角色名匹配并自动填充 Prompt 信息

### 优化

- 合并会话概览统计与快速筛选组件，优化搜索栏样式
- 全面优化 UI 组件与聊天界面体验

## v0.2.4 - 2026-07-16

### 新增

- 多数据库 Profile 切换、远程配置导入、视觉/语音 AI 模型及扩展功能 CRUD
- 持久化故障转移协调器与图片生成实验室
- 本地 AI 模型故障转移、PDF 预览与 STT 语音识别
- AI 立绘生成功能，优化多媒体预览与令牌记录界面
- 现代化聊天输入菜单与胶囊式 Composer
- 聊天外部列表状态控制与消息跳转功能
- GIF 动图解码与角色一键建会话功能
- 角色列表视图模式持久化与聊天气泡 UI 优化
- 配置导入器重构，扩展记忆/会话消息/立绘导入功能

### 修复

- 远程故障转移详情字段解析崩溃
- 聊天输入背景重复绘制问题

## v0.2.3 - 2026-07-14

### 新增

- 远程模式下角色立绘/头像上传功能
- 聊天输入布局模式切换
- 背景设定卡片

### 修复

- 修复世界书条目创建/更新接口的响应解析问题

### 重构

- 排行榜 TabRow 替换为自定义分段式切换组件
- 重构剧情选项交互与内心独白解析
- 优化 Markdown 渲染与 UI 交互

## v0.2.2 - 2026-07-14

### 新增

- AI 生成角色卡与世界书条目功能
- 自定义字体支持
- 归档会话管理功能
- 会话概览卡片、快速筛选及会话项视觉优化

## v0.2.1 - 2026-07-13

### 新增

- AI 配置中心：故障转移队列、消息多选模式及通知跳转功能
- 角色绑定、消息收藏与会话通知提醒
- 工作区文件引用、预览与下载功能
- 默认主题色函数

### 修复

- 修复样式预览颜色显示问题

### 重构

- 公开分享功能从会话保存中分离为独立 API
- 本地故事图完整实现：持久化、分支管理、时间线视图及 UI 重构
- Token 用量页面重构：记录卡片、日期分组及性能指标展示
- 状态历程可视化重写

## v0.2.0 - 2026-07-12

### 新增

- 故事图可视化：Canvas 树状布局展示剧情分支，支持分支选择、回滚与重生
- 语音输入：输入栏空态显示麦克风按钮，录音后转写为文字（服务器模式）
- WebDAV 备份与配置迁移功能
- 会话级 TTS、主动聊天、公开分享三项开关配置
- 扩展功能模块：12 个高级配置页面及对应数据层支持
- 自定义主题色与液态玻璃底部导航栏
- 公开分享配置与 TTS 模型选择

### 修复

- 修复提示词合成丢失角色运行时注入内容（状态/关系/记忆/世界书）的问题

### 重构

- 重构本地日志系统：LocalLogger 持久化至 SharedPreferences（上限 2000 条）
- Token 追踪新增 purpose 字段，区分 chat/plot/utility/memory 用途
- AutoState 日志迁移至 LocalLogger，补充失败路径诊断
- 优化状态历程缓存与页面转场动画

## v0.1.2 - 2026-07-10

### 新增

- 实现完整的 AI 管道与角色运行时系统
- 实现完整的角色运行时状态评估与剧情分支系统
- 本地模式核心增强：数据库迁移 v4、Token 用量独立存储、剧情选项本地化、PromptStack 禁用机制及关系六维编辑
- 新增状态历史快照体系与二级 LLM Token 记账，重构记忆抽取逻辑
- 新增自定义提示词与工作区功能

## v0.1.1 - 2026-07-10

### 新增

- 实现本地模式架构，支持直连 AI API 与纯本地数据存储
- 新增角色记忆管理功能，支持浅色/深色主题切换
- 新增样式自定义与多媒体内容渲染功能
- 引入全局响应式状态流，优化登录验证与导航响应
- 支持世界书多角色绑定、流式占位动画与图片加载优化

## v0.1.0 - 2026-07-10

### 新增

- 会话列表支持搜索、筛选与置顶排序，新建会话时可选择角色
- 新增角色状态历程、会话详情及「更多」页面，重构聊天输入栏与排行榜
- 新增消息分叉功能、系统设置独立页面，增强会话详情
- 新增剧情模式选项与频道筛选，优化退出登录流程
- 新增剧情选项推送与骨架加载动画，过滤 thinking_card 消息
- 优化多项 UI 交互细节并扩展数据模型支持

### 修复

- 修复 AI 模型列表与拉取模型接口的解析问题
- 修复新建会话未使用所选角色而误用当前应用角色的问题

### 重构

- 合并搜索与筛选栏，修复新建会话弹窗的布局与回填逻辑
