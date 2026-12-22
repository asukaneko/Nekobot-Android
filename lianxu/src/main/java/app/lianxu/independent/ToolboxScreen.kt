package app.lianxu.independent

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class ToolboxCard(val title:String,val subtitle:String,val icon:String)
private val toolboxCards=mapOf(
    "stickers" to ToolboxCard("表情包","管理添加的表情","smile"),
    "image" to ToolboxCard("图片理解","设置图片的理解方式","landscape"),
    "video" to ToolboxCard("视频理解","设置视频的理解方式","camera"),
    "memory" to ToolboxCard("记忆工具","管理回想与记录能力","brain"),
    "contact" to ToolboxCard("主动联系","按角色设置主动联系","chat")
)

@Composable internal fun ToolboxScreen(vm:AppState){
    val registry=rememberToolSettings(vm.processing.store)
    val openPages by OnDemandBrowser.openPages.collectAsState()
    val plugins=registry.settings?.plugins.orEmpty()
    var pluginOrder by remember{mutableStateOf(emptyList<String>())}
    val pluginKeys=plugins.map{"external:"+it.id}
    LaunchedEffect(pluginKeys){pluginOrder=pluginKeys}
    LaunchedEffect(registry.busy,registry.error){if(!registry.busy && registry.error.isNotEmpty()) pluginOrder=pluginKeys}
    var adding by rememberSaveable{mutableStateOf(false)}
    var order by remember{mutableStateOf(ToolboxPreferences.defaultOrder)}
    var saved by remember{mutableStateOf(order)}
    var ready by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    var reload by remember{mutableIntStateOf(0)}
    val list=rememberLazyListState();val scope=rememberCoroutineScope()
    var dragged by remember{mutableStateOf<String?>(null)}
    var dragTop by remember{mutableFloatStateOf(0f)}
    var pointerY by remember{mutableFloatStateOf(0f)}
    var settling by remember{mutableStateOf<String?>(null)}
    var multiTouch by remember{mutableStateOf(false)}
    val settle=remember{Animatable(0f)}
    val edge=with(LocalDensity.current){48.dp.toPx()}
    LaunchedEffect(vm,reload){ready=false;try{val value=ToolboxPreferences.loadOrder(vm.processing.store);order=value;saved=value;ready=true;error=""}catch(e:CancellationException){throw e}catch(_:Exception){error="暂时读不到工具排序，请重试。"}}
    var badges by remember { mutableStateOf(emptyMap<String,String>()) }
    LaunchedEffect(vm,vm.processingRevision,vm.friends) {
        val store=vm.processing.store
        try {
            badges=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val db=store.readableDatabase
                val rules=vm.processing.memoryRules().first
                val enabled=vm.companion.contactPolicies().values.count{it=="enabled"}
                val count=android.database.DatabaseUtils.longForQuery(db,"SELECT COUNT(*) FROM sticker_library",null)
                mapOf("image" to if(ChatImages.enabled(db))"辅助看图 · 开" else "直连聊天",
                    "video" to if(ToolboxPreferences.videoMode(db)==ToolboxPreferences.VideoMode.FRAMES)"均匀抽帧" else "直传原件",
                    "memory" to ("回查"+(if(rules.proactiveRecall)"开" else "关")+" · 写"+(if(rules.immediateWrite)"开" else "关")),
                    "contact" to "${enabled} 位开启","stickers" to "已藏 ${count} 张",
                    "theater" to if (ToolboxPreferences.theaterEnabled(store)) "已开启" else "未开启")
            }
        } catch(e:CancellationException){throw e} catch(_:android.database.SQLException){badges=emptyMap()}
    }
    fun save(){val value=order.toList();busy=true;vm.saveToolboxOrder(value){success->if(success){saved=value;error=""}else{order=saved;error="排序没能保存，已回到原顺序，请重试。"};busy=false}}
    fun move(id:String,target:Int){
        val from=order.indexOf(id)
        if(from<0||target !in order.indices||from==target)return
        order=order.toMutableList().apply{removeAt(from);add(target,id)}
    }
    fun restoreOrder(){
        order=saved
        pluginOrder=registry.settings?.plugins.orEmpty().map{"external:"+it.id}
    }
    fun movePlugin(id:String,target:String){
        val from=pluginOrder.indexOf(id)
        val to=pluginOrder.indexOf(target)
        if(from>=0 && to>=0 && from!=to) pluginOrder=pluginOrder.toMutableList().apply{removeAt(from);add(to,id)}
    }
    fun savePlugins(){
        val ids=pluginOrder.map{it.removePrefix("external:")}
        registry.run("插件顺序未保存，请重试。",{reorderPlugins(ids)})
    }
    fun reorder(){
        val id=dragged?:return
        val info=list.layoutInfo.visibleItemsInfo.firstOrNull{it.key==id}?:return
        val center=dragTop+info.size/2f
        val target=list.layoutInfo.visibleItemsInfo.firstOrNull{it.key!=id&&center>=it.offset&&center<=it.offset+it.size}?:return
        if(id.startsWith("external:")) movePlugin(id,target.key.toString()) else move(id,order.indexOf(target.key))
    }
    LaunchedEffect(dragged){
        while(dragged!=null){
            val end=list.layoutInfo.viewportEndOffset.toFloat()
            val speed=when{pointerY<edge->-((edge-pointerY)/4).coerceAtMost(24f);pointerY>end-edge->((pointerY-end+edge)/4).coerceAtMost(24f);else->0f}
            if(speed!=0f){list.scrollBy(speed);reorder()}
            delay(16)
        }
    }
    Column(Modifier.fillMaxSize().background(Chrome).testTag("toolbox-page")){
        AppTopBar("工具包",{vm.back()})
        if(error.isNotEmpty())Row(Modifier.padding(horizontal=UiSpace.page),verticalAlignment=Alignment.CenterVertically){Text(error,Modifier.weight(1f),color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall);if(!ready)SoftTextButton({reload++}){Text("重试")}}
        if(ready)LazyColumn(Modifier.fillMaxSize().testTag("toolbox-list").pointerInput(Unit){
            awaitEachGesture{
                awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial);multiTouch=false
                do{val event=awaitPointerEvent(PointerEventPass.Initial)
                    if(event.changes.count{it.pressed}>1){multiTouch=true;if(dragged!=null){dragged=null;restoreOrder()}}
                }while(event.changes.any{it.pressed})
            }
        }.pointerInput(ready){
            awaitEachGesture{
                val down=awaitFirstDown(requireUnconsumed=false)
                if(!ready||busy||registry.busy||multiTouch||settling!=null)return@awaitEachGesture
                val held=awaitLongPressOrCancellation(down.id)?:return@awaitEachGesture
                if(multiTouch)return@awaitEachGesture
                val item=list.layoutInfo.visibleItemsInfo.firstOrNull{held.position.y>=it.offset&&held.position.y<=it.offset+it.size}?:return@awaitEachGesture
                val key=item.key as? String ?:return@awaitEachGesture
                if(key !in order && key !in pluginOrder) return@awaitEachGesture
                dragged=key;dragTop=item.offset.toFloat();pointerY=held.position.y
                try{while(dragged!=null){
                    // Claim movement before LazyColumn's scroll handler; ordinary drags still scroll.
                    val event=awaitPointerEvent(PointerEventPass.Initial)
                    val change=event.changes.firstOrNull{it.id==down.id}?:break
                    if(multiTouch||change.isConsumed){event.changes.forEach{it.consume()};break}
                    dragTop+=change.positionChange().y;pointerY=change.position.y;change.consume();reorder()
                    if(!change.pressed){
                        val id=dragged?:break
                        val offset=dragTop-(list.layoutInfo.visibleItemsInfo.firstOrNull{it.key==id}?.offset?:dragTop.toInt())
                        dragged=null;settling=id;if(id.startsWith("external:"))savePlugins() else save()
                        scope.launch{try{settle.snapTo(offset);settle.animateTo(0f,spring(dampingRatio=1f,stiffness=500f))}finally{settling=null}}
                        break
                    }
                }}finally{if(dragged!=null){dragged=null;restoreOrder()}}
            }
        },state=list,contentPadding=PaddingValues(horizontal=UiSpace.page,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(0.dp)){
            item("network-header"){ToolboxGroupTitle("联网")}
            item(ToolboxPreferences.NETWORK){
                val settings=registry.settings
                val context=LocalContext.current
                val browserEnabled=settings?.browser==true
                val browserReady=remember(context,browserEnabled){browserEnabled && OnDemandBrowser.available(context)}
                val lacksKey=settings!=null && settings.search && settings.provider !in settings.keyed
                val available=listOf(settings?.search==true && !lacksKey,settings?.read==true,browserReady).count{it}
                val badge=when {
                    openPages>0 -> "已开 $openPages 页"
                    settings==null -> "…"
                    available>0 -> "$available 项可用"
                    lacksKey -> "搜索待配密钥"
                    browserEnabled -> "内核不支持"
                    else -> "未开启"
                }
                val subtitle=buildList {
                    add(if(openPages>0) "搜索、正文、按需浏览器" else "让她自己查公开资料、读网页")
                    if(openPages>0) add("已开 $openPages 页")
                    if(lacksKey && badge!="搜索待配密钥") add("搜索待配密钥")
                }.joinToString(" · ")
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(UiSpace.radius)).background(Paper)
                    .clickable(role=Role.Button){vm.open("toolbox-network")}.testTag("tool-card-network").padding(16.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
                    ToolIcon("globe")
                    Column(Modifier.weight(1f)){
                        Text("联网",style=MaterialTheme.typography.titleSmall,color=Ink)
                        Text(subtitle,style=MaterialTheme.typography.bodySmall,color=Muted)
                    }
                    if(openPages>0) Text(badge,Modifier.background(ConfigSuccess.copy(alpha=.13f),CircleShape)
                        .padding(horizontal=8.dp,vertical=4.dp),color=ConfigSuccess,style=MaterialTheme.typography.labelSmall)
                    else ToolBadge(badge)
                }
            }
            item("builtin-header"){ToolboxGroupTitle("内置能力")}
            items(order,key={it}){id->
                val card=toolboxCards.getValue(id);val lifted=id==dragged||id==settling
                val elevation by animateDpAsState(if(lifted)7.dp else 0.dp,label="toolbox-lift")
                BuiltinToolCard(card, badges[id] ?: "…", "tool-card-$id", first=id==order.firstOrNull(),
                    modifier = Modifier.fillMaxWidth().animateItem(placementSpec=if(lifted)null else spring(dampingRatio=1f,stiffness=500f)).zIndex(if(lifted)1f else 0f).graphicsLayer{
                        translationY=when(id){dragged->dragTop-(list.layoutInfo.visibleItemsInfo.firstOrNull{it.key==id}?.offset?:dragTop.toInt());settling->settle.value;else->0f}},
                    elevation = elevation, enabled = ready && !busy,
                    semantics = Modifier.semantics{
                        stateDescription="内置工具第 ${order.indexOf(id)+2} 项，可长按拖动排序"
                        customActions=if(ready&&!busy&&dragged==null&&settling==null)buildList{
                            val index=order.indexOf(id)
                            if(index>0)add(CustomAccessibilityAction("向上移动"){move(id,index-1);save();true})
                            if(index<order.lastIndex)add(CustomAccessibilityAction("向下移动"){move(id,index+1);save();true})
                        }else emptyList()
                    },
                    onClick = { if(!lifted && dragged==null && settling==null) vm.open("toolbox-$id") }
                )
            }
            item("theater") {
                val label = badges["theater"] ?: "…"
                BuiltinToolCard(theaterCard, label, "tool-card-theater", active = label == "已开启") {
                    vm.open("toolbox-theater")
                }
            }
            item("external-header"){ToolboxGroupTitle("外部插件")}
            items(pluginOrder,key={it}){key->
                val plugin=plugins.firstOrNull{"external:"+it.id==key} ?:return@items
                val lifted=key==dragged||key==settling
                val modifier=Modifier.animateItem(placementSpec=if(lifted)null else spring(dampingRatio=1f,stiffness=500f)).zIndex(if(lifted)1f else 0f).graphicsLayer{
                    translationY=when(key){dragged->dragTop-(list.layoutInfo.visibleItemsInfo.firstOrNull{it.key==key}?.offset?:dragTop.toInt());settling->settle.value;else->0f}
                }.semantics{
                    val index=pluginOrder.indexOf(key)
                    customActions=if(!registry.busy)buildList {
                        if(index>0)add(CustomAccessibilityAction("向上移动"){movePlugin(key,pluginOrder[index-1]);savePlugins();true})
                        if(index<pluginOrder.lastIndex)add(CustomAccessibilityAction("向下移动"){movePlugin(key,pluginOrder[index+1]);savePlugins();true})
                    }else emptyList()
                }
                ExternalToolCard(plugin,modifier){if(!lifted&&dragged==null&&settling==null)vm.open("toolbox-plugin",plugin.id)}
            }
            item("external-add"){ AddExternalToolEntry(!registry.busy&&registry.settings!=null){adding=true} }
            item("external-note"){ Text("关掉或移除插件，都不会删掉以前的聊天记录。",color=Muted,style=MaterialTheme.typography.bodySmall) }
            if(registry.error.isNotBlank())item("external-load-error"){
                SoftTextButton({registry.run("暂时读不到工具设置，请重试。",{}){restoreOrder()}}){Text(registry.error+" 重新读取")}
            }
        }else Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){if(error.isEmpty())CircularProgressIndicator()}
    }
    if(adding) AddExternalToolSheet(registry,openBuiltin={
        adding=false
        vm.open("toolbox-plugin",ToolRegistry.BILIBILI)
    }){adding=false;registry.clearError()}
}

