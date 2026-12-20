package app.lianxu.independent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun ChatTurnControls(vm:AppState,turn:ChatTurn,sticker:StickerSnapshot?,sendBlocked:Boolean){
    if(turn.state !in setOf(TurnState.FAILED,TurnState.INTERRUPTED))return
    val ambient = LocalContext.current
    val context = ambient.hostActivity() ?: ambient
    val reveal=remember(turn.id){BringIntoViewRequester()}
    val latest=vm.turns.lastOrNull{it.friendId==turn.friendId}?.id==turn.id
    val hasReply=turn.assistantMessageId!=null
    var reason by remember(turn.id,turn.attempt){mutableStateOf(false)}
    LaunchedEffect(turn.id,turn.attempt,turn.state,latest){
        if(latest&&turn.state==TurnState.FAILED){
            withFrameNanos{}
            reveal.bringIntoView()
            if(vm.claimFailureGuide(turn))reason=true
        }
    }
    Column(Modifier.widthIn(max=292.dp).bringIntoViewRequester(reveal).testTag("turn-state-${turn.id}")){
        if(turn.state==TurnState.FAILED)
            Text(if(hasReply)"回复未完成，点这里看原因" else "没发出去，点这里看原因",Modifier.heightIn(min=32.dp).clickable{reason=true}.padding(vertical=6.dp).testTag("turn-failure-${turn.id}"),style=MaterialTheme.typography.bodySmall,color=if(hasReply)Muted else MaterialTheme.colorScheme.error)
        else if(hasReply) Text("回复未完成，点这里看原因",Modifier.heightIn(min=32.dp).clickable{reason=true}.padding(vertical=6.dp).testTag("turn-failure-${turn.id}"),style=MaterialTheme.typography.bodySmall,color=Muted)
        else Text(ChatFailure.INTERRUPTED.display,style=MaterialTheme.typography.bodySmall,color=Muted)
        if(reason){
            val background=remember(turn.id,turn.attempt,reason){DiagnosticEnvironment.backgroundState(context)}
            val guidance=remember(turn.failure,turn.failureDetail,turn.failureMeta,background){ChatFailureGuidance.build(turn.failure,turn.failureDetail,background,turn.failureMeta)}
            ChatFailureDialog(
                text=ChatFailureText.full(turn.failure,turn.failureDetail,turn.failureMeta),
                guidance=guidance,
                onAction={action->
                    reason=false
                    when(action){
                        FailureGuidanceAction.OPEN_APP_BACKGROUND_SETTINGS->openBackgroundAccessSettings(context)
                        FailureGuidanceAction.OPEN_NOTIFICATION_SETTINGS->openChatNotificationSettings(context)
                        FailureGuidanceAction.OPEN_MODEL_CONFIG->{
                            val isAux=turn.failureMeta?.route=="aux_vision"||
                                turn.failure==ChatFailure.MISSING_VISION_MODEL||
                                (turn.failureMeta==null&&turn.failureDetail.contains("阶段：辅助看图"))
                            val targetConfigId=turn.failureMeta?.modelConfigId.orEmpty().ifBlank{
                                if(isAux) "" else turn.configId
                            }
                            val targetPurpose=if(isAux) ModelPurpose.AUX_VISION else ModelPurpose.CHAT
                            vm.openModelsFromChat(turn.friendId,targetConfigId,targetPurpose)
                        }
                    }
                },
                dismiss={reason=false}
            )
        }
        if(latest){
            val dark=Paper.luminance()<.5f
            val retryFill=if(dark)Color(0xFF24382C) else Color(0xFFE8F1EB)
            val retryBorder=if(dark)Color(0xFF395A46) else Color(0xFFC8DDD0)
            val retryInk=if(dark)Color(0xFF9ED0B0) else ContactAccent
            val canRetry=!vm.chatSending
            FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                SoftOutlinedButton(onClick={vm.retryChat(turn)},enabled=canRetry,shape=CircleShape,
                    modifier=Modifier.heightIn(min=48.dp).testTag("retry-turn-${turn.id}"),
                    border=BorderStroke(1.dp,if(canRetry)retryBorder else Line),
                    colors=ButtonDefaults.outlinedButtonColors(containerColor=retryFill,contentColor=retryInk,
                        disabledContainerColor=retryFill.copy(alpha=.45f),disabledContentColor=Muted),
                    contentPadding=PaddingValues(horizontal=16.dp,vertical=8.dp)){
                    Text(if(hasReply)"续答" else "重试",fontWeight=FontWeight.SemiBold)
                }
                if(turn.state==TurnState.FAILED && !hasReply && sticker!=null && sticker.label.isNotBlank() && !sticker.textOnly){
                    val labelFill=if(dark)MaterialTheme.colorScheme.surfaceContainerHigh else Paper
                    SoftOutlinedButton(onClick={vm.retryStickerLabel(turn)},enabled=canRetry && !sendBlocked,shape=CircleShape,
                        modifier=Modifier.heightIn(min=48.dp).testTag("retry-sticker-label-${turn.id}"),
                        border=BorderStroke(1.dp,Line),
                        colors=ButtonDefaults.outlinedButtonColors(containerColor=labelFill,contentColor=Ink,
                            disabledContainerColor=labelFill,disabledContentColor=Muted),
                        contentPadding=PaddingValues(horizontal=16.dp,vertical=8.dp)){
                        Text("改用标签发送",fontWeight=FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** The full reason for a failed turn: our one-line explanation, optional stage context, then what the service actually returned. */
internal object ChatFailureText {
    fun full(failure:ChatFailure?,detail:String,meta:ChatFailureMeta?=null)=buildString{
        val headline=if(failure==ChatFailure.CONNECTION_INTERRUPTED&&(meta?.stage=="connect_or_write"||(meta==null&&detail.contains("发送请求时")))){
            "发送请求时连接中断了，本次没有采用；原消息保留，可手动重试。"
        } else failure?.display?:"回复未完成。"
        append(headline)
        val stageLine=meta?.summaryLine().orEmpty()
        if(stageLine.isNotBlank())append("\n\n失败阶段：\n").append(stageLine)
        // Label as provider raw text only for real non-2xx HTTP responses; local HTTP-2xx parse/stream notes stay "详细原因" even for legacy records without detailSource.
        val legacyHttpStatus=if(detail.startsWith("HTTP ")) detail.substring(5).takeWhile{it.isDigit()}.toIntOrNull() else null
        val isProviderBody=when(meta?.detailSource){
            "provider_http"->true
            "local"->false
            else->legacyHttpStatus!=null&&legacyHttpStatus !in 200..299
        }
        if(detail.isNotBlank())append(if(isProviderBody)"\n\n服务返回的原文：\n" else "\n\n详细原因：\n").append(detail)
    }
}
@Composable internal fun ChatFailureDialog(text:String,dismiss:()->Unit){
    ChatFailureDialog(text=text,guidance=null,onAction=null,dismiss=dismiss)
}
@Composable internal fun ChatFailureDialog(text:String,guidance:FailureGuidance?,onAction:((FailureGuidanceAction)->Unit)?,dismiss:()->Unit){
    val clipboard=LocalClipboardManager.current
    val safe=remember(text){Diagnostics.redact(text)}
    var expanded by remember(text){mutableStateOf(false)}
    val action=guidance?.action
    val copy = { clipboard.setText(AnnotatedString(safe)) }
    BackupSheet(guidance?.title?:"没发出去的原因",guidance?.summary?:"可以查看下面的详细原因，再决定是否重试。",dismiss,
        subtitleModifier=Modifier.testTag("turn-failure-guidance-summary"),footer={
            if(action!=null && onAction!=null && guidance.actionLabel.isNotBlank()) {
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    SheetPrimary(guidance.actionLabel,{onAction(action)},Modifier.testTag("turn-failure-action"))
                    SheetButtonRow {
                        BackupCancel(dismiss,Modifier.weight(1f).fillMaxHeight().testTag("turn-failure-dismiss"),"暂不")
                        LianxuCopyButton("复制原文",Modifier.weight(1f).fillMaxHeight().testTag("turn-failure-copy"),copy)
                    }
                }
            } else SheetButtonRow {
                BackupCancel(dismiss,Modifier.weight(1f).fillMaxHeight().testTag("turn-failure-dismiss"),"关闭")
                LianxuCopyButton("复制原文",Modifier.weight(1f).fillMaxHeight().testTag("turn-failure-copy"),copy)
            }
        }) {
        if(guidance!=null && guidance.steps.isNotEmpty()) SheetPanel(Modifier.testTag("turn-failure-guidance-steps"),accent=true) {
            guidance.steps.forEach { Text(it,style=MaterialTheme.typography.bodyMedium,color=Ink) }
        }
        SheetPanel {
            SheetSettingRow(if(expanded)"收起技术详情" else "查看技术详情",Modifier.testTag("turn-failure-detail-toggle")){expanded=!expanded}
            androidx.compose.animation.AnimatedVisibility(expanded){ SelectionContainer(Modifier.testTag("turn-failure-detail")) {
                Text(safe,Modifier.heightIn(max=240.dp).verticalScroll(rememberScrollState()),
                    style=MaterialTheme.typography.bodySmall.copy(fontFamily=FontFamily.Monospace),color=Ink)
            }}
        }
    }
}
