package app.lianxu.independent

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class ToolSettingsUi(val registry:ToolRegistry, private val scope:CoroutineScope) {
    var settings by mutableStateOf<ToolSettings?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf("")
        private set

    fun clearError(){error=""}

    suspend fun reload() { settings=withContext(Dispatchers.IO){registry.snapshot()} }

    fun run(failure:String, action:suspend ToolRegistry.()->Unit, done:()->Unit={}) {
        if (busy) return
        busy=true
        error=""
        scope.launch {
            try {
                withContext(Dispatchers.IO) { registry.action() }
                reload()
                done()
            } catch (e:CancellationException) {
                throw e
            } catch (_:Exception) {
                error=failure
                try { reload() } catch (e:CancellationException) { throw e } catch (_:Exception) { /* Keep the last visible settings. */ }
            } finally { busy=false }
        }
    }
}
@Composable internal fun rememberToolSettings(store:Store):ToolSettingsUi {
    val scope=rememberCoroutineScope()
    val state=remember(store,scope){ToolSettingsUi(ToolRegistry(store),scope)}
    LaunchedEffect(state){state.run("暂时读不到工具设置，请重试。",{})}
    return state
}
@Composable internal fun NetworkSwitch(title:String,detail:String,icon:String,checked:Boolean,enabled:Boolean,
                                      tag:String,change:(Boolean)->Unit) {
    val action=remember{InkAction()}
    Row(Modifier.fillMaxWidth().toggleable(checked,enabled=enabled,role=Role.Switch){action.change(it,change)}
        .testTag(tag).padding(14.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
        ToolIcon(icon)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
            Text(title,style=MaterialTheme.typography.titleSmall,color=Ink)
            if(detail.isNotBlank()) Text(detail,style=MaterialTheme.typography.bodySmall,color=Muted)
        }
        LianxuInkSwitch(checked,null,enabled=enabled,action=action)
    }
}