@Composable private fun ToolboxGroupTitle(text:String) {
    Text(text, Modifier.padding(start=4.dp,top=14.dp,bottom=8.dp),style=MaterialTheme.typography.labelLarge,color=Muted)
}

private val theaterCard = ToolboxCard("小剧场", "独立戏台，不影响日常记忆", "film")

@Composable private fun BuiltinToolCard(
    card: ToolboxCard, badge: String, tag: String, modifier: Modifier = Modifier,
    elevation: androidx.compose.ui.unit.Dp = 0.dp, enabled: Boolean = true, first: Boolean = false,
    semantics: Modifier = Modifier, active: Boolean = false, onClick: () -> Unit
) {
    val top = if(first || elevation > 0.dp) UiSpace.radius else 0.dp
    val bottom = if(card==theaterCard || elevation > 0.dp) UiSpace.radius else 0.dp
    val shape = RoundedCornerShape(top,top,bottom,bottom)
    Row(modifier.fillMaxWidth().shadow(elevation, shape).clip(shape).background(Paper)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).testTag(tag).then(semantics)
        .heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ToolIcon(card.icon)
        Text(card.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Ink)
        Text(badge, Modifier.widthIn(max=124.dp), style = MaterialTheme.typography.bodyMedium, color = if(active) GreenText else Muted)
    }
}

