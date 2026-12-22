package app.lianxu.independent

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable internal fun ToolSection(title:String,note:String) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
        Text(title,style=MaterialTheme.typography.titleMedium,color=Ink)
        Text(note,style=MaterialTheme.typography.labelSmall,color=Muted)
    }
}
@Composable private fun ConnectionBadge(status:String,builtIn:Boolean=false) {
    val (label,color)=when(status){
        "connected" -> "● 已连上" to GreenText
        "failed" -> "● 连不上" to MaterialTheme.colorScheme.error
        "connecting" -> "● 正在连接…" to MaterialTheme.colorScheme.primary
        "unverified" -> "○ 待检测" to Muted
        else -> (if(builtIn) "○ 未启用" else "○ 已关闭") to Muted
    }
    Text(label,Modifier.background(color.copy(alpha=.09f),CircleShape).padding(horizontal=8.dp,vertical=4.dp),color=color,style=MaterialTheme.typography.labelSmall)
}
@Composable internal fun ExternalToolCard(tool:ExternalTool,modifier:Modifier,open:()->Unit) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(UiSpace.radius)).background(Paper)
        .clickable(role=Role.Button,onClick=open).testTag("tool-plugin-"+tool.id)
        .alpha(if(tool.status=="disabled").72f else 1f).padding(16.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)){
        ToolIcon(if(tool.builtIn)"video" else "plug")
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Text(tool.name,Modifier.weight(1f,fill=false),color=Ink,style=MaterialTheme.typography.titleSmall)
                Text(if(tool.builtIn)"内置" else "外部",Modifier.background(Chrome,CircleShape).padding(horizontal=6.dp,vertical=2.dp),color=Muted,style=MaterialTheme.typography.labelSmall)
            }
            Text(when(tool.status){"failed"->"上次连接失败 · 点开可重试";"disabled"->"已关闭，她现在用不到"
                "unverified"->"已恢复插件 · 点开检测连接"
                "connected"->"${tool.tools.size} 项只读工具";else->"正在核对可用工具"},color=Muted,style=MaterialTheme.typography.bodySmall)
        }
        ConnectionBadge(tool.status,tool.builtIn)
    }
}
@Composable internal fun AddExternalToolEntry(enabled:Boolean,open:()->Unit) {
    val border=Line
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(UiSpace.radius)).drawBehind {
        drawRoundRect(border,cornerRadius=CornerRadius(20.dp.toPx()),style=Stroke(2.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),4.dp.toPx()))))
    }.clickable(enabled=enabled,role=Role.Button,onClick=open).testTag("add-external-tool").padding(16.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
        ToolIcon("plus")
        Column{
            Text("添加外部工具",color=Ink,style=MaterialTheme.typography.titleSmall)
            Text("选择内置插件或填写只读 MCP 地址",color=Muted,style=MaterialTheme.typography.bodySmall)
        }
    }
}
@Composable internal fun AddExternalToolSheet(state:ToolSettingsUi,openBuiltin:()->Unit,close:()->Unit){
    var addressTab by rememberSaveable{mutableStateOf(false)}
    // Endpoint and credentials are never saved to the activity state.
    var endpoint by remember{mutableStateOf("")}
    var name by rememberSaveable{mutableStateOf("")}
    var attempted by remember{mutableStateOf(false)}
    BackupSheet("添加外部工具","",close={if(!state.busy)close()},footer={
        val focus=androidx.compose.ui.platform.LocalFocusManager.current
        if(addressTab) BackupActions({if(!state.busy)close()},when{state.busy->"正在连接…";attempted->"重试连接";else->"连接并添加"},
            "external-connect",enabled=!state.busy&&endpoint.isNotBlank(),cancelEnabled=!state.busy){
            focus.clearFocus()
            attempted=true
            state.run("连接未通过，请检查 HTTPS 地址、网络和只读工具权限。",{addPlugin(name.trim(),endpoint.trim())},close)
        } else BackupCancel(close,label="关闭",enabled=!state.busy)
    }){
        Row(Modifier.fillMaxWidth().background(Chrome,CircleShape).padding(3.dp).selectableGroup()){
            listOf("内置插件","MCP 地址").forEachIndexed{index,label->
                val address=index==1
                Box(Modifier.weight(1f).clip(CircleShape).then(if(addressTab==address)Modifier.background(Paper) else Modifier)
                    .selectable(addressTab==address,enabled=!state.busy,role=Role.Tab){addressTab=address;state.clearError();attempted=false}
                    .testTag(if(address)"external-source-url" else "external-source-builtin").heightIn(min=44.dp),contentAlignment=Alignment.Center){
                    Text(label,style=MaterialTheme.typography.labelLarge,color=if(addressTab==address)Ink else Muted)
                }
            }
        }
        if(addressTab) {
            OutlinedTextField(endpoint,{endpoint=it;attempted=false},Modifier.fillMaxWidth().testTag("external-endpoint"),singleLine=true,enabled=!state.busy,
                label={Text("HTTPS MCP 地址")},isError=attempted&&state.error.isNotBlank()&&!state.busy,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Uri))
            OutlinedTextField(name,{name=it},Modifier.fillMaxWidth().testTag("external-name"),singleLine=true,enabled=!state.busy,label={Text("显示名称（可选）")})
            Text("当前支持免密 HTTPS 服务，连接成功并列出只读工具后才会添加。",color=Muted,style=MaterialTheme.typography.bodySmall)
            if(attempted&&state.error.isNotBlank())Text(state.error,Modifier.testTag("external-add-error"),color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
        }else{
            val installed=state.settings?.plugins?.any { it.builtIn }==true
            SheetPanel {
                Text("哔哩哔哩",style=MaterialTheme.typography.titleSmall,color=Ink)
                Text("手机直连 · 公开视频资料与字幕",style=MaterialTheme.typography.bodySmall,color=Muted)
                SoftTextButton({
                    if(installed) openBuiltin()
                    else state.run("B 站暂时连不上，可稍后重试。",{addBilibili()},openBuiltin)
                },Modifier.testTag("external-add-bilibili"),enabled=!state.busy && state.settings!=null){
                    Text(if(installed)"已添加 · 查看详情" else if(state.busy)"正在连接…" else "添加 B 站")
                }
                if(state.error.isNotBlank()) Text(state.error,color=MaterialTheme.colorScheme.error)
            }
        }
        SheetPanel {
            Text("只读公开内容",style=MaterialTheme.typography.titleSmall,color=Ink)
            Text("她只能读取，不能点赞、评论或修改你的账号，也不会把整段聊天交给外部服务。",style=MaterialTheme.typography.bodySmall,color=Muted)
        }
    }
}

