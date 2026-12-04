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

@Composable internal fun BackupImportCard(
    summary:String, mode:String, friends:List<Friend>, needsTarget:Boolean, target:String, impact:String?, enabled:Boolean,
    chooseMode:()->Unit, selectTarget:(String)->Unit, preview:()->Unit, apply:()->Unit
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
        if(mode.isNotBlank()) SheetPrimary("查看导入范围",preview,Modifier.testTag("archive-preview"),enabled&&(!needsTarget||target.isNotBlank()))
        androidx.compose.animation.AnimatedVisibility(impact!=null) { Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
            SheetPanel {
                Text("导入范围预览",style=MaterialTheme.typography.titleSmall,color=Ink)
                Text(impact.orEmpty(),Modifier.testTag("archive-impact"),style=MaterialTheme.typography.bodyMedium,color=Ink)
            }
            val replace=mode=="REPLACE"
            SheetPrimary(if(replace)"继续确认覆盖" else "确认新增角色",apply,Modifier.testTag("archive-import"),enabled&&impact!=null,
                if(replace)BackupConfirmTone.OVERWRITE else BackupConfirmTone.NORMAL)
        }}
    }
}