@Composable internal fun ToolboxTheaterScreen(vm: AppState) {
    var enabled by remember { mutableStateOf<Boolean?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val action = remember { InkAction() }
    LaunchedEffect(vm) {
        try { enabled = ToolboxPreferences.theaterEnabled(vm.processing.store) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "暂时读不到小剧场设置，请返回重试。" }
    }
    ToolboxPage("小剧场", { vm.back() }, "toolbox-theater-page") {
        val interactive = enabled != null && !saving
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Paper)
            .toggleable(enabled == true, enabled = interactive, role = Role.Switch) { next ->
                if (saving) return@toggleable
                saving = true
                action.change(next) { value ->
                    vm.saveTheaterEnabled(value) { saved ->
                        if (saved) enabled = value
                        error = if (saved) "" else "小剧场开关未能保存，请重试。"
                        saving = false
                    }
                }
            }.testTag("theater-enabled").padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ToolIcon("film")
            Column(Modifier.weight(1f)) {
                Text("开启小剧场", style = MaterialTheme.typography.titleSmall, color = Ink)
                Text("在聊天页右上角显示「剧场」入口", style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            LianxuInkSwitch(enabled == true, null, enabled = interactive, action = action)
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        ToolNotes("开戏走独立戏台，不会打乱平时的聊天与日常记忆。", "关掉入口后，没演完的戏台草稿仍保留在本机，不会丢失。")
    }
}

@Composable internal fun ToolboxImageScreen(vm:AppState,state:ModelConfigState=viewModel()){
    LaunchedEffect(state.vaultVersion){state.refresh()}
    ToolboxPage("图片理解",{vm.back()},"toolbox-image-page"){
        PurposeSelection(state,only=ModelPurpose.AUX_VISION)
        if(state.status.isNotBlank())Text(state.status,style=MaterialTheme.typography.bodySmall,color=if(state.statusError)MaterialTheme.colorScheme.error else GreenText)
    }
}

@Composable internal fun ToolboxMemoryScreen(vm:AppState){
    var recall by rememberSaveable{mutableStateOf(true)};var write by rememberSaveable{mutableStateOf(false)}
    var initialized by rememberSaveable{mutableStateOf(false)};var ready by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)};var error by remember{mutableStateOf(false)};var status by rememberSaveable{mutableStateOf("")}
    var help by remember{mutableStateOf("")};val scope=rememberCoroutineScope()
    LaunchedEffect(vm){try{val rules=vm.processing.memoryRules().first;if(!initialized){recall=rules.proactiveRecall;write=rules.immediateWrite;initialized=true};ready=true}catch(e:CancellationException){throw e}catch(_:Exception){error=true;status="暂时读不到记忆工具设置，请返回重试。"}}
    Column(Modifier.fillMaxSize().background(Chrome).testTag("toolbox-memory-page")){
        AppTopBar("记忆工具",{vm.back()},extra={CompactSaveAction(ready&&!busy,"memory-tools-save","保存记忆工具设置"){busy=true;scope.launch{try{vm.processing.saveMemoryTools(recall,write);vm.refreshProcessing();error=false;status="已保存，所有角色共用这两个开关。"}catch(e:CancellationException){throw e}catch(_:Exception){error=true;status="保存未完成，请重试。"}finally{busy=false}}}})
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(UiSpace.page),verticalArrangement=Arrangement.spacedBy(16.dp)){
            MemoryToolRow("主动回查",recall,ready&&!busy,"rules-recall-enabled",{recall=it;status=""},{help=if(help=="主动回查")"" else "主动回查"})
            androidx.compose.animation.AnimatedVisibility(help=="主动回查"){Row(Modifier.fillMaxWidth().background(SelectedBackground,backupPanel).padding(12.dp),verticalAlignment=Alignment.CenterVertically){Text("聊天时，她可以主动查找相关记忆和过往聊天。",Modifier.weight(1f),style=MaterialTheme.typography.bodySmall);SoftTextButton({help=""},Modifier.testTag("rules-help-close")){Text("知道了")}}}
            MemoryToolRow("当场写记忆",write,ready&&!busy,"rules-write-enabled",{write=it;status=""},{help=if(help=="当场写记忆")"" else "当场写记忆"})
            androidx.compose.animation.AnimatedVisibility(help=="当场写记忆"){Row(Modifier.fillMaxWidth().background(SelectedBackground,backupPanel).padding(12.dp),verticalAlignment=Alignment.CenterVertically){Text("聊天时，她可以根据你当下说的话保存或更新记忆，不必等总结；写入成功才算记住，不确定或受保护的内容会留待确认。",Modifier.weight(1f),style=MaterialTheme.typography.bodySmall);SoftTextButton({help=""},Modifier.testTag("rules-help-close")){Text("知道了")}}}
            ToolNotes("按需自动回查，资料足够即停，无需额外配额度。","所有角色共用开关，各自记忆独立保存。保存不调用模型。",Modifier.testTag("recall-adaptive-info"))
            if(status.isNotBlank())Text(status,Modifier.testTag("memory-tools-status"),style=MaterialTheme.typography.bodySmall,color=if(error)MaterialTheme.colorScheme.error else GreenText)
        }
    }

}