@Composable internal fun ExternalToolPage(vm:AppState,id:String) {
    val state=rememberToolSettings(vm.processing.store)
    val tool=state.settings?.plugins?.firstOrNull{it.id==id}
    var removing by rememberSaveable(id){mutableStateOf(false)}
    var reconnecting by remember(id){mutableStateOf(false)}
    var checkedWhileDisabled by remember(id,tool?.status){mutableStateOf(false)}
    LaunchedEffect(state.busy){if(!state.busy)reconnecting=false}
    Column(Modifier.fillMaxSize().background(Chrome).testTag("external-detail")){
        AppTopBar(tool?.name?:"外部插件",{vm.back()},extra={
            if(tool!=null) SoftTextButton({removing=true},enabled=!state.busy){Text("移除",color=MaterialTheme.colorScheme.error)}
        })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(UiSpace.page),verticalArrangement=Arrangement.spacedBy(14.dp)){
            if(tool!=null){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    ToolIcon(if(tool.builtIn)"video" else "plug");Text(if(tool.builtIn)"手机直连适配器" else "外部插件",Modifier.weight(1f),color=Ink,style=MaterialTheme.typography.titleMedium)
                    ConnectionBadge(if(reconnecting && tool.status!="disabled")"connecting" else tool.status,tool.builtIn)
                }
                NetworkCard{
                    NetworkSwitch("让她可以使用这个工具","关掉后不再把工具和说明交给她","plug",tool.status!="disabled",!state.busy,"external-enabled"){enabled->
                        reconnecting=enabled
                        state.run("设置未保存，请检查连接后重试。",{enablePlugin(id,enabled)})
                    }
                }
                if(tool.builtIn) {
                    Text("免电脑 · 只读公开内容",style=MaterialTheme.typography.titleSmall,color=Ink)
                    Text("可读标题、简介、公开数据和公开字幕。看不到视频画面，不能点赞、评论或修改账号。",color=Muted,style=MaterialTheme.typography.bodySmall)
                } else {
                    Text("服务地址",style=MaterialTheme.typography.titleSmall,color=Ink)
                    Text(tool.endpoint,color=Muted,style=MaterialTheme.typography.bodySmall)
                }
                if(tool.tools.isNotEmpty()){
                    Text("只读工具 · ${tool.tools.size} 项",style=MaterialTheme.typography.titleSmall,color=Ink)
                    NetworkCard {tool.tools.forEach{Text(if(tool.builtIn)ToolRegistry.capabilityLabel(it) else it,Modifier.padding(horizontal=14.dp,vertical=8.dp),color=Ink,style=MaterialTheme.typography.bodyMedium)}}
                }
                if(tool.builtIn || tool.status!="disabled")SoftOutlinedButton({
                    reconnecting=true
                    checkedWhileDisabled=false
                    if(tool.status=="disabled")state.run("B 站暂时连不上，可稍后重试。",{checkDisabledBilibili()}){checkedWhileDisabled=true}
                    else state.run("连接失败，请检查服务后重试。",{reconnect(id)})
                },
                    Modifier.testTag("external-reconnect"),enabled=!state.busy){Text(if(reconnecting)"正在连接…" else if(tool.builtIn)"重新检测连接" else "重新连接")}
                if(checkedWhileDisabled)Text("检测通过，插件仍未启用。",color=Muted,style=MaterialTheme.typography.bodySmall)
                Text("关掉或移除插件，都不会删掉以前的聊天记录。",color=Muted,style=MaterialTheme.typography.bodySmall)
            }else if(!state.busy&&state.settings!=null)Text("这个工具已移除",color=Muted)
            val message=state.error.ifBlank { if(tool?.status=="failed") "上次连接失败，请确认服务可用后重试。" else "" }
            if(message.isNotBlank()) Text(message,color=MaterialTheme.colorScheme.error)
        }
    }
    if(removing) AlertDialog(onDismissRequest={removing=false},title={Text("移除这个插件？")},text={Text("移除插件不会删除以前的聊天记录。")},
        confirmButton={SoftTextButton({removing=false;state.run("插件未移除，请重试。",{removePlugin(id)}){vm.back()}},Modifier.testTag("external-confirm-remove")){Text("确认移除")}},
        dismissButton={SoftTextButton({removing=false}){Text("取消")}})
}
