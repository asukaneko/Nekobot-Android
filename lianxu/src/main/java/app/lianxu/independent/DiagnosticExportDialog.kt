package app.lianxu.independent

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable internal fun DiagnosticExportDialog(dismiss:()->Unit,confirm:()->Unit) {
    BackupSheet("导出详细诊断","文件含聊天原文与模型回复，分享给他人前请先核对。",dismiss,
        footer={ BackupActions(dismiss,"继续导出","confirm-detailed-export",tone=BackupConfirmTone.PRIVACY,confirm=confirm) }) {
        Column(Modifier.fillMaxWidth().background(Chrome,backupPanel).border(.5.dp,Line,backupPanel).padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            DiagnosticDetail(GuideWarning,"导出内容","聊天原文、模型请求与回复、本机运行记录")
            HorizontalDivider(color=Line,thickness=.5.dp)
            DiagnosticDetail(if(backupDark) Color(0xFF8CB899) else Color(0xFF3F6B4E),"隐私保护","API 密钥与登录凭据不会写入日志")
        }
    }
}

@Composable private fun DiagnosticDetail(dot:Color,title:String,body:String) {
    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.padding(top=7.dp).size(7.dp).background(dot,CircleShape))
        Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(title,style=MaterialTheme.typography.titleSmall,color=Ink,fontWeight=FontWeight.SemiBold)
            Text(body,style=MaterialTheme.typography.bodySmall,color=Muted)
        }
    }
}
