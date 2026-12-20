package app.lianxu.independent

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import android.os.Bundle
import androidx.compose.animation.animateContentSize
import androidx.activity.SystemBarStyle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal tailrec fun Context.hostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.hostActivity()
    else -> null
}

class LianxuActivity : FragmentActivity() {
    private lateinit var privacy: HostPrivacyGate
    companion object {
        fun createIntent(context: android.content.Context) = android.content.Intent(context, LianxuActivity::class.java)
    }

    private var notificationIntent by mutableStateOf<android.content.Intent?>(null)
    private fun consumeNotification(value:android.content.Intent):android.content.Intent? {
        val request=android.content.Intent(value)
        value.removeExtra(CompanionNotifications.ROLE);value.removeExtra(CompanionNotifications.MESSAGE)
        if(value.data?.scheme=="lianxu")value.data=null
        return request.takeIf{!it.getStringExtra(CompanionNotifications.ROLE).isNullOrBlank()&&it.getLongExtra(CompanionNotifications.MESSAGE,0)>0}
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        privacy = LianxuModule.privacyGate(this)
        DiagnosticEnvironment.attach(this)
        notificationIntent = consumeNotification(intent)
        enableEdgeToEdge()
        setContent {
            privacy.Content {
                LianxuTheme {
                    val vm: AppState = viewModel()
                    LaunchedEffect(vm.ready, notificationIntent) {
                        if (vm.ready) {
                            notificationIntent?.let {
                                val role = it.getStringExtra(CompanionNotifications.ROLE)
                                val id = it.getLongExtra(CompanionNotifications.MESSAGE, 0)
                                if (role != null && id > 0) vm.notificationOpen(role, id)
                            }
                            notificationIntent = null
                        }
                    }
                    Lianxu(vm, ::returnToHost)
                }
            }
        }
    }
    private fun returnToHost() {
        if (isTaskRoot) LianxuModule.onReturnToHost(this)
        privacy.returningToHost()
        finish()
    }
    override fun onDestroy(){OnDemandBrowser.detach(this);DiagnosticEnvironment.detach(this);super.onDestroy()}
    override fun onNewIntent(intent:android.content.Intent){super.onNewIntent(intent);notificationIntent=consumeNotification(intent)}
}
@Composable internal fun LianxuActivity.Lianxu(vm: AppState, onReturnToHost: () -> Unit) {
    val host = this
    var encounter by rememberSaveable(stateSaver=FirstEncounterSaver){mutableStateOf(FirstEncounterState())}
    var creationDraft by rememberSaveable(stateSaver=RoleCreationDraftSaver){mutableStateOf(RoleCreationDraft())}
    var creationConfigOpen by rememberSaveable{mutableStateOf(false)}
    fun updateCreation(value:RoleCreationDraft){
        val changed=value.creationId!=creationDraft.creationId||value.text!=creationDraft.text
        if(changed)vm.creationPolisher.cancel()
        creationDraft=if(changed)value.copy(polished=null,usePolished=false)else value
    }
    if (vm.ready && vm.page !in setOf("models","models-purposes")) SideEffect {
        ProcessDiagnostics.view(if(vm.page!="home") vm.page else when(vm.tab) {
            1 -> "contacts"; 2 -> "settings"; 3 -> "profile"; else -> "home"
        })
    }
    val encounterHome=encounter.shouldShow(vm.ready,vm.friends.isNotEmpty(),vm.page)
    val guidedCreate=vm.page=="create"&&encounter.destination==FirstEncounterDestination.CREATE
    val warmPage = encounterHome || guidedCreate
    if (warmPage) DisposableEffect(window) {
        val clear = android.graphics.Color.TRANSPARENT
        val paperBars = SystemBarStyle.light(clear, clear)
        enableEdgeToEdge(statusBarStyle = paperBars, navigationBarStyle = paperBars)
        onDispose { enableEdgeToEdge() }
    }
    LaunchedEffect(vm.page){if(vm.page=="home"){encounter=encounter.returned();creationConfigOpen=false}}
    LaunchedEffect(vm.page,vm.friends.isNotEmpty()){
        if(vm.page=="chat"&&vm.friends.isNotEmpty()&&encounter.destination==FirstEncounterDestination.CREATE){creationDraft=RoleCreationDraft();encounter=encounter.returned()}
    }
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    // Keep the controlled WebView attached only after HostPrivacyGate has released this content.
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) OnDemandBrowser.attach(host)
            if (event == Lifecycle.Event.ON_STOP) OnDemandBrowser.detach(host)
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) OnDemandBrowser.attach(host)
        onDispose {
            lifecycle.removeObserver(observer)
            OnDemandBrowser.detach(host)
        }
    }
    val chatState=rememberSaveableStateHolder()
    var rememberedChatIds by rememberSaveable(stateSaver=listSaver<List<String>,String>(save={it},restore={it.toList()})){mutableStateOf(emptyList<String>())}
    LaunchedEffect(vm.ready,vm.friends.map{vm.chatSlot(it.id)},vm.page,vm.activeId){if(vm.ready){
        val live=vm.friends.map{vm.chatSlot(it.id)}.toSet()
        val known=rememberedChatIds.toSet()+(if(vm.page=="chat")setOf(vm.chatSlot(vm.activeId))else emptySet())
        (known-live).forEach{chatState.removeState("chat-$it")}
        rememberedChatIds=known.intersect(live).toList()
    }}
    // Role generation belongs to the ViewModel; backgrounding only pauses its animation.
    DisposableEffect(lifecycle, vm) {
        vm.chatHostLifecycle = lifecycle
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_START) vm.foreground()
            if(event==Lifecycle.Event.ON_STOP && vm.page=="chat") vm.leaveChat(vm.activeId) }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (vm.chatHostLifecycle === lifecycle) vm.chatHostLifecycle = null
        }
    }
    if(vm.page=="chat") DisposableEffect(lifecycle,vm.activeId){
        val role=vm.activeId
        var visible=false
        fun record(show:Boolean){if(show!=visible){visible=show;if(show)CompanionRuntime.foreground(role) else CompanionRuntime.leave(role)}}
        val observer=LifecycleEventObserver{_,_->record(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))}
        lifecycle.addObserver(observer);record(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
        onDispose{lifecycle.removeObserver(observer);record(false)}
    }
    BackHandler(enabled = vm.page == "home", onBack = onReturnToHost)
    BackHandler(vm.page!="home"&&!guidedCreate){vm.back()}
    val notice:@Composable ()->Unit={
        if(vm.startupFailed)Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(start=12.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically){
            Text(vm.error,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onErrorContainer)
            SoftTextButton(onClick=vm::retryStartup){Text("重试")}
        }else if(vm.error.isNotEmpty())Text(vm.error,Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(12.dp),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onErrorContainer)
    }
    CompositionLocalProvider(LocalRoleAvatars provides vm.roleAvatars){Surface(Modifier.fillMaxSize(),color=if(warmPage)FirstEncounterPaper else Chrome){Column(if(warmPage) Modifier else Modifier.safeDrawingPadding().imePadding()){
        if(!warmPage)notice()
        if(!vm.ready){if(!vm.startupFailed)Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){CircularProgressIndicator()}}
        else if(encounterHome)FirstEncounterDoor(encounter,{encounter=it},notice=notice,onReturnToHost=onReturnToHost,onChoose={target->
            val choice=encounter.choose(target);encounter=choice.state
            choice.navigateTo?.let{vm.open(it.page)}
        })
        else SoftPage(vm.page to vm.activeId,{from,to->if(vm.goingBack || to.first=="home")-1 else if(from.first==to.first)0 else 1}){route->
            if(route.second!=vm.activeId && route.first!="home")return@SoftPage
            when(route.first){
            "home"->Home(vm, onReturnToHost)
            "chat"->chatState.SaveableStateProvider("chat-${vm.chatSlot(vm.activeId)}"){Chat(vm)}
            "theater"->if(vm.page=="theater")key(route.second){TheaterScreen(vm)}
            "keepsake"->KeepsakeBookScreen(vm)
            "role-keepsake"->key(route.second){KeepsakeBookScreen(vm, route.second)}
            "detail"->Detail(vm)
            "role-card"->key(route.second){RoleCardScreen(vm)}
            "role-prompts"->RolePromptsScreen(vm)
            "role-learning","role-relationship"->key(route.second,route.first){InnerWorldScreen(vm, route.first)}
            "processing-role"->key(route.second){MemoryHubScreen(vm, route.second)}
            "role-companion"->CompanionSettingsScreen(vm)
            "toolbox"->ToolboxScreen(vm)
            "role-voice"->BreezeRoleSettings(vm)
            "toolbox-stickers"->StickerLibrary(vm)
            "toolbox-network"->NetworkPage(vm)
            "toolbox-plugin"->ExternalToolPage(vm,route.second)
            "toolbox-image"->ToolboxImageScreen(vm)
            "toolbox-video"->ToolboxVideoScreen(vm)
            "toolbox-theater"->ToolboxTheaterScreen(vm)
            "toolbox-memory"->ToolboxMemoryScreen(vm)
            "toolbox-contact"->ToolboxContactScreen(vm)
            "create"->if(guidedCreate)RoleCreationGuide(creationDraft,{updateCreation(it)},vm.busy,notice=notice,saved=vm.savedCreationId==creationDraft.creationId,
                polisher=vm.creationPolisher,onConfigure={vm.creationPolisher.cancel();creationConfigOpen=true;vm.open("models")},
                onExit={vm.back()},onCreate={draft->vm.createCompanion(draft.name,draft.definition,draft.expression,draft.opening,draft.extra,draft.relationship,draft.creationId)})else Create(vm)
            "role-archive"->RoleArchiveScreen(vm)
            "search"->RoleSearch(vm)
            "search-detail"->GeneratedRoleDetail(vm)
            "models"->ModelConfigScreen(initialTab=if(vm.modelsVectorReturnPending) 1 else if(vm.voiceGuideNotice!=null) 2 else 0,voiceGuideNotice=vm.voiceGuideNotice,
                onBack={if(creationConfigOpen){creationConfigOpen=false;vm.open("create")}else vm.back()},
                saveForPurpose=if(creationConfigOpen)ModelPurpose.CHAT else null,
                initialEditConfigId=if(creationConfigOpen)null else vm.modelsTargetConfigId,
                initialPurpose=if(creationConfigOpen)null else vm.modelsTargetPurpose,
                returnToChatOnDone=!creationConfigOpen && !vm.modelsReturnChatId.isNullOrBlank(),
                onInitialHandled={vm.clearModelsTarget()},
            )
            "models-purposes"->ModelConfigScreen(onBack={vm.back()},startAtPurposes=true)
            "settings-memory-hub"->MemoryRoleDirectoryScreen(vm)
            "settings-memory"->MemoryRulesScreen(vm)
            "settings-info"->DataAndVersion({vm.back()})
            }
        }
    }}}
}
@Composable
internal fun ReturnHomeButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    background: Color = Paper.copy(alpha = 0.85f),
    textColor: Color = GreenText,
    borderColor: Color = Outline.copy(alpha = 0.45f)
) {
    TextButton(onClick = onClick, modifier = modifier, contentPadding = PaddingValues(0.dp)) {
        Text(
            "← 首页",
            modifier = Modifier
                .background(background, RoundedCornerShape(50))
                .border(1.dp, borderColor, RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = textColor
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun AddRoleSheet(close:()->Unit,search:()->Unit,create:()->Unit) {
    val focus = remember { FocusRequester() }
    ModalBottomSheet(onDismissRequest=close,containerColor=Paper,
        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
        modifier=Modifier.testTag("add-role-sheet").onPreviewKeyEvent {
            if (it.nativeKeyEvent.keyCode==android.view.KeyEvent.KEYCODE_ESCAPE) {
                if (it.nativeKeyEvent.action==android.view.KeyEvent.ACTION_UP) close()
                true
            } else false
        }) {
        LaunchedEffect(focus) { focus.requestFocus() }
        Column(Modifier.fillMaxWidth().focusRequester(focus).focusable().verticalScroll(rememberScrollState()).padding(bottom=16.dp)) {
            Row(Modifier.fillMaxWidth().padding(start=18.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("添加角色", Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,color=Ink)
                SoftIconButton(onClick=close, modifier=Modifier.semantics{contentDescription="关闭"}) {
                    Text("×", style=MaterialTheme.typography.titleLarge,color=Muted)
                }
            }
            DirectoryRow("research","寻找角色",tag="add-role-search",chevron=true,onClick=search)
            HorizontalDivider(Modifier.padding(horizontal=18.dp),color=Line,thickness=.5.dp)
            DirectoryRow("edit","创建角色",tag="add-role-create",chevron=true,onClick=create)
        }
    }
}

@Composable private fun Home(vm: AppState, onReturnToHost: () -> Unit) {
    var menu by remember{mutableStateOf(false)}
    var removal by remember{mutableStateOf<BackupRepository.RoleDeletion?>(null)}
    var removing by remember{mutableStateOf(false)}
    var removalError by remember{mutableStateOf("")}
    val scope=rememberCoroutineScope()
    fun askDelete(friend:Friend){if(!removing){removing=true;removalError="";scope.launch{try{removal=vm.previewRoleDeletion(friend.id)}catch(e:ForeignRoleProfile){removalError=e.message.orEmpty()}catch(_:Exception){removalError="角色资料读取失败，请重试。"}finally{removing=false}}}}
    removal?.let{plan->AlertDialog(
        onDismissRequest={if(!removing)removal=null},
        title={Text("删除「${plan.name}」？")},
        text={Text("将从聊天和通讯录同时移除这个角色，并永久删除其聊天、记忆（含历史与候选）、关系记录、提示词和已保存资源。进行中的回复和后台任务会停止。\n\n无法在应用内撤销，建议先导出备份。其他角色和全局模型配置保留。"+(if(plan.link!=null)" 同时也会从 NekoBot 内容库中删除该角色。" else ""),Modifier.verticalScroll(rememberScrollState()))},
        confirmButton={SoftTextButton(onClick={if(!removing){removing=true;scope.launch{try{vm.deleteRole(plan,true);removal=null}catch(_:Exception){removal=null;removalError="角色删除未完成，请重新选择后重试。"}finally{removing=false}}}},enabled=!removing,modifier=Modifier.testTag("role-delete-confirm")){Text(if(removing)"正在删除…" else "删除角色",color=MaterialTheme.colorScheme.error)}},
        dismissButton={SoftTextButton(onClick={removal=null},enabled=!removing,modifier=Modifier.testTag("role-delete-cancel")){Text("取消")}}
    )}
    val labels=listOf("聊天","通讯录","设置","我的")
    val time=remember{SimpleDateFormat("HH:mm",Locale.getDefault())}
    Column(Modifier.fillMaxSize()){
        if(removalError.isNotEmpty())Text(removalError,Modifier.padding(UiSpace.page).testTag("role-delete-error"),color=MaterialTheme.colorScheme.error)
        if(vm.tab!=3) Row(Modifier.fillMaxWidth().heightIn(min=80.dp).background(Chrome).padding(start=24.dp,end=12.dp,top=8.dp,bottom=8.dp),verticalAlignment=Alignment.CenterVertically){
            Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically){
                Text(if (vm.tab == 0) "恋叙" else labels[vm.tab],Modifier.testTag("home-title"),style=BrandStyle)
                if(vm.tab==0){Spacer(Modifier.width(2.dp));CompanionBirds(Modifier.weight(1f,fill=false).widthIn(max=104.dp))}
            }
            ReturnHomeButton(onReturnToHost)
            if(vm.tab==1) {
                val shape=androidx.compose.foundation.shape.CircleShape
                Box(Modifier.heightIn(min=48.dp).clip(shape).clickable(role=Role.Button){vm.open("create")}
                    .testTag("contacts-create").semantics{contentDescription="创建新角色"},contentAlignment=Alignment.Center) {
                    Row(Modifier.background(SelectedBackground,shape).padding(horizontal=14.dp,vertical=8.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        ControlIcon("plus",GreenText,16.dp)
                        Text("新建",style=MaterialTheme.typography.labelLarge,color=Ink)
                    }
                }
            }
            if(vm.tab==0)Box{
                val darkMenu=Paper.luminance()<.4f
                val iconTint=if(darkMenu) Ink else Color(0xFF4A3E33)
                SoftIconButton(onClick={menu=true},modifier=Modifier.size(UiSpace.action).testTag("add-menu").semantics{contentDescription="添加角色"}){
                    Box(Modifier.size(36.dp).clip(androidx.compose.foundation.shape.CircleShape).background(SelectedBackground),contentAlignment=Alignment.Center){
                        ControlIcon("plus",iconTint,17.dp)
                    }
                }
                if(menu) AddRoleSheet(
                    close={menu=false},
                    search={menu=false;vm.startSearch()},
                    create={menu=false;vm.open("create")}
                )
            }
        }
        Box(Modifier.weight(1f).background(Paper)){SoftPage(vm.tab){tab->when(tab){
            0->LazyColumn(Modifier.fillMaxSize().testTag("chat-list")){
                item{SectionLabel("最近对话",Modifier.padding(horizontal=UiSpace.page,vertical=8.dp))}
                if(vm.friends.isEmpty())item{EmptyRoles("roles-empty-chat"){vm.open("create")}}
                items(vm.friends,key={it.id}){friend->val message=vm.messages.lastOrNull{it.friendId==friend.id&&!it.deleted};FriendRow(friend,message?.searchText?:"开始聊天",message?.let{time.format(Date(it.created))}.orEmpty(),!removing,{askDelete(friend)},unread=vm.unreadCounts[friend.id] ?: 0,typing=vm.isReplying(friend.id)){vm.open("chat",friend.id)}}
            }
            1->LazyColumn(Modifier.fillMaxSize().background(Chrome).testTag("contacts-list"),
                contentPadding=PaddingValues(start=UiSpace.page,end=UiSpace.page,bottom=16.dp)){
                item{SectionLabel("全部角色 · ${vm.friends.size} 位",Modifier.padding(vertical=10.dp))}
                items(vm.friends.size,key={vm.friends[it].id}){index->
                    val friend=vm.friends[index]
                    val top=if(index==0)18.dp else 0.dp
                    val bottom=if(index==vm.friends.lastIndex)18.dp else 0.dp
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(top,top,bottom,bottom)).background(Paper)){
                        FriendRow(friend,friend.bio,"",!removing,{askDelete(friend)}){vm.open("detail",friend.id)}
                    }
                }
                if(vm.friends.isEmpty()) item { EmptyRoles("roles-empty-contacts"){ vm.open("create") } }
            }
            2->SettingsDirectory(vm)
            3->Profile(vm)
        }}}
        HorizontalDivider(color=Line,thickness=.5.dp)
        NavigationBar(containerColor=Chrome,tonalElevation=0.dp,windowInsets=WindowInsets(0,0,0,0)){labels.forEachIndexed{index,label->
            NavigationBarItem(selected=index==vm.tab,onClick={vm.tab=index},icon={
                Box {
                    NavigationIcon(index,index==vm.tab)
                    if (index == 0) UnreadBadge(vm.totalUnreadCount,true,Modifier.align(Alignment.TopEnd).offset(8.dp,(-4).dp).testTag("tab-unread-0"))
                }
            },label={Text(label,style=MaterialTheme.typography.labelMedium,maxLines=1)},modifier=Modifier.testTag("tab-$index"),colors=NavigationBarItemDefaults.colors(selectedIconColor=GreenText,selectedTextColor=GreenText,indicatorColor=SelectedBackground,unselectedIconColor=Muted,unselectedTextColor=Muted))
        }}
    }
}
@Composable private fun UnreadBadge(count: Int, tab: Boolean, modifier: Modifier) {
    if (count <= 0) return
    val size = if (tab) 17.dp else 19.dp
    val shape = RoundedCornerShape(50)
    val color = if (Paper.luminance() < .5f) Color(0xFFD9695B) else Color(0xFFC85245)
    Box(modifier.heightIn(min=size).widthIn(min=size).background(color,shape)
        .border(1.5.dp,if(tab) Chrome else Paper,shape)
        .semantics { contentDescription = "${count}条未读消息" }
        .padding(horizontal=3.dp), contentAlignment=Alignment.Center) {
        Text(if(count >= 100) "99+" else count.toString(),color=Color(0xFFFFFDF9),
            fontSize=if(tab) 10.sp else 11.sp,lineHeight=if(tab) 12.sp else 14.sp,fontWeight=FontWeight.SemiBold)
    }
}

@Composable private fun EmptyRoles(tag:String,onCreate:()->Unit){
    Column(Modifier.fillMaxWidth().padding(horizontal=28.dp,vertical=40.dp).testTag(tag),verticalArrangement=Arrangement.spacedBy(14.dp)){
        Text("从认识一个人开始",style=MaterialTheme.typography.titleLarge)
        Text("创建属于你的角色，聊天、记忆和关系会在这里慢慢留下。",style=MaterialTheme.typography.bodyMedium,color=Muted)
        PrimaryAction("创建角色",onClick=onCreate)
    }
}
@Composable private fun FriendRow(friend:Friend,subtitle:String,meta:String,deleteEnabled:Boolean,onDelete:()->Unit,subtitleLines:Int=1,typing:Boolean=false,unread:Int=0,onClick:()->Unit){
    var actions by remember(friend.id){mutableStateOf(false)}
    val more = "${friend.name}的更多操作（Shift+F10）"
    val openMenu: (() -> Unit)? = if (deleteEnabled) ({ actions = true }) else null
    Row(Modifier.fillMaxWidth().testTag("friend-row-${friend.id}")
        .onPreviewKeyEvent { event ->
            val native = event.nativeKeyEvent
            val menuKey = native.keyCode == android.view.KeyEvent.KEYCODE_MENU ||
                (native.keyCode == android.view.KeyEvent.KEYCODE_F10 && native.isShiftPressed)
            if (menuKey && openMenu != null) {
                if (native.action == android.view.KeyEvent.ACTION_UP && !native.isCanceled) openMenu()
                true
            } else false
        }.combinedClickable(onLongClickLabel=more,onLongClick=openMenu,onClick=onClick)
        .padding(horizontal=UiSpace.page,vertical=16.dp),verticalAlignment=Alignment.CenterVertically){
        Box {
            Avatar(friend,52)
            UnreadBadge(unread,false,Modifier.align(Alignment.TopEnd).offset(5.dp,(-4).dp).testTag("unread-badge-${friend.id}"))
        }
        Spacer(Modifier.width(14.dp));Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.weight(1f)) {
                    if (typing) TypingLabel(Modifier.testTag("replying-label")) else Text(friend.name,style=MaterialTheme.typography.titleSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                if(meta.isNotEmpty())Text(meta,style=MaterialTheme.typography.labelSmall,color=Muted)
            }
            Text(subtitle,style=MaterialTheme.typography.bodyMedium,color=if(unread>0) Ink.copy(alpha=.88f) else Muted,maxLines=subtitleLines,overflow=TextOverflow.Ellipsis)
        }
        Box{
            // The zero-width anchor keeps the menu aligned to the end of this particular row.
            DropdownMenu(actions,{actions=false}){DropdownMenuItem(text={Text("删除角色",color=MaterialTheme.colorScheme.error)},onClick={actions=false;onDelete()},modifier=Modifier.testTag("role-delete-${friend.id}"))}
        }
    };HorizontalDivider(Modifier.padding(start=86.dp,end=UiSpace.page),color=Line,thickness=.5.dp)
}
@Composable private fun Detail(vm:AppState){
    val friend=vm.friends.find{it.id==vm.activeId}?:return
    Column(Modifier.fillMaxSize().background(Chrome)){
        Header("角色资料",{vm.back()})
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(UiSpace.page),verticalArrangement=Arrangement.spacedBy(20.dp)){
            var showAvatarPicker by rememberSaveable(friend.id) { mutableStateOf(false) }
            val hasAvatar=vm.roleAvatars[friend.id]!=null
            val context=androidx.compose.ui.platform.LocalContext.current
            val pickAvatar=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()){uri->
                if(uri==null)return@rememberLauncherForActivityResult
                val bytes=context.contentResolver.openInputStream(uri)?.use{it.readBytes()}
                if(bytes==null||bytes.isEmpty()){return@rememberLauncherForActivityResult}
                val mime=context.contentResolver.getType(uri)?:"image/jpeg"
                vm.setRoleAvatar(friend.id,mime,bytes)
            }
            if (showAvatarPicker) AvatarPickerSheet(
                hasAvatar = hasAvatar, onDismiss = { showAvatarPicker = false },
                onPreset = { vm.setRoleAvatar(friend.id, "image/webp", it) },
                onAlbum = { pickAvatar.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onReset = { vm.clearRoleAvatar(friend.id) }
            )
            val card=vm.roleCards[friend.id]?:RoleCard()
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(UiSpace.radius)).background(Paper).border(.5.dp,Line,RoundedCornerShape(UiSpace.radius)).padding(18.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
                    // 点头像本身就能换头像，旁边不再放绿色文字链接。
                    Box(Modifier.clickable(role=androidx.compose.ui.semantics.Role.Button,enabled=!vm.busy){showAvatarPicker=true}.testTag("role-avatar").semantics{contentDescription=if(hasAvatar)"更换头像"else"给她选张头像"}){Avatar(friend,60)}
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                        Text(friend.name,style=MaterialTheme.typography.titleLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
                        if(card.identity.isNotBlank())Text(card.identity,style=MaterialTheme.typography.bodySmall,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    Box(Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainer).clickable(role=androidx.compose.ui.semantics.Role.Button,enabled=!vm.busy){vm.open("role-card",friend.id)}.testTag("role-card-edit").padding(horizontal=14.dp,vertical=8.dp)){
                        Text("编辑名片",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                    }
                }
                HorizontalDivider(color=Line,thickness=.5.dp)
                val bioText=if(card.summary.isNotBlank())card.summary else friend.bio
                var bioExpanded by rememberSaveable(friend.id,bioText) { mutableStateOf(false) }
                var bioOverflow by remember(friend.id,bioText) { mutableStateOf(false) }
                @Composable fun bioBody(){
                    if(bioText.isBlank())return
                    Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                        if(bioExpanded||bioOverflow)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            Spacer(Modifier.weight(1f))
                            SoftTextButton({bioExpanded=!bioExpanded},
                                Modifier.testTag("role-bio-expand")){Text(if(bioExpanded)"收起 ︿"else"展开 ﹀")}
                        }
                        Text(bioText,Modifier.fillMaxWidth().testTag("role-bio").animateContentSize(),
                            style=MaterialTheme.typography.bodyLarge,
                            maxLines=if(bioExpanded)Int.MAX_VALUE else 3,
                            overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            onTextLayout={if(!bioExpanded)bioOverflow=it.hasVisualOverflow})
                    }
                }
                if(card.isEmpty){
                    bioBody()
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal=14.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        Text("还没整理名片，不发给 AI、只给自己看",Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=Muted)
                        Box(Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary).clickable(role=androidx.compose.ui.semantics.Role.Button,enabled=!vm.busy){vm.open("role-card",friend.id)}.testTag("role-card-organize").padding(horizontal=14.dp,vertical=8.dp)){
                            Text("整理成名片",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }else{
                    bioBody()
                    if(card.tags.isNotEmpty())FlowRow(Modifier.fillMaxWidth().testTag("role-card-tags"),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        card.tags.forEach{tag->
                            Text(tag,Modifier.clip(RoundedCornerShape(50)).background(Accent).padding(horizontal=12.dp,vertical=6.dp),
                                style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSecondaryContainer,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            DirectoryGroup {
                DirectoryRow("edit","编辑角色设定","名字、角色设定与自定义提示词","role-prompts-open",chevron=true){vm.open("role-prompts",friend.id)}
                DirectoryDivider()
                DirectoryRow("chat","聊天设置","允许发语音与绑定音色","role-voice-open",chevron=true){vm.open("role-voice",friend.id)}
                DirectoryDivider()
                DirectoryRow("heart","内心世界","心情日记与跨日学习","role-inner-world-open",chevron=true){vm.open("role-relationship",friend.id)}
                DirectoryDivider()
                DirectoryRow("nodes","记忆与向量","回忆列表、记忆星图与本地向量库","role-memory-open",chevron=true){vm.open("processing-role",friend.id)}
                DirectoryDivider()
                DirectoryRow("memory","纪念册","你和${friend.name}的陪伴点滴","role-keepsake-open",chevron=true){vm.open("role-keepsake",friend.id)}
            }
            PrimaryAction("发消息",modifier=Modifier.fillMaxWidth()){vm.open("chat",friend.id)}
        }
    }
}
@Composable private fun Create(vm:AppState){
    var name by rememberSaveable{mutableStateOf("")};var bio by rememberSaveable{mutableStateOf("")};var prompt by rememberSaveable{mutableStateOf("")};var expression by rememberSaveable{mutableStateOf("")};var opening by rememberSaveable{mutableStateOf("")}
    val creationId=rememberSaveable{java.util.UUID.randomUUID().toString()}
    val saved=vm.savedCreationId==creationId
    fun leave(){if(!vm.busy&&vm.savedCreationId!=creationId)vm.back()}
    BackHandler{leave()}
    Column(Modifier.fillMaxSize().background(Chrome)){
        AppTopBar("创建角色",{leave()},enabled=!vm.busy&&!saved)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(UiSpace.page),verticalArrangement=Arrangement.spacedBy(UiSpace.group)){
            Row(Modifier.fillMaxWidth().testTag("creation-preview").background(Paper,backupPanel).padding(18.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
                val title=name.trim()
                Box(Modifier.size(54.dp).background(SelectedBackground,androidx.compose.foundation.shape.CircleShape),contentAlignment=Alignment.Center){
                    Text(if(title.isEmpty())"她" else String(Character.toChars(title.codePointBefore(title.length))),style=MaterialTheme.typography.headlineSmall,color=GreenText)
                }
                Column{
                    Text(title.ifEmpty{"她的名字"},fontFamily=androidx.compose.ui.text.font.FontFamily.Serif,style=MaterialTheme.typography.headlineSmall)
                    Text(bio.ifBlank{"写下她的故事"},maxLines=2,overflow=TextOverflow.Ellipsis,color=Muted,style=MaterialTheme.typography.bodySmall)
                }
            }
            SheetPanel {
                AppField(name,{name=creationText(it,30)},"她的名字（必填）","friend-name",singleLine=true,enabled=!vm.busy&&!saved)
                AppField(bio,{bio=creationText(it,8000)},"角色设定（必填）","friend-bio",minLines=3,enabled=!vm.busy&&!saved)
            }
            CreationSection("说话方式",expression){AppField(expression,{expression=creationText(it,8000)},"说话方式（可选）","friend-expression",minLines=2,enabled=!vm.busy&&!saved)}
            CreationSection("初见开场白",opening){AppField(opening,{opening=creationText(it,8000)},"开场白（可选）","friend-opening",minLines=2,enabled=!vm.busy&&!saved)}
            CreationSection("自定义提示词",prompt){AppField(prompt,{prompt=creationText(it,4000)},"自定义提示词（可选）","friend-prompt",minLines=3,enabled=!vm.busy&&!saved)}
            PrimaryAction(if(saved)"打开已创建的角色"else"创建角色",enabled=!vm.busy,modifier=Modifier.align(Alignment.End).testTag("create-friend")){vm.createCompanion(name,bio,expression,opening,prompt,creationId=creationId)}
        }
    }
}

@Composable private fun CreationSection(title:String,summary:String,field:@Composable ()->Unit){
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(Paper,backupPanel)){
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp).clickable{expanded=!expanded}.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
            Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
            // 未展开时把当前值放在行尾，和批准稿的「随意自然 / 选填」同一位置。
            Text(summary.lineSequence().firstOrNull().orEmpty().ifBlank{"选填"},
                Modifier.widthIn(max=140.dp).padding(end=8.dp),maxLines=1,overflow=TextOverflow.Ellipsis,color=Muted,style=MaterialTheme.typography.bodyMedium)
            ControlIcon(if(expanded)"up" else "chevron",Muted,18.dp)
        }
        androidx.compose.animation.AnimatedVisibility(expanded){Box(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp)){field()}}
    }
}
