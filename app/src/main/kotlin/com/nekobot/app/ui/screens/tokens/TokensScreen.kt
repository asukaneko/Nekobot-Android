package com.nekobot.app.ui.screens.tokens

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import com.nekobot.app.ui.components.withoutBorder as border
import com.nekobot.app.ui.screens.chat.formatCacheHitRate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Cached
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import com.nekobot.app.ui.components.BorderlessOutlinedButton as OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.ai.ModelPricingCatalog
import com.nekobot.app.data.model.TokenRankings
import com.nekobot.app.data.model.TokenStats
import com.nekobot.app.ui.BaseViewModel
import com.nekobot.app.ui.navigation.Routes
import com.nekobot.app.data.repository.Resource
import com.nekobot.app.ui.components.ErrorToast
import com.nekobot.app.ui.components.GlassCard
import com.nekobot.app.ui.components.GlassDropdownMenu
import com.nekobot.app.ui.components.LoadingOverlay
import com.nekobot.app.ui.components.NekoDialog
import com.nekobot.app.ui.components.NekoSegmentedControl
import com.nekobot.app.ui.components.SectionHeader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.ConcurrentHashMap
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Token 用量页 ViewModel
 */
@Immutable
internal data class TokenRecordUi(
    val id: String,
    val timestamp: String,
    val date: String,
    val model: String,
    val actualModel: String,
    val purpose: String,
    val source: String,
    val sessionId: String,
    val sessionName: String,
    val input: Long,
    val output: Long,
    val total: Long,
    /** 命中缓存的输入 token（缓存命中率分子，按缓存价计费）。 */
    val cachedInput: Long,
    /** 写入缓存的输入 token（Anthropic，按缓存写入价计费）。 */
    val cacheWrite: Long,
    val cost: String?,
    val estimatedCostUsd: Double?,
    val durationMs: Double?,
    val ttftMs: Double?,
    val estimated: Boolean
)

class TokensViewModel : BaseViewModel() {

    private val _stats = MutableStateFlow<TokenStats?>(null)
    val stats: StateFlow<TokenStats?> = _stats.asStateFlow()

    private val _rankings = MutableStateFlow<TokenRankings?>(null)
    val rankings: StateFlow<TokenRankings?> = _rankings.asStateFlow()

    private val _records = MutableStateFlow<List<TokenRecordUi>>(emptyList())
    internal val records: StateFlow<List<TokenRecordUi>> = _records.asStateFlow()

    private val _dateRange = MutableStateFlow(lastDateRange)
    val dateRange: StateFlow<String> = _dateRange.asStateFlow()

    private val _startDate = MutableStateFlow<String?>(lastStartDate)
    val startDate: StateFlow<String?> = _startDate.asStateFlow()

    private val _endDate = MutableStateFlow<String?>(lastEndDate)
    val endDate: StateFlow<String?> = _endDate.asStateFlow()

    private val _loadedQueryKey = MutableStateFlow<String?>(null)
    internal val loadedQueryKey: StateFlow<String?> = _loadedQueryKey.asStateFlow()

    private var loadJob: Job? = null
    private var loadRequestId = 0L
    private val sessionNameCache = ConcurrentHashMap<String, String>()
    private val pendingSessionNames = ConcurrentHashMap<String, Deferred<String?>>()

    /**
     * 仅保留最后一次筛选请求，避免用户快速切换日期时旧响应覆盖新范围。
     * 排行榜与明细一样只反映当前所选时间范围，因此由同一批记录在本地聚合。
     * 重进页面或切换回已查过的日期范围时先展示快照缓存，再按代次/时效决定后台静默刷新。
     */
    fun load(forceRefresh: Boolean = false) {
        val range = _dateRange.value
        val query = resolveTokenRangeQuery(range, _startDate.value, _endDate.value)
        val isLocal = ServiceContainer.prefs.isLocalMode
        val mode = ServiceContainer.prefs.appMode.toString()
        val dataSourceRevision = ServiceContainer.dataSourceRevision.value
        val currentTokenRevision = ServiceContainer.tokenUsageRevision.value
        val queryKey = tokenUsageQueryKey(
            mode = mode,
            dataSourceRevision = dataSourceRevision,
            range = range,
            startDate = _startDate.value,
            endDate = _endDate.value
        )

        lastDateRange = range
        lastStartDate = _startDate.value
        lastEndDate = _endDate.value

        val cached = usageSnapshots.get(queryKey)
        var appliedCached = false
        if (cached != null && (_stats.value == null || _loadedQueryKey.value != queryKey)) {
            _stats.value = cached.stats
            _records.value = cached.records
            _rankings.value = cached.rankings
            _loadedQueryKey.value = queryKey
            appliedCached = true
        }
        if (!forceRefresh && cached != null &&
            usageSnapshots.isFresh(cached, currentTokenRevision, isLocal, System.currentTimeMillis())
        ) {
            return
        }

        val hadActiveJob = loadJob?.isActive == true
        val requestId = ++loadRequestId
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            setLoading(true)
            clearError()
            try {
                // 已有内容时的后台刷新做短暂防抖合并，避免长任务连续追加用量时反复全量重算
                if (!forceRefresh && (appliedCached || hadActiveJob)) {
                    kotlinx.coroutines.delay(350)
                    if (requestId != loadRequestId) return@launch
                }
                val revisionAtFetchStart = ServiceContainer.tokenUsageRevision.value
                val statsResult = unified.tokenStats(query.range, query.startDate, query.endDate)
                if (requestId != loadRequestId) return@launch
                when (statsResult) {
                    is Resource.Success -> {
                        val value = statsResult.data
                        val parsedRecords = withContext(Dispatchers.Default) {
                            (value.records ?: value.recentRecords ?: emptyList())
                                .mapIndexedNotNull(::parseTokenRecord)
                                // 统一把空格分隔符替换为 'T'，避免 ISO(带T) 与 "yyyy-MM-dd HH:mm:ss"(带空格)
                                // 混合时字符串排序错乱，导致同日记录时间不降序
                                .sortedByDescending { it.timestamp.replace(' ', 'T') }
                        }
                        val computedRankings = withContext(Dispatchers.Default) {
                            buildTokenRankings(parsedRecords)
                        }
                        if (requestId != loadRequestId) return@launch
                        _stats.value = value
                        _records.value = parsedRecords
                        _rankings.value = computedRankings
                        _loadedQueryKey.value = queryKey
                        usageSnapshots.put(
                            queryKey,
                            TokenUsageSnapshot(
                                stats = value,
                                rankings = computedRankings,
                                records = parsedRecords,
                                tokenUsageRevision = revisionAtFetchStart,
                                cachedAtMs = System.currentTimeMillis()
                            )
                        )
                    }
                    is Resource.Error -> showError(statsResult.message)
                    is Resource.Loading -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (requestId == loadRequestId) {
                    showError(e.message ?: string(R.string.tokens_load_failed))
                }
            } finally {
                if (requestId == loadRequestId) setLoading(false)
            }
        }
    }

    companion object {
        private val usageSnapshots = TokenUsageSnapshotCache()
        private var lastDateRange: String = "today"
        private var lastStartDate: String? = null
        private var lastEndDate: String? = null
    }

