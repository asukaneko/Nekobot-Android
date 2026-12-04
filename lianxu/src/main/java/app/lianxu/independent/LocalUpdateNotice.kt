package app.lianxu.independent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable internal fun LocalUpdateNotice(vm:AppState){
    val context=LocalContext.current
    val repository=remember(vm){LocalUpdateRepository(vm.processing.store)}
    val scope=rememberCoroutineScope()
    var note by remember{mutableStateOf<LocalReleaseNote?>(null)}
    var saving by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    LaunchedEffect(vm.ready){if(vm.ready)try{note=repository.pending(InstalledBuild.read(context).versionCode)}catch(e:CancellationException){throw e}catch(_:Exception){/* Failure never blocks opening local data. */}}
    fun close(after:()->Unit={}){val current=note?:return;if(saving)return;if(error.isNotBlank()){note=null;after();return};saving=true;scope.launch{try{repository.acknowledge(current.code);note=null;after()}catch(e:CancellationException){throw e}catch(_:Exception){error="阅读记录未保存。再次关闭可继续使用，下次启动仍会提醒。"}finally{saving=false}}}
    note?.let { release ->
        BackupSheet("${release.title} 更新了","",{close()},Modifier.testTag("update-notice"),badge="v${release.version}",footer={
            BackupActions({close{vm.open("settings-updates")}},"知道了","update-acknowledge",enabled=!saving,
                cancelLabel="查看完整更新",cancelEnabled=!saving){close()}
        }) {
            SheetPanel {
                NumberedUpdates(UpdatesPresentation.noticeSummary(release),"notice")
                if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
            }
        }
    }
}
