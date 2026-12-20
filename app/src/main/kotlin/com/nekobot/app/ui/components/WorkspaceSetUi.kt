package com.nekobot.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.model.WorkspaceSet
import com.nekobot.app.data.repository.Resource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 工作集列表与增删改：三个入口（新建会话 / 欢迎页 / 会话工作区）共用的状态容器。
 *
 * 只负责数据，界面文案由调用方决定；失败提示放在 [error] 里由页面统一展示。
 */
@Stable
class WorkspaceSetController internal constructor(private val scope: CoroutineScope) {
    var sets by mutableStateOf<List<WorkspaceSet>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)

    /** 重新读取工作集列表（服务器模式下为空）。 */
    fun load() {
        scope.launch {
            loading = true
            sets = runCatching { ServiceContainer.unified.listWorkspaceSets() }.getOrDefault(emptyList())
            loading = false
        }
    }

    fun create(name: String, description: String?, onCreated: (WorkspaceSet?) -> Unit = {}) {
        if (busy) return
        busy = true
        scope.launch {
            when (val result = ServiceContainer.unified.createWorkspaceSet(name, description)) {
                is Resource.Success -> {
                    val created = result.data
                    load()
                    onCreated(created)
                }
                is Resource.Error -> error = result.message
                is Resource.Loading -> Unit
            }
            busy = false
        }
    }

    fun update(id: String, name: String, description: String?, onDone: () -> Unit = {}) {
        if (busy) return
        busy = true
        scope.launch {
            when (val result = ServiceContainer.unified.updateWorkspaceSet(id, name, description)) {
                is Resource.Success -> {
                    load()
                    onDone()
                }
                is Resource.Error -> error = result.message
                is Resource.Loading -> Unit
            }
            busy = false
        }
    }

    fun delete(id: String, onDone: () -> Unit = {}) {
        if (busy) return
        busy = true
        scope.launch {
            when (val result = ServiceContainer.unified.deleteWorkspaceSet(id)) {
                is Resource.Success -> {
                    load()
                    onDone()
                }
                is Resource.Error -> error = result.message
                is Resource.Loading -> Unit
            }
            busy = false
        }
    }

    fun clearError() {
        error = null
    }
}

@Composable
fun rememberWorkspaceSetController(): WorkspaceSetController {
    val scope = rememberCoroutineScope()
    val controller = remember { WorkspaceSetController(scope) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { controller.load() }
    return controller
}

/** 按 id 取工作集名称；找不到时返回 null。 */
fun workspaceSetNameOf(sets: List<WorkspaceSet>, id: String?): String? {
    val key = id?.takeIf { it.isNotBlank() } ?: return null
    return sets.firstOrNull { it.id == key }?.name?.takeIf { it.isNotBlank() }
}

/**
 * 工作集入口行：`工作集 · 名称`，点击打开选择弹窗。
 *
 * @param currentName 当前工作集名称；null 表示"无工作集"
 */
@Composable
fun WorkspaceSetEntryRow(
    currentName: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 42.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.Workspaces,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.workspace_set_label),
            style = nekoCaptionStyle(),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = currentName ?: stringResource(R.string.workspace_set_none),
            style = nekoRowSubtitleStyle().copy(fontWeight = FontWeight.Medium),
            color = if (currentName == null) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (enabled) {
            Text(
                text = stringResource(R.string.common_edit),
                style = nekoCaptionStyle(),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/**
 * 列表排列方式切换：按时间 / 按工作集折叠。
 *
 * 两段都是文案胶囊，选中项用底色与加粗区分，和列表页的筛选胶囊风格一致。
 */
@Composable
fun WorkspaceSetListModeToggle(
    groupBySet: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WorkspaceSetListModeChip(
            text = stringResource(R.string.workspace_set_list_by_time),
            selected = !groupBySet,
            onClick = { onToggle(false) }
        )
        WorkspaceSetListModeChip(
            text = stringResource(R.string.workspace_set_list_by_set),
            selected = groupBySet,
            onClick = { onToggle(true) }
        )
    }
}

@Composable
private fun WorkspaceSetListModeChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) MaterialTheme.colorScheme.surface else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = nekoCaptionStyle(),
            color = if (selected) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

/**
 * 按工作集折叠展示时的分组标题：可点击收起 / 展开。
 *
 * @param collapsed 当前是否收起（收起时只显示标题）
 */
@Composable
fun WorkspaceSetGroupHeader(
    title: String,
    sessionCount: Int,
    collapsed: Boolean,
    onToggle: () -> Unit,
    onOpenProject: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (collapsed) Icons.AutoMirrored.Filled.KeyboardArrowRight
            else Icons.Filled.KeyboardArrowDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.Filled.Workspaces,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = title,
            style = nekoSectionLabelStyle(),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = onOpenProject != null)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.workspace_set_session_count, sessionCount),
            style = nekoCaptionStyle(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        if (onOpenProject != null) {
            IconButton(onClick = onOpenProject, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Filled.FolderOpen, stringResource(R.string.project_open),
                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
            }
        }
    }
}

