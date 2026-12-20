package app.lianxu.independent

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

@Composable internal fun Profile(vm: AppState) {
    val avatarPicker=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri!=null) vm.setUserAvatar(uri)
    }
    var showAvatarPicker by rememberSaveable { mutableStateOf(false) }
    val pickAvatar = { showAvatarPicker = true }
    if (showAvatarPicker) AvatarPickerSheet(
        hasAvatar = vm.userAvatar != null, onDismiss = { showAvatarPicker = false },
        onPreset = vm::setUserAvatarBytes,
        onAlbum = { avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onReset = vm::clearUserAvatar
    )
    val focus = LocalFocusManager.current
    val window = androidx.compose.ui.platform.LocalWindowInfo.current
    val compact = with(androidx.compose.ui.platform.LocalDensity.current) { window.containerSize.height.toDp() < 780.dp }
    var name by rememberSaveable(vm.persona) { mutableStateOf(vm.persona.name) }
    var address by rememberSaveable(vm.persona) { mutableStateOf(vm.persona.address) }
    var intro by rememberSaveable(vm.persona) { mutableStateOf(vm.persona.introduction) }
    Column(Modifier.fillMaxSize().background(Chrome)) {
        Row(Modifier.fillMaxWidth().heightIn(min=64.dp).padding(start=24.dp,end=16.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("我的",Modifier.weight(1f).testTag("home-title"),style=BrandStyle)
            CompactSaveAction(!vm.busy,"profile-save","保存资料") {
                focus.clearFocus()
                vm.savePersona(UserPersona(name,address,intro))
            }
        }
        ProfileBody(vm,compact,name,address,intro,{name=it.take(80)},{address=it.take(80)},{intro=it.take(4000)},pickAvatar)
    }
}

@Composable private fun ProfileBody(vm:AppState,compact:Boolean,name:String,address:String,intro:String,
    changeName:(String)->Unit,changeAddress:(String)->Unit,changeIntro:(String)->Unit,pickAvatar:()->Unit) {
    Column(Modifier.fillMaxSize().background(Chrome).verticalScroll(rememberScrollState())
        .padding(horizontal=26.dp, vertical=12.dp)) {
        // 批准稿把头像居中、相机标记压在右下角，输入内容和头像分开。
        Box(Modifier.fillMaxWidth().padding(top=8.dp), contentAlignment=Alignment.Center) {
            Box {
                SelfAvatar(vm.userAvatar,88,"profile-avatar",Modifier.clip(RoundedCornerShape(30.dp))
                    .border(.8.dp,Line,RoundedCornerShape(30.dp)).clickable(enabled=!vm.busy,
                    role=Role.Button,onClickLabel="选择本人头像",onClick=pickAvatar))
                Box(Modifier.align(Alignment.BottomEnd).size(26.dp).background(Paper,CircleShape)
                    .border(1.dp,Line,CircleShape),contentAlignment=Alignment.Center) {
                    ControlIcon("photo-camera",GreenText,15.dp)
                }
            }
        }
        Spacer(Modifier.height(if(compact) 14.dp else 20.dp))
        Text("聊天中的你",Modifier.padding(start=4.dp,bottom=8.dp),style=MaterialTheme.typography.labelLarge,color=Muted)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(UiSpace.radius)).background(Paper)
            .border(.5.dp,Line,RoundedCornerShape(UiSpace.radius)).padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(16.dp)) {
            ProfileInput("我的名字","","nickname",name,changeName,compact)
            ProfileInput("希望被怎样称呼","","persona-address",address,changeAddress,compact)
            ProfileInput("自我介绍","写一点关于你的事，让角色更了解你。","persona-introduction",intro,
                changeIntro, compact, multiline=true)
        }
        Spacer(Modifier.height(18.dp))
        Surface(shape=RoundedCornerShape(20.dp),color=Paper) {
            DirectoryRow("memory","纪念册",tag="profile-keepsake",value="${vm.friends.size} 位角色",chevron=true){vm.open("keepsake")}
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** 标签在上、带边框的输入框，和设置与模型页同一套表单语言。 */
@Composable private fun ProfileInput(label:String,hint:String,tag:String,value:String,
    change:(String)->Unit,compact:Boolean,multiline:Boolean=false) {
    val style=MaterialTheme.typography.bodyMedium.copy(color=Ink)
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(label,style=MaterialTheme.typography.labelLarge,color=Ink)
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(.5.dp,Line,RoundedCornerShape(14.dp))
            .background(Paper).padding(horizontal=14.dp,vertical=12.dp)) {
            BasicTextField(value,change,modifier=Modifier.fillMaxWidth().testTag(tag).semantics{contentDescription=label},
                textStyle=style,singleLine=!multiline,minLines=if(multiline && compact)3 else if(multiline)4 else 1,
                maxLines=if(multiline)8 else 1,cursorBrush=SolidColor(GreenText),
                keyboardOptions=KeyboardOptions(imeAction=if(multiline)ImeAction.Default else ImeAction.Next),
                decorationBox={inner->Box(Modifier.fillMaxWidth().heightIn(min=if(multiline)64.dp else 24.dp),
                    contentAlignment=Alignment.TopStart){
                    if(value.isEmpty() && hint.isNotEmpty()) Text(hint,style=style,color=Muted)
                    inner()
                }})
        }
        if(multiline) Text("${value.length} / 4000",Modifier.align(Alignment.End),style=MaterialTheme.typography.labelSmall,color=Muted)
    }
}
