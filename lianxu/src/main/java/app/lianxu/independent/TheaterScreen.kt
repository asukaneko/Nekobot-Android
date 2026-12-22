package app.lianxu.independent

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.util.UUID


@Composable internal fun TheaterEntry(vm:AppState,friend:Friend,modifier:Modifier=Modifier,content:@Composable RowScope.()->Unit={Text("剧场")}){
    val enabled by produceState(false,vm.processing.store,friend.id,vm.page,vm.processingRevision){value=ToolboxPreferences.theaterEnabled(vm.processing.store)}
    if(!enabled)return
    val scope=rememberCoroutineScope()
    var opening by remember{mutableStateOf(false)}
    var readFailed by remember{mutableStateOf(false)}
    if(readFailed)AlertDialog(onDismissRequest={readFailed=false},text={Text("暂时读不到戏台，请重试")},confirmButton={SoftTextButton({readFailed=false}){Text("知道了")}})
    var setup by rememberSaveable{mutableStateOf(false)}
    ChatHeaderButton(onClick = {
        opening=true
        scope.launch{
            try{if(vm.theater.session(friend.id)==null)setup=true else vm.open("theater",friend.id)}
            catch(e:CancellationException){throw e}
            catch(_:Exception){readFailed=true}
            finally{opening=false}
        }
    }, enabled = !opening, modifier = modifier, content = content)
    if(setup) TheaterSetup(vm,friend,null,{setup=false}){setup=false;vm.open("theater",friend.id)}
}

@Composable private fun TheaterError(error:String){
    if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
}

@Composable private fun TheaterField(value:String,change:(String)->Unit,label:String,single:Boolean=false,enabled:Boolean=true){
    TextField(value,change,Modifier.fillMaxWidth().semantics{contentDescription=label},enabled=enabled,singleLine=single,
        minLines=if(single)1 else 3,maxLines=if(single)1 else 7,shape=RoundedCornerShape(12.dp),
        colors=TextFieldDefaults.colors(focusedContainerColor=MaterialTheme.colorScheme.surfaceContainerLow,
            unfocusedContainerColor=MaterialTheme.colorScheme.surfaceContainerLow,focusedIndicatorColor=androidx.compose.ui.graphics.Color.Transparent,
            unfocusedIndicatorColor=androidx.compose.ui.graphics.Color.Transparent))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun TheaterSheet(title:String,dismiss:()->Unit,footer:@Composable ()->Unit,content:@Composable ColumnScope.()->Unit){
    ModalBottomSheet(onDismissRequest=dismiss,containerColor=Paper,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)){
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal=UiSpace.page),
            verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text(title,Modifier.align(Alignment.CenterHorizontally),style=MaterialTheme.typography.titleLarge)
            Column(Modifier.fillMaxWidth().weight(1f,fill=false).verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
            footer()
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable private fun TheaterSetup(vm:AppState,friend:Friend,existing:TheaterSession?,dismiss:()->Unit,saved:(TheaterSession)->Unit){
    var story by rememberSaveable{mutableStateOf(existing?.settings?.story.orEmpty())}
    var persona by rememberSaveable{mutableStateOf(existing?.settings?.persona.orEmpty())}
    var memory by rememberSaveable{mutableStateOf(existing?.settings?.useMemory==true)}
    var original by rememberSaveable{mutableStateOf<String?>(null)}
    val scope=rememberCoroutineScope()
    val id=remember{existing?.id?:UUID.randomUUID().toString()}
    var generating by remember{mutableStateOf<Job?>(null)}
    var saving by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    fun extend(){
        val base=original?:story
        generating=scope.launch{
            try{
                error=""
                val session=TheaterSession(id,friend.id,TheaterSettings(base,persona,memory))
                val extra=vm.theaterModel.generate(friend,session,TheaterAction.EXTEND,"请接着故事设定补写一小段开场引子。",emptyList())
                ensureActive()
                original=base;story=if(base.isEmpty())extra else base+"\n"+extra
            }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:"补充失败，请重试"}
            finally{generating=null}
        }
    }
    TheaterSheet("小剧场",{if(!saving)dismiss()},footer={
        SoftButton({
            saving=true
            scope.launch{
                try{saved(vm.theater.save(friend.id,TheaterSettings(story,persona,memory),existing))}
                catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:"设定未保存"}
                finally{saving=false}
            }
        },Modifier.fillMaxWidth(),enabled=!saving && generating==null){Text(if(existing==null)"开始" else "保存设定")}
    }){
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("故事设定",Modifier.weight(1f))
            when {
                generating!=null->SoftTextButton({generating?.cancel()}){Text("取消")}
                original!=null->{
                    SoftTextButton({story=original.orEmpty();original=null},enabled=!saving){Text("还原")}
                    SoftTextButton(::extend,enabled=!saving){Text("换一版")}
                }
                else->SoftTextButton(::extend,enabled=!saving){Text("让"+friend.name+"补充")}
            }
        }
        TheaterField(story,{story=it},"故事设定",enabled=generating==null && !saving)
        Text("我演谁（选填）")
        TheaterField(persona,{persona=it},"我演谁",single=true,enabled=!saving && generating==null)
        Row(verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){Text("参考平时记忆");Text("只读参考，不改日常记忆",style=MaterialTheme.typography.bodySmall,color=Muted)}
            Switch(memory,{memory=it},enabled=!saving && generating==null)
        }
        TheaterError(error)

    }
}

