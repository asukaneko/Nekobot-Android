package com.nekobot.app.ui.screens.chat

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nekobot.app.R
import com.nekobot.app.ui.components.GlassCard
import com.nekobot.app.ui.components.WorkspaceSetEntryRow

/** 新 Agent 会话欢迎页的界面状态。 */
data class AgentWelcomeState(
    /** 四条起步候选；生成完成前为空，界面用骨架占位。 */
    val suggestions: List<String> = emptyList(),
    val loading: Boolean = false,
    /** 全局 Agent 记忆的字符数：只用于副标题提示与空记忆文案。 */
    val memoryChars: Int = 0
)

/**
 * 新 Agent 会话的欢迎页。
 *
 * 替代原来的「开始新的对话」空态：头像 + 欢迎语 + 根据全局 Agent 记忆生成的四条候选，
 * 候选纵向排列，点击可直接作为第一条消息发送。
 *
 * 顶部还能选工作集：会话还没开始聊时同样可以把它移进某个工作集（工作区随之合并），
 * 也能直接改成别的任意工作集或不加入工作集。
 *
 * @param workspaceSetName 当前工作集名称；null 表示无工作集
 * @param showWorkspaceSet 本地模式才显示工作集入口
 */
@Composable
internal fun AgentWelcomePage(
    state: AgentWelcomeState,
    onSelect: (String) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    workspaceSetName: String? = null,
    showWorkspaceSet: Boolean = false,
    onPickWorkspaceSet: () -> Unit = {}
) {
    val sendLabel = stringResource(R.string.agent_welcome_send)
    val subtitle = if (state.memoryChars > 0) {
        stringResource(R.string.agent_welcome_subtitle_memory, state.memoryChars)
    } else {
        stringResource(R.string.agent_welcome_subtitle_empty)
    }
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AgentWelcomeAvatar()
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.agent_welcome_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (showWorkspaceSet) {
                Spacer(Modifier.height(14.dp))
                WorkspaceSetEntryRow(
                    currentName = workspaceSetName,
                    onClick = onPickWorkspaceSet
                )
            }
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.agent_welcome_section),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (state.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        strokeWidth = 1.5.dp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(6.dp))
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !state.loading,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.agent_welcome_refresh),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            // 骨架 → 生成结果、以及「换一批」后的内容变化都用淡入淡出，避免突然替换造成闪烁。
            val visibleSuggestions = if (state.suggestions.isEmpty() && state.loading) {
                emptyList()
            } else {
                state.suggestions
            }
            Crossfade(
                targetState = visibleSuggestions,
                animationSpec = tween(durationMillis = 220),
                label = "agent_welcome_suggestions"
            ) { suggestions ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (suggestions.isEmpty()) {
                        repeat(4) {
                            AgentWelcomeSkeletonCard()
                            Spacer(Modifier.height(10.dp))
                        }
                    } else {
                        suggestions.forEachIndexed { index, suggestion ->
                            AgentWelcomeSuggestionCard(
                                index = index,
                                text = suggestion,
                                sendLabel = sendLabel,
                                onClick = { onSelect(suggestion) }
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                }
            }
        }
    }
}

/** 顶部头像：柔光圆环 + Agent 图标。 */
@Composable
private fun AgentWelcomeAvatar() {
    Box(
        modifier = Modifier.size(104.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                            MaterialTheme.colorScheme.primary.copy(alpha = 0f)
                        )
                    )
                )
        )
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_agent_neko),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(34.dp)
            )
        }
    }
}

/** 单条候选：序号 + 建议正文 + 发送箭头，整行可点。 */
@Composable
private fun AgentWelcomeSuggestionCard(
    index: Int,
    text: String,
    sendLabel: String,
    onClick: () -> Unit
) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClickLabel = sendLabel, onClick = onClick),
        cornerRadius = 16,
        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 13.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${index + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/** 生成中的占位卡片。 */
@Composable
private fun AgentWelcomeSkeletonCard() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.20f))
    )
}