@Composable internal fun NetworkCard(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(UiSpace.radius)).background(Paper),content=content)
}
@Composable private fun SearchKeyRow(settings:ToolSettings?,enabled:Boolean,onClick:()->Unit) {
    val saved = settings != null && settings.provider in settings.keyed
    Row(Modifier.fillMaxWidth().clickable(enabled=enabled,role=Role.Button,onClick=onClick)
        .testTag("net-search-config").padding(horizontal=14.dp,vertical=12.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        ToolIcon("globe")
        Text("搜索服务商与密钥",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,color=Ink)
        Column(horizontalAlignment=Alignment.End) {
            settings?.let { Text(providerLabel(it.provider),style=MaterialTheme.typography.bodyMedium,color=Muted) }
            Text(when { settings==null -> "读取中…"; saved -> "已保存"; else -> "待填写" },
                Modifier.testTag("net-search-status"),style=MaterialTheme.typography.labelSmall,
                color=if(saved) GreenText else Muted)
        }
    }
}

@Composable internal fun NetworkPage(vm:AppState) {
    val state=rememberToolSettings(vm.processing.store)
    var configure by rememberSaveable{mutableStateOf(false)}
    val settings=state.settings
    val pages by OnDemandBrowser.openPages.collectAsState()
    val context=LocalContext.current
    val browserEnabled=settings?.browser==true
    val available=remember(context,browserEnabled) { browserEnabled && OnDemandBrowser.available(context) }
    ToolboxPage("联网",{vm.back()},"toolbox-network-page"){
        Text("查资料",style=MaterialTheme.typography.labelLarge,color=Muted)
        NetworkCard {
            NetworkSwitch("网页搜索","","search",settings?.search==true,
                settings!=null&&!state.busy,"net-switch-search"){state.run("网页搜索设置未保存。",{setSwitch("search",it)})}
            HorizontalDivider(color=Line)
            SearchKeyRow(settings,settings!=null&&!state.busy){configure=true}
            HorizontalDivider(color=Line)
            NetworkSwitch("读网页正文","","document",settings?.read==true,
                settings!=null&&!state.busy,"net-switch-read"){state.run("读网页设置未保存。",{setSwitch("read",it)})}
        }
        Text("按需浏览器",style=MaterialTheme.typography.labelLarge,color=Muted)
        NetworkCard {
            NetworkSwitch("按需浏览器","静态正文读不到时，临时打开公开网页读取","browser",browserEnabled,
                settings!=null&&!state.busy,"net-switch-browser"){state.run("浏览器设置未保存。",{setSwitch("browser",it)})}
            SoftVisibility(browserEnabled) {
                if(settings!=null) BrowserSettingsPanel(settings,state,available)
            }
        }
        if(state.error.isNotBlank()) Text(state.error,color=MaterialTheme.colorScheme.error)
        if(settings==null&&!state.busy)SoftTextButton({state.run("暂时读不到工具设置，请重试。",{})}){Text("重新读取")}
        BrowserPageStatus(pages,settings?.browserMaxPages)
        Text("仅读取公开内容。浏览器按需加载，登录或付费内容可能无法读取。",color=Muted,style=MaterialTheme.typography.bodySmall)
    }
    if(configure&&settings!=null) SearchProviderSheet(state,settings){configure=false;state.clearError()}
}

@Composable private fun BrowserSettingsPanel(settings:ToolSettings,state:ToolSettingsUi,available:Boolean) {
    val action=remember { InkAction() }
    Column(Modifier.fillMaxWidth().padding(start=12.dp,end=12.dp,bottom=12.dp)
        .background(Chrome,RoundedCornerShape(12.dp)).padding(12.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("同时最多打开网页",style=MaterialTheme.typography.titleSmall,color=Ink)
        Text("同一时间只操作 1 页；上限越低越省手机内存",style=MaterialTheme.typography.bodySmall,color=Muted)
        Row(Modifier.fillMaxWidth().selectableGroup()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh,RoundedCornerShape(12.dp)).padding(3.dp),
            horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            for(limit in 1..3) {
                val selected=settings.browserMaxPages==limit
                val shape=RoundedCornerShape(9.dp)
                Box(Modifier.weight(1f).heightIn(min=48.dp).clip(shape)
                    .then(if(selected) Modifier.background(Paper) else Modifier)
                    .selectable(selected,enabled=!state.busy,role=Role.RadioButton) {
                        if(!selected) state.run("网页上限未保存。",{setBrowserMaxPages(limit)})
                    }.testTag("net-browser-limit-$limit").padding(horizontal=3.dp,vertical=4.dp),
                    contentAlignment=Alignment.Center) {
                    Text(if(limit==1) "1 页（推荐）" else "$limit 页",
                        style=MaterialTheme.typography.labelMedium,color=if(selected) Ink else Muted,textAlign=TextAlign.Center)
                }
            }
        }
        HorizontalDivider(color=Line)
        val checked=settings.browserAutoRepair
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).toggleable(checked,enabled=!state.busy,role=Role.Switch) { next ->
            action.change(next) { state.run("自动重开设置未保存。",{setBrowserAutoRepair(it)}) }
        }.testTag("net-browser-auto-repair").heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                Text("网页卡住时自动重开一次",style=MaterialTheme.typography.titleSmall,color=Ink)
                Text("最多安全重试 1 次；你手动关掉的不会自己重开",style=MaterialTheme.typography.bodySmall,color=Muted)
            }
            LianxuInkSwitch(checked,null,enabled=!state.busy,action=action)
        }
        if(!available) Text("当前系统浏览器内核不支持安全加载动态网页。网页搜索和静态正文仍可使用。",
            Modifier.testTag("net-browser-unavailable"),style=MaterialTheme.typography.bodySmall,color=Muted)
    }
}

@Composable private fun BrowserPageStatus(pages:Int,limit:Int?) {
    if(pages==0) {
        Text("现在没有打开网页，浏览器不占用内存",Modifier.testTag("net-browser-idle"),
            color=Muted,style=MaterialTheme.typography.bodySmall)
        return
    }
    NetworkCard {
        Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=8.dp),
            horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
            Spacer(Modifier.size(8.dp).background(ConfigSuccess,CircleShape))
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text("当前打开 $pages 个网页",style=MaterialTheme.typography.titleSmall,color=Ink)
                Text(if(limit!=null) "上限 $limit 页 · 关掉后立即释放内存" else "关掉后立即释放内存",
                    style=MaterialTheme.typography.bodySmall,color=Muted)
            }
            SoftTextButton(onClick={OnDemandBrowser.closeAll()},modifier=Modifier.testTag("net-browser-close-all"),
                colors=ButtonDefaults.textButtonColors(containerColor=MaterialTheme.colorScheme.error.copy(alpha=.08f),
                    contentColor=MaterialTheme.colorScheme.error)) { Text("关闭全部网页",style=MaterialTheme.typography.labelMedium) }
        }
    }
}

