package app.lianxu.independent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

private val SettingsPaper:androidx.compose.ui.graphics.Color @Composable get()=Chrome
private val SettingsInk:androidx.compose.ui.graphics.Color @Composable get()=Ink
private val SettingsMuted:androidx.compose.ui.graphics.Color @Composable get()=Muted

@Composable internal fun SettingsDirectory(vm:AppState,models:ModelConfigState=viewModel()) {
    val store=vm.processing.store
    var seconds by remember { mutableIntStateOf(ReplyDelay.DEFAULT) }
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(store) { seconds=ReplyDelay.seconds(store) }
    if(editing)ReplyDelaySheet(seconds,{editing=false}) { value ->
        if(store.savePreference(ReplyDelay.KEY,value.toString())==-1L)throw android.database.SQLException("保存失败")
        seconds=value
        editing=false
    }
    LaunchedEffect(models,models.vaultVersion){models.loadDirectory()}
    val summary=modelDirectorySummary(models.loaded,models.readError,models.configs,models.defaultId)
    Column(Modifier.fillMaxSize().background(SettingsPaper).verticalScroll(rememberScrollState()).padding(UiSpace.page).testTag("settings-home"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        SectionLabel("聊天与陪伴")
        DirectoryGroup {
            DirectoryRow("model","大模型配置",tag="settings-models",descriptionTag="settings-model-summary",value=summary){vm.open("models")}
            DirectoryDivider()
            DirectoryRow("purposes","模型用途",tag="settings-purposes"){vm.open("models-purposes")}
            DirectoryDivider()
            DirectoryRow("nodes","记忆与向量",tag="settings-memory-hub",
                value=if(vm.friends.isEmpty())"暂无角色" else "${vm.friends.size} 位角色"){vm.open("settings-memory-hub")}
            DirectoryDivider()
            DirectoryRow("memory","记忆规则",tag="settings-memory-rules"){vm.open("settings-memory")}
            DirectoryDivider()
            DirectoryRow("delay","回复延迟",tag="settings-reply-delay",value=if(seconds==0)"立刻回复" else "${seconds} 秒"){editing=true}
            DirectoryDivider()
            DirectoryRow("tools","工具包",tag="settings-toolbox"){vm.open("toolbox")}
        }
        SectionLabel("数据")
        DirectoryGroup {
            DirectoryRow("archive","备份与诊断",tag="settings-role-archive"){vm.open("role-archive")}
        }
        SectionLabel("应用")
        DirectoryGroup {
            DirectoryRow("about","关于日常陪伴","作者、版本、许可与致谢","settings-info"){vm.open("settings-info")}
        }
    }
}

internal fun modelDirectorySummary(loaded:Boolean,readError:Boolean,configs:List<ModelConfig>,defaultId:String):String=when{
    readError->"请查看"
    !loaded->""
    configs.isEmpty()->"未配置"
    else->configs.firstOrNull{it.id==defaultId}?.name?:"未选择"
}

@Composable internal fun DirectoryGroup(content:@Composable ColumnScope.()->Unit){
    val shape=RoundedCornerShape(UiSpace.radius)
    Column(Modifier.fillMaxWidth().clip(shape).background(Paper).border(.5.dp,Line,shape),content=content)
}

@Composable internal fun DirectoryDivider(){
    HorizontalDivider(Modifier.padding(start=64.dp,end=14.dp),thickness=.5.dp,color=Line)
}

/**
 * 设置目录与所属子页的行：整行可点、不画导航尾箭头，当前值靠右。
 * 2026-12-12 全局 UI 整理·批次一按批准稿统一标题、行高与次级信息。
 * 角色资料等页面在批准稿里保留尾箭头，用 chevron=true 打开。
 */
@Composable internal fun DirectoryRow(icon:String,title:String,description:String="",tag:String,descriptionTag:String="",value:String="",
    enabled:Boolean=true, versionBadge:String?=null, chevron:Boolean=false, onClick:()->Unit) {
    val hasDescription = description.isNotBlank()
    val summaryTag = if (descriptionTag.isEmpty()) Modifier else Modifier.testTag(descriptionTag)
    Row(Modifier.fillMaxWidth().heightIn(min=if (hasDescription) 66.dp else 56.dp).clickable(enabled=enabled,role=Role.Button,onClick=onClick).testTag(tag).padding(horizontal=16.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
        DirectoryBadge(icon);Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(title,color=SettingsInk,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Medium)
            if (hasDescription) Text(description,summaryTag,style=MaterialTheme.typography.bodySmall,color=SettingsMuted,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
        if (versionBadge != null) Text(versionBadge,
            Modifier.widthIn(max=140.dp).background(ConfigSuccess.copy(alpha=.12f),RoundedCornerShape(50)).padding(horizontal=9.dp,vertical=3.dp),
            color=ConfigSuccess,style=MaterialTheme.typography.labelMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
        if(value.isNotEmpty()) Text(value,Modifier.widthIn(max=150.dp).then(if (hasDescription) Modifier else summaryTag).padding(start=8.dp),
            color=SettingsMuted,style=MaterialTheme.typography.bodyMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
        if (chevron) { Spacer(Modifier.width(10.dp)); Text("›",color=SettingsMuted,fontSize=19.sp) }
    }
}

@Composable private fun SettingsPage(title:String,onBack:()->Unit,content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxSize().background(SettingsPaper)) {
        AppTopBar(title,onBack,"settings-back","返回设置")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(UiSpace.page),verticalArrangement=Arrangement.spacedBy(16.dp),content=content)
    }
}

@Composable internal fun DataAndVersion(onBack:()->Unit) {
    val context=LocalContext.current
    val build=remember(context){runCatching{InstalledBuild.read(context)}.getOrNull()}
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    SettingsPage("关于日常陪伴",onBack) {
        Column(Modifier.fillMaxWidth().testTag("settings-info-page").padding(vertical=24.dp),
            horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("恋叙", style=BrandStyle, color=Ink)
            Text("安静陪伴，数据留在自己手里",style=MaterialTheme.typography.bodySmall,color=Muted)
            Text(build?.versionLabel ?: "暂时无法读取", Modifier.testTag("settings-version")
                .background(MaterialTheme.colorScheme.surfaceContainer,RoundedCornerShape(50)).padding(horizontal=12.dp,vertical=4.dp),
                style=MaterialTheme.typography.labelMedium,color=Ink)
        }
        Column(Modifier.fillMaxWidth().background(Paper,RoundedCornerShape(18.dp)).padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("隐私与存储",style=MaterialTheme.typography.labelSmall,color=Muted)
            Text("角色、聊天、记忆与加密后的 API 密钥均保存在本机，不会自动上传。卸载应用会清除数据，换手机前请先做好备份。",style=MaterialTheme.typography.bodyMedium,color=Ink)
        }
        DirectoryGroup {
            InformationRow("作者", AppInformation.AUTHOR)
            InformationRow("开源许可", AppInformation.LICENSE)
            InformationRow("查看许可", "›") { uri.openUri(AppInformation.LICENSE_URL) }
            InformationRow("第三方致谢", "›", last=true) { uri.openUri(AppInformation.NOTICES_URL) }
        }
    }
}

/** Independent role directory entered from Settings -> 记忆与向量. */
@Composable internal fun MemoryRoleDirectoryScreen(vm: AppState) {
    val friends = vm.friends
    val vectorStates by vm.vectorBackfillStates.collectAsState()
    var memoryCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    LaunchedEffect(friends.map { it.id }, vm.processingRevision) {
        val counts = mutableMapOf<String, Int>()
        friends.forEach { friend ->
            counts[friend.id] = runCatching { vm.processing.memories(friend.id).size }.getOrDefault(0)
            vm.refreshVectorStatus(friend.id)
        }
        memoryCounts = counts
    }
    Column(
        Modifier.fillMaxSize().background(SettingsPaper).testTag("settings-memory-hub-page")
    ) {
        AppTopBar("记忆与向量", { vm.back() }, "settings-back", "返回设置")
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(UiSpace.page),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (friends.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Paper,
                    border = BorderStroke(.5.dp, Line),
                    modifier = Modifier.fillMaxWidth().testTag("settings-memory-hub-empty")
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("还没有角色", style = MaterialTheme.typography.titleMedium, color = SettingsInk)
                        Text(
                            "创建角色后，就可以直接在这里查看她的记忆列表、记忆星图与本地向量建档。",
                            style = MaterialTheme.typography.bodySmall,
                            color = SettingsMuted
                        )
                        Spacer(Modifier.height(2.dp))
                        PrimaryAction("创建角色", modifier = Modifier.testTag("settings-memory-hub-create")) {
                            vm.open("create")
                        }
                    }
                }
            } else {
                Text(
                    "选择一位角色，查看她的记忆列表、星图与本地向量",
                    Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = SettingsMuted
                )
                friends.forEach { friend ->
                    val count = memoryCounts[friend.id]
                    val vectorState = vectorStates[friend.id]
                    val shape = RoundedCornerShape(18.dp)
                    Surface(
                        shape = shape,
                        color = Paper,
                        border = BorderStroke(.5.dp, Line),
                        modifier = Modifier.fillMaxWidth().clip(shape)
                            .clickable(role = Role.Button) { vm.open("processing-role", friend.id) }
                            .testTag("settings-memory-role-${friend.id}")
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Avatar(friend, 44)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    friend.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SettingsInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitle = buildAnnotatedString {
                                    when {
                                        count == null -> append("读取中…")
                                        count == 0 -> append("还没有记下什么")
                                        else -> {
                                            append("${vectorCount(count)} 条记忆")
                                            if (vectorState != null) {
                                                append(" · ")
                                                when {
                                                    vectorState.running -> withStyle(SpanStyle(color = GreenText, fontWeight = FontWeight.Medium)) {
                                                        append("向量补建中 ${vectorPercent(vectorState.indexed, vectorState.indexable)}%")
                                                    }
                                                    !vectorState.configured -> append("未配置向量")
                                                    vectorState.indexable > 0 && vectorState.indexed >= vectorState.indexable ->
                                                        withStyle(SpanStyle(color = GreenText, fontWeight = FontWeight.Medium)) {
                                                            append("向量已全部建档")
                                                        }
                                                    vectorState.indexable > 0 ->
                                                        append("向量 ${vectorCount(vectorState.indexed)} / ${vectorCount(vectorState.indexable)}")
                                                    else -> append("暂无可建档向量")
                                                }
                                            }
                                        }
                                    }
                                }
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SettingsMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text("›", color = SettingsMuted, fontSize = 19.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun InformationRow(title:String,value:String,last:Boolean=false,open:(()->Unit)?=null) {
    Row(Modifier.fillMaxWidth().then(if(open==null) Modifier else Modifier.clickable(role=Role.Button,onClick=open))
        .heightIn(min=UiSpace.action).padding(horizontal=16.dp), verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=Ink)
        Text(value,style=MaterialTheme.typography.bodyMedium,color=Muted)
    }
    if (!last) HorizontalDivider(Modifier.padding(horizontal=16.dp), thickness=.5.dp, color=Line)
}