@Composable internal fun TheaterScreen(vm:AppState){
    val friend=vm.friends.find{it.id==vm.activeId}?:return
    var session by remember{mutableStateOf<TheaterSession?>(null)}
    var turns by remember{mutableStateOf(emptyList<TheaterTurn>())}
    var draft by rememberSaveable{mutableStateOf<String?>(null)}
    var partial by remember{mutableStateOf("")}
    var error by remember{mutableStateOf("")}
    var job by remember{mutableStateOf<Job?>(null)}
    var leaving by remember{mutableStateOf(false)}
    var sheet by rememberSaveable{mutableStateOf("")}
    val scope=rememberCoroutineScope()
    LaunchedEffect(friend.id){
        try{
            val current=vm.theater.session(friend.id)
            if(current==null){vm.back();return@LaunchedEffect}
            turns=vm.theater.turns(current.id);if(draft==null)draft=current.draft
            session=current
        }catch(e:CancellationException){throw e}catch(_:Exception){error="暂时读不到戏台，请返回重试"}
    }
    fun leave(){
        if(leaving)return
        leaving=true
        job?.cancel()
        scope.launch{
            try{session?.let{vm.theater.draft(it.id,draft.orEmpty())};vm.back()}
            catch(e:CancellationException){throw e}catch(_:Exception){error="草稿未能保存，请重试";leaving=false}
        }
    }
    BackHandler{leave()}
    fun send(retry:TheaterTurn?){
        val current=session?:return
        if(job!=null || leaving)return
        val input=retry?.input?:draft.orEmpty().trim()
        job=scope.launch{
            try{
                partial="";error=""
                val turn=vm.theater.begin(current.id,input,retry,turns.lastOrNull()?.id)
                if(retry==null)draft=""
                turns=if(retry==null)turns+turn else turns.dropLast(1)+turn
                val answer=vm.theaterModel.generate(friend,current,TheaterAction.PLAY,input,turns){part->ensureActive();partial+=part}
                ensureActive()
                check(vm.theater.reply(current.id,turn,answer)){"此轮已变化"}
            }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:"发送失败，请重试"}
            finally{
                try{withContext(NonCancellable){turns=vm.theater.turns(current.id)}}
                catch(_:android.database.SQLException){error="暂时无法读取台词，请重新进入剧场"}
                partial="";job=null
            }
        }
    }
    val list=rememberLazyListState()
    LaunchedEffect(turns.size,partial){if(turns.isNotEmpty())list.scrollToItem(turns.lastIndex)}
    Column(Modifier.fillMaxSize().background(ChatPageBackground)){
        Row(Modifier.fillMaxWidth().heightIn(min=68.dp).background(ChatBarBackground).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically){
            SoftIconButton(::leave,enabled=!leaving,modifier=Modifier.semantics{contentDescription="返回日常"}){ControlIcon("back",Ink)}
            Column(Modifier.weight(1f).clickable(enabled=session!=null && job==null && !leaving){sheet="setup"}){
                Text(friend.name,style=MaterialTheme.typography.titleLarge)
                Text("小剧场 · 轻点改设定",color=Muted,fontSize=11.sp)
            }
            SoftTextButton({sheet="end"},enabled=session!=null && job==null && !leaving){Text("结束")}
        }
        HorizontalDivider(thickness=.5.dp,color=ChatInputBorder)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=list,contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            items(turns,key={it.id}){turn->
                Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    TheaterBubble(turn.input,true)
                    val answer=turn.answer?:if(turn.id==turns.lastOrNull()?.id)partial else ""
                    if(answer.isNotEmpty())TheaterBubble(answer,false)
                }
            }
        }
        HorizontalDivider(thickness=.5.dp,color=ChatInputBorder)
        Column(Modifier.fillMaxWidth().background(ChatBarBackground).padding(horizontal=12.dp,vertical=6.dp)){
            TheaterError(error)
            Row(verticalAlignment=Alignment.CenterVertically){
                val shape=RoundedCornerShape(24.dp)
                TextField(draft.orEmpty(),{draft=it},Modifier.weight(1f).border(.5.dp,ChatInputBorder,shape),
                    placeholder={Text("接着演…")},maxLines=4,enabled=session!=null && !leaving,shape=shape,
                    colors=TextFieldDefaults.colors(focusedContainerColor=Paper,unfocusedContainerColor=Paper,
                        disabledContainerColor=Paper,cursorColor=ChatSendButton,focusedIndicatorColor=Color.Transparent,
                        unfocusedIndicatorColor=Color.Transparent,disabledIndicatorColor=Color.Transparent))
                when{
                    job!=null->SoftTextButton({job?.cancel()}){Text("停止")}
                    turns.lastOrNull()?.answer==null && turns.isNotEmpty() && draft.isNullOrBlank()->SoftTextButton({send(turns.last())},enabled=!leaving){Text("重试")}
                    else->SoftTextButton({send(null)},enabled=session!=null && !draft.isNullOrBlank() && !leaving,colors=ButtonDefaults.textButtonColors(contentColor=ChatSendButton)){Text("发送")}
                }
            }
        }
    }
    session?.let{current->
        if(sheet=="setup")TheaterSetup(vm,friend,current,{sheet=""}){session=it;sheet=""}
        if(sheet=="end")TheaterEnd(vm,friend,current,turns,{sheet=""}){vm.back()}
    }
}

