package app.lianxu.independent

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal class LearningNavigation(
    val searching: MutableState<Boolean>,
    val query: MutableState<String>,
    val detailId: MutableState<String?>
)

@Composable internal fun rememberLearningNavigation(): LearningNavigation {
    val searching = rememberSaveable { mutableStateOf(false) }
    val query = rememberSaveable { mutableStateOf("") }
    val detail = rememberSaveable { mutableStateOf<String?>(null) }
    return remember { LearningNavigation(searching, query, detail) }
}

internal class MemoryNavigation(
    val detailId: MutableState<String?>,
    val mode: MutableState<String>,
    val directMaintenance: Boolean
) {
    val inDetail get() = detailId.value != null || mode.value != "browse"
    val candidates = mutableStateOf(emptyList<ProcessingRepository.Candidate>())
    val reviews = mutableStateOf(emptyList<MemoryBatchRepository.Review>())
    val budget = mutableStateOf<CoreBudgetState?>(null)
}

@Composable private fun rememberMemoryNavigation(openMaintenance: Boolean, initialMode: String? = null): MemoryNavigation {
    val direct = rememberSaveable { openMaintenance }
    val detail = rememberSaveable { mutableStateOf<String?>(null) }
    val mode = rememberSaveable { mutableStateOf(initialMode ?: if (direct) "manage" else "browse") }
    return remember { MemoryNavigation(detail, mode, direct) }
}

@Composable internal fun InnerWorldScreen(vm: AppState, entryPage: String = vm.page) {
    val friend = vm.friends.firstOrNull { it.id == vm.activeId } ?: return
    val initial = when (entryPage) { "role-relationship" -> 0; "role-learning" -> 1; else -> 2 }
    val tabs = rememberPageTabs(3, initial)
    val context=LocalContext.current.applicationContext
    val prefs=remember(context){LocalWeatherSky.prefs(context)}
    var enabled by remember{mutableStateOf(prefs.getBoolean(LocalWeatherSky.ENABLED,false))}
    fun setWeather(value:Boolean){
        prefs.edit { putBoolean(LocalWeatherSky.ENABLED,value) }
        enabled=value
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){setWeather(it)}
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val weatherAllowed=enabled && LocalWeatherSky.granted(context)
    val canShow=tabs.selected==0 && lifecycle==Lifecycle.State.RESUMED && weatherAllowed
    var weather by remember(weatherAllowed){mutableStateOf<WeatherReading?>(null)}
    LaunchedEffect(canShow){
        if(canShow){
            do{
                weather=LocalWeatherSky.read(context)
                val age=(AppServices.companionClock()-prefs.getLong("fetchedAt",0)).coerceAtLeast(0)
                if(weather!=null)kotlinx.coroutines.delay((LocalWeatherSky.TTL-age).coerceAtLeast(1))
            }while(weather!=null)
        }
    }
    val learning = rememberLearningNavigation()
    val requestedMemoryMode = remember { vm.takeMemoryEntryMode() }
    val memory = rememberMemoryNavigation(vm.maintenanceTarget == friend.id, requestedMemoryMode)
    val detail = when (tabs.selected) {
        1 -> learning.detailId.value != null
        2 -> memory.inDetail
        else -> false
    }
    Column(Modifier.fillMaxSize().background(Chrome)) {
        if (!detail) {
            Column(Modifier.testTag("inner-header")) {
                AppTopBar(friend.name, { vm.back() }, backTag = if (tabs.selected == 1) "learning-back" else "back") {
                    // Reserve the menu width on all tabs so even a long role name stays still.
                    val actionWidth = 32.dp + 48.dp * LocalDensity.current.fontScale
                    Box(Modifier.width(actionWidth).graphicsLayer {
                        alpha = (1f - 2 * abs(tabs.pager.currentPageOffsetFraction)).coerceIn(0f, 1f)
                    }, contentAlignment = Alignment.CenterEnd) {
                        when (tabs.selected) {
                            0 -> key(friend.id){MoodMenu(vm,friend.id,enabled && LocalWeatherSky.granted(context)){
                                if(enabled && LocalWeatherSky.granted(context))setWeather(false)
                                else if(LocalWeatherSky.granted(context))setWeather(true)
                                else permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                            }}
                            1 -> SoftIconButton({
                                learning.searching.value = !learning.searching.value
                                if (!learning.searching.value) learning.query.value = ""
                            }, Modifier.testTag("learning-open-search").semantics { contentDescription = "搜索学习" }) {
                                ControlIcon("search", Muted)
                            }
                            2 -> MemoryMenu(memory)
                        }
                    }
                }
                WorldTabs(tabs)
            }
        }
        PageTabContent(tabs, enabled = !detail, retainedNeighbours = 2) { page ->
            when (page) {
                0 -> key(friend.id){RelationshipScreen(vm,weather?.sky,animateWeather=canShow)}
                1 -> LearningRecordsScreen(vm, learning)
                2 -> MemoryExperience(vm, friend, memory, active = tabs.selected == 2)
            }
        }
    }
}

