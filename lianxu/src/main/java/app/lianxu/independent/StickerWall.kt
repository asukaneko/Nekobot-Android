package app.lianxu.independent

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.core.content.edit
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.*

@Composable internal fun StickerFace(color:Color){
    Canvas(Modifier.size(22.dp)){
        val pen=1.8.dp.toPx()
        drawCircle(color, size.minDimension/2-pen,style=Stroke(pen))
        for(x in listOf(.35f,.65f))drawCircle(color,pen*.7f,androidx.compose.ui.geometry.Offset(size.width*x,size.height*.39f))
        drawArc(color,22f,136f,false,androidx.compose.ui.geometry.Offset(size.width*.26f,size.height*.38f),androidx.compose.ui.geometry.Size(size.width*.48f,size.height*.34f),style=Stroke(pen))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun StickerGrid(store:Store,items:List<StickerEntry>,manager:Boolean,organize:Boolean,selected:Set<String>,
    modifier:Modifier,first:()->Unit,tap:(StickerEntry)->Unit,hold:(StickerEntry)->Unit) {
    val shape=RoundedCornerShape(12.dp);val line=Line;val accent=GreenText
    LazyVerticalGrid(GridCells.Fixed(4),modifier.testTag(if(manager)"sticker-wall" else "sticker-tray"),
        contentPadding=PaddingValues(12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        item(key="add"){
            Column(Modifier.fillMaxWidth().clickable(enabled=!organize,onClick=first).testTag(if(manager)"sticker-import" else "sticker-manage"),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
                Box(Modifier.fillMaxWidth().aspectRatio(1f).drawBehind{drawRoundRect(line,cornerRadius=CornerRadius(12.dp.toPx()),style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(8f,6f))))}
                    .clip(shape),contentAlignment=Alignment.Center){
                    Text(if(manager)"＋" else "▦",fontSize=25.sp,color=Muted)
                }
                Text(if(manager)"添加" else "管理",Modifier.fillMaxWidth().padding(horizontal=2.dp),color=Muted,fontSize=11.sp,lineHeight=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center)
            }
        }
        items(items,key={it.id}){e->
            val checked=e.id in selected
            val caption=e.label.trim()
            Column(Modifier.fillMaxWidth().combinedClickable(onClick={tap(e)},onLongClick={hold(e)}).testTag("sticker-"+e.id),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .then(if(checked)Modifier.border(2.dp,accent,shape)else Modifier)){
                    StickerArt(store,e.hash,e.label.ifBlank{"未标注表情"},Modifier.fillMaxSize().padding(4.dp))
                    if(!organize && e.label.isBlank())Box(Modifier.align(Alignment.TopStart).padding(6.dp).size(5.dp).background(Color(0xffc2824b),CircleShape))
                    if(e.info.frames>1)Text("GIF",Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color.Black.copy(alpha=.60f),RoundedCornerShape(4.dp)).padding(horizontal=3.dp),color=Color.White,fontSize=9.sp,lineHeight=12.sp)
                    if(organize)Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(19.dp).background(if(checked)accent else Color.Black.copy(alpha=.24f),CircleShape).border(1.dp,Color.White,CircleShape),contentAlignment=Alignment.Center){if(checked)Text("✓",color=Color.White,fontSize=13.sp)}
                }
                Text(if(caption.isEmpty())"未标注" else caption,Modifier.fillMaxWidth().padding(horizontal=2.dp),color=if(caption.isEmpty())Muted.copy(alpha=0.58f) else Muted,fontSize=11.sp,lineHeight=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center)
            }
        }
    }
}