private data class SearchProviderGuide(
    val id:String,
    val label:String,
    val tagline:String,
    val guideTitle:String,
    val url:String,
    val steps:List<String>,
    val keyPlaceholder:String,
    val costNote:String
)

private val searchProviderGuides=listOf(
    SearchProviderGuide(
        id="bocha",
        label="博查",
        tagline="国内直连 · 中文更准",
        guideTitle="博查开放平台（新手 3 步）",
        url="https://open.bochaai.com",
        steps=listOf(
            "1. 打开官网，微信扫码登录（新号自带测试额度）。",
            "2. 在左侧「API KEY 管理」新建并复制你的密钥。",
            "3. 回到这里粘贴并点「保存密钥」，再点「测试搜索」。"
        ),
        keyPlaceholder="粘贴博查 API 密钥",
        costNote="博查按当前账号套餐计费。"
    ),
    SearchProviderGuide(
        id="tavily",
        label="Tavily",
        tagline="海外资料 · 有免费额度",
        guideTitle="Tavily 控制台（新手 3 步）",
        url="https://app.tavily.com",
        steps=listOf(
            "1. 打开官网注册或登录账号（每月自带免费搜索额度）。",
            "2. 在控制台首页复制 tvly- 开头的 API Key。",
            "3. 回到这里粘贴并点「保存密钥」，再点「测试搜索」。"
        ),
        keyPlaceholder="粘贴 tvly- 开头的 Tavily 密钥",
        costNote="Tavily 使用基础搜索，每次 1 credit。"
    )
)

private fun searchProviderGuide(id:String)=searchProviderGuides.firstOrNull{it.id==id} ?: searchProviderGuides.first()
private fun providerLabel(id:String)=searchProviderGuide(id).label

private fun copyProviderUrl(context:Context,label:String,url:String) {
    val clipboard=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("${label}官网",url))
}

