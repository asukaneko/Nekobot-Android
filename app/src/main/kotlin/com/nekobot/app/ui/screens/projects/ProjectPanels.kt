package com.nekobot.app.ui.screens.projects

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nekobot.app.R
import com.nekobot.app.data.model.*
import com.nekobot.app.ui.components.*
import com.nekobot.app.ui.navigation.Routes
import java.text.DateFormat
import java.util.Date
import java.util.UUID

@Composable
internal fun ProjectHint(text: String) {
    Text(text, style = nekoRowSubtitleStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 6.dp))
}

@Composable
private fun statusText(status: ProjectTaskStatus) = stringResource(when (status) {
    ProjectTaskStatus.TODO -> R.string.project_todo
    ProjectTaskStatus.DOING -> R.string.project_doing
    ProjectTaskStatus.DONE -> R.string.project_done
})

@Composable
internal fun ProjectTasks(project: WorkspaceProject, vm: ProjectViewModel) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<ProjectTask?>(null) }
    val tasks = project.tasks
    val done = tasks.count { it.status == ProjectTaskStatus.DONE }
    if (tasks.isEmpty()) {
        ActionEmptyState(
            icon = Icons.Default.Checklist,
            title = stringResource(R.string.project_no_tasks),
            action = stringResource(R.string.project_new_task),
            onClick = { editing = "" }
        )
    } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.project_task_count, done, tasks.size), modifier = Modifier.weight(1f))
                TextButton(enabled = tasks.size < WorkspaceProject.TASK_LIMIT, onClick = { editing = "" }) {
                    Icon(Icons.Default.Add, null)
                    Text(stringResource(R.string.project_new_task))
                }
            }
            LinearProgressIndicator(progress = { done.toFloat() / tasks.size }, modifier = Modifier.fillMaxWidth())
        }
        items(tasks.sortedBy { it.status == ProjectTaskStatus.DONE }, key = { it.id }) { task ->
            val completed = task.status == ProjectTaskStatus.DONE
            Row(Modifier.fillMaxWidth().clickable { editing = task.id }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = completed, onCheckedChange = { checked ->
                    val status = if (checked) ProjectTaskStatus.DONE else ProjectTaskStatus.TODO
                    vm.save(project.copy(tasks = tasks.map { if (it.id == task.id) it.copy(status = status) else it })) {}
                })
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(task.title, style = nekoRowTitleStyle(),
                        textDecoration = if (completed) TextDecoration.LineThrough else null)
                    Text(statusText(task.status), style = nekoCaptionStyle(),
                        color = if (task.status == ProjectTaskStatus.DOING) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { deleting = task }) { Icon(Icons.Default.DeleteOutline, stringResource(R.string.common_delete)) }
            }
            HorizontalDivider()
        }
    }
    editing?.let { id ->
        val existing = tasks.firstOrNull { it.id == id }
        var title by rememberSaveable(id) { mutableStateOf(existing?.title.orEmpty()) }
        var status by rememberSaveable(id) { mutableStateOf(existing?.status ?: ProjectTaskStatus.TODO) }
        NekoDialog(title = stringResource(if (existing == null) R.string.project_new_task else R.string.project_edit_task),
            onDismiss = { editing = null }, confirmText = stringResource(R.string.common_save), confirmEnabled = title.isNotBlank(),
            contentScrollable = true, onConfirm = {
                val task = ProjectTask(existing?.id ?: UUID.randomUUID().toString(), title.trim(), status)
                val updated = if (existing == null) tasks + task else tasks.map { if (it.id == id) task else it }
                vm.save(project.copy(tasks = updated)) { editing = null }
            }) {
            OutlinedTextField(title, { if (it.length <= WorkspaceProject.TITLE_LIMIT) title = it },
                modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.project_task_title)) }, maxLines = 4)
            ProjectTaskStatus.entries.forEach { option ->
                ChoiceRow(statusText(option), status == option) { status = option }
            }
        }
    }
    deleting?.let { task ->
        NekoDialog(title = stringResource(R.string.common_delete), message = task.title, destructive = true,
            confirmText = stringResource(R.string.common_delete), onDismiss = { deleting = null },
            onConfirm = { vm.save(project.copy(tasks = tasks - task)) { deleting = null } })
    }
}

