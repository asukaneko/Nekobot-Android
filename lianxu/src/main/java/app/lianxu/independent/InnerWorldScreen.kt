package app.lianxu.independent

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
    val maintenanceOpen: MutableState<Boolean>,
    val directMaintenance: Boolean
) {
    val inDetail get() = detailId.value != null || mode.value != "browse"
    val candidates = mutableStateOf(emptyList<ProcessingRepository.Candidate>())
    val reviews = mutableStateOf(emptyList<MemoryBatchRepository.Review>())
    val budget = mutableStateOf<CoreBudgetState?>(null)
}

@Composable private fun rememberMemoryNavigation(openMaintenance: Boolean): MemoryNavigation {
    val direct = rememberSaveable { openMaintenance }
    val detail = rememberSaveable { mutableStateOf<String?>(null) }
    val mode = rememberSaveable { mutableStateOf("browse") }
    val maintenance = rememberSaveable { mutableStateOf(direct) }
    return remember { MemoryNavigation(detail, mode, maintenance, direct) }
}

@Composable internal fun InnerWorldScreen(vm: AppState, entryPage: String = vm.page) {
    val friend = vm.friends.firstOrNull { it.id == vm.activeId } ?: return
    val initial = when (entryPage) { "role-relationship" -> 0; "role-learning" -> 1; else -> 2 }
    val tabs = rememberPageTabs(3, initial)
    val learning = rememberLearningNavigation()
    val memory = rememberMemoryNavigation(vm.maintenanceTarget == friend.id)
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
                            1 -> IconButton({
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
        PageTabContent(tabs, enabled = !detail && !memory.maintenanceOpen.value, retainedNeighbours = 2) { page ->
            when (page) {
                0 -> RelationshipScreen(vm)
                1 -> LearningRecordsScreen(vm, learning)
                2 -> MemoryExperience(vm, friend, memory)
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
    var open by remember { mutableStateOf(false) }
    val attention = memory.reviews.value.any { !it.acknowledged } || memory.budget.value?.overGoal == true
    Box {
        TextButton({ open = true }) { Text(if (attention) "更多 •" else "更多") }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("总结记忆与维护") }, {
                open = false
                memory.maintenanceOpen.value = true
            }, modifier = Modifier.testTag("memory-maintenance"))
            if (memory.candidates.value.isNotEmpty()) {
                DropdownMenuItem({ Text("待核对 ${memory.candidates.value.size} 条") }, {
                    open = false
                    memory.mode.value = "candidates"
                }, modifier = Modifier.testTag("memory-candidates"))
            }
        }
    }
}
