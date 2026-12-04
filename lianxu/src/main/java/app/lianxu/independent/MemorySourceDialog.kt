package app.lianxu.independent

import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant

@Composable internal fun SourceEditor(repo:ProcessingRepository,s:SourceDialogue,dismiss:()->Unit,confirm:(SourceImpact)->Unit){
    val summaryRoles by repo.store.memorySummary.roles.collectAsState();val editable=s.source.characterId !in summaryRoles
    val scope=rememberCoroutineScope()
    var side by rememberSaveable { mutableStateOf("user") }
    var userText by rememberSaveable { mutableStateOf(s.user.text) }
    var assistantText by rememberSaveable { mutableStateOf(s.assistant?.text.orEmpty()) }
    val text=if(side=="user")userText else assistantText
    var choice by rememberSaveable { mutableStateOf(SourceMemoryChoice.KEEP) }
    var impact by remember { mutableStateOf<SourceImpact?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val review=impact
    fun preview(retract:Boolean) {
        if(loading || !editable)return
        loading=true
        scope.launch {
            try {
                val result=SourceChanges(repo).preview(s.source.characterId,s.source.turnId,side,text,retract)
                if(!retract && result.memories.isEmpty() && result.candidates.isEmpty()) confirm(result)
                else impact=result
            } catch(e:CancellationException){throw e}
            catch(_:Exception){error="来源已变化，请重新打开。"}
            finally {loading=false}
        }
    }
    BackupSheet(if(review==null)"编辑原话" else "确认影响范围",
        if(review==null)"" else "旧证据和候选将失效，人工记录与锁定项保留并交由你核对。",dismiss,footer={
            if(review==null) BackupActions(dismiss,"保存修改","source-save",enabled=editable&&!loading&&text.isNotBlank()){preview(false)}
            else BackupActions({impact=null},"确认修改","source-confirm",enabled=editable,tone=BackupConfirmTone.OVERWRITE,cancelLabel="返回修改"){
                confirm(review.copy(choice=choice))
            }
        }) {
        if(!editable) Text("正在总结记忆，结束或停止后可保存修改。",color=Muted)
        if(error.isNotEmpty()) Text(error,color=MaterialTheme.colorScheme.error)
        if(review==null) {
            Row(Modifier.fillMaxWidth().clip(CircleShape).background(Chrome).selectableGroup().padding(4.dp)) {
                val sides=if(s.assistant==null) listOf("user") else listOf("user","assistant")
                sides.forEach { item ->
                    val selected=side==item
                    Box(Modifier.weight(1f).clip(CircleShape).background(if(selected)Paper else Chrome)
                        .selectable(selected,enabled=!loading,role=Role.Tab){side=item}.heightIn(min=44.dp),
                        contentAlignment=Alignment.Center) {Text(if(item=="user")"我的原话" else "角色原话",color=if(selected)GreenText else Muted)}
                }
            }
            AppField(text,{if(side=="user")userText=it.take(8000) else assistantText=it.take(8000)},"原话内容","source-text",minLines=4,enabled=!loading)
            SheetPrimary("撤回这条原话",{preview(true)},enabled=editable&&!loading,tone=BackupConfirmTone.PRIVACY)
        } else {
            Column(Modifier.selectableGroup(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                SourceMemoryChoice.entries.forEach { item ->
                    val selected=item==choice
                    Row(Modifier.fillMaxWidth().clip(backupPanel).background(if(selected)backupGreenTint else Chrome)
                        .border(.5.dp,Line,backupPanel).selectable(selected,role=Role.RadioButton){choice=item}
                        .heightIn(min=52.dp).padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(if(item==SourceMemoryChoice.KEEP)"保留记忆文字（仅标旧证据失效）" else "连同相关自动记忆一起作废",Modifier.weight(1f),color=Ink)
                        RadioButton(selected,null)
                    }
                }
            }
            SheetPanel(accent=true) {
                Text("受影响的记忆 ${review.memories.size} 条 · 候选 ${review.candidates.size} 条",style=MaterialTheme.typography.titleSmall,color=Ink)
                Text(if(review.retract)"将撤回这条原话。" else "将保存：${review.text}",color=Muted)
                review.memories.forEach{Text(it.text,color=Ink)}
                review.candidates.forEach{Text("候选：${it.proposed.text}",color=Ink)}
            }
        }
    }
}
