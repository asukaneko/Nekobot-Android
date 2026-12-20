package app.lianxu.independent

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

@Composable internal fun BackupPasswordDialog(twice:Boolean,dismiss:()->Unit,done:(CharArray)->Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf("") }
    fun clear() { first="";second="";problem="" }
    fun close() { clear();dismiss() }
    val note=if(twice) "密钥会用这个密码加密，恢复时需输入同一密码；忘了无法找回" else "这份备份里的密钥已加密，请输入导出时设置的密码"
    BackupSheet(if(twice) "设置备份密码" else "输入备份密码",note,::close,footer={
        BackupActions(::close,"确定","backup-password-ok") {
            val password=first.toCharArray()
            val issue=if(twice) {
                val repeat=second.toCharArray()
                try { BackupKeySeal.passwordProblem(password,repeat) } finally { repeat.fill('\u0000') }
            } else if(password.isEmpty()) "请输入备份密码" else null
            if(issue!=null) { password.fill('\u0000');problem=issue } else { clear();done(password) }
        }
    }) {
        BackupPasswordField("备份密码","backup-password",first) { first=it;problem="" }
        if(twice) BackupPasswordField("再输一次","backup-password-again",second) { second=it;problem="" }
        if(problem.isNotEmpty()) Text(problem,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
    }
}

@Composable private fun BackupPasswordField(label:String,tag:String,value:String,change:(String)->Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(value,change,Modifier.fillMaxWidth().testTag(tag),label={Text(label)},singleLine=true,
        shape=RoundedCornerShape(14.dp),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
        visualTransformation=if(visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon={
            SoftIconButton({visible=!visible},Modifier.testTag("$tag-visibility").semantics {
                contentDescription=if(visible) "隐藏密码" else "显示密码"
            }) { ControlIcon(if(visible) "eye-off" else "eye",Muted,20.dp) }
        })
}