@Composable
internal fun ProjectFiles(data: ProjectOverview, vm: ProjectViewModel, active: Boolean, onNavigate: (String) -> Unit) {
    val context = LocalContext.current
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM) }
    val member = data.members.firstOrNull()
    var restoring by remember { mutableStateOf<ProjectFileVersion?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            if (member != null) {
                Button(modifier = Modifier.fillMaxWidth(), onClick = { onNavigate(Routes.workspace(member.id)) }) {
                    Icon(Icons.Default.FolderOpen, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.workspace_title))
                }
            } else ProjectHint(stringResource(R.string.project_no_members))
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.project_history), style = nekoRowTitleStyle())
            ProjectHint(stringResource(R.string.project_history_hint))
            if (active) ProjectHint(stringResource(R.string.project_busy))
            if (vm.versions.isEmpty()) ProjectHint(stringResource(R.string.common_empty_data))
        }
        items(vm.versions, key = { it.id }) { version ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(version.path, style = nekoRowTitleStyle(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val detail = if (version.deleted) stringResource(R.string.project_deleted)
                        else Formatter.formatShortFileSize(context, version.size)
                    Text("${format.format(Date(version.time))} · $detail", style = nekoCaptionStyle(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (version.restorable) IconButton(enabled = !active, onClick = { restoring = version }) {
                    Icon(Icons.Default.Restore, stringResource(R.string.project_restore))
                }
            }
            HorizontalDivider()
        }
    }
    restoring?.let { version ->
        NekoDialog(title = stringResource(R.string.project_restore),
            message = stringResource(R.string.project_restore_hint, version.path), confirmEnabled = !active,
            onDismiss = { restoring = null }, onConfirm = {
                restoring = null
                vm.files(data.set.id, version.id)
            })
    }
}

private enum class Setting { INFO, MEMORY, MODEL, TOOLS, DELETE }

@Composable
internal fun ProjectSettings(data: ProjectOverview, vm: ProjectViewModel, onBack: () -> Unit) {
    val project = data.project
    val set = data.set
    var editing by rememberSaveable { mutableStateOf<Setting?>(null) }
    val close = { editing = null }
    val inherit = stringResource(R.string.project_inherit)
    val model = data.models.firstOrNull { it.id == project.modelId }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                SettingRow(Icons.Default.Edit, stringResource(R.string.project_edit),
                    set.description ?: set.name) { editing = Setting.INFO }
                HorizontalDivider()
                SettingRow(Icons.Default.Psychology, stringResource(R.string.project_memory),
                    project.memory.ifBlank { stringResource(R.string.project_memory_hint) }) { editing = Setting.MEMORY }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                SettingRow(Icons.Default.SmartToy, stringResource(R.string.project_model),
                    model?.name ?: if (project.modelId == null) inherit else stringResource(R.string.project_missing_model)) {
                    editing = Setting.MODEL
                }
                HorizontalDivider()
                SettingRow(Icons.Default.Build, stringResource(R.string.project_tools),
                    project.tools?.let { toolSetModeLabel(it) } ?: inherit) { editing = Setting.TOOLS }
                ProjectHint(stringResource(R.string.project_defaults_hint))
            }
        }
        item {
            TextButton(onClick = { editing = Setting.DELETE }) {
                Text(stringResource(R.string.project_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    when (editing) {
        Setting.INFO -> WorkspaceSetEditorDialog(
            title = stringResource(R.string.project_edit), confirmText = stringResource(R.string.common_save),
            nameLabel = stringResource(R.string.project_name), nameHint = null,
            initialName = set.name, initialDescription = set.description.orEmpty(), onDismiss = close,
            onConfirm = { name, description -> vm.rename(set.id, name, description, close) })
        Setting.DELETE -> NekoDialog(title = stringResource(R.string.project_delete), destructive = true,
            message = stringResource(R.string.workspace_set_delete_confirm), onDismiss = close,
            confirmText = stringResource(R.string.common_delete), onConfirm = { vm.delete(set.id, onBack) })
        Setting.MEMORY -> {
            var value by rememberSaveable { mutableStateOf(project.memory) }
            NekoDialog(title = stringResource(R.string.project_memory), onDismiss = close, contentScrollable = true,
                confirmText = stringResource(R.string.common_save), onConfirm = {
                    vm.save(project.copy(memory = value.trim()), close)
                }) {
                OutlinedTextField(value, { if (it.length <= WorkspaceProject.MEMORY_LIMIT) value = it },
                    modifier = Modifier.fillMaxWidth(), minLines = 5, maxLines = 12,
                    placeholder = { Text(stringResource(R.string.project_memory_hint)) },
                    supportingText = { Text("${value.length} / ${WorkspaceProject.MEMORY_LIMIT}") })
            }
        }
        Setting.MODEL -> NekoDialog(title = stringResource(R.string.project_model), onDismiss = close,
            contentScrollable = true, confirmText = stringResource(R.string.common_close), cancelText = null, onConfirm = close) {
            ChoiceRow(inherit, project.modelId == null) { vm.save(project.copy(modelId = null), close) }
            data.models.forEach { option ->
                ChoiceRow("${option.name} · ${option.model}", option.id == project.modelId) {
                    vm.save(project.copy(modelId = option.id), close)
                }
            }
        }
        Setting.TOOLS -> NekoDialog(title = stringResource(R.string.project_tools), onDismiss = close,
            contentScrollable = true, confirmText = stringResource(R.string.common_close), cancelText = null, onConfirm = close) {
            ChoiceRow(inherit, project.tools == null) { vm.save(project.copy(tools = null), close) }
            val modes = vm.modes
            (modes + listOfNotNull(project.tools?.takeIf { it !in modes })).forEach { mode ->
                ChoiceRow(toolSetModeLabel(mode), project.tools == mode) { vm.save(project.copy(tools = mode), close) }
            }
        }
        null -> Unit
    }
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = nekoRowTitleStyle())
            Text(value, style = nekoRowSubtitleStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Default.ChevronRight, null)
    }
}

@Composable
private fun ChoiceRow(title: String, selected: Boolean, select: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = select).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = null)
        Spacer(Modifier.width(10.dp))
        Text(title, style = nekoRowTitleStyle())
    }
}