@Composable internal fun StickerEditor(store:Store,e:StickerEntry,editable:Boolean,close:()->Unit,changed:()->Unit={}) {
    var label by remember(e.id){mutableStateOf(e.label)};val scope=rememberCoroutineScope()
    var error by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)}
    fun finish(action:()->Unit){if(busy)return;busy=true;scope.launch{try{withContext(Dispatchers.IO){action()};changed();close()}catch(ex:Exception){error=ex.localizedMessage.orEmpty()}finally{busy=false}}}
    Dialog(onDismissRequest=close){
        Surface(shape=RoundedCornerShape(20.dp),color=Paper,modifier=Modifier.fillMaxWidth().testTag("sticker-editor")){
            Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                StickerArt(store,e.hash,label.ifBlank{"未标注表情"},Modifier.align(Alignment.CenterHorizontally).size(156.dp).clip(RoundedCornerShape(18.dp)),512)
                if(editable){
                    OutlinedTextField(label,{label=it.take(240)},shape=RoundedCornerShape(12.dp),placeholder={Text("输入简短画面说明（留空则仅自己可发）")},modifier=Modifier.fillMaxWidth().testTag("sticker-label"),maxLines=3)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        SoftTextButton({finish{Stickers.remove(store,setOf(e.id))}},enabled=!busy){Text("移出表情库",color=MaterialTheme.colorScheme.error)}
                        SoftButton({finish{check(Stickers.update(store.writableDatabase,e,label)){"表情已更新，请重新打开"}}},enabled=!busy){Text("保存")}
                    }
                }else Text(e.label.ifBlank{"未补标签"},color=Muted)
                if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable internal fun ChatExpressionTray(
    vm:AppState,role:String,items:List<StickerEntry>,height:androidx.compose.ui.unit.Dp,
    draftEmpty:Boolean,onInsertEmoji:(String)->Unit,onBackspace:()->Unit,tap:(StickerEntry)->Unit,
) {
    val store=vm.processing.store
    val context=LocalContext.current
    val prefs=remember(context){context.getSharedPreferences("chat-emoji-tray",android.content.Context.MODE_PRIVATE)}
    val initialTab=remember(prefs){prefs.getString("tab","stickers").takeIf{it=="emoji"||it=="stickers"}?:"stickers"}
    val pagerState=rememberPagerState(initialPage=if(initialTab=="emoji")0 else 1){2}
    val scope=rememberCoroutineScope()
    val tab=if(pagerState.currentPage==0)"emoji" else "stickers"
    LaunchedEffect(pagerState.settledPage){
        prefs.edit{putString("tab",if(pagerState.settledPage==0)"emoji" else "stickers")}
    }
    var category by rememberSaveable{ mutableStateOf("全部") }
    var preview by remember { mutableStateOf<StickerEntry?>(null) }
    fun selectTab(next:String){
        scope.launch{pagerState.animateScrollToPage(if(next=="emoji")0 else 1)}
    }
    val dark=Paper.luminance()<.5f
    val selectedBg=if(dark)Color(0xFF2B3A30) else Color(0xFFE7F0E8)
    val selectedFg=if(dark)Color(0xFF9ED0AC) else Color(0xFF3F6B4E)
    // 旧保存态里的「常用」等已下线分类自动回落到「全部」。
    val activeCategory=EmojiCategories.firstOrNull{it.first==category}?.first?:"全部"
    val shownEmojis=EmojiCategories.firstOrNull{it.first==activeCategory}?.second?:EmojiAll
    val gridState=rememberLazyGridState()
    LaunchedEffect(activeCategory){gridState.scrollToItem(0)}
    Column(Modifier.fillMaxWidth().height(height).background(Paper).testTag("chat-expression-tray")) {
        HorizontalPager(state=pagerState,modifier=Modifier.fillMaxWidth().weight(1f)){page->
            if(page==0){
                Column(Modifier.fillMaxWidth().fillMaxSize().background(Paper).testTag("emoji-tray")) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=10.dp,vertical=6.dp),
                        horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
                        EmojiCategories.forEach{(name,_)->
                            val selected=activeCategory==name
                            Box(Modifier.clip(RoundedCornerShape(50)).background(if(selected)selectedBg else Color.Transparent)
                                .selectable(selected,role=Role.Tab){category=name}
                                .testTag("emoji-category-$name").heightIn(min=30.dp).padding(horizontal=10.dp,vertical=5.dp),contentAlignment=Alignment.Center){
                                Text(name,color=if(selected)selectedFg else Muted,style=MaterialTheme.typography.labelSmall,maxLines=1)
                            }
                        }
                    }
                    LazyVerticalGrid(GridCells.Fixed(7),Modifier.fillMaxWidth().weight(1f).testTag("emoji-grid"),state=gridState,
                        contentPadding=PaddingValues(horizontal=8.dp,vertical=2.dp),
                        horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                        items(shownEmojis,key={it}){emoji->
                            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                                .clickable(role=Role.Button){onInsertEmoji(emoji)}.testTag("emoji-cell-$emoji").semantics{contentDescription="表情 $emoji"},contentAlignment=Alignment.Center){
                                Text(emoji,fontSize=24.sp,lineHeight=28.sp,textAlign=TextAlign.Center,color=Ink,maxLines=1)
                            }
                        }
                    }
                }
            }else{
                StickerGrid(store,items,false,false,emptySet(),Modifier.fillMaxWidth().fillMaxSize().background(Paper),
                    {vm.open("toolbox-stickers",role)},tap,{preview=it})
            }
        }
        HorizontalDivider(color=Line,thickness=.5.dp)
        Row(Modifier.fillMaxWidth().height(44.dp).background(Paper).padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically) {
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                TrayTabChip("😊 Emoji",tab=="emoji","tray-tab-emoji",selectedBg,selectedFg){selectTab("emoji")}
                TrayTabChip("🖼️ 表情包",tab=="stickers","tray-tab-stickers",selectedBg,selectedFg){selectTab("stickers")}
            }
            Spacer(Modifier.weight(1f))
            if(tab=="emoji"){
                val enabled=!draftEmpty
                Box(Modifier.heightIn(min=36.dp).clip(RoundedCornerShape(50)).clickable(enabled=enabled,role=Role.Button,onClick=onBackspace)
                    .testTag("emoji-backspace").semantics{
                        contentDescription="退格"
                        stateDescription=if(enabled)"删除前一个字符" else "草稿为空，无需退格"
                    },contentAlignment=Alignment.Center){
                    Text("⌫ 退格",color=if(enabled)Muted else Muted.copy(alpha=.35f),style=MaterialTheme.typography.labelMedium,maxLines=1,
                        modifier=Modifier.padding(horizontal=10.dp,vertical=6.dp))
                }
            } else {
                Text("轻点发送 · 长按预览",color=Muted.copy(alpha=.78f),style=MaterialTheme.typography.labelSmall,maxLines=1)
            }
        }
    }
    preview?.let{StickerEditor(store,it,false,{preview=null})}
}