    /** 导出当前时间范围的明细记录为 CSV 到下载目录。 */
    fun exportCsv(context: Context) {
        val records = _records.value
        if (records.isEmpty()) {
            showToast(string(R.string.tokens_export_csv_empty))
            return
        }
        viewModelScope.launch {
            val fileName = tokenCsvFileName(
                range = _dateRange.value,
                startDate = _startDate.value,
                endDate = _endDate.value
            )
            // 记录里通常只有会话 ID，导出前补全会话名称，否则 CSV 中该列全空
            val sessionNames = withContext(Dispatchers.IO) {
                records.asSequence()
                    .filter { it.sessionName.isBlank() && it.sessionId.isNotBlank() }
                    .map { it.sessionId.trim() }
                    .distinct()
                    .toList()
                    .chunked(SESSION_NAME_RESOLVE_BATCH)
                    .flatMap { batch ->
                        batch.map { id -> async { id to resolveSessionNameOrNull(id) } }.awaitAll()
                    }
                    .filter { !it.second.isNullOrBlank() }
                    .toMap()
            }
            val recordsWithNames = records.map { record ->
                val resolvedName = sessionNames[record.sessionId.trim()]
                if (record.sessionName.isBlank() && !resolvedName.isNullOrBlank()) {
                    record.copy(sessionName = resolvedName)
                } else {
                    record
                }
            }
            val content = withContext(Dispatchers.Default) { buildTokenCsv(recordsWithNames) }
            val saved = withContext(Dispatchers.IO) {
                writeCsvToDownloads(context.applicationContext, fileName, content)
            }
            showToast(
                if (saved) string(R.string.tokens_export_csv_success, fileName)
                else string(R.string.tokens_export_csv_failed)
            )
        }
    }

    fun setDateRange(range: String) {
        if (_dateRange.value == range) return
        _dateRange.value = range
        if (range != "custom" || (_startDate.value != null && _endDate.value != null)) load()
    }

    fun setCustomRange(start: String, end: String) {
        val (normalizedStart, normalizedEnd) = if (start <= end) start to end else end to start
        _dateRange.value = "custom"
        _startDate.value = normalizedStart
        _endDate.value = normalizedEnd
        load()
    }

    /** 同一模式、同一会话仅解析一次名称，避免明细滚动时重复触发网络或数据库查询。 */
    internal suspend fun resolveSessionName(sessionId: String): String =
        resolveSessionNameOrNull(sessionId) ?: sessionId.take(8)