@Composable private fun MemoryToolRow(title:String,value:Boolean,enabled:Boolean,tag:String,onValue:(Boolean)->Unit,help:()->Unit){
    val action=remember(tag){InkAction()}
    Row(Modifier.fillMaxWidth().background(Paper,RoundedCornerShape(16.dp)).padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(1f).toggleable(value,enabled=enabled,role=Role.Switch){action.change(it,onValue)}.testTag(tag).padding(6.dp),verticalAlignment=Alignment.CenterVertically){
            ToolIcon(if(tag=="rules-recall-enabled")"search" else "edit")
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)){
                Text(title,style=MaterialTheme.typography.titleSmall)
                Text(if(tag=="rules-recall-enabled")"聊天时主动翻看相关记忆与原话" else "聊到重点当场记下，不必等总结",style=MaterialTheme.typography.bodySmall,color=Muted)
            }
            LianxuInkSwitch(value,null,enabled=enabled,action=action)
        }
        SoftIconButton(help,Modifier.size(48.dp).testTag(tag.removeSuffix("-enabled")+"-info").semantics{contentDescription="${title}说明"}){ControlIcon("info")}
    }
}
@Composable internal fun ToolIcon(kind:String){
    val dark=Paper.luminance()<.5f
    val (bg,fg)=when(kind){
        "search" -> if(dark) Color(0xFF26352B) to Color(0xFF8EC29E) else Color(0xFFE5EFE8) to Color(0xFF3F6B4E)
        "eye" -> if(dark) Color(0xFF332B36) to Color(0xFFC7AED4) else Color(0xFFEEE6F0) to Color(0xFF6D5478)
        "camera","document" -> if(dark) Color(0xFF2A303A) to Color(0xFFA9BDD9) else Color(0xFFE7EAF1) to Color(0xFF506684)
        else -> if(dark) Color(0xFF3A2E24) to Color(0xFFE2B48D) else Color(0xFFF2E7DC) to Color(0xFF8A5C38)
    }
    Box(Modifier.size(38.dp).background(bg,RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center){ControlIcon(kind,fg,21.dp)}
}

@Composable private fun ToolBadge(label:String){
    Text(label,Modifier.background(SelectedBackground,RoundedCornerShape(50)).padding(horizontal=8.dp,vertical=4.dp),style=MaterialTheme.typography.labelSmall,color=GreenText)
}
@Composable internal fun ToolNotes(first:String,second:String,modifier:Modifier=Modifier){
    Column(modifier.fillMaxWidth().background(Paper,RoundedCornerShape(14.dp)).padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
        for(line in listOf(first,second)) Text("·  "+line,style=MaterialTheme.typography.bodySmall,color=Muted)
    }
}

@Composable internal fun ToolboxVideoScreen(vm:AppState){
    var mode by remember{mutableStateOf<ToolboxPreferences.VideoMode?>(null)};var ready by remember{mutableStateOf(false)};var busy by remember{mutableStateOf(false)};var error by remember{mutableStateOf("")}
    LaunchedEffect(vm){try{mode=ToolboxPreferences.videoMode(vm.processing.store);ready=true}catch(e:CancellationException){throw e}catch(_:Exception){error="暂时读不到视频设置，请返回重试。"}}
    ToolboxPage("视频理解",{vm.back()},"toolbox-video-page"){
        LianxuPlanPicker(ToolboxPreferences.VideoMode.entries.sortedBy { it!=ToolboxPreferences.VideoMode.FRAMES },mode,ready&&!busy,
            tag={"video-mode-${it.name.lowercase()}"},select={value->
                busy=true
                vm.saveVideoMode(value){saved->if(saved){mode=value;error=""}else error="保存视频方式失败，请重试。";busy=false}
            }){value->
            val frames=value==ToolboxPreferences.VideoMode.FRAMES
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            ToolIcon(if(frames)"film" else "camera")
            Column {
                Text(if(frames)"均匀抽帧" else "直传原件",style=MaterialTheme.typography.titleSmall)
                Text(if(frames)"短视频每秒约一帧，长视频均匀抽取。最多 24 张 720p 画面，不含声音。" else "含原声音轨，上限 70 MB，需要接口支持视频。",
                    style=MaterialTheme.typography.bodySmall,color=Muted)
            }}

        }
        ToolNotes("接收方沿用图片理解设置，开启辅助看图时交给辅助模型。","多数兼容接口限 15～20 MB 或不支持直传，日常建议保持抽帧。")
        if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
    }
}

@Composable internal fun ToolboxPage(title:String,onBack:()->Unit,tag:String,content:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxSize().background(Chrome).testTag(tag)){AppTopBar(title,onBack);Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(UiSpace.page),verticalArrangement=Arrangement.spacedBy(16.dp),content=content)}
}
