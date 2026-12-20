package app.lianxu.independent

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 工具面板的毛玻璃材质与降级。
 *
 * 只有面板后面的聊天层被模糊；面板自己不透明到能压住图文。系统不支持实时模糊
 * （Android 12 以下或渲染被关闭）时换成更实的底，前景对比度不下降，也不额外开渲染层。
 */
internal object ChatFrost {
    const val BLUR_DP = 10f
    const val BLUR_MIN_SDK = 31

    fun blurAvailable(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /** 浅色白色毛玻璃，深色烟灰玻璃；能模糊时更透，降级时更实。 */
    fun surfaceAlpha(dark: Boolean, blurred: Boolean): Float = when {
        dark && blurred -> .66f
        dark -> .96f
        blurred -> .60f
        else -> .96f
    }

    fun borderAlpha(dark: Boolean, blurred: Boolean): Float = when {
        !blurred -> .55f
        dark -> .16f
        else -> .62f
    }
}

/** 面板底：本地绘制的一层半透明表面，不引入新配色。 */
@Composable
internal fun ChatFrostSurface(
    dark: Boolean,
    blur: Boolean,
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val base = if (dark) Color(0xFF202431) else Color(0xFFFCFCFF)
    val surface = base.copy(alpha = ChatFrost.surfaceAlpha(dark, blur))
    val edge = if (dark) Color(0xFFF5EDE5) else Color(0xFFFFFFFF)
    androidx.compose.foundation.layout.Column(
        modifier
            .clip(shape)
            .background(Brush.linearGradient(listOf(
                surface, surface.copy(alpha = (surface.alpha + .11f).coerceAtMost(1f)), surface
            )), shape)
            .border(BorderStroke(.5.dp, edge.copy(alpha = ChatFrost.borderAlpha(dark, blur))), shape),
        content = content,
    )
}

/** 面板打开时只模糊它下面的聊天层；不支持就完全不套渲染层。 */
@Composable
internal fun Modifier.chatFrostBlur(active: Boolean): Modifier =
    if (active && ChatFrost.blurAvailable()) blur(ChatFrost.BLUR_DP.dp, BlurredEdgeTreatment.Unbounded) else this

internal val ChatFrostRadius: Dp @Composable get() = 24.dp
internal val ChatFrostDark: Boolean @Composable get() = Paper.luminance() < .5f
