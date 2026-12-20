package app.lianxu.independent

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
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
            Text(detail,style=MaterialTheme.typography.bodySmall,color=Muted)
        }
        LianxuInkSwitch(checked,null,enabled=enabled,action=action)
    }
}

@Composable internal fun NetworkCard(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(UiSpace.radius)).background(Paper),content=content)
}
@Composable private fun Example(title:String,body:String,icon:String) {
    Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        ToolIcon(icon)
        Column(Modifier.weight(1f)){
            Text(title,color=Ink,style=MaterialTheme.typography.titleSmall)
            Text(body,color=Muted,style=MaterialTheme.typography.bodySmall)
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
        Text("她能自己用的三件事",color=Ink,style=MaterialTheme.typography.titleMedium)
        NetworkCard {
            NetworkSwitch("网页搜索","不用你发链接，她也能按关键词找公开资料","search",settings?.search==true,
                settings!=null&&!state.busy,"net-switch-search"){state.run("网页搜索设置未保存。",{setSwitch("search",it)})}
            HorizontalDivider(color=Line)
            NetworkSwitch("读网页正文","优先读你发来的原链接；搜索摘要不算读过原文","document",settings?.read==true,
                settings!=null&&!state.busy,"net-switch-read"){state.run("读网页设置未保存。",{setSwitch("read",it)})}
            HorizontalDivider(color=Line)
            NetworkSwitch("按需浏览器","静态正文读不到时，临时打开公开网页读取","browser",browserEnabled,
                settings!=null&&!state.busy,"net-switch-browser"){state.run("浏览器设置未保存。",{setSwitch("browser",it)})}
            SoftVisibility(browserEnabled) {
                if(settings!=null) BrowserSettingsPanel(settings,state,available)
            }
        }
        BackupActionRow("search","搜索服务商",if(settings==null)"读取中…" else {
            providerLabel(settings.provider)+" · "+if(settings.provider in settings.keyed)"密钥已保存" else "待填写密钥"
        },"net-search-config",settings!=null&&!state.busy){configure=true}
        if(state.error.isNotBlank()) Text(state.error,color=MaterialTheme.colorScheme.error)
        if(settings==null&&!state.busy)TextButton({state.run("暂时读不到工具设置，请重试。",{})}){Text("重新读取")}
        BrowserPageStatus(pages,settings?.browserMaxPages)
        NetworkCard {Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            for(line in listOf("她只在需要时自己决定用不用，不会每次都开浏览器。","只读公开内容，不保存登录态和 Cookie，不点赞、不填表。","遇到登录墙、验证码、付费墙或停更的旧内核，她会告诉你哪些正文没读到。"))
                Text("·  "+line,color=Muted,style=MaterialTheme.typography.bodySmall)
        }}
        Text("她会怎么用",color=Ink,style=MaterialTheme.typography.titleMedium)
        NetworkCard {
            Example("你发了链接","先直接读取公开网页的正文。","document");HorizontalDivider(color=Line)
            Example("你只说了想查什么","先搜索，再挑值得读的页面。","search");HorizontalDivider(color=Line)
            Example("页面要加载才出内容","静态正文读不到时，她可以临时打开公开网页，读取渲染后的文字。","browser")
        }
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
            TextButton(onClick={OnDemandBrowser.closeAll()},modifier=Modifier.testTag("net-browser-close-all"),
                colors=ButtonDefaults.textButtonColors(containerColor=MaterialTheme.colorScheme.error.copy(alpha=.08f),
                    contentColor=MaterialTheme.colorScheme.error)) { Text("关闭全部网页",style=MaterialTheme.typography.labelMedium) }
        }
    }
}

private fun providerLabel(id:String)=if(id=="bocha") "博查" else "Tavily"
@Composable private fun SearchProviderSheet(state:ToolSettingsUi,settings:ToolSettings,close:()->Unit) {
    var keyText by remember(settings.provider){mutableStateOf("")}
    var feedback by remember(settings.provider){mutableStateOf("")}
    var remove by remember{mutableStateOf(false)}
    BackupSheet("搜索服务商","密钥只保存在本机。测试会发送一次搜索请求，可能消耗服务商额度。",close,footer={}){
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            for(id in listOf("bocha","tavily")) {
                FilterChip(id==settings.provider,{state.run("服务商未切换。",{configure(id,null)})},enabled=!state.busy,
                    modifier=Modifier.testTag("net-provider-"+id),label={Text(providerLabel(id))})
            }
        }
        OutlinedTextField(keyText,{keyText=it;feedback=""},Modifier.fillMaxWidth().testTag("net-provider-key"),enabled=!state.busy,
            label={Text(if(settings.provider in settings.keyed)"替换已保存的密钥" else "API 密钥")},singleLine=true,
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),visualTransformation=PasswordVisualTransformation())
        val focus=androidx.compose.ui.platform.LocalFocusManager.current
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Button({focus.clearFocus();state.run("密钥未保存。",{configure(settings.provider,keyText.trim())}){keyText="";feedback="密钥已保存"}},
                Modifier.testTag("net-save-key"),enabled=!state.busy&&keyText.isNotBlank()){Text("保存密钥")}
            if(settings.provider in settings.keyed)TextButton({remove=true},enabled=!state.busy){Text("清除密钥")}
        }
        Text(if(settings.provider=="tavily") "Tavily 使用基础搜索，每次 1 credit。" else "博查按当前账号套餐计费。",
            color=Muted,style=MaterialTheme.typography.bodySmall)
        OutlinedButton({feedback="";var count=0
            state.run("测试未通过，请检查密钥、额度和网络。",{count=testSearch().size}){feedback="测试完成，收到 "+count+" 条搜索结果"}
        },Modifier.fillMaxWidth().testTag("net-test-search"),enabled=!state.busy&&keyText.isBlank()&&settings.provider in settings.keyed){
            Text(if(state.busy)"处理中…" else "测试搜索")
        }
        if(feedback.isNotBlank())Text(feedback,color=GreenText)
        if(state.error.isNotBlank())Text(state.error,color=MaterialTheme.colorScheme.error)
    }
    if(remove) AlertDialog(onDismissRequest={remove=false},title={Text("清除"+providerLabel(settings.provider)+"的密钥？")},
        confirmButton={TextButton({remove=false;state.run("密钥未清除。",{configure(settings.provider,"")}){feedback="已清除密钥"}}){Text("清除")}},
        dismissButton={TextButton({remove=false}){Text("取消")}})
}