/**
 * 工作集编辑弹窗（新建 / 修改共用）：名称必填，说明可选。
 *
 * @param initialDescription 可选的说明文本
 */
@Composable
fun WorkspaceSetEditorDialog(
    title: String,
    confirmText: String,
    onConfirm: (name: String, description: String?) -> Unit,
    onDismiss: () -> Unit,
    initialName: String = "",
    initialDescription: String = "",
    nameLabel: String = stringResource(R.string.workspace_set_name_title),
    nameHint: String? = stringResource(R.string.workspace_set_name_hint)
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var description by remember(initialDescription) { mutableStateOf(initialDescription) }
    val normalizedName = name.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(nameLabel) },
                    placeholder = { if (nameHint != null) Text(nameHint) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { if (it.length <= 500) description = it },
                    label = { Text(stringResource(R.string.workspace_set_description_title)) },
                    placeholder = { Text(stringResource(R.string.workspace_set_description_hint)) },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 72.dp, max = 160.dp)
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(normalizedName, description.trim().takeIf { it.isNotEmpty() })
                },
                enabled = normalizedName.isNotEmpty()
            ) { Text(confirmText) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        }
    )
}

/**
 * 工作集选择弹窗。
 *
 * @param selectedId 当前所属工作集（null = 无工作集）
 * @param allowNone 是否允许选择「无工作集」（会话已加入工作集时也允许，用于移出）
 * @param onPick 选中某个工作集（null 表示无工作集）
 */
