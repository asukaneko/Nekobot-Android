package app.lianxu.independent

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Whole-app entry kept for previews and UI tests. Production launches [LianxuActivity]
 * through the host manifest; this delegates to the same host-adapted screen.
 */
@Composable
fun Lianxu(vm: AppState = viewModel(), onReturnToHost: () -> Unit = {}) {
    val activity = LocalContext.current.hostActivity() as? LianxuActivity ?: return
    activity.Lianxu(vm, onReturnToHost)
}
