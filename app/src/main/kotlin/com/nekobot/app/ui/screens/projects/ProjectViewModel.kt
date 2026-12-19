package com.nekobot.app.ui.screens.projects

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nekobot.app.R
import com.nekobot.app.data.model.CreateSessionRequest
import com.nekobot.app.data.model.ProjectFileVersion
import com.nekobot.app.data.model.ProjectOverview
import com.nekobot.app.data.model.WorkspaceProject
import com.nekobot.app.data.repository.Resource
import com.nekobot.app.ui.BaseViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class ProjectViewModel : BaseViewModel() {
    var overview by mutableStateOf<ProjectOverview?>(null)
        private set
    var versions by mutableStateOf<List<ProjectFileVersion>>(emptyList())
        private set
    var pendingPassword: String? = null
    val modes get() = unified.toolSetModes()

    fun load(id: String, withVersions: Boolean = false) {
        if (loading.value) return
        launchResult({
            val result = unified.projectOverview(id)
            if (withVersions && result is Resource.Success) {
                when (val history = unified.projectVersions(id)) {
                    is Resource.Success -> versions = history.data
                    is Resource.Error -> showError(history.message)
                    Resource.Loading -> Unit
                }
            }
            result
        }, { overview = it })
    }

    fun save(project: WorkspaceProject, onSaved: () -> Unit) {
        val current = overview ?: return
        if (loading.value) return
        launchResult(
            block = { unified.saveProject(current.set.id, current.project, project) },
            onSuccess = {
                overview = current.copy(project = project)
                onSaved()
            }
        )
    }

    fun rename(id: String, name: String, description: String?, close: () -> Unit) {
        if (loading.value) return
        launchResult({
            when (val result = unified.updateWorkspaceSet(id, name, description)) {
                is Resource.Success -> unified.projectOverview(id)
                is Resource.Error -> result
                Resource.Loading -> Resource.Loading
            }
        }, {
            overview = it
            close()
        })
    }

    fun delete(id: String, onBack: () -> Unit) {
        if (loading.value) return
        launchResult({ unified.deleteWorkspaceSet(id) }, { onBack() })
    }

    fun membership(sessionId: String, join: Boolean) {
        val id = overview?.set?.id ?: return
        if (loading.value) return
        launchResult({
            when (val changed = unified.setSessionWorkspaceSet(sessionId, if (join) id else null)) {
                is Resource.Success -> unified.projectOverview(id)
                is Resource.Error -> changed
                Resource.Loading -> Resource.Loading
            }
        }, { overview = it })
    }

    fun createChat(onOpen: (String) -> Unit) {
        val id = overview?.set?.id ?: return
        if (loading.value || !isLocalMode) return
        val request = CreateSessionRequest(name = string(R.string.sessions_agent_chat), sessionMode = "agent",
            senderName = "Agent", workspaceSetId = id)
        launchResult({ unified.createSession(request) }, { session ->
            val sessionId = session?.id
            if (sessionId.isNullOrBlank()) showError(string(R.string.common_unknown_error))
            else onOpen(sessionId)
        })
    }

    fun files(id: String, restore: String? = null) {
        if (restore != null && loading.value) return
        launchResult(
            block = { unified.projectVersions(id, restore) },
            onSuccess = {
                versions = it
                if (restore != null) showToast(string(R.string.project_restored))
            },
            onError = { showError(if (restore == null) it else string(R.string.project_restore_error)) }
        )
    }

    fun export(context: Context, id: String, uri: Uri?) {
        val password = pendingPassword ?: return
        pendingPassword = null
        if (uri == null) return
        val resolver = context.applicationContext.contentResolver
        launchResult({
            withContext(Dispatchers.IO) {
                resolver.openOutputStream(uri, "wt")?.use { unified.exportProject(id, it, password) }
                    ?: Resource.Error(string(R.string.portability_open_output_failed))
            }
        }, { showToast(string(R.string.portability_export_success)) })
    }
}