@Composable
fun WorkspaceSetPickerDialog(
    controller: WorkspaceSetController,
    selectedId: String?,
    allowNone: Boolean,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
    /** 新建 / 修改 / 删除成功后通知调用方刷新自己的列表。 */
    onProjects: (() -> Unit)? = null,
    onDataChanged: () -> Unit = {}
) {
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<WorkspaceSet?>(null) }
    var deleting by remember { mutableStateOf<WorkspaceSet?>(null) }
    val canCreate = ServiceContainer.prefs.isLocalMode

    NekoSheet(onDismissRequest = onDismiss) {
        NekoSheetHeader(
            title = stringResource(R.string.workspace_set_picker_title),
            onClose = onDismiss
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 6.dp)
        ) {
            if (allowNone) {
                item {
                    WorkspaceSetPickerRow(
                        set = null,
                        selected = selectedId == null,
                        onClick = { onPick(null) }
                    )
                }
            }
            if (controller.sets.isEmpty() && !controller.loading) {
                item {
                    Text(
                        text = stringResource(R.string.workspace_set_empty),
                        style = nekoRowSubtitleStyle(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                    )
                }
            }
            items(controller.sets, key = { it.id }) { set ->
                WorkspaceSetPickerRow(
                    set = set,
                    selected = set.id == selectedId,
                    onClick = { onPick(set.id) }
                ) {
                    WorkspaceSetMenu(
                        onEdit = { editing = set },
                        onDelete = { deleting = set }
                    )
                }
            }
        }
        controller.error?.let { message ->
            Text(message, style = nekoRowSubtitleStyle(), color = MaterialTheme.colorScheme.error)
        }
        if (canCreate || onProjects != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val action = Modifier.weight(1f).heightIn(min = 48.dp)
                val shape = RoundedCornerShape(14.dp)
                val padding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                if (onProjects != null) {
                    OutlinedButton(
                        onClick = onProjects,
                        modifier = action,
                        shape = shape,
                        contentPadding = padding
                    ) {
                        Text(
                            stringResource(R.string.project_center),
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                if (canCreate) {
                    Button(
                        onClick = { creating = true },
                        enabled = !controller.busy,
                        modifier = action,
                        shape = shape,
                        contentPadding = padding
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.workspace_set_new), textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }

    if (creating) {
        WorkspaceSetEditorDialog(
            title = stringResource(R.string.workspace_set_new),
            confirmText = stringResource(R.string.common_confirm),
            onConfirm = { name, description ->
                creating = false
                controller.create(name, description) { created ->
                    onDataChanged()
                    created?.let { onPick(it.id) }
                }
            },
            onDismiss = { creating = false }
        )
    }
    editing?.let { target ->
        WorkspaceSetEditorDialog(
            title = stringResource(R.string.workspace_set_edit_title),
            confirmText = stringResource(R.string.common_save),
            initialName = target.name,
            initialDescription = target.description.orEmpty(),
            onConfirm = { name, description ->
                editing = null
                controller.update(target.id, name, description) { onDataChanged() }
            },
            onDismiss = { editing = null }
        )
    }
    deleting?.let { target ->
        NekoDialog(
            onDismiss = { deleting = null },
            title = stringResource(R.string.workspace_set_delete),
            message = stringResource(R.string.workspace_set_delete_confirm),
            confirmText = stringResource(R.string.common_delete),
            destructive = true,
            onConfirm = {
                deleting = null
                controller.delete(target.id) {
                    onDataChanged()
                    if (target.id == selectedId) onPick(null)
                }
            }
        )
    }
}

@Composable
private fun WorkspaceSetPickerRow(
    set: WorkspaceSet?,
    selected: Boolean,
    onClick: () -> Unit,
    actions: @Composable () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) colors.primary.copy(alpha = 0.09f) else colors.surface)
            .border(1.dp, if (selected) colors.primary else colors.outline, shape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 62.dp)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when {
            selected -> NekoIconTile(Icons.Filled.Check, size = 36.dp, tint = colors.onPrimary, background = colors.primary)
            set == null -> NekoIconTile(Icons.Filled.ChatBubbleOutline, size = 36.dp, tone = NekoTone.Neutral)
            else -> NekoIconTile(Icons.Filled.Folder, size = 36.dp, tone = NekoTone.Blue)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = set?.name ?: stringResource(R.string.workspace_set_none),
                    style = nekoRowTitleStyle(),
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (set != null) {
                    val count = stringResource(R.string.workspace_set_session_count, set.sessionCount)
                    Spacer(Modifier.width(10.dp))
                    Row(
                        modifier = Modifier.clearAndSetSemantics { contentDescription = count },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.ChatBubbleOutline, null, Modifier.size(14.dp), tint = colors.onSurfaceVariant)
                        Spacer(Modifier.width(4.dp))
                        Text(set.sessionCount.toString(), style = nekoRowSubtitleStyle(), color = colors.onSurfaceVariant)
                    }
                }
            }
            val description = set?.description?.trim()
            if (!description.isNullOrEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = description,
                    style = nekoRowSubtitleStyle(),
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        actions()
    }
}

@Composable
private fun WorkspaceSetMenu(onEdit: () -> Unit, onDelete: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box {
        NekoIconAction(
            icon = Icons.Filled.MoreHoriz,
            contentDescription = stringResource(R.string.shell_more_actions),
            tint = colors.onSurfaceVariant,
            onClick = { expanded = true }
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.common_edit)) },
                leadingIcon = { Icon(Icons.Filled.Edit, null) },
                onClick = {
                    expanded = false
                    onEdit()
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.common_delete), color = colors.error) },
                leadingIcon = { Icon(Icons.Filled.Delete, null, tint = colors.error) },
                onClick = {
                    expanded = false
                    onDelete()
                }
            )
        }
    }
}