@Composable private fun TrayTabChip(label:String,selected:Boolean,tag:String,selectedBg:Color,selectedFg:Color,onClick:()->Unit) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(if(selected)selectedBg else Color.Transparent)
        .selectable(selected,role=Role.Tab,onClick=onClick).testTag(tag)
        .heightIn(min=32.dp).padding(horizontal=10.dp,vertical=6.dp),contentAlignment=Alignment.Center){
        Text(label,color=if(selected)selectedFg else Muted,style=MaterialTheme.typography.labelMedium,maxLines=1)
    }
}

internal val EmojiCuratedCommon=listOf(
    "😊","😂","🤭","😌","😴","🥺","😭","😳","🤔","😅","😉","🙂",
    "😋","🤗","😢","😍","😘","😄","😃","😆","🥰","😎","🙈","🙏"
)
private val EmojiNamedCategories=listOf(
    "情绪" to listOf(
        "😊","😂","🤭","😌","😴","🥺","😭","😳","🤔","😅","😉","🙂","😋","🤗","😢","😍","😘","😄","😃","😆","🥰","😎",
        "😤","😡","😱","😨","🥳","😔","😞","😶","🙃","😇","🤩","😬","🫠","🥹","😑","🫡","🤯","😮‍💨","🥲","😪",
        "😀","😁","😏","😒","😓","😕","😖","😗","😙","😚","😛","😜","😝","😟","😠","😣","😥","😦","😧","😩","😫","😮",
        "😯","😰","😲","😵","😷","🙁","🙄","😈","🤐","😐","🤑","🤒","🤓","🤕","🤖","🤠","🤡","🤢","🤣","🤤","🤥","🤦",
        "🤧","🤨","🤪","🤫","🤮","🥴","🥵","🥶"
    ),
    "亲密" to listOf(
        "❤️","❤️‍🔥","💕","💞","💓","💗","💖","💘","💝","💟","😘","🥰","😍","🤗","🫶","🫶🏻","🤝","👨‍👩‍👧",
        "👩‍❤️‍👨","💑","👩‍❤️‍💋‍👨","😚","😙","🤍","💌","🌹","💐","🧸","🎁",
        "💏","💋","💄","👠","👜","💃","🕺","👫","👬","👭","👪","👶","👼","🤰","🤱","💒","💍","💎","🌷","🎂","🎀","🎈",
        "🎉","🥂","🍫","🍬","🍭","🍓","🍒","🍑","🍯","🍩","🍰","🕯️","🛏️"
    ),
    "日常" to listOf(
        "☀️","🌙","🌟","✨","🌧️","☁️","🌈","🍵","☕","🍰","🍜","🍚","🥗","🍎","🌱","🌿","🌷","📖","✏️","📝",
        "🎧","🎵","🏠","🛏️","🚿","🧹","🧺","🕯️","🪴",
        "🌤️","🌥️","⛅","🌦️","🌩️","⛈️","❄️","☃️","⛄","🌊","🍃","🍂","🍁","🌸","🌼","🌻","🌺","🌵","🌲","🌳","🌴","🌾",
        "🌽","🥕","🥔","🍞","🧀","🥚","🥛","🍲","🍛","🍝","🍣","🍱","🍔","🍟","🍕","🥪","🥙","🌮","🌯","🥘","🍳","🥞",
        "🍩","🍪","🍫","🍬","🍭","🍮","🍯","🍼","🥤","🍺","🍻","🍷","📚","🛒","🚲","🚌","🚇","🚗","⏰","🔔","🔑","💡",
        "🛁","🚽"
    ),
    "手势" to listOf(
        "👍","👎","👌","✌️","🤞","🤟","🤘","👏","🙌","🤝","🙏","👋","🫡","🫰","🫶","🫶🏻","💪","👊","✊",
        "🤛","🤜","👈","👉","👆","👇","☝️","✋","🤚","🖐️","🖖",
        "🤲","✍️","💅","👂","👃","👀","👁️","👅","👄","🧠","👣","👤","👥","🗣️","🙋","🙅","🙆","🙇","💁","🙍","🙎",
        "🤷","🤦","👐","🤙"
    ),
    "萌宠" to listOf(
        "🐶","🐱","🐭","🐹","🐰","🦊","🐻","🐼","🐨","🐯","🦁","🐮","🐷","🐸","🐵","🐔","🐧","🐦","🐤","🐣","🐥","🦆",
        "🦅","🦉","🦇","🐺","🐗","🐴","🦄","🐝","🐛","🦋","🐌","🐞","🐜","🦗","🕷️","🕸️","🦂","🐢","🐍","🦎","🦖","🦕",
        "🐙","🦑","🦐","🦀","🐡","🐠","🐟","🐬","🐳","🐋","🦈","🐊","🐅","🐆","🦓","🦍","🐘","🦏","🐪","🐫","🦒","🐃",
        "🐂","🐄","🐎","🐖","🐏","🐑","🐐","🦌","🐕","🐩","🐈","🐓","🦃","🕊️","🐇","🐁","🐀","🐿️","🐾","🐉","🐲"
    ),
    "美食" to listOf(
        "🍏","🍎","🍐","🍊","🍋","🍌","🍉","🍇","🍓","🍈","🍒","🍑","🥭","🍍","🥥","🥝","🍅","🍆","🥑","🥦","🥒","🌶️",
        "🌽","🥕","🥔","🍠","🥐","🍞","🥖","🥨","🧀","🥚","🍳","🥞","🥓","🥩","🍗","🍖","🌭","🍔","🍟","🍕","🥪","🌮",
        "🌯","🥙","🍜","🍝","🍲","🍛","🍣","🍱","🥟","🍤","🍙","🍚","🍘","🍥","🥠","🥡","🥢","🥫","🍦","🍧","🍨","🍩",
        "🍪","🎂","🍰","🍮","🍯","🍼","🥛","☕","🍵","🍶","🍺","🍻","🥂","🍷","🥃","🍸","🍹","🍾","🥤","🥄","🥣","🍽️",
        "🍴"
    ),
    "符号" to listOf(
        "⭐","🌟","✨","⚡","🔥","💥","💫","💦","💨","💤","💬","💭","💯","✅","❌","❎","➕","➖","➗","✖️","➡️","⬅️",
        "⬆️","⬇️","↗️","↘️","↙️","↖️","↩️","↪️","⤴️","⤵️","🔄","🔁","🔀","🔂","▶️","⏩","⏪","⏫","⏬","⏭️","⏮️","⏯️",
        "🔼","🔽","⏸️","⏹️","⏺️","⏰","⏱️","⏲️","🔔","🔕","📢","📣","♠️","♥️","♦️","♣️","🃏","🎲","🎯","🎳","🎮","🎰",
        "⚽","🏀","🏈","⚾","🎾","🏐","🏉","🎱","🏓","🏸","🥅","🏆","🥇","🥈","🥉","🏅","🎖️","🎗️","🎫","🎟️","🎪","🎭",
        "🎨","🎬","🎤","🎼","🎹","🥁","🎷","🎺","🎸","🎻","📱","💻","⌚","📷","📹","🎥","📺","📻","🔋","🔌","💡","🔦",
        "💰","💳","💎","⚖️","🔧","🔨","⚒️","🛠️","⚙️","🔬","🔭","🔮","🔍","🔎","🔒","🔓","🔐","🔑","🗝️","🛡️","🏹","⛏️",
        "🗡️","⚔️","📌","📍","📎","🖇️","📏","📐","✂️","🗑️","📁","📂","📅","📆","📈","📉","📊","📋","🗒️","🗓️","📇"
    )
)
internal val EmojiAll: List<String> = (EmojiCuratedCommon+EmojiNamedCategories.flatMap{it.second}).distinct()
internal val EmojiCategories: List<Pair<String,List<String>>> = listOf("全部" to EmojiAll)+EmojiNamedCategories

