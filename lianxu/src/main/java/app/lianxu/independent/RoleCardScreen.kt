package app.lianxu.independent

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable internal fun RoleCardScreen(vm: AppState) {
    val friend = vm.friends.firstOrNull { it.id == vm.activeId } ?: return
    key(friend.id) { RoleCardEditor(vm, friend) }
}

@Composable private fun RoleCardEditor(vm: AppState, friend: Friend) {
    val stored = vm.roleCards[friend.id] ?: RoleCard()
    var identity by rememberSaveable(friend.id) { mutableStateOf(stored.identity) }
    var tagList by rememberSaveable(friend.id, stateSaver = listSaver<List<String>, String>(save = { it }, restore = { it.toList() })) {
        mutableStateOf(stored.tags)
    }
    var summary by rememberSaveable(friend.id) { mutableStateOf(stored.summary) }
    var draft by rememberSaveable(friend.id) { mutableStateOf("") }
    var adding by rememberSaveable(friend.id) { mutableStateOf(false) }
    val summarizer = vm.roleCardSummarizer
    val scope = rememberCoroutineScope()
    LaunchedEffect(summarizer.result) {
        summarizer.result?.let {
            identity = it.card.identity; tagList = it.card.tags; summary = it.card.summary
            summarizer.applied()
        }
    }
    fun summarize() {
        if (summarizer.running) {
            summarizer.cancel()
            return
        }
        scope.launch {
            val prompts = vm.rolePrompts(friend.id)
            summarizer.start(
                RoleCardSource(
                    friend.name, prompts.definition(friend), prompts.expression,
                    prompts.initialRelationship, prompts.extra,
                ),
            )
        }
    }
    fun addTag() {
        val flat = draft.replace(Regex("[\\r\\n]+"), " ").trim().take(RoleCard.TAG_CHARS)
        if (flat.isNotBlank() && tagList.size < RoleCard.MAX_TAGS && flat !in tagList) tagList = tagList + flat
        draft = ""; adding = false
    }
    Column(Modifier.fillMaxSize().background(Chrome)) {
        AppTopBar(
            "编辑角色名片", { vm.back() },
            extra = {
                CompactSaveAction(!vm.busy && !summarizer.running, "role-card-save", "保存名片") {
                    vm.saveRoleCard(friend.id, RoleCard(identity, tagList, summary))
                }
            },
        )
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                .padding(UiSpace.page).imePadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                "名片只用来在角色主页和列表里展示给你自己看，不会作为提示词发给角色，也不会改动你的角色设定原文。",
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp),
                style = MaterialTheme.typography.bodySmall, color = Muted,
            )
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Paper)
                    .border(.5.dp, Line, RoundedCornerShape(16.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("按设定帮我总结成名片", style = MaterialTheme.typography.titleSmall, color = Ink)
                        Text(
                            "汇总设定、说话方式与关系背景，点一次调一次模型",
                            style = MaterialTheme.typography.bodySmall, color = Muted,
                        )
                    }
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(Accent)
                            .clickable(role = Role.Button) { summarize() }.testTag("role-card-summarize")
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(
                            if (summarizer.running) "取消" else "一键总结",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                if (summarizer.running) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (summarizer.message.isNotBlank()) Text(
                    summarizer.message, Modifier.testTag("role-card-status"),
                    style = MaterialTheme.typography.bodySmall, color = Muted,
                )
            }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Paper)
                    .border(.5.dp, Line, RoundedCornerShape(20.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("身份一句话", style = MaterialTheme.typography.labelLarge, color = Ink)
                    AppField(
                        identity, { identity = it.take(RoleCard.IDENTITY_CHARS) },
                        "如：20岁 · 专属恋人", "role-card-identity", singleLine = true,
                    )
                    Text("${identity.length} / ${RoleCard.IDENTITY_CHARS}", Modifier.align(Alignment.End),
                        style = MaterialTheme.typography.labelSmall, color = Muted)
                }
                Column(
                    Modifier.fillMaxWidth().testTag("role-card-tags-editor"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("印象标签", style = MaterialTheme.typography.labelLarge, color = Ink)
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        tagList.forEachIndexed { index, tag ->
                            Row(
                                Modifier.clip(RoundedCornerShape(50)).background(Accent).padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    tag, style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    " ×", Modifier.clickable(role = Role.Button) { tagList = tagList - tag }
                                        .testTag("role-card-tag-remove-$index"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                        if (tagList.size < RoleCard.MAX_TAGS && !adding) {
                            Box(
                                Modifier.clip(RoundedCornerShape(50))
                                    .border(.5.dp, Line, RoundedCornerShape(50))
                                    .clickable(role = Role.Button) { adding = true }.padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text("+ 添加", style = MaterialTheme.typography.labelMedium, color = Muted)
                            }
                        }
                    }
                    if (adding) Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.weight(1f)) {
                            AppField(draft, { draft = it.take(RoleCard.TAG_CHARS) }, "2～8 字", "role-card-tag-input", singleLine = true)
                        }
                        SoftTextButton({ addTag() }) { Text("确定") }
                        SoftTextButton({ draft = ""; adding = false }) { Text("取消") }
                    }
                    Text("${tagList.size} / ${RoleCard.MAX_TAGS}", Modifier.align(Alignment.End),
                        style = MaterialTheme.typography.labelSmall, color = Muted)
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("名片简介", style = MaterialTheme.typography.labelLarge, color = Ink)
                    AppField(
                        summary, { summary = it.take(RoleCard.SUMMARY_CHARS) },
                        "2～4 句自然介绍，也会显示在首页角色列表", "role-card-summary", minLines = 4,
                    )
                    Text("${summary.length} / ${RoleCard.SUMMARY_CHARS}", Modifier.align(Alignment.End),
                        style = MaterialTheme.typography.labelSmall, color = Muted)
                }
            }
        }
    }
}