@Composable private fun WorldTabs(tabs: PageTabs) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(Chrome)) {
        val tabWidth = maxWidth / 3
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            listOf("心情", "学习", "记忆").forEachIndexed { index, label ->
                val active = tabs.selected == index
                Column(Modifier.weight(1f).selectable(active, role = Role.Tab) { tabs.select(index) }
                    .testTag("inner-tab-$index").heightIn(min = 48.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Text(label, color = softColor(if (active) Ink else Muted), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
        Spacer(Modifier.align(Alignment.BottomStart).offset {
            val position = tabs.pager.currentPage + tabs.pager.currentPageOffsetFraction
            IntOffset((tabWidth.toPx() * (position + .5f) - 12.dp.toPx()).roundToInt(), -9.dp.roundToPx())
        }.size(24.dp, 2.dp).background(GreenText, CircleShape))
    }
}

@Composable private fun MemoryMenu(memory: MemoryNavigation) {
    val attention = memory.reviews.value.any { !it.acknowledged } || memory.budget.value?.overGoal == true || memory.candidates.value.isNotEmpty()
    SoftTextButton(onClick = { memory.mode.value = "manage" }, modifier = Modifier.testTag("memory-maintenance")) {
        Text(if (attention) "管理 •" else "管理")
    }
}

@Composable private fun MoodMenu(vm:AppState,role:String,enabled:Boolean,toggle:()->Unit){
    var open by remember{mutableStateOf(false)}
    var show by remember{mutableStateOf(false)}
    var cutoff by remember{mutableStateOf<Long?>(null)}
    val revision by CompanionRuntime.revision.collectAsState()
    LaunchedEffect(role,revision){cutoff=vm.companion.visibleLegacyCutoff(role)}
    val scope=rememberCoroutineScope()
    Box{
        SoftIconButton({open=true},Modifier.testTag("mood-menu").semantics{contentDescription="心情选项"}){Text("···",color=Muted)}
        DropdownMenu(open,{open=false}){
            DropdownMenuItem(text={Text("同步当地天气")}, trailingIcon={LianxuInkSwitch(enabled,null)},
                onClick={open=false;toggle()},modifier=Modifier.testTag("mood-weather-toggle"))
            if(cutoff!=null)DropdownMenuItem(text={Text("查看过往旧记录")},onClick={open=false;show=true})
        }
    }
    if(show && cutoff!=null){
        val archive by produceState<RelationshipView?>(null,role,revision){value=vm.companion.legacyInner(role)}
        archive?.let { legacy->
            AlertDialog(onDismissRequest={show=false},title={Text("过往旧记录")},text={
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Text("记录截至 "+java.time.Instant.ofEpochMilli(cutoff!!).atZone(java.time.ZoneId.systemDefault())
                        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy年M月d日"))+"，旧分值仅供回看。",color=Muted)
                    Text(legacy.summary)
                    with(legacy.state){
                        listOf("信任" to trust,"亲近" to closeness,"紧张" to tension,"失落" to disappointment,"愉快" to happy,"生气" to unhappy,"想念" to missing,"受伤" to hurt,"低落" to low).forEach{(label,score)->
                            Text(label+"  "+String.format(java.util.Locale.CHINA,"%.2f",score))
                        }
                    }
                    legacy.state.moments.forEach{Text(RelationMomentText.sentence(it,null),style=MaterialTheme.typography.bodySmall)}
                    if(legacy.attributionIncomplete)Text(RelationshipPrompt.UNVERIFIED_STATUS,color=Muted)
                }
            },confirmButton={SoftTextButton({show=false}){Text("关闭")}},dismissButton={
                SoftTextButton({scope.launch{vm.companion.hideLegacyInner(role,true);cutoff=null;show=false}}){Text("隐藏旧档")}
            })
        }
    }
}
