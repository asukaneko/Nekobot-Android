package app.lianxu.independent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape

/** 保留 Material 的触控、键盘、禁用和无障碍行为，按压效果由恋叙统一接管。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SoftIconButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        IconButton(onClick = onClick, modifier = modifier.pressedFace(source, .07f), enabled = enabled,
            interactionSource = source, colors = colors, content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SoftButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        Button(onClick = onClick, modifier = modifier.pressedFace(source, .031f), enabled = enabled,
            shape = shape, colors = colors, border = border, elevation = null,
            contentPadding = contentPadding, interactionSource = source, content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SoftOutlinedButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape = ButtonDefaults.outlinedShape,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    border: BorderStroke? = ButtonDefaults.outlinedButtonBorder(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        OutlinedButton(onClick = onClick, modifier = modifier.pressedFace(source, .031f), enabled = enabled,
            shape = shape, colors = colors, border = border, elevation = null,
            contentPadding = contentPadding, interactionSource = source, content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SoftTextButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape = ButtonDefaults.textShape,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        TextButton(onClick = onClick, modifier = modifier.pressedFace(source, .052f), enabled = enabled,
            shape = shape, colors = colors, border = border, elevation = null,
            contentPadding = contentPadding, interactionSource = source, content = content)
    }
}
