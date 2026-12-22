package app.lianxu.independent

import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable internal fun RoleSearch(vm:AppState){
    val focus=LocalFocusManager.current
    val base=Chrome
    val warmth=Accent
    val ink=Muted
    val glow=if(base.luminance()<.5f) GreenText.copy(alpha=.09f) else Paper.copy(alpha=.45f)
    val send={if(vm.searchRequirements.isNotBlank()&&!vm.busy&&!vm.searching){focus.clearFocus();vm.findAgain()}}
    Box(Modifier.fillMaxSize().background(base)){
        // Static native color field, continuous behind the content and composer.
        androidx.compose.foundation.Canvas(Modifier.matchParentSize().testTag("modern-search-background")){
            drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(base,androidx.compose.ui.graphics.lerp(base,warmth,.32f),base)))
            val center=androidx.compose.ui.geometry.Offset(size.width*.83f,size.height*.34f)
            drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(glow,androidx.compose.ui.graphics.Color.Transparent),center,size.width*.64f),size.width*.64f,center)
            drawArc(ink.copy(alpha=.09f),130f,195f,false,androidx.compose.ui.geometry.Offset(size.width*.49f,size.height*.23f),androidx.compose.ui.geometry.Size(size.width*.48f,size.width*.48f),style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        }
        Column(Modifier.fillMaxSize()){
            Header("寻找角色",{vm.back()})
            LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("role-search-content"),contentPadding=PaddingValues(UiSpace.page),verticalArrangement=if(vm.searching && vm.candidates.isEmpty()) Arrangement.Center else Arrangement.spacedBy(8.dp)){
                if(vm.searching)item(key="generation-waiting"){RoleGenerationWaiting(compact=vm.candidates.isNotEmpty())}
                if(vm.candidates.isNotEmpty()){
                    item{Text("点开资料，认识一下。",style=MaterialTheme.typography.bodyMedium,color=Muted,modifier=Modifier.padding(bottom=8.dp))}

                    items(vm.candidates,key={it.id}){friend->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Paper).border(.5.dp,Line,RoundedCornerShape(20.dp)).clickable(enabled=!vm.searching,role=Role.Button){vm.openCandidate(friend.id)}.testTag("candidate-${friend.id}").padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                            Avatar(friend)
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                Text(friend.name,style=MaterialTheme.typography.titleSmall)
                                Text(friend.bio,style=MaterialTheme.typography.bodyMedium,color=Muted,maxLines=2,overflow=TextOverflow.Ellipsis)
                            }
                            if(vm.friends.any{it.id==friend.id}) RoleBadge("已在通讯录")
                            else Text("›",color=Muted,style=MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal=UiSpace.page,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){

                Surface(Modifier.fillMaxWidth().testTag("role-composer"),shape=RoundedCornerShape(UiSpace.radius),color=Paper,
                    border=androidx.compose.foundation.BorderStroke(1.dp,Outline.copy(alpha=.5f)),shadowElevation=1.dp){
                    Row(Modifier.padding(4.dp),verticalAlignment=Alignment.Bottom){
                        TextField(vm.searchRequirements,{vm.updateSearchRequirements(it)},enabled=!vm.searching,
                            placeholder={Text(if(vm.candidates.isEmpty())"聊聊你想认识的人…" else "再补充一点想法…")},
                            minLines=1,maxLines=3,modifier=Modifier.weight(1f).testTag("role-requirements"),
                            shape=RoundedCornerShape(UiSpace.radius),textStyle=MaterialTheme.typography.bodyLarge,
                            colors=TextFieldDefaults.colors(focusedContainerColor=androidx.compose.ui.graphics.Color.Transparent,unfocusedContainerColor=androidx.compose.ui.graphics.Color.Transparent,disabledContainerColor=androidx.compose.ui.graphics.Color.Transparent,
                                focusedTextColor=Ink,unfocusedTextColor=Ink,disabledTextColor=Ink,focusedPlaceholderColor=Muted,unfocusedPlaceholderColor=Muted,disabledPlaceholderColor=Muted,
                                focusedIndicatorColor=androidx.compose.ui.graphics.Color.Transparent,unfocusedIndicatorColor=androidx.compose.ui.graphics.Color.Transparent,disabledIndicatorColor=androidx.compose.ui.graphics.Color.Transparent),
                            keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(imeAction=androidx.compose.ui.text.input.ImeAction.Send),
                            keyboardActions=androidx.compose.foundation.text.KeyboardActions(onSend={send()}))
                        val actionEnabled=vm.searching||(vm.searchRequirements.isNotBlank()&&!vm.busy)
                        SoftIconButton({if(vm.searching)vm.cancelSearch() else send()},enabled=actionEnabled,
                            modifier=Modifier.padding(start=4.dp,bottom=4.dp,end=4.dp).size(UiSpace.action).testTag(if(vm.searching)"search-cancel" else "generate-roles").semantics{contentDescription=if(vm.searching)"停止生成角色" else "发送要求，生成角色"},
                            colors=IconButtonDefaults.iconButtonColors(contentColor=MaterialTheme.colorScheme.onSecondaryContainer,disabledContentColor=Muted.copy(alpha=.38f))){
                            val symbol=LocalContentColor.current
                            val ring=Outline.copy(alpha=if(actionEnabled).72f else .3f)
                            androidx.compose.foundation.Canvas(Modifier.size(32.dp)){
                                val unit=size.width/32f
                                val stroke=1.5.dp.toPx()
                                drawCircle(ring,radius=15.dp.toPx(),style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                                if(vm.searching){
                                    drawRoundRect(symbol,topLeft=androidx.compose.ui.geometry.Offset(11f*unit,11f*unit),size=androidx.compose.ui.geometry.Size(10f*unit,10f*unit),cornerRadius=androidx.compose.ui.geometry.CornerRadius(1.5f*unit),style=androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                                }else{
                                    val cap=androidx.compose.ui.graphics.StrokeCap.Round
                                    drawLine(symbol,androidx.compose.ui.geometry.Offset(16f*unit,23f*unit),androidx.compose.ui.geometry.Offset(16f*unit,9f*unit),stroke,cap)
                                    drawLine(symbol,androidx.compose.ui.geometry.Offset(10f*unit,15f*unit),androidx.compose.ui.geometry.Offset(16f*unit,9f*unit),stroke,cap)
                                    drawLine(symbol,androidx.compose.ui.geometry.Offset(16f*unit,9f*unit),androidx.compose.ui.geometry.Offset(22f*unit,15f*unit),stroke,cap)
                                }
                            }
                        }
                    }
                }
                Text("仅发送此处要求 · 由你的模型生成，可能产生费用",style=MaterialTheme.typography.bodySmall,color=Muted,modifier=Modifier.padding(horizontal=4.dp))
            }
        }
    }
}
@Composable private fun RoleBadge(label:String) {
    Text(label,Modifier.background(Accent,RoundedCornerShape(50)).padding(horizontal=9.dp,vertical=3.dp),
        style=MaterialTheme.typography.labelSmall,color=GreenText)
}

