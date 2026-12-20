package app.lianxu.independent

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun AvatarPickerSheet(
    hasAvatar: Boolean, onDismiss: () -> Unit, onPreset: (ByteArray) -> Unit,
    onAlbum: () -> Unit, onReset: () -> Unit
) {
    val tabs = rememberPageTabs(2)
    val labels = listOf("女生", "男生")
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Paper,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("avatar-picker-sheet")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = UiSpace.page).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("更换头像", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Ink)
                if (hasAvatar) SoftTextButton(onClick = { onDismiss(); onReset() },
                    modifier = Modifier.testTag("avatar-reset-default")) { Text("恢复默认", color = Muted) }
            }
            SlidingPageTabs(tabs, labels, listOf("avatar-tab-girl", "avatar-tab-boy"), "avatar-tab-indicator")
            HorizontalPager(tabs.pager, Modifier.fillMaxWidth()) { page ->
                val group = if (page == 0) "girl" else "boy"
                Column(Modifier.padding(horizontal = UiSpace.page), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(2) { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            repeat(4) { col ->
                                val number = row * 4 + col + 1
                                val name = "${group}_0$number"
                                PresetTile(name, "${labels[page]}头像 $number", Modifier.weight(1f)) {
                                    onDismiss()
                                    onPreset(it)
                                }
                            }
                        }
                    }
                }
            }
            Column(Modifier.padding(horizontal = UiSpace.page, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HorizontalDivider(color = Line)
                SoftOutlinedButton(onClick = { onDismiss(); onAlbum() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("avatar-pick-album"),
                    shape = RoundedCornerShape(15.dp)) { Text("从手机相册选择", color = Ink) }
            }
        }
    }
}

@Composable private fun PresetTile(name: String, label: String, modifier: Modifier, choose: (ByteArray) -> Unit) {
    val assets = LocalContext.current.assets
    val tile by produceState<Pair<ByteArray, androidx.compose.ui.graphics.ImageBitmap>?>(null, assets, name) {
        value = withContext(Dispatchers.IO) {
            val bytes = assets.open("default-avatars/$name.webp").use { it.readBytes() }
            bytes to BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                inSampleSize = 2
            }).asImageBitmap()
        }
    }
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(30))) {
        tile?.let { (bytes, image) ->
            Image(image, label, Modifier.fillMaxSize().clickable(role = Role.Button) { choose(bytes) }
                .testTag("avatar-preset-$name"))
        }
    }
}