@Composable internal fun StickerLibrary(vm:AppState){
    val store=vm.processing.store;val resolver=LocalContext.current.contentResolver
    val scope=rememberCoroutineScope();var revision by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf(emptyList<StickerEntry>()) }
    var organize by remember { mutableStateOf(false) };var selected by remember { mutableStateOf(emptySet<String>()) }
    var editor by remember{mutableStateOf<StickerEntry?>(null)}
    var confirm by remember{mutableStateOf<List<StickerEntry>?>(null)}
    var options by remember{mutableStateOf(emptyList<Pair<ModelPurpose,String>>())};var purpose by remember{mutableStateOf(ModelPurpose.AUX_VISION)}
    var count by remember{mutableIntStateOf(0)};var total by remember{mutableIntStateOf(0)}
    var job by remember{mutableStateOf<Job?>(null)};var info by remember{mutableStateOf("")}
    var importing by remember{mutableStateOf(false)}
    val lifecycle=LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    LaunchedEffect(lifecycle.value){if(!lifecycle.value.isAtLeast(Lifecycle.State.STARTED))job?.cancel()}
    LaunchedEffect(store,revision){rows=withContext(Dispatchers.IO){Stickers.list(store.readableDatabase)}}
    val missing=rows.filter{it.label.isBlank()}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        if(uris.isNotEmpty())scope.launch{
            importing=true;var added=0;var duplicate=0;var errors=0;var reason=""
            try{
                for(uri in uris){
                    currentCoroutineContext().ensureActive()
                    try{val ok=withContext(Dispatchers.IO){resolver.openInputStream(uri)?.use{Stickers.add(store,it)}?:error("无法读取文件")}
                        if(ok)added++ else duplicate++}
                    catch(e:CancellationException){throw e}catch(e:Exception){errors++;reason=e.localizedMessage.orEmpty()}
                }
                info="已添加 $added 张"+(if(duplicate>0)"，重复 $duplicate 张" else "")+(if(errors>0)"，失败 $errors 张：$reason" else "")
            }finally{importing=false;revision++}
        }
    }
    var pendingRemoval by remember { mutableStateOf<Set<String>?>(null) }
    var batchBusy by remember { mutableStateOf(false) }
    fun toggle(e:StickerEntry){
        if(!batchBusy && pendingRemoval==null)selected=if(e.id in selected)selected-e.id else selected+e.id
    }
    fun batch(ids:Set<String>,remove:Boolean){
        if(batchBusy || ids.isEmpty())return
        batchBusy=true
        scope.launch {
            try{
                withContext(Dispatchers.IO){if(remove)Stickers.remove(store,ids) else Stickers.move(store.writableDatabase,ids)}
                organize=false;selected=emptySet();revision++
            }catch(e:CancellationException){throw e}
            catch(e:Exception){info=e.localizedMessage.orEmpty()}
            finally{batchBusy=false}
        }
    }
    pendingRemoval?.let { ids ->
        AlertDialog(onDismissRequest={pendingRemoval=null},containerColor=Paper,
            title={Text("移出所选的 ${ids.size} 张表情？")},text={Text("历史聊天中已发送的表情会完整保留。")},
            dismissButton={SoftTextButton({pendingRemoval=null}){Text("先留着")}},
            confirmButton={SoftTextButton({if(pendingRemoval===ids){pendingRemoval=null;batch(ids,true)}}){Text("移出收藏",color=MaterialTheme.colorScheme.error)}})
    }
    Column(Modifier.fillMaxSize().background(Paper)){
        Row(Modifier.fillMaxWidth().background(Chrome).heightIn(min=56.dp).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically){
            SoftIconButton({vm.back()},Modifier.testTag("back").semantics{contentDescription="返回"}){ControlIcon("back",Ink)}
            Text("添加的表情",style=MaterialTheme.typography.titleMedium)
            Text(rows.size.toString(),Modifier.padding(start=8.dp),color=Muted,style=MaterialTheme.typography.labelMedium)
            Spacer(Modifier.weight(1f))
            SoftTextButton({organize=!organize;selected=emptySet()},enabled=job==null&&!importing&&!batchBusy){Text(if(organize)"完成" else "整理",color=GreenText)}
        }
        if(!organize && (missing.isNotEmpty()||job!=null)){
            Column(Modifier.fillMaxWidth().padding(start=12.dp,end=12.dp,top=10.dp).background(Chrome,RoundedCornerShape(12.dp)).border(.5.dp,Line,RoundedCornerShape(12.dp)).padding(horizontal=10.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                    Text(if(job!=null)"已完成 $count / $total" else "${missing.size} 张未补标签",color=Muted,fontSize=13.sp)
                    if(job!=null)SoftTextButton({job?.cancel()}){Text("停止")}else SoftTextButton({
                        scope.launch{options=listOf(ModelPurpose.AUX_VISION,ModelPurpose.CHAT).mapNotNull{p->vm.modelAccess.credential(p)?.config?.takeUnless{it.stickerTextOnly}?.let{p to it.name}}
                            purpose=options.firstOrNull()?.first?:ModelPurpose.AUX_VISION;confirm=missing}
                    }){Text("一键补全")}
                }
                if(job!=null)LinearProgressIndicator(progress={count.toFloat()/total.coerceAtLeast(1)},modifier=Modifier.fillMaxWidth())
            }
        }
        if(importing || info.isNotBlank())Text(if(importing)"正在导入…" else info,Modifier.padding(horizontal=16.dp),color=Muted,fontSize=12.sp)
        StickerGrid(store,rows,true,organize,selected,Modifier.fillMaxWidth().weight(1f),
            {if(!importing)picker.launch(arrayOf("image/*"))},{if(organize)toggle(it)else editor=it},{if(organize)toggle(it)else editor=it})
        if(organize)Row(Modifier.fillMaxWidth().background(Chrome).padding(horizontal=12.dp,vertical=4.dp),horizontalArrangement=Arrangement.SpaceBetween){
            SoftTextButton({batch(selected,false)},enabled=selected.isNotEmpty()&&!batchBusy){Text("移到最前")}
            SoftTextButton({if(!batchBusy && pendingRemoval==null)pendingRemoval=selected.toSet()},enabled=selected.isNotEmpty()&&!batchBusy){Text("删除",color=if(selected.isEmpty())Muted else MaterialTheme.colorScheme.error)}
        }
    }
    editor?.let{StickerEditor(store,it,true,{editor=null},{revision++})}
    confirm?.let{targets->
        AlertDialog(onDismissRequest={confirm=null},title={Text("补全标签")},text={Column{
            Text("用所选视觉模型为 ${targets.size} 张缺标签表情自动生成简短说明？")
            if(options.isEmpty())Text("请先配置可看图的聊天模型或辅助视觉模型",color=Muted)
            options.forEach{(p,name)->Row(Modifier.fillMaxWidth().clickable{purpose=p},verticalAlignment=Alignment.CenterVertically){
                RadioButton(p==purpose,{purpose=p});Text(p.title+" · "+name)
            }}
        }},dismissButton={SoftTextButton({confirm=null}){Text("取消")}},confirmButton={SoftTextButton({
            confirm=null;total=targets.size;count=0;info=""
            job=scope.launch{try{val failed=fillStickerLabels(store,vm.modelAccess,vm.stickerClient,purpose,targets){done,_->count=done;revision++}
                if(failed>0)info="有 $failed 张未能生成说明，可重试或手动填写"}
                catch(e:CancellationException){throw e}catch(e:Exception){info=e.localizedMessage.orEmpty()}finally{job=null;revision++}}
        },enabled=options.isNotEmpty()){Text("开始补全")}})
    }
}