@Composable internal fun GeneratedRoleDetail(vm:AppState){
    val role=vm.generatedRoles.firstOrNull{it.friend.id==vm.candidateId}?:return
    val added=vm.friends.any{it.id==role.friend.id}
    val shape=RoundedCornerShape(20.dp)
    val hero=RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxSize().background(Chrome)){
        Header("角色资料",{vm.back()})
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(UiSpace.page),
            verticalArrangement=Arrangement.spacedBy(12.dp)){
            Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Paper,lerp(Paper,Accent,.55f))),hero)
                .border(.5.dp,Line,hero).padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
                    Avatar(role.friend,64)
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                        Text(role.friend.name,style=PageTitleStyle,color=Ink)
                        RoleBadge("AI 原创虚构角色")
                    }
                }
                HorizontalDivider(thickness=.5.dp,color=Line)
                Text(role.friend.bio,style=MaterialTheme.typography.bodyMedium,color=Ink)
            }
            if(role.opening.isNotBlank()){
                Column(Modifier.fillMaxWidth().background(lerp(Paper,Accent,.36f),shape)
                    .border(.5.dp,Line,shape).padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Spacer(Modifier.size(6.dp).background(GreenText,RoundedCornerShape(50)))
                        Text("初见开场白",style=MaterialTheme.typography.titleSmall,color=GreenText)
                    }
                    Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        Spacer(Modifier.width(2.5.dp).fillMaxHeight().background(GreenText.copy(alpha=.72f)))
                        Text(role.opening,style=MaterialTheme.typography.bodyLarge,color=Ink)
                    }
                }
            }
            Column(Modifier.fillMaxWidth().background(Paper,shape).border(.5.dp,Line,shape).padding(16.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)){
                SectionLabel("角色设定")
                Text(role.definition,style=MaterialTheme.typography.bodyMedium,lineHeight=24.sp,color=Ink)
                HorizontalDivider(thickness=.5.dp,color=Line)
                SectionLabel("说话方式")
                Text(role.expression,style=MaterialTheme.typography.bodyMedium,lineHeight=24.sp,color=Ink)
            }
        }
        HorizontalDivider(thickness=.5.dp,color=Line)
        SoftButton(onClick={vm.addCandidate()},enabled=!added&&!vm.busy,shape=RoundedCornerShape(50),
            colors=ButtonDefaults.buttonColors(disabledContainerColor=Accent,disabledContentColor=GreenText),
            modifier=Modifier.fillMaxWidth().padding(horizontal=UiSpace.page,vertical=12.dp).height(48.dp).testTag("add-candidate")){
            Text(if(added)"已添加到通讯录" else "添加到通讯录")
        }
    }
}