    /** 解析会话名称；会话不存在或解析失败时返回 null（调用方可自行决定兜底展示）。 */
    internal suspend fun resolveSessionNameOrNull(sessionId: String): String? {
        if (sessionId.isBlank()) return null
        val cacheKey = "${ServiceContainer.prefs.appMode}:${ServiceContainer.dataSourceRevision.value}:$sessionId"
        sessionNameCache[cacheKey]?.let { return it }
        val candidate = viewModelScope.async(start = CoroutineStart.LAZY) {
            runCatching {
                when (val result = unified.getSession(sessionId)) {
                    is Resource.Success -> result.data?.displayName?.takeIf { it.isNotBlank() }
                    else -> null
                }
            }.getOrNull()?.also { sessionNameCache.putIfAbsent(cacheKey, it) }
        }
        val request = pendingSessionNames.putIfAbsent(cacheKey, candidate) ?: candidate
        if (request === candidate) {
            candidate.invokeOnCompletion { pendingSessionNames.remove(cacheKey, candidate) }
            candidate.start()
        } else {
            candidate.cancel()
        }
        return request.await()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TokensScreen(onNavigate: (String) -> Unit = {}, onBack: (() -> Unit)? = null) {
    val vm: TokensViewModel = viewModel()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val rankings by vm.rankings.collectAsStateWithLifecycle()
    val records by vm.records.collectAsStateWithLifecycle()
    val dateRange by vm.dateRange.collectAsStateWithLifecycle()
    val startDate by vm.startDate.collectAsStateWithLifecycle()
    val endDate by vm.endDate.collectAsStateWithLifecycle()
    val loadedQueryKey by vm.loadedQueryKey.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val toast by vm.toast.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var showStartPicker by rememberSaveable { mutableStateOf(false) }
    var showEndPicker by rememberSaveable { mutableStateOf(false) }
    var pendingCustomStart by rememberSaveable { mutableStateOf<String?>(null) }
    var pickEndAfterStart by rememberSaveable { mutableStateOf(false) }
    var showMoreMenu by rememberSaveable { mutableStateOf(false) }
    var selectedSection by rememberSaveable { mutableIntStateOf(0) }
    var rankingTab by rememberSaveable { mutableIntStateOf(0) }
    var expandedRecordId by rememberSaveable { mutableStateOf<String?>(null) }
    var visibleRecordCount by rememberSaveable(records.size, dateRange) {
        mutableIntStateOf(RECORD_BATCH_SIZE)
    }
    // 三个区块各自持有独立的滚动状态，切换时不会整列跳回顶部
    val sectionListStates = remember { mutableMapOf<Int, LazyListState>() }

    val rankingData = remember(rankings, rankingTab) {
        when (rankingTab) {
            0 -> rankings?.sessions
            1 -> rankings?.models
            else -> rankings?.purposes ?: rankings?.users
        }
    }
    val parsedRanking = remember(rankingData) {
        rankingData.orEmpty().map(::extractRankEntry)
            .filter { it.name.isNotBlank() || it.sessionId.isNotBlank() }
            .sortedByDescending { it.tokens }
            .take(10)
    }
    val visibleRecords = remember(records, visibleRecordCount) {
        records.take(visibleRecordCount)
    }
    val groupedRecords = remember(visibleRecords) {
        visibleRecords.groupBy { it.date }.toSortedMap(reverseOrder())
    }

    // 模式或本地数据档案切换时自动刷新 Token 用量
    val appMode by ServiceContainer.appModeFlow.collectAsStateWithLifecycle()
    val dataSourceRevision by ServiceContainer.dataSourceRevision.collectAsStateWithLifecycle()
    val contentIsCurrent = loadedQueryKey == tokenUsageQueryKey(
        mode = appMode.toString(),
        dataSourceRevision = dataSourceRevision,
        range = dateRange,
        startDate = startDate,
        endDate = endDate
    )
    val rankingIsCurrent = contentIsCurrent
    // Agent 每完成一轮工具调用就追加一条用量记录：已打开本页时跟着刷新，不必等整轮结束。
    val tokenUsageRevision by ServiceContainer.tokenUsageRevision.collectAsStateWithLifecycle()
    LaunchedEffect(appMode, dataSourceRevision, tokenUsageRevision) { vm.load() }

    LaunchedEffect(toast) {
        if (toast != null) {
            Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
            vm.clearToast()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    // 用量现在是「能力」页进入的详情页，因此顶部带返回
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.common_back),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                },
                title = {
                    Text(
                        stringResource(R.string.tokens_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    TokenDateFilterButton(
                        selectedRange = dateRange,
                        startDate = startDate,
                        endDate = endDate,
                        onRangeSelect = vm::setDateRange,
                        onCustomSelect = {
                            pendingCustomStart = null
                            pickEndAfterStart = true
                            showStartPicker = true
                        }
                    )
                    IconButton(
                        onClick = { vm.load(forceRefresh = true) },
                        enabled = !loading
                    ) {
                        if (loading && stats != null) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(19.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.tokens_refresh),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Box {
                        IconButton(onClick = { showMoreMenu = true }) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.tokens_more_actions),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        GlassDropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.tokens_export_csv)) },
                                leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    vm.exportCsv(context)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.tokens_route_history)) },
                                leadingIcon = { Icon(Icons.Filled.Route, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    onNavigate(Routes.ROUTING_HISTORY)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.tokens_ab_test_settings)) },
                                leadingIcon = { Icon(Icons.Filled.Science, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    onNavigate(Routes.AB_TEST_SETTINGS)
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            // 平板适配：宽屏下内容约束到最大宽度并水平居中，避免卡片整行拉伸
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize()
                    .padding(start = 16.dp, top = 12.dp, end = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                error?.let {
                    ErrorToast(message = it, onShown = { vm.clearError() })
                }

                // 会话筛选同款分段控件；固定在列表上方，不参与内容过渡
                NekoSegmentedControl(
                    options = listOf(
                        stringResource(R.string.tokens_tab_overview),
                        stringResource(R.string.tokens_tab_rankings),
                        stringResource(R.string.tokens_tab_records)
                    ),
                    selectedIndex = selectedSection,
                    onSelect = { selectedSection = it }
                )

                // 只有区块内容做交叉淡化：进/出使用同样的时长与缓动，两者不透明度之和恒为 1，
                // 过渡途中不会露出背景（旧实现进入延迟 20ms、时长 260/160ms 不对称，会先变暗再变亮）。
                AnimatedContent(
                    targetState = selectedSection,
                    transitionSpec = {
                        fadeIn(
                            animationSpec = tween(
                                durationMillis = TOKEN_SECTION_FADE_MS,
                                easing = TokenSectionFadeEasing
                            )
                        ) togetherWith fadeOut(
                            animationSpec = tween(
                                durationMillis = TOKEN_SECTION_FADE_MS,
                                easing = TokenSectionFadeEasing
                            )
                        )
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "tokenSectionContent"
                ) { section ->
                    LazyColumn(
                        // 每个区块各自记住滚动位置，来回切换不会跳回顶部
                        state = sectionListStates.getOrPut(section) { LazyListState() },
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 110.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val selectedSectionIsCurrent = if (section == SECTION_RANKINGS) {
                            rankingIsCurrent
                        } else {
                            contentIsCurrent
                        }
                        if (!selectedSectionIsCurrent) {
                            if (loading) {
                                item(key = "scope_loading", contentType = "status") {
                                    TokenScopeLoading()
                                }
                            }
                        } else when (section) {
                            SECTION_OVERVIEW -> stats?.let { currentStats ->
                                // 当前范围估算总价：逐条记录成本汇总（服务端缺省时按模型定价实算）
                                val rangeTotalPrice = resolveTokenRangeTotalPrice(records, currentStats)
                                item(key = "usage_hero", contentType = "summary") {
                                    TokenUsageHero(
                                        stats = currentStats,
                                        dateRange = dateRange,
                                        startDate = startDate,
                                        endDate = endDate,
                                        totalPrice = rangeTotalPrice
                                    )
                                }
                                item(key = "key_metrics", contentType = "summary") {
                                    TokenKeyMetrics(stats = currentStats, records = records)
                                }
                            }

                            SECTION_RANKINGS -> item(key = "rankings", contentType = "rankings") {
                                GlassCard(modifier = Modifier.fillMaxWidth()) {
                                    SectionHeader(
                                        title = stringResource(R.string.tokens_rankings_title),
                                        subtitle = stringResource(R.string.tokens_rankings_scope_range)
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    NekoSegmentedControl(
                                        options = listOf(
                                            stringResource(R.string.tokens_ranking_sessions),
                                            stringResource(R.string.tokens_ranking_models),
                                            stringResource(R.string.tokens_ranking_purposes)
                                        ),
                                        selectedIndex = rankingTab,
                                        onSelect = { rankingTab = it }
                                    )
                                    Spacer(Modifier.height(14.dp))
                                    if (parsedRanking.isEmpty()) {
                                        Text(
                                            stringResource(R.string.common_empty_data),
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        val maxTokens = parsedRanking.maxOf { it.tokens }.coerceAtLeast(1L)
                                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                            parsedRanking.forEachIndexed { idx, entry ->
                                                RankingBarRow(
                                                    rank = idx + 1,
                                                    name = when (rankingTab) {
                                                        0 -> rankingSessionName(entry, vm::resolveSessionName)
                                                        2 -> purposeLabel(entry.purpose.ifBlank { entry.name })
                                                        else -> entry.name
                                                    },
                                                    tokens = entry.tokens,
                                                    maxTokens = maxTokens
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            SECTION_RECORDS -> {
                                if (records.isEmpty()) {
                                    item(key = "records_empty", contentType = "status") {
                                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                                            Text(
                                                stringResource(R.string.common_empty_data),
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                } else {
                                    item(key = "records_header", contentType = "section_header") {
                                        SectionHeader(
                                            title = stringResource(R.string.tokens_records_title),
                                            subtitle = stringResource(R.string.tokens_records_count, records.size),
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                        )
                                    }
                                    groupedRecords.forEach { (date, dateRecords) ->
                                        item(key = "date_$date", contentType = "date_header") {
                                            TokenRecordDateHeader(date)
                                        }
                                        dateRecords.forEach { record ->
                                            item(key = record.id, contentType = "token_record") {
                                                TokenRecordCard(
                                                    record = record,
                                                    expanded = expandedRecordId == record.id,
                                                    onToggle = {
                                                        expandedRecordId = if (expandedRecordId == record.id) null else record.id
                                                    },
                                                    resolveSessionName = vm::resolveSessionName
                                                )
                                            }
                                        }
                                    }
                                    if (visibleRecordCount < records.size) {
                                        item(key = "records_load_more", contentType = "controls") {
                                            OutlinedButton(
                                                onClick = { visibleRecordCount += RECORD_BATCH_SIZE },
                                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                            ) {
                                                Text(
                                                    stringResource(
                                                        R.string.tokens_load_more,
                                                        records.size - visibleRecordCount
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        item(key = "bottom_space", contentType = "spacer") {
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }

            // 仅首次（尚无数据）加载时盖全屏遮罩；已有数据的刷新不再黑屏，避免切回本页时生硬闪烁。
            LoadingOverlay(visible = loading && stats == null)
        }
    }

    // 起始日期选择器
    if (showStartPicker) {
        NekoDatePickerDialog(
            initialDate = startDate,
            onConfirm = { millis ->
                val dateStr = formatDate(millis)
                val currentEnd = endDate
                showStartPicker = false
                if (dateStr.isNotBlank()) {
                    if (pickEndAfterStart || currentEnd == null) {
                        pendingCustomStart = dateStr
                        showEndPicker = true
                    } else {
                        vm.setCustomRange(dateStr, currentEnd)
                        pickEndAfterStart = false
                    }
                }
            },
            onDismiss = {
                pendingCustomStart = null
                pickEndAfterStart = false
                showStartPicker = false
            }
        )
    }

    // 结束日期选择器
    if (showEndPicker) {
        NekoDatePickerDialog(
            initialDate = endDate,
            onConfirm = { millis ->
                val dateStr = formatDate(millis)
                showEndPicker = false
                if (dateStr.isNotBlank()) {
                    val currentStart = pendingCustomStart ?: startDate ?: dateStr
                    vm.setCustomRange(currentStart, dateStr)
                }
                pendingCustomStart = null
                pickEndAfterStart = false
            },
            onDismiss = {
                pendingCustomStart = null
                pickEndAfterStart = false
                showEndPicker = false
            }
        )
    }
}

private const val SECTION_OVERVIEW = 0
private const val SECTION_RANKINGS = 1
private const val SECTION_RECORDS = 2
private const val RECORD_BATCH_SIZE = 20

/** 导出 CSV 前解析会话名称的并发批大小，避免会话较多时串行请求过慢。 */
private const val SESSION_NAME_RESOLVE_BATCH = 4

// 区块切换的淡入淡出时长：进/出必须一致，交叉淡化时总不透明度才恒为 1（不会露出背景闪一下）
private const val TOKEN_SECTION_FADE_MS = 220
private val TokenSectionFadeEasing = androidx.compose.animation.core.CubicBezierEasing(
    0.22f,
    1f,
    0.36f,
    1f
)

/**
 * 实际查询参数：服务端不保证支持 "week"，因此把本周换算为 custom 的日期闭区间，
 * 本地与远程两种模式都能按同一口径过滤。
 */
private data class TokenRangeQuery(
    val range: String,
    val startDate: String?,
    val endDate: String?
)

private fun resolveTokenRangeQuery(
    range: String,
    startDate: String?,
    endDate: String?
): TokenRangeQuery = when (range) {
    "week" -> TokenRangeQuery("custom", weekStartDate(), todayDate())
    "custom" -> TokenRangeQuery("custom", startDate, endDate)
    else -> TokenRangeQuery(range, null, null)
}

/** 本周起始日（周一），yyyy-MM-dd。 */
private fun weekStartDate(): String =
    LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()

private fun todayDate(): String = LocalDate.now().toString()

private fun tokenUsageQueryKey(
    mode: String,
    dataSourceRevision: Long,
    range: String,
    startDate: String?,
    endDate: String?
): String {
    val query = resolveTokenRangeQuery(range, startDate, endDate)
    return listOf(
        mode,
        dataSourceRevision,
        query.range,
        query.startDate.orEmpty(),
        query.endDate.orEmpty()
    ).joinToString("|")
}

@Composable
private fun TokenScopeLoading() {
    GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.common_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TokenDateFilterButton(
    selectedRange: String,
    startDate: String?,
    endDate: String?,
    onRangeSelect: (String) -> Unit,
    onCustomSelect: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val ranges = listOf(
        "today" to stringResource(R.string.tokens_range_today),
        "week" to stringResource(R.string.tokens_range_week),
        "month" to stringResource(R.string.tokens_range_month),
        "total" to stringResource(R.string.tokens_range_total),
        "custom" to stringResource(R.string.tokens_range_custom)
    )
    val selectedLabel = ranges.firstOrNull { it.first == selectedRange }?.second.orEmpty()
    Box {
        IconButton(onClick = { expanded = true }) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.CalendarMonth,
                    contentDescription = stringResource(R.string.tokens_date_filter, selectedLabel),
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
        GlassDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 210.dp)
        ) {
            ranges.forEach { (range, label) ->
                DropdownMenuItem(
                    modifier = Modifier.semantics {
                        selected = range == selectedRange
                    },
                    text = {
                        Column {
                            Text(label)
                            if (range == "custom" && startDate != null && endDate != null) {
                                Text(
                                    "$startDate  —  $endDate",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    trailingIcon = if (range == selectedRange) {
                        {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else null,
                    onClick = {
                        expanded = false
                        if (range == "custom") onCustomSelect() else onRangeSelect(range)
                    }
                )
            }
        }
    }
}

@Composable
private fun TokenUsageHero(
    stats: TokenStats,
    dateRange: String,
    startDate: String?,
    endDate: String?,
    // 当前范围的估算总价（USD，由记录逐条成本汇总，取不到时由 stats 兜底）
    totalPrice: Double?
) {
    val input = stats.todayInput ?: 0L
    val output = stats.todayOutput ?: 0L
    val breakdownTotal = input + output
    val inputFraction = if (breakdownTotal > 0L) input.toFloat() / breakdownTotal else 0f
    val rangeLabel = tokenRangeLabel(dateRange)
    val total = tokenRangeTotal(stats, dateRange)
    val shape = RoundedCornerShape(24.dp)
    // 本周范围由客户端换算，展示时补上起止日期
    val weekSpan = remember(dateRange) {
        if (dateRange == "week") listOf(weekStartDate(), todayDate()) else null
    }
    val displayStart = weekSpan?.firstOrNull() ?: startDate
    val displayEnd = weekSpan?.lastOrNull() ?: endDate

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface, shape)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            .padding(20.dp)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(112.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.05f))
        )
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.DataUsage,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    rangeLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(11.dp))
            Text(
                formatTokenCount(total),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                // 大数字下方的说明行改为该范围的估算价格（记录成本汇总；取不到时回退为 Token 文案）
                text = totalPrice
                    ?.let { stringResource(R.string.tokens_hero_cost, formatUsdCost(it)) }
                    ?: stringResource(R.string.tokens_stat_token),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if ((dateRange == "custom" || dateRange == "week") && (displayStart != null || displayEnd != null)) {
                Spacer(Modifier.height(3.dp))
                Text(
                    listOfNotNull(displayStart, displayEnd).joinToString("  —  "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(17.dp))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 11.dp)) {
                    Row {
                        TokenHeroMetric(
                            label = stringResource(R.string.tokens_input),
                            value = input,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        TokenHeroMetric(
                            label = stringResource(R.string.tokens_output),
                            value = output,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            alignEnd = true
                        )
                    }
                    Spacer(Modifier.height(9.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (breakdownTotal > 0L) MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
                                else MaterialTheme.colorScheme.outline
                            )
                    ) {
                        if (breakdownTotal > 0L) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(inputFraction)
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TokenHeroMetric(
    label: String,
    value: Long,
    color: Color,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = false
) {
    Column(
        modifier = modifier,
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            formatTokenCount(value),
            style = MaterialTheme.typography.titleMedium,
            color = color,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun TokenKeyMetrics(stats: TokenStats, records: List<TokenRecordUi>) {
    // 指标瓦片布局：窄屏或大字体单列；宽屏（>=720dp）一行四个；其余两列
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val bigFont = LocalDensity.current.fontScale >= 1.3f
    val tilesPerRow = when {
        screenWidthDp < 340 || bigFont -> 1
        screenWidthDp >= 720 -> 4
        else -> 2
    }
    // 平均缓存命中率：服务商未上报缓存信息时显示「—」（口径与聊天上下文分析页一致）
    val averagePrice = records.asSequence()
        .mapNotNull { record -> record.cost?.toDoubleOrNull() ?: record.estimatedCostUsd }
        .toList()
        .let { prices ->
            if (prices.isNotEmpty()) {
                formatUsdCost(prices.average())
            } else {
                val totalCost = stats.estimatedCost?.toDoubleOrNull()
                val messageCount = stats.messageCount ?: 0L
                if (totalCost != null && messageCount > 0) formatUsdCost(totalCost / messageCount) else "—"
            }
        }
        .let { value ->
            // 平均价格标注货币单位；未取到价格时保持占位符
            if (value == "—") value else stringResource(R.string.tokens_price_unit, value)
        }
    val items = listOf(
        TokenStatItem(
            label = stringResource(R.string.tokens_stat_messages),
            value = formatTokenCount(stats.messageCount ?: 0L),
            icon = Icons.Filled.ChatBubbleOutline,
            tint = MaterialTheme.colorScheme.primary
        ),
        TokenStatItem(
            label = stringResource(R.string.tokens_stat_avg_per_msg),
            value = String.format(Locale.US, "%.0f", stats.avgTokensPerMsg ?: 0.0),
            icon = Icons.Filled.DataUsage,
            tint = MaterialTheme.colorScheme.secondary
        ),
        TokenStatItem(
            label = stringResource(R.string.tokens_stat_cache_hit_rate),
            value = formatCacheHitRate(stats.cacheHitRate),
            icon = Icons.Filled.Cached,
            tint = MaterialTheme.colorScheme.tertiary
        ),
        TokenStatItem(
            label = stringResource(R.string.tokens_stat_avg_price),
            value = averagePrice,
            icon = Icons.Filled.Speed,
            tint = MaterialTheme.colorScheme.primary
        )
    )
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        SectionHeader(title = stringResource(R.string.tokens_metrics_title))
        Spacer(Modifier.height(12.dp))
        if (tilesPerRow == 1) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items.forEach { item ->
                    TokenStatTile(
                        label = item.label,
                        value = item.value,
                        icon = item.icon,
                        tint = item.tint,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 84.dp)
                    )
                }
            }
        } else {
            items.chunked(tilesPerRow).forEachIndexed { index, rowItems ->
                if (index > 0) Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowItems.forEach { item ->
                        TokenStatTile(
                            label = item.label,
                            value = item.value,
                            icon = item.icon,
                            tint = item.tint,
                            modifier = Modifier.weight(1f).heightIn(min = 100.dp)
                        )
                    }
                }
            }
        }
    }
}

private data class TokenStatItem(
    val label: String,
    val value: String,
    val icon: ImageVector,
    val tint: Color
)

@Composable
private fun TokenStatTile(
    label: String,
    value: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(15.dp),
        color = tint.copy(alpha = 0.09f)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
            Spacer(Modifier.height(8.dp))
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun tokenRangeLabel(dateRange: String): String = when (dateRange) {
    "today" -> stringResource(R.string.tokens_stat_today)
    "week" -> stringResource(R.string.tokens_stat_week)
    "month" -> stringResource(R.string.tokens_stat_month)
    "total" -> stringResource(R.string.tokens_stat_total)
    "custom" -> stringResource(R.string.tokens_stat_custom)
    else -> stringResource(R.string.tokens_stat_token)
}

private fun tokenRangeTotal(stats: TokenStats, dateRange: String): Long = when (dateRange) {
    "today" -> stats.today ?: stats.todayTotal
    "week" -> (stats.todayInput ?: 0L) + (stats.todayOutput ?: 0L)
    "month" -> stats.month ?: stats.todayTotal
    "total" -> stats.totalDisplay
    "custom" -> (stats.todayInput ?: 0L) + (stats.todayOutput ?: 0L)
    else -> stats.totalDisplay
}

/**
 * 排行榜柱状图单行：名次 + 名称 + 横向柱条 + token 数。
 */
@Composable
private fun RankingBarRow(
    rank: Int,
    name: String,
    tokens: Long,
    maxTokens: Long
) {
    val ratio = (tokens.toFloat() / maxTokens.toFloat()).coerceIn(0f, 1f)
    // 前 3 名用主色渐变，其余用次色
    val barColor = when (rank) {
        1 -> MaterialTheme.colorScheme.primary
        2 -> MaterialTheme.colorScheme.secondary
        3 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
    }
    val rankColor = when (rank) {
        1 -> MaterialTheme.colorScheme.primary
        2 -> MaterialTheme.colorScheme.secondary
        3 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$rank",
                style = MaterialTheme.typography.labelMedium,
                color = rankColor,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(20.dp)
            )
            Text(
                text = name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = formatTokenCount(tokens),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio)
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(barColor)
            )
        }
    }
}

/** 格式化 token 数：超过 1k 用 k 单位，超过 1M 用 M 单位。 */
private fun formatTokenCount(tokens: Long): String {
    return when {
        tokens >= 1_000_000L -> String.format(Locale.US, "%.1fM", tokens / 1_000_000.0)
        tokens >= 1_000L -> String.format(Locale.US, "%.1fk", tokens / 1_000.0)
        else -> tokens.toString()
    }
}

/** 手机端紧凑记录卡：默认保留主信息，点按后再显示拆分与性能数据。 */
@Composable
private fun TokenRecordCard(
    record: TokenRecordUi,
    expanded: Boolean,
    onToggle: () -> Unit,
    resolveSessionName: suspend (String) -> String
) {
    val compactTs = compactTimestamp(record.timestamp)?.substringAfter(' ')
    val purposeLabel = purposeLabel(record.purpose)
    val badgeColor = purposeColor(record.purpose)
    val sessionId = record.sessionId
    val sessionName by androidx.compose.runtime.produceState(
        initialValue = record.sessionName.ifBlank { sessionId.take(8) },
        key1 = sessionId,
        key2 = record.sessionName
    ) {
        if (record.sessionName.isBlank() && sessionId.isNotBlank()) {
            value = resolveSessionName(sessionId)
        }
    }
    val sessionDisplay = sessionName.takeIf { it.isNotBlank() }?.let {
        stringResource(R.string.tokens_session_prefix, it)
    }.orEmpty()
    val isChatChannelSource = record.purpose.equals("chat", ignoreCase = true) &&
        record.source.equals("web", ignoreCase = true)
    // 模型ID：优先展示实际请求的模型标识，无 actual_model 时回退到 model 字段
    val modelIdDisplay = record.actualModel.ifBlank { record.model }
    val sourceDisplay = record.source
        .takeIf { it.isNotBlank() && !isChatChannelSource }
        ?.let { stringResource(R.string.tokens_source_prefix, sourceLabel(it)) }
        .orEmpty()
    val priceDisplay = record.cost?.takeIf { it.isNotBlank() }?.let {
        stringResource(R.string.tokens_cost, it)
    } ?: record.estimatedCostUsd?.let {
        stringResource(R.string.tokens_estimated_price, formatUsdCost(it))
    }
    val performanceText = listOfNotNull(
        record.durationMs?.let { stringResource(R.string.tokens_duration, formatDuration(it)) },
        record.ttftMs?.let { stringResource(R.string.tokens_ttft, formatDuration(it)) }
    ).joinToString(" · ")
    val recordActionLabel = stringResource(
        if (expanded) R.string.tokens_collapse_record else R.string.tokens_expand_record
    )
    // 缓存命中：服务商上报过缓存 token 才有值；命中率只按命中量 / 输入量计
    val hasCacheData = record.cachedInput > 0 || record.cacheWrite > 0
    val recordHitRate = if (record.input > 0 && record.cachedInput > 0) {
        record.cachedInput.toDouble() / record.input
    } else {
        null
    }
    var showInputBreakdown by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(14.dp)
            )
            .animateContentSize()
            .clickable(
                onClickLabel = recordActionLabel,
                role = Role.Button,
                onClick = onToggle
            )
            .padding(horizontal = 13.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    record.model.ifBlank { stringResource(R.string.tokens_unknown_model) },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(badgeColor.copy(alpha = 0.16f))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            if (record.estimated) {
                                stringResource(R.string.tokens_estimated_badge, purposeLabel)
                            } else {
                                purposeLabel
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                    if (recordHitRate != null) {
                        Spacer(Modifier.width(7.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f))
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                stringResource(R.string.tokens_cache_hit_badge, formatCacheHitRate(recordHitRate)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                    if (sourceDisplay.isNotBlank()) {
                        Spacer(Modifier.width(7.dp))
                        Text(
                            sourceDisplay,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    formatTokenCount(record.total),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    stringResource(R.string.tokens_stat_token),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(4.dp))
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }

        if (modelIdDisplay.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.tokens_model_id, modelIdDisplay),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (sessionDisplay.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = sessionDisplay,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) 3 else 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (expanded) {
            Spacer(Modifier.height(11.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TokenMetric(
                    label = stringResource(R.string.tokens_input),
                    value = record.input,
                    modifier = Modifier.weight(1f),
                    onClick = if (hasCacheData) {
                        { showInputBreakdown = true }
                    } else {
                        null
                    }
                )
                TokenMetric(
                    label = stringResource(R.string.tokens_output),
                    value = record.output,
                    modifier = Modifier.weight(1f)
                )
                TokenMetric(
                    label = stringResource(R.string.tokens_total),
                    value = record.total,
                    emphasized = true,
                    modifier = Modifier.weight(1f)
                )
            }
            priceDisplay?.let { price ->
                Spacer(Modifier.height(9.dp))
                Text(
                    price,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!compactTs.isNullOrBlank() || performanceText.isNotBlank()) {
                Spacer(Modifier.height(9.dp))
                Text(
                    listOfNotNull(
                        compactTs?.takeIf { it.isNotBlank() },
                        performanceText.takeIf { it.isNotBlank() }
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    if (showInputBreakdown) {
        NekoDialog(
            onDismiss = { showInputBreakdown = false },
            title = stringResource(R.string.tokens_input_breakdown_title),
            confirmText = stringResource(R.string.common_close),
            onCancel = null,
            cancelText = null
        ) {
            InputTokenBreakdownContent(record)
        }
    }
}

/** 输入 token 构成弹窗内容：总输入、命中/未命中比例条与逐项数值。 */
@Composable
private fun InputTokenBreakdownContent(record: TokenRecordUi) {
    val input = record.input.coerceAtLeast(0)
    val cached = record.cachedInput.coerceIn(0, input)
    val cacheWrite = record.cacheWrite.coerceIn(0, (input - cached).coerceAtLeast(0))
    val uncached = (input - cached).coerceAtLeast(0)
    val hitFraction = if (input > 0) cached.toDouble() / input else 0.0
    val missFraction = 1.0 - hitFraction
    val writeFraction = if (input > 0) cacheWrite.toDouble() / input else 0.0

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                stringResource(R.string.tokens_input),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                formatTokenCount(input),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(14.dp))
        // 命中/未命中比例条：命中为主色，未缓存为中性色
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
        ) {
            if (cached > 0) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .weight(hitFraction.toFloat().coerceIn(0.04f, 1f))
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
            if (uncached > 0) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .weight(missFraction.toFloat().coerceIn(0.04f, 1f))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        InputBreakdownRow(
            label = stringResource(R.string.tokens_cache_hit_row),
            tokens = cached,
            fraction = hitFraction,
            color = MaterialTheme.colorScheme.primary
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        if (cacheWrite > 0) {
            InputBreakdownRow(
                label = stringResource(R.string.tokens_cache_write_row),
                tokens = cacheWrite,
                fraction = writeFraction,
                color = MaterialTheme.colorScheme.tertiary
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        }
        InputBreakdownRow(
            label = stringResource(R.string.tokens_cache_uncached_row),
            tokens = uncached,
            fraction = missFraction,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
        )
    }
}

@Composable
private fun InputBreakdownRow(
    label: String,
    tokens: Long,
    fraction: Double,
    color: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(9.dp))
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            formatCacheHitRate(fraction),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(12.dp))
        Text(
            formatTokenCount(tokens),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun TokenRecordDateHeader(date: String) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(date, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(10.dp))
        HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun TokenMetric(
    label: String,
    value: Long,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    /** 非 null 时整块可点击（如输入 token 的缓存构成明细）。 */
    onClick: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (emphasized) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            )
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            formatTokenCount(value),
            style = MaterialTheme.typography.bodyMedium,
            color = if (emphasized || onClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun parseTokenRecord(index: Int, elem: JsonElement): TokenRecordUi? {
    if (!elem.isJsonObject) return null
    val obj = elem.asJsonObject
    fun string(vararg keys: String): String = keys.firstNotNullOfOrNull { key ->
        obj.get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.runCatching { asString }?.getOrNull()
    }.orEmpty()
    fun long(vararg keys: String): Long? = keys.firstNotNullOfOrNull { key ->
        obj.get(key)?.takeIf { !it.isJsonNull }?.runCatching { asLong }?.getOrNull()
    }
    fun bool(vararg keys: String): Boolean = keys.firstNotNullOfOrNull { key ->
        obj.get(key)?.takeIf { !it.isJsonNull }?.runCatching { asBoolean }?.getOrNull()
    } ?: false
    fun double(key: String): Double? = obj.get(key)?.takeIf { !it.isJsonNull }?.runCatching { asDouble }?.getOrNull()

    val timestamp = string("timestamp", "created_at", "time")
    val date = string("date").ifBlank {
        when {
            timestamp.contains('T') -> timestamp.substringBefore('T')
            timestamp.contains(' ') -> timestamp.substringBefore(' ')
            else -> ServiceContainer.getString(R.string.tokens_date_unknown)
        }
    }
    val input = long("input", "input_tokens") ?: 0L
    val output = long("output", "output_tokens") ?: 0L
    val model = string("model", "model_name")
    val actualModel = string("actual_model", "actualModel")
    val provider = string("provider")
    // 缓存命中/写入 token：命中部分按缓存价计费，缺失字段（旧记录）按未命中处理
    val cachedInput = (long("cached_input_tokens", "cached_tokens") ?: 0L)
        .coerceIn(0L, input.coerceAtLeast(0L))
    val cacheWrite = (long("cache_write_tokens") ?: 0L)
        .coerceIn(0L, (input - cachedInput).coerceAtLeast(0L))
    val recordedEstimatedCost = double("estimated_cost_usd")
    val estimatedCostUsd = recordedEstimatedCost ?: estimateTokenRecordCost(
        modelName = actualModel.ifBlank { model },
        provider = provider,
        inputTokens = input,
        outputTokens = output,
        cachedInputTokens = cachedInput,
        cacheWriteTokens = cacheWrite
    )
    return TokenRecordUi(
        id = string("id")
            .takeIf { it.isNotBlank() }
            ?.let { "$it:$index" }
            ?: "$timestamp:${string("model")}:${string("session_id")}:$input:$output:${elem.hashCode()}:$index",
        timestamp = timestamp,
        date = date,
        model = model,
        actualModel = actualModel,
        purpose = string("purpose"),
        source = string("source", "channel_type"),
        sessionId = string("session_id"),
        sessionName = string("session_name", "session_title", "conversation_name"),
        input = input,
        output = output,
        total = long("total", "total_tokens", "tokens") ?: (input + output),
        cachedInput = cachedInput,
        cacheWrite = cacheWrite,
        cost = string("cost").takeIf { it.isNotBlank() },
        estimatedCostUsd = estimatedCostUsd,
        durationMs = double("duration_ms"),
        ttftMs = double("ttft_ms"),
        estimated = bool("estimated", "usage_estimated")
    )
}

private fun estimateTokenRecordCost(
    modelName: String,
    provider: String,
    inputTokens: Long,
    outputTokens: Long,
    cachedInputTokens: Long = 0L,
    cacheWriteTokens: Long = 0L
): Double? {
    if (modelName.isBlank()) return null
    val prices = ModelPricingCatalog.resolveModelPrices(modelName = modelName, provider = provider)
    if (
        prices.inputPerMillion == null && prices.outputPerMillion == null &&
        prices.cacheReadPerMillion == null && prices.cacheWritePerMillion == null
    ) {
        return null
    }
    // 命中缓存的输入按缓存价、写入缓存的输入按缓存写入价，其余按输入价
    return ModelPricingCatalog.estimateCostUsd(
        inputTokens = inputTokens,
        outputTokens = outputTokens,
        cachedInputTokens = cachedInputTokens,
        cacheWriteTokens = cacheWriteTokens,
        prices = prices
    )
}

private fun purposeLabel(purpose: String): String = when (purpose.lowercase()) {
    "chat" -> ServiceContainer.getString(R.string.tokens_purpose_chat)
    "vision" -> ServiceContainer.getString(R.string.tokens_purpose_vision)
    "video" -> ServiceContainer.getString(R.string.tokens_purpose_video)
    "tts" -> ServiceContainer.getString(R.string.tokens_purpose_tts)
    "stt" -> ServiceContainer.getString(R.string.tokens_purpose_stt)
    "embedding" -> ServiceContainer.getString(R.string.tokens_purpose_embedding)
    "memory" -> ServiceContainer.getString(R.string.tokens_purpose_memory)
    "plot" -> ServiceContainer.getString(R.string.tokens_purpose_plot)
    "utility" -> ServiceContainer.getString(R.string.tokens_purpose_utility)
    "decision" -> ServiceContainer.getString(R.string.tokens_purpose_decision)
    "heartbeat" -> ServiceContainer.getString(R.string.tokens_purpose_heartbeat)
    "plugin" -> ServiceContainer.getString(R.string.tokens_purpose_plugin)
    "react" -> "ReAct"
    "image_gen" -> ServiceContainer.getString(R.string.tokens_purpose_image_gen)
    "subagent" -> ServiceContainer.getString(R.string.tokens_purpose_subagent)
    else -> purpose.ifBlank { ServiceContainer.getString(R.string.tokens_purpose_uncategorized) }
}

/**
 * purpose 对应的徽章颜色：按用途分组，对话类→primary，记忆/理解类→secondary，
 * 生成类→tertiary，系统/工具类→error。
 */
@Composable
private fun purposeColor(purpose: String): Color = when (purpose.lowercase()) {
    "chat", "react", "subagent" -> MaterialTheme.colorScheme.primary
    "memory", "vision", "video", "embedding" -> MaterialTheme.colorScheme.secondary
    "plot", "decision", "tts", "stt" -> MaterialTheme.colorScheme.tertiary
    "utility", "heartbeat", "image_gen" -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.primary
}

/** source 字段本地化：已知来源映射为本地文案，插件等动态来源按前缀归类。 */
private fun sourceLabel(source: String): String {
    val normalized = source.lowercase()
    return when {
        normalized.startsWith("plugin:") -> {
            val pluginId = source.substringAfter(':').trim()
            if (pluginId.isEmpty()) {
                ServiceContainer.getString(R.string.tokens_source_plugin)
            } else {
                ServiceContainer.localizedContext
                    ?.getString(R.string.tokens_source_plugin_named, pluginId)
                    ?: ServiceContainer.getString(R.string.tokens_source_plugin)
            }
        }
        // agent_context_summary / agent_context_summary:<边界ID>
        normalized == "agent_context_summary" || normalized.startsWith("agent_context_summary:") ->
            ServiceContainer.getString(R.string.tokens_source_agent_context_summary)
        else -> sourceLabelFor(normalized, source)
    }
}

private fun sourceLabelFor(normalized: String, raw: String): String = when (normalized) {
    "chat" -> ServiceContainer.getString(R.string.tokens_source_chat)
    "fork" -> ServiceContainer.getString(R.string.tokens_source_fork)
    "local" -> ServiceContainer.getString(R.string.tokens_source_local)
    "agent_memory" -> ServiceContainer.getString(R.string.tokens_source_agent_memory)
    "model_test" -> ServiceContainer.getString(R.string.tokens_source_model_test)
    "roleplay_benchmark" -> ServiceContainer.getString(R.string.bench_title)
    "session_name" -> ServiceContainer.getString(R.string.tokens_source_session_name)
    "compression" -> ServiceContainer.getString(R.string.tokens_source_compression)
    "agent_context_compression" -> ServiceContainer.getString(R.string.tokens_source_agent_context_compression)
    "plot" -> ServiceContainer.getString(R.string.tokens_source_plot)
    "state" -> ServiceContainer.getString(R.string.tokens_source_state)
    "memory" -> ServiceContainer.getString(R.string.tokens_source_memory)
    "skill" -> ServiceContainer.getString(R.string.tokens_source_skill)
    "web" -> ServiceContainer.getString(R.string.tokens_source_web)
    "image_prompt" -> ServiceContainer.getString(R.string.tokens_source_image_prompt)
    "vision" -> ServiceContainer.getString(R.string.tokens_source_vision)
    "stt" -> ServiceContainer.getString(R.string.tokens_source_stt)
    "tts" -> ServiceContainer.getString(R.string.tokens_source_tts)
    "rule" -> ServiceContainer.getString(R.string.tokens_source_rule)
    "heartbeat" -> ServiceContainer.getString(R.string.tokens_source_heartbeat)
    "heartbeat_silent" -> ServiceContainer.getString(R.string.tokens_source_heartbeat_silent)
    "life_sim" -> ServiceContainer.getString(R.string.tokens_source_life_sim)
    "command" -> ServiceContainer.getString(R.string.tokens_source_command)
    "utility" -> ServiceContainer.getString(R.string.tokens_source_utility)
    "home_greeting" -> ServiceContainer.getString(R.string.tokens_source_home_greeting)
    "agent_welcome" -> ServiceContainer.getString(R.string.tokens_source_agent_welcome)
    "decision" -> ServiceContainer.getString(R.string.tokens_source_decision)
    "embedding" -> ServiceContainer.getString(R.string.tokens_source_embedding)
    "react" -> ServiceContainer.getString(R.string.tokens_source_react)
    "web_agent" -> ServiceContainer.getString(R.string.tokens_source_web_agent)
    "live2d" -> ServiceContainer.getString(R.string.tokens_source_live2d)
    "workflow" -> ServiceContainer.getString(R.string.tokens_source_workflow)
    "qq" -> ServiceContainer.getString(R.string.tokens_source_qq)
    else -> raw
}

private fun formatDuration(milliseconds: Double): String = when {
    milliseconds >= 1000 -> String.format(Locale.US, "%.1fs", milliseconds / 1000.0)
    else -> "${milliseconds.toLong()}ms"
}

private fun formatUsdCost(cost: Double): String = when {
    !cost.isFinite() -> "—"
    cost >= 0.01 -> String.format(Locale.US, "%.4f", cost)
    cost >= 0.000001 -> String.format(Locale.US, "%.6f", cost)
    else -> String.format(Locale.US, "%.8f", cost)
}

/**
 * 当前时间范围的估算总价（USD）。
 *
 * 逐条记录的成本优先用服务端下发值，缺省时用模型定价表按 token 实算（见 [parseTokenRecord]）；
 * 记录为空但 stats 带总费用时回退到 stats 值；两者都没有时返回 null（UI 回退为 Token 文案）。
 */
private fun resolveTokenRangeTotalPrice(
    records: List<TokenRecordUi>,
    stats: TokenStats
): Double? {
    val recordCosts = records.mapNotNull { record ->
        record.cost?.toDoubleOrNull() ?: record.estimatedCostUsd
    }
    if (recordCosts.isNotEmpty()) return recordCosts.sum()
    return stats.estimatedCost?.toDoubleOrNull()
}

/** 精简时间戳到 MM-dd HH:mm */
private fun compactTimestamp(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    return try {
        val s = raw.trim()
        when {
            s.matches(Regex("^\\d{10,13}$")) -> {
                val ms = if (s.length == 10) s.toLong() * 1000 else s.toLong()
                java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms))
            }
            s.contains('T') -> {
                val datePart = s.substringBefore('T').takeLast(5)
                val timePart = s.substringAfter('T').take(5)
                "$datePart $timePart"
            }
            s.contains(' ') -> {
                val datePart = s.substringBefore(' ').takeLast(5)
                val timePart = s.substringAfter(' ').take(5)
                "$datePart $timePart"
            }
            else -> s.take(11)
        }
    } catch (e: Exception) {
        null
    }
}

/**
 * 用当前时间范围内的明细记录在本地聚合排行榜（会话 / 模型 / 用途），
 * 使排行榜与所选时间范围保持一致；本地与远程两种模式的记录字段语义相同，因此共用同一套聚合逻辑。
 */
private fun buildTokenRankings(records: List<TokenRecordUi>): TokenRankings {
    val unknownModel = ServiceContainer.getString(R.string.tokens_unknown_model)

    val models = records.groupBy { it.actualModel.ifBlank { it.model }.ifBlank { unknownModel } }
        .map { (model, recs) ->
            val input = recs.sumOf { it.input }
            val output = recs.sumOf { it.output }
            JsonObject().apply {
                addProperty("name", model)
                addProperty("input_tokens", input)
                addProperty("output_tokens", output)
                addProperty("total_tokens", input + output)
                addProperty("count", recs.size)
            }
        }
        .sortedByDescending { it.get("total_tokens").asLong }

    val sessions = records.groupBy { it.sessionId.trim() }
        .map { (sessionId, recs) ->
            val input = recs.sumOf { it.input }
            val output = recs.sumOf { it.output }
            JsonObject().apply {
                addProperty(
                    "name",
                    recs.firstNotNullOfOrNull { rec -> rec.sessionName.takeIf { it.isNotBlank() } }
                        .orEmpty()
                )
                addProperty("session_id", sessionId)
                addProperty("input_tokens", input)
                addProperty("output_tokens", output)
                addProperty("total_tokens", input + output)
                addProperty("count", recs.size)
            }
        }
        .sortedByDescending { it.get("total_tokens").asLong }

    val purposes = records.groupBy { it.purpose.ifBlank { "chat" } }
        .map { (purpose, recs) ->
            val input = recs.sumOf { it.input }
            val output = recs.sumOf { it.output }
            JsonObject().apply {
                addProperty("name", purpose)
                addProperty("purpose", purpose)
                addProperty("input_tokens", input)
                addProperty("output_tokens", output)
                addProperty("total_tokens", input + output)
                addProperty("count", recs.size)
            }
        }
        .sortedByDescending { it.get("total_tokens").asLong }

    return TokenRankings(
        sessions = sessions,
        models = models,
        users = emptyList(),
        purposes = purposes
    )
}

/** 排行榜单行数据：名称、会话 ID（会话榜用于懒解析名称）、用途键与 token 数。 */
@Immutable
private data class RankEntryUi(
    val name: String,
    val sessionId: String,
    val purpose: String,
    val tokens: Long
)

private fun extractRankEntry(elem: JsonElement): RankEntryUi {
    if (!elem.isJsonObject) return RankEntryUi("", "", "", 0L)
    val obj = elem.asJsonObject
    fun string(key: String): String = obj.get(key)
        ?.takeIf { it.isJsonPrimitive }
        ?.runCatching { asString }
        ?.getOrNull()
        .orEmpty()
    fun long(vararg keys: String): Long = keys.firstNotNullOfOrNull { key ->
        obj.get(key)?.takeIf { it.isJsonPrimitive }?.runCatching { asLong }?.getOrNull()
    } ?: 0L
    return RankEntryUi(
        name = string("name").ifBlank { string("session_name") },
        sessionId = string("session_id").ifBlank { string("sessionId") },
        purpose = string("purpose"),
        tokens = long("total_tokens", "tokens", "value")
    )
}

/** 会话榜：记录里带名称时直接展示，否则用会话 ID 懒解析名称（失败回退为未知会话）。 */
@Composable
private fun rankingSessionName(
    entry: RankEntryUi,
    resolve: suspend (String) -> String
): String {
    val resolved by produceState(initialValue = entry.name, key1 = entry.sessionId, key2 = entry.name) {
        value = if (entry.name.isBlank() && entry.sessionId.isNotBlank()) {
            resolve(entry.sessionId)
        } else {
            entry.name
        }
    }
    return resolved.ifBlank { stringResource(R.string.tokens_ranking_unknown_session) }
}

private fun tokenCsvFileName(range: String, startDate: String?, endDate: String?): String {
    val period = if (range == "custom") {
        "${startDate ?: "start"}_${endDate ?: "end"}"
    } else {
        range.ifBlank { "total" }
    }
    val stamp = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(Date())
    return "token_usage_records_${period}_$stamp.csv"
}

/**
 * 生成当前范围明细的 CSV 文本（与服务器 /api/tokens/export 的表头风格一致），
 * 前置 BOM 以便 Excel 正确识别 UTF-8 中文。
 */
internal fun buildTokenCsv(records: List<TokenRecordUi>): String {
    val builder = StringBuilder()
    builder.append('\ufeff')
    builder.append(
        listOf(
            "时间", "日期", "用途", "来源", "模型", "实际模型",
            "会话ID", "会话名称", "输入Token", "缓存命中Token", "缓存写入Token", "输出Token", "总计",
            "费用", "估算费用USD", "耗时ms", "首字耗时ms", "记录ID"
        ).joinToString(",", transform = ::csvField)
    )
    builder.append("\r\n")
    records.forEach { record ->
        builder.append(
            listOf(
                record.timestamp,
                record.date,
                record.purpose,
                record.source,
                record.model,
                record.actualModel,
                record.sessionId,
                record.sessionName,
                record.input.toString(),
                record.cachedInput.toString(),
                record.cacheWrite.toString(),
                record.output.toString(),
                record.total.toString(),
                record.cost.orEmpty(),
                record.estimatedCostUsd?.let { String.format(Locale.US, "%.6f", it) }.orEmpty(),
                record.durationMs?.toLong()?.toString().orEmpty(),
                record.ttftMs?.toLong()?.toString().orEmpty(),
                record.id
            ).joinToString(",", transform = ::csvField)
        )
        builder.append("\r\n")
    }
    return builder.toString()
}

private fun csvField(value: String): String {
    val needsQuoting = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
    return if (needsQuoting) "\"" + value.replace("\"", "\"\"") + "\"" else value
}

/** Android 10+ 走 MediaStore.Downloads 写入；Android 9 及以下直写公共下载目录。 */
private suspend fun writeCsvToDownloads(
    context: Context,
    fileName: String,
    content: String
): Boolean = withContext(Dispatchers.IO) {
    val bytes = content.toByteArray(Charsets.UTF_8)
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext false
            try {
                val output = resolver.openOutputStream(uri) ?: run {
                    runCatching { resolver.delete(uri, null, null) }
                    return@withContext false
                }
                output.use { it.write(bytes) }
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null
                )
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                return@withContext false
            }
        } else {
            @Suppress("DEPRECATION")
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!downloadsDir.exists() && !downloadsDir.mkdirs()) return@withContext false
            FileOutputStream(File(downloadsDir, fileName)).use { it.write(bytes) }
        }
        true
    } catch (e: Exception) {
        false
    }
}

/**
 * 日期选择器弹窗
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NekoDatePickerDialog(
    initialDate: String? = null,
    onConfirm: (Long?) -> Unit,
    onDismiss: () -> Unit
) {
    val initialDateMillis = remember(initialDate) { parseDateMillis(initialDate) }
    val state = rememberDatePickerState(initialSelectedDateMillis = initialDateMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { onConfirm(state.selectedDateMillis) },
                enabled = state.selectedDateMillis != null
            ) {
                Text(stringResource(R.string.common_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    ) {
        DatePicker(state = state)
    }
}

/**
 * 将毫秒时间戳格式化为 yyyy-MM-dd
 */
private fun formatDate(millis: Long?): String {
    if (millis == null) return ""
    // Material DatePicker 的毫秒值以 UTC 午夜为基准；按 UTC 格式化可避免负时区出现前一天。
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    return sdf.format(Date(millis))
}

private fun parseDateMillis(date: String?): Long? {
    if (date.isNullOrBlank()) return null
    return runCatching {
        SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }.parse(date)?.time
    }.getOrNull()
}