@Composable private fun SearchProviderSheet(state:ToolSettingsUi,settings:ToolSettings,close:()->Unit) {
    var keyText by remember(settings.provider){mutableStateOf("")}
    var feedback by remember(settings.provider){mutableStateOf("")}
    var remove by remember{mutableStateOf(false)}
    val context=LocalContext.current
    val dark=Paper.luminance()<.5f
    val currentGuide=searchProviderGuide(settings.provider)
    BackupSheet("搜索服务商","密钥只保存在本机。测试会发送一次搜索请求，可能消耗服务商额度。",close,footer={}){
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                for(provider in searchProviderGuides) {
                    val selected=provider.id==settings.provider
                    val shape=RoundedCornerShape(12.dp)
                    val bg=if(selected) (if(dark) SelectedBackground else Color(0xFFECE3D8)) else Chrome
                    val border=if(selected) GreenText else Line
                    Column(
                        Modifier.weight(1f).clip(shape).background(bg)
                            .border(if(selected) 1.5.dp else 1.dp,border,shape)
                            .selectable(selected,enabled=!state.busy,role=Role.RadioButton){
                                if(!selected) state.run("服务商未切换。",{configure(provider.id,null)})
                            }.testTag("net-provider-"+provider.id).padding(horizontal=12.dp,vertical=10.dp),
                        verticalArrangement=Arrangement.spacedBy(2.dp)
                    ) {
                        Text(provider.label,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold,color=Ink)
                        Text(provider.tagline,style=MaterialTheme.typography.labelSmall,color=Muted)
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Chrome)
                    .border(.8.dp,Line,RoundedCornerShape(14.dp)).padding(12.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp)
            ) {
                Text(currentGuide.guideTitle,style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.SemiBold,color=Ink)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Paper)
                        .border(.8.dp,Line,RoundedCornerShape(10.dp))
                        .padding(start=10.dp,end=6.dp,top=6.dp,bottom=6.dp),
                    verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        currentGuide.url,
                        Modifier.weight(1f).testTag("net-provider-url"),
                        style=MaterialTheme.typography.bodySmall.copy(fontFamily=FontFamily.Monospace),
                        color=GreenText,
                        maxLines=1,
                        overflow=TextOverflow.Ellipsis
                    )
                    val copyBg=if(dark) SelectedBackground else Color(0xFFECE3D8)
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp)).background(copyBg)
                            .clickable(role=Role.Button){
                                copyProviderUrl(context,currentGuide.label,currentGuide.url)
                                feedback="已复制官网地址"
                            }.testTag("net-provider-copy-url").padding(horizontal=9.dp,vertical=6.dp),
                        contentAlignment=Alignment.Center
                    ) {
                        Text("复制网址",style=MaterialTheme.typography.labelSmall,fontWeight=FontWeight.Medium,color=Ink)
                    }
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp)).background(GreenText)
                            .clickable(role=Role.Button){
                                val opened=runCatching {
                                    val intent=Intent(Intent.ACTION_VIEW,currentGuide.url.toUri()).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                }.isSuccess
                                if(!opened){
                                    copyProviderUrl(context,currentGuide.label,currentGuide.url)
                                    feedback="未找到可用浏览器，已复制官网地址"
                                }
                            }.testTag("net-provider-open-url").padding(horizontal=9.dp,vertical=6.dp),
                        contentAlignment=Alignment.Center
                    ) {
                        Text("去官网",style=MaterialTheme.typography.labelSmall,fontWeight=FontWeight.Medium,color=Color.White)
                    }
                }
                Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    for(step in currentGuide.steps) {
                        Text(step,style=MaterialTheme.typography.bodySmall,color=Ink.copy(alpha=.85f))
                    }
                }
            }
            OutlinedTextField(
                keyText,
                {keyText=it;feedback=""},
                Modifier.fillMaxWidth().testTag("net-provider-key"),
                enabled=!state.busy,
                label={Text(if(settings.provider in settings.keyed)"替换已保存的密钥" else "API 密钥")},
                placeholder={Text(currentGuide.keyPlaceholder)},
                singleLine=true,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
                visualTransformation=PasswordVisualTransformation()
            )
            val focus=androidx.compose.ui.platform.LocalFocusManager.current
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                SoftButton({focus.clearFocus();state.run("密钥未保存。",{configure(settings.provider,keyText.trim())}){keyText="";feedback="密钥已保存"}},
                    Modifier.testTag("net-save-key"),enabled=!state.busy&&keyText.isNotBlank()){Text("保存密钥")}
                if(settings.provider in settings.keyed)SoftTextButton({remove=true},Modifier.testTag("net-clear-key"),enabled=!state.busy){Text("清除密钥")}
            }
            Text(currentGuide.costNote,color=Muted,style=MaterialTheme.typography.bodySmall)
            SoftOutlinedButton({feedback="";var count=0
                state.run("测试未通过，请检查密钥、额度和网络。",{count=testSearch().size}){feedback="测试完成，收到 "+count+" 条搜索结果"}
            },Modifier.fillMaxWidth().testTag("net-test-search"),enabled=!state.busy&&keyText.isBlank()&&settings.provider in settings.keyed){
                Text(if(state.busy)"处理中…" else "测试搜索")
            }
            if(feedback.isNotBlank())Text(feedback,Modifier.testTag("net-provider-feedback"),color=GreenText,style=MaterialTheme.typography.bodySmall)
            if(state.error.isNotBlank())Text(state.error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
        }
    }
    if(remove) AlertDialog(onDismissRequest={remove=false},title={Text("清除"+providerLabel(settings.provider)+"的密钥？")},
        confirmButton={SoftTextButton({remove=false;state.run("密钥未清除。",{configure(settings.provider,"")}){feedback="已清除密钥"}}){Text("清除")}},
        dismissButton={SoftTextButton({remove=false}){Text("取消")}})
}
