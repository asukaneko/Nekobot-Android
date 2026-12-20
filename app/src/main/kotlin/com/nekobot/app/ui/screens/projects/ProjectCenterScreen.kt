package com.nekobot.app.ui.screens.projects

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.SessionActivityBus
import com.nekobot.app.data.model.ProjectOverview
import com.nekobot.app.data.model.ProjectSession
import com.nekobot.app.data.model.ProjectTaskStatus
import com.nekobot.app.ui.components.*
import com.nekobot.app.ui.navigation.Routes
import com.nekobot.app.ui.screens.home.AgentRunUi
import com.nekobot.app.ui.screens.home.agentPhaseLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProjectCenterScreen(onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val controller = rememberWorkspaceSetController()
    var creating by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val running by ServiceContainer.generatingSessions.collectAsStateWithLifecycle()
    val results = controller.sets.filter {
        it.name.contains(query.trim(), true) || it.description.orEmpty().contains(query.trim(), true)
    }.sortedByDescending { it.updatedAt }
    ErrorToast(controller.error, controller::clearError)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.project_center)) },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    TextButton(onClick = { onNavigate(Routes.DATA_PORTABILITY) }) {
                        Icon(Icons.Default.FileOpen, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.common_import))
                    }
                }
            )
        },
        floatingActionButton = {
            if (controller.sets.isNotEmpty()) ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text(stringResource(R.string.project_new)) }
            )
        }
    ) { padding ->
        if (controller.sets.isEmpty()) {
            if (!controller.loading) ActionEmptyState(
                icon = Icons.Default.FolderOpen,
                title = stringResource(R.string.project_empty_title),
                hint = stringResource(R.string.project_empty),
                action = stringResource(R.string.project_new),
                onClick = { creating = true },
                modifier = Modifier.padding(padding)
            )
        } else LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    placeholder = { Text(stringResource(R.string.common_search)) },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Close, stringResource(R.string.common_clear))
                        }
                    })
            }
            if (results.isEmpty() && !controller.loading) item {
                EmptyState(title = stringResource(R.string.chat_no_match))
            }
            items(results, key = { it.id }) { set ->
                GlassCard(Modifier.fillMaxWidth().clickable { onNavigate(Routes.project(set.id)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(set.displayName, style = nekoRowTitleStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val count = stringResource(R.string.workspace_set_session_count, set.sessionCount)
                            val active = set.memberIds.any { it in running }
                            Text(if (active) "$count · " + stringResource(R.string.home_mode_card_agent_run_running) else count,
                                style = nekoCaptionStyle(), color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    }
                    if (!set.description.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(set.description, style = nekoRowSubtitleStyle(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        LoadingOverlay(visible = controller.busy || controller.loading)
    }
    if (creating) WorkspaceSetEditorDialog(
        title = stringResource(R.string.project_new), confirmText = stringResource(R.string.common_create),
        nameLabel = stringResource(R.string.project_name), nameHint = null,
        onDismiss = { creating = false },
        onConfirm = { name, description ->
            controller.create(name, description) { created ->
                creating = false
                created?.let { onNavigate(Routes.project(it.id)) }
            }
        }
    )
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.common_back))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProjectScreen(id: String, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val context = LocalContext.current
    val revision by ServiceContainer.dataSourceRevision.collectAsStateWithLifecycle()
    val vm: ProjectViewModel = viewModel(key = "project-$revision-$id")
    val running by ServiceContainer.generatingSessions.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val toast by vm.toast.collectAsStateWithLifecycle()
    val data = vm.overview
    var tab by rememberSaveable(id) { mutableIntStateOf(0) }
    var exporting by rememberSaveable { mutableStateOf(false) }
    val archive = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        vm.export(context, id, it)
    }
    key(vm) {
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            if (vm.pendingPassword == null) vm.load(id, withVersions = tab == 2)
        }
    }
    ErrorToast(error, vm::clearError)
    ErrorToast(toast, vm::clearToast)
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(data?.set?.displayName.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { BackButton(onBack) },
            actions = {
                IconButton(enabled = data != null && !loading, onClick = { exporting = true }) {
                    Icon(Icons.Default.IosShare, stringResource(R.string.project_export))
                }
            }
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (data == null) {
                if (!loading) TextButton(onClick = { vm.load(id) }) { Text(stringResource(R.string.common_retry)) }
                return@Column
            }
            val tabs = listOf(R.string.project_members, R.string.project_tasks, R.string.project_files, R.string.project_settings)
            PrimaryTabRow(tab) {
                tabs.forEachIndexed { index, label ->
                    Tab(selected = tab == index, enabled = !loading, onClick = {
                        tab = index
                        if (index == 2) vm.files(id)
                    }, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        text = { Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis) })
                }
            }
            val active = data.members.any { it.id in running }
            val openChat: (String) -> Unit = { onNavigate(Routes.chat(it)) }
            when (tab) {
                0 -> ProjectMembers(data, vm, active, openChat)
                1 -> ProjectTasks(data.project, vm)
                2 -> ProjectFiles(data, vm, active, onNavigate)
                3 -> ProjectSettings(data, vm, onBack)
            }
        }
        LoadingOverlay(visible = loading)
    }
    if (exporting && data != null) {
        var password by remember { mutableStateOf("") }
        NekoDialog(onDismiss = { exporting = false }, title = stringResource(R.string.project_export),
            message = stringResource(R.string.project_export_hint), confirmText = stringResource(R.string.common_export),
            onConfirm = {
                exporting = false
                vm.pendingPassword = password
                archive.launch(if (password.isBlank()) "project.zip" else "project.nbotcfg")
            }) {
            OutlinedTextField(value = password, onValueChange = { password = it },
                label = { Text(stringResource(R.string.portability_password_optional)) },
                visualTransformation = PasswordVisualTransformation(), singleLine = true)
        }
    }
}

@Composable
private fun ProjectMembers(data: ProjectOverview, vm: ProjectViewModel, active: Boolean, openChat: (String) -> Unit) {
    val running by ServiceContainer.generatingSessions.collectAsStateWithLifecycle()
    val activities by SessionActivityBus.activities.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<ProjectSession?>(null) }
    val tasks = data.project.tasks
    LazyColumn(Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                data.set.description?.let {
                    Text(it, style = nekoRowSubtitleStyle(), maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                }
                Text(stringResource(R.string.workspace_set_session_count, data.members.size), style = nekoRowTitleStyle())
                if (tasks.isNotEmpty()) {
                    val done = tasks.count { it.status == ProjectTaskStatus.DONE }
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.project_task_count, done, tasks.size), style = nekoCaptionStyle())
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { done.toFloat() / tasks.size }, modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(10.dp))
                Button(onClick = { vm.createChat(openChat) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Add, null)
                    Text(stringResource(R.string.home_agent_drawer_new))
                }
                TextButton(onClick = { adding = true }, enabled = !active, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.project_add_member))
                }
            }
        }
        if (active) item { ProjectHint(stringResource(R.string.project_busy)) }
        items(data.members.sortedByDescending { it.id in running }, key = { it.id }) { session ->
            val activity = activities[session.id]
            val live = session.id in running
            Row(Modifier.fillMaxWidth().clickable { openChat(session.id) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ChatBubbleOutline, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(session.title, style = nekoRowTitleStyle(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(if (live) agentPhaseLabel(AgentRunUi(session.id, session.title, activity?.phase, activity?.toolName))
                        else stringResource(R.string.project_idle), style = nekoCaptionStyle(),
                        color = if (live) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { removing = session }, enabled = !active) {
                    Icon(Icons.Default.LinkOff, stringResource(R.string.project_leave))
                }
            }
            HorizontalDivider()
        }
    }
    if (adding) {
        var query by rememberSaveable { mutableStateOf("") }
        val choices = data.candidates.filter { it.title.contains(query.trim(), true) }
        NekoDialog(onDismiss = { adding = false }, title = stringResource(R.string.project_add_member),
            message = stringResource(R.string.project_join_hint), cancelText = null,
            confirmText = stringResource(R.string.common_close), onConfirm = { adding = false }) {
            if (data.candidates.isNotEmpty()) OutlinedTextField(query, { query = it }, singleLine = true,
                placeholder = { Text(stringResource(R.string.common_search)) })
            if (choices.isEmpty()) ProjectHint(stringResource(R.string.project_no_candidates))
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(choices, key = { it.id }) { candidate ->
                    TextButton(enabled = candidate.id !in running && !active, onClick = {
                        adding = false
                        vm.membership(candidate.id, join = true)
                    }) { Text(candidate.title, modifier = Modifier.fillMaxWidth()) }
                }
            }
        }
    }
    removing?.let { member ->
        NekoDialog(title = stringResource(R.string.project_leave),
            message = stringResource(R.string.project_leave_hint, member.title), onDismiss = { removing = null },
            confirmText = stringResource(R.string.common_remove), onConfirm = {
                removing = null
                vm.membership(member.id, join = false)
            })
    }
}