@Composable private fun ColumnScope.TheaterBubble(text:String,mine:Boolean){
    Surface(modifier=Modifier.align(if(mine)Alignment.End else Alignment.Start).widthIn(max=320.dp),
        shape=RoundedCornerShape(UiSpace.bubble),color=if(mine)MaterialTheme.colorScheme.primaryContainer else Paper){
        Text(text,Modifier.padding(horizontal=14.dp,vertical=10.dp))
    }
}

@Composable private fun TheaterEnd(vm:AppState,friend:Friend,session:TheaterSession,turns:List<TheaterTurn>,dismiss:()->Unit,finished:()->Unit){
    var note by rememberSaveable{mutableStateOf("")}
    var error by remember{mutableStateOf("")}
    var summary by remember{mutableStateOf<Job?>(null)}
    var saving by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun finish(save:Boolean){
        if(save && note.isBlank()){error="请填写回忆，或点直接结束";return}
        saving=true
        scope.launch{
            try{vm.theater.finish(session,if(save)note else null);finished()}
            catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:"散场未完成，请重试"}
            finally{saving=false}
        }
    }
    TheaterSheet("结束小剧场",{if(!saving)dismiss()},footer={
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            SoftOutlinedButton({finish(false)},Modifier.weight(1f),enabled=!saving && summary==null){Text("直接结束")}
            SoftButton({finish(true)},Modifier.weight(1f),enabled=!saving && summary==null){Text("保存并结束")}
        }
    }){
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("留作回忆（选填）",Modifier.weight(1f))
            if(summary!=null)SoftTextButton({summary?.cancel()}){Text("取消")}
            else SoftTextButton({
                summary=scope.launch{
                    try{error="";note=vm.theaterModel.generate(friend,session,TheaterAction.SUMMARY,"请总结设定和最近可容纳的完整对话片段。",turns)}
                    catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:"总结失败，请重试"}finally{summary=null}
                }
            },enabled=!saving){Text("帮我总结")}
        }
        TheaterField(note,{note=it},"留作回忆",enabled=summary==null && !saving)
        Text("保存后以合写故事记入她的回忆，平时安静放着不串戏",color=Muted,style=MaterialTheme.typography.bodySmall)
        TheaterError(error)

    }
}
