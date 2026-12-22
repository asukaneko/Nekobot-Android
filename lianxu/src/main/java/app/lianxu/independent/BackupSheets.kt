package app.lianxu.independent

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

internal val backupDark: Boolean @Composable get() = Paper.luminance() < .5f
internal val backupGreenTint: Color @Composable get() = if (backupDark) Color(0xFF283A2E) else Color(0xFFE5F0E7)
internal val backupPanel = RoundedCornerShape(16.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun BackupSheet(
    title: String, subtitle: String, close: () -> Unit,
    modifier: Modifier = Modifier, subtitleModifier: Modifier = Modifier, badge: String? = null,
    lazyBody: Boolean = false, footer: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(onDismissRequest=close, modifier=modifier, containerColor=Paper,
        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().imePadding().padding(start=20.dp,end=20.dp,bottom=20.dp),
            verticalArrangement=Arrangement.spacedBy(16.dp)) {
            val body=Modifier.weight(1f,fill=false)
            Column(if(lazyBody) body else body.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text(title,style=MaterialTheme.typography.titleLarge,color=Ink)
                        if (badge != null) SheetBadge(badge)
                        if (subtitle.isNotBlank()) Text(subtitle,subtitleModifier,style=MaterialTheme.typography.bodySmall,color=Muted)
                    }
                    SoftIconButton(close,Modifier.size(36.dp).background(Chrome,CircleShape).semantics { contentDescription="关闭" }) {
                        Text("×",style=MaterialTheme.typography.titleLarge,color=Ink)
                    }
                }
                content()
            }
            footer()
        }
    }
}

internal enum class BackupConfirmTone { NORMAL, OVERWRITE, PRIVACY }

@Composable internal fun BackupActions(
    close:()->Unit, label:String, tag:String, enabled:Boolean=true,
    tone:BackupConfirmTone=BackupConfirmTone.NORMAL, cancelLabel:String="取消", cancelEnabled:Boolean=true, confirm:()->Unit
) {
    SheetButtonRow {
        BackupCancel(close,Modifier.weight(1f).fillMaxHeight(),cancelLabel,cancelEnabled)
        SheetPrimary(label,confirm,Modifier.weight(1f).fillMaxHeight().testTag(tag),enabled,tone)
    }
}

@Composable internal fun SheetButtonRow(content:@Composable RowScope.()->Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(10.dp),content=content)
}

@Composable internal fun SheetPrimary(label:String,click:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,
    tone:BackupConfirmTone=BackupConfirmTone.NORMAL) {
    val background=when(tone) {
        BackupConfirmTone.NORMAL -> if(backupDark) Color(0xFF588A69) else Color(0xFF3F6B4E)
        BackupConfirmTone.OVERWRITE -> if(backupDark) Color(0xFFC95B4E) else Color(0xFFB84A3E)
        BackupConfirmTone.PRIVACY -> if(backupDark) Color(0xFF3F2724) else Color(0xFFF6E2DF)
    }
    val ink=if(tone!=BackupConfirmTone.PRIVACY) Color(0xFFFFFDF9) else if(backupDark) Color(0xFFF1B3AA) else Color(0xFF99352B)
    SoftButton(click,modifier.fillMaxWidth().heightIn(min=48.dp),enabled=enabled,shape=RoundedCornerShape(15.dp),
        colors=ButtonDefaults.buttonColors(containerColor=background,contentColor=ink)) {
        Text(label,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)
    }
}

@Composable internal fun BackupCancel(close:()->Unit,modifier:Modifier=Modifier,label:String="取消",enabled:Boolean=true) {
    SoftOutlinedButton(close,modifier.fillMaxWidth().heightIn(min=48.dp),enabled=enabled,shape=RoundedCornerShape(13.dp),border=BorderStroke(1.dp,Line),
        colors=ButtonDefaults.outlinedButtonColors(containerColor=Paper,contentColor=Ink)) { Text(label,textAlign=TextAlign.Center) }
}

@Composable internal fun SheetBadge(label:String) {
    Text(label,Modifier.background(backupGreenTint,CircleShape).padding(horizontal=8.dp,vertical=3.dp),color=GreenText,style=MaterialTheme.typography.labelSmall)
}

@Composable internal fun SheetPanel(modifier:Modifier=Modifier,accent:Boolean=false,content:@Composable ColumnScope.()->Unit) {
    Box(modifier.fillMaxWidth().background(Chrome,backupPanel).border(.5.dp,Line,backupPanel)) {
        if(accent) Box(Modifier.matchParentSize().padding(vertical=15.dp)) {
            Spacer(Modifier.fillMaxHeight().width(3.5.dp).background(if(backupDark) Color(0xFFD27366) else Color(0xFFC96A5E),CircleShape))
        }
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
    }
}

