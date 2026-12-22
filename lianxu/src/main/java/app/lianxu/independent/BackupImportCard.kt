package app.lianxu.independent

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal data class ImportRoleRow(val name:String,val messages:Int,val memories:Int)
internal fun importRoleRows(pack:BackupArchive.Package):List<ImportRoleRow> {
    pack.legacy?.let { return listOf(ImportRoleRow(it.name,it.counts["messages"]?:0,it.counts["memory_current"]?:0)) }
    return pack.roles.map { item ->
        val role=item.asJsonObject
        val tables=role.getAsJsonObject("tables")
        ImportRoleRow(role.getAsJsonObject("character").get("name").asString,
            tables.getAsJsonArray("messages")?.size()?:0,tables.getAsJsonArray("memory_current")?.size()?:0)
    }
}

@Composable internal fun BackupImportCard(
    summary:String, mode:String, friends:List<Friend>, needsTarget:Boolean, target:String, impact:String?, enabled:Boolean,
    rows:List<ImportRoleRow>, chooseMode:()->Unit, selectTarget:(String)->Unit, preview:()->Unit, apply:()->Unit
) {
    val shape=RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth().background(Paper,shape).border(.5.dp,Line,shape).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(summary,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,color=Ink)
            SheetBadge("尚未导入")
        }
        LianxuStepTrack(when { impact!=null->2;mode.isNotBlank()->1;else->0 })
        Text("导入不会自动调用模型，也不恢复进行中的任务。",style=MaterialTheme.typography.bodySmall,color=Muted)
        val choice=when(mode){"ADD"->"导入方式：新增";"REPLACE"->"导入方式：覆盖";else->"选择新增或覆盖"}
        SheetSettingRow(choice,Modifier.testTag("backup-choose-mode"),enabled,chooseMode)
        if(needsTarget) Column(Modifier.fillMaxWidth().clip(backupPanel).background(Chrome).selectableGroup()) {
            friends.forEach { friend ->
                val chosen=friend.id==target
                Row(Modifier.fillMaxWidth().selectable(chosen,enabled=enabled,role=Role.RadioButton){selectTarget(friend.id)}
                    .testTag("archive-target-${friend.id}").heightIn(min=48.dp).padding(horizontal=12.dp,vertical=6.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Avatar(friend,36)
                    Text("覆盖：${friend.name}",Modifier.weight(1f),color=Ink)
                    RadioButton(chosen,onClick=null)
                }
            }
        }
        val replace=mode=="REPLACE"
        androidx.compose.animation.AnimatedVisibility(impact!=null) {
            SheetPanel {
                Text("导入范围预览",style=MaterialTheme.typography.titleSmall,color=Ink)
                rows.forEach { row->
                    Row(Modifier.fillMaxWidth().padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)){
                            Text(row.name,style=MaterialTheme.typography.titleSmall,color=Ink)
                            Text("聊天 ${row.messages} 条 · 记忆 ${row.memories} 条",style=MaterialTheme.typography.bodySmall,color=Muted)
                        }
                        val tone=if(replace) MaterialTheme.colorScheme.error else ConfigSuccess
                        Text(if(replace)"将被覆盖" else "新增角色",Modifier.background(tone.copy(alpha=.10f),backupPanel)
                            .padding(horizontal=8.dp,vertical=4.dp),style=MaterialTheme.typography.labelMedium,color=tone)
                    }
                }
                HorizontalDivider(color=Line)
                Text(impact.orEmpty(),Modifier.testTag("archive-impact"),style=MaterialTheme.typography.bodySmall,color=Muted)
            }
        }
        if(mode.isNotBlank()) {
            val button=Modifier.fillMaxWidth().heightIn(min=48.dp)
            val confirm=impact!=null
            val overwrite=confirm&&replace
            SoftButton(onClick=if(confirm) apply else preview,
                enabled=enabled&&(confirm||!needsTarget||target.isNotBlank()),
                modifier=button.testTag(if(confirm) "archive-import" else "archive-preview"),
                shape=RoundedCornerShape(15.dp),colors=ButtonDefaults.buttonColors(
                    containerColor=if(overwrite) MaterialTheme.colorScheme.errorContainer else ConfigSuccess,
                    contentColor=if(overwrite) MaterialTheme.colorScheme.onErrorContainer else Paper)) {
                Text(when { !confirm->"查看导入范围";replace->"确认覆盖导入";else->"确认新增角色" })
            }
        }
    }
}