@Composable private fun BackupOption(title:String,body:String,tag:String,badge:String?=null,replace:Boolean=false,click:()->Unit) {
    val tint=when {
        replace -> if(backupDark) Color(0xFF3D2623) else Color(0xFFF9E8E5)
        badge!=null -> backupGreenTint
        else -> Chrome
    }
    val stroke=when {
        replace -> if(backupDark) Color(0xFF633B36) else Color(0xFFE6B7B1)
        badge!=null -> if(backupDark) Color(0xFF3E5D49) else Color(0xFFB9D4BE)
        else -> Line
    }
    Row(Modifier.fillMaxWidth().clip(backupPanel).background(tint).border(1.dp,stroke,backupPanel)
        .clickable(role=Role.Button,onClick=click).testTag(tag).padding(14.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(title,style=MaterialTheme.typography.titleSmall,color=Ink)
                if(badge!=null) Text(badge,Modifier.background(if(replace) Color(0xFFB84A3E) else Color(0xFF3F6B4E),CircleShape)
                    .padding(horizontal=8.dp,vertical=2.dp),style=MaterialTheme.typography.labelSmall,color=Color(0xFFFFFDF9))
            }
            Text(body,style=MaterialTheme.typography.bodySmall,color=Muted)
        }
        Text("›",color=Muted,style=MaterialTheme.typography.titleLarge)
    }
}

@Composable internal fun BackupKeysSheet(close:()->Unit,without:()->Unit,withKeys:()->Unit) {
    BackupSheet("是否包含 API 密钥？","两种方式都会备份角色、日常聊天、记忆与模型地址。未散场的小剧场仅保存在本机。",close,footer={BackupCancel(close)}) {
        BackupOption("不包含密钥","更安全，不用设密码；换手机恢复后重填一次密钥即可","backup-without-keys","推荐",click=without)
        BackupOption("包含密钥（设密码加密）","密钥用备份密码加密锁好，换机覆盖恢复后免重填；忘密无法找回","backup-with-keys",click=withKeys)
    }
}

@Composable internal fun BackupImportModeSheet(close:()->Unit,choose:(String)->Unit) {
    BackupSheet("第 1 步：选择导入方式","文件已读取，尚未改动任何数据；选完后下一步可先核对范围",close,footer={BackupCancel(close)}) {
        BackupOption("新增角色","只添加包内角色和记录，保留当前所有角色、模型配置与密钥","archive-mode-add","推荐") { choose("ADD") }
        BackupOption("覆盖现有数据","单角色备份可指定覆盖某位角色；全部备份会替换整个软件的数据与设置","archive-mode-replace","会替换数据",replace=true) { choose("REPLACE") }
    }
}

@Composable internal fun BackupOverwriteSheet(impact:String,close:()->Unit,confirm:()->Unit) {
    BackupSheet("确认覆盖现有数据？","替换后原有记录无法撤销，建议先保留一份备份。",close,
        footer={BackupActions(close,"确认覆盖","archive-confirm-overwrite",tone=BackupConfirmTone.OVERWRITE,confirm=confirm)}) {
        Box(Modifier.fillMaxWidth().background(Chrome,backupPanel).border(.5.dp,Line,backupPanel)) {
            Box(Modifier.matchParentSize().padding(vertical=15.dp)) {
                Spacer(Modifier.fillMaxHeight().width(3.5.dp).background(if(backupDark) Color(0xFFD27366) else Color(0xFFC96A5E),CircleShape))
            }
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("本次覆盖范围",style=MaterialTheme.typography.labelLarge,color=GuideWarning,fontWeight=FontWeight.SemiBold)
                Text(impact,style=MaterialTheme.typography.bodyMedium,color=Ink)
                Text("中途失败会自动回滚，不会损毁原数据。",style=MaterialTheme.typography.bodySmall,color=Muted)
            }
        }
    }
}

@Composable internal fun SheetSettingRow(label:String,modifier:Modifier=Modifier,enabled:Boolean=true,click:()->Unit) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Chrome).clickable(enabled=enabled,role=Role.Button,onClick=click)
        .heightIn(min=48.dp).padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=Ink)
        Text("›",Modifier.clearAndSetSemantics {},color=GreenText,style=MaterialTheme.typography.titleLarge)
    }
}
